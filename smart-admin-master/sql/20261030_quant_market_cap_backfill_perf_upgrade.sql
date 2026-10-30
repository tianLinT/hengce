-- 评分日市值回填与覆盖统计索引优化。
-- MySQL 5.7/8.0 可重复执行；只新增索引，不修改历史行情或市值数据。
SET NAMES utf8mb4;
SET @schema_name = DATABASE();

SET @idx_exists := (
  SELECT COUNT(1)
  FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = @schema_name
    AND TABLE_NAME = 't_quant_daily_quote'
    AND INDEX_NAME = 'idx_quant_daily_quote_adjust_date_security'
);
SET @ddl := IF(@idx_exists = 0,
  'ALTER TABLE `t_quant_daily_quote` ADD INDEX `idx_quant_daily_quote_adjust_date_security` (`adjust_type`, `trade_date`, `security_id`)',
  'SELECT ''idx_quant_daily_quote_adjust_date_security exists'' AS message'
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @idx_exists := (
  SELECT COUNT(1)
  FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = @schema_name
    AND TABLE_NAME = 't_quant_security_market_cap_snapshot'
    AND INDEX_NAME = 'idx_quant_market_cap_reliable_date_security'
);
SET @ddl := IF(@idx_exists = 0,
  'ALTER TABLE `t_quant_security_market_cap_snapshot` ADD INDEX `idx_quant_market_cap_reliable_date_security` (`reliable_flag`, `trade_date`, `security_id`)',
  'SELECT ''idx_quant_market_cap_reliable_date_security exists'' AS message'
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
