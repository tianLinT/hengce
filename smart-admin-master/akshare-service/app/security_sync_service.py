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
import baostock as bs
import pandas as pd

from app.config import CONFIG
from app.index_service import INDEX_DATA_SERVICE, INDEX_DEFINITIONS
from app.market_service import (
    MARKET_DATA_SERVICE,
    iso_datetime,
    normalize_symbol,
    number,
)


SUPPORTED_TYPES = {"STOCK", "ETF", "CONVERTIBLE_BOND", "INDEX"}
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
        self._baostock_lock = threading.Lock()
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
                "industry": [],
            },
            "SZ": {
                "code": ["A股代码", "证券代码"],
                "name": ["A股简称", "证券简称"],
                "listing": ["A股上市日期", "上市日期"],
                "industry": ["所属行业"],
            },
            "BJ": {
                "code": ["证券代码"],
                "name": ["证券简称"],
                "listing": ["上市日期"],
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
