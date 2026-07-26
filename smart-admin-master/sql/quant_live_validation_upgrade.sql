-- 第8阶段：小资金人工验证、真实成交导入与模拟对账
-- 兼容 MySQL 5.7 / 8.0。执行前请备份数据库。

CREATE TABLE IF NOT EXISTS `t_quant_live_validation_account` (
  `validation_account_id` bigint NOT NULL AUTO_INCREMENT,
  `employee_id` bigint NOT NULL,
  `paper_account_id` bigint NOT NULL COMMENT '用于对照的模拟账户',
  `account_name` varchar(50) NOT NULL,
  `broker_alias` varchar(50) DEFAULT NULL COMMENT '仅保存别名，不保存券商账号、密码或密钥',
  `initial_capital` decimal(18,2) NOT NULL,
  `capital_stage_pct` int NOT NULL COMMENT '1-50，首次不高于10',
  `stage_start_date` date NOT NULL,
  `account_status` varchar(20) NOT NULL COMMENT 'PREPARING/RUNNING/PAUSED/COMPLETED',
  `note` varchar(500) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`validation_account_id`),
  UNIQUE KEY `uk_quant_live_validation_employee` (`employee_id`),
  KEY `idx_quant_live_validation_paper_account` (`paper_account_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='小资金人工验证账户';

CREATE TABLE IF NOT EXISTS `t_quant_live_trade` (
  `live_trade_id` bigint NOT NULL AUTO_INCREMENT,
  `validation_account_id` bigint NOT NULL,
  `employee_id` bigint NOT NULL,
  `paper_fill_id` bigint DEFAULT NULL COMMENT '对应模拟成交，空表示尚未匹配',
  `security_id` bigint NOT NULL,
  `symbol` varchar(30) NOT NULL,
  `security_name` varchar(100) NOT NULL,
  `external_trade_id` varchar(100) DEFAULT NULL COMMENT '券商成交编号，用于幂等导入',
  `trade_time` datetime NOT NULL,
  `side` varchar(10) NOT NULL COMMENT 'BUY/SELL',
  `quantity` decimal(20,4) NOT NULL,
  `price` decimal(20,6) NOT NULL,
  `amount` decimal(20,2) NOT NULL,
  `commission` decimal(20,2) NOT NULL DEFAULT 0,
  `stamp_duty` decimal(20,2) NOT NULL DEFAULT 0,
  `transfer_fee` decimal(20,2) NOT NULL DEFAULT 0,
  `other_fee` decimal(20,2) NOT NULL DEFAULT 0,
  `total_fee` decimal(20,2) NOT NULL DEFAULT 0,
  `source_type` varchar(20) NOT NULL COMMENT 'MANUAL/CSV',
  `import_batch_no` varchar(40) DEFAULT NULL,
  `trade_status` varchar(20) NOT NULL COMMENT 'ACTIVE/VOIDED',
  `remark` varchar(500) DEFAULT NULL,
  `void_reason` varchar(500) DEFAULT NULL,
  `void_time` datetime DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`live_trade_id`),
  UNIQUE KEY `uk_quant_live_trade_external` (`employee_id`,`external_trade_id`),
  KEY `idx_quant_live_trade_account_time` (`validation_account_id`,`trade_time`),
  KEY `idx_quant_live_trade_paper_fill` (`paper_fill_id`),
  KEY `idx_quant_live_trade_security` (`security_id`,`trade_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='人工录入的真实成交';

CREATE TABLE IF NOT EXISTS `t_quant_live_validation_audit` (
  `audit_id` bigint NOT NULL AUTO_INCREMENT,
  `employee_id` bigint NOT NULL,
  `validation_account_id` bigint NOT NULL,
  `operation_type` varchar(40) NOT NULL,
  `target_type` varchar(40) NOT NULL,
  `target_id` bigint DEFAULT NULL,
  `operation_summary` varchar(1000) NOT NULL,
  `reason` varchar(500) NOT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`audit_id`),
  KEY `idx_quant_live_audit_account_time` (`validation_account_id`,`create_time`),
  KEY `idx_quant_live_audit_employee` (`employee_id`,`audit_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='小资金验证不可变审计记录';

INSERT IGNORE INTO `t_menu` (`menu_id`,`menu_name`,`menu_type`,`parent_id`,`sort`,`path`,`component`,`perms_type`,`api_perms`,`web_perms`,`icon`,`context_menu_id`,`frame_flag`,`frame_url`,`cache_flag`,`visible_flag`,`disabled_flag`,`deleted_flag`,`create_user_id`,`create_time`,`update_user_id`,`update_time`) VALUES
(3009,'小资金验证',2,3000,9,'/quant/live-validation','/business/quant/live-validation/index.vue',1,NULL,NULL,'AuditOutlined',NULL,0,NULL,1,1,0,0,1,NOW(),1,NOW()),
(3040,'查询小资金验证',3,3009,1,NULL,NULL,1,'quant:live-validation:query','quant:live-validation:query',NULL,3009,0,NULL,0,1,0,0,1,NOW(),1,NOW()),
(3041,'维护验证账户',3,3009,2,NULL,NULL,1,'quant:live-validation:update','quant:live-validation:update',NULL,3009,0,NULL,0,1,0,0,1,NOW(),1,NOW()),
(3042,'导入真实成交',3,3009,3,NULL,NULL,1,'quant:live-validation:import','quant:live-validation:import',NULL,3009,0,NULL,0,1,0,0,1,NOW(),1,NOW());

UPDATE `t_menu` SET `menu_name`='小资金验证', `path`='/quant/live-validation', `component`='/business/quant/live-validation/index.vue', `icon`='AuditOutlined' WHERE `menu_id`=3009;
UPDATE `t_menu` SET `api_perms`='quant:live-validation:query', `web_perms`='quant:live-validation:query' WHERE `menu_id`=3040;
UPDATE `t_menu` SET `api_perms`='quant:live-validation:update', `web_perms`='quant:live-validation:update' WHERE `menu_id`=3041;
UPDATE `t_menu` SET `api_perms`='quant:live-validation:import', `web_perms`='quant:live-validation:import' WHERE `menu_id`=3042;

INSERT IGNORE INTO `t_role_menu` (`role_id`,`menu_id`,`update_time`,`create_time`) VALUES
(1,3009,NOW(),NOW()),(1,3040,NOW(),NOW()),(1,3041,NOW(),NOW()),(1,3042,NOW(),NOW());
