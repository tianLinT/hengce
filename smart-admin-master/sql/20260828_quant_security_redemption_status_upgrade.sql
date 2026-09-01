-- 可转债强赎状态新鲜度增量升级
-- MySQL 5.7 / 8.0，可重复执行
SET NAMES utf8mb4;
SET @schema_name = DATABASE();

SET @sql = IF(
  EXISTS(
    SELECT 1 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = @schema_name
      AND TABLE_NAME = 't_quant_security'
      AND COLUMN_NAME = 'redemption_status_update_time'
  ),
  'SELECT 1',
  'ALTER TABLE `t_quant_security` ADD COLUMN `redemption_status_update_time` datetime DEFAULT NULL COMMENT ''可转债强赎状态最近成功同步时间'' AFTER `redemption_status`'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;