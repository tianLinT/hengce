from __future__ import annotations

import copy
import json
import re
import threading
import time
import unicodedata
from dataclasses import dataclass
from datetime import date, datetime, time as day_time, timedelta
from typing import Any, Callable, Dict, List, Optional, Tuple
from urllib.parse import unquote
from zoneinfo import ZoneInfo

import akshare as ak
import baostock as bs
import pandas as pd
import requests

from app.config import CONFIG
from app.index_service import INDEX_DATA_SERVICE, INDEX_DEFINITIONS
from app.market_service import (
    MARKET_DATA_SERVICE,
    iso_datetime,
    normalize_symbol,
    number,
)


SUPPORTED_TYPES = {"STOCK", "ETF", "CONVERTIBLE_BOND", "INDEX", "CONCEPT"}
ADJUST_MAP = {"forward": "qfq", "backward": "hfq", "none": ""}
BAOSTOCK_FAILURE_COOLDOWN_SECONDS = 300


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
        self._baostock_lock = threading.Lock()
        self._baostock_unavailable_until = 0.0
        self._baostock_last_error = ""
        self._szse_name_change_lock = threading.Lock()
        self._szse_name_change_cache_expires_at = 0.0
        self._szse_name_change_events: Dict[str, List[Dict[str, Any]]] = {}
        self._sse_risk_event_cache: Dict[str, Dict[str, List[Dict[str, Any]]]] = {}
        self._sse_daily_name_cache: Dict[str, Optional[Dict[str, Any]]] = {}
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

    def concepts(self, force_refresh: bool = False) -> Dict[str, Any]:
        """Return the independent concept-board universe used by the security center."""
        return self._cached(
            key="security-concepts",
            ttl=CONFIG.market.security_industry_cache_seconds,
            force_refresh=force_refresh,
            loader=self._load_concepts,
        )

    def concept_constituents(
        self, code: str, name: str = "", force_refresh: bool = False
    ) -> Dict[str, Any]:
        normalized_code = re.sub(r"[^A-Za-z0-9]", "", str(code or "")).upper()
        if not normalized_code:
            raise SecuritySyncDataError("概念代码不能为空")
        normalized_name = str(name or "").strip()
        return self._cached(
            key=f"security-concept-constituents:{normalized_code}",
            ttl=CONFIG.market.security_industry_cache_seconds,
            force_refresh=force_refresh,
            loader=lambda: self._load_concept_constituents(
                normalized_code, normalized_name
            ),
        )

    def daily(
        self,
        symbol: str,
        security_type: str,
        count: int,
        adjust_type: str,
        force_refresh: bool = False,
    ) -> Dict[str, Any]:
        normalized_type = (security_type or "").strip().upper()
        if normalized_type == "CONCEPT":
            normalized_symbol = self._normalize_concept_symbol(symbol)
        else:
            _, normalized_symbol = normalize_symbol(symbol)
        normalized_adjust = (adjust_type or "forward").strip().lower()
        if normalized_type not in SUPPORTED_TYPES:
            raise SecuritySyncDataError("securityType仅支持STOCK、ETF、CONVERTIBLE_BOND或INDEX")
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

    def market_cap_history(
        self, symbol: str, count: int = 1500, force_refresh: bool = False
    ) -> Dict[str, Any]:
        """Return dated market-cap snapshots without leaking current shares into history."""
        _, normalized_symbol = normalize_symbol(symbol)
        safe_count = max(1, min(int(count), 5000))
        return self._cached(
            key=f"security-market-cap:{normalized_symbol}:{safe_count}",
            ttl=CONFIG.market.security_sync_cache_seconds,
            force_refresh=force_refresh,
            loader=lambda: self._load_market_cap_history(
                normalized_symbol, safe_count, force_refresh
            ),
        )

    def _load_market_cap_history(
        self, symbol: str, count: int, force_refresh: bool
    ) -> Dict[str, Any]:
        raw_daily = self._load_daily(
            symbol=symbol,
            security_type="STOCK",
            count=count,
            adjust_type="none",
            force_refresh=force_refresh,
        )
        self._throttle()
        try:
            share_frame = self._with_retries(
                lambda: ak.stock_zh_a_gbjg_em(symbol=symbol)
            )
        except Exception as exc:
            raise SecuritySyncDataError(f"东方财富股本结构历史读取失败：{exc}") from exc
        items = self._merge_market_cap_snapshots(
            raw_daily.get("items") or [], share_frame
        )
        if not items:
            raise SecuritySyncDataError(
                "未形成可靠市值快照：原始收盘价与生效日股本历史没有可匹配区间"
            )
        return {
            "provider": "AKShare",
            "source": "东方财富股本结构历史+未复权日K",
            "symbol": symbol,
            "priceBasis": "RAW",
            "dataTime": iso_datetime(datetime.now(self._zone)),
            "itemCount": len(items),
            "items": items,
            "warnings": [],
        }

    @classmethod
    def _merge_market_cap_snapshots(
        cls, daily_items: List[Dict[str, Any]], share_frame: Optional[pd.DataFrame]
    ) -> List[Dict[str, Any]]:
        """As-of join uses only share records whose effective date is not after trade date."""
        if not daily_items or share_frame is None or share_frame.empty:
            return []
        share_rows: List[Dict[str, Any]] = []
        for _, row in share_frame.iterrows():
            effective = cls._row_date(
                row, ["变动日期", "股本变动日期", "CHANGE_DATE", "END_DATE"]
            )
            total_shares = cls._row_number(
                row, ["总股本", "总股本(股)", "TOTAL_SHARES"]
            )
            float_shares = cls._row_number(
                row,
                [
                    "已上市流通A股",
                    "流通A股",
                    "流通股本",
                    "LISTED_A_SHARES",
                    "FREE_SHARES",
                ],
            )
            # Some Windows AKShare builds expose the documented Chinese headers as
            # mojibake. stock_zh_a_gbjg_em has a stable public output order:
            # change date, total shares, ..., listed circulating A shares (index 7).
            # Position fallback is deliberately limited to this endpoint schema.
            if not effective and len(row.index) >= 1:
                parsed = pd.to_datetime(row.iloc[0], errors="coerce")
                effective = None if pd.isna(parsed) else str(parsed.date())
            if total_shares is None and len(row.index) >= 2:
                total_shares = number(row.iloc[1])
            if float_shares is None and len(row.index) >= 8:
                float_shares = number(row.iloc[7])
            if not effective or not total_shares or total_shares <= 0:
                continue
            share_rows.append(
                {
                    "effectiveDate": date.fromisoformat(effective),
                    "totalShares": float(total_shares),
                    "floatShares": None
                    if float_shares is None or float_shares <= 0
                    else float(float_shares),
                }
            )
        share_rows.sort(key=lambda item: item["effectiveDate"])
        if not share_rows:
            return []
        result: List[Dict[str, Any]] = []
        share_index = -1
        ordered_daily = sorted(
            daily_items, key=lambda item: str(item.get("tradeDate") or "")
        )
        for daily in ordered_daily:
            try:
                trade_date = date.fromisoformat(str(daily.get("tradeDate") or ""))
            except ValueError:
                continue
            raw_close = number(daily.get("closePrice"))
            if raw_close is None or raw_close <= 0:
                continue
            while (
                share_index + 1 < len(share_rows)
                and share_rows[share_index + 1]["effectiveDate"] <= trade_date
            ):
                share_index += 1
            if share_index < 0:
                # Never backfill today's/next-period shares into an earlier score date.
                continue
            shares = share_rows[share_index]
            float_shares = shares["floatShares"]
            result.append(
                {
                    "tradeDate": trade_date.isoformat(),
                    "shareEffectiveDate": shares["effectiveDate"].isoformat(),
                    "totalShares": shares["totalShares"],
                    "floatShares": float_shares,
                    "rawClosePrice": raw_close,
                    "totalMarketValue": raw_close * shares["totalShares"],
                    "floatMarketValue": None
                    if float_shares is None
                    else raw_close * float_shares,
                    "priceBasis": "RAW",
                    "reliableFlag": float_shares is not None,
                    "qualityMessage": "可靠：评分日未复权收盘价×当日已生效股本"
                    if float_shares is not None
                    else "总市值可用，流通A股股本缺失",
                }
            )
        return result

    @staticmethod
    def _normalize_concept_symbol(symbol: str) -> str:
        raw = str(symbol or "").strip().upper()
        code = raw.split(".", 1)[1] if raw.startswith("CONCEPT.") else raw
        if not re.fullmatch(r"BK\d{4}", code):
            raise SecuritySyncDataError("概念标的代码必须为CONCEPT.BKxxxx")
        return f"CONCEPT.{code}"

    def industries(
        self, industry_date: str = "", force_refresh: bool = False
    ) -> Dict[str, Any]:
        normalized_date = (industry_date or "").strip()
        if normalized_date:
            try:
                date.fromisoformat(normalized_date)
            except ValueError as exc:
                raise SecuritySyncDataError("行业快照日期必须为YYYY-MM-DD") from exc
        return self._cached(
            key=f"security-industries:{normalized_date or 'latest'}",
            ttl=CONFIG.market.security_industry_cache_seconds,
            force_refresh=force_refresh,
            loader=lambda: self._load_industries(normalized_date),
        )

    def financial_disclosures(
        self, report_date: str, force_refresh: bool = False
    ) -> Dict[str, Any]:
        normalized_date = self._parse_financial_report_date(report_date)
        return self._cached(
            key=f"financial-disclosures:{normalized_date}",
            ttl=CONFIG.market.security_industry_cache_seconds,
            force_refresh=force_refresh,
            loader=lambda: self._load_financial_disclosures(normalized_date),
        )

    def financial_metrics(
        self, report_date: str, force_refresh: bool = False
    ) -> Dict[str, Any]:
        """Return one whole-market performance-report snapshot for an exact report period."""
        normalized_date = self._parse_financial_report_date(report_date)
        return self._cached(
            key=f"financial-metrics:{normalized_date}",
            ttl=CONFIG.market.security_industry_cache_seconds,
            force_refresh=force_refresh,
            loader=lambda: self._load_financial_metrics(normalized_date),
        )

    @staticmethod
    def _parse_financial_report_date(value: str) -> date:
        try:
            report_date = date.fromisoformat((value or "").strip())
        except ValueError as exc:
            raise SecuritySyncDataError("财报报告期必须为YYYY-MM-DD") from exc
        if (report_date.month, report_date.day) not in {
            (3, 31), (6, 30), (9, 30), (12, 31)
        }:
            raise SecuritySyncDataError("财报报告期只支持季末、半年末和年末")
        return report_date

    def _load_financial_disclosures(self, report_date: date) -> Dict[str, Any]:
        suffix = {
            (3, 31): "一季",
            (6, 30): "半年报",
            (9, 30): "三季",
            (12, 31): "年报",
        }[(report_date.month, report_date.day)]
        period = f"{report_date.year}{suffix}"
        try:
            frame = self._with_retries(
                lambda: ak.stock_report_disclosure(market="沪深京", period=period)
            )
        except Exception as exc:
            raise SecuritySyncDataError(
                f"巨潮资讯{period}实际披露日读取失败：{exc}"
            ) from exc
        items = self._normalize_financial_disclosures(frame, report_date)
        if not items:
            raise SecuritySyncDataError(f"巨潮资讯{period}未返回有效实际披露日")
        return {
            "provider": "CNINFO",
            "source": "巨潮资讯预约披露",
            "reportDate": report_date.isoformat(),
            "dataTime": iso_datetime(datetime.now(self._zone)),
            "itemCount": len(items),
            "items": items,
            "warnings": [],
        }

    def _load_financial_metrics(self, report_date: date) -> Dict[str, Any]:
        try:
            frame = self._with_retries(
                lambda: ak.stock_yjbb_em(date=f"{report_date:%Y%m%d}")
            )
        except Exception as exc:
            raise SecuritySyncDataError(
                f"东方财富{report_date}全市场业绩报表读取失败：{exc}"
            ) from exc
        items = self._normalize_financial_metrics(frame, report_date)
        if not items:
            raise SecuritySyncDataError(
                f"东方财富{report_date}未返回可标准化的财务指标"
            )
        return {
            "provider": "AKShare",
            "source": "AKShare东方财富全市场业绩报表",
            "reportDate": report_date.isoformat(),
            "dataTime": iso_datetime(datetime.now(self._zone)),
            "itemCount": len(items),
            "items": items,
            "warnings": [],
        }

    @staticmethod
    def _normalize_financial_disclosures(
        frame: Optional[pd.DataFrame], report_date: date
    ) -> List[Dict[str, Any]]:
        if frame is None or frame.empty or len(frame.columns) < 3:
            return []
        result: Dict[str, Dict[str, Any]] = {}
        for _, row in frame.iterrows():
            code = re.sub(r"\D", "", str(row.iloc[0] or ""))[:6]
            disclosure_date = SecuritySyncDataService._date_text(row.iloc[-1])
            if not re.fullmatch(r"\d{6}", code) or disclosure_date is None:
                continue
            name = "" if pd.isna(row.iloc[1]) else str(row.iloc[1]).strip()
            result[code] = {
                "code": code,
                "name": name,
                "reportDate": report_date.isoformat(),
                "disclosureDate": disclosure_date,
            }
        return sorted(result.values(), key=lambda item: item["code"])

    @staticmethod
    def _normalize_financial_metrics(
        frame: Optional[pd.DataFrame], report_date: date
    ) -> List[Dict[str, Any]]:
        """Normalize stock_yjbb_em; positional fallback covers mojibake headers on Windows."""
        if frame is None or frame.empty or len(frame.columns) < 14:
            return []
        result: Dict[str, Dict[str, Any]] = {}
        for _, row in frame.iterrows():
            code_value = SecuritySyncDataService._row_text(
                row, ["股票代码", "代码", "SECURITY_CODE"]
            )
            if not code_value and len(row.index) > 1:
                code_value = str(row.iloc[1])
            code = re.sub(r"\D", "", str(code_value or ""))[:6]
            if not re.fullmatch(r"\d{6}", code):
                continue

            def metric(candidates: List[str], position: int) -> Optional[float]:
                value = SecuritySyncDataService._row_number(row, candidates)
                if value is None and len(row.index) > position:
                    value = number(row.iloc[position])
                return value

            revenue = metric(["营业收入-营业收入", "营业收入"], 4)
            net_profit = metric(["净利润-净利润", "净利润"], 7)
            revenue_growth = metric(["营业收入-同比增长", "营业收入同比增长"], 5)
            profit_growth = metric(["净利润-同比增长", "净利润同比增长"], 8)
            roe = metric(["净资产收益率", "ROE"], 11)
            gross_margin = metric(["销售毛利率", "毛利率"], 13)
            values = [revenue_growth, profit_growth, roe, gross_margin]
            if sum(value is not None for value in values) < 2:
                continue
            net_margin = None
            if revenue is not None and abs(revenue) > 1e-12 and net_profit is not None:
                net_margin = net_profit * 100.0 / revenue
            name = SecuritySyncDataService._row_text(
                row, ["股票简称", "简称", "SECURITY_NAME_ABBR"]
            )
            if not name and len(row.index) > 2 and pd.notna(row.iloc[2]):
                name = str(row.iloc[2]).strip()
            industry = SecuritySyncDataService._row_text(
                row, ["所处行业", "行业"]
            )
            if not industry and len(row.index) > 14 and pd.notna(row.iloc[14]):
                industry = str(row.iloc[14]).strip()
            result[code] = {
                "code": code,
                "name": name or code,
                "reportDate": report_date.isoformat(),
                "roePct": roe,
                "revenueGrowthPct": revenue_growth,
                "netProfitGrowthPct": profit_growth,
                "grossMarginPct": gross_margin,
                "netMarginPct": net_margin,
                "debtRatioPct": None,
                "operatingCashRevenueRatio": None,
                "industryName": industry,
            }
        return sorted(result.values(), key=lambda item: item["code"])

    def status_histories(
        self,
        symbols: List[str],
        start_date: str,
        end_date: str,
        symbol_windows: Optional[List[str]] = None,
        force_refresh: bool = False,
    ) -> Dict[str, Any]:
        normalized_start = self._parse_status_date(start_date, "开始日期")
        normalized_end = self._parse_status_date(end_date, "结束日期")
        if normalized_start > normalized_end:
            raise SecuritySyncDataError("历史状态开始日期不能晚于结束日期")
        if normalized_end > date.today():
            raise SecuritySyncDataError("历史状态结束日期不能晚于今天")
        normalized_symbols = []
        for raw_symbol in symbols or []:
            _, symbol = normalize_symbol(raw_symbol)
            if symbol not in normalized_symbols:
                normalized_symbols.append(symbol)
        if not normalized_symbols:
            raise SecuritySyncDataError("至少需要一个股票代码")
        if len(normalized_symbols) > 50:
            raise SecuritySyncDataError("单批历史状态最多查询50只股票")
        windows = self._parse_status_windows(
            normalized_symbols, normalized_start, normalized_end, symbol_windows
        )
        window_cache_key = ",".join(
            f"{symbol}|{windows[symbol][0]}|{windows[symbol][1]}"
            for symbol in normalized_symbols
        )
        cache_key = (
            "security-status-history:"
            + ",".join(normalized_symbols)
            + f":{normalized_start}:{normalized_end}:{window_cache_key}"
        )
        return self._cached(
            key=cache_key,
            ttl=CONFIG.market.security_sync_cache_seconds,
            force_refresh=force_refresh,
            loader=lambda: self._load_baostock_status_histories(
                normalized_symbols, normalized_start, normalized_end, windows
            ),
        )

    @staticmethod
    def _parse_status_windows(
        symbols: List[str],
        start_date: date,
        end_date: date,
        raw_windows: Optional[List[str]],
    ) -> Dict[str, Tuple[date, date]]:
        result = {symbol: (start_date, end_date) for symbol in symbols}
        allowed = set(symbols)
        for raw_window in raw_windows or []:
            raw_text = unquote(str(raw_window))
            delimiter = "~" if "~" in raw_text else "|"
            parts = [part.strip() for part in raw_text.split(delimiter)]
            if len(parts) != 3:
                raise SecuritySyncDataError("单股历史状态区间格式必须为代码~开始日期~结束日期")
            _, symbol = normalize_symbol(parts[0])
            if symbol not in allowed:
                raise SecuritySyncDataError("单股历史状态区间包含未请求的股票代码")
            item_start = SecuritySyncDataService._parse_status_date(parts[1], "单股开始日期")
            item_end = SecuritySyncDataService._parse_status_date(parts[2], "单股结束日期")
            if item_start < start_date or item_end > end_date or item_start > item_end:
                raise SecuritySyncDataError("单股历史状态区间必须位于批次日期范围内")
            result[symbol] = (item_start, item_end)
        return result

    def enrichment(
        self, symbol: str, force_refresh: bool = False
    ) -> Dict[str, Any]:
        code, normalized_symbol = normalize_symbol(symbol)
        return self._cached(
            key=f"security-enrichment:{normalized_symbol}",
            ttl=CONFIG.market.security_industry_cache_seconds,
            force_refresh=force_refresh,
            loader=lambda: self._load_cninfo_enrichment(code, normalized_symbol),
        )

    def _load_universe(self) -> Dict[str, Any]:
        warnings = []
        try:
            stock_items = self._load_exchange_stock_universe()
            if len(stock_items) < 5000:
                raise SecuritySyncDataError(
                    f"沪深北交易所当前A股清单仅{len(stock_items)}只，低于安全下限5000只"
                )
            stock_source = "沪深北交易所官方在市A股清单"
        except Exception as exc:
            self._throttle()
            stocks = self._with_retries(ak.stock_info_a_code_name)
            stock_items = self._normalize_stock_universe(stocks)
            stock_source = "AKShare A股代码名称清单"
            warnings.append(
                "交易所官方清单暂不可用，已降级为代码名称清单："
                + type(exc).__name__
            )
        self._throttle()
        etfs = self._with_retries(
            lambda: ak.fund_etf_category_sina(symbol="ETF基金")
        )
        etf_items = self._normalize_etf_universe(etfs)
        if not stock_items or not etf_items:
            raise SecuritySyncDataError("AKShare未返回完整A股和ETF清单")
        delisted_items = []
        try:
            delisted_items = self._load_exchange_delisted_universe()
        except Exception as exc:
            warnings.append("交易所退市清单暂不可用：" + type(exc).__name__)
        current_symbols = {item["symbol"] for item in stock_items}
        items = stock_items + etf_items + [
            item for item in delisted_items if item["symbol"] not in current_symbols
        ]
        items.sort(key=lambda item: item["symbol"])
        return {
            "provider": "AKShare",
            "source": stock_source + "+新浪ETF+交易所退市清单",
            "dataTime": iso_datetime(datetime.now(self._zone)),
            "items": items,
            "warnings": warnings,
        }

    def _load_exchange_stock_universe(self) -> List[Dict[str, Any]]:
        loaders = [
            ("SH", "MAIN_BOARD", lambda: ak.stock_info_sh_name_code(symbol="主板A股")),
            ("SH", "STAR", lambda: ak.stock_info_sh_name_code(symbol="科创板")),
            ("SZ", "SZ", lambda: ak.stock_info_sz_name_code(symbol="A股列表")),
            ("BJ", "BSE", ak.stock_info_bj_name_code),
        ]
        result: Dict[str, Dict[str, Any]] = {}
        for market, board, loader in loaders:
            self._throttle()
            frame = self._with_retries(loader)
            for item in self._normalize_exchange_stock_frame(frame, market, board, True):
                result[item["symbol"]] = item
        return sorted(result.values(), key=lambda item: item["symbol"])

    def _load_exchange_delisted_universe(self) -> List[Dict[str, Any]]:
        self._throttle()
        sh = self._with_retries(lambda: ak.stock_info_sh_delist(symbol="全部"))
        self._throttle()
        sz = self._with_retries(lambda: ak.stock_info_sz_delist(symbol="终止上市公司"))
        items = self._normalize_exchange_stock_frame(sh, "SH", "DELISTED", False)
        items.extend(self._normalize_exchange_stock_frame(sz, "SZ", "DELISTED", False))
        return sorted(items, key=lambda item: item["symbol"])

    def _load_cninfo_enrichment(
        self, code: str, normalized_symbol: str
    ) -> Dict[str, Any]:
        profile = None
        history = None
        failures = []
        try:
            self._throttle()
            profile = self._with_retries(lambda: ak.stock_profile_cninfo(symbol=code))
        except Exception as exc:
            failures.append("公司概况:" + type(exc).__name__)
        try:
            self._throttle()
            history = self._with_retries(
                lambda: ak.stock_industry_change_cninfo(
                    symbol=code,
                    start_date="19900101",
                    end_date=f"{date.today():%Y%m%d}",
                )
            )
        except Exception as exc:
            failures.append("行业历史:" + type(exc).__name__)

        profile_row = profile.iloc[0] if profile is not None and not profile.empty else None
        listing_date = (
            self._row_date(profile_row, ["上市日期"])
            if profile_row is not None else None
        )
        security_name = (
            self._row_text(profile_row, ["A股简称", "公司名称"])
            if profile_row is not None else code
        )
        profile_industry = (
            self._row_text(profile_row, ["所属行业"])
            if profile_row is not None else None
        )
        history_items = self._normalize_cninfo_industry_history(history)
        current = history_items[-1] if history_items else None
        industry_name = current.get("industryName") if current else profile_industry
        industry_code = current.get("industryCode") if current else None
        classification = (
            current.get("classification")
            if current else "巨潮资讯公司概况所属行业"
        )
        source_update_date = (
            current.get("effectiveStartDate") if current else str(date.today())
        )
        if not listing_date and not industry_name and not history_items:
            raise SecuritySyncDataError(
                "巨潮资讯未返回可用公司概况或行业资料"
                + ("（" + "，".join(failures) + "）" if failures else "")
            )
        return {
            "provider": "CNInfo",
            "source": "巨潮资讯公司概况及上市公司行业分类变动",
            "symbol": normalized_symbol,
            "code": code,
            "name": security_name,
            "listingDate": listing_date,
            "industryCode": industry_code,
            "industryName": industry_name,
            "classification": classification,
            "sourceUpdateDate": source_update_date,
            "historyItems": history_items,
            "dataTime": iso_datetime(datetime.now(self._zone)),
            "warnings": failures,
        }


    def _load_convertible_bonds(self) -> Dict[str, Any]:
        self._throttle()
        frame = self._with_retries(ak.bond_zh_cov)
        redemption_frame = None
        redemption_warning = None
        try:
            self._throttle()
            redemption_frame = self._with_retries(ak.bond_cb_redeem_jsl)
        except Exception as exc:
            redemption_warning = (
                "可转债强赎状态源暂时不可用，已保留后端上次有效状态："
                + type(exc).__name__
            )
        redemption_map = self._normalize_redemption_snapshot(redemption_frame)
        items = self._normalize_convertible_bonds(frame, redemption_map)
        if not items:
            raise SecuritySyncDataError("AKShare未返回可转债清单")
        items.sort(key=lambda item: item["symbol"])
        warnings = []
        if redemption_warning:
            warnings.append(redemption_warning)
        else:
            warnings.append(
                f"强赎状态源本次覆盖{len(redemption_map)}只可转债；未覆盖标的不按正常状态处理"
            )
        return {
            "provider": "AKShare",
            "source": "AKShare可转债清单+强赎清单",
            "dataTime": iso_datetime(datetime.now(self._zone)),
            "items": items,
            "warnings": warnings,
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

    def _load_concepts(self) -> Dict[str, Any]:
        self._throttle()
        try:
            frame = self._with_retries(ak.stock_board_concept_name_em)
        except Exception as exc:
            raise SecuritySyncDataError(
                f"东方财富概念板块目录读取失败：{type(exc).__name__}: {exc}"
            ) from exc
        if frame is None or frame.empty:
            raise SecuritySyncDataError("AKShare未返回概念板块目录")
        items = []
        for _, row in frame.iterrows():
            code = self._row_text(row, ["板块代码", "代码"])
            name = self._row_text(row, ["板块名称", "名称"])
            if not code or not name:
                continue
            items.append(
                {
                    "sectorCode": code.upper(),
                    "sectorName": name,
                    "sectorType": "概念",
                    "quoteDate": str(date.today()),
                    "latestPoint": self._row_number(row, ["最新价", "最新"]),
                    "changePct": self._row_number(row, ["涨跌幅"]),
                    "changeAmount": self._row_number(row, ["涨跌额"]),
                    "amount": self._row_number(row, ["成交额"]),
                    "riseCount": self._row_number(row, ["上涨家数"]),
                    "fallCount": self._row_number(row, ["下跌家数"]),
                    "flatCount": self._row_number(row, ["平盘家数"]),
                }
            )
        if not items:
            raise SecuritySyncDataError("AKShare概念板块目录不包含有效代码")
        return {
            "provider": "AKShare",
            "source": "AKShare东方财富概念板块目录",
            "dataTime": iso_datetime(datetime.now(self._zone)),
            "items": items,
            "warnings": [],
        }

    def _load_concept_constituents(self, code: str, name: str) -> Dict[str, Any]:
        concept_name = name
        if not concept_name:
            catalog = self.concepts(force_refresh=False).get("items") or []
            match = next(
                (item for item in catalog if str(item.get("sectorCode", "")).upper() == code),
                None,
            )
            concept_name = str(match.get("sectorName")) if match else ""
        if not concept_name:
            raise SecuritySyncDataError(f"AKShare未找到概念代码{code}对应的名称")
        self._throttle()
        try:
            frame = self._with_retries(
                lambda: ak.stock_board_concept_cons_em(symbol=concept_name)
            )
        except Exception as exc:
            raise SecuritySyncDataError(
                f"东方财富{concept_name}概念成分读取失败：{type(exc).__name__}: {exc}"
            ) from exc
        if frame is None or frame.empty:
            raise SecuritySyncDataError(f"AKShare未返回{concept_name}概念成分")
        items = []
        for _, row in frame.iterrows():
            raw_code = self._row_text(row, ["代码", "股票代码", "A股代码"])
            if not raw_code:
                continue
            code_text = re.sub(r"\D", "", raw_code)[-6:]
            if len(code_text) != 6:
                continue
            market = "SH" if code_text.startswith(("5", "6", "9")) else "BJ" if code_text.startswith(("4", "8")) else "SZ"
            items.append(
                {
                    "code": code_text,
                    "symbol": f"{code_text}.{market}",
                    "securityName": self._row_text(row, ["名称", "股票简称", "A股简称"]) or code_text,
                    "market": market,
                    "sectorNames": concept_name,
                    "quoteDate": str(date.today()),
                    "lastPrice": self._row_number(row, ["最新价", "最新"]),
                    "changePct": self._row_number(row, ["涨跌幅"]),
                    "amount": self._row_number(row, ["成交额"]),
                    "turnoverRate": self._row_number(row, ["换手率"]),
                    "peRatio": self._row_number(row, ["市盈率-动态", "市盈率"]),
                }
            )
        if not items:
            raise SecuritySyncDataError(f"AKShare未返回{concept_name}有效概念成分")
        return {
            "provider": "AKShare",
            "source": "AKShare东方财富概念板块成分",
            "conceptCode": code,
            "conceptName": concept_name,
            "dataTime": iso_datetime(datetime.now(self._zone)),
            "items": items,
            "warnings": [],
        }

    def _load_industries(self, industry_date: str) -> Dict[str, Any]:
        failures = []
        try:
            items = self._load_baostock_industry_items(industry_date)
            if not industry_date:
                universe = self.universe(force_refresh=False).get("items") or []
                stock_symbols = {
                    str(item.get("symbol") or "").strip().upper()
                    for item in universe
                    if str(item.get("type") or "").strip().upper() == "STOCK"
                }
                matched_count = sum(
                    1 for item in items
                    if str(item.get("symbol") or "").strip().upper() in stock_symbols
                )
                coverage = matched_count / len(stock_symbols) if stock_symbols else 0.0
                if coverage < 0.90:
                    raise SecuritySyncDataError(
                        f"BaoStock当前行业有效覆盖仅{coverage * 100:.2f}%"
                        f"（{matched_count}/{len(stock_symbols)}），将尝试当前行业降级源"
                    )
            return self._industry_result(
                items=items,
                provider="BaoStock",
                source="BaoStock证券行业分类",
                industry_date=industry_date,
                warnings=[] if industry_date else ["未指定日期，使用BaoStock最新可用行业快照"],
            )
        except Exception as exc:
            failures.append("BaoStock:" + type(exc).__name__ + ":" + str(exc))
            if industry_date:
                raise SecuritySyncDataError(
                    "BaoStock历史行业快照不可用；东方财富和新浪只提供当前行业，"
                    "为避免未来信息倒灌，本次禁止降级（" + failures[-1] + "）"
                ) from exc

        try:
            items, warnings = self._load_eastmoney_industry_items()
            warnings.insert(0, "BaoStock不可用，已降级为东方财富当前行业快照")
            return self._industry_result(
                items=items,
                provider="Eastmoney",
                source="AKShare东方财富行业板块成分",
                industry_date="",
                warnings=warnings,
            )
        except Exception as exc:
            failures.append("Eastmoney:" + type(exc).__name__ + ":" + str(exc))

        try:
            items, warnings = self._load_sina_industry_items()
            warnings.insert(0, "BaoStock、东方财富均不可用，已降级为新浪当前行业快照")
            return self._industry_result(
                items=items,
                provider="Sina",
                source="AKShare新浪行业成分",
                industry_date="",
                warnings=warnings,
            )
        except Exception as exc:
            failures.append("Sina:" + type(exc).__name__ + ":" + str(exc))
        raise SecuritySyncDataError("全部免费行业来源不可用（" + "；".join(failures) + "）")

    def _load_baostock_industry_items(self, industry_date: str) -> List[Dict[str, Any]]:
        with self._baostock_lock:
            login_result = bs.login()
            if str(getattr(login_result, "error_code", "")) != "0":
                raise SecuritySyncDataError(
                    "BaoStock登录失败："
                    + str(getattr(login_result, "error_msg", "未知错误"))
                )
            try:
                query_result = (
                    bs.query_stock_industry(date=industry_date)
                    if industry_date
                    else bs.query_stock_industry()
                )
                if str(getattr(query_result, "error_code", "")) != "0":
                    raise SecuritySyncDataError(
                        "BaoStock行业查询失败："
                        + str(getattr(query_result, "error_msg", "未知错误"))
                    )
                fields = list(getattr(query_result, "fields", []) or [])
                rows = []
                while query_result.next():
                    rows.append(query_result.get_row_data())
            finally:
                try:
                    bs.logout()
                except Exception:
                    pass

        frame = pd.DataFrame(rows, columns=fields)
        items = self._normalize_baostock_industries(frame)
        if not items:
            raise SecuritySyncDataError("BaoStock未返回有效股票行业分类")
        return items

    def _load_baostock_status_histories(
        self,
        symbols: List[str],
        start_date: date,
        end_date: date,
        symbol_windows: Optional[Dict[str, Tuple[date, date]]] = None,
    ) -> Dict[str, Any]:
        items = []
        warnings = []
        with self._baostock_lock:
            retry_after = self._baostock_unavailable_until - time.monotonic()
            if retry_after > 0:
                return self._load_exchange_status_histories(
                    symbols,
                    start_date,
                    end_date,
                    "BaoStock暂不可用，已启用5分钟熔断：" + self._baostock_last_error,
                    symbol_windows,
                )
            try:
                login_result = bs.login()
            except Exception as exc:
                reason = "BaoStock连接失败：" + (str(exc) or type(exc).__name__)
                self._open_baostock_circuit(reason)
                return self._load_exchange_status_histories(
                    symbols, start_date, end_date, reason, symbol_windows,
                )
            if str(getattr(login_result, "error_code", "")) != "0":
                reason = (
                    "BaoStock登录失败："
                    + str(getattr(login_result, "error_msg", "未知错误"))
                )
                self._open_baostock_circuit(reason)
                return self._load_exchange_status_histories(
                    symbols, start_date, end_date, reason, symbol_windows,
                )
            self._baostock_unavailable_until = 0.0
            self._baostock_last_error = ""
            try:
                for symbol in symbols:
                    try:
                        item_start, item_end = (symbol_windows or {}).get(
                            symbol, (start_date, end_date)
                        )
                        item = self._query_baostock_status_history(
                            symbol, item_start, item_end
                        )
                    except Exception as exc:
                        message = str(exc) or type(exc).__name__
                        item = {"symbol": symbol, "segments": [], "error": message}
                        warnings.append(f"{symbol}:{message}")
                    items.append(item)
            finally:
                try:
                    bs.logout()
                except Exception:
                    pass
        succeeded = sum(1 for item in items if not item.get("error"))
        failed_supported = [
            item["symbol"] for item in items
            if item.get("error") and item["symbol"].endswith((".SH", ".SZ"))
        ]
        if succeeded == 0 and failed_supported:
            try:
                return self._load_exchange_status_histories(
                    symbols,
                    start_date,
                    end_date,
                    "BaoStock本批次未返回可用历史状态",
                    symbol_windows,
                )
            except Exception as exc:
                warnings.append("交易所历史状态回退失败：" + (str(exc) or type(exc).__name__))
        elif failed_supported:
            try:
                fallback = self._load_exchange_status_histories(
                    failed_supported,
                    start_date,
                    end_date,
                    "BaoStock部分股票未返回可用历史状态",
                    symbol_windows,
                )
                replacements = {
                    item["symbol"]: item
                    for item in fallback.get("items") or []
                    if not item.get("error")
                }
                items = [replacements.get(item["symbol"], item) for item in items]
                warnings.extend(fallback.get("warnings") or [])
                succeeded = sum(1 for item in items if not item.get("error"))
            except Exception as exc:
                warnings.append("交易所部分失败项回退失败：" + (str(exc) or type(exc).__name__))
        return {
            "provider": "BaoStock",
            "source": "BaoStock历史日线isST字段",
            "startDate": str(start_date),
            "endDate": str(end_date),
            "requestedCount": len(symbols),
            "succeededCount": succeeded,
            "failedCount": len(symbols) - succeeded,
            "items": items,
            "warnings": warnings,
            "dataTime": iso_datetime(datetime.now(self._zone)),
        }

    def _open_baostock_circuit(self, reason: str) -> None:
        self._baostock_unavailable_until = (
            time.monotonic() + BAOSTOCK_FAILURE_COOLDOWN_SECONDS
        )
        self._baostock_last_error = reason

    def _load_exchange_status_histories(
        self,
        symbols: List[str],
        start_date: date,
        end_date: date,
        fallback_reason: str,
        symbol_windows: Optional[Dict[str, Tuple[date, date]]] = None,
    ) -> Dict[str, Any]:
        szse_events: Dict[str, List[Dict[str, Any]]] = {}
        sse_events: Dict[str, List[Dict[str, Any]]] = {}
        szse_loaded = False
        sse_loaded = False
        errors = []
        if any(symbol.endswith(".SZ") for symbol in symbols):
            try:
                szse_events = self._get_szse_name_change_events()
                szse_loaded = True
            except Exception as exc:
                errors.append("深交所简称变更数据不可用：" + (str(exc) or type(exc).__name__))
        if any(symbol.endswith(".SH") for symbol in symbols):
            try:
                sse_ranges = [
                    (symbol_windows or {}).get(symbol, (start_date, end_date))
                    for symbol in symbols if symbol.endswith(".SH")
                ]
                sse_events = self._get_sse_risk_events(
                    min(item[0] for item in sse_ranges),
                    max(item[1] for item in sse_ranges),
                )
                sse_loaded = True
            except Exception as exc:
                errors.append("上交所风险警示公告不可用：" + (str(exc) or type(exc).__name__))
        if errors and not szse_loaded and not sse_loaded:
            raise SecuritySyncDataError(fallback_reason + "；" + "；".join(errors))
        items = []
        warnings = [fallback_reason + "；已降级到沪深交易所官方历史状态证据"] + errors
        for symbol in symbols:
            try:
                item_start, item_end = (symbol_windows or {}).get(
                    symbol, (start_date, end_date)
                )
                if symbol.endswith(".SZ"):
                    if not szse_loaded:
                        raise SecuritySyncDataError("深交所简称变更数据当前不可用")
                    item = self._query_szse_name_status_history(
                        symbol, szse_events, item_start, item_end
                    )
                    item["provider"] = "SZSE"
                elif symbol.endswith(".SH"):
                    if not sse_loaded:
                        raise SecuritySyncDataError("上交所风险警示公告当前不可用")
                    item = self._query_sse_name_status_history(
                        symbol, sse_events, item_start, item_end
                    )
                    item["provider"] = "SSE"
                else:
                    raise SecuritySyncDataError("沪深交易所官方历史状态回退暂不覆盖北交所")
            except Exception as exc:
                message = str(exc) or type(exc).__name__
                item = {"symbol": symbol, "segments": [], "error": message}
                warnings.append(f"{symbol}:{message}")
            items.append(item)
        succeeded = sum(1 for item in items if not item.get("error"))
        return {
            "provider": "EXCHANGE",
            "source": "沪深交易所官方简称、风险警示公告及历史交易日简称",
            "startDate": str(start_date),
            "endDate": str(end_date),
            "requestedCount": len(symbols),
            "succeededCount": succeeded,
            "failedCount": len(symbols) - succeeded,
            "items": items,
            "warnings": warnings,
            "dataTime": iso_datetime(datetime.now(self._zone)),
        }

    def _get_sse_risk_events(
        self, start_date: date, end_date: date
    ) -> Dict[str, List[Dict[str, Any]]]:
        cache_key = f"{start_date}:{end_date}"
        cached = self._sse_risk_event_cache.get(cache_key)
        if cached is not None:
            return cached
        result: Dict[str, List[Dict[str, Any]]] = {}
        window_start = start_date - timedelta(days=14)
        while window_start <= end_date:
            window_end = min(window_start + timedelta(days=44), end_date)
            page_no = 1
            while True:
                payload = self._request_sse_json(
                    "https://query.sse.com.cn/security/stock/queryCompanyBulletinNew.do",
                    {
                        "isPagination": "true",
                        "pageHelp.pageSize": "100",
                        "pageHelp.cacheSize": "1",
                        "pageHelp.pageNo": str(page_no),
                        "pageHelp.beginPage": str(page_no),
                        "pageHelp.endPage": str(page_no),
                        "START_DATE": str(window_start),
                        "END_DATE": str(window_end),
                        "SECURITY_CODE": "",
                        "TITLE": "风险警示",
                        "BULLETIN_TYPE": "",
                    },
                )
                groups = payload.get("result") or []
                for group in groups:
                    rows = group if isinstance(group, list) else [group]
                    for row in rows:
                        if not isinstance(row, dict) or str(row.get("ORG_FILE_TYPE") or "0").strip() != "0":
                            continue
                        code = re.sub(r"\D", "", str(row.get("SECURITY_CODE") or ""))
                        title = str(row.get("TITLE") or "").strip()
                        event_date = self._date_text(row.get("SSEDATE"))
                        if len(code) != 6 or not event_date or not self._is_sse_status_event_title(title):
                            continue
                        result.setdefault(code, []).append({
                            "date": date.fromisoformat(event_date),
                            "title": title,
                            "url": str(row.get("URL") or ""),
                        })
                page_help = payload.get("pageHelp") or {}
                page_count = int(page_help.get("pageCount") or 0)
                if page_no >= page_count:
                    break
                page_no += 1
            window_start = window_end + timedelta(days=1)
        for rows in result.values():
            unique = {(row["date"], row["title"], row["url"]): row for row in rows}
            rows[:] = sorted(unique.values(), key=lambda item: (item["date"], item["title"]))
        self._sse_risk_event_cache[cache_key] = result
        return result

    @staticmethod
    def _is_sse_status_event_title(title: str) -> bool:
        normalized = SecuritySyncDataService._normalize_status_name(title)
        if "风险警示" not in normalized or not ("实施" in normalized or "撤销" in normalized):
            return False
        return not any(word in normalized for word in ("可能", "申请", "进展"))

    def _query_sse_name_status_history(
        self,
        symbol: str,
        events: Dict[str, List[Dict[str, Any]]],
        start_date: date,
        end_date: date,
    ) -> Dict[str, Any]:
        match = re.fullmatch(r"(\d{6})\.SH", symbol)
        if match is None:
            raise SecuritySyncDataError("上交所历史状态仅覆盖沪市股票")
        code = match.group(1)
        first = self._find_sse_name_observation(code, start_date, 1, 14)
        last = self._find_sse_name_observation(code, end_date, -1, 14)
        if first is None or last is None or first["date"] > last["date"]:
            raise SecuritySyncDataError("上交所未返回请求区间边界附近的历史交易日简称")
        current_st = self._is_st_or_delisting_name(first["name"])
        segment_start = first["date"]
        segments = []
        for event in events.get(code, []):
            if event["date"] < start_date or event["date"] > end_date:
                continue
            changed = self._find_sse_status_change(code, event["date"], current_st)
            if changed is None or changed["date"] > last["date"]:
                continue
            next_st = self._is_st_or_delisting_name(changed["name"])
            if next_st == current_st:
                continue
            segments.append({
                "effectiveStartDate": str(segment_start),
                "effectiveEndDate": str(changed["date"] - timedelta(days=1)),
                "listedFlag": True,
                "stFlag": current_st,
            })
            segment_start = changed["date"]
            current_st = next_st
        segments.append({
            "effectiveStartDate": str(segment_start),
            "effectiveEndDate": str(last["date"]),
            "listedFlag": True,
            "stFlag": current_st,
        })
        return {
            "symbol": symbol,
            "firstObservationDate": str(first["date"]),
            "lastObservationDate": str(last["date"]),
            "segments": segments,
            "error": None,
        }

    def _find_sse_status_change(
        self, code: str, event_date: date, current_st: bool
    ) -> Optional[Dict[str, Any]]:
        for offset in range(0, 22):
            observed = self._query_sse_daily_name(code, event_date + timedelta(days=offset))
            if observed is not None and self._is_st_or_delisting_name(observed["name"]) != current_st:
                return observed
        return None

    def _find_sse_name_observation(
        self, code: str, target: date, direction: int, max_days: int
    ) -> Optional[Dict[str, Any]]:
        for offset in range(0, max_days + 1):
            observed = self._query_sse_daily_name(
                code, target + timedelta(days=offset * (1 if direction >= 0 else -1))
            )
            if observed is not None:
                return observed
        return None

    def _query_sse_daily_name(self, code: str, trade_date: date) -> Optional[Dict[str, Any]]:
        cache_key = f"{code}:{trade_date}"
        if cache_key in self._sse_daily_name_cache:
            return self._sse_daily_name_cache[cache_key]
        payload = self._request_sse_json(
            "https://query.sse.com.cn/commonQuery.do",
            {
                "sqlId": "COMMON_SSE_CP_GPJCTPZ_GPLB_CJGK_MRGK_C",
                "SEC_CODE": code,
                "TX_DATE": trade_date.strftime("%Y%m%d"),
                "TX_DATE_MON": "",
                "TX_DATE_YEAR": "",
            },
        )
        rows = payload.get("result") or []
        observed = None
        if rows:
            row = rows[0]
            actual_date = self._date_text(row.get("TX_DATE"))
            name = str(row.get("SEC_NAME") or "").strip()
            if actual_date and name:
                observed = {"date": date.fromisoformat(actual_date), "name": name}
        self._sse_daily_name_cache[cache_key] = observed
        return observed

    def _request_sse_json(self, url: str, params: Dict[str, Any]) -> Dict[str, Any]:
        request_params = dict(params)
        request_params["jsonCallBack"] = "callback"
        self._throttle()
        response = requests.get(
            url,
            params=request_params,
            timeout=(5, 30),
            headers={"Referer": "https://www.sse.com.cn/", "User-Agent": "Mozilla/5.0"},
        )
        response.raise_for_status()
        text = response.content.decode("utf-8").strip()
        begin = text.find("(")
        end = text.rfind(")")
        if begin < 0 or end <= begin:
            raise SecuritySyncDataError("上交所接口返回格式异常")
        payload = json.loads(text[begin + 1:end])
        if payload.get("success") == "false":
            raise SecuritySyncDataError(str(payload.get("error") or "上交所接口返回失败"))
        return payload

    def _get_szse_name_change_events(self) -> Dict[str, List[Dict[str, Any]]]:
        with self._szse_name_change_lock:
            if (
                self._szse_name_change_events
                and self._szse_name_change_cache_expires_at > time.monotonic()
            ):
                return self._szse_name_change_events
            self._throttle()
            frame = self._with_retries(
                lambda: ak.stock_info_sz_change_name(symbol="简称变更")
            )
            events = self._normalize_szse_name_change_events(frame)
            if not events:
                raise SecuritySyncDataError("深交所未返回有效简称变更记录")
            self._szse_name_change_events = events
            self._szse_name_change_cache_expires_at = time.monotonic() + max(
                3600, CONFIG.market.security_industry_cache_seconds
            )
            return self._szse_name_change_events

    @staticmethod
    def _normalize_szse_name_change_events(
        frame: pd.DataFrame,
    ) -> Dict[str, List[Dict[str, Any]]]:
        required = {"变更日期", "证券代码", "变更前简称", "变更后简称"}
        if frame is None or frame.empty or not required.issubset(frame.columns):
            return {}
        result: Dict[str, List[Dict[str, Any]]] = {}
        for _, row in frame.iterrows():
            event_date = SecuritySyncDataService._date_text(row.get("变更日期"))
            code = re.sub(r"\D", "", str(row.get("证券代码") or "").strip()).zfill(6)
            previous_name = SecuritySyncDataService._row_text(row, ["变更前简称"])
            next_name = SecuritySyncDataService._row_text(row, ["变更后简称"])
            if not event_date or not re.fullmatch(r"\d{6}", code) or not previous_name or not next_name:
                continue
            result.setdefault(code, []).append({
                "date": date.fromisoformat(event_date),
                "previousName": previous_name,
                "nextName": next_name,
            })
        for rows in result.values():
            rows.sort(key=lambda item: item["date"])
        return result

    @staticmethod
    def _query_szse_name_status_history(
        symbol: str,
        events: Dict[str, List[Dict[str, Any]]],
        start_date: date,
        end_date: date,
    ) -> Dict[str, Any]:
        match = re.fullmatch(r"(\d{6})\.SZ", symbol)
        if match is None:
            raise SecuritySyncDataError("深交所简称变更历史仅覆盖深市股票")
        rows = list(events.get(match.group(1)) or [])
        if not rows:
            raise SecuritySyncDataError("深交所未提供该股票简称变更历史")
        current_name = SecuritySyncDataService._normalize_status_name(rows[0]["previousName"])
        for row in rows:
            previous_name = SecuritySyncDataService._normalize_status_name(row["previousName"])
            if previous_name != current_name:
                raise SecuritySyncDataError("深交所简称变更链不连续，拒绝推断历史状态")
            current_name = SecuritySyncDataService._normalize_status_name(row["nextName"])

        current_name = SecuritySyncDataService._normalize_status_name(rows[0]["previousName"])
        current_st = SecuritySyncDataService._is_st_or_delisting_name(current_name)
        segment_start = start_date
        segments = []
        for row in rows:
            event_date = row["date"]
            next_name = SecuritySyncDataService._normalize_status_name(row["nextName"])
            next_st = SecuritySyncDataService._is_st_or_delisting_name(next_name)
            if event_date <= start_date:
                current_name = next_name
                current_st = next_st
                continue
            if event_date > end_date:
                break
            if next_st != current_st:
                segments.append({
                    "effectiveStartDate": str(segment_start),
                    "effectiveEndDate": str(event_date - timedelta(days=1)),
                    "listedFlag": True,
                    "stFlag": current_st,
                })
                segment_start = event_date
            current_name = next_name
            current_st = next_st
        segments.append({
            "effectiveStartDate": str(segment_start),
            "effectiveEndDate": str(end_date),
            "listedFlag": True,
            "stFlag": current_st,
        })
        return {
            "symbol": symbol,
            "firstObservationDate": str(start_date),
            "lastObservationDate": str(end_date),
            "segments": segments,
            "error": None,
        }

    @staticmethod
    def _normalize_status_name(value: Any) -> str:
        normalized = unicodedata.normalize("NFKC", str(value or "")).upper()
        return re.sub(r"\s+", "", normalized)

    @staticmethod
    def _is_st_or_delisting_name(value: Any) -> bool:
        normalized = SecuritySyncDataService._normalize_status_name(value)
        return bool(re.match(r"^(?:S|G)?\*?ST", normalized)) or normalized.startswith("PT") or "退" in normalized

    def _query_baostock_status_history(
        self, symbol: str, start_date: date, end_date: date
    ) -> Dict[str, Any]:
        match = re.fullmatch(r"(\d{6})\.(SH|SZ|BJ)", symbol)
        if match is None:
            raise SecuritySyncDataError("股票代码格式无效")
        provider_code = f"{match.group(2).lower()}.{match.group(1)}"
        query_result = bs.query_history_k_data_plus(
            provider_code,
            "date,code,tradestatus,isST",
            start_date=str(start_date),
            end_date=str(end_date),
            frequency="d",
            adjustflag="3",
        )
        if str(getattr(query_result, "error_code", "")) != "0":
            raise SecuritySyncDataError(
                "BaoStock历史状态查询失败："
                + str(getattr(query_result, "error_msg", "未知错误"))
            )
        fields = list(getattr(query_result, "fields", []) or [])
        rows = []
        while query_result.next():
            rows.append(query_result.get_row_data())
        frame = pd.DataFrame(rows, columns=fields)
        segments = self._normalize_baostock_status_segments(frame)
        if not segments:
            raise SecuritySyncDataError("BaoStock未返回可用isST历史")
        return {
            "symbol": symbol,
            "firstObservationDate": segments[0]["effectiveStartDate"],
            "lastObservationDate": segments[-1]["effectiveEndDate"],
            "segments": segments,
            "error": None,
        }

    @staticmethod
    def _normalize_baostock_status_segments(
        frame: pd.DataFrame,
    ) -> List[Dict[str, Any]]:
        required = {"date", "isST"}
        if frame is None or frame.empty or not required.issubset(frame.columns):
            return []
        observations = []
        for _, row in frame.iterrows():
            observation_date = SecuritySyncDataService._date_text(row.get("date"))
            raw_st = str(row.get("isST") or "").strip()
            if not observation_date or raw_st not in {"0", "1"}:
                continue
            observations.append((date.fromisoformat(observation_date), raw_st == "1"))
        if not observations:
            return []
        observations.sort(key=lambda item: item[0])
        deduplicated = []
        for item in observations:
            if deduplicated and deduplicated[-1][0] == item[0]:
                deduplicated[-1] = item
            else:
                deduplicated.append(item)
        result = []
        segment_start, segment_st = deduplicated[0]
        previous_date = segment_start
        for observation_date, st_flag in deduplicated[1:]:
            if st_flag != segment_st:
                result.append(
                    {
                        "effectiveStartDate": str(segment_start),
                        "effectiveEndDate": str(observation_date - timedelta(days=1)),
                        "listedFlag": True,
                        "stFlag": segment_st,
                    }
                )
                segment_start = observation_date
                segment_st = st_flag
            previous_date = observation_date
        result.append(
            {
                "effectiveStartDate": str(segment_start),
                "effectiveEndDate": str(previous_date),
                "listedFlag": True,
                "stFlag": segment_st,
            }
        )
        return result

    @staticmethod
    def _parse_status_date(value: str, label: str) -> date:
        try:
            return date.fromisoformat((value or "").strip())
        except ValueError as exc:
            raise SecuritySyncDataError(f"历史状态{label}必须为YYYY-MM-DD") from exc

    def _load_eastmoney_industry_items(self) -> Tuple[List[Dict[str, Any]], List[str]]:
        self._throttle()
        boards = self._with_retries(ak.stock_board_industry_name_em)
        if boards is None or boards.empty:
            raise SecuritySyncDataError("东方财富未返回行业板块清单")
        result: Dict[str, Dict[str, Any]] = {}
        conflicts = set()
        failures = []
        for _, board in boards.iterrows():
            board_name = self._row_text(board, ["板块名称", "行业名称", "名称"])
            board_code = self._row_text(board, ["板块代码", "行业代码", "代码"])
            if not board_name:
                continue
            try:
                self._throttle()
                members = self._with_retries(
                    lambda name=board_name: ak.stock_board_industry_cons_em(symbol=name)
                )
            except Exception as exc:
                failures.append(board_name + ":" + type(exc).__name__)
                continue
            if members is None or members.empty:
                failures.append(board_name + ":EMPTY")
                continue
            for _, member in members.iterrows():
                raw_code = self._row_text(member, ["代码", "股票代码", "证券代码"])
                code = re.sub(r"\D", "", raw_code or "")[:6]
                if not re.fullmatch(r"\d{6}", code):
                    continue
                market = (
                    "SH" if code.startswith(("5", "6", "9"))
                    else "BJ" if code.startswith(("4", "8"))
                    else "SZ"
                )
                symbol = f"{code}.{market}"
                if symbol in result and result[symbol]["industryName"] != board_name:
                    conflicts.add(symbol)
                    continue
                result[symbol] = {
                    "symbol": symbol,
                    "code": code,
                    "name": self._row_text(member, ["名称", "股票名称", "证券简称"]) or code,
                    "industryCode": board_code,
                    "industryName": board_name,
                    "classification": "东方财富行业板块",
                    "sourceUpdateDate": str(date.today()),
                }
        for symbol in conflicts:
            result.pop(symbol, None)
        items = sorted(result.values(), key=lambda item: item["symbol"])
        if len(items) < 1000:
            raise SecuritySyncDataError(f"东方财富行业覆盖仅{len(items)}只，低于安全下限1000只")
        warnings = []
        if failures:
            warnings.append(f"{len(failures)}个行业板块抓取失败，后端将继续执行全市场覆盖率门槛")
        if conflicts:
            warnings.append(f"{len(conflicts)}只股票存在多行业冲突，本次已剔除")
        return items, warnings

    def _load_sina_industry_items(self) -> Tuple[List[Dict[str, Any]], List[str]]:
        self._throttle()
        boards = self._with_retries(
            lambda: ak.stock_sector_spot(indicator="新浪行业")
        )
        if boards is None or boards.empty:
            raise SecuritySyncDataError("新浪未返回行业板块清单")

        result: Dict[str, Dict[str, Any]] = {}
        conflicts = set()
        failures = []
        for _, board in boards.iterrows():
            board_code = self._row_text(board, ["label", "板块代码", "代码"])
            board_name = self._row_text(board, ["板块", "板块名称", "行业名称", "名称"])
            if not board_code or not board_name:
                continue
            try:
                self._throttle()
                members = self._with_retries(
                    lambda code=board_code: ak.stock_sector_detail(sector=code)
                )
            except Exception as exc:
                failures.append(board_name + ":" + type(exc).__name__)
                continue
            if members is None or members.empty:
                failures.append(board_name + ":EMPTY")
                continue
            for _, member in members.iterrows():
                raw_code = self._row_text(
                    member, ["code", "代码", "股票代码", "证券代码", "symbol"]
                )
                code = re.sub(r"\D", "", raw_code or "")[:6]
                if not re.fullmatch(r"\d{6}", code):
                    continue
                market = (
                    "SH" if code.startswith(("5", "6", "9"))
                    else "BJ" if code.startswith(("4", "8"))
                    else "SZ"
                )
                symbol = f"{code}.{market}"
                if symbol in result and result[symbol]["industryName"] != board_name:
                    conflicts.add(symbol)
                    continue
                result[symbol] = {
                    "symbol": symbol,
                    "code": code,
                    "name": self._row_text(member, ["name", "名称", "股票名称", "证券简称"]) or code,
                    "industryCode": board_code,
                    "industryName": board_name,
                    "classification": "新浪行业分类",
                    "sourceUpdateDate": str(date.today()),
                }
        for symbol in conflicts:
            result.pop(symbol, None)
        items = sorted(result.values(), key=lambda item: item["symbol"])
        if len(items) < 1000:
            raise SecuritySyncDataError(f"新浪行业覆盖仅{len(items)}只，低于安全下限1000只")
        warnings = ["新浪行业为当前快照且覆盖范围有限，后端仅更新有效匹配标的"]
        if failures:
            warnings.append(f"{len(failures)}个新浪行业板块抓取失败")
        if conflicts:
            warnings.append(f"{len(conflicts)}只股票存在多行业冲突，本次已剔除")
        return items, warnings

    def _industry_result(
        self,
        items: List[Dict[str, Any]],
        provider: str,
        source: str,
        industry_date: str,
        warnings: List[str],
    ) -> Dict[str, Any]:
        industry_names = {item["industryName"] for item in items}
        if len(industry_names) < 20:
            raise SecuritySyncDataError(f"{provider}行业数量仅{len(industry_names)}类，低于安全下限20类")
        update_dates = [item["sourceUpdateDate"] for item in items if item.get("sourceUpdateDate")]
        return {
            "provider": provider,
            "source": source,
            "classification": self._dominant_classification(items),
            "snapshotDate": industry_date or (max(update_dates) if update_dates else str(date.today())),
            "dataTime": iso_datetime(datetime.now(self._zone)),
            "itemCount": len(items),
            "industryCount": len(industry_names),
            "items": items,
            "warnings": warnings,
        }

    @staticmethod
    def _normalize_baostock_industries(frame: pd.DataFrame) -> List[Dict[str, Any]]:
        required = {"code", "industry"}
        if frame is None or frame.empty or not required.issubset(frame.columns):
            return []
        result: Dict[str, Dict[str, Any]] = {}
        for _, row in frame.iterrows():
            raw_code = str(row.get("code") or "").strip().lower()
            match = re.fullmatch(r"(sh|sz|bj)\.(\d{6})", raw_code)
            if match is None:
                continue
            industry_name = str(row.get("industry") or "").strip()
            if not industry_name or industry_name.lower() in {"nan", "none", "其它", "其他"}:
                continue
            market = match.group(1).upper()
            code = match.group(2)
            symbol = f"{code}.{market}"
            item = {
                "symbol": symbol,
                "code": code,
                "name": str(row.get("code_name") or "").strip() or code,
                "industryCode": None,
                "industryName": industry_name,
                "classification": str(row.get("industryClassification") or "").strip() or "BaoStock",
                "sourceUpdateDate": SecuritySyncDataService._date_text(row.get("updateDate")),
            }
            previous = result.get(symbol)
            if previous is None or (item["sourceUpdateDate"] or "") >= (previous["sourceUpdateDate"] or ""):
                result[symbol] = item
        return sorted(result.values(), key=lambda item: item["symbol"])

    @staticmethod
    def _date_text(value: Any) -> Optional[str]:
        if value is None or pd.isna(value):
            return None
        text = str(value).strip()
        if re.fullmatch(r"\d{8}(?:\.0)?", text):
            text = text[:8]
            try:
                return datetime.strptime(text, "%Y%m%d").date().isoformat()
            except ValueError:
                return None
        parsed = pd.to_datetime(value, errors="coerce")
        return None if pd.isna(parsed) else str(parsed.date())

    @staticmethod
    def _dominant_classification(items: List[Dict[str, Any]]) -> str:
        counts: Dict[str, int] = {}
        for item in items:
            name = str(item.get("classification") or "BaoStock")
            counts[name] = counts.get(name, 0) + 1
        return max(counts, key=counts.get) if counts else "BaoStock"

    def _normalize_convertible_bonds(
        self,
        frame: pd.DataFrame,
        redemption_map: Optional[Dict[str, Dict[str, Any]]] = None,
    ) -> List[Dict[str, Any]]:
        if frame is None or frame.empty:
            return []
        result = []
        redemption_map = redemption_map or {}
        now_text = iso_datetime(datetime.now(self._zone))
        for _, row in frame.iterrows():
            code = self._row_text(row, ["债券代码", "转债代码", "代码", "bond_code", "symbol"])
            code = re.sub(r"\D", "", code or "")[:6]
            if not re.fullmatch(r"\d{6}", code):
                continue
            market = self._bond_market(code)
            name = self._row_text(row, ["债券简称", "转债简称", "名称", "bond_name", "name"]) or code
            redemption = redemption_map.get(code) or {}
            underlying_code = redemption.get("underlyingCode") or self._normalize_underlying_symbol(self._row_text(row, ["正股代码", "股票代码", "stock_code", "underlying_code"]))
            underlying_name = redemption.get("underlyingName") or self._row_text(row, ["正股简称", "股票简称", "stock_name", "underlying_name"])
            conversion_price = redemption.get("conversionPrice")
            if conversion_price is None:
                conversion_price = self._row_number(row, ["转股价", "转股价格", "convert_price", "conversion_price"])
            maturity_date = redemption.get("maturityDate") or self._row_date(row, ["到期日", "到期日期", "maturity_date", "expire_date"])
            redemption_status = redemption.get("redemptionStatus")
            redemption_updated = bool(redemption)
            complete = bool(underlying_code and conversion_price is not None and maturity_date)
            if complete:
                master_status = "AVAILABLE"
                master_message = "可转债核心主数据和行情已覆盖；强赎状态按独立数据状态展示"
            else:
                master_status = "PARTIAL"
                master_message = "可转债清单和行情已接入，正股/转股价/到期日等核心字段待补齐"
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
                "redemptionStatusUpdated": redemption_updated,
                "redemptionStatusUpdateTime": now_text if redemption_updated else None,
                "masterDataStatus": master_status,
                "masterDataMessage": master_message,
                "masterDataUpdateTime": now_text,
            })
        return result

    def _normalize_redemption_snapshot(
        self, frame: Optional[pd.DataFrame]
    ) -> Dict[str, Dict[str, Any]]:
        if frame is None or frame.empty:
            return {}
        result: Dict[str, Dict[str, Any]] = {}
        for _, row in frame.iterrows():
            code = self._row_text(row, ["代码", "债券代码", "转债代码", "bond_code"])
            code = re.sub(r"\D", "", code or "")[:6]
            if not re.fullmatch(r"\d{6}", code):
                continue
            raw_status = self._row_text(row, ["强赎状态", "赎回状态", "redemption_status"])
            result[code] = {
                "underlyingCode": self._normalize_underlying_symbol(
                    self._row_text(row, ["正股代码", "股票代码", "underlying_code"])
                ),
                "underlyingName": self._row_text(row, ["正股名称", "正股简称", "underlying_name"]),
                "conversionPrice": self._row_number(row, ["转股价", "转股价格", "conversion_price"]),
                "maturityDate": self._row_date(row, ["到期日", "到期日期", "maturity_date"]),
                "redemptionStatus": raw_status or "正常",
            }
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
        if security_type == "CONCEPT":
            return self._load_concept_daily(
                symbol=symbol,
                count=count,
                adjust_type=adjust_type,
            )
        if security_type == "CONVERTIBLE_BOND":
            return self._load_convertible_bond_daily(
                symbol=symbol,
                count=count,
                adjust_type=adjust_type,
            )
        if security_type == "INDEX":
            return self._load_index_daily(
                symbol=symbol,
                count=count,
                adjust_type=adjust_type,
                force_refresh=force_refresh,
            )
        code, _ = normalize_symbol(symbol)
        market = symbol.split(".", 1)[1].lower()
        public_symbol = f"{market}{code}"
        adjust = ADJUST_MAP[adjust_type]
        end = datetime.now(self._zone).date()
        lookback_days = max(45, int(count * 1.8) + 365)
        start = end - timedelta(days=lookback_days)

        loaders: List[Tuple[str, Callable[[], pd.DataFrame], float]] = []
        if security_type == "STOCK" and market in {"sh", "sz", "bj"}:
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
        # The Tencent history endpoint does not support Beijing Stock Exchange
        # symbols and currently raises KeyError for 920xxx codes. Skipping that
        # known-invalid request avoids two retries for every BSE security.
        if market in {"sh", "sz"}:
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
        # Batch history requests use the first valid historical provider. The
        # multi-provider latest-date chase is reserved for explicit manual
        # refreshes because it serializes three remote calls per symbol.
        seek_latest = force_refresh and self._should_seek_latest_bar(end)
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
                # Parsing/schema failures belong to the current provider. They
                # must not prevent the next provider from being attempted.
                detail = " ".join(str(exc).split())
                if not detail:
                    detail = repr(exc)
                failures.append(
                    f"{source}:{type(exc).__name__}({detail[:120]})"
                )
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

    def _load_concept_daily(
        self, symbol: str, count: int, adjust_type: str
    ) -> Dict[str, Any]:
        code = symbol.split(".", 1)[1]
        # stock_board_concept_hist_em 接收概念名称，不接收 BKxxxx 代码。
        # 目录接口同时返回代码和名称，因此先做一次代码到名称的解析，
        # 保留对外统一使用 CONCEPT.BKxxxx 的标的编码。
        catalog = self.concepts(force_refresh=False).get("items") or []
        matched = next(
            (item for item in catalog if str(item.get("sectorCode", "")).upper() == code.upper()),
            None,
        )
        concept_name = str(matched.get("sectorName", "")).strip() if matched else ""
        if not concept_name:
            raise SecuritySyncDataError(f"AKShare未找到概念代码{code}对应的名称")
        self._throttle()
        frame = self._with_retries(
            lambda: ak.stock_board_concept_hist_em(
                symbol=concept_name, period="daily", start_date="19900101", end_date=f"{date.today():%Y%m%d}"
            )
        )
        normalized = self._normalize_daily_frame(frame, 1.0)
        if normalized.empty:
            raise SecuritySyncDataError(f"AKShare概念板块{code}未返回日K")
        result = self._daily_result(
            symbol=symbol,
            security_type="CONCEPT",
            adjust_type="none",
            source="AKShare东方财富概念板块日K",
            frame=normalized,
            count=count,
        )
        result["warnings"] = ["概念板块日K为不复权口径；复权参数仅用于兼容统一接口"]
        return result

    def _load_index_daily(
        self,
        symbol: str,
        count: int,
        adjust_type: str,
        force_refresh: bool,
    ) -> Dict[str, Any]:
        _, normalized_symbol = normalize_symbol(symbol)
        try:
            trend = INDEX_DATA_SERVICE.trend(
                code=normalized_symbol,
                period="day",
                limit=count,
                force_refresh=force_refresh,
            )
            points = list(trend.get("points") or [])
            if not points:
                raise SecuritySyncDataError("AKShare指数日K返回空数据")
            items = []
            previous_close = number(trend.get("prevClose"))
            for point in points:
                trade_date = pd.to_datetime(
                    point.get("time"), errors="coerce"
                )
                if pd.isna(trade_date):
                    continue
                close_price = number(point.get("closePrice"))
                timestamp = int(
                    datetime.combine(
                        trade_date.date(), day_time.min, tzinfo=self._zone
                    ).timestamp()
                    * 1000
                )
                items.append(
                    {
                        "tradeDate": str(trade_date.date()),
                        "openPrice": number(point.get("openPrice")),
                        "highPrice": number(point.get("highPrice")),
                        "lowPrice": number(point.get("lowPrice")),
                        "closePrice": close_price,
                        "prevClose": previous_close,
                        "volume": int(round(number(point.get("volume")) or 0)),
                        "amount": number(point.get("amount")),
                        "timestamp": timestamp,
                    }
                )
                previous_close = close_price
            if not items:
                raise SecuritySyncDataError("AKShare指数日K不包含有效交易日")
            result = {
                "provider": "AKShare",
                "source": trend.get("source") or "AKShare指数历史行情",
                "symbol": normalized_symbol,
                "securityType": "INDEX",
                "adjustType": adjust_type,
                "dataTime": trend.get("dataTime")
                or iso_datetime(datetime.now(self._zone)),
                "items": items,
                "warnings": list(trend.get("warnings") or [])
                + ["指数日K为不复权口径；复权参数仅用于兼容现有存储键"],
            }
            return self._append_closed_index_bar(
                result, normalized_symbol, count, force_refresh
            )
        except SecuritySyncDataError:
            raise
        except Exception as exc:
            raise SecuritySyncDataError(
                "AKShare指数日K暂时不可用：" + type(exc).__name__
            ) from exc

    def _append_closed_index_bar(
        self,
        result: Dict[str, Any],
        symbol: str,
        count: int,
        force_refresh: bool,
    ) -> Dict[str, Any]:
        target_date = datetime.now(self._zone).date()
        items = list(result.get("items") or [])
        if (
            not self._should_seek_latest_bar(target_date)
            or items
            and items[-1].get("tradeDate") == str(target_date)
        ):
            return result
        try:
            snapshot = INDEX_DATA_SERVICE.snapshot(
                code=symbol,
                period="1",
                force_refresh=force_refresh,
            )
            daily = snapshot.get("intradayDailyK") or {}
            if (
                snapshot.get("stale")
                or snapshot.get("marketStatus") != "CLOSED"
                or not daily.get("closed")
                or daily.get("tradeDate") != str(target_date)
            ):
                return result
            timestamp = int(
                datetime.combine(
                    target_date, day_time.min, tzinfo=self._zone
                ).timestamp()
                * 1000
            )
            items.append(
                {
                    "tradeDate": str(target_date),
                    "openPrice": number(daily.get("openPrice")),
                    "highPrice": number(daily.get("highPrice")),
                    "lowPrice": number(daily.get("lowPrice")),
                    "closePrice": number(daily.get("closePrice")),
                    "prevClose": number(daily.get("prevClose")),
                    "volume": int(round(number(daily.get("volume")) or 0)),
                    "amount": number(daily.get("amount")),
                    "timestamp": timestamp,
                }
            )
            result["items"] = items[-count:]
            result["source"] = (
                str(result.get("source") or "AKShare指数历史行情")
                + "+收盘分时聚合"
            )
            result.setdefault("warnings", []).append(
                "历史源尚未更新当日日K，已使用收盘分钟行情补齐"
            )
        except Exception as exc:
            result.setdefault("warnings", []).append(
                "当日指数收盘K补齐失败：" + type(exc).__name__
            )
        return result

    def _load_convertible_bond_daily(
        self,
        symbol: str,
        count: int,
        adjust_type: str,
    ) -> Dict[str, Any]:
        code, normalized_symbol = normalize_symbol(symbol)
        market = normalized_symbol.split(".", 1)[1].lower()
        public_symbol = f"{market}{code}"
        try:
            self._throttle()
            frame = self._with_retries(
                lambda: ak.bond_zh_hs_cov_daily(symbol=public_symbol)
            )
            normalized = self._normalize_daily_frame(frame, 1.0)
            if normalized.empty:
                raise SecuritySyncDataError("AKShare新浪可转债日K返回空数据")
            result = self._daily_result(
                symbol=normalized_symbol,
                security_type="CONVERTIBLE_BOND",
                adjust_type=adjust_type,
                source="AKShare新浪可转债日K（不复权）",
                frame=normalized,
                count=count,
            )
            result["warnings"] = [
                "可转债日K为不复权口径；forward/backward参数仅用于兼容现有存储键"
            ]
            return result
        except SecuritySyncDataError:
            raise
        except Exception as exc:
            raise SecuritySyncDataError(
                "AKShare可转债日K暂时不可用：" + type(exc).__name__
            ) from exc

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
        # Batch history sync deliberately skips the extra minute snapshot. It
        # is an expensive best-effort enhancement for manual single-symbol
        # syncs, while the historical provider data is sufficient for batch
        # quality coverage.
        if (
            adjust_type != "forward"
            or not force_refresh
            or not self._should_seek_latest_bar(target_date)
        ):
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
    def _normalize_exchange_stock_frame(
        frame: pd.DataFrame, market: str, board: str, listed: bool
    ) -> List[Dict[str, Any]]:
        if frame is None or frame.empty:
            return []
        candidates = {
            "SH": {
                "code": ["证券代码", "公司代码"],
                "name": ["证券简称", "公司简称"],
                "listing": ["上市日期"],
                "delisting": ["终止上市日期", "暂停上市日期"],
                "industry": [],
            },
            "SZ": {
                "code": ["A股代码", "证券代码"],
                "name": ["A股简称", "证券简称"],
                "listing": ["A股上市日期", "上市日期"],
                "delisting": ["终止上市日期", "暂停上市日期"],
                "industry": ["所属行业"],
            },
            "BJ": {
                "code": ["证券代码"],
                "name": ["证券简称"],
                "listing": ["上市日期"],
                "delisting": ["终止上市日期", "暂停上市日期"],
                "industry": ["所属行业"],
            },
        }[market]
        result = []
        for _, row in frame.iterrows():
            raw_code = SecuritySyncDataService._row_text(row, candidates["code"])
            code = re.sub(r"\D", "", raw_code or "")[:6]
            if not re.fullmatch(r"\d{6}", code):
                continue
            name = SecuritySyncDataService._row_text(row, candidates["name"]) or code
            listing_date = SecuritySyncDataService._row_date(row, candidates["listing"])
            termination_date = SecuritySyncDataService._row_date(row, ["终止上市日期"])
            suspension_date = SecuritySyncDataService._row_date(row, ["暂停上市日期"])
            delisting_date = termination_date or suspension_date
            industry_name = SecuritySyncDataService._row_text(row, candidates["industry"])
            result.append(
                {
                    "symbol": f"{code}.{market}",
                    "code": code,
                    "name": name,
                    "type": "STOCK",
                    "exchange": market,
                    "region": "CN",
                    "listingDate": listing_date,
                    "delistingDate": delisting_date,
                    "delistingStatus": (
                        "DELISTED" if termination_date else "SUSPENDED" if suspension_date else None
                    ),
                    "listedFlag": listed,
                    "industryName": industry_name,
                    "industrySource": "EXCHANGE" if industry_name else None,
                    "classification": "交易所公开行业" if industry_name else None,
                    "board": board,
                }
            )
        return result

    @staticmethod
    def _normalize_cninfo_industry_history(
        frame: Optional[pd.DataFrame],
    ) -> List[Dict[str, Any]]:
        required = {"分类标准", "行业编码", "变更日期"}
        if frame is None or frame.empty or not required.issubset(frame.columns):
            return []
        selected = []
        for _, row in frame.iterrows():
            classification = SecuritySyncDataService._row_text(row, ["分类标准"])
            if not classification or not (
                "证监会行业分类标准" in classification
                or "中国上市公司协会" in classification
            ):
                continue
            effective_date = SecuritySyncDataService._row_date(row, ["变更日期"])
            industry_name = SecuritySyncDataService._row_text(
                row, ["行业大类", "行业中类", "行业门类", "行业次类"]
            )
            if not effective_date or not industry_name:
                continue
            selected.append(
                {
                    "effectiveStartDate": effective_date,
                    "industryCode": SecuritySyncDataService._row_text(row, ["行业编码"]),
                    "industryName": industry_name,
                    "classification": classification,
                }
            )
        by_date: Dict[str, Dict[str, Any]] = {}
        for item in selected:
            existing = by_date.get(item["effectiveStartDate"])
            if existing is None or "中国上市公司协会" in item["classification"]:
                by_date[item["effectiveStartDate"]] = item
        return [by_date[key] for key in sorted(by_date)]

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
                "BJ" if code.startswith(("4", "8", "92"))
                else "SH" if code.startswith(("5", "6", "9"))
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
                    "listedFlag": True,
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
                    "listedFlag": True,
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
