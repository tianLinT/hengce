-- 概念板块成分快照与同步任务
-- 可重复执行，兼容 MySQL 5.7 / 8.0。执行前请备份数据库。
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `t_quant_security_concept` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `security_id` bigint NOT NULL,
  `symbol` varchar(32) NOT NULL,
  `concept_code` varchar(32) NOT NULL,
  `concept_name` varchar(100) NOT NULL,
  `concept_type` varchar(20) NOT NULL DEFAULT 'CONCEPT',
  `source` varchar(30) NOT NULL DEFAULT 'EASTMONEY',
  `snapshot_date` date NOT NULL,
  `effective_flag` tinyint NOT NULL DEFAULT 1,
  `fetched_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_quant_security_concept_snapshot` (`security_id`,`concept_code`,`snapshot_date`,`source`),
  KEY `idx_quant_security_concept_security` (`security_id`,`effective_flag`),
  KEY `idx_quant_security_concept_name` (`concept_name`),
  KEY `idx_quant_security_concept_code` (`concept_code`,`snapshot_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化证券概念板块成分快照';

CREATE TABLE IF NOT EXISTS `t_quant_security_concept_sync_task` (
  `task_id` bigint NOT NULL AUTO_INCREMENT,
  `task_status` varchar(24) NOT NULL DEFAULT 'RUNNING' COMMENT 'RUNNING/PAUSED/SUCCESS/PARTIAL_SUCCESS/FAILED',
  `snapshot_date` date NOT NULL,
  `total_concept_count` int NOT NULL DEFAULT 0,
  `processed_concept_count` int NOT NULL DEFAULT 0,
  `success_concept_count` int NOT NULL DEFAULT 0,
  `failed_concept_count` int NOT NULL DEFAULT 0,
  `constituent_count` int NOT NULL DEFAULT 0,
  `current_concept` varchar(100) DEFAULT NULL,
  `last_error` varchar(1000) DEFAULT NULL,
  `message` varchar(1000) DEFAULT NULL,
  `start_time` datetime DEFAULT NULL,
  `finish_time` datetime DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`task_id`),
  KEY `idx_quant_concept_sync_status` (`task_status`,`start_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化概念板块成分同步任务';

-- 已存在的独立概念标的无需股票上市日期/行业字段，目录元数据即为完整主数据。
UPDATE `t_quant_security`
SET `master_data_status` = 'AVAILABLE',
    `master_data_message` = '概念板块目录、代码、市场和独立日K已覆盖',
    `master_data_update_time` = NOW(),
    `update_time` = NOW()
WHERE `security_type` = 'CONCEPT'
  AND `deleted_flag` = 0;
