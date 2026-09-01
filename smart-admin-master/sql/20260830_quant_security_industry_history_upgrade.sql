-- P2 行业分类独立数据链路与时点历史
-- MySQL 8.x / smart_admin_v3

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `t_quant_security_industry_history` (
  `industry_history_id` bigint NOT NULL AUTO_INCREMENT COMMENT '行业历史ID',
  `security_id` bigint NOT NULL COMMENT '标的ID',
  `effective_start_date` date NOT NULL COMMENT '行业归属生效日期',
  `effective_end_date` date DEFAULT NULL COMMENT '行业归属失效日期，空表示当前有效',
  `industry_code` varchar(64) DEFAULT NULL COMMENT '行业代码/板块代码',
  `industry_name` varchar(100) NOT NULL COMMENT '行业名称',
  `classification` varchar(100) DEFAULT NULL COMMENT '分类标准，如证监会行业/东方财富行业',
  `industry_source` varchar(32) NOT NULL COMMENT 'BAOSTOCK/EASTMONEY/ZHITU/MANUAL',
  `source_update_date` date DEFAULT NULL COMMENT '上游行业数据日期',
  `reliable_flag` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否来自当日通过全市场质量门槛的可靠快照',
  `industry_note` varchar(500) DEFAULT NULL COMMENT '来源或降级说明',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`industry_history_id`),
  UNIQUE KEY `uk_quant_security_industry_start` (`security_id`, `effective_start_date`),
  KEY `idx_quant_security_industry_range` (`security_id`, `effective_start_date`, `effective_end_date`, `reliable_flag`),
  KEY `idx_quant_security_industry_name` (`industry_name`, `effective_start_date`, `effective_end_date`),
  KEY `idx_quant_security_industry_current` (`effective_end_date`, `reliable_flag`, `industry_source`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='证券行业归属有效期历史';

-- 只把部署日当前行业记为不可靠基线，不向历史日期倒灌。
-- 同日执行新的行业同步后，后端会将通过质量门槛的记录更新为 reliable_flag=1。
INSERT INTO `t_quant_security_industry_history`
(`security_id`, `effective_start_date`, `effective_end_date`, `industry_code`, `industry_name`,
 `classification`, `industry_source`, `source_update_date`, `reliable_flag`, `industry_note`,
 `create_time`, `update_time`)
SELECT s.security_id, CURRENT_DATE, NULL, s.industry_code, s.industry_name,
       '部署前当前快照', IFNULL(NULLIF(s.industry_source, ''), 'UNKNOWN'),
       DATE(s.industry_update_time), 0, '部署日当前行业基线，不代表历史真实行业', NOW(), NOW()
FROM t_quant_security s
WHERE s.security_type = 'STOCK'
  AND s.industry_name IS NOT NULL
  AND s.industry_name <> ''
  AND NOT EXISTS (
    SELECT 1 FROM t_quant_security_industry_history h
    WHERE h.security_id = s.security_id AND h.effective_start_date = CURRENT_DATE
  );

