# AKShare market data and news service

This service provides one-security-at-a-time quotes, minute bars, the current intraday daily bar, and public financial news to the Java quant backend. It does not scan the full market during trading hours.

## Start on Windows

    cd /d D:\guupiao\smart-admin\smart-admin-master\akshare-service
    .venv\Scripts\activate.bat
    pip install -r requirements.txt
    start.bat

安装新依赖或拉取更新后，需要先重新执行 `pip install -r requirements.txt`。日常重启可直接运行 `restart-akshare.bat`。

After startup:

- Health: http://127.0.0.1:18081/health
- OpenAPI: http://127.0.0.1:18081/docs
- Market example: http://127.0.0.1:18081/api/market/snapshot/000001.SZ?securityType=STOCK&period=1
- News example: http://127.0.0.1:18081/api/news/search?keyword=A%E8%82%A1&tradeDate=2026-07-30&limit=20

## Data rules

- Minute bars and the intraday daily bar are not persisted into the official daily K table.
- AKShare minute volume is converted from lots to shares.
- Public quotes are not exchange-direct data; clients must display quote time and stale status.
- Market cache defaults to 10 seconds and is configurable in application.yaml.
- News combines related-security news, Eastmoney financial flashes, and CLS flashes exposed by AKShare.
- News is filtered by trade date and topic keywords, deduplicated by headline, and cached for 60 seconds.
- Public news and market data are research inputs only and are not trading instructions.
- 当前行业依次使用 BaoStock、东方财富和新浪降级；历史行业快照只允许 BaoStock，避免当前行业倒灌历史。
