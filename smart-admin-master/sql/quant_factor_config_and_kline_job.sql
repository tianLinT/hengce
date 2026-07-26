-- 综合因子权重配置与日K自动同步任务（兼容 MySQL 5.7/8.0）
CREATE TABLE IF NOT EXISTS `t_quant_factor_config` (
  `config_id` int NOT NULL,
  `trend_weight` int NOT NULL DEFAULT 24,
  `momentum_weight` int NOT NULL DEFAULT 16,
  `volume_weight` int NOT NULL DEFAULT 12,
  `risk_weight` int NOT NULL DEFAULT 16,
  `stability_weight` int NOT NULL DEFAULT 12,
  `fundamental_weight` int NOT NULL DEFAULT 20,
  `buy_score` int NOT NULL DEFAULT 75,
  `hold_score` int NOT NULL DEFAULT 60,
  `sell_score` int NOT NULL DEFAULT 45,
  `reduce_position_pct` int NOT NULL DEFAULT 50,
  `atr_stop_multiplier` decimal(6,2) NOT NULL DEFAULT 2.00,
  `atr_take_profit_multiplier` decimal(6,2) NOT NULL DEFAULT 4.00,
  `max_holding_days` int NOT NULL DEFAULT 20,
  `cooldown_days` int NOT NULL DEFAULT 3,
  PRIMARY KEY (`config_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='量化综合因子权重配置';

INSERT IGNORE INTO `t_quant_factor_config` (`config_id`,`trend_weight`,`momentum_weight`,`volume_weight`,`risk_weight`,`stability_weight`,`fundamental_weight`,`buy_score`,`hold_score`,`sell_score`,`reduce_position_pct`,`atr_stop_multiplier`,`atr_take_profit_multiplier`,`max_holding_days`,`cooldown_days`)
VALUES (1,24,16,12,16,12,20,75,60,45,50,2.00,4.00,20,3);

INSERT IGNORE INTO `t_menu` (`menu_id`,`menu_name`,`menu_type`,`parent_id`,`sort`,`path`,`component`,`perms_type`,`api_perms`,`web_perms`,`icon`,`context_menu_id`,`frame_flag`,`frame_url`,`cache_flag`,`visible_flag`,`disabled_flag`,`deleted_flag`,`create_user_id`,`create_time`,`update_user_id`,`update_time`) VALUES
(3007,'因子配置',2,3000,7,'/quant/factor-config','/business/quant/factor-config/index.vue',1,NULL,NULL,'SettingOutlined',NULL,0,NULL,1,1,0,0,1,NOW(),1,NOW()),
(3023,'查询因子配置',3,3007,1,NULL,NULL,1,'quant:factor:query','quant:factor:query',NULL,3007,0,NULL,0,1,0,0,1,NOW(),1,NOW()),
(3024,'维护因子配置',3,3007,2,NULL,NULL,1,'quant:factor:update','quant:factor:update',NULL,3007,0,NULL,0,1,0,0,1,NOW(),1,NOW());

UPDATE `t_menu` SET `menu_name`='因子配置', `path`='/quant/factor-config', `component`='/business/quant/factor-config/index.vue' WHERE `menu_id`=3007;
UPDATE `t_menu` SET `menu_name`='查询因子配置', `api_perms`='quant:factor:query', `web_perms`='quant:factor:query' WHERE `menu_id`=3023;
UPDATE `t_menu` SET `menu_name`='维护因子配置', `api_perms`='quant:factor:update', `web_perms`='quant:factor:update' WHERE `menu_id`=3024;

INSERT IGNORE INTO `t_role_menu` (`role_id`,`menu_id`,`update_time`,`create_time`) VALUES
(1,3007,NOW(),NOW()),(1,3023,NOW(),NOW()),(1,3024,NOW(),NOW());

INSERT IGNORE INTO `t_smart_job` (`job_id`,`job_name`,`job_class`,`trigger_type`,`trigger_value`,`enabled_flag`,`param`,`sort`,`remark`,`update_name`,`update_time`,`create_time`) VALUES
(3001,'量化日K自动同步','net.lab1024.sa.admin.module.business.quant.market.job.QuantDailyKlineSyncJob','cron','0 30 16 * * MON-FRI',1,'5',10,'工作日收盘后同步全部已上市A股和ETF最近5根前复权日K','system',NOW(),NOW());

UPDATE `t_smart_job` SET `job_name`='量化日K自动同步', `trigger_type`='cron', `trigger_value`='0 30 16 * * MON-FRI',
  `enabled_flag`=1, `param`='5', `remark`='工作日收盘后同步全部已上市A股和ETF最近5根前复权日K'
WHERE `job_class`='net.lab1024.sa.admin.module.business.quant.market.job.QuantDailyKlineSyncJob';
