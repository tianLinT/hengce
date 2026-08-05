#!/usr/bin/env bash
set -euo pipefail

DEPLOY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$DEPLOY_DIR"

docker compose exec -T akshare python - <<'PY'
import json
import time
import urllib.parse
import urllib.request

cases = [("600519.SH", "STOCK"), ("000001.SZ", "STOCK"), ("510300.SH", "ETF")]

def request(symbol, security_type, force_refresh):
    query = urllib.parse.urlencode({
        "securityType": security_type,
        "period": "1",
        "forceRefresh": str(force_refresh).lower(),
    })
    url = f"http://127.0.0.1:18081/api/market/snapshot/{symbol}?{query}"
    started = time.perf_counter()
    with urllib.request.urlopen(url, timeout=20) as response:
        payload = json.load(response)
    return (time.perf_counter() - started) * 1000, payload

print("symbol       cold(ms)  warm(ms)  source             quoteTime")
print("------------ --------- --------- ------------------ -------------------")
for symbol, security_type in cases:
    cold_ms, cold = request(symbol, security_type, True)
    warm_ms, warm = request(symbol, security_type, False)
    quote = warm.get("quote") or cold.get("quote") or {}
    print(
        f"{symbol:<12} {cold_ms:>9.0f} {warm_ms:>9.0f} "
        f"{str(warm.get('source') or cold.get('source') or '--'):<18} "
        f"{str(quote.get('quoteTime') or '--')}"
    )

print("\nWaiting 6 seconds to enter the refresh-ahead window...")
time.sleep(6)
smooth_symbol, smooth_type = cases[-1]
smooth_ms, smooth = request(smooth_symbol, smooth_type, False)
print(
    f"refresh-ahead {smooth_symbol}: {smooth_ms:.0f}ms, "
    f"stale={str(bool(smooth.get('stale'))).lower()} "
    "(expected <100ms; upstream refresh continues in background)"
)
PY
