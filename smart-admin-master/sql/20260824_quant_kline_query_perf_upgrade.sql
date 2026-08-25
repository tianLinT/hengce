-- K线查询与批量因子分位慢SQL索引优化
-- MySQL 5.7/8.0 可重复执行；只新增索引，不修改历史行情数据。
-- 适用场景：
-- 1）PC端标的中心打开K线：按 security_id + adjust_type + trade_date 倒序取最近N根；
-- 2）因子分位/批量评分：按 adjust_type + trade_date 取最近交易日，再批量读取多标的日K。

SET @schema_name = DATABASE();

SET @idx_exists := (
  SELECT COUNT(1)
  FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = @schema_name
    AND TABLE_NAME = 't_quant_daily_quote'
    AND INDEX_NAME = 'idx_quant_daily_quote_security_adjust_date'
);
SET @ddl := IF(@idx_exists = 0,
  'ALTER TABLE `t_quant_daily_quote` ADD INDEX `idx_quant_daily_quote_security_adjust_date` (`security_id`, `adjust_type`, `trade_date`)',
  'SELECT ''idx_quant_daily_quote_security_adjust_date exists'' AS message'
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @idx_exists := (
  SELECT COUNT(1)
  FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = @schema_name
    AND TABLE_NAME = 't_quant_daily_quote'
    AND INDEX_NAME = 'idx_quant_daily_quote_adjust_date'
);
SET @ddl := IF(@idx_exists = 0,
  'ALTER TABLE `t_quant_daily_quote` ADD INDEX `idx_quant_daily_quote_adjust_date` (`adjust_type`, `trade_date`)',
  'SELECT ''idx_quant_daily_quote_adjust_date exists'' AS message'
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;