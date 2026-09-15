-- P3 正式候选因子暴露留痕，用于前向漂移监控
-- MySQL 5.7 / 8.0；依赖 t_quant_candidate_rank_snapshot。

SET NAMES utf8mb4;

DROP PROCEDURE IF EXISTS p_quant_add_candidate_drift_column;
DELIMITER $$
CREATE PROCEDURE p_quant_add_candidate_drift_column(
  IN p_column_name varchar(64),
  IN p_column_definition varchar(1000)
)
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 't_quant_candidate_rank_snapshot'
      AND COLUMN_NAME = p_column_name
  ) THEN
    SET @quant_ddl = CONCAT(
      'ALTER TABLE t_quant_candidate_rank_snapshot ADD COLUMN ',
      p_column_name, ' ', p_column_definition
    );
    PREPARE stmt FROM @quant_ddl;
    EXECUTE stmt;
    DEALLOCATE PREPARE stmt;
  END IF;
END$$
DELIMITER ;

CALL p_quant_add_candidate_drift_column(
  'factor_score_json',
  'varchar(1000) DEFAULT NULL COMMENT ''评分日六因子按实际满分归一化后的JSON'' AFTER confidence_score'
);

DROP PROCEDURE IF EXISTS p_quant_add_candidate_drift_column;
