-- 标的中心主数据增量同步任务与失败明细
-- MySQL 5.7+，可重复执行

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `t_quant_security_sync_task` (
  `task_id` bigint NOT NULL AUTO_INCREMENT COMMENT '主数据同步任务ID',
  `task_type` varchar(32) NOT NULL DEFAULT 'INCREMENTAL' COMMENT '任务类型：FULL/INCREMENTAL',
  `task_status` varchar(32) NOT NULL DEFAULT 'RUNNING' COMMENT '任务状态：RUNNING/SUCCESS/PARTIAL_SUCCESS/FAILED',
  `total_count` int NOT NULL DEFAULT 0 COMMENT '数据源返回总数',
  `completed_count` int NOT NULL DEFAULT 0 COMMENT '已处理数量',
  `inserted_count` int NOT NULL DEFAULT 0 COMMENT '新增标的数量',
  `updated_count` int NOT NULL DEFAULT 0 COMMENT '更新标的数量',
  `skipped_count` int NOT NULL DEFAULT 0 COMMENT '字段未变化跳过数量',
  `failed_count` int NOT NULL DEFAULT 0 COMMENT '失败数量',
  `source_summary` varchar(255) DEFAULT NULL COMMENT '数据源摘要',
  `message` varchar(1000) DEFAULT NULL COMMENT '任务说明或失败摘要',
  `start_time` datetime DEFAULT NULL COMMENT '开始时间',
  `finish_time` datetime DEFAULT NULL COMMENT '结束时间',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`task_id`),
  KEY `idx_quant_security_sync_task_status` (`task_status`, `start_time`),
  KEY `idx_quant_security_sync_task_time` (`start_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化标的主数据同步任务';

CREATE TABLE IF NOT EXISTS `t_quant_security_sync_detail` (
  `detail_id` bigint NOT NULL AUTO_INCREMENT COMMENT '主数据同步明细ID',
  `task_id` bigint NOT NULL COMMENT '同步任务ID',
  `security_id` bigint DEFAULT NULL COMMENT '本地标的ID',
  `symbol` varchar(32) DEFAULT NULL COMMENT '统一代码',
  `security_name` varchar(100) DEFAULT NULL COMMENT '标的名称',
  `security_type` varchar(32) DEFAULT NULL COMMENT '标的类型',
  `market` varchar(16) DEFAULT NULL COMMENT '市场',
  `sync_action` varchar(32) NOT NULL DEFAULT 'RUNNING' COMMENT 'INSERT/UPDATE/SKIP/FAILED',
  `change_fields` varchar(500) DEFAULT NULL COMMENT '变更字段',
  `error_message` varchar(1000) DEFAULT NULL COMMENT '失败或跳过说明',
  `start_time` datetime DEFAULT NULL COMMENT '开始时间',
  `finish_time` datetime DEFAULT NULL COMMENT '完成时间',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`detail_id`),
  KEY `idx_quant_security_sync_detail_task` (`task_id`, `detail_id`),
  KEY `idx_quant_security_sync_detail_symbol` (`symbol`),
  KEY `idx_quant_security_sync_detail_action` (`sync_action`, `finish_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化标的主数据同步明细';
