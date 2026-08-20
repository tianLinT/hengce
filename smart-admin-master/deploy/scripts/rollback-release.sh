#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 1 ]]; then
  echo "Usage: bash scripts/rollback-release.sh /opt/hengce-quant/deploy/backups/releases/YYYYMMDD-HHMMSS"
  echo
  echo "说明：只回滚后端 JAR、PC/mobile 静态文件、AKShare 源码；不会回滚或删除 MySQL/Redis 数据。"
  exit 1
fi

DEPLOY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PROJECT_DIR="$(dirname "$DEPLOY_DIR")"
backup_dir="$(readlink -f "$1")"

case "$backup_dir" in
  "$DEPLOY_DIR/backups/releases"/*) ;;
  *)
    echo "Invalid backup dir: $backup_dir"
    echo "备份目录必须位于：$DEPLOY_DIR/backups/releases/"
    exit 1
    ;;
esac

[[ -d "$backup_dir" ]] || { echo "Backup dir not found: $backup_dir"; exit 1; }

cd "$DEPLOY_DIR"

has_backend=0
has_frontend=0
has_akshare=0

[[ -f "$backup_dir/backend.jar" ]] && has_backend=1
[[ -d "$backup_dir/pc" || -d "$backup_dir/mobile" ]] && has_frontend=1
[[ -d "$backup_dir/akshare-service" ]] && has_akshare=1

if [[ "$has_backend" -eq 0 && "$has_frontend" -eq 0 && "$has_akshare" -eq 0 ]]; then
  echo "备份目录中没有可回滚的应用组件：$backup_dir"
  exit 1
fi

echo "准备回滚到：$backup_dir"
echo "将恢复的组件："
[[ "$has_backend" -eq 1 ]] && echo "- backend.jar"
[[ -d "$backup_dir/pc" ]] && echo "- PC 前端"
[[ -d "$backup_dir/mobile" ]] && echo "- 移动网页"
[[ "$has_akshare" -eq 1 ]] && echo "- AKShare 服务"
echo
echo "数据库不会回滚；如需数据库回滚，请使用 scripts/restore.sh 和明确的数据库备份。"
echo
read -r -p "确认回滚请输入 ROLLBACK ：" confirm
if [[ "$confirm" != "ROLLBACK" ]]; then
  echo "已取消回滚。"
  exit 1
fi

timestamp="$(date +%Y%m%d-%H%M%S)"
undo_dir="$DEPLOY_DIR/backups/releases/pre-rollback-$timestamp"
mkdir -p "$undo_dir"

if [[ "$has_backend" -eq 1 ]]; then
  [[ -f artifacts/backend.jar ]] && cp -a artifacts/backend.jar "$undo_dir/backend.jar"
  install -m 0644 "$backup_dir/backend.jar" artifacts/backend.jar.rollback
  mv -f artifacts/backend.jar.rollback artifacts/backend.jar
fi

if [[ -d "$backup_dir/pc" ]]; then
  [[ -d artifacts/pc ]] && cp -a artifacts/pc "$undo_dir/pc"
  rm -rf artifacts/pc.rollback
  cp -a "$backup_dir/pc" artifacts/pc.rollback
  rm -rf artifacts/pc
  mv artifacts/pc.rollback artifacts/pc
fi

if [[ -d "$backup_dir/mobile" ]]; then
  [[ -d artifacts/mobile ]] && cp -a artifacts/mobile "$undo_dir/mobile"
  rm -rf artifacts/mobile.rollback
  cp -a "$backup_dir/mobile" artifacts/mobile.rollback
  rm -rf artifacts/mobile
  mv artifacts/mobile.rollback artifacts/mobile
fi

if [[ "$has_akshare" -eq 1 ]]; then
  [[ -d "$PROJECT_DIR/akshare-service" ]] && cp -a "$PROJECT_DIR/akshare-service" "$undo_dir/akshare-service"
  rm -rf "$PROJECT_DIR/akshare-service.rollback"
  cp -a "$backup_dir/akshare-service" "$PROJECT_DIR/akshare-service.rollback"
  rm -rf "$PROJECT_DIR/akshare-service"
  mv "$PROJECT_DIR/akshare-service.rollback" "$PROJECT_DIR/akshare-service"
fi

if [[ "$has_akshare" -eq 1 ]]; then
  docker compose build akshare
  docker compose up -d --force-recreate akshare
fi

if [[ "$has_backend" -eq 1 ]]; then
  docker compose up -d --force-recreate backend
fi

if [[ "$has_frontend" -eq 1 ]]; then
  docker compose up -d --force-recreate nginx
fi

echo
docker compose ps
echo
echo "✅ 回滚完成。回滚前状态已备份到：$undo_dir"
echo "建议立即执行：bash scripts/post-deploy-verify.sh"
