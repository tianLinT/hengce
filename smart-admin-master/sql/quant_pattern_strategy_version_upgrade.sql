-- K线形态参数版本、验证证据、发布和回滚审计。
-- MySQL 5.7 / 8.0，可重复执行；与多因子及盘中策略配置完全隔离。

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS t_quant_pattern_strategy_version (
  version_id bigint NOT NULL AUTO_INCREMENT,
  version_no int NOT NULL,
  version_name varchar(100) NOT NULL,
  status varchar(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/PUBLISHED/ARCHIVED',
  active_flag tinyint(1) NOT NULL DEFAULT 0,
  active_guard tinyint GENERATED ALWAYS AS (IF(active_flag = 1, 1, NULL)) STORED,
  base_version_id bigint DEFAULT NULL COMMENT '复制或回滚来源版本',
  config_version varchar(100) NOT NULL COMMENT '运行时不可变参数版本号',
  validated_config_version varchar(100) DEFAULT NULL COMMENT '回测实际验证的草稿参数版本',
  config_json longtext NOT NULL COMMENT '完整形态参数快照',
  change_reason varchar(500) NOT NULL,
  validation_run_id bigint DEFAULT NULL COMMENT '严格时点回测运行ID',
  validation_status varchar(40) NOT NULL DEFAULT 'UNVALIDATED',
  validation_note varchar(1000) DEFAULT NULL,
  created_by bigint NOT NULL,
  published_by bigint DEFAULT NULL,
  create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  publish_time datetime DEFAULT NULL,
  PRIMARY KEY (version_id),
  UNIQUE KEY uk_pattern_strategy_version_no (version_no),
  UNIQUE KEY uk_pattern_strategy_single_active (active_guard),
  KEY idx_pattern_strategy_status_time (status, update_time),
  KEY idx_pattern_strategy_validation (validation_status, validation_run_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
  COMMENT='K线形态参数版本及发布审计';