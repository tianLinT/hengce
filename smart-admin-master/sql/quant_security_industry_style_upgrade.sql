-- 衡策量化：标的行业/风格主数据增强
-- 兼容 MySQL 5.7 / 8.0，可重复执行。
-- 用途：为行业仓位、行业/风格分位、盘中行业/风格基准选择提供 t_quant_security 主数据承载层。

SET NAMES utf8mb4;
SET @schema_name = DATABASE();

SET @sql = IF(
  EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=@schema_name AND TABLE_NAME='t_quant_security' AND COLUMN_NAME='industry_code'),
  'SELECT 1',
  'ALTER TABLE `t_quant_security` ADD COLUMN `industry_code` varchar(64) DEFAULT NULL COMMENT ''行业代码/板块代码'' AFTER `region`'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF(
  EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=@schema_name AND TABLE_NAME='t_quant_security' AND COLUMN_NAME='industry_name'),
  'SELECT 1',
  'ALTER TABLE `t_quant_security` ADD COLUMN `industry_name` varchar(100) DEFAULT NULL COMMENT ''所属行业'' AFTER `industry_code`'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF(
  EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=@schema_name AND TABLE_NAME='t_quant_security' AND COLUMN_NAME='concept_names'),
  'SELECT 1',
  'ALTER TABLE `t_quant_security` ADD COLUMN `concept_names` varchar(500) DEFAULT NULL COMMENT ''相关概念，逗号分隔'' AFTER `industry_name`'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF(
  EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=@schema_name AND TABLE_NAME='t_quant_security' AND COLUMN_NAME='style_tag'),
  'SELECT 1',
  'ALTER TABLE `t_quant_security` ADD COLUMN `style_tag` varchar(64) DEFAULT NULL COMMENT ''风格标签：MAIN_BOARD/CHINEXT/STAR/BSE/ETF/CONVERTIBLE_BOND/OTHER'' AFTER `concept_names`'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF(
  EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=@schema_name AND TABLE_NAME='t_quant_security' AND COLUMN_NAME='industry_source'),
  'SELECT 1',
  'ALTER TABLE `t_quant_security` ADD COLUMN `industry_source` varchar(64) DEFAULT NULL COMMENT ''行业来源：ZHITU/AKSHARE/EASTMONEY/FINANCIAL/MANUAL/RULE'' AFTER `style_tag`'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF(
  EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=@schema_name AND TABLE_NAME='t_quant_security' AND COLUMN_NAME='industry_update_time'),
  'SELECT 1',
  'ALTER TABLE `t_quant_security` ADD COLUMN `industry_update_time` datetime DEFAULT NULL COMMENT ''行业/风格归属更新时间'' AFTER `industry_source`'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF(
  EXISTS(SELECT 1 FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=@schema_name AND TABLE_NAME='t_quant_security' AND INDEX_NAME='idx_quant_security_industry'),
  'SELECT 1',
  'ALTER TABLE `t_quant_security` ADD INDEX `idx_quant_security_industry` (`industry_name`, `security_type`, `listed_flag`, `deleted_flag`)'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF(
  EXISTS(SELECT 1 FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=@schema_name AND TABLE_NAME='t_quant_security' AND INDEX_NAME='idx_quant_security_style'),
  'SELECT 1',
  'ALTER TABLE `t_quant_security` ADD INDEX `idx_quant_security_style` (`style_tag`, `security_type`, `listed_flag`, `deleted_flag`)'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 从已有财务指标最新披露记录回填行业；保留人工维护和知兔公司详情来源。
SET @sql = IF(
  EXISTS(SELECT 1 FROM information_schema.TABLES WHERE TABLE_SCHEMA=@schema_name AND TABLE_NAME='t_quant_financial_metric'),
  'UPDATE t_quant_security s INNER JOIN (SELECT f.security_id, MAX(f.industry_name) AS industry_name FROM t_quant_financial_metric f INNER JOIN (SELECT security_id, MAX(disclosure_date) AS disclosure_date FROM t_quant_financial_metric WHERE industry_name IS NOT NULL AND industry_name <> '''' GROUP BY security_id) latest ON latest.security_id = f.security_id AND latest.disclosure_date = f.disclosure_date WHERE f.industry_name IS NOT NULL AND f.industry_name <> '''' GROUP BY f.security_id) latest_industry ON latest_industry.security_id = s.security_id SET s.industry_name = latest_industry.industry_name, s.industry_source = ''FINANCIAL'', s.industry_update_time = NOW(), s.update_time = NOW() WHERE (s.industry_name IS NULL OR s.industry_name = '''' OR IFNULL(s.industry_source, '''') IN (''FINANCIAL'',''RULE'',''AKSHARE'',''EASTMONEY'')) AND IFNULL(s.industry_source, '''') NOT IN (''MANUAL'',''ZHITU'')',
  'SELECT 1'
);
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 按证券类型和代码段补齐风格。该标签是规则可复算字段，后续用于风格分位/风格基准。
UPDATE `t_quant_security`
SET `style_tag` = CASE
    WHEN `security_type` = 'ETF' THEN 'ETF'
    WHEN `security_type` IN ('CONVERTIBLE_BOND','CBOND','BOND') OR `code` REGEXP '^(11|12)[0-9]{4}$' THEN 'CONVERTIBLE_BOND'
    WHEN `security_type` = 'STOCK' AND `code` REGEXP '^(688|689)[0-9]{3}$' THEN 'STAR'
    WHEN `security_type` = 'STOCK' AND `code` REGEXP '^(300|301)[0-9]{3}$' THEN 'CHINEXT'
    WHEN `security_type` = 'STOCK' AND (`market` = 'BJ' OR `code` REGEXP '^(83|87|88|92)[0-9]{4}$') THEN 'BSE'
    WHEN `security_type` = 'STOCK' THEN 'MAIN_BOARD'
    ELSE 'OTHER'
  END,
  `industry_update_time` = IFNULL(`industry_update_time`, NOW()),
  `update_time` = NOW()
WHERE `style_tag` IS NULL OR `style_tag` = '' OR `style_tag` IN ('ETF','CONVERTIBLE_BOND','STAR','CHINEXT','BSE','MAIN_BOARD','OTHER');