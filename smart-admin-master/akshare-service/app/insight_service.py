from __future__ import annotations

import math
import re
import threading
import time
from copy import deepcopy
from dataclasses import dataclass
from datetime import date, datetime, timedelta
from typing import Any, Callable, Dict, List, Optional, Tuple

import akshare as ak
import pandas as pd

from app.config import CONFIG
from app.market_service import normalize_symbol


class InsightDataError(RuntimeError):
    pass


@dataclass
class InsightCacheEntry:
    expires_at: float
    value: Dict[str, Any]


FLOW_SCOPES = {
    "stock": ("个股资金流", lambda: ak.stock_fund_flow_individual(symbol="即时")),
    "industry": ("行业资金流", lambda: ak.stock_fund_flow_industry(symbol="即时")),
    "concept": ("概念资金流", lambda: ak.stock_fund_flow_concept(symbol="即时")),
    "big-deal": ("大单追踪", ak.stock_fund_flow_big_deal),
    "market": ("市场资金流", ak.stock_market_fund_flow),
}

LIMIT_SCOPES = {
    "pool": ("涨停股池", ak.stock_zt_pool_em),
    "strong": ("强势股池", ak.stock_zt_pool_strong_em),
    "broken": ("炸板股池", ak.stock_zt_pool_zbgc_em),
    "limit-down": ("跌停股池", ak.stock_zt_pool_dtgc_em),
    "previous": ("昨日涨停", ak.stock_zt_pool_previous_em),
}


class InsightDataService:
    """Expose stable, paged datasets for the integrated market workspace."""

    def __init__(self) -> None:
        self._cache: Dict[Tuple[Any, ...], InsightCacheEntry] = {}
        self._lock = threading.Lock()

    def market(
        self,
        view: str,
        scope: str,
        trade_date: Optional[str],
        change_type: str,
        limit: int,
        force_refresh: bool,
    ) -> Dict[str, Any]:
        normalized_view = (view or "").strip().lower()
        normalized_scope = (scope or "").strip().lower()
        row_limit = max(1, min(500, int(limit)))
        target_date = parse_date(trade_date)
        key = (
            "market",
            normalized_view,
            normalized_scope,
            target_date.isoformat(),
            change_type,
            row_limit,
        )
        stale = self._get_cache(key, allow_expired=True)
        if not force_refresh:
            cached = self._get_cache(key)
            if cached is not None:
                return cache_hit(cached)

        sections: List[Dict[str, Any]] = []
        warnings: List[str] = []
        if normalized_view == "heat":
            self._load_heat(sections, warnings, target_date, row_limit)
        elif normalized_view == "flow":
            self._load_flow(sections, warnings, normalized_scope, row_limit)
        elif normalized_view == "changes":
            self._load_changes(
                sections, warnings, normalized_scope, change_type, row_limit
            )
        elif normalized_view == "limit":
            self._load_limit(
                sections, warnings, normalized_scope, target_date, row_limit
            )
        else:
            raise InsightDataError("view only supports heat, flow, changes or limit")

        result = response(
            module=normalized_view,
            trade_date=target_date,
            sections=sections,
            warnings=warnings,
        )
        if has_data(result):
            result["cacheStatus"] = "MISS"
            self._put_cache(key, result)
        elif stale is not None:
            return stale_result(stale, "AKShare本次刷新未取得有效数据，当前展示上一次成功结果")
        return result

    def company(
        self,
        symbol: str,
        view: str,
        limit: int,
        force_refresh: bool,
    ) -> Dict[str, Any]:
        code, normalized_symbol = normalize_symbol(symbol)
        normalized_view = (view or "profile").strip().lower()
        row_limit = max(1, min(200, int(limit)))
        key = ("company", code, normalized_view, row_limit)
        stale = self._get_cache(key, allow_expired=True)
        if not force_refresh:
            cached = self._get_cache(key)
            if cached is not None:
                return cache_hit(cached)

        sections: List[Dict[str, Any]] = []
        warnings: List[str] = []
        if normalized_view == "profile":
            self._add_section(
                sections,
                warnings,
                "profile",
                "个股基本资料",
                lambda: ak.stock_individual_info_em(symbol=code),
                row_limit,
            )
            self._add_section(
                sections,
                warnings,
                "company-profile",
                "公司概况",
                lambda: ak.stock_profile_cninfo(symbol=code),
                row_limit,
            )
        elif normalized_view == "financial":
            self._load_financial(sections, warnings, code, row_limit)
        elif normalized_view == "forecast":
            self._load_forecast(sections, warnings, code, row_limit)
        elif normalized_view == "research":
            self._add_section(
                sections,
                warnings,
                "research",
                "机构研报与盈利预测",
                lambda: ak.stock_research_report_em(symbol=code),
                row_limit,
            )
        elif normalized_view == "announcement":
            start = date.today() - timedelta(days=180)
            self._add_section(
                sections,
                warnings,
                "announcement",
                "公司公告",
                lambda: ak.stock_zh_a_disclosure_report_cninfo(
                    symbol=code,
                    market="沪深京",
                    keyword="",
                    category="",
                    start_date=start.strftime("%Y%m%d"),
                    end_date=date.today().strftime("%Y%m%d"),
                ),
                row_limit,
            )
        else:
            raise InsightDataError(
                "company view only supports profile, financial, forecast, "
                "research or announcement"
            )

        result = response(
            module="company-" + normalized_view,
            trade_date=date.today(),
            sections=sections,
            warnings=warnings,
        )
        result["symbol"] = normalized_symbol
        if has_data(result):
            result["cacheStatus"] = "MISS"
            self._put_cache(key, result)
        elif stale is not None:
            return stale_result(stale, "AKShare本次刷新未取得有效资料，当前展示上一次成功结果")
        return result

    def _load_heat(
        self,
        sections: List[Dict[str, Any]],
        warnings: List[str],
        target_date: date,
        row_limit: int,
    ) -> None:
        self._add_section(
            sections, warnings, "hot-rank", "东方财富人气榜",
            ak.stock_hot_rank_em, row_limit,
        )
        self._add_section(
            sections, warnings, "hot-up", "东方财富飙升榜",
            ak.stock_hot_up_em, row_limit,
        )
        self._add_section(
            sections, warnings, "hot-search", "百度股票热搜",
            lambda: ak.stock_hot_search_baidu(
                symbol="A股",
                date=target_date.strftime("%Y%m%d"),
                time="今日",
            ),
            row_limit,
        )
        self._add_section(
            sections, warnings, "market-activity", "市场活跃度",
            ak.stock_market_activity_legu, row_limit,
        )

    def _load_flow(
        self,
        sections: List[Dict[str, Any]],
        warnings: List[str],
        scope: str,
        row_limit: int,
    ) -> None:
        selected = scope or "industry"
        definition = FLOW_SCOPES.get(selected)
        if definition is None:
            raise InsightDataError(
                "flow scope only supports stock, industry, concept, "
                "big-deal or market"
            )
        title, loader = definition
        self._add_section(
            sections, warnings, "fund-flow-" + selected, title, loader, row_limit
        )

    def _load_changes(
        self,
        sections: List[Dict[str, Any]],
        warnings: List[str],
        scope: str,
        change_type: str,
        row_limit: int,
    ) -> None:
        selected = scope or "stock"
        if selected == "sector":
            self._add_section(
                sections,
                warnings,
                "sector-changes",
                "板块异动",
                ak.stock_board_change_em,
                row_limit,
                exclude_columns=["板块具体异动类型列表及出现次数"],
            )
            return
        if selected != "stock":
            raise InsightDataError("changes scope only supports stock or sector")
        event_type = change_type.strip() or "大笔买入"
        self._add_section(
            sections,
            warnings,
            "stock-changes",
            event_type,
            lambda: ak.stock_changes_em(symbol=event_type),
            row_limit,
            exclude_columns=["相关信息"],
        )

    def _load_limit(
        self,
        sections: List[Dict[str, Any]],
        warnings: List[str],
        scope: str,
        target_date: date,
        row_limit: int,
    ) -> None:
        selected = scope or "pool"
        definition = LIMIT_SCOPES.get(selected)
        if definition is None:
            raise InsightDataError(
                "limit scope only supports pool, strong, broken, "
                "limit-down or previous"
            )
        title, loader = definition
        self._add_section(
            sections,
            warnings,
            "limit-" + selected,
            title,
            lambda: loader(date=target_date.strftime("%Y%m%d")),
            row_limit,
        )

    def _load_financial(
        self,
        sections: List[Dict[str, Any]],
        warnings: List[str],
        code: str,
        row_limit: int,
    ) -> None:
        try:
            frame = ak.stock_financial_abstract(symbol=code)
            if frame is not None and not frame.empty:
                fixed = [item for item in ["选项", "指标"] if item in frame.columns]
                periods = sorted(
                    [
                        str(item)
                        for item in frame.columns
                        if re.fullmatch(r"\d{8}", str(item))
                    ],
                    reverse=True,
                )[:20]
                frame = frame[fixed + periods]
            section = frame_section("financial", "核心财务指标", frame, row_limit)
            section["status"] = "AVAILABLE" if section["rows"] else "EMPTY"
            sections.append(section)
            if not section["rows"]:
                warnings.append("核心财务指标暂时无数据")
        except Exception as exc:
            category, warning = financial_error(exc)
            sections.append(
                {
                    "key": "financial",
                    "title": "核心财务指标",
                    "columns": [],
                    "rows": [],
                    "total": 0,
                    "status": "ERROR",
                    "errorCategory": category,
                }
            )
            warnings.append(warning)

    def _load_forecast(
        self,
        sections: List[Dict[str, Any]],
        warnings: List[str],
        code: str,
        row_limit: int,
    ) -> None:
        try:
            frame = ak.stock_profit_forecast_em(symbol=code)
            if frame is None or frame.empty:
                raise InsightDataError("empty forecast")
            sections.append(
                frame_section("forecast-em", "东方财富盈利预测", frame, row_limit)
            )
            return
        except Exception:
            warnings.append("东方财富盈利预测暂时不可用，已尝试同花顺")
        self._add_section(
            sections,
            warnings,
            "forecast-ths",
            "同花顺盈利预测",
            lambda: ak.stock_profit_forecast_ths(
                symbol=code, indicator="预测年报每股收益"
            ),
            row_limit,
        )

    def _add_section(
        self,
        sections: List[Dict[str, Any]],
        warnings: List[str],
        key: str,
        title: str,
        loader: Callable[[], pd.DataFrame],
        row_limit: int,
        exclude_columns: Optional[List[str]] = None,
    ) -> None:
        try:
            sections.append(
                frame_section(
                    key,
                    title,
                    loader(),
                    row_limit,
                    exclude_columns=exclude_columns,
                )
            )
        except Exception:
            warnings.append(title + "暂时不可用")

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
            self._cache[key] = InsightCacheEntry(
                expires_at=time.monotonic() + CONFIG.news.cache_seconds,
                value=value,
            )



def cache_hit(cached: Dict[str, Any]) -> Dict[str, Any]:
    result = deepcopy(cached)
    result["cacheStatus"] = "HIT"
    return result
def response(
    module: str,
    trade_date: date,
    sections: List[Dict[str, Any]],
    warnings: List[str],
) -> Dict[str, Any]:
    return {
        "provider": "AKShare",
        "module": module,
        "tradeDate": trade_date.isoformat(),
        "dataTime": datetime.now().isoformat(timespec="seconds"),
        "sections": sections,
        "warnings": warnings,
        "dataNote": "AKShare聚合第三方公开数据，盘中内容会变化且可能延迟。",
    }


def has_data(result: Dict[str, Any]) -> bool:
    return any(section.get("rows") for section in result.get("sections") or [])


def stale_result(cached: Dict[str, Any], warning: str) -> Dict[str, Any]:
    result = deepcopy(cached)
    warnings = result.setdefault("warnings", [])
    if warning not in warnings:
        warnings.append(warning)
    result["cacheStatus"] = "STALE"
    result["dataNote"] = "AKShare上游暂时无有效响应，已保留最近一次成功数据。"
    return result


def frame_section(
    key: str,
    title: str,
    frame: Optional[pd.DataFrame],
    row_limit: int,
    exclude_columns: Optional[List[str]] = None,
) -> Dict[str, Any]:
    if frame is None or frame.empty:
        return {"key": key, "title": title, "columns": [], "rows": [], "total": 0}
    excluded = set(exclude_columns or [])
    columns = [str(item) for item in frame.columns if str(item) not in excluded]
    normalized = frame.loc[:, [item for item in frame.columns if str(item) in columns]]
    rows = [
        {str(column): json_value(value) for column, value in row.items()}
        for row in normalized.head(row_limit).to_dict("records")
    ]
    return {
        "key": key,
        "title": title,
        "columns": columns,
        "rows": rows,
        "total": int(len(frame.index)),
    }


def financial_error(exc: Exception) -> Tuple[str, str]:
    name = type(exc).__name__.lower()
    detail = str(exc).lower()
    if "timeout" in name or "timeout" in detail or "timed out" in detail:
        return "TIMEOUT", "核心财务指标请求超时"
    if "connection" in name or "connection" in detail or "network" in detail:
        return "CONNECTION", "核心财务指标连接失败"
    if isinstance(exc, (KeyError, IndexError, TypeError, ValueError)):
        return "SCHEMA_CHANGED", "核心财务指标返回格式暂时无法识别"
    return "UPSTREAM_ERROR", "核心财务指标暂时不可用"


def json_value(value: Any) -> Any:
    if value is None:
        return None
    if isinstance(value, (datetime, date)):
        return value.isoformat()
    if hasattr(value, "isoformat") and not isinstance(value, str):
        try:
            return value.isoformat()
        except Exception:
            pass
    if isinstance(value, float) and (math.isnan(value) or math.isinf(value)):
        return None
    if hasattr(value, "item"):
        try:
            return json_value(value.item())
        except Exception:
            pass
    if isinstance(value, (dict, list, tuple)):
        return str(value)
    return value


def parse_date(value: Optional[str]) -> date:
    if not value:
        return date.today()
    try:
        return date.fromisoformat(value)
    except ValueError as exc:
        raise InsightDataError("tradeDate must use yyyy-MM-dd") from exc


INSIGHT_DATA_SERVICE = InsightDataService()
