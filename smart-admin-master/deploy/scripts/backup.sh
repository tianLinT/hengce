#!/usr/bin/env bash
set -euo pipefail
DEPLOY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$DEPLOY_DIR"
set -a
source .env
set +a

mkdir -p backups
timestamp="$(date +%Y%m%d-%H%M%S)"
output="backups/${MYSQL_DATABASE}-${timestamp}.sql.gz"
docker compose exec -T mysql mysqldump \
  -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" \
  --no-tablespaces --single-transaction --quick --routines --events --triggers --hex-blob \
  "$MYSQL_DATABASE" | gzip -9 > "$output"

find backups -maxdepth 1 -name "${MYSQL_DATABASE}-*.sql.gz" -type f -mtime +14 -delete
echo "Backup created: $DEPLOY_DIR/$output"