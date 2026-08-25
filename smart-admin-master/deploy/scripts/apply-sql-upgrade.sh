#!/usr/bin/env bash
set -euo pipefail

usage() {
  cat <<'EOF'
Usage: bash scripts/apply-sql-upgrade.sh sql/xxx_upgrade.sql [upgrade_version] [message]

安全口径：
- 自动创建 t_quant_sql_upgrade_record 记录表。
- 同名同 checksum 的 SQL 已成功执行时直接跳过。
- 同名但 checksum 不同且已有成功记录时默认中止，防止改过的同名 SQL 被误重复执行。
- 确认需要执行同名不同内容 SQL 时，显式设置：ALLOW_SQL_NAME_REAPPLY=true。
EOF
}

if [[ $# -lt 1 || $# -gt 3 ]]; then
  usage
  exit 1
fi

DEPLOY_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$DEPLOY_DIR"

if [[ ! -f .env ]]; then
  echo 'Missing .env in deploy directory.'
  exit 1
fi

set -a
source .env
set +a

sql_file="$1"
upgrade_version="${2:-}"
note="${3:-manual upgrade}"

if [[ ! -f "$sql_file" ]]; then
  echo "SQL file not found: $sql_file"
  exit 1
fi

if command -v readlink >/dev/null 2>&1; then
  sql_path="$(readlink -f "$sql_file")"
else
  sql_path="$sql_file"
fi
script_name="$(basename "$sql_file")"

if command -v sha256sum >/dev/null 2>&1; then
  checksum="$(sha256sum "$sql_file" | awk '{print $1}')"
elif command -v shasum >/dev/null 2>&1; then
  checksum="$(shasum -a 256 "$sql_file" | awk '{print $1}')"
else
  checksum="cksum:$(cksum "$sql_file" | awk '{print $1":"$2}')"
fi

mysql_exec() {
  docker compose exec -T mysql sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" "$MYSQL_DATABASE"' "$@"
}

mysql_query() {
  docker compose exec -T mysql sh -c 'mysql -N -s -uroot -p"$MYSQL_ROOT_PASSWORD" "$MYSQL_DATABASE"' "$@"
}

sql_quote() {
  printf "%s" "$1" | sed "s/'/''/g"
}

ensure_record_table() {
  mysql_exec <<'SQL'
CREATE TABLE IF NOT EXISTS `t_quant_sql_upgrade_record` (
  `record_id` bigint NOT NULL AUTO_INCREMENT COMMENT '记录ID',
  `script_name` varchar(200) NOT NULL COMMENT 'SQL脚本文件名',
  `script_checksum` varchar(128) NOT NULL COMMENT '脚本内容校验值，一般为sha256',
  `script_path` varchar(500) DEFAULT NULL COMMENT '执行时的服务器路径',
  `upgrade_version` varchar(64) DEFAULT NULL COMMENT '升级版本或批次号',
  `execute_status` varchar(20) NOT NULL COMMENT 'RUNNING/SUCCESS/FAILED/SKIPPED',
  `operator_name` varchar(100) DEFAULT NULL COMMENT '执行账号',
  `host_name` varchar(100) DEFAULT NULL COMMENT '执行服务器',
  `start_time` datetime NOT NULL COMMENT '开始时间',
  `finish_time` datetime DEFAULT NULL COMMENT '结束时间',
  `duration_millis` bigint DEFAULT NULL COMMENT '执行耗时毫秒',
  `message` varchar(1000) DEFAULT NULL COMMENT '执行说明或错误摘要',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`record_id`),
  UNIQUE KEY `uk_quant_sql_upgrade_script_checksum` (`script_name`, `script_checksum`),
  KEY `idx_quant_sql_upgrade_status_time` (`execute_status`, `finish_time`),
  KEY `idx_quant_sql_upgrade_version` (`upgrade_version`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化SQL升级执行记录';
SQL
}

ensure_record_table

q_name="$(sql_quote "$script_name")"
q_checksum="$(sql_quote "$checksum")"
q_path="$(sql_quote "$sql_path")"
q_version="$(sql_quote "$upgrade_version")"
q_note="$(sql_quote "$note")"
operator_name="$(whoami 2>/dev/null || echo unknown)"
host_name="$(hostname 2>/dev/null || echo unknown)"
q_operator="$(sql_quote "$operator_name")"
q_host="$(sql_quote "$host_name")"

same_success="$(mysql_query <<SQL
SELECT COUNT(*) FROM t_quant_sql_upgrade_record
WHERE script_name='${q_name}' AND script_checksum='${q_checksum}' AND execute_status='SUCCESS';
SQL
)"

if [[ "${same_success:-0}" != "0" ]]; then
  echo "✅ SQL already applied, skipped: $script_name ($checksum)"
  mysql_exec <<SQL
INSERT IGNORE INTO t_quant_sql_upgrade_record
(script_name, script_checksum, script_path, upgrade_version, execute_status, operator_name, host_name, start_time, finish_time, duration_millis, message, create_time, update_time)
VALUES ('${q_name}', '${q_checksum}', '${q_path}', '${q_version}', 'SKIPPED', '${q_operator}', '${q_host}', NOW(), NOW(), 0, 'same checksum already success', NOW(), NOW());
SQL
  exit 0
fi

name_success="$(mysql_query <<SQL
SELECT COUNT(*) FROM t_quant_sql_upgrade_record
WHERE script_name='${q_name}' AND execute_status='SUCCESS';
SQL
)"

if [[ "${name_success:-0}" != "0" && "${ALLOW_SQL_NAME_REAPPLY:-false}" != "true" ]]; then
  echo "❌ SQL name already has successful records but checksum changed: $script_name"
  echo "   Current checksum: $checksum"
  echo "   If this is intentional, run: ALLOW_SQL_NAME_REAPPLY=true bash scripts/apply-sql-upgrade.sh '$sql_file'"
  exit 2
fi

record_id="$(mysql_query <<SQL
INSERT INTO t_quant_sql_upgrade_record
(script_name, script_checksum, script_path, upgrade_version, execute_status, operator_name, host_name, start_time, message, create_time, update_time)
VALUES ('${q_name}', '${q_checksum}', '${q_path}', '${q_version}', 'RUNNING', '${q_operator}', '${q_host}', NOW(), '${q_note}', NOW(), NOW());
SELECT LAST_INSERT_ID();
SQL
)"

start_ms="$(date +%s%3N 2>/dev/null || python3 - <<'PY'
import time
print(int(time.time() * 1000))
PY
)"

echo "Applying SQL: $script_name"
echo "Record ID: $record_id"
echo "Checksum: $checksum"

set +e
mysql_exec < "$sql_file"
status=$?
set -e

end_ms="$(date +%s%3N 2>/dev/null || python3 - <<'PY'
import time
print(int(time.time() * 1000))
PY
)"
duration=$((end_ms - start_ms))

if [[ "$status" -eq 0 ]]; then
  mysql_exec <<SQL
UPDATE t_quant_sql_upgrade_record
SET execute_status='SUCCESS', finish_time=NOW(), duration_millis=${duration}, message='${q_note}', update_time=NOW()
WHERE record_id=${record_id};
SQL
  echo "✅ SQL applied successfully: $script_name"
  exit 0
fi

mysql_exec <<SQL
UPDATE t_quant_sql_upgrade_record
SET execute_status='FAILED', finish_time=NOW(), duration_millis=${duration}, message='mysql exit code ${status}', update_time=NOW()
WHERE record_id=${record_id};
SQL

echo "❌ SQL apply failed: $script_name, exit code $status"
exit "$status"