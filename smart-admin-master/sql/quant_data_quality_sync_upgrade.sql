-- 衡策量化第2阶段：数据质量与同步闭环。
-- 兼容 MySQL 5.7 和 MySQL 8.0；独立执行，不覆盖既有日K和同步记录。

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `t_quant_trade_calendar` (
  `calendar_id` bigint NOT NULL AUTO_INCREMENT COMMENT '交易日历ID',
  `market` varchar(20) NOT NULL DEFAULT 'CN' COMMENT '市场代码',
  `trade_date` date NOT NULL COMMENT '自然日期',
  `trading_day_flag` tinyint(1) NOT NULL DEFAULT 1 COMMENT '是否交易日',
  `source` varchar(40) NOT NULL COMMENT '日历来源',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`calendar_id`),
  UNIQUE KEY `uk_quant_trade_calendar` (`market`, `trade_date`),
  KEY `idx_quant_trade_calendar_date` (`trade_date`, `trading_day_flag`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化交易日历';

CREATE TABLE IF NOT EXISTS `t_quant_kline_sync_task` (
  `task_id` bigint NOT NULL AUTO_INCREMENT COMMENT '同步任务ID',
  `task_type` varchar(30) NOT NULL COMMENT 'INCREMENTAL/FULL/RETRY_INCOMPLETE',
  `target_count` int NOT NULL DEFAULT 0 COMMENT '每只标的目标请求根数',
  `task_status` varchar(30) NOT NULL COMMENT 'RUNNING/SUCCESS/PARTIAL_SUCCESS/FAILED',
  `total_count` int NOT NULL DEFAULT 0,
  `completed_count` int NOT NULL DEFAULT 0,
  `success_count` int NOT NULL DEFAULT 0,
  `failed_count` int NOT NULL DEFAULT 0,
  `skipped_count` int NOT NULL DEFAULT 0,
  `current_security` varchar(160) DEFAULT NULL,
  `message` varchar(1000) DEFAULT NULL,
  `start_time` datetime NOT NULL,
  `finish_time` datetime DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`task_id`),
  KEY `idx_quant_kline_sync_task_time` (`start_time`, `task_status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='日K批量同步任务';

CREATE TABLE IF NOT EXISTS `t_quant_kline_sync_detail` (
  `detail_id` bigint NOT NULL AUTO_INCREMENT COMMENT '同步明细ID',
  `task_id` bigint NOT NULL COMMENT '同步任务ID',
  `security_id` bigint NOT NULL COMMENT '标的ID',
  `symbol` varchar(32) NOT NULL,
  `request_count` int NOT NULL DEFAULT 0,
  `return_count` int NOT NULL DEFAULT 0,
  `write_count` int NOT NULL DEFAULT 0,
  `sync_result` varchar(20) NOT NULL COMMENT 'SUCCESS/FAILED',
  `error_message` varchar(1000) DEFAULT NULL,
  `start_time` datetime NOT NULL,
  `finish_time` datetime DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`detail_id`),
  UNIQUE KEY `uk_quant_kline_sync_detail` (`task_id`, `security_id`),
  KEY `idx_quant_kline_sync_detail_result` (`task_id`, `sync_result`),
  KEY `idx_quant_kline_sync_detail_security` (`security_id`, `create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='日K同步逐标的结果';

CREATE TABLE IF NOT EXISTS `t_quant_data_quality` (
  `quality_id` bigint NOT NULL AUTO_INCREMENT COMMENT '质量结果ID',
  `security_id` bigint NOT NULL COMMENT '标的ID',
  `adjust_type` varchar(30) NOT NULL DEFAULT 'forward',
  `actual_count` int NOT NULL DEFAULT 0,
  `expected_count` int NOT NULL DEFAULT 0,
  `earliest_date` date DEFAULT NULL,
  `latest_date` date DEFAULT NULL,
  `expected_latest_date` date DEFAULT NULL,
  `missing_count` int NOT NULL DEFAULT 0,
  `duplicate_count` int NOT NULL DEFAULT 0,
  `abnormal_price_count` int NOT NULL DEFAULT 0,
  `abnormal_volume_count` int NOT NULL DEFAULT 0,
  `max_continuous_gap` int NOT NULL DEFAULT 0,
  `quality_status` varchar(30) NOT NULL COMMENT 'COMPLETE/INSUFFICIENT_HISTORY/MISSING_LATEST/MIDDLE_GAP/PRICE_ANOMALY/SYNC_FAILED',
  `problem_reason` varchar(1000) DEFAULT NULL,
  `calendar_source` varchar(40) NOT NULL COMMENT '交易日历来源',
  `check_time` datetime NOT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`quality_id`),
  UNIQUE KEY `uk_quant_data_quality` (`security_id`, `adjust_type`),
  KEY `idx_quant_data_quality_status` (`quality_status`, `latest_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='标的日K数据质量结果';

-- 首次执行后先从现有前复权行情建立本地交易日历，来源会在页面和质量结果中明确记录。
INSERT IGNORE INTO `t_quant_trade_calendar` (`market`, `trade_date`, `trading_day_flag`, `source`)
SELECT 'CN', `trade_date`, 1, 'LOCAL_DAILY_QUOTE'
FROM `t_quant_daily_quote`
WHERE `adjust_type` = 'forward';
