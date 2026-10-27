-- Frozen research-champion forward checkpoints. Research only; never feeds production ranking.
CREATE TABLE IF NOT EXISTS `t_quant_research_forward_run` (
  `forward_run_id` bigint NOT NULL AUTO_INCREMENT,
  `employee_id` bigint NOT NULL,
  `baseline_validation_run_id` bigint NOT NULL,
  `protocol_version` varchar(64) NOT NULL,
  `baseline_method_version` varchar(64) NOT NULL,
  `security_type` varchar(32) NOT NULL,
  `baseline_end_date` date NOT NULL,
  `observation_end_date` date NOT NULL,
  `sample_security_count` int NOT NULL DEFAULT 0,
  `available_date_count` int NOT NULL DEFAULT 0,
  `retained_date_count` int NOT NULL DEFAULT 0,
  `checkpoint_status` varchar(64) NOT NULL,
  `conclusion` varchar(255) DEFAULT NULL,
  `result_json` mediumtext NOT NULL,
  `create_time` datetime NOT NULL,
  `update_time` datetime NOT NULL,
  PRIMARY KEY (`forward_run_id`),
  UNIQUE KEY `uk_qrfr_checkpoint` (`employee_id`,`baseline_validation_run_id`,`observation_end_date`),
  KEY `idx_qrfr_latest` (`employee_id`,`forward_run_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='冻结研究冠军前向检查';
