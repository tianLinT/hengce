# AKShare market data and news service

This service provides one-security-at-a-time quotes, minute bars, the current intraday daily bar, and public financial news to the Java quant backend. It does not scan the full market during trading hours.

## Start on Windows

    cd smart-admin-master\akshare-service
    py -3 -m venv .venv
    .venv\Scripts\activate.bat
    python -m pip install -r requirements.txt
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

## Run tests

测试使用 Python 标准库 `unittest`，但导入服务模块时仍需要先安装 `requirements.txt` 中的运行依赖：

```powershell
cd akshare-service
py -3 -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
.\.venv\Scripts\python.exe -m unittest discover -s tests -p "test_*.py" -v
```

项目根目录的统一验证入口也会执行相同测试：

```powershell
.\tools\verify-project.ps1 -Mode Quick
```

统一验证脚本不会自动安装依赖。临时只检查后端和 PC 时可以使用 `-SkipAkshare`，正式发布前不得跳过。
