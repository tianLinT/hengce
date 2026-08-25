-- SQL升级执行记录表（兼容 MySQL 5.7/8.0，可重复执行）
-- 用途：配合 deploy/scripts/apply-sql-upgrade.sh，防止线上重复执行同一增量 SQL。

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