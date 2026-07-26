-- 财务因子与防未来函数的标准化财报历史表。
-- 兼容 MySQL 5.7 / 8.0；已有环境只执行一次，执行前请备份数据库。

CREATE TABLE IF NOT EXISTS `t_quant_financial_metric` (
  `financial_metric_id` bigint NOT NULL AUTO_INCREMENT,
  `security_id` bigint NOT NULL,
  `report_date` date NOT NULL COMMENT '报告期',
  `disclosure_date` date NOT NULL COMMENT '对市场公开的披露日，历史评分以此字段对齐',
  `roe_pct` decimal(18,6) DEFAULT NULL,
  `revenue_growth_pct` decimal(18,6) DEFAULT NULL,
  `net_profit_growth_pct` decimal(18,6) DEFAULT NULL,
  `gross_margin_pct` decimal(18,6) DEFAULT NULL,
  `net_margin_pct` decimal(18,6) DEFAULT NULL,
  `debt_ratio_pct` decimal(18,6) DEFAULT NULL,
  `operating_cash_revenue_ratio` decimal(18,6) DEFAULT NULL,
  `industry_name` varchar(100) DEFAULT NULL,
  `provider` varchar(30) NOT NULL,
  `source_fetched_at` datetime NOT NULL,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`financial_metric_id`),
  UNIQUE KEY `uk_quant_financial_report` (`security_id`,`report_date`,`disclosure_date`,`provider`),
  KEY `idx_quant_financial_visible` (`security_id`,`disclosure_date`,`report_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化标准化财务指标历史';

-- 先以0加入，随后把现有五项技术权重按原比例缩放到80，避免破坏已有策略的相对偏好。
ALTER TABLE `t_quant_factor_config`
  ADD COLUMN `fundamental_weight` int NOT NULL DEFAULT 0 COMMENT '基本面因子权重' AFTER `stability_weight`;

UPDATE `t_quant_factor_config`
SET `trend_weight` = ROUND(`trend_weight` * 0.8),
    `momentum_weight` = ROUND(`momentum_weight` * 0.8),
    `volume_weight` = ROUND(`volume_weight` * 0.8),
    `risk_weight` = ROUND(`risk_weight` * 0.8),
    `fundamental_weight` = -1
WHERE `fundamental_weight` = 0
  AND (`trend_weight` + `momentum_weight` + `volume_weight` + `risk_weight` + `stability_weight`) = 100;

UPDATE `t_quant_factor_config`
SET `stability_weight` = 80 - `trend_weight` - `momentum_weight` - `volume_weight` - `risk_weight`,
    `fundamental_weight` = 20
WHERE `fundamental_weight` = -1;

ALTER TABLE `t_quant_factor_config`
  MODIFY COLUMN `fundamental_weight` int NOT NULL DEFAULT 20 COMMENT '基本面因子权重';

ALTER TABLE `t_quant_strategy_version`
  ADD COLUMN `fundamental_weight` int NOT NULL DEFAULT 0 COMMENT '基本面因子权重' AFTER `stability_weight`;

UPDATE `t_quant_strategy_version`
SET `trend_weight` = ROUND(`trend_weight` * 0.8),
    `momentum_weight` = ROUND(`momentum_weight` * 0.8),
    `volume_weight` = ROUND(`volume_weight` * 0.8),
    `risk_weight` = ROUND(`risk_weight` * 0.8),
    `fundamental_weight` = -1
WHERE `fundamental_weight` = 0
  AND (`trend_weight` + `momentum_weight` + `volume_weight` + `risk_weight` + `stability_weight`) = 100;

UPDATE `t_quant_strategy_version`
SET `stability_weight` = 80 - `trend_weight` - `momentum_weight` - `volume_weight` - `risk_weight`,
    `fundamental_weight` = 20
WHERE `fundamental_weight` = -1;

ALTER TABLE `t_quant_strategy_version`
  MODIFY COLUMN `fundamental_weight` int NOT NULL DEFAULT 20 COMMENT '基本面因子权重';
