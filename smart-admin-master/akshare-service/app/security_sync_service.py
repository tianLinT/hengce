from __future__ import annotations

import copy
import re
import threading
import time
from dataclasses import dataclass
from datetime import date, datetime, time as day_time, timedelta
from typing import Any, Callable, Dict, List, Optional, Tuple
from zoneinfo import ZoneInfo

import akshare as ak
import pandas as pd

from app.config import CONFIG
from app.index_service import INDEX_DEFINITIONS
from app.market_service import (
    MARKET_DATA_SERVICE,
    iso_datetime,
    normalize_symbol,
    number,
)


SUPPORTED_TYPES = {"STOCK", "ETF"}
ADJUST_MAP = {"forward": "qfq", "backward": "hfq", "none": ""}


class SecuritySyncDataError(RuntimeError):
    pass


@dataclass
class CacheEntry:
    expires_at: float
    value: Dict[str, Any]


class SecuritySyncDataService:
    """Supply security master data and adjusted daily bars for batch sync."""

    def __init__(self) -> None:
        self._cache: Dict[str, CacheEntry] = {}
        self._cache_lock = threading.Lock()
        self._request_lock = threading.Lock()
        self._last_request_at = 0.0
        self._zone = ZoneInfo(CONFIG.market.timezone)

    def universe(self, force_refresh: bool = False) -> Dict[str, Any]:
        return self._cached(
            key="security-universe",
            ttl=CONFIG.market.security_universe_cache_seconds,
            force_refresh=force_refresh,
            loader=self._load_universe,
        )
    def convertible_bonds(self, force_refresh: bool = False) -> Dict[str, Any]:
        return self._cached(
            key="convertible-bond-universe",
            ttl=CONFIG.market.security_universe_cache_seconds,
            force_refresh=force_refresh,
            loader=self._load_convertible_bonds,
        )

    def indexes(self, force_refresh: bool = False) -> Dict[str, Any]:
        return self._cached(
            key="index-universe",
            ttl=CONFIG.market.security_universe_cache_seconds,
            force_refresh=force_refresh,
            loader=self._load_indexes,
        )

    def daily(
        self,
        symbol: str,
        security_type: str,
        count: int,
        adjust_type: str,
        force_refresh: bool = False,
    ) -> Dict[str, Any]:
        _, normalized_symbol = normalize_symbol(symbol)
        normalized_type = (security_type or "").strip().upper()
        normalized_adjust = (adjust_type or "forward").strip().lower()
        if normalized_type not in SUPPORTED_TYPES:
            raise SecuritySyncDataError("securityType仅支持STOCK或ETF")
        if normalized_adjust not in ADJUST_MAP:
            raise SecuritySyncDataError(
                "adjustType仅支持forward、backward或none"
            )
        safe_count = max(1, min(int(count), 10000))
        key = (
            f"security-daily:{normalized_symbol}:{normalized_type}:"
            f"{normalized_adjust}:{safe_count}"
        )
        return self._cached(
            key=key,
            ttl=CONFIG.market.security_sync_cache_seconds,
            force_refresh=force_refresh,
            loader=lambda: self._load_daily(
                normalized_symbol,
                normalized_type,
                safe_count,
                normalized_adjust,
                force_refresh,
            ),
        )

    def _load_universe(self) -> Dict[str, Any]:
        self._throttle()
        stocks = self._with_retries(ak.stock_info_a_code_name)
        self._throttle()
        etfs = self._with_retries(
            lambda: ak.fund_etf_category_sina(symbol="ETF基金")
        )
        stock_items = self._normalize_stock_universe(stocks)
        etf_items = self._normalize_etf_universe(etfs)
        if not stock_items or not etf_items:
            raise SecuritySyncDataError("AKShare未返回完整A股和ETF清单")
        items = stock_items + etf_items
        items.sort(key=lambda item: item["symbol"])
        return {
            "provider": "AKShare",
            "source": "AKShare证券清单（A股/新浪ETF）",
            "dataTime": iso_datetime(datetime.now(self._zone)),
            "items": items,
            "warnings": [],
        }


    def _load_convertible_bonds(self) -> Dict[str, Any]:
        self._throttle()
        frame = self._with_retries(ak.bond_zh_cov)
        items = self._normalize_convertible_bonds(frame)
        if not items:
            raise SecuritySyncDataError("AKShare未返回可转债清单")
        items.sort(key=lambda item: item["symbol"])
        return {
            "provider": "AKShare",
            "source": "AKShare可转债清单（bond_zh_cov）",
            "dataTime": iso_datetime(datetime.now(self._zone)),
            "items": items,
            "warnings": ["可转债主数据已同步；日K/分时行情接口待单独接入，当前不会写入正式K线"],
        }

    def _load_indexes(self) -> Dict[str, Any]:
        now_text = iso_datetime(datetime.now(self._zone))
        items = []
        for definition in INDEX_DEFINITIONS:
            market = definition.code.split(".", 1)[1] if "." in definition.code else ""
            items.append(
                {
                    "symbol": definition.code,
                    "code": definition.security_code,
                    "name": definition.name,
                    "type": "INDEX",
                    "exchange": market,
                    "region": "CN",
                    "listingDate": None,
                    "masterDataStatus": "AVAILABLE",
                    "masterDataMessage": "指数主数据已同步；实时/分时/历史走势使用指数行情链路",
                    "masterDataUpdateTime": now_text,
                }
            )
        return {
            "provider": "AKShare",
            "source": "衡策内置主要指数清单（指数行情链路）",
            "dataTime": now_text,
            "items": items,
            "warnings": ["指数主数据来自系统主要指数定义；行情仍走指数专用接口"],
        }

    def _normalize_convertible_bonds(self, frame: pd.DataFrame) -> List[Dict[str, Any]]:
        if frame is None or frame.empty:
            return []
        result = []
        now_text = iso_datetime(datetime.now(self._zone))
        for _, row in frame.iterrows():
            code = self._row_text(row, ["债券代码", "转债代码", "代码", "bond_code", "symbol"])
            code = re.sub(r"\D", "", code or "")[:6]
            if not re.fullmatch(r"\d{6}", code):
                continue
            market = self._bond_market(code)
            name = self._row_text(row, ["债券简称", "转债简称", "名称", "bond_name", "name"]) or code
            underlying_code = self._normalize_underlying_symbol(self._row_text(row, ["正股代码", "股票代码", "stock_code", "underlying_code"]))
            underlying_name = self._row_text(row, ["正股简称", "股票简称", "stock_name", "underlying_name"])
            conversion_price = self._row_number(row, ["转股价", "转股价格", "convert_price", "conversion_price"])
            maturity_date = self._row_date(row, ["到期日", "到期日期", "maturity_date", "expire_date"])
            redemption_status = self._row_text(row, ["强赎状态", "赎回状态", "redeem_status", "redemption_status"])
            complete = bool(underlying_code and conversion_price is not None)
            result.append({
                "symbol": f"{code}.{market}",
                "code": code,
                "name": name,
                "type": "CONVERTIBLE_BOND",
                "exchange": market,
                "region": "CN",
                "listingDate": self._row_date(row, ["上市时间", "上市日期", "listing_date"]),
                "underlyingCode": underlying_code,
                "underlyingName": underlying_name,
                "conversionPrice": conversion_price,
                "maturityDate": maturity_date,
                "redemptionStatus": redemption_status,
                "masterDataStatus": "PARTIAL" if complete else "PENDING",
                "masterDataMessage": "AKShare可转债主数据已同步；日K/分时行情待接入" if complete else "AKShare可转债清单已同步，正股/转股价等字段待补齐；日K/分时行情待接入",
                "masterDataUpdateTime": now_text,
            })
        return result

    @staticmethod
    def _bond_market(code: str) -> str:
        return "SH" if code.startswith(("110", "111", "113", "118")) else "SZ"

    @staticmethod
    def _normalize_underlying_symbol(value: Optional[str]) -> Optional[str]:
        if not value:
            return None
        text = str(value).strip().upper()
        match = re.search(r"(\d{6})(?:\.(SH|SZ|BJ))?", text)
        if match is None:
            return None
        code = match.group(1)
        market = match.group(2)
        if not market:
            market = "SH" if code.startswith(("5", "6", "9")) else "BJ" if code.startswith(("4", "8")) else "SZ"
        return f"{code}.{market}"

    @staticmethod
    def _row_text(row: pd.Series, candidates: List[str]) -> Optional[str]:
        for column in candidates:
            if column in row.index and pd.notna(row[column]):
                value = str(row[column]).strip()
                if value and value.lower() not in {"nan", "none", "--", "-"}:
                    return value
        return None

    @staticmethod
    def _row_number(row: pd.Series, candidates: List[str]) -> Optional[float]:
        for column in candidates:
            if column in row.index and pd.notna(row[column]):
                value = number(row[column])
                if value is not None:
                    return value
        return None

    @staticmethod
    def _row_date(row: pd.Series, candidates: List[str]) -> Optional[str]:
        for column in candidates:
            if column in row.index and pd.notna(row[column]):
                parsed = pd.to_datetime(row[column], errors="coerce")
                if pd.notna(parsed):
                    return str(parsed.date())
        return None
    def _load_daily(
        self,
        symbol: str,
        security_type: str,
        count: int,
        adjust_type: str,
        force_refresh: bool = False,
    ) -> Dict[str, Any]:
        code, _ = normalize_symbol(symbol)
        market = symbol.split(".", 1)[1].lower()
        public_symbol = f"{market}{code}"
        adjust = ADJUST_MAP[adjust_type]
        end = datetime.now(self._zone).date()
        lookback_days = max(45, int(count * 1.8) + 365)
        start = end - timedelta(days=lookback_days)

        loaders: List[Tuple[str, Callable[[], pd.DataFrame], float]] = []
        if security_type == "STOCK" and market in {"sh", "sz"}:
            loaders.append(
                (
                    "AKShare新浪A股日K",
                    lambda: ak.stock_zh_a_daily(
                        symbol=public_symbol,
                        start_date=f"{start:%Y%m%d}",
                        end_date=f"{end:%Y%m%d}",
                        adjust=adjust,
                    ),
                    1.0,
                )
            )
        loaders.append(
            (
                "AKShare腾讯日K",
                lambda: ak.stock_zh_a_hist_tx(
                    symbol=public_symbol,
                    start_date=f"{start:%Y%m%d}",
                    end_date=f"{end:%Y%m%d}",
                    adjust=adjust,
                    timeout=12,
                ),
                1.0,
            )
        )
        if security_type == "ETF":
            loaders.append(
                (
                    "AKShare东方财富ETF日K",
                    lambda: ak.fund_etf_hist_em(
                        symbol=code,
                        period="daily",
                        start_date=f"{start:%Y%m%d}",
                        end_date=f"{end:%Y%m%d}",
                        adjust=adjust,
                    ),
                    100.0,
                )
            )
        else:
            loaders.append(
                (
                    "AKShare东方财富A股日K",
                    lambda: ak.stock_zh_a_hist(
                        symbol=code,
                        period="daily",
                        start_date=f"{start:%Y%m%d}",
                        end_date=f"{end:%Y%m%d}",
                        adjust=adjust,
                    ),
                    100.0,
                )
            )

        failures = []
        best_result: Optional[Dict[str, Any]] = None
        best_latest: Optional[date] = None
        seek_latest = self._should_seek_latest_bar(end)
        for source, loader, volume_multiplier in loaders:
            try:
                self._throttle()
                frame = self._with_retries(loader)
                normalized = self._normalize_daily_frame(
                    frame, volume_multiplier
                )
                if normalized.empty:
                    raise SecuritySyncDataError(source + "返回空数据")
                latest = normalized["交易日期"].max().date()
                current_result = self._daily_result(
                    symbol=symbol,
                    security_type=security_type,
                    adjust_type=adjust_type,
                    source=source,
                    frame=normalized,
                    count=count,
                )
                if best_latest is None or latest > best_latest:
                    best_latest = latest
                    best_result = current_result
                if not seek_latest or latest >= end:
                    return current_result
            except Exception as exc:
                failures.append(f"{source}:{type(exc).__name__}")
        if best_result is not None:
            return self._append_closed_intraday_bar(
                best_result,
                symbol,
                security_type,
                adjust_type,
                end,
                count,
                force_refresh,
            )
        raise SecuritySyncDataError(
            "全部AKShare日K来源均不可用（" + "，".join(failures) + "）"
        )

    def _should_seek_latest_bar(self, target_date: date) -> bool:
        now = datetime.now(self._zone)
        return (
            target_date == now.date()
            and target_date.weekday() < 5
            and now.time() >= day_time(15, 30)
        )

    def _append_closed_intraday_bar(
        self,
        result: Dict[str, Any],
        symbol: str,
        security_type: str,
        adjust_type: str,
        target_date: date,
        count: int,
        force_refresh: bool,
    ) -> Dict[str, Any]:
        if adjust_type != "forward" or not self._should_seek_latest_bar(target_date):
            return result
        items = list(result.get("items") or [])
        if items and items[-1].get("tradeDate") == str(target_date):
            return result
        try:
            snapshot = MARKET_DATA_SERVICE.snapshot(
                symbol=symbol,
                security_type=security_type,
                period="1",
                trade_date=None,
                force_refresh=force_refresh,
            )
        except Exception:
            return result
        bar = snapshot.get("intradayDailyK") or {}
        if (
            snapshot.get("marketStatus") != "CLOSED"
            or bool(snapshot.get("stale"))
            or not bool(bar.get("closed"))
            or bar.get("tradeDate") != str(target_date)
            or not self._valid_daily_bar(bar)
        ):
            return result

        previous_close = number(bar.get("prevClose"))
        historical_close = number(items[-1].get("closePrice")) if items else None
        if (
            previous_close is None
            or historical_close is None
            or abs(previous_close - historical_close)
            / max(0.01, abs(historical_close)) > 0.015
        ):
            warnings = list(result.get("warnings") or [])
            warnings.append("收盘分钟K与前复权历史价格不连续，疑似除权日，未自动拼接当天日K")
            result["warnings"] = warnings
            return result

        timestamp = int(
            datetime.combine(
                target_date, day_time.min, tzinfo=self._zone
            ).timestamp()
            * 1000
        )
        completed = {
            "tradeDate": str(target_date),
            "openPrice": number(bar.get("openPrice")),
            "highPrice": number(bar.get("highPrice")),
            "lowPrice": number(bar.get("lowPrice")),
            "closePrice": number(bar.get("closePrice")),
            "prevClose": previous_close,
            "volume": int(bar["volume"]) if bar.get("volume") is not None else None,
            "amount": number(bar.get("amount")),
            "timestamp": timestamp,
        }
        items = [item for item in items if item.get("tradeDate") != str(target_date)]
        items.append(completed)
        result["items"] = items[-count:]
        result["source"] = str(result.get("source") or "AKShare") + "+收盘分钟聚合"
        warnings = list(result.get("warnings") or [])
        warnings.append("官方历史日K尚未更新，已使用当日完整分钟行情聚合收盘日K")
        result["warnings"] = warnings
        return result

    @staticmethod
    def _valid_daily_bar(bar: Dict[str, Any]) -> bool:
        open_price = number(bar.get("openPrice"))
        high_price = number(bar.get("highPrice"))
        low_price = number(bar.get("lowPrice"))
        close_price = number(bar.get("closePrice"))
        if any(value is None or value <= 0 for value in [open_price, high_price, low_price, close_price]):
            return False
        return high_price >= max(open_price, close_price) and low_price <= min(open_price, close_price)

    @staticmethod
    def _normalize_stock_universe(frame: pd.DataFrame) -> List[Dict[str, Any]]:
        if frame is None or frame.empty or not {"code", "name"}.issubset(frame.columns):
            return []
        result = []
        for _, row in frame.iterrows():
            code = str(row["code"]).zfill(6)
            if not re.fullmatch(r"\d{6}", code):
                continue
            market = (
                "SH" if code.startswith(("5", "6", "9"))
                else "BJ" if code.startswith(("4", "8"))
                else "SZ"
            )
            result.append(
                {
                    "symbol": f"{code}.{market}",
                    "code": code,
                    "name": str(row["name"]),
                    "type": "STOCK",
                    "exchange": market,
                    "region": "CN",
                    "listingDate": None,
                }
            )
        return result

    @staticmethod
    def _normalize_etf_universe(frame: pd.DataFrame) -> List[Dict[str, Any]]:
        if frame is None or frame.empty or not {"代码", "名称"}.issubset(frame.columns):
            return []
        result = []
        for _, row in frame.iterrows():
            raw = str(row["代码"]).strip().lower()
            match = re.fullmatch(r"(sh|sz)(\d{6})", raw)
            if match is None:
                continue
            market = match.group(1).upper()
            code = match.group(2)
            result.append(
                {
                    "symbol": f"{code}.{market}",
                    "code": code,
                    "name": str(row["名称"]),
                    "type": "ETF",
                    "exchange": market,
                    "region": "CN",
                    "listingDate": None,
                }
            )
        return result

    @staticmethod
    def _normalize_daily_frame(
        frame: pd.DataFrame, volume_multiplier: float
    ) -> pd.DataFrame:
        if frame is None or frame.empty:
            return pd.DataFrame()
        result = frame.rename(
            columns={
                "date": "交易日期",
                "日期": "交易日期",
                "open": "开盘",
                "close": "收盘",
                "high": "最高",
                "low": "最低",
                "prevclose": "昨收",
                "volume": "成交量",
                "amount": "成交额",
            }
        ).copy()
        required = {"交易日期", "开盘", "收盘", "最高", "最低"}
        if not required.issubset(result.columns):
            return pd.DataFrame()
        if "成交量" not in result.columns:
            result["成交量"] = None
        if "成交额" not in result.columns:
            result["成交额"] = None
        result["交易日期"] = pd.to_datetime(
            result["交易日期"], errors="coerce"
        )
        for column in ["开盘", "收盘", "最高", "最低", "成交量", "成交额"]:
            result[column] = pd.to_numeric(result[column], errors="coerce")
        if "昨收" in result.columns:
            result["昨收"] = pd.to_numeric(result["昨收"], errors="coerce")
        else:
            result["昨收"] = result["收盘"].shift(1)
        result["成交量"] = result["成交量"] * volume_multiplier
        return (
            result.dropna(subset=["交易日期", "开盘", "收盘", "最高", "最低"])
            .sort_values("交易日期")
            .drop_duplicates(subset=["交易日期"], keep="last")
        )

    def _daily_result(
        self,
        symbol: str,
        security_type: str,
        adjust_type: str,
        source: str,
        frame: pd.DataFrame,
        count: int,
    ) -> Dict[str, Any]:
        selected = frame.tail(count)
        items = []
        for _, row in selected.iterrows():
            trade_date = row["交易日期"].date()
            timestamp = int(
                datetime.combine(
                    trade_date, day_time.min, tzinfo=self._zone
                ).timestamp()
                * 1000
            )
            volume = number(row["成交量"])
            items.append(
                {
                    "tradeDate": str(trade_date),
                    "openPrice": number(row["开盘"]),
                    "highPrice": number(row["最高"]),
                    "lowPrice": number(row["最低"]),
                    "closePrice": number(row["收盘"]),
                    "prevClose": number(row["昨收"]),
                    "volume": None if volume is None else int(round(volume)),
                    "amount": number(row["成交额"]),
                    "timestamp": timestamp,
                }
            )
        return {
            "provider": "AKShare",
            "source": source,
            "symbol": symbol,
            "securityType": security_type,
            "adjustType": adjust_type,
            "dataTime": iso_datetime(datetime.now(self._zone)),
            "items": items,
            "warnings": [],
        }

    def _throttle(self) -> None:
        delay = CONFIG.market.security_sync_delay_millis / 1000.0
        with self._request_lock:
            elapsed = time.monotonic() - self._last_request_at
            if elapsed < delay:
                time.sleep(delay - elapsed)
            self._last_request_at = time.monotonic()

    @staticmethod
    def _with_retries(loader: Callable[[], pd.DataFrame]) -> pd.DataFrame:
        last_error: Optional[Exception] = None
        for attempt in range(2):
            try:
                return loader()
            except Exception as exc:
                last_error = exc
                if attempt == 0:
                    time.sleep(0.35)
        if last_error is not None:
            raise last_error
        return pd.DataFrame()

    def _cached(
        self,
        key: str,
        ttl: int,
        force_refresh: bool,
        loader: Callable[[], Dict[str, Any]],
    ) -> Dict[str, Any]:
        if not force_refresh:
            with self._cache_lock:
                cached = self._cache.get(key)
                if cached is not None and cached.expires_at > time.monotonic():
                    result = copy.deepcopy(cached.value)
                    result["cacheStatus"] = "HIT"
                    return result
        value = loader()
        value["cacheStatus"] = "MISS"
        with self._cache_lock:
            self._cache[key] = CacheEntry(
                expires_at=time.monotonic() + ttl,
                value=copy.deepcopy(value),
            )
        return value


SECURITY_SYNC_DATA_SERVICE = SecuritySyncDataService()
