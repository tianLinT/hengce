#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 1 ]]; then
  echo "Usage: bash apply-update.sh /home/ubuntu/hengce-update-<component>.tar.gz"
  exit 1
fi

archive="$(readlink -f "$1")"
[[ -f "$archive" ]] || { echo "Update package not found: $archive"; exit 1; }

DEPLOY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PROJECT_DIR="$(dirname "$DEPLOY_DIR")"
cd "$DEPLOY_DIR"

timestamp="$(date +%Y%m%d-%H%M%S)"
backup_dir="$DEPLOY_DIR/backups/releases/$timestamp"
work_dir="$(mktemp -d /tmp/hengce-update.XXXXXX)"
trap 'rm -rf "$work_dir"' EXIT

tar -xzf "$archive" -C "$work_dir"
payload="$work_dir/hengce-update"
[[ -d "$payload" ]] || { echo 'Invalid update package.'; exit 1; }
mkdir -p "$backup_dir"
mkdir -p "$DEPLOY_DIR/backups/releases"
echo "$backup_dir" > "$DEPLOY_DIR/backups/releases/LAST_BACKUP"

backend_changed=0
frontend_changed=0
akshare_changed=0
nginx_changed=0
ops_changed=0
apply_script_changed=0
sql_changed=0

if [[ -f "$payload/backend/backend.jar" ]]; then
  cp -a artifacts/backend.jar "$backup_dir/backend.jar"
  install -m 0644 "$payload/backend/backend.jar" artifacts/backend.jar.new
  mv -f artifacts/backend.jar.new artifacts/backend.jar
  backend_changed=1
fi

if [[ -f "$payload/pc/index.html" ]]; then
  cp -a artifacts/pc "$backup_dir/pc"
  rm -rf artifacts/pc.new
  cp -a "$payload/pc" artifacts/pc.new
  rm -rf artifacts/pc
  mv artifacts/pc.new artifacts/pc
  frontend_changed=1
fi

if [[ -f "$payload/mobile/index.html" ]]; then
  cp -a artifacts/mobile "$backup_dir/mobile"
  rm -rf artifacts/mobile.new
  cp -a "$payload/mobile" artifacts/mobile.new
  rm -rf artifacts/mobile
  mv artifacts/mobile.new artifacts/mobile
  frontend_changed=1
fi

if [[ -d "$payload/akshare/app" ]]; then
  cp -a "$PROJECT_DIR/akshare-service" "$backup_dir/akshare-service"
  rm -rf "$PROJECT_DIR/akshare-service.new"
  cp -a "$payload/akshare" "$PROJECT_DIR/akshare-service.new"
  rm -rf "$PROJECT_DIR/akshare-service"
  mv "$PROJECT_DIR/akshare-service.new" "$PROJECT_DIR/akshare-service"
  akshare_changed=1
fi

if [[ -f "$payload/nginx/default.conf" ]]; then
  cp -a nginx/default.conf "$backup_dir/nginx-default.conf"
  install -m 0644 "$payload/nginx/default.conf" nginx/default.conf.new
  mv -f nginx/default.conf.new nginx/default.conf
  nginx_changed=1
fi

if [[ -f "$payload/ops/ops-alert-check.sh" ]]; then
  cp -a scripts/ops-alert-check.sh "$backup_dir/ops-alert-check.sh"
  install -m 0755 "$payload/ops/ops-alert-check.sh" scripts/ops-alert-check.sh.new
  mv -f scripts/ops-alert-check.sh.new scripts/ops-alert-check.sh
  ops_changed=1
fi

if [[ -f "$payload/ops/apply-update.sh" ]]; then
  cp -a scripts/apply-update.sh "$backup_dir/apply-update.sh"
  install -m 0755 "$payload/ops/apply-update.sh" scripts/apply-update.sh.new
  mv -f scripts/apply-update.sh.new scripts/apply-update.sh
  apply_script_changed=1
fi

# SQL 随发布包落盘但不自动执行，避免应用发布未经确认改变数据库。
# 后续统一通过 scripts/apply-sql-upgrade.sh 执行并写入 checksum 记录。
if [[ -d "$payload/sql" ]]; then
  sql_release_dir="$DEPLOY_DIR/sql-releases/$timestamp"
  mkdir -p "$sql_release_dir"
  cp -a "$payload/sql/." "$sql_release_dir/"
  sql_changed=1
  echo "SQL files staged at: $sql_release_dir"
fi

if [[ "$akshare_changed" -eq 1 ]]; then
  docker compose build akshare
  docker compose up -d --force-recreate akshare
fi

if [[ "$backend_changed" -eq 1 ]]; then
  docker compose up -d --force-recreate backend
fi

if [[ "$frontend_changed" -eq 1 ]]; then
  docker compose up -d --force-recreate nginx
fi

if [[ "$nginx_changed" -eq 1 && "$frontend_changed" -eq 0 ]]; then
  docker compose up -d --force-recreate nginx
fi

docker compose ps
echo "Update applied. Backup: $backup_dir"
if [[ "$sql_changed" -eq 1 ]]; then
  echo "SQL is staged but not executed. Review and run:"
  echo "  for f in sql-releases/$timestamp/*.sql; do bash scripts/apply-sql-upgrade.sh \"$f\" 20261015-v63 \"V63 SQL upgrade\" || exit 1; done"
fi
echo
echo "Running post-deploy verification..."
if bash scripts/post-deploy-verify.sh; then
  echo "✅ Post-deploy verification passed."
else
  echo "❌ Post-deploy verification reported problems."
  echo "如确认需要回滚，执行：bash scripts/rollback-release.sh '$backup_dir'"
  exit 2
fi
