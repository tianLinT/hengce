-- Existing installations: run once on MySQL 5.7 or 8.0.
ALTER TABLE `t_quant_security`
  ADD COLUMN `full_kline_synced_flag` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否完成完整前复权日K同步',
  ADD COLUMN `full_kline_sync_time` datetime DEFAULT NULL COMMENT '完整日K同步时间';

-- Existing securities with enough historical data are treated as initialized.
UPDATE `t_quant_security` s
JOIN (
  SELECT security_id, COUNT(*) AS quote_count
  FROM `t_quant_daily_quote`
  WHERE adjust_type = 'forward'
  GROUP BY security_id
) q ON q.security_id = s.security_id
SET s.full_kline_synced_flag = 1,
    s.full_kline_sync_time = NOW()
WHERE q.quote_count >= 250;
