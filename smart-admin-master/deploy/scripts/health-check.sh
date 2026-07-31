#!/usr/bin/env bash
set -euo pipefail
DEPLOY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$DEPLOY_DIR"

echo '=== Containers ==='
docker compose ps
echo '=== Public entry ==='
curl -fsS http://127.0.0.1/health
echo '=== AKShare ==='
docker compose exec -T akshare python -c "import urllib.request; print(urllib.request.urlopen('http://127.0.0.1:18081/health', timeout=5).read().decode())"
echo '=== Resource usage ==='
docker stats --no-stream
echo '=== Disk ==='
df -h /