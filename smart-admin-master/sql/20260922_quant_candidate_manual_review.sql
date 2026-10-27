-- V40: candidate manual review ledger.
-- This table records human research progress only.
-- It must not change production scoring, candidate ranking, buy gates, strategy activation, orders or account funds.
CREATE TABLE IF NOT EXISTS `t_quant_candidate_manual_review` (
  `review_id` bigint NOT NULL AUTO_INCREMENT,
  `employee_id` bigint NOT NULL COMMENT '复核人',
  `security_type` varchar(16) NOT NULL COMMENT 'STOCK/ETF/ALL',
  `quote_date` date NOT NULL COMMENT '候选评分日',
  `security_id` bigint NOT NULL COMMENT '标的ID',
  `symbol` varchar(32) DEFAULT NULL COMMENT '证券代码',
  `security_name` varchar(80) DEFAULT NULL COMMENT '证券名称',
  `industry_name` varchar(80) DEFAULT NULL COMMENT '行业',
  `review_status` varchar(16) NOT NULL COMMENT 'REVIEWED/WATCH/SKIP',
  `review_note` varchar(500) DEFAULT NULL COMMENT '人工复核备注',
  `recommendation_action_status` varchar(32) DEFAULT NULL COMMENT '保存时的推荐行动分层',
  `manual_review_readiness_score` int DEFAULT NULL COMMENT '保存时的人工复核就绪度',
  `snapshot_json` json DEFAULT NULL COMMENT '保存时的推荐证据摘要，不参与排序',
  `create_time` datetime NOT NULL,
  `update_time` datetime NOT NULL,
  PRIMARY KEY (`review_id`),
  UNIQUE KEY `uk_qcmr_owner_date_security` (`employee_id`,`security_type`,`quote_date`,`security_id`),
  KEY `idx_qcmr_date_status` (`quote_date`,`review_status`),
  KEY `idx_qcmr_security` (`security_id`,`quote_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='候选池人工复核台账';
