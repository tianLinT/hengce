#!/usr/bin/env bash
set -euo pipefail

DEPLOY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$DEPLOY_DIR"

for file in certs/fullchain.pem certs/private.key; do
  if [[ ! -s "$file" ]]; then
    echo "Missing $DEPLOY_DIR/$file"
    exit 1
  fi
done

chmod 600 certs/private.key
docker compose config >/dev/null
docker compose run --rm --no-deps nginx nginx -t
docker compose up -d --force-recreate nginx

curl -fsS http://127.0.0.1/health
curl -kfsS --resolve hengce.cloud:443:127.0.0.1 https://hengce.cloud/health
docker compose ps nginx

echo "Domain enabled: https://hengce.cloud"
echo "Verify externally: curl -I https://hengce.cloud"
