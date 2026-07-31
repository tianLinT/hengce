#!/usr/bin/env bash
set -euo pipefail

DEPLOY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$DEPLOY_DIR"

if [[ ! -f .env ]]; then
  cp .env.example .env
  echo "Created $DEPLOY_DIR/.env. Replace all CHANGE_ME values, then rerun this script."
  exit 1
fi

if grep -q 'CHANGE_ME' .env; then
  echo "Refusing to deploy while .env contains CHANGE_ME passwords."
  exit 1
fi

set -a
source .env
set +a

for required in artifacts/backend.jar artifacts/pc/index.html artifacts/mobile/index.html backups/smart_admin_v3.sql; do
  if [[ ! -f "$required" ]]; then
    echo "Missing required file: $DEPLOY_DIR/$required"
    exit 1
  fi
done

mkdir -p data/mysql data/redis data/uploads logs/backend logs/akshare logs/nginx backups
docker compose config >/dev/null
docker compose pull mysql redis backend nginx
docker compose build akshare
docker compose up -d mysql redis

echo "Waiting for MySQL..."
for _ in $(seq 1 60); do
  if docker compose exec -T mysql mysqladmin ping -h 127.0.0.1 -uroot -p"$MYSQL_ROOT_PASSWORD" --silent >/dev/null 2>&1; then
    break
  fi
  sleep 3
done

table_count="$(docker compose exec -T mysql mysql -N -s -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='${MYSQL_DATABASE}';")"
if [[ "$table_count" == "0" ]]; then
  echo "Restoring the initial database..."
  docker compose exec -T mysql mysql -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE" < backups/smart_admin_v3.sql
else
  echo "Database already has $table_count tables; initial restore was skipped."
fi

docker compose up -d akshare backend nginx
docker compose ps
echo "Deployment started. Run: bash scripts/health-check.sh"