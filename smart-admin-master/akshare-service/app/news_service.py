from __future__ import annotations

import hashlib
import html
import math
import re
import threading
import time
from copy import deepcopy
from concurrent.futures import ThreadPoolExecutor, as_completed
from dataclasses import dataclass
from datetime import date, datetime
from typing import Any, Dict, Iterable, List, Optional, Sequence, Tuple

import akshare as ak
import pandas as pd

from app.config import CONFIG


class NewsDataError(RuntimeError):
    pass


@dataclass
class NewsCacheEntry:
    expires_at: float
    value: Dict[str, Any]


class NewsDataService:
    """Aggregate AKShare public news and normalize it for the Java backend."""

    def __init__(self) -> None:
        self._cache: Dict[Tuple[Any, ...], NewsCacheEntry] = {}
        self._lock = threading.Lock()

    def search(
        self,
        keyword: str,
        keywords: str,
        trade_date: str,
        limit: int,
        symbols: str,
        force_refresh: bool = False,
        source: str = "aggregate",
    ) -> Dict[str, Any]:
        target_date = parse_trade_date(trade_date)
        result_limit = max(1, min(100, int(limit)))
        normalized_symbols = normalize_symbols(symbols)[: CONFIG.news.max_symbols]
        tokens = normalize_tokens(keywords or keyword)
        whole_market = is_whole_market(keyword)
        selected_source = (source or "aggregate").strip().lower()
        supported_sources = {
            "aggregate", "stock", "eastmoney", "cls", "sina", "futu", "ths"
        }
        if selected_source not in supported_sources:
            raise NewsDataError(
                "source only supports aggregate, stock, eastmoney, cls, "
                "sina, futu or ths"
            )
        cache_key = (
            keyword.strip(),
            tuple(tokens),
            target_date.isoformat(),
            result_limit,
            tuple(normalized_symbols),
            selected_source,
        )
        stale = self._get_cache(cache_key, allow_expired=True)
        if not force_refresh:
            cached = self._get_cache(cache_key)
            if cached is not None:
                return cache_hit(cached)

        events: List[Dict[str, Any]] = []
        warnings: List[str] = []
        successful_sources = 0

        if selected_source in {"aggregate", "stock"}:
            for symbol in normalized_symbols:
                try:
                    events.extend(self._stock_events(symbol, target_date))
                    successful_sources += 1
                except Exception:
                    warnings.append(f"{symbol}个股资讯暂时不可用")

        loaders = {
            "eastmoney": ("东方财富财经快讯", self._eastmoney_events),
            "cls": ("财联社快讯", self._cls_events),
            "sina": ("新浪财经快讯", self._sina_events),
            "futu": ("富途财经快讯", self._futu_events),
            "ths": ("同花顺财经快讯", self._ths_events),
        }
        active_sources = (
            ["eastmoney", "cls", "sina", "futu", "ths"]
            if selected_source == "aggregate"
            else ([selected_source] if selected_source != "stock" else [])
        )
        if active_sources:
            with ThreadPoolExecutor(max_workers=len(active_sources)) as executor:
                futures = {
                    executor.submit(loader, target_date, tokens, whole_market): (
                        source_key,
                        label,
                    )
                    for source_key, (label, loader) in (
                        (key, loaders[key]) for key in active_sources
                    )
                }
                for future in as_completed(futures):
                    _, label = futures[future]
                    try:
                        events.extend(future.result())
                        successful_sources += 1
                    except Exception:
                        warnings.append(label + "暂时不可用")

        if successful_sources == 0:
            if stale is not None:
                return stale_result(stale, "AKShare资讯源暂时无法连接，当前展示上一次成功结果")
            raise NewsDataError("AKShare资讯上游暂时无法连接，请稍后重试")

        items = deduplicate(events)
        items.sort(key=lambda item: item["publishTime"], reverse=True)
        source_labels = {
            "aggregate": "AKShare聚合资讯（东方财富/财联社/新浪/富途/同花顺）",
            "stock": "AKShare个股资讯",
            "eastmoney": "AKShare·东方财富财经快讯",
            "cls": "AKShare·财联社快讯",
            "sina": "AKShare·新浪财经快讯",
            "futu": "AKShare·富途财经快讯",
            "ths": "AKShare·同花顺财经快讯",
        }
        result = {
            "provider": "AKShare",
            "source": source_labels[selected_source],
            "sourceKey": selected_source,
            "tradeDate": target_date.isoformat(),
            "keyword": keyword.strip() or "A股",
            "items": items[:result_limit],
            "warnings": warnings,
            "fetchedAt": datetime.now().isoformat(timespec="seconds"),
        }
        if items:
            result["cacheStatus"] = "MISS"
            self._put_cache(cache_key, result)
        elif stale is not None:
            return stale_result(stale, "AKShare本次刷新未取得匹配资讯，当前展示上一次成功结果")
        return result

    @staticmethod
    def _stock_events(symbol: str, target_date: date) -> List[Dict[str, Any]]:
        frame = ak.stock_news_em(symbol=symbol)
        return map_frame(
            frame,
            target_date,
            title_column="新闻标题",
            summary_column="新闻内容",
            time_column="发布时间",
            media_column="文章来源",
            url_column="新闻链接",
            default_media="东方财富个股资讯",
            tokens=(),
            filter_tokens=False,
        )

    @staticmethod
    def _eastmoney_events(
        target_date: date, tokens: Sequence[str], whole_market: bool
    ) -> List[Dict[str, Any]]:
        frame = ak.stock_info_global_em()
        return map_frame(
            frame,
            target_date,
            title_column="标题",
            summary_column="摘要",
            time_column="发布时间",
            media_column=None,
            url_column="链接",
            default_media="东方财富",
            tokens=tokens,
            filter_tokens=not whole_market,
        )

    @staticmethod
    def _cls_events(
        target_date: date, tokens: Sequence[str], whole_market: bool
    ) -> List[Dict[str, Any]]:
        frame = ak.stock_info_global_cls(symbol="全部")
        if frame is None or frame.empty:
            return []
        normalized = frame.copy()
        normalized["__publish_time"] = (
            normalized["发布日期"].astype(str)
            + " "
            + normalized["发布时间"].astype(str)
        )
        return map_frame(
            normalized,
            target_date,
            title_column="标题",
            summary_column="内容",
            time_column="__publish_time",
            media_column=None,
            url_column=None,
            default_media="财联社",
            tokens=tokens,
            filter_tokens=not whole_market,
        )

    @staticmethod
    def _sina_events(
        target_date: date, tokens: Sequence[str], whole_market: bool
    ) -> List[Dict[str, Any]]:
        return map_frame(
            ak.stock_info_global_sina(),
            target_date,
            title_column="标题",
            summary_column="内容",
            time_column="时间",
            media_column=None,
            url_column=None,
            default_media="新浪财经",
            tokens=tokens,
            filter_tokens=not whole_market,
        )

    @staticmethod
    def _futu_events(
        target_date: date, tokens: Sequence[str], whole_market: bool
    ) -> List[Dict[str, Any]]:
        return map_frame(
            ak.stock_info_global_futu(),
            target_date,
            title_column="标题",
            summary_column="内容",
            time_column="发布时间",
            media_column=None,
            url_column="链接",
            default_media="富途",
            tokens=tokens,
            filter_tokens=not whole_market,
        )

    @staticmethod
    def _ths_events(
        target_date: date, tokens: Sequence[str], whole_market: bool
    ) -> List[Dict[str, Any]]:
        return map_frame(
            ak.stock_info_global_ths(),
            target_date,
            title_column="标题",
            summary_column="内容",
            time_column="发布时间",
            media_column=None,
            url_column="链接",
            default_media="同花顺",
            tokens=tokens,
            filter_tokens=not whole_market,
        )
    def _get_cache(
        self, key: Tuple[Any, ...], allow_expired: bool = False
    ) -> Optional[Dict[str, Any]]:
        with self._lock:
            entry = self._cache.get(key)
            if entry is None:
                return None
            now = time.monotonic()
            if entry.expires_at <= now:
                stale_seconds = max(300, CONFIG.news.cache_seconds * 10)
                if not allow_expired or now > entry.expires_at + stale_seconds:
                    if now > entry.expires_at + stale_seconds:
                        self._cache.pop(key, None)
                    return None
            return entry.value

    def _put_cache(self, key: Tuple[Any, ...], value: Dict[str, Any]) -> None:
        with self._lock:
            self._cache[key] = NewsCacheEntry(
                expires_at=time.monotonic() + CONFIG.news.cache_seconds,
                value=value,
            )



def cache_hit(cached: Dict[str, Any]) -> Dict[str, Any]:
    result = deepcopy(cached)
    result["cacheStatus"] = "HIT"
    return result
def map_frame(
    frame: Optional[pd.DataFrame],
    target_date: date,
    title_column: str,
    summary_column: str,
    time_column: str,
    media_column: Optional[str],
    url_column: Optional[str],
    default_media: str,
    tokens: Sequence[str],
    filter_tokens: bool,
) -> List[Dict[str, Any]]:
    if frame is None or frame.empty or time_column not in frame.columns:
        return []
    result: List[Dict[str, Any]] = []
    for _, row in frame.iterrows():
        publish_time = parse_datetime(row.get(time_column))
        if publish_time is None or publish_time.date() != target_date:
            continue
        title = clean_text(row.get(title_column))
        summary = clean_text(row.get(summary_column))
        if not title:
            title = abbreviate(summary, 52)
        if not title:
            continue
        if filter_tokens and not matches_tokens(title + " " + summary, tokens):
            continue
        media = clean_text(row.get(media_column)) if media_column else default_media
        source_url = clean_url(row.get(url_column)) if url_column else None
        identity = source_url or f"{title}|{publish_time.isoformat()}"
        result.append(
            {
                "eventId": hashlib.sha1(identity.encode("utf-8")).hexdigest()[:20],
                "title": title,
                "summary": abbreviate(summary, 500),
                "mediaName": media or default_media,
                "sourceUrl": source_url,
                "publishTime": publish_time.isoformat(timespec="seconds"),
            }
        )
    return result


def stale_result(cached: Dict[str, Any], warning: str) -> Dict[str, Any]:
    result = deepcopy(cached)
    warnings = result.setdefault("warnings", [])
    if warning not in warnings:
        warnings.append(warning)
    result["cacheStatus"] = "STALE"
    return result


def parse_trade_date(value: str) -> date:
    try:
        return date.fromisoformat(value)
    except (TypeError, ValueError) as exc:
        raise NewsDataError("tradeDate must use yyyy-MM-dd") from exc


def parse_datetime(value: Any) -> Optional[datetime]:
    if is_empty(value):
        return None
    parsed = pd.to_datetime(value, errors="coerce")
    if pd.isna(parsed):
        return None
    if isinstance(parsed, pd.Timestamp):
        parsed = parsed.to_pydatetime()
    return parsed.replace(tzinfo=None)


def normalize_symbols(value: str) -> List[str]:
    result: List[str] = []
    for item in re.split(r"[,;\s]+", value or ""):
        code_match = re.search(r"\d{6}", item)
        if code_match and code_match.group(0) not in result:
            result.append(code_match.group(0))
    return result


def normalize_tokens(value: str) -> List[str]:
    return [
        item.strip().lower()
        for item in re.split(r"[,，;；|/\s]+", value or "")
        if item.strip()
    ]


def is_whole_market(keyword: str) -> bool:
    return (keyword or "").strip().lower() in {
        "",
        "a股",
        "全市场",
        "全部行业",
        "全部概念",
    }


def matches_tokens(text: str, tokens: Sequence[str]) -> bool:
    normalized = text.lower()
    return not tokens or any(token in normalized for token in tokens)


def clean_text(value: Any) -> str:
    if is_empty(value):
        return ""
    text = html.unescape(str(value))
    text = re.sub(r"<[^>]+>", " ", text)
    return re.sub(r"\s+", " ", text).strip()


def clean_url(value: Any) -> Optional[str]:
    text = clean_text(value)
    if not text:
        return None
    return re.sub(r"^http://", "https://", text, flags=re.IGNORECASE)


def abbreviate(value: str, limit: int) -> str:
    if len(value) <= limit:
        return value
    return value[: limit - 1].rstrip() + "…"


def deduplicate(events: Iterable[Dict[str, Any]]) -> List[Dict[str, Any]]:
    result: List[Dict[str, Any]] = []
    seen = set()
    for item in events:
        title_key = re.sub(r"\W+", "", str(item.get("title") or "").lower())
        key = title_key or item.get("sourceUrl")
        if not key or key in seen:
            continue
        seen.add(key)
        result.append(item)
    return result


def is_empty(value: Any) -> bool:
    return value is None or (isinstance(value, float) and math.isnan(value))


NEWS_DATA_SERVICE = NewsDataService()
