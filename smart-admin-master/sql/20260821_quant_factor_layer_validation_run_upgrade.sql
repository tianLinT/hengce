-- 因子分层收益验证批次落库
-- 作用：保存每次因子分层验证的请求口径、核心摘要和完整结果 JSON，便于长期追踪参数稳定性。
-- 兼容：MySQL 5.7 / 8.0

CREATE TABLE IF NOT EXISTS `t_quant_factor_layer_validation_run` (
  `run_id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '验证批次ID',
  `employee_id` BIGINT NOT NULL COMMENT '发起验证的用户ID',
  `strategy_version_id` BIGINT DEFAULT NULL COMMENT '策略版本ID，空表示当前启用配置',
  `strategy_version_name` VARCHAR(100) DEFAULT NULL COMMENT '策略版本名称快照',
  `security_type` VARCHAR(20) NOT NULL DEFAULT 'STOCK' COMMENT '验证标的类型：STOCK/ETF/ALL',
  `adjust_type` VARCHAR(20) NOT NULL DEFAULT 'forward' COMMENT '复权口径',
  `start_date` DATE DEFAULT NULL COMMENT '评分开始日期',
  `end_date` DATE DEFAULT NULL COMMENT '评分结束日期',
  `sample_limit` INT DEFAULT NULL COMMENT '样本标的数量上限',
  `sample_security_count` INT DEFAULT NULL COMMENT '实际参与标的数量',
  `holding_days` INT DEFAULT NULL COMMENT '未来持有交易日数',
  `layer_count` INT DEFAULT NULL COMMENT '分层数量',
  `total_observation_count` INT DEFAULT NULL COMMENT '综合评分观察样本数',
  `conclusion` VARCHAR(255) DEFAULT NULL COMMENT '本次验证总体结论',
  `total_spread_pct` DECIMAL(12,4) DEFAULT NULL COMMENT '综合评分高低分组收益差，百分点',
  `total_top_return_pct` DECIMAL(12,4) DEFAULT NULL COMMENT '综合评分高分组平均未来收益，百分点',
  `total_bottom_return_pct` DECIMAL(12,4) DEFAULT NULL COMMENT '综合评分低分组平均未来收益，百分点',
  `request_json` TEXT DEFAULT NULL COMMENT '验证请求参数JSON',
  `result_json` MEDIUMTEXT DEFAULT NULL COMMENT '完整验证结果JSON',
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`run_id`),
  KEY `idx_qflvr_employee_time` (`employee_id`, `create_time`),
  KEY `idx_qflvr_strategy_time` (`strategy_version_id`, `create_time`),
  KEY `idx_qflvr_scope` (`security_type`, `holding_days`, `layer_count`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='量化因子分层收益验证批次记录';