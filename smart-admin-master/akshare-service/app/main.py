import akshare as ak
import uvicorn
from fastapi import FastAPI, HTTPException, Query

from app.config import CONFIG
from app.insight_service import INSIGHT_DATA_SERVICE, InsightDataError
from app.index_service import INDEX_DATA_SERVICE, IndexDataError
from app.market_service import MARKET_DATA_SERVICE, MarketDataError
from app.news_service import NEWS_DATA_SERVICE, NewsDataError
from app.security_sync_service import (
    SECURITY_SYNC_DATA_SERVICE,
    SecuritySyncDataError,
)


app = FastAPI(
    title="HengCe Quant AKShare Service",
    description="Realtime market data and public financial news service.",
    version="1.0.0",
)


@app.get("/health")
def health() -> dict:
    return {"status": "UP", "provider": "AKShare", "akshareVersion": ak.__version__}


@app.get("/api/market/snapshot/{symbol}")
def market_snapshot(
    symbol: str,
    security_type: str = Query("STOCK", alias="securityType"),
    period: str = Query("1"),
    trade_date: str | None = Query(None, alias="tradeDate"),
    force_refresh: bool = Query(False, alias="forceRefresh"),
) -> dict:
    try:
        if security_type.strip().upper() == "INDEX":
            if trade_date:
                raise IndexDataError("指数统一分时接口暂不支持指定历史交易日")
            return INDEX_DATA_SERVICE.snapshot(
                code=symbol,
                period=period,
                force_refresh=force_refresh,
            )
        return MARKET_DATA_SERVICE.snapshot(
            symbol=symbol,
            security_type=security_type,
            period=period,
            trade_date=trade_date,
            force_refresh=force_refresh,
        )
    except (MarketDataError, IndexDataError) as exc:
        raise HTTPException(status_code=502, detail=str(exc)) from exc

@app.get("/api/index/quotes")
def index_quotes(
    force_refresh: bool = Query(False, alias="forceRefresh"),
) -> dict:
    try:
        return INDEX_DATA_SERVICE.quotes(force_refresh=force_refresh)
    except IndexDataError as exc:
        raise HTTPException(status_code=502, detail=str(exc)) from exc


@app.get("/api/index/trend/{code}")
def index_trend(
    code: str,
    period: str = Query("intraday"),
    limit: int = Query(180, ge=1, le=2000),
    force_refresh: bool = Query(False, alias="forceRefresh"),
) -> dict:
    try:
        return INDEX_DATA_SERVICE.trend(
            code=code,
            period=period,
            limit=limit,
            force_refresh=force_refresh,
        )
    except IndexDataError as exc:
        raise HTTPException(status_code=502, detail=str(exc)) from exc
@app.get("/api/security/universe")
def security_universe(
    force_refresh: bool = Query(False, alias="forceRefresh"),
) -> dict:
    try:
        return SECURITY_SYNC_DATA_SERVICE.universe(
            force_refresh=force_refresh
        )
    except SecuritySyncDataError as exc:
        raise HTTPException(status_code=502, detail=str(exc)) from exc



@app.get("/api/security/convertible-bonds")
def convertible_bond_universe(
    force_refresh: bool = Query(False, alias="forceRefresh"),
) -> dict:
    try:
        return SECURITY_SYNC_DATA_SERVICE.convertible_bonds(
            force_refresh=force_refresh
        )
    except SecuritySyncDataError as exc:
        raise HTTPException(status_code=502, detail=str(exc)) from exc

@app.get("/api/security/indexes")
def index_universe(
    force_refresh: bool = Query(False, alias="forceRefresh"),
) -> dict:
    try:
        return SECURITY_SYNC_DATA_SERVICE.indexes(
            force_refresh=force_refresh
        )
    except SecuritySyncDataError as exc:
        raise HTTPException(status_code=502, detail=str(exc)) from exc


@app.get("/api/security/concepts")
def concept_universe(
    force_refresh: bool = Query(False, alias="forceRefresh"),
) -> dict:
    try:
        return SECURITY_SYNC_DATA_SERVICE.concepts(force_refresh=force_refresh)
    except SecuritySyncDataError as exc:
        raise HTTPException(status_code=502, detail=str(exc)) from exc


@app.get("/api/security/concepts/{code}/constituents")
def concept_constituents(
    code: str,
    name: str = Query(""),
    force_refresh: bool = Query(False, alias="forceRefresh"),
) -> dict:
    try:
        return SECURITY_SYNC_DATA_SERVICE.concept_constituents(
            code=code, name=name, force_refresh=force_refresh
        )
    except SecuritySyncDataError as exc:
        raise HTTPException(status_code=502, detail=str(exc)) from exc


@app.get("/api/security/industries")
def security_industries(
    industry_date: str = Query("", alias="date", pattern=r"^$|^\d{4}-\d{2}-\d{2}$"),
    force_refresh: bool = Query(False, alias="forceRefresh"),
) -> dict:
    try:
        return SECURITY_SYNC_DATA_SERVICE.industries(
            industry_date=industry_date,
            force_refresh=force_refresh,
        )
    except SecuritySyncDataError as exc:
        raise HTTPException(status_code=502, detail=str(exc)) from exc


@app.get("/api/security/financial-disclosures")
def financial_disclosures(
    report_date: str = Query(..., alias="reportDate", pattern=r"^\d{4}-\d{2}-\d{2}$"),
    force_refresh: bool = Query(False, alias="forceRefresh"),
) -> dict:
    try:
        return SECURITY_SYNC_DATA_SERVICE.financial_disclosures(
            report_date=report_date,
            force_refresh=force_refresh,
        )
    except SecuritySyncDataError as exc:
        raise HTTPException(status_code=502, detail=str(exc)) from exc


@app.get("/api/security/financial-metrics")
def financial_metrics(
    report_date: str = Query(..., alias="reportDate", pattern=r"^\d{4}-\d{2}-\d{2}$"),
    force_refresh: bool = Query(False, alias="forceRefresh"),
) -> dict:
    try:
        return SECURITY_SYNC_DATA_SERVICE.financial_metrics(
            report_date=report_date,
            force_refresh=force_refresh,
        )
    except SecuritySyncDataError as exc:
        raise HTTPException(status_code=502, detail=str(exc)) from exc


@app.get("/api/security/status-history")
def security_status_history(
    symbols: str = Query(..., min_length=1),
    start_date: str = Query(..., alias="startDate", pattern=r"^\d{4}-\d{2}-\d{2}$"),
    end_date: str = Query(..., alias="endDate", pattern=r"^\d{4}-\d{2}-\d{2}$"),
    symbol_windows: str = Query("", alias="symbolWindows"),
    force_refresh: bool = Query(False, alias="forceRefresh"),
) -> dict:
    try:
        return SECURITY_SYNC_DATA_SERVICE.status_histories(
            symbols=[item.strip() for item in symbols.split(",") if item.strip()],
            start_date=start_date,
            end_date=end_date,
            symbol_windows=[
                item.strip() for item in symbol_windows.split(",") if item.strip()
            ],
            force_refresh=force_refresh,
        )
    except SecuritySyncDataError as exc:
        raise HTTPException(status_code=502, detail=str(exc)) from exc


@app.get("/api/security/{symbol}/enrichment")
def security_enrichment(
    symbol: str,
    force_refresh: bool = Query(False, alias="forceRefresh"),
) -> dict:
    try:
        return SECURITY_SYNC_DATA_SERVICE.enrichment(
            symbol=symbol,
            force_refresh=force_refresh,
        )
    except SecuritySyncDataError as exc:
        raise HTTPException(status_code=502, detail=str(exc)) from exc


@app.get("/api/security/{symbol}/market-cap-history")
def security_market_cap_history(
    symbol: str,
    count: int = Query(1500, ge=1, le=5000),
    force_refresh: bool = Query(False, alias="forceRefresh"),
) -> dict:
    """Build point-in-time market-cap snapshots from raw close and dated share capital."""
    try:
        return SECURITY_SYNC_DATA_SERVICE.market_cap_history(
            symbol=symbol,
            count=count,
            force_refresh=force_refresh,
        )
    except SecuritySyncDataError as exc:
        raise HTTPException(status_code=502, detail=str(exc)) from exc

@app.get("/api/security/{symbol}/daily")
def security_daily(
    symbol: str,
    security_type: str = Query(..., alias="securityType"),
    count: int = Query(5, ge=1, le=10000),
    adjust_type: str = Query("forward", alias="adjustType"),
    force_refresh: bool = Query(False, alias="forceRefresh"),
) -> dict:
    try:
        return SECURITY_SYNC_DATA_SERVICE.daily(
            symbol=symbol,
            security_type=security_type,
            count=count,
            adjust_type=adjust_type,
            force_refresh=force_refresh,
        )
    except (SecuritySyncDataError, MarketDataError) as exc:
        raise HTTPException(status_code=502, detail=str(exc)) from exc

@app.get("/api/insight/market/{view}")
def market_insight(
    view: str,
    scope: str = Query(""),
    trade_date: str | None = Query(None, alias="tradeDate"),
    change_type: str = Query("大笔买入", alias="changeType"),
    limit: int = Query(100, ge=1, le=500),
    force_refresh: bool = Query(False, alias="forceRefresh"),
) -> dict:
    try:
        return INSIGHT_DATA_SERVICE.market(
            view=view,
            scope=scope,
            trade_date=trade_date,
            change_type=change_type,
            limit=limit,
            force_refresh=force_refresh,
        )
    except InsightDataError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc


@app.get("/api/insight/company/{symbol}")
def company_insight(
    symbol: str,
    view: str = Query("profile"),
    limit: int = Query(100, ge=1, le=200),
    force_refresh: bool = Query(False, alias="forceRefresh"),
) -> dict:
    try:
        return INSIGHT_DATA_SERVICE.company(
            symbol=symbol,
            view=view,
            limit=limit,
            force_refresh=force_refresh,
        )
    except (InsightDataError, MarketDataError) as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc

@app.get("/api/news/search")
def news_search(
    keyword: str = Query("A股"),
    keywords: str = Query(""),
    trade_date: str = Query(..., alias="tradeDate"),
    limit: int = Query(20, ge=1, le=100),
    symbols: str = Query(""),
    force_refresh: bool = Query(False, alias="forceRefresh"),
    source: str = Query("aggregate"),
) -> dict:
    try:
        return NEWS_DATA_SERVICE.search(
            keyword=keyword,
            keywords=keywords,
            trade_date=trade_date,
            limit=limit,
            symbols=symbols,
            force_refresh=force_refresh,
            source=source,
        )
    except NewsDataError as exc:
        raise HTTPException(status_code=502, detail=str(exc)) from exc


if __name__ == "__main__":
    uvicorn.run(app, host=CONFIG.server.host, port=CONFIG.server.port)
