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
tmp_output="${output}.tmp.$$"
marker="backups/LATEST_DB_BACKUP"
min_bytes="${MIN_BACKUP_BYTES:-10240}"
trap 'rm -f "$tmp_output"' EXIT

docker compose exec -T mysql mysqldump \
  -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" \
  --no-tablespaces --single-transaction --quick --routines --events --triggers --hex-blob \
  "$MYSQL_DATABASE" | gzip -9 > "$tmp_output"

if [ ! -s "$tmp_output" ]; then
  echo "Backup file is empty: $output" >&2
  exit 2
fi

size="$(wc -c < "$tmp_output" | tr -d ' ')"
if [ "$size" -lt "$min_bytes" ]; then
  echo "Backup file is too small: $output (${size} bytes; minimum ${min_bytes})" >&2
  exit 2
fi

if ! gzip -t "$tmp_output"; then
  echo "Backup gzip integrity check failed: $output" >&2
  exit 2
fi

mv -f "$tmp_output" "$output"
if command -v sha256sum >/dev/null 2>&1; then
  checksum="$(sha256sum "$output" | awk '{print $1}')"
else
  checksum="unavailable"
fi

cat > "$marker" <<EOF
file=$DEPLOY_DIR/$output
database=$MYSQL_DATABASE
created_at=$(date '+%Y-%m-%d %H:%M:%S')
size_bytes=$size
sha256=$checksum
restore_check=bash scripts/restore-check.sh "$DEPLOY_DIR/$output"
EOF

find backups -maxdepth 1 -name "${MYSQL_DATABASE}-*.sql.gz" -type f -mtime +14 -delete
echo "Backup created: $DEPLOY_DIR/$output (${size} bytes)"
echo "Backup sha256: $checksum"
