-- P3 正式候选快照与5/10/20交易日真实结果回填
-- MySQL 5.7 / 8.0；依赖 t_quant_candidate_rank_snapshot。

SET NAMES utf8mb4;

DROP PROCEDURE IF EXISTS p_quant_add_candidate_outcome_column;
DELIMITER $$
CREATE PROCEDURE p_quant_add_candidate_outcome_column(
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

CALL p_quant_add_candidate_outcome_column('industry_name', 'varchar(100) DEFAULT NULL COMMENT ''评分日行业'' AFTER security_id');
CALL p_quant_add_candidate_outcome_column('quote_close', 'decimal(18,6) DEFAULT NULL COMMENT ''评分日收盘价'' AFTER industry_name');
CALL p_quant_add_candidate_outcome_column('invalidation_note', 'varchar(1000) DEFAULT NULL COMMENT ''评分日失效原因'' AFTER stability_status');
CALL p_quant_add_candidate_outcome_column('challenger_model_version', 'varchar(64) DEFAULT NULL COMMENT ''挑战者模型版本'' AFTER invalidation_note');
CALL p_quant_add_candidate_outcome_column('challenger_prediction_pct', 'decimal(12,6) DEFAULT NULL COMMENT ''挑战者预测20日行业超额百分比'' AFTER challenger_model_version');
CALL p_quant_add_candidate_outcome_column('challenger_confidence', 'decimal(8,2) DEFAULT NULL COMMENT ''挑战者方向置信度'' AFTER challenger_prediction_pct');
CALL p_quant_add_candidate_outcome_column('forward_5_trade_date', 'date DEFAULT NULL COMMENT ''第5个交易日'' AFTER challenger_confidence');
CALL p_quant_add_candidate_outcome_column('forward_5_return_pct', 'decimal(12,6) DEFAULT NULL COMMENT ''未来5交易日个股收益率百分比'' AFTER forward_5_trade_date');
CALL p_quant_add_candidate_outcome_column('forward_5_benchmark_pct', 'decimal(12,6) DEFAULT NULL COMMENT ''未来5交易日基准收益率百分比'' AFTER forward_5_return_pct');
CALL p_quant_add_candidate_outcome_column('forward_5_excess_pct', 'decimal(12,6) DEFAULT NULL COMMENT ''未来5交易日超额收益率百分比'' AFTER forward_5_benchmark_pct');
CALL p_quant_add_candidate_outcome_column('forward_5_benchmark_type', 'varchar(16) DEFAULT NULL COMMENT ''INDUSTRY/MARKET/UNAVAILABLE'' AFTER forward_5_excess_pct');
CALL p_quant_add_candidate_outcome_column('forward_10_trade_date', 'date DEFAULT NULL COMMENT ''第10个交易日'' AFTER forward_5_benchmark_type');
CALL p_quant_add_candidate_outcome_column('forward_10_return_pct', 'decimal(12,6) DEFAULT NULL COMMENT ''未来10交易日个股收益率百分比'' AFTER forward_10_trade_date');
CALL p_quant_add_candidate_outcome_column('forward_10_benchmark_pct', 'decimal(12,6) DEFAULT NULL COMMENT ''未来10交易日基准收益率百分比'' AFTER forward_10_return_pct');
CALL p_quant_add_candidate_outcome_column('forward_10_excess_pct', 'decimal(12,6) DEFAULT NULL COMMENT ''未来10交易日超额收益率百分比'' AFTER forward_10_benchmark_pct');
CALL p_quant_add_candidate_outcome_column('forward_10_benchmark_type', 'varchar(16) DEFAULT NULL COMMENT ''INDUSTRY/MARKET/UNAVAILABLE'' AFTER forward_10_excess_pct');
CALL p_quant_add_candidate_outcome_column('forward_20_trade_date', 'date DEFAULT NULL COMMENT ''第20个交易日'' AFTER forward_10_benchmark_type');
CALL p_quant_add_candidate_outcome_column('forward_20_return_pct', 'decimal(12,6) DEFAULT NULL COMMENT ''未来20交易日个股收益率百分比'' AFTER forward_20_trade_date');
CALL p_quant_add_candidate_outcome_column('forward_20_benchmark_pct', 'decimal(12,6) DEFAULT NULL COMMENT ''未来20交易日基准收益率百分比'' AFTER forward_20_return_pct');
CALL p_quant_add_candidate_outcome_column('forward_20_excess_pct', 'decimal(12,6) DEFAULT NULL COMMENT ''未来20交易日超额收益率百分比'' AFTER forward_20_benchmark_pct');
CALL p_quant_add_candidate_outcome_column('forward_20_benchmark_type', 'varchar(16) DEFAULT NULL COMMENT ''INDUSTRY/MARKET/UNAVAILABLE'' AFTER forward_20_excess_pct');
CALL p_quant_add_candidate_outcome_column('outcome_status', 'varchar(16) NOT NULL DEFAULT ''PENDING'' COMMENT ''PENDING/PARTIAL/COMPLETE'' AFTER forward_20_benchmark_type');
CALL p_quant_add_candidate_outcome_column('outcome_update_time', 'datetime DEFAULT NULL COMMENT ''最近真实结果回填时间'' AFTER outcome_status');

DROP PROCEDURE IF EXISTS p_quant_add_candidate_outcome_column;

SET @outcome_index_ddl = IF(
  EXISTS(
    SELECT 1 FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 't_quant_candidate_rank_snapshot'
      AND INDEX_NAME = 'idx_qcrs_outcome_pending'
  ),
  'SELECT 1',
  'CREATE INDEX idx_qcrs_outcome_pending ON t_quant_candidate_rank_snapshot (selected_flag,outcome_status,outcome_update_time,quote_date)'
);
PREPARE stmt FROM @outcome_index_ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @snapshot_job_class = 'net.lab1024.sa.admin.module.business.quant.decision.job.QuantCandidateDailySnapshotJob';
SET @snapshot_job_id = COALESCE(
  (SELECT job_id FROM t_smart_job WHERE BINARY job_class = BINARY @snapshot_job_class LIMIT 1),
  (SELECT COALESCE(MAX(job_id), 0) + 1 FROM t_smart_job)
);
INSERT INTO t_smart_job
(job_id,job_name,job_class,trigger_type,trigger_value,enabled_flag,param,sort,
 remark,update_name,update_time,create_time)
VALUES
(@snapshot_job_id,'量化每日正式候选快照',@snapshot_job_class,'cron','0 0 18 * * MON-FRI',1,'',11,
 '日K同步后以系统用户分别生成A股和ETF正式候选快照，作为长期前向验证口径',
 'system',NOW(),NOW())
ON DUPLICATE KEY UPDATE
job_name=VALUES(job_name),trigger_type=VALUES(trigger_type),
trigger_value=VALUES(trigger_value),enabled_flag=VALUES(enabled_flag),
param=VALUES(param),sort=VALUES(sort),remark=VALUES(remark),
update_name=VALUES(update_name),update_time=VALUES(update_time);

SET @outcome_job_class = 'net.lab1024.sa.admin.module.business.quant.decision.job.QuantCandidateOutcomeFillJob';
SET @outcome_job_id = COALESCE(
  (SELECT job_id FROM t_smart_job WHERE BINARY job_class = BINARY @outcome_job_class LIMIT 1),
  (SELECT COALESCE(MAX(job_id), 0) + 1 FROM t_smart_job)
);
INSERT INTO t_smart_job
(job_id,job_name,job_class,trigger_type,trigger_value,enabled_flag,param,sort,
 remark,update_name,update_time,create_time)
VALUES
(@outcome_job_id,'量化候选真实结果回填',@outcome_job_class,'cron','0 30 18 * * MON-FRI',1,'2000',12,
 '日K同步后回填正式候选未来5/10/20交易日个股、行业或市场基准及超额收益',
 'system',NOW(),NOW())
ON DUPLICATE KEY UPDATE
job_name=VALUES(job_name),trigger_type=VALUES(trigger_type),
trigger_value=VALUES(trigger_value),enabled_flag=VALUES(enabled_flag),
param=VALUES(param),sort=VALUES(sort),remark=VALUES(remark),
update_name=VALUES(update_name),update_time=VALUES(update_time);
