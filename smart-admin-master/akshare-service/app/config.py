from dataclasses import dataclass
from pathlib import Path

import yaml


@dataclass(frozen=True)
class ServerConfig:
    host: str = "127.0.0.1"
    port: int = 18081


@dataclass(frozen=True)
class MarketConfig:
    cache_seconds: int = 10
    refresh_ahead_seconds: int = 5
    stale_while_refresh_seconds: int = 120
    quote_detail_cache_seconds: int = 60
    index_quote_cache_seconds: int = 30
    index_history_cache_seconds: int = 3600
    security_sync_cache_seconds: int = 300
    security_universe_cache_seconds: int = 21600
    security_industry_cache_seconds: int = 86400
    security_sync_delay_millis: int = 120
    lookback_days: int = 10
    timezone: str = "Asia/Shanghai"


@dataclass(frozen=True)
class NewsConfig:
    cache_seconds: int = 60
    max_symbols: int = 5


@dataclass(frozen=True)
class AppConfig:
    server: ServerConfig
    market: MarketConfig
    news: NewsConfig


def load_config() -> AppConfig:
    config_path = Path(__file__).resolve().parent.parent / "application.yaml"
    raw = yaml.safe_load(config_path.read_text(encoding="utf-8")) or {}
    server = raw.get("server") or {}
    market = raw.get("market") or {}
    news = raw.get("news") or {}
    market_cache_seconds = max(1, int(market.get("cache-seconds", 10)))
    refresh_ahead_seconds = max(
        0,
        min(
            max(0, market_cache_seconds - 1),
            int(market.get("refresh-ahead-seconds", 5)),
        ),
    )
    return AppConfig(
        server=ServerConfig(
            host=str(server.get("host", "127.0.0.1")),
            port=int(server.get("port", 18081)),
        ),
        market=MarketConfig(
            cache_seconds=market_cache_seconds,
            refresh_ahead_seconds=refresh_ahead_seconds,
            stale_while_refresh_seconds=max(
                market_cache_seconds,
                int(market.get("stale-while-refresh-seconds", 120)),
            ),
            quote_detail_cache_seconds=max(
                10, int(market.get("quote-detail-cache-seconds", 60))
            ),
            index_quote_cache_seconds=max(
                10, int(market.get("index-quote-cache-seconds", 30))
            ),
            index_history_cache_seconds=max(
                60, int(market.get("index-history-cache-seconds", 3600))
            ),
            security_sync_cache_seconds=max(
                30, int(market.get("security-sync-cache-seconds", 300))
            ),
            security_universe_cache_seconds=max(
                300, int(market.get("security-universe-cache-seconds", 21600))
            ),
            security_industry_cache_seconds=max(
                3600, int(market.get("security-industry-cache-seconds", 86400))
            ),
            security_sync_delay_millis=max(
                50, int(market.get("security-sync-delay-millis", 120))
            ),
            lookback_days=max(5, int(market.get("lookback-days", 10))),
            timezone=str(market.get("timezone", "Asia/Shanghai")),
        ),
        news=NewsConfig(
            cache_seconds=max(30, int(news.get("cache-seconds", 60))),
            max_symbols=max(1, min(10, int(news.get("max-symbols", 5)))),
        ),
    )


CONFIG = load_config()
