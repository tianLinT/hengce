-- 衡策量化：每日数据健康快照与最近7天趋势。
-- 兼容 MySQL 5.7 / 8.0；独立增量脚本，不修改既有数据质量结果。

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `t_quant_data_health_snapshot` (
  `snapshot_id` bigint NOT NULL AUTO_INCREMENT COMMENT '数据健康快照ID',
  `snapshot_date` date NOT NULL COMMENT '快照日期，一天一份',
  `security_type` varchar(30) NOT NULL COMMENT 'ALL/STOCK/ETF/CONVERTIBLE_BOND/INDEX',
  `total_count` int NOT NULL DEFAULT 0 COMMENT '该类型在市标的数',
  `checked_count` int NOT NULL DEFAULT 0 COMMENT '已有质量记录标的数',
  `complete_count` int NOT NULL DEFAULT 0 COMMENT '质量完整标的数',
  `missing_latest_count` int NOT NULL DEFAULT 0 COMMENT '缺少最新交易日数据标的数',
  `middle_gap_count` int NOT NULL DEFAULT 0 COMMENT '中间缺K标的数',
  `insufficient_history_count` int NOT NULL DEFAULT 0 COMMENT '历史不足标的数',
  `anomaly_count` int NOT NULL DEFAULT 0 COMMENT '价格、成交量、重复、复权、同步失败等异常标的数',
  `unchecked_count` int NOT NULL DEFAULT 0 COMMENT '尚未检查标的数',
  `complete_ratio_pct` decimal(10,2) NOT NULL DEFAULT 0.00 COMMENT '完整率百分比',
  `latest_quote_date` date DEFAULT NULL COMMENT '该类型本地最新日K日期',
  `expected_trade_date` date DEFAULT NULL COMMENT '该类型预期最新交易日',
  `sample_problem_symbols` varchar(500) DEFAULT NULL COMMENT '异常样例标的，最多若干只',
  `check_time` datetime NOT NULL COMMENT '巡检执行时间',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`snapshot_id`),
  UNIQUE KEY `uk_quant_data_health_snapshot` (`snapshot_date`, `security_type`),
  KEY `idx_quant_data_health_snapshot_type_date` (`security_type`, `snapshot_date`),
  KEY `idx_quant_data_health_snapshot_ratio` (`snapshot_date`, `complete_ratio_pct`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化数据健康每日快照';
