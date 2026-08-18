-- 衡策量化第7阶段：监控、复盘与策略停用。
-- MySQL 5.7 / 8.0，可重复执行；仅增加监控治理能力，不连接券商。

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `t_quant_monitor_policy` (
  `policy_id` bigint NOT NULL AUTO_INCREMENT,
  `employee_id` bigint NOT NULL,
  `max_stale_trading_days` int NOT NULL DEFAULT 1,
  `min_complete_ratio_pct` decimal(8,2) NOT NULL DEFAULT 90.00,
  `task_failure_threshold` int NOT NULL DEFAULT 3,
  `max_daily_buy_amount_pct` decimal(8,2) NOT NULL DEFAULT 20.00 COMMENT '单日新增买入金额上限，占账户权益百分比',
  `max_daily_loss_pct` decimal(8,2) NOT NULL DEFAULT 3.00,
  `max_drawdown_pct` decimal(8,2) NOT NULL DEFAULT 15.00,
  `max_consecutive_losses` int NOT NULL DEFAULT 5,
  `enabled_flag` bit(1) NOT NULL DEFAULT b'1',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`policy_id`),
  UNIQUE KEY `uk_quant_monitor_policy_employee` (`employee_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化统一监控与暂停策略';

CREATE TABLE IF NOT EXISTS `t_quant_strategy_lifecycle` (
  `lifecycle_id` bigint NOT NULL AUTO_INCREMENT,
  `employee_id` bigint NOT NULL,
  `strategy_scope` varchar(30) NOT NULL COMMENT 'FACTOR_VERSION/CUSTOM',
  `strategy_ref_id` bigint NOT NULL,
  `strategy_name` varchar(100) NOT NULL,
  `strategy_state` varchar(20) NOT NULL COMMENT 'TESTING/PAPER/ACTIVE/PAUSED/RETIRED',
  `state_reason` varchar(500) NOT NULL,
  `changed_by` bigint NOT NULL,
  `state_changed_time` datetime NOT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`lifecycle_id`),
  UNIQUE KEY `uk_quant_strategy_lifecycle_ref` (`employee_id`,`strategy_scope`,`strategy_ref_id`),
  KEY `idx_quant_strategy_lifecycle_state` (`employee_id`,`strategy_state`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化策略生命周期状态';

CREATE TABLE IF NOT EXISTS `t_quant_alert_event` (
  `alert_id` bigint NOT NULL AUTO_INCREMENT,
  `employee_id` bigint NOT NULL,
  `event_code` varchar(120) NOT NULL,
  `alert_type` varchar(30) NOT NULL COMMENT 'DATA/TASK/ACCOUNT/STRATEGY',
  `severity` varchar(20) NOT NULL COMMENT 'INFO/WARNING/CRITICAL',
  `alert_status` varchar(20) NOT NULL COMMENT 'OPEN/ACKNOWLEDGED/RESOLVED',
  `title` varchar(200) NOT NULL,
  `content` varchar(1000) NOT NULL,
  `occurrence_count` int NOT NULL DEFAULT 1,
  `first_occurrence_time` datetime NOT NULL,
  `last_occurrence_time` datetime NOT NULL,
  `acknowledged_time` datetime DEFAULT NULL,
  `resolved_time` datetime DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`alert_id`),
  KEY `idx_quant_alert_employee_status` (`employee_id`,`alert_status`,`last_occurrence_time`),
  KEY `idx_quant_alert_event_code` (`employee_id`,`event_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化站内告警事件';

CREATE TABLE IF NOT EXISTS `t_quant_monitor_audit` (
  `audit_id` bigint NOT NULL AUTO_INCREMENT,
  `employee_id` bigint NOT NULL,
  `operation_type` varchar(50) NOT NULL,
  `target_type` varchar(50) NOT NULL,
  `target_id` bigint DEFAULT NULL,
  `before_value` longtext,
  `after_value` longtext,
  `operation_reason` varchar(500) NOT NULL,
  `operator_id` bigint NOT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`audit_id`),
  KEY `idx_quant_monitor_audit_employee_time` (`employee_id`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化监控与策略状态审计';

CREATE TABLE IF NOT EXISTS `t_quant_monitor_report` (
  `report_id` bigint NOT NULL AUTO_INCREMENT,
  `employee_id` bigint NOT NULL,
  `report_type` varchar(20) NOT NULL COMMENT 'WEEKLY/MONTHLY',
  `period_start` date NOT NULL,
  `period_end` date NOT NULL,
  `overall_status` varchar(20) NOT NULL,
  `summary` varchar(1000) NOT NULL,
  `snapshot_json` longtext NOT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`report_id`),
  KEY `idx_quant_monitor_report_employee_period` (`employee_id`,`report_type`,`period_end`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化监控周报月报快照';

INSERT IGNORE INTO `t_menu` (`menu_id`,`menu_name`,`menu_type`,`parent_id`,`sort`,`path`,`component`,`perms_type`,`api_perms`,`web_perms`,`icon`,`context_menu_id`,`frame_flag`,`frame_url`,`cache_flag`,`visible_flag`,`disabled_flag`,`deleted_flag`,`create_user_id`,`create_time`,`update_user_id`,`update_time`) VALUES
(3008,'运行监控',2,3000,8,'/quant/monitor','/business/quant/monitor/index.vue',1,NULL,NULL,'SafetyCertificateOutlined',NULL,0,NULL,1,1,0,0,1,NOW(),1,NOW()),
(3030,'查询量化监控',3,3008,1,NULL,NULL,1,'quant:monitor:query','quant:monitor:query',NULL,3008,0,NULL,0,1,0,0,1,NOW(),1,NOW()),
(3031,'维护监控策略',3,3008,2,NULL,NULL,1,'quant:monitor:update','quant:monitor:update',NULL,3008,0,NULL,0,1,0,0,1,NOW(),1,NOW()),
(3032,'变更策略状态',3,3008,3,NULL,NULL,1,'quant:monitor:strategy','quant:monitor:strategy',NULL,3008,0,NULL,0,1,0,0,1,NOW(),1,NOW());

UPDATE `t_menu` SET `menu_name`='运行监控', `path`='/quant/monitor', `component`='/business/quant/monitor/index.vue', `icon`='SafetyCertificateOutlined' WHERE `menu_id`=3008;
UPDATE `t_menu` SET `api_perms`='quant:monitor:query', `web_perms`='quant:monitor:query' WHERE `menu_id`=3030;
UPDATE `t_menu` SET `api_perms`='quant:monitor:update', `web_perms`='quant:monitor:update' WHERE `menu_id`=3031;
UPDATE `t_menu` SET `api_perms`='quant:monitor:strategy', `web_perms`='quant:monitor:strategy' WHERE `menu_id`=3032;

INSERT IGNORE INTO `t_role_menu` (`role_id`,`menu_id`,`update_time`,`create_time`) VALUES
(1,3008,NOW(),NOW()),(1,3030,NOW(),NOW()),(1,3031,NOW(),NOW()),(1,3032,NOW(),NOW());

DROP PROCEDURE IF EXISTS `sp_quant_monitor_policy_buy_limit_upgrade`;
DELIMITER $$
CREATE PROCEDURE `sp_quant_monitor_policy_buy_limit_upgrade`()
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_quant_monitor_policy'
      AND COLUMN_NAME = 'max_daily_buy_amount_pct'
  ) THEN
    ALTER TABLE `t_quant_monitor_policy`
      ADD COLUMN `max_daily_buy_amount_pct` decimal(8,2) NOT NULL DEFAULT 20.00
      COMMENT '单日新增买入金额上限，占账户权益百分比' AFTER `task_failure_threshold`;
  END IF;
END$$
DELIMITER ;

CALL `sp_quant_monitor_policy_buy_limit_upgrade`();
DROP PROCEDURE IF EXISTS `sp_quant_monitor_policy_buy_limit_upgrade`;