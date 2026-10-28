-- 概念板块同步检查点、重启恢复和多实例互斥升级
-- 可重复执行，兼容 MySQL 5.7 / 8.0。执行前请备份数据库。
SET NAMES utf8mb4;

DROP PROCEDURE IF EXISTS `p_quant_add_concept_sync_recovery_column`;
DELIMITER $$
CREATE PROCEDURE `p_quant_add_concept_sync_recovery_column`(
    IN p_column_name varchar(64),
    IN p_column_definition varchar(1000)
)
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM information_schema.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME = 't_quant_security_concept_sync_task'
          AND COLUMN_NAME = p_column_name
    ) THEN
        SET @quant_ddl = CONCAT(
            'ALTER TABLE `t_quant_security_concept_sync_task` ADD COLUMN `',
            p_column_name, '` ', p_column_definition
        );
        PREPARE stmt FROM @quant_ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END$$
DELIMITER ;

CALL `p_quant_add_concept_sync_recovery_column`(
    'processed_concept_codes',
    'mediumtext DEFAULT NULL COMMENT ''已处理概念代码检查点，逗号分隔'' AFTER `constituent_count`'
);
CALL `p_quant_add_concept_sync_recovery_column`(
    'failed_concept_codes',
    'mediumtext DEFAULT NULL COMMENT ''失败概念代码检查点，逗号分隔'' AFTER `processed_concept_codes`'
);
CALL `p_quant_add_concept_sync_recovery_column`(
    'active_slot',
    'varchar(64) DEFAULT NULL COMMENT ''运行占位；唯一索引保证多实例互斥'' AFTER `failed_concept_codes`'
);

DROP PROCEDURE IF EXISTS `p_quant_add_concept_sync_recovery_column`;

SET @quant_concept_active_slot_ddl = IF(
    EXISTS (
        SELECT 1
        FROM information_schema.STATISTICS
        WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME = 't_quant_security_concept_sync_task'
          AND INDEX_NAME = 'uk_quant_concept_sync_active_slot'
    ),
    'SELECT 1',
    'ALTER TABLE `t_quant_security_concept_sync_task` ADD UNIQUE KEY `uk_quant_concept_sync_active_slot` (`active_slot`)'
);
PREPARE stmt FROM @quant_concept_active_slot_ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 旧版本没有运行占位，数据库中遗留的 RUNNING 实际已无执行线程，先转为可继续状态。
UPDATE `t_quant_security_concept_sync_task`
SET `task_status` = 'PAUSED',
    `active_slot` = NULL,
    `current_concept` = NULL,
    `message` = '升级后检测到旧版遗留运行状态，已转为可继续；首次失败重试将保守覆盖全部概念',
    `finish_time` = NULL,
    `update_time` = NOW()
WHERE `task_status` = 'RUNNING'
  AND `active_slot` IS NULL;
