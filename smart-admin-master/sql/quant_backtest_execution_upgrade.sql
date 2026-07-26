-- 衡策量化第3阶段：回测成交与风险真实性
-- 兼容 MySQL 5.7 / 8.0，可重复执行，不覆盖已有业务数据。

SET NAMES utf8mb4;

SET @schema_name = DATABASE();

SET @sql = IF(
  EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=@schema_name AND TABLE_NAME='t_quant_portfolio_setting' AND COLUMN_NAME='risk_budget_pct'),
  'SELECT 1',
  'ALTER TABLE `t_quant_portfolio_setting` ADD COLUMN `risk_budget_pct` decimal(7,2) NOT NULL DEFAULT 1.00 COMMENT ''单笔风险预算占账户资金百分比'' AFTER `max_single_position_pct`'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF(
  EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=@schema_name AND TABLE_NAME='t_quant_security' AND COLUMN_NAME='t0_allowed_flag'),
  'SELECT 1',
  'ALTER TABLE `t_quant_security` ADD COLUMN `t0_allowed_flag` tinyint(1) NOT NULL DEFAULT 0 COMMENT ''是否允许当日回转，股票固定为0，ETF按品种配置'' AFTER `full_kline_sync_count`'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 默认保持保守口径：所有股票和ETF均按T+1。确认某只ETF支持T+0后，可按标的单独启用：
-- UPDATE t_quant_security SET t0_allowed_flag=1 WHERE security_type='ETF' AND symbol='示例代码';
