-- 因子评分快照升级脚本（兼容 MySQL 5.7/8.0）
-- 用途：保存用户主动生成个股决策时的因子打分、配置、数据截止日和风控结果，便于复盘追溯。

CREATE TABLE IF NOT EXISTS `t_quant_factor_score_snapshot` (
  `snapshot_id` bigint NOT NULL AUTO_INCREMENT COMMENT '评分快照ID',
  `employee_id` bigint NOT NULL COMMENT '用户ID',
  `security_id` bigint NOT NULL COMMENT '标的ID',
  `symbol` varchar(32) NOT NULL COMMENT '证券代码',
  `security_name` varchar(128) NOT NULL COMMENT '证券名称',
  `security_type` varchar(32) DEFAULT NULL COMMENT '证券类型',
  `score_date` date NOT NULL COMMENT '评分对应交易日',
  `data_cutoff_date` date NOT NULL COMMENT '数据截止交易日',
  `analyzed_time` datetime NOT NULL COMMENT '生成分析时间',
  `strategy_version_id` bigint DEFAULT NULL COMMENT '关联策略版本ID',
  `strategy_version_name` varchar(128) DEFAULT NULL COMMENT '关联策略版本名称',
  `total_score` int DEFAULT NULL COMMENT '综合评分',
  `action` varchar(32) DEFAULT NULL COMMENT '决策动作',
  `current_price` decimal(18,4) DEFAULT NULL COMMENT '分析时使用价格',
  `financial_report_date` date DEFAULT NULL COMMENT '基本面使用报告期',
  `financial_disclosure_date` date DEFAULT NULL COMMENT '基本面真实披露日',
  `adjust_type` varchar(32) NOT NULL DEFAULT 'forward' COMMENT '日K复权口径',
  `snapshot_source` varchar(32) NOT NULL DEFAULT 'STOCK_DECISION' COMMENT '快照来源',
  `factor_json` longtext COMMENT '因子明细JSON',
  `percentile_json` longtext COMMENT '因子横向分位JSON',
  `metrics_json` longtext COMMENT '原始指标JSON',
  `config_json` longtext COMMENT '因子配置JSON',
  `risk_gate_json` longtext COMMENT '风控结果JSON',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`snapshot_id`),
  KEY `idx_employee_security_time` (`employee_id`, `security_id`, `snapshot_id`),
  KEY `idx_security_score_date` (`security_id`, `score_date`),
  KEY `idx_strategy_version` (`strategy_version_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='量化因子评分快照';
DROP PROCEDURE IF EXISTS `sp_quant_factor_score_snapshot_percentile_upgrade`;
DELIMITER $$
CREATE PROCEDURE `sp_quant_factor_score_snapshot_percentile_upgrade`()
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 't_quant_factor_score_snapshot'
      AND COLUMN_NAME = 'percentile_json'
  ) THEN
    ALTER TABLE `t_quant_factor_score_snapshot`
      ADD COLUMN `percentile_json` longtext COMMENT '因子横向分位JSON' AFTER `factor_json`;
  END IF;
END$$
DELIMITER ;
CALL `sp_quant_factor_score_snapshot_percentile_upgrade`();
DROP PROCEDURE IF EXISTS `sp_quant_factor_score_snapshot_percentile_upgrade`;