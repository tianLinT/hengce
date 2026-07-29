# AKShare market data service

This service provides one-security-at-a-time quotes, minute bars, and the current intraday daily bar to the Java quant backend. It does not scan the full market during trading hours.

## Start on Windows

    cd /d D:\guupiao\smart-admin\smart-admin-master\akshare-service
    .venv\Scripts\activate.bat
    pip install -r requirements.txt
    start.bat

After startup:

- Health: http://127.0.0.1:18081/health
- OpenAPI: http://127.0.0.1:18081/docs
- Example: http://127.0.0.1:18081/api/market/snapshot/000001.SZ?securityType=STOCK&period=1

## Data rules

- Minute bars and the intraday daily bar are not persisted into the official daily K table.
- AKShare minute volume is converted from lots to shares.
- Public quotes are not exchange-direct data; clients must display quote time and stale status.
- The Python cache defaults to 10 seconds and is configurable in application.yaml.
