from __future__ import annotations

import copy
import re
import threading
import time
from dataclasses import dataclass
from datetime import datetime, time as day_time, timedelta
from typing import Any, Callable, Dict, List, Optional, Tuple
from zoneinfo import ZoneInfo

import akshare as ak
import pandas as pd
import requests

from app.config import CONFIG
from app.market_service import filter_trading_session_rows, iso_datetime, number


SUPPORTED_PERIODS = {"intraday", "5d", "day", "week", "month"}
SUPPORTED_MINUTE_PERIODS = {"1", "5", "15", "30", "60"}
TENCENT_QUOTE_URL = "https://qt.gtimg.cn/q="


class IndexDataError(RuntimeError):
    pass


@dataclass(frozen=True)
class IndexDefinition:
    code: str
    name: str
    public_symbol: str

    @property
    def security_code(self) -> str:
        return self.code.split(".", 1)[0]


@dataclass
class CacheEntry:
    expires_at: float
    value: Dict[str, Any]


INDEX_DEFINITIONS = (
    IndexDefinition("000001.SH", "上证指数", "sh000001"),
    IndexDefinition("399001.SZ", "深证成指", "sz399001"),
    IndexDefinition("399006.SZ", "创业板指", "sz399006"),
    IndexDefinition("000688.SH", "科创50", "sh000688"),
    IndexDefinition("000300.SH", "沪深300", "sh000300"),
    IndexDefinition("000016.SH", "上证50", "sh000016"),
    IndexDefinition("000905.SH", "中证500", "sh000905"),
    IndexDefinition("000852.SH", "中证1000", "sh000852"),
    IndexDefinition("000010.SH", "上证180", "sh000010"),
    IndexDefinition("399330.SZ", "深证100", "sz399330"),
    IndexDefinition("399673.SZ", "创业板50", "sz399673"),
    IndexDefinition("899050.BJ", "北证50", "bj899050"),
)


class IndexDataService:
    """Normalize major-index quotes and trends with stale-cache fallback."""

    def __init__(self) -> None:
        self._cache: Dict[str, CacheEntry] = {}
        self._daily_frames: Dict[str, CacheEntry] = {}
        self._lock = threading.Lock()
        self._zone = ZoneInfo(CONFIG.market.timezone)

    def quotes(self, force_refresh: bool = False) -> Dict[str, Any]:
        return self._load_cached(
            key="quotes",
            ttl=CONFIG.market.index_quote_cache_seconds,
            force_refresh=force_refresh,
            loader=self._load_quotes,
            error_message="指数实时行情暂时不可用",
        )

    def trend(
        self,
        code: str,
        period: str,
        limit: int = 180,
        force_refresh: bool = False,
    ) -> Dict[str, Any]:
        definition = self._find_definition(code)
        normalized_period = (period or "intraday").strip().lower()
        if definition is None:
            raise IndexDataError("不支持的指数代码")
        if normalized_period not in SUPPORTED_PERIODS:
            raise IndexDataError("period仅支持intraday、5d、day、week或month")
        safe_limit = max(1, min(int(limit), 2000))
        ttl = (
            CONFIG.market.index_quote_cache_seconds
            if normalized_period in {"intraday", "5d"}
            else CONFIG.market.index_history_cache_seconds
        )
        return self._load_cached(
            key=f"trend:{definition.code}:{normalized_period}:{safe_limit}",
            ttl=ttl,
            force_refresh=force_refresh,
            loader=lambda: self._load_trend(
                definition, normalized_period, safe_limit
            ),
            error_message="指数走势数据暂时不可用",
        )

    def snapshot(
        self,
        code: str,
        period: str = "1",
        force_refresh: bool = False,
    ) -> Dict[str, Any]:
        """Convert index minute data to the shared market snapshot contract."""
        safe_period = (period or "1").strip()
        if safe_period not in SUPPORTED_MINUTE_PERIODS:
            raise IndexDataError("period仅支持1、5、15、30或60分钟")
        definition = self._find_definition(code)
        if definition is None:
            raise IndexDataError("不支持的指数代码")
        trend = self.trend(
            code=definition.code,
            period="intraday",
            limit=2000,
            force_refresh=force_refresh,
        )
        points = self._aggregate_snapshot_points(
            list(trend.get("points") or []), int(safe_period)
        )
        now = datetime.now(self._zone)
        if not points:
            return {
                "provider": "AKShare",
                "source": trend.get("source") or "NO_DATA",
                "symbol": definition.code,
                "securityType": "INDEX",
                "period": safe_period,
                "marketStatus": "NO_DATA",
                "dataDate": str(now.date()),
                "fetchedAt": iso_datetime(now),
                "stale": True,
                "quote": None,
                "intradayDailyK": None,
                "minuteBars": [],
                "warnings": list(trend.get("warnings") or [])
                + ["指数分钟行情暂无有效数据"],
            }

        first = points[0]
        last = points[-1]
        previous_close = number(trend.get("prevClose"))
        last_price = number(last.get("closePrice"))
        change_amount = (
            None
            if last_price is None or previous_close is None
            else last_price - previous_close
        )
        change_pct = (
            None
            if change_amount is None or not previous_close
            else change_amount / previous_close * 100
        )
        data_date = str(last.get("time") or "")[:10] or str(now.date())
        market_status = self._market_status(now, data_date)
        total_volume = sum(number(item.get("volume")) or 0 for item in points)
        total_amount = sum(number(item.get("amount")) or 0 for item in points)
        quote_time = str(last.get("time") or trend.get("dataTime") or "")
        high_values = [
            number(item.get("highPrice"))
            for item in points
            if number(item.get("highPrice")) is not None
        ]
        low_values = [
            number(item.get("lowPrice"))
            for item in points
            if number(item.get("lowPrice")) is not None
        ]
        quote = {
            "lastPrice": last_price,
            "prevClose": previous_close,
            "openPrice": number(first.get("openPrice")),
            "highPrice": max(high_values) if high_values else None,
            "lowPrice": min(low_values) if low_values else None,
            "volume": int(round(total_volume)),
            "amount": total_amount,
            "changeAmount": change_amount,
            "changePct": change_pct,
            "quoteTime": quote_time,
            "sourceTimestamp": self._timestamp_millis(quote_time),
            "delayedFlag": data_date != str(now.date()),
        }
        return {
            "provider": "AKShare",
            "source": trend.get("source"),
            "symbol": definition.code,
            "securityType": "INDEX",
            "period": safe_period,
            "marketStatus": market_status,
            "dataDate": data_date,
            "fetchedAt": trend.get("dataTime") or iso_datetime(now),
            "stale": bool(trend.get("stale")) or quote["delayedFlag"],
            "quote": quote,
            "intradayDailyK": {
                "tradeDate": data_date,
                "openPrice": quote["openPrice"],
                "highPrice": quote["highPrice"],
                "lowPrice": quote["lowPrice"],
                "closePrice": last_price,
                "prevClose": previous_close,
                "volume": quote["volume"],
                "amount": quote["amount"],
                "closed": market_status == "CLOSED",
            },
            "minuteBars": [
                self._snapshot_bar(item, int(safe_period)) for item in points
            ],
            "warnings": list(trend.get("warnings") or []),
        }

    @staticmethod
    def _aggregate_snapshot_points(
        points: List[Dict[str, Any]], period: int
    ) -> List[Dict[str, Any]]:
        if period <= 1:
            return points
        groups: Dict[Tuple[str, str, int], List[Dict[str, Any]]] = {}
        for point in points:
            try:
                current = datetime.fromisoformat(str(point.get("time")))
            except (TypeError, ValueError):
                continue
            is_morning = current.hour < 12
            session = "AM" if is_morning else "PM"
            anchor_minutes = 9 * 60 + 30 if is_morning else 13 * 60
            minute_offset = max(
                0, current.hour * 60 + current.minute - anchor_minutes - 1
            )
            key = (str(current.date()), session, minute_offset // period)
            groups.setdefault(key, []).append(point)
        result = []
        for rows in groups.values():
            first = rows[0]
            last = rows[-1]
            high_values = [number(row.get("highPrice")) for row in rows]
            low_values = [number(row.get("lowPrice")) for row in rows]
            result.append(
                {
                    "time": last.get("time"),
                    "openPrice": number(first.get("openPrice")),
                    "closePrice": number(last.get("closePrice")),
                    "highPrice": max(value for value in high_values if value is not None),
                    "lowPrice": min(value for value in low_values if value is not None),
                    "volume": sum(number(row.get("volume")) or 0 for row in rows),
                    "amount": sum(number(row.get("amount")) or 0 for row in rows),
                }
            )
        return result

    @staticmethod
    def _snapshot_bar(point: Dict[str, Any], period: int) -> Dict[str, Any]:
        end = datetime.fromisoformat(str(point.get("time")))
        start = end - timedelta(minutes=period)
        if end.hour >= 13 and start.hour < 13:
            start = end.replace(hour=13, minute=0, second=0, microsecond=0)
        end_text = end.strftime("%Y-%m-%d %H:%M:%S")
        return {
            "time": end_text,
            "barStart": start.strftime("%Y-%m-%d %H:%M:%S"),
            "barEnd": end_text,
            "eventTime": end_text,
            "availableTime": end_text,
            "openPrice": number(point.get("openPrice")),
            "highPrice": number(point.get("highPrice")),
            "lowPrice": number(point.get("lowPrice")),
            "closePrice": number(point.get("closePrice")),
            "volume": int(round(number(point.get("volume")) or 0)),
            "amount": number(point.get("amount")),
        }

    @staticmethod
    def _timestamp_millis(value: str) -> Optional[int]:
        try:
            return int(datetime.fromisoformat(value).timestamp() * 1000)
        except (TypeError, ValueError):
            return None

    @staticmethod
    def _market_status(now: datetime, data_date: str) -> str:
        if data_date != str(now.date()) or now.weekday() >= 5:
            return "CLOSED"
        current = now.time()
        if day_time(9, 30) <= current <= day_time(11, 30):
            return "TRADING_AM"
        if day_time(13, 0) <= current <= day_time(15, 0):
            return "TRADING_PM"
        if day_time(11, 30) < current < day_time(13, 0):
            return "LUNCH_BREAK"
        return "PRE_OPEN" if current < day_time(9, 30) else "CLOSED"

    def _load_quotes(self) -> Dict[str, Any]:
        try:
            items = self._fetch_tencent_quotes()
            if not items:
                raise IndexDataError("腾讯指数行情返回空数据")
            source = "AKShare聚合行情（腾讯公开行情）"
        except Exception:
            items = self._fetch_sina_quotes()
            source = "AKShare聚合行情（新浪公开行情）"
        if not items:
            raise IndexDataError("指数实时行情返回空数据")
        returned_codes = {row["code"] for row in items}
        missing = [
            item.name for item in INDEX_DEFINITIONS if item.code not in returned_codes
        ]
        warnings = []
        if missing:
            warnings.append("暂未返回：" + "、".join(missing))
        return {
            "provider": "AKShare",
            "source": source,
            "dataTime": iso_datetime(datetime.now(self._zone)),
            "stale": False,
            "warnings": warnings,
            "items": items,
        }

    def _fetch_tencent_quotes(self) -> List[Dict[str, Any]]:
        symbols = ",".join(item.public_symbol for item in INDEX_DEFINITIONS)
        response = requests.get(
            TENCENT_QUOTE_URL + symbols,
            headers={
                "Referer": "https://gu.qq.com/",
                "User-Agent": "Mozilla/5.0 HengceQuant/1.0",
            },
            timeout=10,
        )
        response.raise_for_status()
        text = response.content.decode("gbk", errors="ignore")
        parsed: Dict[str, List[str]] = {}
        for symbol, payload in re.findall(
            r'v_([a-z]{2}\d{6})="([^"]*)"', text
        ):
            parsed[symbol.lower()] = payload.split("~")
        result = []
        for definition in INDEX_DEFINITIONS:
            fields = parsed.get(definition.public_symbol)
            if not fields or len(fields) < 38:
                continue
            high = number(fields[33])
            low = number(fields[34])
            previous_close = number(fields[4])
            transaction = fields[35].split("/")
            amount = number(transaction[2]) if len(transaction) >= 3 else None
            result.append(
                {
                    "code": definition.code,
                    "name": fields[1] or definition.name,
                    "lastPrice": number(fields[3]),
                    "changePct": number(fields[32]),
                    "changeAmount": number(fields[31]),
                    "openPrice": number(fields[5]),
                    "highPrice": high,
                    "lowPrice": low,
                    "prevClose": previous_close,
                    "amplitude": self._amplitude(high, low, previous_close),
                    "volume": number(fields[36]),
                    "amount": amount,
                    "quoteTime": self._parse_tencent_time(fields[30]),
                }
            )
        return result

    def _fetch_sina_quotes(self) -> List[Dict[str, Any]]:
        frame = ak.stock_zh_index_spot_sina()
        if frame is None or frame.empty:
            return []
        rows = {str(row["代码"]).lower(): row for _, row in frame.iterrows()}
        now = iso_datetime(datetime.now(self._zone))
        result = []
        for definition in INDEX_DEFINITIONS:
            row = rows.get(definition.public_symbol)
            if row is None:
                continue
            previous_close = number(row.get("昨收"))
            high = number(row.get("最高"))
            low = number(row.get("最低"))
            result.append(
                {
                    "code": definition.code,
                    "name": str(row.get("名称") or definition.name),
                    "lastPrice": number(row.get("最新价")),
                    "changePct": number(row.get("涨跌幅")),
                    "changeAmount": number(row.get("涨跌额")),
                    "openPrice": number(row.get("今开")),
                    "highPrice": high,
                    "lowPrice": low,
                    "prevClose": previous_close,
                    "amplitude": self._amplitude(high, low, previous_close),
                    "volume": number(row.get("成交量")),
                    "amount": number(row.get("成交额")),
                    "quoteTime": now,
                }
            )
        return result

    def _load_trend(
        self, definition: IndexDefinition, period: str, limit: int
    ) -> Dict[str, Any]:
        if period in {"intraday", "5d"}:
            return self._load_minute_trend(definition, period)
        return self._load_history_trend(definition, period, limit)

    def _load_minute_trend(
        self, definition: IndexDefinition, period: str
    ) -> Dict[str, Any]:
        source = "AKShare新浪分钟行情"
        try:
            frame = ak.stock_zh_a_minute(
                symbol=definition.public_symbol, period="1", adjust=""
            )
            frame = self._normalize_minute_frame(frame)
            if frame.empty:
                raise IndexDataError("新浪指数分钟行情返回空数据")
        except Exception:
            source = "AKShare东方财富分钟行情"
            now = datetime.now(self._zone)
            frame = ak.index_zh_a_hist_min_em(
                symbol=definition.security_code,
                period="1",
                start_date=f"{now:%Y-%m-%d} 00:00:00",
                end_date=f"{now:%Y-%m-%d} 23:59:59",
            )
            frame = self._normalize_eastmoney_minute_frame(frame)
        if frame.empty:
            raise IndexDataError("指数分钟行情返回空数据")
        frame = filter_trading_session_rows(frame).sort_values("时间")
        dates = list(frame["时间"].dt.date.drop_duplicates())
        selected_dates = dates[-5:] if period == "5d" else dates[-1:]
        frame = frame[frame["时间"].dt.date.isin(selected_dates)]
        if frame.empty:
            raise IndexDataError("指数分钟行情不包含有效交易时段")
        previous_close = self._previous_close(definition, min(selected_dates))
        return self._trend_result(
            definition=definition,
            period=period,
            source=source,
            previous_close=previous_close,
            frame=frame,
            time_format="%Y-%m-%d %H:%M:%S",
        )

    def _load_history_trend(
        self, definition: IndexDefinition, period: str, limit: int
    ) -> Dict[str, Any]:
        complete, source = self._daily_frame(definition)
        if complete.empty:
            raise IndexDataError("指数历史行情返回空数据")
        frame = (
            self._aggregate_history(complete, period)
            if period in {"week", "month"}
            else complete
        )
        frame = frame.tail(limit).copy()
        previous_close = None
        if not frame.empty:
            earlier = complete[complete["时间"] < frame.iloc[0]["时间"]]
            if not earlier.empty:
                previous_close = number(earlier.iloc[-1]["收盘"])
        return self._trend_result(
            definition=definition,
            period=period,
            source=source,
            previous_close=previous_close,
            frame=frame,
            time_format="%Y-%m-%d",
        )

    def _daily_frame(
        self, definition: IndexDefinition
    ) -> Tuple[pd.DataFrame, str]:
        now = time.monotonic()
        with self._lock:
            cached = self._daily_frames.get(definition.code)
            if cached is not None and cached.expires_at > now:
                value = cached.value
                return value["frame"].copy(), value["source"]
        source = "AKShare新浪历史行情"
        try:
            raw = ak.stock_zh_index_daily(symbol=definition.public_symbol)
            frame = self._normalize_daily_frame(raw)
            if frame.empty:
                raise IndexDataError("新浪指数日线为空")
        except Exception:
            source = "AKShare东方财富历史行情"
            raw = ak.stock_zh_index_daily_em(symbol=definition.public_symbol)
            frame = self._normalize_daily_frame(raw)
        if frame.empty:
            raise IndexDataError("指数历史行情返回空数据")
        with self._lock:
            self._daily_frames[definition.code] = CacheEntry(
                expires_at=now + CONFIG.market.index_history_cache_seconds,
                value={"frame": frame.copy(), "source": source},
            )
        return frame, source

    @staticmethod
    def _normalize_minute_frame(frame: pd.DataFrame) -> pd.DataFrame:
        if frame is None or frame.empty:
            return pd.DataFrame()
        result = frame.rename(
            columns={
                "day": "时间",
                "open": "开盘",
                "close": "收盘",
                "high": "最高",
                "low": "最低",
                "volume": "成交量",
                "amount": "成交额",
            }
        ).copy()
        return IndexDataService._normalize_market_frame(result)

    @staticmethod
    def _normalize_eastmoney_minute_frame(frame: pd.DataFrame) -> pd.DataFrame:
        if frame is None or frame.empty:
            return pd.DataFrame()
        return IndexDataService._normalize_market_frame(
            frame.rename(columns={"日期": "时间"}).copy()
        )

    @staticmethod
    def _normalize_daily_frame(frame: pd.DataFrame) -> pd.DataFrame:
        if frame is None or frame.empty:
            return pd.DataFrame()
        result = frame.rename(
            columns={
                "date": "时间",
                "日期": "时间",
                "open": "开盘",
                "close": "收盘",
                "high": "最高",
                "low": "最低",
                "volume": "成交量",
                "amount": "成交额",
            }
        ).copy()
        return IndexDataService._normalize_market_frame(result)

    @staticmethod
    def _normalize_market_frame(frame: pd.DataFrame) -> pd.DataFrame:
        required = {"时间", "开盘", "收盘", "最高", "最低"}
        if not required.issubset(frame.columns):
            return pd.DataFrame()
        result = frame.copy()
        if "成交量" not in result.columns:
            result["成交量"] = None
        if "成交额" not in result.columns:
            result["成交额"] = None
        result["时间"] = pd.to_datetime(result["时间"], errors="coerce")
        for column in ["开盘", "收盘", "最高", "最低", "成交量", "成交额"]:
            result[column] = pd.to_numeric(result[column], errors="coerce")
        return result.dropna(subset=["时间", "开盘", "收盘", "最高", "最低"])[
            ["时间", "开盘", "收盘", "最高", "最低", "成交量", "成交额"]
        ]

    @staticmethod
    def _aggregate_history(frame: pd.DataFrame, period: str) -> pd.DataFrame:
        result = frame.copy().sort_values("时间")
        result["周期"] = (
            result["时间"].dt.to_period("W-FRI")
            if period == "week"
            else result["时间"].dt.to_period("M")
        )
        return result.groupby("周期", as_index=False).agg(
            时间=("时间", "last"),
            开盘=("开盘", "first"),
            收盘=("收盘", "last"),
            最高=("最高", "max"),
            最低=("最低", "min"),
            成交量=("成交量", "sum"),
            成交额=("成交额", "sum"),
        )

    def _previous_close(
        self, definition: IndexDefinition, first_date: Any
    ) -> Optional[float]:
        try:
            frame, _ = self._daily_frame(definition)
            previous = frame[frame["时间"].dt.date < first_date]
            return None if previous.empty else number(previous.iloc[-1]["收盘"])
        except Exception:
            return None

    def _trend_result(
        self,
        definition: IndexDefinition,
        period: str,
        source: str,
        previous_close: Optional[float],
        frame: pd.DataFrame,
        time_format: str,
    ) -> Dict[str, Any]:
        points = []
        for _, row in frame.iterrows():
            points.append(
                {
                    "time": row["时间"].strftime(time_format),
                    "openPrice": number(row["开盘"]),
                    "closePrice": number(row["收盘"]),
                    "highPrice": number(row["最高"]),
                    "lowPrice": number(row["最低"]),
                    "averagePrice": None,
                    "volume": number(row["成交量"]),
                    "amount": number(row["成交额"]),
                }
            )
        return {
            "provider": "AKShare",
            "code": definition.code,
            "name": definition.name,
            "period": period,
            "source": source,
            "prevClose": previous_close,
            "dataTime": iso_datetime(datetime.now(self._zone)),
            "stale": False,
            "warnings": [],
            "points": points,
        }

    def _load_cached(
        self,
        key: str,
        ttl: int,
        force_refresh: bool,
        loader: Callable[[], Dict[str, Any]],
        error_message: str,
    ) -> Dict[str, Any]:
        if not force_refresh:
            cached = self._get_cache(key)
            if cached is not None:
                return cached
        try:
            value = loader()
        except Exception as exc:
            stale = self._get_cache(key, allow_expired=True)
            if stale is not None:
                stale["stale"] = True
                stale.setdefault("warnings", []).append(
                    "上游刷新失败，当前展示上一次成功缓存"
                )
                return stale
            if isinstance(exc, IndexDataError):
                raise
            raise IndexDataError(error_message) from exc
        with self._lock:
            self._cache[key] = CacheEntry(
                expires_at=time.monotonic() + ttl,
                value=copy.deepcopy(value),
            )
        return value

    def _get_cache(
        self, key: str, allow_expired: bool = False
    ) -> Optional[Dict[str, Any]]:
        with self._lock:
            cached = self._cache.get(key)
            if cached is None:
                return None
            if not allow_expired and cached.expires_at <= time.monotonic():
                return None
            return copy.deepcopy(cached.value)

    @staticmethod
    def _find_definition(code: str) -> Optional[IndexDefinition]:
        normalized = (code or "").strip().upper()
        return next(
            (item for item in INDEX_DEFINITIONS if item.code == normalized),
            None,
        )

    @staticmethod
    def _parse_tencent_time(value: str) -> Optional[str]:
        try:
            return datetime.strptime(value, "%Y%m%d%H%M%S").strftime(
                "%Y-%m-%d %H:%M:%S"
            )
        except (TypeError, ValueError):
            return None

    @staticmethod
    def _amplitude(
        high: Optional[float], low: Optional[float], previous_close: Optional[float]
    ) -> Optional[float]:
        if high is None or low is None or not previous_close:
            return None
        return (high - low) / previous_close * 100


INDEX_DATA_SERVICE = IndexDataService()