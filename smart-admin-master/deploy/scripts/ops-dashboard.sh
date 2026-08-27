#!/usr/bin/env bash
set -u

DEPLOY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$DEPLOY_DIR" || exit 1

SERVICE="${1:-}"
LOG_TAIL="${LOG_TAIL:-80}"

section() {
  echo
  echo "=== $1 ==="
}

safe_run() {
  local title="$1"
  shift
  echo
  echo "-- $title"
  "$@" || echo "⚠️ $title 执行失败，可继续查看其它项"
}

mysql_query() {
  docker compose exec -T mysql sh -c 'mysql -N -s -uroot -p"$MYSQL_ROOT_PASSWORD" "$MYSQL_DATABASE"' "$@"
}

usage() {
  cat <<'EOF'
Usage:
  bash scripts/ops-dashboard.sh
  bash scripts/ops-dashboard.sh backend
  LOG_TAIL=200 bash scripts/ops-dashboard.sh

用途：
  一键查看线上服务状态、资源、磁盘、最近异常日志、慢接口线索和 MySQL 运行状态。
EOF
}

if [ "$SERVICE" = "-h" ] || [ "$SERVICE" = "--help" ]; then
  usage
  exit 0
fi

section "服务状态"
safe_run "docker compose ps" docker compose ps

section "资源概览"
safe_run "docker stats" docker stats --no-stream
safe_run "磁盘 df -h" df -h /
safe_run "内存 free -h" free -h

section "入口健康"
safe_run "基础健康检查" bash scripts/health-check.sh

section "最近异常日志"
if [ -n "$SERVICE" ]; then
  safe_run "$SERVICE 最近异常" bash -c "docker compose logs --tail=${LOG_TAIL} '$SERVICE' 2>/dev/null | grep -Ei 'ERROR|Exception|WARN|timeout|SLOW|unhealthy|failed' | tail -n ${LOG_TAIL} || true"
else
  for name in backend nginx akshare mysql redis; do
    safe_run "$name 最近异常" bash -c "docker compose logs --tail=${LOG_TAIL} '$name' 2>/dev/null | grep -Ei 'ERROR|Exception|WARN|timeout|SLOW|unhealthy|failed' | tail -n 30 || true"
  done
fi

section "慢接口线索"
safe_run "后端 SLOW_API 日志" bash -c "docker compose logs --tail=1000 backend 2>/dev/null | grep -Ei 'SLOW_API|slow api|耗时|timeout' | tail -n 50 || true"

section "MySQL 运行状态"
safe_run "MySQL processlist" docker compose exec -T mysql sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" -e "SHOW FULL PROCESSLIST;"'
safe_run "MySQL 慢查询开关" docker compose exec -T mysql sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" -e "SHOW VARIABLES LIKE '\''slow_query_log'\''; SHOW VARIABLES LIKE '\''long_query_time'\'';"'
safe_run "量化接口健康聚合" mysql_query <<SQL
SELECT
  IFNULL(source_type, '-') AS source_type,
  COUNT(*) AS records,
  ROUND(AVG(avg_cost_millis), 0) AS avg_ms,
  MAX(max_cost_millis) AS max_ms,
  SUM(timeout_count) AS timeouts,
  SUM(fail_count) AS fails
FROM t_quant_data_source_health_record
WHERE create_time >= DATE_SUB(NOW(), INTERVAL 24 HOUR)
GROUP BY source_type
ORDER BY max_ms DESC
LIMIT 20;
SQL

section "常用命令"
cat <<EOF
查看日志：bash scripts/logs.sh backend|nginx|akshare|mysql|redis
重启后端：sudo docker compose restart backend
重启行情服务：sudo docker compose restart akshare
资源告警测试：DISK_WARN_PCT=1 bash scripts/ops-alert-check.sh
发布后验收：bash scripts/post-deploy-verify.sh --public-url https://你的域名
EOF
