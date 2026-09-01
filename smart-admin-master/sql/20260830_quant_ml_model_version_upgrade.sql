-- P2 机器学习挑战者模型版本增量升级
-- 仅保存本地离线训练并人工审核后的模型制品；线上只推理，不训练。

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `t_quant_ml_model_version` (
  `model_id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '模型ID',
  `model_version` VARCHAR(64) NOT NULL COMMENT '离线训练生成的唯一模型版本',
  `schema_version` VARCHAR(64) NOT NULL COMMENT '模型制品结构版本',
  `algorithm` VARCHAR(64) NOT NULL COMMENT 'RIDGE_REGRESSION等算法标识',
  `status` VARCHAR(32) NOT NULL DEFAULT 'OBSERVING' COMMENT 'OBSERVING/RETIRED，首版不允许直接启用',
  `prediction_horizon_days` INT NOT NULL COMMENT '预测交易日周期，首版固定20',
  `feature_names_json` TEXT NOT NULL COMMENT '严格有序的特征名称',
  `model_payload_json` LONGTEXT NOT NULL COMMENT '校验后的在线推理模型载荷',
  `training_start_date` DATE NOT NULL,
  `training_end_date` DATE NOT NULL,
  `validation_start_date` DATE NOT NULL,
  `validation_end_date` DATE NOT NULL,
  `validation_summary_json` LONGTEXT NOT NULL COMMENT '样本外验证摘要',
  `feature_importance_json` LONGTEXT NOT NULL COMMENT '特征重要性',
  `calibration_json` LONGTEXT NOT NULL COMMENT '置信度校准分箱',
  `artifact_sha256` CHAR(64) NOT NULL COMMENT 'payload SHA-256校验和',
  `artifact_file_name` VARCHAR(255) DEFAULT NULL,
  `created_by` BIGINT NOT NULL COMMENT '人工导入用户ID',
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `remark` VARCHAR(500) DEFAULT NULL,
  PRIMARY KEY (`model_id`),
  UNIQUE KEY `uk_quant_ml_model_version` (`model_version`),
  KEY `idx_quant_ml_model_observing` (`status`, `create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化机器学习挑战者模型版本';
