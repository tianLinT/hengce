-- V35: immutable human review records for the frozen research champion.
-- A review never changes production scoring, strategy activation, orders or account funds.
CREATE TABLE IF NOT EXISTS `t_quant_research_promotion_review` (
  `review_id` bigint NOT NULL AUTO_INCREMENT,
  `employee_id` bigint NOT NULL,
  `baseline_validation_run_id` bigint NOT NULL,
  `forward_run_id` bigint NOT NULL,
  `decision` varchar(32) NOT NULL COMMENT 'APPROVE_LIMITED_TRIAL/DEFER/REJECT',
  `review_comment` varchar(500) NOT NULL,
  `readiness_status` varchar(64) NOT NULL,
  `evidence_snapshot_json` mediumtext NOT NULL,
  `production_change_applied` bit(1) NOT NULL DEFAULT b'0',
  `create_time` datetime NOT NULL,
  PRIMARY KEY (`review_id`),
  KEY `idx_qrpr_owner_time` (`employee_id`,`review_id`),
  KEY `idx_qrpr_forward_run` (`forward_run_id`,`review_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='冻结研究冠军受限试用人工审核';
