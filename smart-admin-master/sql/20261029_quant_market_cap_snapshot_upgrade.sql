-- 评分日点时市值快照；独立升级文件，不由应用自动执行。
-- 口径：未复权收盘价 × 当日已生效股本，严禁用当前股本倒填历史。
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `t_quant_security_market_cap_snapshot` (
  `market_cap_snapshot_id` bigint NOT NULL AUTO_INCREMENT COMMENT '市值快照ID',
  `security_id` bigint NOT NULL COMMENT '标的ID',
  `trade_date` date NOT NULL COMMENT '评分/交易日',
  `share_effective_date` date NOT NULL COMMENT '所用股本记录生效日，不得晚于trade_date',
  `total_shares` decimal(24,4) NOT NULL COMMENT '总股本（股）',
  `float_shares` decimal(24,4) DEFAULT NULL COMMENT '已上市流通A股（股）',
  `raw_close_price` decimal(18,6) NOT NULL COMMENT '未复权收盘价',
  `total_market_value` decimal(30,4) NOT NULL COMMENT '总市值（元）',
  `float_market_value` decimal(30,4) DEFAULT NULL COMMENT '流通市值（元）',
  `data_source` varchar(64) NOT NULL COMMENT '数据来源',
  `price_basis` varchar(16) NOT NULL DEFAULT 'RAW' COMMENT '价格口径，必须为RAW',
  `reliable_flag` tinyint(1) NOT NULL DEFAULT 0 COMMENT '流通市值是否可用于评分日分组',
  `quality_message` varchar(500) DEFAULT NULL COMMENT '质量或降级说明',
  `source_fetch_time` datetime NOT NULL COMMENT '来源抓取时间',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`market_cap_snapshot_id`),
  UNIQUE KEY `uk_quant_market_cap_security_date` (`security_id`, `trade_date`),
  KEY `idx_quant_market_cap_date_quality` (`trade_date`, `reliable_flag`),
  KEY `idx_quant_market_cap_security_range` (`security_id`, `trade_date`, `reliable_flag`),
  CONSTRAINT `chk_quant_market_cap_effective_date` CHECK (`share_effective_date` <= `trade_date`),
  CONSTRAINT `chk_quant_market_cap_price_basis` CHECK (`price_basis` = 'RAW')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='评分日点时市值快照';
