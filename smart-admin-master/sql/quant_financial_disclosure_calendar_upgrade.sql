-- 巨潮资讯财报实际披露日历。历史评分只允许使用实际披露日，不使用预约日。
CREATE TABLE IF NOT EXISTS `t_quant_financial_disclosure` (
  `financial_disclosure_id` bigint NOT NULL AUTO_INCREMENT,
  `security_id` bigint NOT NULL COMMENT '证券主键',
  `report_date` date NOT NULL COMMENT '财务报告期',
  `disclosure_date` date NOT NULL COMMENT '实际披露日',
  `provider` varchar(32) NOT NULL COMMENT '披露日提供方',
  `source` varchar(128) DEFAULT NULL COMMENT '公开数据来源',
  `source_fetched_at` datetime NOT NULL COMMENT '来源抓取时间',
  `update_time` datetime NOT NULL COMMENT '最后更新时间',
  PRIMARY KEY (`financial_disclosure_id`),
  UNIQUE KEY `uk_quant_financial_disclosure` (`security_id`,`report_date`,`provider`),
  KEY `idx_quant_financial_disclosure_visible` (`security_id`,`disclosure_date`,`report_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化财报实际披露日历';
