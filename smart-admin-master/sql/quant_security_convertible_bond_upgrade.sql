-- 标的中心主数据覆盖率与可转债主数据补齐
-- MySQL 5.7+ 可重复执行

SET NAMES utf8mb4;
SET @schema_name = DATABASE();

SET @sql = IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=@schema_name AND TABLE_NAME='t_quant_security' AND COLUMN_NAME='underlying_code'), 'SELECT 1', 'ALTER TABLE `t_quant_security` ADD COLUMN `underlying_code` varchar(32) DEFAULT NULL COMMENT ''可转债正股代码'' AFTER `full_kline_sync_count`');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=@schema_name AND TABLE_NAME='t_quant_security' AND COLUMN_NAME='underlying_name'), 'SELECT 1', 'ALTER TABLE `t_quant_security` ADD COLUMN `underlying_name` varchar(100) DEFAULT NULL COMMENT ''可转债正股简称'' AFTER `underlying_code`');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=@schema_name AND TABLE_NAME='t_quant_security' AND COLUMN_NAME='conversion_price'), 'SELECT 1', 'ALTER TABLE `t_quant_security` ADD COLUMN `conversion_price` decimal(18,6) DEFAULT NULL COMMENT ''可转债转股价'' AFTER `underlying_name`');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=@schema_name AND TABLE_NAME='t_quant_security' AND COLUMN_NAME='maturity_date'), 'SELECT 1', 'ALTER TABLE `t_quant_security` ADD COLUMN `maturity_date` date DEFAULT NULL COMMENT ''可转债到期日'' AFTER `conversion_price`');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=@schema_name AND TABLE_NAME='t_quant_security' AND COLUMN_NAME='redemption_status'), 'SELECT 1', 'ALTER TABLE `t_quant_security` ADD COLUMN `redemption_status` varchar(100) DEFAULT NULL COMMENT ''可转债强赎/赎回状态'' AFTER `maturity_date`');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=@schema_name AND TABLE_NAME='t_quant_security' AND COLUMN_NAME='master_data_status'), 'SELECT 1', 'ALTER TABLE `t_quant_security` ADD COLUMN `master_data_status` varchar(32) DEFAULT ''PENDING'' COMMENT ''主数据覆盖状态：AVAILABLE/PARTIAL/NO_COVERAGE/PENDING'' AFTER `redemption_status`');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=@schema_name AND TABLE_NAME='t_quant_security' AND COLUMN_NAME='master_data_message'), 'SELECT 1', 'ALTER TABLE `t_quant_security` ADD COLUMN `master_data_message` varchar(500) DEFAULT NULL COMMENT ''主数据覆盖说明或异常原因'' AFTER `master_data_status`');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=@schema_name AND TABLE_NAME='t_quant_security' AND COLUMN_NAME='master_data_update_time'), 'SELECT 1', 'ALTER TABLE `t_quant_security` ADD COLUMN `master_data_update_time` datetime DEFAULT NULL COMMENT ''主数据最近同步时间'' AFTER `master_data_message`');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF(EXISTS(SELECT 1 FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=@schema_name AND TABLE_NAME='t_quant_security' AND INDEX_NAME='idx_quant_security_underlying'), 'SELECT 1', 'ALTER TABLE `t_quant_security` ADD INDEX `idx_quant_security_underlying` (`underlying_code`)');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF(EXISTS(SELECT 1 FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=@schema_name AND TABLE_NAME='t_quant_security' AND INDEX_NAME='idx_quant_security_master_status'), 'SELECT 1', 'ALTER TABLE `t_quant_security` ADD INDEX `idx_quant_security_master_status` (`master_data_status`, `security_type`, `listed_flag`, `deleted_flag`)');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

UPDATE `t_quant_security`
SET `master_data_status` = 'AVAILABLE',
    `master_data_message` = '基础主数据已同步',
    `master_data_update_time` = IFNULL(`master_data_update_time`, IFNULL(`industry_update_time`, `update_time`)),
    `update_time` = NOW()
WHERE `deleted_flag` = 0
  AND `security_type` IN ('STOCK', 'ETF')
  AND (`master_data_status` IS NULL OR `master_data_status` = '' OR `master_data_status` = 'PENDING');

UPDATE `t_quant_security`
SET `security_type` = 'CONVERTIBLE_BOND',
    `style_tag` = 'CONVERTIBLE_BOND',
    `master_data_status` = CASE WHEN `underlying_code` IS NOT NULL AND `underlying_code` <> '' AND `conversion_price` IS NOT NULL THEN 'PARTIAL' ELSE 'PENDING' END,
    `master_data_message` = CASE WHEN `underlying_code` IS NOT NULL AND `underlying_code` <> '' AND `conversion_price` IS NOT NULL THEN '可转债主数据已补齐；日K/分时行情待接入' ELSE '疑似可转债，等待AKShare主数据补齐' END,
    `master_data_update_time` = IFNULL(`master_data_update_time`, `update_time`),
    `update_time` = NOW()
WHERE `deleted_flag` = 0
  AND (`security_type` IN ('CONVERTIBLE_BOND','CBOND','BOND') OR `code` REGEXP '^(11|12)[0-9]{4}$');