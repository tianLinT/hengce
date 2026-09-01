-- P1-B 候选排名稳定性快照
-- 兼容 MySQL 5.7 / 8.0；上线先执行本脚本，再部署后端。

CREATE TABLE IF NOT EXISTS `t_quant_candidate_rank_snapshot` (
  `snapshot_id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '快照ID',
  `owner_id` BIGINT NOT NULL DEFAULT 0 COMMENT '用户ID，系统上下文使用0',
  `strategy_key` VARCHAR(64) NOT NULL COMMENT '策略隔离键：VERSION:id/CURRENT',
  `strategy_version_id` BIGINT DEFAULT NULL COMMENT '启用策略版本ID',
  `security_type` VARCHAR(20) NOT NULL COMMENT 'STOCK/ETF/ALL',
  `quote_date` DATE NOT NULL COMMENT '收盘行情日期',
  `security_id` BIGINT NOT NULL COMMENT '标的ID',
  `raw_recommendation_score` DECIMAL(8,2) DEFAULT NULL COMMENT '横截面原始推荐分',
  `multi_horizon_score` DECIMAL(8,2) DEFAULT NULL COMMENT '5/10/20日证据集成分',
  `stable_recommendation_score` DECIMAL(8,2) DEFAULT NULL COMMENT '连续性与换手调整后推荐分',
  `rank_no` INT DEFAULT NULL COMMENT '达标候选稳定排名',
  `selected_flag` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否进入行业分散后的展示候选',
  `confidence_score` DECIMAL(8,2) DEFAULT NULL COMMENT '推荐置信度',
  `observation_days` INT NOT NULL DEFAULT 1 COMMENT '累计观察交易日数',
  `stability_status` VARCHAR(32) DEFAULT NULL COMMENT '稳定性状态',
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`snapshot_id`),
  UNIQUE KEY `uk_qcrs_scope_security` (`owner_id`, `strategy_key`, `security_type`, `quote_date`, `security_id`),
  KEY `idx_qcrs_history` (`owner_id`, `strategy_key`, `security_type`, `security_id`, `quote_date`),
  KEY `idx_qcrs_date_rank` (`quote_date`, `security_type`, `rank_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化候选排名稳定性快照';
