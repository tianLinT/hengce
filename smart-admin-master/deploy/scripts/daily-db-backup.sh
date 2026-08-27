#!/usr/bin/env bash
set -uo pipefail

DEPLOY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$DEPLOY_DIR"

LOG_DIR="${BACKUP_LOG_DIR:-logs}"
mkdir -p "$LOG_DIR" backups
LOG_FILE="${BACKUP_LOG_FILE:-$LOG_DIR/db-backup-cron.log}"
MIN_BACKUP_BYTES="${MIN_BACKUP_BYTES:-10240}"
BACKUP_RETENTION_DAYS="${BACKUP_RETENTION_DAYS:-14}"
BACKUP_WEEKLY_RETENTION_DAYS="${BACKUP_WEEKLY_RETENTION_DAYS:-35}"
BACKUP_PUSH_ENABLED="${BACKUP_PUSH_ENABLED:-true}"
FAILED=0
ALERT_LINES=()
BACKUP_FILE=""
START_TIME="$(date '+%Y-%m-%d %H:%M:%S')"

log() {
  local message="$1"
  echo "[$(date '+%Y-%m-%d %H:%M:%S')] $message" | tee -a "$LOG_FILE"
}

load_env() {
  if [ ! -f .env ]; then
    log '❌ 未找到 .env，无法读取数据库配置'
    return 1
  fi
  set -a
  # shellcheck disable=SC1091
  source .env
  set +a
  if [ -z "${MYSQL_DATABASE:-}" ] || [ -z "${MYSQL_USER:-}" ] || [ -z "${MYSQL_PASSWORD:-}" ]; then
    log '❌ .env 中 MYSQL_DATABASE / MYSQL_USER / MYSQL_PASSWORD 不完整'
    return 1
  fi
}

load_ops_alert_secret() {
  if [ -n "${OPS_ALERT_SECRET:-}" ]; then
    echo "$OPS_ALERT_SECRET"
    return
  fi
  if [ -n "${PUSHPLUS_OPS_ALERT_SECRET:-}" ]; then
    echo "$PUSHPLUS_OPS_ALERT_SECRET"
    return
  fi
  if [ -f .env ]; then
    grep -E '^(OPS_ALERT_SECRET|PUSHPLUS_OPS_ALERT_SECRET)=' .env | tail -n 1 | cut -d= -f2- | sed 's/^"//;s/"$//'
  fi
}

notify_backup_alert() {
  [ "$BACKUP_PUSH_ENABLED" = "false" ] && return 0
  [ "${#ALERT_LINES[@]}" -eq 0 ] && return 0

  local secret endpoint host checked_time payload_file
  secret="$(load_ops_alert_secret)"
  if [ -z "$secret" ] || echo "$secret" | grep -q 'CHANGE_ME'; then
    log 'ℹ️ 未配置 PUSHPLUS_OPS_ALERT_SECRET，跳过数据库备份 PushPlus 告警'
    return 0
  fi
  if ! command -v python3 >/dev/null 2>&1; then
    log 'ℹ️ 未找到 python3，跳过数据库备份 PushPlus 告警'
    return 0
  fi
  if ! command -v curl >/dev/null 2>&1; then
    log 'ℹ️ 未找到 curl，跳过数据库备份 PushPlus 告警'
    return 0
  fi

  endpoint="${OPS_ALERT_ENDPOINT:-http://127.0.0.1:1024/quant/monitor/internal/resource-alert/pushplus}"
  host="$(hostname 2>/dev/null || echo hengce-server)"
  checked_time="$(date '+%Y-%m-%d %H:%M:%S')"
  payload_file="/tmp/hengce-db-backup-alert.json"

  HENGCE_OPS_SECRET="$secret" \
  HENGCE_OPS_HOST="$host" \
  HENGCE_OPS_CHECKED_TIME="$checked_time" \
  HENGCE_OPS_ALERTS="$(printf '%s\n' "${ALERT_LINES[@]}")" \
  python3 - <<'PY' > "$payload_file"
import json
import os
alerts = [line for line in os.environ.get('HENGCE_OPS_ALERTS', '').splitlines() if line]
html = []
html.append('<p><b>级别：</b>CRITICAL</p>')
html.append(f"<p><b>服务器：</b>{os.environ.get('HENGCE_OPS_HOST', '-')}</p>")
html.append(f"<p><b>检查时间：</b>{os.environ.get('HENGCE_OPS_CHECKED_TIME', '-')}</p>")
html.append('<p><b>告警明细：</b></p><ul>')
for item in alerts:
    safe = item.replace('&', '&amp;').replace('<', '&lt;').replace('>', '&gt;')
    html.append(f'<li>{safe}</li>')
html.append('</ul>')
html.append('<p><b>建议：</b>登录服务器执行 <code>cd /opt/hengce-quant/deploy && bash scripts/daily-db-backup.sh</code> 查看输出；必要时执行 <code>docker compose logs --tail=200 mysql</code> 排查 MySQL。</p>')
print(json.dumps({
    'secret': os.environ.get('HENGCE_OPS_SECRET', ''),
    'severity': 'CRITICAL',
    'title': '衡策量化：数据库备份失败',
    'sourceHost': os.environ.get('HENGCE_OPS_HOST', ''),
    'checkedTime': os.environ.get('HENGCE_OPS_CHECKED_TIME', ''),
    'dedupKey': 'db-backup:failure:' + os.environ.get('HENGCE_OPS_HOST', ''),
    'alerts': alerts,
    'content': ''.join(html),
}, ensure_ascii=False))
PY

  if curl -fsS -m 8 -H 'Content-Type: application/json' -d @"$payload_file" "$endpoint" >/tmp/hengce-db-backup-notify.out 2>/tmp/hengce-db-backup-notify.err; then
    log '✅ 数据库备份失败告警已上报后端 PushPlus 通道'
  else
    log "⚠️ 数据库备份失败告警上报失败：$(cat /tmp/hengce-db-backup-notify.err)"
  fi
}

mark_failure() {
  FAILED=1
  ALERT_LINES+=("CRITICAL: $1")
  log "❌ $1"
}

make_backup() {
  local timestamp output tmp_err
  timestamp="$(date +%Y%m%d-%H%M%S)"
  output="backups/${MYSQL_DATABASE}-${timestamp}.sql.gz"
  tmp_err="/tmp/hengce-db-backup.err"
  log "开始数据库备份：${MYSQL_DATABASE}"
  if docker compose exec -T mysql mysqldump \
    -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" \
    --no-tablespaces --single-transaction --quick --routines --events --triggers --hex-blob \
    "$MYSQL_DATABASE" 2>"$tmp_err" | gzip -9 > "$output"; then
    BACKUP_FILE="$output"
  else
    rm -f "$output"
    mark_failure "mysqldump 执行失败：$(cat "$tmp_err" 2>/dev/null | tail -n 3 | tr '\n' ' ')"
    return 1
  fi

  if [ ! -s "$output" ]; then
    mark_failure "备份文件为空：$output"
    return 1
  fi
  local size
  size="$(wc -c < "$output" | tr -d ' ')"
  if [ "$size" -lt "$MIN_BACKUP_BYTES" ]; then
    mark_failure "备份文件过小：$output (${size} bytes)，低于阈值 ${MIN_BACKUP_BYTES} bytes"
    return 1
  fi
  if ! gzip -t "$output" >/tmp/hengce-db-backup-gzip.err 2>&1; then
    mark_failure "备份压缩包校验失败：$output"
    return 1
  fi
  log "✅ 数据库备份成功：$DEPLOY_DIR/$output (${size} bytes)"
}

rotate_backups() {
  find backups -maxdepth 1 -name "${MYSQL_DATABASE}-*.sql.gz" -type f -mtime +"$BACKUP_RETENTION_DAYS" ! -name '*-weekly.sql.gz' -delete
  if [ "$(date +%u)" = "7" ] && [ -n "$BACKUP_FILE" ] && [ -f "$BACKUP_FILE" ]; then
    weekly="${BACKUP_FILE%.sql.gz}-weekly.sql.gz"
    cp -p "$BACKUP_FILE" "$weekly"
    log "✅ 已保留周备份：$DEPLOY_DIR/$weekly"
  fi
  find backups -maxdepth 1 -name "${MYSQL_DATABASE}-*-weekly.sql.gz" -type f -mtime +"$BACKUP_WEEKLY_RETENTION_DAYS" -delete
}

write_latest_marker() {
  [ -n "$BACKUP_FILE" ] || return 0
  cat > backups/LATEST_DB_BACKUP <<EOF
file=$DEPLOY_DIR/$BACKUP_FILE
database=${MYSQL_DATABASE}
created_at=$(date '+%Y-%m-%d %H:%M:%S')
started_at=${START_TIME}
size_bytes=$(wc -c < "$BACKUP_FILE" | tr -d ' ')
restore_check=bash scripts/restore-check.sh "$DEPLOY_DIR/$BACKUP_FILE"
EOF
}

main() {
  if ! load_env; then
    mark_failure '数据库备份环境加载失败'
    notify_backup_alert
    exit 2
  fi
  if ! docker compose ps mysql >/dev/null 2>&1; then
    mark_failure 'MySQL 容器不可访问，无法备份数据库'
    notify_backup_alert
    exit 2
  fi
  make_backup || true
  if [ "$FAILED" -eq 0 ]; then
    rotate_backups
    write_latest_marker
    log '✅ 每日数据库备份任务完成'
    exit 0
  fi
  notify_backup_alert
  exit 2
}

main "$@"
