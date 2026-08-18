-- PC 端标的中心历史 K 线查询索引优化
-- MySQL 5.7/8.0；只增加索引，不修改历史数据。
-- 执行前可先检查：SHOW INDEX FROM t_quant_daily_quote;

ALTER TABLE `t_quant_daily_quote`
  ADD INDEX `idx_quant_daily_quote_security_adjust_date`
    (`security_id`, `adjust_type`, `trade_date`);