#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 1 ]]; then
  echo "Usage: bash import-table-data.sh /home/ubuntu/table-data-YYYYMMDD-HHMMSS.tar.gz"
  exit 1
fi

package="$(readlink -f "$1")"
[[ -f "$package" ]] || { echo "Migration package not found: $package"; exit 1; }

DEPLOY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$DEPLOY_DIR"
set -a
source .env
set +a

work_dir="$(mktemp -d /tmp/hengce-table-import.XXXXXX)"
trap 'rm -rf "$work_dir"' EXIT

case "$package" in
  *.tar.gz|*.tgz)
    tar -xzf "$package" -C "$work_dir"
    sql_file="$(find "$work_dir" -maxdepth 1 -type f -name '*.sql' | head -n 1)"
    ;;
  *.sql)
    sql_file="$package"
    ;;
  *)
    echo 'Only .sql, .tar.gz or .tgz packages are supported.'
    exit 1
    ;;
esac

[[ -n "${sql_file:-}" && -f "$sql_file" ]] || { echo 'SQL file was not found in package.'; exit 1; }

echo "Target database: $MYSQL_DATABASE"
echo "SQL file: $sql_file"
echo 'A full database backup will be created before import.'
echo 'Type IMPORT to continue:'
read -r confirmation
[[ "$confirmation" == 'IMPORT' ]] || { echo 'Cancelled'; exit 1; }

bash scripts/backup.sh

{
  echo 'SET FOREIGN_KEY_CHECKS=0;'
  echo 'START TRANSACTION;'
  cat "$sql_file"
  echo 'COMMIT;'
  echo 'SET FOREIGN_KEY_CHECKS=1;'
} | docker compose exec -T mysql mysql \
      --default-character-set=utf8mb4 \
      -uroot -p"$MYSQL_ROOT_PASSWORD" "$MYSQL_DATABASE"

echo 'Table data import completed.'
echo 'Restart backend only if the imported table is cached by the application:'
echo 'docker compose restart backend'