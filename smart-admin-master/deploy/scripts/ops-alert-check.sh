#!/usr/bin/env bash
set -u

DEPLOY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$DEPLOY_DIR"

FAILED=0
WARNED=0
DISK_WARN_PCT="${DISK_WARN_PCT:-75}"
DISK_CRIT_PCT="${DISK_CRIT_PCT:-90}"
MEM_WARN_PCT="${MEM_WARN_PCT:-80}"
MEM_CRIT_PCT="${MEM_CRIT_PCT:-92}"
CPU_WARN_PCT="${CPU_WARN_PCT:-85}"
CONTAINER_MEM_WARN_PCT="${CONTAINER_MEM_WARN_PCT:-88}"
CONTAINER_CPU_WARN_PCT="${CONTAINER_CPU_WARN_PCT:-85}"
REQUIRED_CONTAINERS="${REQUIRED_CONTAINERS:-mysql redis akshare backend nginx}"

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
}

fail() {
  echo "❌ $1"
  FAILED=1
}

pct_number() {
  echo "$1" | tr -d '%,' | awk '{printf "%.0f", $1 + 0}'
}

section 'Docker 容器状态'
if ! docker compose ps >/tmp/hengce-compose-ps.txt 2>/tmp/hengce-compose-ps.err; then
  fail "docker compose ps 执行失败：$(cat /tmp/hengce-compose-ps.err)"
else
  cat /tmp/hengce-compose-ps.txt
  for name in $REQUIRED_CONTAINERS; do
    line="$(grep -E "hengce-quant-${name}-1|${name}" /tmp/hengce-compose-ps.txt | head -n 1 || true)"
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
  load_pct="$(awk -v load="$load1" -v cores="$cores" 'BEGIN {printf "%.0f", load*100/cores}')"
  if [ "$load_pct" -ge "$CPU_WARN_PCT" ]; then
    warn "1分钟负载约 ${load_pct}% CPU容量（load=${load1}, cores=${cores}），若持续偏高需排查同步/AKShare"
  else
    ok "CPU 1分钟负载正常：load=${load1}, cores=${cores}, 约 ${load_pct}%"
  fi
else
  warn '无法读取 /proc/loadavg，跳过 CPU 负载检查'
fi

section 'Docker 资源占用'
if docker stats --no-stream --format '{{.Name}}|{{.CPUPerc}}|{{.MemPerc}}|{{.MemUsage}}' >/tmp/hengce-docker-stats.txt 2>/tmp/hengce-docker-stats.err; then
  cat /tmp/hengce-docker-stats.txt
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
  done < /tmp/hengce-docker-stats.txt
else
  warn "docker stats 执行失败：$(cat /tmp/hengce-docker-stats.err)"
fi

section '处理建议'
echo '1. AKShare 或 backend CPU/内存高：先 docker compose restart akshare 或 backend，再观察日志。'
echo '2. MySQL 内存高：避开盘中执行全量同步/大回测，必要时降低并发或升级内存。'
echo '3. 磁盘高：优先清理旧发布包、过旧 backups/releases、Docker 日志；不要删除 data/mysql。'
echo '4. 容器 unhealthy：执行 docker compose logs --tail=200 服务名 定位原因。'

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
