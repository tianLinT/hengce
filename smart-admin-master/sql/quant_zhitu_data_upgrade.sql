-- 知兔免费版补充数据、额度计数与持久化缓存
-- 兼容 MySQL 5.7 / 8.0。执行前请备份数据库。

CREATE TABLE IF NOT EXISTS `t_quant_external_data_cache` (
  `cache_id` bigint NOT NULL AUTO_INCREMENT,
  `provider` varchar(30) NOT NULL,
  `data_type` varchar(40) NOT NULL,
  `security_id` bigint DEFAULT NULL,
  `symbol` varchar(30) NOT NULL,
  `payload_json` mediumtext NOT NULL,
  `fetched_at` datetime NOT NULL,
  `expires_at` datetime NOT NULL,
  `last_error` varchar(500) DEFAULT NULL,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`cache_id`),
  UNIQUE KEY `uk_quant_external_cache` (`provider`,`data_type`,`symbol`),
  KEY `idx_quant_external_security` (`security_id`,`data_type`),
  KEY `idx_quant_external_expire` (`expires_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化外部补充数据缓存';

CREATE TABLE IF NOT EXISTS `t_quant_external_api_usage` (
  `usage_id` bigint NOT NULL AUTO_INCREMENT,
  `provider` varchar(30) NOT NULL,
  `usage_date` date NOT NULL,
  `request_count` int NOT NULL DEFAULT 0,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`usage_id`),
  UNIQUE KEY `uk_quant_external_usage` (`provider`,`usage_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化外部接口每日额度计数';
