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
    quote_detail_cache_seconds: int = 60
    lookback_days: int = 10
    timezone: str = "Asia/Shanghai"


@dataclass(frozen=True)
class AppConfig:
    server: ServerConfig
    market: MarketConfig


def load_config() -> AppConfig:
    config_path = Path(__file__).resolve().parent.parent / "application.yaml"
    raw = yaml.safe_load(config_path.read_text(encoding="utf-8")) or {}
    server = raw.get("server") or {}
    market = raw.get("market") or {}
    return AppConfig(
        server=ServerConfig(
            host=str(server.get("host", "127.0.0.1")),
            port=int(server.get("port", 18081)),
        ),
        market=MarketConfig(
            cache_seconds=max(1, int(market.get("cache-seconds", 10))),
            quote_detail_cache_seconds=max(
                10, int(market.get("quote-detail-cache-seconds", 60))
            ),
            lookback_days=max(5, int(market.get("lookback-days", 10))),
            timezone=str(market.get("timezone", "Asia/Shanghai")),
        ),
    )


CONFIG = load_config()
