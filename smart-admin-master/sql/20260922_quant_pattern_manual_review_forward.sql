-- K线形态人工复核留痕 T+5/T+10/T+20 前向表现字段。
-- MySQL 5.7 / 8.0；依赖 sql/20260922_quant_pattern_manual_review.sql。

SET NAMES utf8mb4;

DROP PROCEDURE IF EXISTS p_quant_add_pattern_manual_forward_column;
DELIMITER $$
CREATE PROCEDURE p_quant_add_pattern_manual_forward_column(
  IN p_column_name varchar(64),
  IN p_column_definition varchar(1000)
)
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 't_quant_pattern_manual_review'
      AND COLUMN_NAME = p_column_name
  ) THEN
    SET @quant_ddl = CONCAT(
      'ALTER TABLE t_quant_pattern_manual_review ADD COLUMN ',
      p_column_name, ' ', p_column_definition
    );
    PREPARE stmt FROM @quant_ddl;
    EXECUTE stmt;
    DEALLOCATE PREPARE stmt;
  END IF;
END$$
DELIMITER ;

CALL p_quant_add_pattern_manual_forward_column('forward5_date', 'date DEFAULT NULL COMMENT ''T+5交易日'' AFTER market_regime');
CALL p_quant_add_pattern_manual_forward_column('forward5_return_pct', 'decimal(12,4) DEFAULT NULL COMMENT ''T+5普通收益百分比'' AFTER forward5_date');
CALL p_quant_add_pattern_manual_forward_column('forward5_direction_return_pct', 'decimal(12,4) DEFAULT NULL COMMENT ''T+5按形态方向收益百分比'' AFTER forward5_return_pct');
CALL p_quant_add_pattern_manual_forward_column('forward5_matured_flag', 'tinyint(1) NOT NULL DEFAULT 0 COMMENT ''T+5是否成熟'' AFTER forward5_direction_return_pct');
CALL p_quant_add_pattern_manual_forward_column('forward10_date', 'date DEFAULT NULL COMMENT ''T+10交易日'' AFTER forward5_matured_flag');
CALL p_quant_add_pattern_manual_forward_column('forward10_return_pct', 'decimal(12,4) DEFAULT NULL COMMENT ''T+10普通收益百分比'' AFTER forward10_date');
CALL p_quant_add_pattern_manual_forward_column('forward10_direction_return_pct', 'decimal(12,4) DEFAULT NULL COMMENT ''T+10按形态方向收益百分比'' AFTER forward10_return_pct');
CALL p_quant_add_pattern_manual_forward_column('forward10_matured_flag', 'tinyint(1) NOT NULL DEFAULT 0 COMMENT ''T+10是否成熟'' AFTER forward10_direction_return_pct');
CALL p_quant_add_pattern_manual_forward_column('forward20_date', 'date DEFAULT NULL COMMENT ''T+20交易日'' AFTER forward10_matured_flag');
CALL p_quant_add_pattern_manual_forward_column('forward20_return_pct', 'decimal(12,4) DEFAULT NULL COMMENT ''T+20普通收益百分比'' AFTER forward20_date');
CALL p_quant_add_pattern_manual_forward_column('forward20_direction_return_pct', 'decimal(12,4) DEFAULT NULL COMMENT ''T+20按形态方向收益百分比'' AFTER forward20_return_pct');
CALL p_quant_add_pattern_manual_forward_column('forward20_matured_flag', 'tinyint(1) NOT NULL DEFAULT 0 COMMENT ''T+20是否成熟'' AFTER forward20_direction_return_pct');
CALL p_quant_add_pattern_manual_forward_column('forward_update_time', 'datetime DEFAULT NULL COMMENT ''最近前向表现回填时间'' AFTER forward20_matured_flag');

DROP PROCEDURE IF EXISTS p_quant_add_pattern_manual_forward_column;

SET @pattern_manual_forward_index_ddl = IF(
  EXISTS(
    SELECT 1 FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 't_quant_pattern_manual_review'
      AND INDEX_NAME = 'idx_pattern_manual_review_forward_pending'
  ),
  'SELECT 1',
  'CREATE INDEX idx_pattern_manual_review_forward_pending ON t_quant_pattern_manual_review (employee_id,forward20_matured_flag,analysis_date,review_id)'
);
PREPARE stmt FROM @pattern_manual_forward_index_ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
