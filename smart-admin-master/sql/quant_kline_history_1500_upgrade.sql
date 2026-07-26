-- 将完整日K历史深度从500根升级为1500根。
-- 兼容 MySQL 5.7 和 MySQL 8.0；现有环境只执行一次。

ALTER TABLE `t_quant_security`
  ADD COLUMN `full_kline_sync_count` int NOT NULL DEFAULT 0 COMMENT '最近一次完整同步请求的日K根数' AFTER `full_kline_sync_time`;

-- 旧版本只请求过500根。用本地实际数据量初始化深度，并让不足1500根的标的重新进入完整同步队列。
UPDATE `t_quant_security` s
LEFT JOIN (
  SELECT security_id, COUNT(*) AS quote_count
  FROM `t_quant_daily_quote`
  WHERE adjust_type = 'forward'
  GROUP BY security_id
) q ON q.security_id = s.security_id
SET s.full_kline_sync_count = LEAST(IFNULL(q.quote_count, 0), 1500),
    s.full_kline_synced_flag = IF(IFNULL(q.quote_count, 0) >= 1500, 1, 0),
    s.full_kline_sync_time = IF(IFNULL(q.quote_count, 0) >= 1500, s.full_kline_sync_time, NULL);
