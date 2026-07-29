-- 策略版本验证证据与启用门禁升级。
-- MySQL 5.7 / 8.0 可重复执行；只增加字段和索引，不删除现有策略版本。

SET NAMES utf8mb4;

DROP PROCEDURE IF EXISTS `sp_quant_strategy_validation_upgrade`;
DELIMITER $$
CREATE PROCEDURE `sp_quant_strategy_validation_upgrade`()
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_quant_strategy_version' AND COLUMN_NAME = 'validation_status'
  ) THEN
    ALTER TABLE `t_quant_strategy_version`
      ADD COLUMN `validation_status` varchar(30) NOT NULL DEFAULT 'UNVALIDATED'
      COMMENT '验证状态' AFTER `active_flag`;
  END IF;

  IF NOT EXISTS (
    SELECT 1 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_quant_strategy_version' AND COLUMN_NAME = 'validation_run_id'
  ) THEN
    ALTER TABLE `t_quant_strategy_version`
      ADD COLUMN `validation_run_id` bigint DEFAULT NULL
      COMMENT '最近滚动验证运行ID' AFTER `validation_status`;
  END IF;

  IF NOT EXISTS (
    SELECT 1 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_quant_strategy_version' AND COLUMN_NAME = 'validation_time'
  ) THEN
    ALTER TABLE `t_quant_strategy_version`
      ADD COLUMN `validation_time` datetime DEFAULT NULL
      COMMENT '最近验证时间' AFTER `validation_run_id`;
  END IF;

  IF NOT EXISTS (
    SELECT 1 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_quant_strategy_version' AND COLUMN_NAME = 'validation_note'
  ) THEN
    ALTER TABLE `t_quant_strategy_version`
      ADD COLUMN `validation_note` varchar(500) DEFAULT NULL
      COMMENT '最近验证结论' AFTER `validation_time`;
  END IF;

  IF NOT EXISTS (
    SELECT 1 FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_quant_strategy_version'
      AND INDEX_NAME = 'idx_quant_strategy_validation'
  ) THEN
    ALTER TABLE `t_quant_strategy_version`
      ADD KEY `idx_quant_strategy_validation` (`validation_status`, `validation_time`);
  END IF;
END$$
DELIMITER ;

CALL `sp_quant_strategy_validation_upgrade`();
DROP PROCEDURE IF EXISTS `sp_quant_strategy_validation_upgrade`;

-- 保留现在正在使用的历史版本，但其停用后必须重新滚动验证才能再启用。
UPDATE `t_quant_strategy_version`
SET `validation_status` = 'LEGACY_ACTIVE',
    `validation_note` = '升级前已启用的历史版本，尚无可追溯滚动验证证据'
WHERE `active_flag` = b'1'
  AND `validation_status` = 'UNVALIDATED';
