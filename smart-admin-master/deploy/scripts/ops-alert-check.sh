#!/usr/bin/env bash
set -u

DEPLOY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$DEPLOY_DIR"

FAILED=0
WARNED=0
ALERT_LINES=()
DISK_WARN_PCT="${DISK_WARN_PCT:-75}"
DISK_CRIT_PCT="${DISK_CRIT_PCT:-90}"
MEM_WARN_PCT="${MEM_WARN_PCT:-80}"
MEM_CRIT_PCT="${MEM_CRIT_PCT:-92}"
CPU_WARN_PCT="${CPU_WARN_PCT:-85}"
CONTAINER_MEM_WARN_PCT="${CONTAINER_MEM_WARN_PCT:-88}"
CONTAINER_CPU_WARN_PCT="${CONTAINER_CPU_WARN_PCT:-85}"
REQUIRED_CONTAINERS="${REQUIRED_CONTAINERS:-mysql redis akshare backend nginx}"

# Use a per-run directory so stale files in /tmp cannot cause permission conflicts.
TMP_DIR="$(mktemp -d "${TMPDIR:-/tmp}/hengce-ops.XXXXXX")"
trap 'rm -rf "$TMP_DIR"' EXIT

section() {
  echo
  echo "=== $1 ==="
}

ok() {
  echo "✅ $1"
}

warn() {
  echo "⚠️  $1"
  WARNED=1
  ALERT_LINES+=("WARN: $1")
}

fail() {
  echo "❌ $1"
  FAILED=1
  ALERT_LINES+=("CRITICAL: $1")
}

pct_number() {
  echo "$1" | tr -d '%,' | awk '{printf "%.0f", $1 + 0}'
}

section 'Docker 容器状态'
if ! docker compose ps >"$TMP_DIR/compose-ps.txt" 2>"$TMP_DIR/compose-ps.err"; then
  fail "docker compose ps 执行失败：$(cat "$TMP_DIR/compose-ps.err")"
else
  cat "$TMP_DIR/compose-ps.txt"
  for name in $REQUIRED_CONTAINERS; do
    line="$(grep -E "hengce-quant-${name}-1|${name}" "$TMP_DIR/compose-ps.txt" | head -n 1 || true)"
    if [ -z "$line" ]; then
      fail "容器缺失：$name"
      continue
    fi
    if echo "$line" | grep -Eiq 'unhealthy|exited|dead|restarting'; then
      fail "容器异常：$name => $line"
    elif echo "$line" | grep -Eiq 'running|healthy|up'; then
      ok "容器运行正常：$name"
    else
      warn "容器状态需人工确认：$name => $line"
    fi
  done
fi

section '磁盘容量'
disk_line="$(df -P / | awk 'NR==2 {print $5 " " $4 " " $2}')"
disk_pct="$(pct_number "$(echo "$disk_line" | awk '{print $1}')")"
disk_free_kb="$(echo "$disk_line" | awk '{print $2}')"
if [ "$disk_pct" -ge "$DISK_CRIT_PCT" ]; then
  fail "系统盘使用率 ${disk_pct}% >= ${DISK_CRIT_PCT}%，请清理日志/旧发布包或扩容"
elif [ "$disk_pct" -ge "$DISK_WARN_PCT" ]; then
  warn "系统盘使用率 ${disk_pct}% >= ${DISK_WARN_PCT}%，建议清理旧备份和日志"
else
  ok "系统盘使用率 ${disk_pct}% 正常，可用约 $((disk_free_kb / 1024))MB"
fi

section '内存使用'
if command -v free >/dev/null 2>&1; then
  mem_pct="$(free | awk '/Mem:/ {printf "%.0f", ($2-$7)*100/$2}')"
  if [ "$mem_pct" -ge "$MEM_CRIT_PCT" ]; then
    fail "内存使用率 ${mem_pct}% >= ${MEM_CRIT_PCT}%，可能导致 MySQL/AKShare/后端 OOM"
  elif [ "$mem_pct" -ge "$MEM_WARN_PCT" ]; then
    warn "内存使用率 ${mem_pct}% >= ${MEM_WARN_PCT}%，建议观察 docker stats 或降低并发任务"
  else
    ok "内存使用率 ${mem_pct}% 正常"
  fi
  free -h
else
  warn '未找到 free 命令，跳过内存检查'
fi

section 'CPU 负载'
if [ -r /proc/loadavg ]; then
  cores="$(nproc 2>/dev/null || echo 1)"
  load1="$(awk '{print $1}' /proc/loadavg)"
  load_pct="$(awk -v load_value="$load1" -v cores="$cores" 'BEGIN {printf "%.0f", load_value*100/cores}')"
  if [ "$load_pct" -ge "$CPU_WARN_PCT" ]; then
    warn "1分钟负载约 ${load_pct}% CPU容量（load=${load1}, cores=${cores}），若持续偏高需排查同步/AKShare"
  else
    ok "CPU 1分钟负载正常：load=${load1}, cores=${cores}, 约 ${load_pct}%"
  fi
else
  warn '无法读取 /proc/loadavg，跳过 CPU 负载检查'
fi

section 'Docker 资源占用'
if docker stats --no-stream --format '{{.Name}}|{{.CPUPerc}}|{{.MemPerc}}|{{.MemUsage}}' >"$TMP_DIR/docker-stats.txt" 2>"$TMP_DIR/docker-stats.err"; then
  cat "$TMP_DIR/docker-stats.txt"
  while IFS='|' read -r name cpu mem usage; do
    [ -z "$name" ] && continue
    cpu_pct="$(pct_number "$cpu")"
    mem_pct="$(pct_number "$mem")"
    if [ "$mem_pct" -ge "$CONTAINER_MEM_WARN_PCT" ]; then
      warn "容器内存偏高：$name ${mem} ${usage}"
    fi
    if [ "$cpu_pct" -ge "$CONTAINER_CPU_WARN_PCT" ]; then
      warn "容器CPU偏高：$name ${cpu}"
    fi
  done < "$TMP_DIR/docker-stats.txt"
else
  warn "docker stats 执行失败：$(cat "$TMP_DIR/docker-stats.err")"
fi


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

notify_ops_alert() {
  [ "${OPS_ALERT_PUSH_ENABLED:-true}" = "false" ] && return 0
  [ "${#ALERT_LINES[@]}" -eq 0 ] && return 0

  local secret endpoint severity host checked_time title dedup payload_file notify_output notify_error
  secret="$(load_ops_alert_secret)"
  if [ -z "$secret" ] || echo "$secret" | grep -q 'CHANGE_ME'; then
    echo 'ℹ️  未配置 PUSHPLUS_OPS_ALERT_SECRET，跳过 PushPlus 资源告警推送'
    return 0
  fi

  endpoint="${OPS_ALERT_ENDPOINT:-http://127.0.0.1:1024/quant/monitor/internal/resource-alert/pushplus}"
  severity='WARN'
  [ "$FAILED" -eq 1 ] && severity='CRITICAL'
  host="$(hostname 2>/dev/null || echo hengce-server)"
  checked_time="$(date '+%Y-%m-%d %H:%M:%S')"
  if [ "$severity" = 'CRITICAL' ]; then
    title="衡策量化：服务器资源严重告警"
  else
    title="衡策量化：服务器资源预警"
  fi
  dedup="resource:${severity}:${host}"
  payload_file="$TMP_DIR/ops-alert-payload.json"

  if command -v python3 >/dev/null 2>&1; then
    HENGCE_OPS_SECRET="$secret" \
    HENGCE_OPS_SEVERITY="$severity" \
    HENGCE_OPS_TITLE="$title" \
    HENGCE_OPS_HOST="$host" \
    HENGCE_OPS_CHECKED_TIME="$checked_time" \
    HENGCE_OPS_DEDUP="$dedup" \
    HENGCE_OPS_ALERTS="$(printf '%s\n' "${ALERT_LINES[@]}")" \
    python3 - <<'PY' > "$payload_file"
import json
import os
alerts = [line for line in os.environ.get('HENGCE_OPS_ALERTS', '').splitlines() if line]
html = []
html.append(f"<p><b>级别：</b>{os.environ.get('HENGCE_OPS_SEVERITY', 'WARN')}</p>")
html.append(f"<p><b>服务器：</b>{os.environ.get('HENGCE_OPS_HOST', '-')}</p>")
html.append(f"<p><b>检查时间：</b>{os.environ.get('HENGCE_OPS_CHECKED_TIME', '-')}</p>")
html.append("<p><b>告警明细：</b></p><ul>")
for item in alerts:
    safe = item.replace('&', '&amp;').replace('<', '&lt;').replace('>', '&gt;')
    html.append(f"<li>{safe}</li>")
html.append("</ul>")
html.append("<p><b>建议：</b>登录服务器执行 <code>cd /opt/hengce-quant/deploy && bash scripts/health-check.sh</code>，再按异常服务查看日志或重启。</p>")
print(json.dumps({
    'secret': os.environ.get('HENGCE_OPS_SECRET', ''),
    'severity': os.environ.get('HENGCE_OPS_SEVERITY', 'WARN'),
    'title': os.environ.get('HENGCE_OPS_TITLE', '衡策量化：服务器资源预警'),
    'sourceHost': os.environ.get('HENGCE_OPS_HOST', ''),
    'checkedTime': os.environ.get('HENGCE_OPS_CHECKED_TIME', ''),
    'dedupKey': os.environ.get('HENGCE_OPS_DEDUP', ''),
    'alerts': alerts,
    'content': ''.join(html),
}, ensure_ascii=False))
PY
  else
    echo 'ℹ️  未找到 python3，跳过 PushPlus 资源告警推送'
    return 0
  fi

  if command -v curl >/dev/null 2>&1; then
    notify_output="$TMP_DIR/ops-alert-notify.out"
    notify_error="$TMP_DIR/ops-alert-notify.err"
    if curl -fsS -m 8 -H 'Content-Type: application/json' -d @"$payload_file" "$endpoint" >"$notify_output" 2>"$notify_error"; then
      echo '✅ PushPlus 管理员资源告警已上报后端'
    else
      echo "⚠️  PushPlus 管理员资源告警上报失败：$(cat "$notify_error")"
    fi
  else
    echo 'ℹ️  未找到 curl，跳过 PushPlus 资源告警推送'
  fi
}
section '处理建议'
echo '1. AKShare 或 backend CPU/内存高：先 docker compose restart akshare 或 backend，再观察日志。'
echo '2. MySQL 内存高：避开盘中执行全量同步/大回测，必要时降低并发或升级内存。'
echo '3. 磁盘高：优先清理旧发布包、过旧 backups/releases、Docker 日志；不要删除 data/mysql。'
echo '4. 容器 unhealthy：执行 docker compose logs --tail=200 服务名 定位原因。'

notify_ops_alert

if [ "$FAILED" -eq 1 ]; then
  echo
  echo '❌ 资源/容器检查失败，需要立即处理'
  exit 2
fi

if [ "$WARNED" -eq 1 ]; then
  echo
  echo '⚠️ 资源/容器检查存在预警，可继续运行但建议处理'
  exit 1
fi

echo
echo '✅ 资源/容器检查通过'
exit 0
