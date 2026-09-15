from __future__ import annotations

import logging
import math
import threading
import time
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass
from datetime import date, datetime, time as day_time, timedelta
from typing import Any, Dict, List, Optional, Tuple
from zoneinfo import ZoneInfo

import akshare as ak
import pandas as pd
import requests

from app.config import CONFIG


SUPPORTED_PERIODS = {"1", "5", "15", "30", "60"}
SUPPORTED_TYPES = {"STOCK", "ETF", "CONVERTIBLE_BOND"}
LOGGER = logging.getLogger(__name__)


class MarketDataError(RuntimeError):
    pass


@dataclass
class CacheEntry:
    expires_at: float
    value: Dict[str, Any]


class MarketDataService:
    """Fetch one security at a time and normalize AKShare fields for Java."""

    def __init__(self) -> None:
        self._cache: Dict[Tuple[str, str, str, Optional[str]], CacheEntry] = {}
        self._quote_detail_cache: Dict[str, CacheEntry] = {}
        self._lock = threading.Lock()
        # Collapse concurrent cache misses for the same snapshot into one
        # upstream request. Striped locks avoid an ever-growing lock map.
        self._refresh_locks = [threading.Lock() for _ in range(64)]
        self._background_refreshing = set()
        self._zone = ZoneInfo(CONFIG.market.timezone)

    def snapshot(
        self,
        symbol: str,
        security_type: str,
        period: str,
        trade_date: Optional[str],
        force_refresh: bool,
    ) -> Dict[str, Any]:
        code, normalized_symbol = normalize_symbol(symbol)
        normalized_type = security_type.strip().upper()
        if normalized_type not in SUPPORTED_TYPES:
            raise MarketDataError("securityType only supports STOCK, ETF or CONVERTIBLE_BOND")
        if period not in SUPPORTED_PERIODS:
            raise MarketDataError("period only supports 1, 5, 15, 30 or 60 minutes")
        requested_date = parse_trade_date(trade_date)
        cache_key = (normalized_symbol, normalized_type, period, trade_date)
        cache_entry_before = self._get_cache_entry(cache_key, allow_expired=True)
        now = time.monotonic()
        if not force_refresh and cache_entry_before is not None:
            remaining = cache_entry_before.expires_at - now
            if remaining > 0:
                if remaining <= CONFIG.market.refresh_ahead_seconds:
                    self._start_background_refresh(
                        cache_key, normalized_symbol, normalized_type, period, trade_date
                    )
                return with_cache_status(cache_entry_before.value, "HIT")
            if -remaining <= CONFIG.market.stale_while_refresh_seconds:
                self._start_background_refresh(
                    cache_key, normalized_symbol, normalized_type, period, trade_date
                )
                return self._as_refreshing_snapshot(cache_entry_before.value)

        refresh_lock = self._refresh_locks[hash(cache_key) % len(self._refresh_locks)]
        with refresh_lock:
            cache_entry_after = self._get_cache_entry(cache_key, allow_expired=True)
            # Another request refreshed this key while this request waited.
            # Reuse it even for simultaneous forceRefresh requests.
            if cache_entry_after is not None and cache_entry_after is not cache_entry_before:
                return with_cache_status(cache_entry_after.value, "HIT")
            if (
                not force_refresh
                and cache_entry_after is not None
                and cache_entry_after.expires_at > time.monotonic()
            ):
                return with_cache_status(cache_entry_after.value, "HIT")

            try:
                # The two calls use independent upstreams, so run them concurrently.
                with ThreadPoolExecutor(max_workers=2) as executor:
                    minute_future = executor.submit(
                        self._fetch_minutes,
                        code,
                        normalized_type,
                        period,
                        requested_date,
                    )
                    detail_future = executor.submit(
                        self._load_quote_details,
                        code,
                        normalized_type,
                        force_refresh,
                    )
                    frame = minute_future.result()
                    quote_details, quote_detail_warning = detail_future.result()
                result = self._build_snapshot(
                    frame,
                    normalized_symbol,
                    normalized_type,
                    period,
                    requested_date,
                    quote_details,
                    quote_detail_warning,
                )
            except MarketDataError:
                raise
            except Exception as exc:
                stale = self._get_cache(cache_key, allow_expired=True)
                if stale is not None:
                    stale = dict(stale)
                    stale["stale"] = True
                    stale["warnings"] = list(stale.get("warnings") or []) + [
                        "AKShare upstream refresh failed; cached data is returned"
                    ]
                    return with_cache_status(stale, "STALE")
                raise MarketDataError("分钟行情数据源暂时无法连接，请稍后重试") from exc

            result["cacheStatus"] = "MISS"
            self._put_cache(cache_key, result)
            return result

    def _start_background_refresh(
        self,
        cache_key: Tuple[str, str, str, Optional[str]],
        symbol: str,
        security_type: str,
        period: str,
        trade_date: Optional[str],
    ) -> None:
        with self._lock:
            if cache_key in self._background_refreshing:
                return
            self._background_refreshing.add(cache_key)
        worker = threading.Thread(
            target=self._run_background_refresh,
            args=(cache_key, symbol, security_type, period, trade_date),
            name=f"market-refresh-{symbol}-{period}",
            daemon=True,
        )
        try:
            worker.start()
        except RuntimeError:
            with self._lock:
                self._background_refreshing.discard(cache_key)
            raise

    def _run_background_refresh(
        self,
        cache_key: Tuple[str, str, str, Optional[str]],
        symbol: str,
        security_type: str,
        period: str,
        trade_date: Optional[str],
    ) -> None:
        try:
            self.snapshot(symbol, security_type, period, trade_date, True)
        except Exception as exc:
            LOGGER.warning(
                "Background minute refresh failed for %s period %s: %s",
                symbol,
                period,
                exc,
            )
        finally:
            with self._lock:
                self._background_refreshing.discard(cache_key)

    @staticmethod
    def _as_refreshing_snapshot(value: Dict[str, Any]) -> Dict[str, Any]:
        result = dict(value)
        result["stale"] = True
        result["cacheStatus"] = "REFRESHING"
        result["warnings"] = list(result.get("warnings") or []) + [
            "行情正在后台刷新，当前展示最近一次缓存"
        ]
        return result

    def _fetch_minutes(
        self,
        code: str,
        security_type: str,
        period: str,
        requested_date: Optional[date],
    ) -> pd.DataFrame:
        if security_type == "CONVERTIBLE_BOND":
            try:
                frame = self._fetch_sina_minutes(code, period)
                return self._normalize_minute_frame(
                    frame, "SINA_CONVERTIBLE_BOND"
                )
            except Exception as exc:
                raise MarketDataError(
                    "新浪可转债分钟行情暂时无法连接"
                ) from exc

        target = requested_date or datetime.now(self._zone).date()
        start = (
            target
            if requested_date is None
            else target - timedelta(days=CONFIG.market.lookback_days)
        )
        start_text = f"{start:%Y-%m-%d} 00:00:00"
        end_text = f"{target:%Y-%m-%d} 23:59:59"

        # The Sina endpoint is much faster for current A-share and ETF minutes.
        # Keep Eastmoney as the fallback and as the historical/BSE source.
        if requested_date is None and not code.startswith(("4", "8")):
            try:
                frame = self._fetch_sina_minutes(code, period)
                return self._normalize_minute_frame(frame, "SINA_PUBLIC")
            except Exception:
                live_source_warning = "新浪分钟行情连接失败，已自动切换东方财富公开行情"
        else:
            live_source_warning = None

        try:
            if security_type == "ETF":
                frame = ak.fund_etf_hist_min_em(
                    symbol=code,
                    start_date=start_text,
                    end_date=end_text,
                    period=period,
                    adjust="",
                )
            else:
                frame = ak.stock_zh_a_hist_min_em(
                    symbol=code,
                    start_date=start_text,
                    end_date=end_text,
                    period=period,
                    adjust="",
                )
            return self._normalize_minute_frame(
                frame, "EASTMONEY_PUBLIC", live_source_warning
            )
        except Exception:
            try:
                frame = self._fetch_sina_minutes(code, period)
                return self._normalize_minute_frame(
                    frame,
                    "SINA_PUBLIC",
                    "东方财富分钟行情连接失败，已自动切换新浪公开行情",
                )
            except Exception as sina_error:
                raise MarketDataError(
                    "新浪和东方财富分钟行情均暂时无法连接"
                ) from sina_error

    @staticmethod
    def _normalize_minute_frame(
        frame: pd.DataFrame,
        source: str,
        source_warning: Optional[str] = None,
    ) -> pd.DataFrame:
        if frame is None or frame.empty:
            return pd.DataFrame()
        required = {"时间", "开盘", "收盘", "最高", "最低", "成交量", "成交额"}
        if not required.issubset(frame.columns):
            missing = ",".join(sorted(required.difference(frame.columns)))
            raise MarketDataError(
                "AKShare minute fields are incomplete: " + missing
            )
        result = frame.copy()
        result.attrs["source"] = source
        if source_warning:
            result.attrs["source_warning"] = source_warning
        result["时间"] = pd.to_datetime(result["时间"], errors="coerce")
        for column in ["开盘", "收盘", "最高", "最低", "成交量", "成交额"]:
            result[column] = pd.to_numeric(result[column], errors="coerce")
        return result.dropna(
            subset=["时间", "开盘", "收盘", "最高", "最低"]
        )
    @staticmethod
    def _fetch_sina_minutes(code: str, period: str) -> pd.DataFrame:
        if code.startswith(("4", "8")):
            raise MarketDataError("新浪分钟行情暂不支持北交所标的")
        prefix = "sh" if code.startswith(("5", "6", "9")) else "sz"
        frame = ak.stock_zh_a_minute(
            symbol=f"{prefix}{code}", period=period, adjust=""
        )
        if frame is None or frame.empty:
            return pd.DataFrame()
        required = {"day", "open", "high", "low", "close", "volume", "amount"}
        if not required.issubset(frame.columns):
            raise MarketDataError("新浪分钟行情字段不完整")
        result = frame.rename(
            columns={
                "day": "时间",
                "open": "开盘",
                "high": "最高",
                "low": "最低",
                "close": "收盘",
                "volume": "成交量",
                "amount": "成交额",
            }
        )[["时间", "开盘", "收盘", "最高", "最低", "成交量", "成交额"]]
        result["成交量"] = pd.to_numeric(result["成交量"], errors="coerce") / 100
        return result

    def _build_snapshot(
        self,
        frame: pd.DataFrame,
        symbol: str,
        security_type: str,
        period: str,
        requested_date: Optional[date],
        quote_details: Optional[Dict[str, Any]] = None,
        quote_detail_warning: Optional[str] = None,
    ) -> Dict[str, Any]:
        now = datetime.now(self._zone)
        quote_details = dict(quote_details or {})
        source = frame.attrs.get("source", "EASTMONEY_PUBLIC")
        source_warning = frame.attrs.get("source_warning")
        frame = filter_trading_session_rows(frame)
        warnings: List[str] = []
        if source_warning:
            warnings.append(source_warning)
        if quote_detail_warning:
            warnings.append(quote_detail_warning)
        if frame.empty:
            return self._empty_snapshot(
                symbol, security_type, period, now, "NO_DATA"
            )

        frame = frame.sort_values("时间")
        frame["交易日"] = frame["时间"].dt.date
        available_dates = sorted(frame["交易日"].dropna().unique())
        target_date = requested_date or now.date()
        target_rows = frame[frame["交易日"] == target_date]
        latest_available_date = available_dates[-1]
        quote_rows = (
            target_rows
            if not target_rows.empty
            else frame[frame["交易日"] == latest_available_date]
        )
        if target_rows.empty:
            warnings.append(
                f"No minute bars for {target_date}; latest quote date is "
                f"{latest_available_date}"
            )

        previous_dates = [item for item in available_dates if item < target_date]
        previous_close = number(quote_details.pop("prevClose", None))
        if previous_dates:
            previous_rows = frame[frame["交易日"] == previous_dates[-1]]
            if not previous_rows.empty:
                previous_close = number(previous_rows.iloc[-1]["收盘"])

        quote = self._build_quote(quote_rows, previous_close, now, period)
        quote.update(quote_details)
        quote["limitOrderRatio"] = limit_order_ratio(quote)
        market_status = resolve_market_status(target_date, now)
        target_rows.attrs["period"] = period
        minute_bars = self._minute_bars(target_rows)
        daily_bar = self._daily_bar(
            target_rows, target_date, previous_close, market_status
        )
        if market_status not in {"TRADING_AM", "TRADING_PM"} and latest_available_date == now.date():
            quote["delayedFlag"] = False
        if latest_available_date < now.date():
            quote["delayedFlag"] = True

        return {
            "provider": "AKShare",
            "source": source,
            "symbol": symbol,
            "securityType": security_type,
            "period": period,
            "marketStatus": market_status,
            "dataDate": str(target_date),
            "fetchedAt": iso_datetime(now),
            "stale": bool(quote.get("delayedFlag")),
            "quote": quote,
            "intradayDailyK": daily_bar,
            "minuteBars": minute_bars,
            "warnings": warnings,
        }

    def _build_quote(
        self,
        rows: pd.DataFrame,
        previous_close: Optional[float],
        now: datetime,
        period: str,
    ) -> Dict[str, Any]:
        if rows.empty:
            return {}
        first = rows.iloc[0]
        last = rows.iloc[-1]
        last_price = number(last["收盘"])
        change_amount = subtract(last_price, previous_close)
        change_pct = divide(change_amount, previous_close)
        source_quote_time = last["时间"].to_pydatetime().replace(tzinfo=self._zone)
        # Sina labels the currently forming bar with its end time. Use the
        # fetch time as the quote timestamp while retaining the raw bar time
        # in sourceTimestamp; otherwise a 5-minute bar looks several minutes
        # into the future and Java rejects it as invalid.
        future_tolerance = timedelta(minutes=period_minutes(period), seconds=30)
        quote_time = (
            now
            if now < source_quote_time <= now + future_tolerance
            else source_quote_time
        )
        return {
            "lastPrice": last_price,
            "prevClose": previous_close,
            "openPrice": number(first["开盘"]),
            "highPrice": number(rows["最高"].max()),
            "lowPrice": number(rows["最低"].min()),
            "volume": volume_in_shares(rows["成交量"].sum()),
            "amount": number(rows["成交额"].sum()),
            "changeAmount": change_amount,
            "changePct": change_pct,
            "quoteTime": iso_datetime(quote_time),
            "sourceTimestamp": int(source_quote_time.timestamp() * 1000),
            "delayedFlag": quote_is_delayed(source_quote_time, now, period),
        }

    def _load_quote_details(
        self, code: str, security_type: str, force_refresh: bool
    ) -> Tuple[Dict[str, Any], Optional[str]]:
        """Load previous close and optional valuation fields from a single quote."""
        if security_type == "CONVERTIBLE_BOND":
            return {}, None
        cached = self._get_quote_detail_cache(code)
        if cached is not None and not force_refresh:
            return cached, None
        try:
            value = self._fetch_stock_quote_details(code)
            self._put_quote_detail_cache(code, value)
            return value, None
        except Exception:
            stale = self._get_quote_detail_cache(code, allow_expired=True)
            if stale is not None:
                return stale, "估值行情刷新失败，当前展示最近一次缓存"
            return {}, "盘口补充行情暂不可用，昨收、换手率和估值字段可能显示为--"

    @classmethod
    def _fetch_stock_quote_details(cls, code: str) -> Dict[str, Any]:
        try:
            return cls._fetch_eastmoney_quote_details(code)
        except Exception:
            return cls._fetch_tencent_quote_details(code)

    @staticmethod
    def _fetch_eastmoney_quote_details(code: str) -> Dict[str, Any]:
        market_code = 1 if code.startswith(("5", "6", "9")) else 0
        response = requests.get(
            "https://push2.eastmoney.com/api/qt/stock/get",
            params={
                "fltt": "2",
                "invt": "2",
                "fields": "f60,f168,f164,f116,f117,f51,f52,f19,f20,f39,f40",
                "secid": f"{market_code}.{code}",
            },
            timeout=(1, 2),
        )
        response.raise_for_status()
        data = (response.json() or {}).get("data")
        if not isinstance(data, dict):
            raise MarketDataError("东方财富单股估值行情为空")
        return {
            "prevClose": number(data.get("f60")),
            "turnoverRate": number(data.get("f168")),
            "peTtm": number(data.get("f164")),
            "totalMarketValue": number(data.get("f116")),
            "floatMarketValue": number(data.get("f117")),
            "upperLimitPrice": number(data.get("f51")),
            "lowerLimitPrice": number(data.get("f52")),
            "bid1Price": number(data.get("f19")),
            "bid1Volume": volume_in_shares(data.get("f20")),
            "ask1Price": number(data.get("f39")),
            "ask1Volume": volume_in_shares(data.get("f40")),
        }

    @staticmethod
    def _fetch_tencent_quote_details(code: str) -> Dict[str, Any]:
        if code.startswith(("4", "8")):
            prefix = "bj"
        elif code.startswith(("5", "6", "9")):
            prefix = "sh"
        else:
            prefix = "sz"
        response = requests.get(
            "https://qt.gtimg.cn/q=" + prefix + code, timeout=(1, 2)
        )
        response.raise_for_status()
        text = response.content.decode("gbk", errors="replace")
        first_quote = text.find('"')
        last_quote = text.rfind('"')
        if first_quote < 0 or last_quote <= first_quote:
            raise MarketDataError("腾讯单股估值行情为空")
        fields = text[first_quote + 1:last_quote].split("~")
        if len(fields) <= 45 or fields[2] != code:
            raise MarketDataError("腾讯单股估值行情字段不完整")
        float_market_value = number(fields[44])
        total_market_value = number(fields[45])
        return {
            "prevClose": number(fields[4]),
            "turnoverRate": number(fields[38]),
            "peTtm": number(fields[39]),
            "totalMarketValue": (
                total_market_value * 100_000_000
                if total_market_value is not None else None
            ),
            "floatMarketValue": (
                float_market_value * 100_000_000
                if float_market_value is not None else None
            ),
        }

    @staticmethod
    def _minute_bars(rows: pd.DataFrame) -> List[Dict[str, Any]]:
        result: List[Dict[str, Any]] = []
        for _, row in rows.iterrows():
            bar_end = row["时间"].to_pydatetime()
            period = int(str(rows.attrs.get("period", "1")))
            bar_start = bar_end - timedelta(minutes=period)
            if bar_end.time() >= day_time(13, 0) and bar_start.time() < day_time(13, 0):
                bar_start = bar_end.replace(hour=13, minute=0, second=0, microsecond=0)
            end_text = bar_end.strftime("%Y-%m-%d %H:%M:%S")
            result.append(
                {
                    "time": end_text,
                    "barStart": bar_start.strftime("%Y-%m-%d %H:%M:%S"),
                    "barEnd": end_text,
                    "eventTime": end_text,
                    "availableTime": end_text,
                    "openPrice": number(row["开盘"]),
                    "highPrice": number(row["最高"]),
                    "lowPrice": number(row["最低"]),
                    "closePrice": number(row["收盘"]),
                    "volume": volume_in_shares(row["成交量"]),
                    "amount": number(row["成交额"]),
                }
            )
        return result

    @staticmethod
    def _daily_bar(
        rows: pd.DataFrame,
        trade_date: date,
        previous_close: Optional[float],
        market_status: str,
    ) -> Optional[Dict[str, Any]]:
        if rows.empty:
            return None
        first = rows.iloc[0]
        last = rows.iloc[-1]
        return {
            "tradeDate": str(trade_date),
            "openPrice": number(first["开盘"]),
            "highPrice": number(rows["最高"].max()),
            "lowPrice": number(rows["最低"].min()),
            "closePrice": number(last["收盘"]),
            "prevClose": previous_close,
            "volume": volume_in_shares(rows["成交量"].sum()),
            "amount": number(rows["成交额"].sum()),
            "closed": market_status == "CLOSED",
        }

    @staticmethod
    def _empty_snapshot(
        symbol: str,
        security_type: str,
        period: str,
        now: datetime,
        status: str,
    ) -> Dict[str, Any]:
        return {
            "provider": "AKShare",
            "source": "NO_DATA",
            "symbol": symbol,
            "securityType": security_type,
            "period": period,
            "marketStatus": status,
            "dataDate": str(now.date()),
            "fetchedAt": iso_datetime(now),
            "stale": True,
            "quote": None,
            "intradayDailyK": None,
            "minuteBars": [],
            "warnings": ["AKShare did not return minute bars for this security"],
        }

    def _get_cache(
        self,
        key: Tuple[str, str, str, Optional[str]],
        allow_expired: bool = False,
    ) -> Optional[Dict[str, Any]]:
        entry = self._get_cache_entry(key, allow_expired)
        return None if entry is None else entry.value

    def _get_cache_entry(
        self,
        key: Tuple[str, str, str, Optional[str]],
        allow_expired: bool = False,
    ) -> Optional[CacheEntry]:
        with self._lock:
            entry = self._cache.get(key)
            if entry is None:
                return None
            if not allow_expired and entry.expires_at <= time.monotonic():
                return None
            return entry

    def _put_cache(
        self,
        key: Tuple[str, str, str, Optional[str]],
        value: Dict[str, Any],
    ) -> None:
        with self._lock:
            self._cache[key] = CacheEntry(
                expires_at=time.monotonic() + CONFIG.market.cache_seconds,
                value=value,
            )

    def _get_quote_detail_cache(
        self, code: str, allow_expired: bool = False
    ) -> Optional[Dict[str, Any]]:
        with self._lock:
            entry = self._quote_detail_cache.get(code)
            if entry is None:
                return None
            if not allow_expired and entry.expires_at <= time.monotonic():
                return None
            return entry.value

    def _put_quote_detail_cache(self, code: str, value: Dict[str, Any]) -> None:
        with self._lock:
            self._quote_detail_cache[code] = CacheEntry(
                expires_at=(
                    time.monotonic() + CONFIG.market.quote_detail_cache_seconds
                ),
                value=value,
            )



def with_cache_status(value: Dict[str, Any], status: str) -> Dict[str, Any]:
    result = dict(value)
    result["cacheStatus"] = status
    return result
def filter_trading_session_rows(frame: pd.DataFrame) -> pd.DataFrame:
    """Keep only official continuous-auction periods for supported exchange instruments."""
    if frame.empty or "时间" not in frame.columns:
        return frame
    times = frame["时间"].dt.time
    morning = (times >= day_time(9, 30)) & (times <= day_time(11, 30))
    afternoon = (times >= day_time(13, 0)) & (times <= day_time(15, 0))
    return frame[morning | afternoon].copy()

def normalize_symbol(symbol: str) -> Tuple[str, str]:
    raw = (symbol or "").strip().upper()
    parts = raw.split(".")
    code = parts[0]
    if not code.isdigit() or len(code) != 6:
        raise MarketDataError(
            "symbol must contain a six-digit A-share or ETF code"
        )
    if len(parts) > 1 and parts[1] in {"SH", "SZ", "BJ"}:
        market = parts[1]
    elif code.startswith(("4", "8", "92")):
        market = "BJ"
    elif code.startswith(("5", "6", "9")):
        market = "SH"
    else:
        market = "SZ"
    return code, f"{code}.{market}"


def parse_trade_date(value: Optional[str]) -> Optional[date]:
    if not value:
        return None
    try:
        return date.fromisoformat(value)
    except ValueError as exc:
        raise MarketDataError("tradeDate must use yyyy-MM-dd") from exc


def resolve_market_status(trade_date: date, now: datetime) -> str:
    if trade_date != now.date() or now.weekday() >= 5:
        return "CLOSED"
    current = now.time().replace(tzinfo=None)
    if current < day_time(9, 15):
        return "PRE_OPEN"
    if current < day_time(9, 20):
        return "AUCTION_CANCELABLE"
    if current < day_time(9, 25):
        return "AUCTION_LOCKED"
    if current < day_time(9, 30):
        return "PRE_OPEN_WAIT"
    if current <= day_time(11, 30):
        return "TRADING_AM"
    if current < day_time(13, 0):
        return "LUNCH_BREAK"
    if current <= day_time(15, 0):
        return "TRADING_PM"
    return "CLOSED"


def period_minutes(value: str) -> int:
    try:
        return max(1, int(value))
    except (TypeError, ValueError):
        return 1


def quote_is_delayed(quote_time: datetime, now: datetime, period: str) -> bool:
    """Judge freshness using bar period plus public-source network grace."""
    minutes = period_minutes(period)
    maximum_age = timedelta(minutes=minutes, seconds=120)
    maximum_future = timedelta(minutes=minutes, seconds=30)
    return quote_time < now - maximum_age or quote_time > now + maximum_future


def number(value: Any) -> Optional[float]:
    if value is None or pd.isna(value):
        return None
    try:
        result = float(value)
    except (TypeError, ValueError):
        return None
    if not math.isfinite(result):
        return None
    return result


def volume_in_shares(value: Any) -> Optional[int]:
    numeric = number(value)
    return None if numeric is None else int(round(numeric * 100))


def limit_order_ratio(quote: Dict[str, Any]) -> Optional[float]:
    volume = number(quote.get("volume"))
    if volume is None or volume <= 0:
        return None
    last_price = number(quote.get("lastPrice"))
    upper = number(quote.get("upperLimitPrice"))
    lower = number(quote.get("lowerLimitPrice"))
    if last_price is None:
        return None
    tolerance = 0.001
    if upper is not None and last_price >= upper - tolerance:
        bid_volume = number(quote.get("bid1Volume"))
        return divide(bid_volume, volume)
    if lower is not None and last_price <= lower + tolerance:
        ask_volume = number(quote.get("ask1Volume"))
        return divide(ask_volume, volume)
    return None

def subtract(
    left: Optional[float], right: Optional[float]
) -> Optional[float]:
    return None if left is None or right is None else left - right


def divide(
    value: Optional[float], divisor: Optional[float]
) -> Optional[float]:
    return None if value is None or not divisor else value / divisor


def iso_datetime(value: datetime) -> str:
    return value.strftime("%Y-%m-%d %H:%M:%S")


MARKET_DATA_SERVICE = MarketDataService()
