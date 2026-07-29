import akshare as ak
import uvicorn
from fastapi import FastAPI, HTTPException, Query

from app.config import CONFIG
from app.market_service import MARKET_DATA_SERVICE, MarketDataError


app = FastAPI(
    title="HengCe Quant AKShare Service",
    description="Single-security realtime quote, minute bars and intraday daily bar service.",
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
        return MARKET_DATA_SERVICE.snapshot(
            symbol=symbol,
            security_type=security_type,
            period=period,
            trade_date=trade_date,
            force_refresh=force_refresh,
        )
    except MarketDataError as exc:
        raise HTTPException(status_code=502, detail=str(exc)) from exc


if __name__ == "__main__":
    uvicorn.run(app, host=CONFIG.server.host, port=CONFIG.server.port)
