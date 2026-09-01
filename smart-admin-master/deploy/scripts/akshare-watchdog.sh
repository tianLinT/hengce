#!/usr/bin/env bash
set -uo pipefail

DEPLOY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$DEPLOY_DIR"

LOG_DIR="${AKSHARE_WATCHDOG_LOG_DIR:-logs}"
mkdir -p "$LOG_DIR"
LOG_FILE="${AKSHARE_WATCHDOG_LOG_FILE:-$LOG_DIR/akshare-watchdog.log}"
STATE_FILE="${AKSHARE_WATCHDOG_STATE_FILE:-$LOG_DIR/akshare-watchdog.state}"
FAIL_THRESHOLD="${AKSHARE_WATCHDOG_FAIL_THRESHOLD:-2}"
RESTART_ENABLED="${AKSHARE_WATCHDOG_RESTART_ENABLED:-true}"
PUSH_ENABLED="${AKSHARE_WATCHDOG_PUSH_ENABLED:-true}"
RECOVERY_PROBE_ENABLED="${AKSHARE_WATCHDOG_RECOVERY_PROBE_ENABLED:-true}"
RECOVERY_ATTEMPTS="${AKSHARE_WATCHDOG_RECOVERY_ATTEMPTS:-3}"
RECOVERY_DELAY_SECONDS="${AKSHARE_WATCHDOG_RECOVERY_DELAY_SECONDS:-5}"
RECOVERY_REQUEST_TIMEOUT="${AKSHARE_WATCHDOG_RECOVERY_REQUEST_TIMEOUT:-12}"
ALERT_LINES=()
SEVERITY="WARN"
RECOVERY_REASON=""

log() {
  local message="$1"
  echo "[$(date '+%Y-%m-%d %H:%M:%S')] $message" | tee -a "$LOG_FILE"
}

load_env() {
  if [ -f .env ]; then
    set -a
    # shellcheck disable=SC1091
    source .env
    set +a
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

notify_admin() {
  [ "$PUSH_ENABLED" = "false" ] && return 0
  [ "${#ALERT_LINES[@]}" -eq 0 ] && return 0

  local secret endpoint host checked_time payload_file title
  secret="$(load_ops_alert_secret)"
  if [ -z "$secret" ] || echo "$secret" | grep -q 'CHANGE_ME'; then
    log 'ℹ️ 未配置 PUSHPLUS_OPS_ALERT_SECRET，跳过 AKShare watchdog PushPlus 通知'
    return 0
  fi
  if ! command -v python3 >/dev/null 2>&1 || ! command -v curl >/dev/null 2>&1; then
    log 'ℹ️ 未找到 python3 或 curl，跳过 AKShare watchdog PushPlus 通知'
    return 0
  fi

  endpoint="${OPS_ALERT_ENDPOINT:-http://127.0.0.1:1024/quant/monitor/internal/resource-alert/pushplus}"
  host="$(hostname 2>/dev/null || echo hengce-server)"
  checked_time="$(date '+%Y-%m-%d %H:%M:%S')"
  title="衡策量化：行情服务自动巡检"
  [ "$SEVERITY" = "CRITICAL" ] && title="衡策量化：行情服务自动重启"
  payload_file="/tmp/hengce-akshare-watchdog-alert.json"

  HENGCE_OPS_SECRET="$secret" \
  HENGCE_OPS_SEVERITY="$SEVERITY" \
  HENGCE_OPS_TITLE="$title" \
  HENGCE_OPS_HOST="$host" \
  HENGCE_OPS_CHECKED_TIME="$checked_time" \
  HENGCE_OPS_ALERTS="$(printf '%s\n' "${ALERT_LINES[@]}")" \
  python3 - <<'PY' > "$payload_file"
import json
import os
alerts = [line for line in os.environ.get('HENGCE_OPS_ALERTS', '').splitlines() if line]
html = []
html.append(f"<p><b>级别：</b>{os.environ.get('HENGCE_OPS_SEVERITY', 'WARN')}</p>")
html.append(f"<p><b>服务器：</b>{os.environ.get('HENGCE_OPS_HOST', '-')}</p>")
html.append(f"<p><b>检查时间：</b>{os.environ.get('HENGCE_OPS_CHECKED_TIME', '-')}</p>")
html.append('<p><b>巡检明细：</b></p><ul>')
for item in alerts:
    safe = item.replace('&', '&amp;').replace('<', '&lt;').replace('>', '&gt;')
    html.append(f'<li>{safe}</li>')
html.append('</ul>')
html.append('<p><b>建议：</b>登录服务器执行 <code>cd /opt/hengce-quant/deploy && bash scripts/health-check.sh</code>，再查看 <code>docker compose logs --tail=200 akshare</code>。</p>')
print(json.dumps({
    'secret': os.environ.get('HENGCE_OPS_SECRET', ''),
    'severity': os.environ.get('HENGCE_OPS_SEVERITY', 'WARN'),
    'title': os.environ.get('HENGCE_OPS_TITLE', '衡策量化：行情服务自动巡检'),
    'sourceHost': os.environ.get('HENGCE_OPS_HOST', ''),
    'checkedTime': os.environ.get('HENGCE_OPS_CHECKED_TIME', ''),
    'dedupKey': 'akshare-watchdog:' + os.environ.get('HENGCE_OPS_SEVERITY', 'WARN') + ':' + os.environ.get('HENGCE_OPS_HOST', ''),
    'alerts': alerts,
    'content': ''.join(html),
}, ensure_ascii=False))
PY

  if curl -fsS -m 8 -H 'Content-Type: application/json' -d @"$payload_file" "$endpoint" >/tmp/hengce-akshare-watchdog-notify.out 2>/tmp/hengce-akshare-watchdog-notify.err; then
    log '✅ AKShare watchdog 通知已上报后端 PushPlus 通道'
  else
    log "⚠️ AKShare watchdog 通知上报失败：$(cat /tmp/hengce-akshare-watchdog-notify.err)"
  fi
}

get_fail_count() {
  if [ -f "$STATE_FILE" ]; then
    grep -E '^fail_count=' "$STATE_FILE" | tail -n 1 | cut -d= -f2 | grep -E '^[0-9]+$' || echo 0
  else
    echo 0
  fi
}

save_state() {
  local fail_count="$1"
  cat > "$STATE_FILE" <<EOF
fail_count=${fail_count}
checked_at=$(date '+%Y-%m-%d %H:%M:%S')
EOF
}

container_line() {
  docker compose ps akshare 2>/tmp/hengce-akshare-watchdog-ps.err | tail -n +2 | head -n 1 || true
}

check_akshare() {
  local line exec_err
  if ! docker compose ps akshare >/tmp/hengce-akshare-watchdog-ps.txt 2>/tmp/hengce-akshare-watchdog-ps.err; then
    echo "docker compose ps akshare 执行失败：$(cat /tmp/hengce-akshare-watchdog-ps.err)"
    return 1
  fi
  line="$(tail -n +2 /tmp/hengce-akshare-watchdog-ps.txt | head -n 1 || true)"
  if [ -z "$line" ]; then
    echo 'AKShare 容器不存在或未创建'
    return 1
  fi
  if echo "$line" | grep -Eiq 'exited|dead|restarting'; then
    echo "AKShare 容器状态异常：$line"
    return 1
  fi
  if echo "$line" | grep -Eiq 'unhealthy'; then
    echo "AKShare 容器 healthcheck 不健康：$line"
    return 1
  fi
  if ! echo "$line" | grep -Eiq 'healthy|running|up'; then
    echo "AKShare 容器状态未就绪：$line"
    return 1
  fi

  exec_err="/tmp/hengce-akshare-watchdog-exec.err"
  if docker compose exec -T akshare python -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:18081/health', timeout=5)" >/dev/null 2>"$exec_err"; then
    return 0
  fi
  echo "AKShare /health 探测失败：$(cat "$exec_err" | tail -n 2 | tr '\n' ' ')"
  return 1
}

probe_items_endpoint() {
  local label="$1"
  local url="$2"
  local output_file="/tmp/hengce-akshare-watchdog-probe.out"
  local error_file="/tmp/hengce-akshare-watchdog-probe.err"
  if docker compose exec -T akshare python -c \
    "import json,sys,urllib.request; response=urllib.request.urlopen(sys.argv[1], timeout=int(sys.argv[2])); data=json.load(response); items=data.get('items') or []; assert data.get('provider') == 'AKShare', 'provider invalid'; assert items, 'items empty'; print(len(items))" \
    "$url" "$RECOVERY_REQUEST_TIMEOUT" >"$output_file" 2>"$error_file"; then
    echo "$label 返回 $(tr -d '\r\n' < "$output_file") 条"
    return 0
  fi
  echo "$label 失败：$(tail -n 2 "$error_file" | tr '\n' ' ')"
  return 1
}

verify_recovery() {
  if [ "$RECOVERY_PROBE_ENABLED" = "false" ]; then
    RECOVERY_REASON="已关闭业务恢复探针，仅确认 /health"
    check_akshare
    return $?
  fi

  local attempt reason stock_result etf_result index_result
  for attempt in $(seq 1 "$RECOVERY_ATTEMPTS"); do
    if ! reason="$(check_akshare)"; then
      RECOVERY_REASON="$reason"
    elif ! stock_result="$(probe_items_endpoint '股票日K探针' 'http://127.0.0.1:18081/api/security/000001.SZ/daily?securityType=STOCK&count=1&adjustType=forward')"; then
      RECOVERY_REASON="$stock_result"
    elif ! etf_result="$(probe_items_endpoint 'ETF日K探针' 'http://127.0.0.1:18081/api/security/510300.SH/daily?securityType=ETF&count=1&adjustType=forward')"; then
      RECOVERY_REASON="$etf_result"
    elif ! index_result="$(probe_items_endpoint '指数行情探针' 'http://127.0.0.1:18081/api/index/quotes')"; then
      RECOVERY_REASON="$index_result"
    else
      RECOVERY_REASON="$stock_result；$etf_result；$index_result"
      log "✅ AKShare 重启后业务恢复确认通过：$RECOVERY_REASON"
      return 0
    fi
    log "⏳ AKShare 重启后恢复确认 ${attempt}/${RECOVERY_ATTEMPTS} 未通过：$RECOVERY_REASON"
    if [ "$attempt" -lt "$RECOVERY_ATTEMPTS" ]; then
      sleep "$RECOVERY_DELAY_SECONDS"
    fi
  done
  return 1
}

restart_akshare() {
  if [ "$RESTART_ENABLED" = "false" ]; then
    log '⚠️ 已达到失败阈值，但 AKSHARE_WATCHDOG_RESTART_ENABLED=false，跳过自动重启'
    return 1
  fi
  log '开始自动重启 AKShare 容器：docker compose restart akshare'
  if docker compose restart akshare >/tmp/hengce-akshare-watchdog-restart.out 2>/tmp/hengce-akshare-watchdog-restart.err; then
    log '✅ AKShare 容器重启命令已执行'
    return 0
  fi
  log "❌ AKShare 容器重启失败：$(cat /tmp/hengce-akshare-watchdog-restart.err)"
  return 1
}

main() {
  load_env
  local reason fail_count new_count
  if reason="$(check_akshare)"; then
    save_state 0
    log '✅ AKShare 健康检查通过'
    exit 0
  fi
  [ -z "$reason" ] && reason='AKShare 健康检查失败'
  fail_count="$(get_fail_count)"
  new_count=$((fail_count + 1))
  save_state "$new_count"
  log "⚠️ AKShare 健康检查失败 ${new_count}/${FAIL_THRESHOLD}：$reason"

  if [ "$new_count" -lt "$FAIL_THRESHOLD" ]; then
    ALERT_LINES+=("WARN: AKShare 健康检查失败 ${new_count}/${FAIL_THRESHOLD}：$reason")
    SEVERITY='WARN'
    notify_admin
    exit 1
  fi

  if restart_akshare; then
    if verify_recovery; then
      save_state 0
      ALERT_LINES+=("RECOVERED: AKShare 连续失败 ${new_count} 次后已自动重启，股票/ETF/指数业务探针恢复正常。原失败原因：$reason")
      SEVERITY='CRITICAL'
      notify_admin
      exit 0
    fi
    save_state "$new_count"
    ALERT_LINES+=("CRITICAL: AKShare 已自动执行重启，但股票/ETF/指数业务探针仍未恢复。恢复检查：$RECOVERY_REASON。原失败原因：$reason")
    SEVERITY='CRITICAL'
    notify_admin
    exit 2
  fi

  ALERT_LINES+=("CRITICAL: AKShare 连续失败 ${new_count} 次，自动重启失败。失败原因：$reason")
  SEVERITY='CRITICAL'
  notify_admin
  exit 2
}

main "$@"