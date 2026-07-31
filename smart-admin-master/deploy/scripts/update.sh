#!/usr/bin/env bash
set -euo pipefail
DEPLOY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$DEPLOY_DIR"

test -f .env || { echo '.env is missing'; exit 1; }
test -f artifacts/backend.jar || { echo 'artifacts/backend.jar is missing'; exit 1; }
docker compose config >/dev/null
docker compose build akshare
docker compose up -d --remove-orphans
docker image prune -f
docker compose ps