#!/usr/bin/env bash
set -u
DEPLOY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$DEPLOY_DIR"

FAILED=0

section() {
  echo
  echo "=== $1 ==="
}

ok() {
  echo "✅ $1"
}

warn() {
  echo "⚠️  $1"
  FAILED=1
}

check_cmd() {
  local name="$1"
  shift
  if "$@"; then ok "$name"; else warn "$name"; fi
}

section 'Containers'
docker compose ps || FAILED=1

section 'HTTP entry'
check_cmd 'Nginx health: http://127.0.0.1/health' curl -fsS --max-time 8 http://127.0.0.1/health
check_cmd 'PC 首页: http://127.0.0.1/' curl -fsS --max-time 8 -o /dev/null http://127.0.0.1/
check_cmd '移动端入口: http://127.0.0.1/mobile/' curl -fsS --max-time 8 -o /dev/null http://127.0.0.1/mobile/

section 'Backend / MySQL / Redis'
check_cmd 'Backend TCP 1024' docker compose exec -T backend bash -c '</dev/tcp/127.0.0.1/1024'
check_cmd 'MySQL ping' docker compose exec -T mysql sh -c 'mysqladmin ping -h 127.0.0.1 -uroot -p"$MYSQL_ROOT_PASSWORD" --silent'
check_cmd 'Redis ping' docker compose exec -T redis sh -c 'redis-cli -a "$REDIS_PASSWORD" ping | grep -q PONG'

section 'AKShare'
check_cmd 'AKShare health' docker compose exec -T akshare python -c "import urllib.request; print(urllib.request.urlopen('http://127.0.0.1:18081/health', timeout=8).read().decode())"

section 'Resource / Docker alerts'
if bash scripts/ops-alert-check.sh; then
  ok '资源和容器阈值检查通过'
else
  warn '资源或容器阈值检查存在告警，详见上方输出'
fi
section 'Resource usage'
docker stats --no-stream || FAILED=1

section 'Disk / Memory'
df -h /
free -h || true

section 'Useful logs'
echo '后端日志:   docker compose logs --tail=200 backend'
echo 'Nginx日志: docker compose logs --tail=200 nginx'
echo 'AKShare:   docker compose logs --tail=200 akshare'
echo 'MySQL:     docker compose logs --tail=200 mysql'
echo 'Redis:     docker compose logs --tail=200 redis'

if [ "$FAILED" -eq 0 ]; then
  echo
  echo '✅ 健康检查通过'
  exit 0
fi

echo
echo '⚠️ 健康检查存在异常，请按上方失败项查看对应日志'
exit 1
