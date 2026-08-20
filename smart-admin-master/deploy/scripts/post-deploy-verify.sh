#!/usr/bin/env bash
set -u

DEPLOY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$DEPLOY_DIR"

PUBLIC_URL="${PUBLIC_URL:-}"
FAILED=0
WARNED=0

usage() {
  cat <<'EOF'
Usage: bash scripts/post-deploy-verify.sh [--public-url https://example.com]

也可以通过环境变量传入：PUBLIC_URL=https://example.com bash scripts/post-deploy-verify.sh
EOF
}

while [ $# -gt 0 ]; do
  case "$1" in
    --public-url)
      PUBLIC_URL="$2"
      shift 2
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "Unknown argument: $1"
      usage
      exit 1
      ;;
  esac
done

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

check_cmd() {
  local name="$1"
  shift
  if "$@"; then ok "$name"; else fail "$name"; fi
}

last_backup_dir() {
  if [ -f "$DEPLOY_DIR/backups/releases/LAST_BACKUP" ]; then
    cat "$DEPLOY_DIR/backups/releases/LAST_BACKUP"
    return 0
  fi
  find "$DEPLOY_DIR/backups/releases" -mindepth 1 -maxdepth 1 -type d 2>/dev/null | sort | tail -n 1
}

section '发布后容器状态'
if docker compose ps; then
  if docker compose ps | grep -Eiq 'unhealthy|exited|dead|restarting'; then
    fail '存在 unhealthy/exited/restarting 容器'
  else
    ok '容器列表无明显异常'
  fi
else
  fail 'docker compose ps 执行失败'
fi

section '本机入口验收'
check_cmd 'Nginx health' curl -fsS --max-time 8 http://127.0.0.1/health
check_cmd 'PC 首页' curl -fsS --max-time 8 -o /dev/null http://127.0.0.1/
check_cmd '移动端入口' curl -fsS --max-time 8 -o /dev/null http://127.0.0.1/mobile/
check_cmd '后端 TCP 1024' docker compose exec -T backend bash -c '</dev/tcp/127.0.0.1/1024'
check_cmd 'AKShare health' docker compose exec -T akshare python -c "import urllib.request; print(urllib.request.urlopen('http://127.0.0.1:18081/health', timeout=8).read().decode())"
check_cmd 'MySQL ping' docker compose exec -T mysql sh -c 'mysqladmin ping -h 127.0.0.1 -uroot -p"$MYSQL_ROOT_PASSWORD" --silent'
check_cmd 'Redis ping' docker compose exec -T redis sh -c 'redis-cli -a "$REDIS_PASSWORD" ping | grep -q PONG'

if [ -n "$PUBLIC_URL" ]; then
  PUBLIC_URL="${PUBLIC_URL%/}"
  section '公网入口验收'
  check_cmd "公网 PC：$PUBLIC_URL/" curl -k -fsS --max-time 12 -o /dev/null "$PUBLIC_URL/"
  check_cmd "公网移动端：$PUBLIC_URL/mobile/" curl -k -fsS --max-time 12 -o /dev/null "$PUBLIC_URL/mobile/"
else
  warn '未传 PUBLIC_URL，跳过公网域名/HTTPS 验收'
fi

section '资源阈值验收'
if bash scripts/ops-alert-check.sh; then
  ok '资源阈值检查通过'
else
  warn '资源阈值检查存在预警或失败；若刚发布后瞬时偏高，可观察 1-3 分钟后复查'
fi

section '最近日志摘要'
echo '后端最近 ERROR：'
docker compose logs --since=10m backend 2>/dev/null | grep -Ei 'ERROR|Exception|SLOW_API' | tail -n 30 || true
echo
echo 'Nginx 最近日志：'
docker compose logs --since=10m nginx 2>/dev/null | tail -n 30 || true

backup_dir="$(last_backup_dir)"
if [ "$FAILED" -eq 1 ]; then
  echo
  echo '❌ 发布后自动验收失败。建议先看日志；确认需要回滚时执行：'
  if [ -n "$backup_dir" ]; then
    echo "bash scripts/rollback-release.sh '$backup_dir'"
  else
    echo '未找到发布备份目录，请手工检查 backups/releases。'
  fi
  exit 2
fi

if [ "$WARNED" -eq 1 ]; then
  echo
  echo '⚠️ 发布后自动验收通过核心检查，但存在预警。'
  if [ -n "$backup_dir" ]; then
    echo "如需回滚：bash scripts/rollback-release.sh '$backup_dir'"
  fi
  exit 0
fi

echo
echo '✅ 发布后自动验收通过'
exit 0
