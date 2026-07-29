-- 组合回测风险、成本与审计指标升级。
-- MySQL 5.7 / 8.0 可重复执行；只增加字段，不修改已有回测结果。

SET NAMES utf8mb4;

DROP PROCEDURE IF EXISTS `sp_quant_portfolio_metrics_upgrade`;
DELIMITER $$
CREATE PROCEDURE `sp_quant_portfolio_metrics_upgrade`()
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_quant_portfolio_backtest_run'
      AND COLUMN_NAME = 'sortino_ratio'
  ) THEN
    ALTER TABLE `t_quant_portfolio_backtest_run`
      ADD COLUMN `sortino_ratio` decimal(12,4) DEFAULT NULL
      COMMENT '仅惩罚下行波动的风险调整收益' AFTER `sharpe_ratio`;
  END IF;

  IF NOT EXISTS (
    SELECT 1 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_quant_portfolio_backtest_run'
      AND COLUMN_NAME = 'fee_ratio_pct'
  ) THEN
    ALTER TABLE `t_quant_portfolio_backtest_run`
      ADD COLUMN `fee_ratio_pct` decimal(12,4) NOT NULL DEFAULT 0
      COMMENT '总费用占累计成交额百分比' AFTER `total_fee`;
  END IF;

  IF NOT EXISTS (
    SELECT 1 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_quant_portfolio_backtest_run'
      AND COLUMN_NAME = 'profit_factor'
  ) THEN
    ALTER TABLE `t_quant_portfolio_backtest_run`
      ADD COLUMN `profit_factor` decimal(12,4) DEFAULT NULL
      COMMENT '已实现净盈利除以已实现净亏损绝对值' AFTER `fee_ratio_pct`;
  END IF;

  IF NOT EXISTS (
    SELECT 1 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_quant_portfolio_backtest_run'
      AND COLUMN_NAME = 'execution_audit_note'
  ) THEN
    ALTER TABLE `t_quant_portfolio_backtest_run`
      ADD COLUMN `execution_audit_note` varchar(500) DEFAULT NULL
      COMMENT '信号、撮合、费用和交易限制审计口径' AFTER `industry_concentration_status`;
  END IF;
END$$
DELIMITER ;

CALL `sp_quant_portfolio_metrics_upgrade`();
DROP PROCEDURE IF EXISTS `sp_quant_portfolio_metrics_upgrade`;
