#!/usr/bin/env bash
set -euo pipefail

DEPLOY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$DEPLOY_DIR"

if [ $# -lt 1 ]; then
  echo "Usage: bash scripts/restore-check.sh backups/xxx.sql.gz"
  echo "说明：只做备份文件完整性和 SQL 头部检查，不会导入线上数据库。"
  exit 1
fi

backup_file="$1"
if [ ! -f "$backup_file" ]; then
  echo "❌ 备份文件不存在：$backup_file"
  exit 2
fi

if ! gzip -t "$backup_file"; then
  echo "❌ gzip 校验失败：$backup_file"
  exit 2
fi

preview="$(gzip -cd "$backup_file" | sed -n '1,80p' || true)"
if ! printf '%s\n' "$preview" | grep -Eiq 'mysqldump|CREATE|DROP|INSERT|SET'; then
  echo "❌ 未识别到有效 SQL 内容：$backup_file"
  exit 2
fi

size="$(wc -c < "$backup_file" | tr -d ' ')"
echo "✅ 备份文件基础校验通过：$backup_file (${size} bytes)"
echo "ℹ️  如需真实恢复演练，建议新建临时库导入校验；不要直接覆盖线上库。"