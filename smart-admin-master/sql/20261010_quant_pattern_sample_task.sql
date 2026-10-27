-- 行业均衡形态验证样本任务：自动样本与人工留痕分开统计
CREATE TABLE IF NOT EXISTS t_quant_pattern_sample_task (
  task_id BIGINT NOT NULL AUTO_INCREMENT,
  employee_id BIGINT NOT NULL,
  sample_date DATE NOT NULL,
  rule_version VARCHAR(64) NOT NULL,
  random_seed BIGINT NOT NULL,
  target_count INT NOT NULL DEFAULT 30,
  total_count INT NOT NULL DEFAULT 0,
  processed_count INT NOT NULL DEFAULT 0,
  success_count INT NOT NULL DEFAULT 0,
  failed_count INT NOT NULL DEFAULT 0,
  skipped_count INT NOT NULL DEFAULT 0,
  task_status VARCHAR(32) NOT NULL DEFAULT 'CREATED',
  current_symbol VARCHAR(32) NULL,
  message VARCHAR(500) NULL,
  last_error VARCHAR(1000) NULL,
  config_json TEXT NULL,
  start_time DATETIME NULL,
  finish_time DATETIME NULL,
  create_time DATETIME NOT NULL,
  update_time DATETIME NOT NULL,
  PRIMARY KEY (task_id),
  KEY idx_pattern_sample_task_employee (employee_id, create_time),
  KEY idx_pattern_sample_task_status (task_status, update_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS t_quant_pattern_sample_member (
  member_id BIGINT NOT NULL AUTO_INCREMENT,
  task_id BIGINT NOT NULL,
  security_id BIGINT NOT NULL,
  symbol VARCHAR(32) NOT NULL,
  security_name VARCHAR(128) NULL,
  industry_code VARCHAR(64) NULL,
  industry_name VARCHAR(128) NULL,
  strata_key VARCHAR(128) NULL,
  member_status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
  failure_reason VARCHAR(1000) NULL,
  review_id BIGINT NULL,
  create_time DATETIME NOT NULL,
  update_time DATETIME NOT NULL,
  PRIMARY KEY (member_id),
  UNIQUE KEY uk_pattern_sample_member_task_security (task_id, security_id),
  KEY idx_pattern_sample_member_task (task_id, member_status),
  KEY idx_pattern_sample_member_security (security_id, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- MySQL 5.7 不支持 ADD COLUMN IF NOT EXISTS，使用信息_schema判断后动态执行，兼容5.7/8.0。
DROP PROCEDURE IF EXISTS p_quant_add_pattern_sample_column;
DELIMITER $$
CREATE PROCEDURE p_quant_add_pattern_sample_column(
  IN p_column_name VARCHAR(64),
  IN p_column_definition VARCHAR(1000)
)
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 't_quant_pattern_manual_review'
      AND COLUMN_NAME = p_column_name
  ) THEN
    SET @pattern_column_ddl = CONCAT(
      'ALTER TABLE t_quant_pattern_manual_review ADD COLUMN ',
      p_column_name, ' ', p_column_definition
    );
    PREPARE pattern_column_stmt FROM @pattern_column_ddl;
    EXECUTE pattern_column_stmt;
    DEALLOCATE PREPARE pattern_column_stmt;
  END IF;
END$$
DELIMITER ;

CALL p_quant_add_pattern_sample_column('review_source', 'VARCHAR(32) NOT NULL DEFAULT ''MANUAL'' AFTER employee_id');
CALL p_quant_add_pattern_sample_column('sample_task_id', 'BIGINT NULL AFTER review_source');
CALL p_quant_add_pattern_sample_column('sample_strata', 'VARCHAR(128) NULL AFTER sample_task_id');

DROP PROCEDURE IF EXISTS p_quant_add_pattern_sample_column;

UPDATE t_quant_pattern_manual_review SET review_source = 'MANUAL' WHERE review_source IS NULL OR review_source = '';
UPDATE t_quant_pattern_manual_review SET sample_task_id = 0 WHERE sample_task_id IS NULL AND review_source = 'MANUAL';
SET @pattern_sample_drop_unique = IF(
  EXISTS(SELECT 1 FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE()
    AND TABLE_NAME = 't_quant_pattern_manual_review' AND INDEX_NAME = 'uk_pattern_manual_review_unique'),
  'ALTER TABLE t_quant_pattern_manual_review DROP INDEX uk_pattern_manual_review_unique', 'SELECT 1');
PREPARE pattern_sample_drop_stmt FROM @pattern_sample_drop_unique;
EXECUTE pattern_sample_drop_stmt;
DEALLOCATE PREPARE pattern_sample_drop_stmt;
ALTER TABLE t_quant_pattern_manual_review
  ADD UNIQUE KEY uk_pattern_manual_review_unique (employee_id, review_source, sample_task_id, security_id, period, adjust_type, analysis_date, pattern_type);

SET @pattern_sample_source_index = IF(
  EXISTS(SELECT 1 FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE()
    AND TABLE_NAME = 't_quant_pattern_manual_review' AND INDEX_NAME = 'idx_pattern_manual_review_source_task'),
  'SELECT 1', 'ALTER TABLE t_quant_pattern_manual_review ADD KEY idx_pattern_manual_review_source_task (review_source, sample_task_id)');
PREPARE pattern_sample_source_stmt FROM @pattern_sample_source_index;
EXECUTE pattern_sample_source_stmt;
DEALLOCATE PREPARE pattern_sample_source_stmt;
SET @pattern_sample_employee_index = IF(
  EXISTS(SELECT 1 FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE()
    AND TABLE_NAME = 't_quant_pattern_manual_review' AND INDEX_NAME = 'idx_pattern_manual_review_employee_source'),
  'SELECT 1', 'ALTER TABLE t_quant_pattern_manual_review ADD KEY idx_pattern_manual_review_employee_source (employee_id, review_source, analysis_date)');
PREPARE pattern_sample_employee_stmt FROM @pattern_sample_employee_index;
EXECUTE pattern_sample_employee_stmt;
DEALLOCATE PREPARE pattern_sample_employee_stmt;
