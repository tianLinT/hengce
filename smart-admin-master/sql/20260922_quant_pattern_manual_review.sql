-- K线形态人工复核留痕。
-- MySQL 5.7 / 8.0，可重复执行；只新增独立表，不修改正式推荐、交易或形态回测表。

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS t_quant_pattern_manual_review (
  review_id bigint NOT NULL AUTO_INCREMENT,
  employee_id bigint NOT NULL,
  security_id bigint NOT NULL,
  symbol varchar(32) NOT NULL,
  security_name varchar(100) NOT NULL,
  security_type varchar(32) DEFAULT NULL,
  period varchar(16) NOT NULL,
  adjust_type varchar(32) NOT NULL,
  analysis_date date NOT NULL,
  pattern_type varchar(64) NOT NULL,
  pattern_name varchar(100) DEFAULT NULL,
  direction varchar(16) DEFAULT NULL,
  signal_state varchar(32) DEFAULT NULL,
  confidence int DEFAULT NULL,
  review_conclusion varchar(32) NOT NULL DEFAULT 'OBSERVE',
  review_conclusion_label varchar(64) NOT NULL DEFAULT '继续观察',
  reliability_status varchar(32) DEFAULT NULL,
  reliability_label varchar(64) DEFAULT NULL,
  reliability_sample_count int DEFAULT NULL,
  reliability_hit_rate_pct decimal(12,4) DEFAULT NULL,
  reliability_average_return_pct decimal(12,4) DEFAULT NULL,
  reliability_false_breakout_rate_pct decimal(12,4) DEFAULT NULL,
  risk_reward_ratio decimal(12,4) DEFAULT NULL,
  factor_alignment_status varchar(32) DEFAULT NULL,
  factor_score int DEFAULT NULL,
  higher_period_status varchar(32) DEFAULT NULL,
  market_regime varchar(32) DEFAULT NULL,
  review_note varchar(1000) DEFAULT NULL,
  snapshot_json longtext NOT NULL COMMENT '当前形态研判与复核清单快照',
  create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (review_id),
  UNIQUE KEY uk_pattern_manual_review_unique (employee_id,security_id,period,adjust_type,analysis_date,pattern_type),
  KEY idx_pattern_manual_review_owner_time (employee_id,update_time),
  KEY idx_pattern_manual_review_security_date (security_id,analysis_date),
  KEY idx_pattern_manual_review_outcome (review_conclusion,reliability_status,analysis_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='K线形态人工复核留痕';
