#!/usr/bin/env bash
set -euo pipefail
if [[ $# -ne 1 ]]; then
  echo "Usage: bash restore.sh /path/to/backup.sql[.gz]"
  exit 1
fi

DEPLOY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$DEPLOY_DIR"
set -a
source .env
set +a
backup="$1"
test -f "$backup" || { echo "Backup not found: $backup"; exit 1; }

echo "This replaces data in database $MYSQL_DATABASE. Type RESTORE to continue:"
read -r confirmation
[[ "$confirmation" == 'RESTORE' ]] || { echo 'Cancelled'; exit 1; }

docker compose exec -T mysql mysql -uroot -p"$MYSQL_ROOT_PASSWORD" -e \
  "DROP DATABASE IF EXISTS \\`${MYSQL_DATABASE}\\`; CREATE DATABASE \\`${MYSQL_DATABASE}\\` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci; GRANT ALL PRIVILEGES ON \\`${MYSQL_DATABASE}\\`.* TO '${MYSQL_USER}'@'%'; FLUSH PRIVILEGES;"

if [[ "$backup" == *.gz ]]; then
  gzip -dc "$backup" | docker compose exec -T mysql mysql -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE"
else
  docker compose exec -T mysql mysql -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE" < "$backup"
fi
docker compose restart backend
echo 'Restore completed.'