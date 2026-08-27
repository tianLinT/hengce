-- 因子参数推荐运行记录
-- 作用：保存每次参数推荐的锚点配置、验证证据摘要、风险标签和三类推荐参数，便于后续对比推荐是否越来越稳。
-- 兼容：MySQL 5.7 / 8.0

CREATE TABLE IF NOT EXISTS `t_quant_factor_recommendation_run` (
  `run_id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '推荐运行ID',
  `employee_id` BIGINT DEFAULT NULL COMMENT '发起用户ID',
  `active_version_id` BIGINT DEFAULT NULL COMMENT '推荐时的启用策略版本ID',
  `active_version_name` VARCHAR(128) DEFAULT NULL COMMENT '推荐时的启用策略版本名称',
  `evidence_count` INT NOT NULL DEFAULT 0 COMMENT '参与推荐的最近验证批次数',
  `positive_evidence_count` INT NOT NULL DEFAULT 0 COMMENT '高分组跑赢低分组的验证批次数',
  `avg_layer_spread_pct` DECIMAL(12,4) DEFAULT NULL COMMENT '平均高低分组收益差，百分点',
  `evidence_score` DECIMAL(12,4) DEFAULT NULL COMMENT '推荐证据分',
  `evidence_summary` VARCHAR(500) DEFAULT NULL COMMENT '推荐证据摘要',
  `risk_tags_json` TEXT DEFAULT NULL COMMENT '本次推荐聚合风险标签JSON',
  `anchor_config_json` TEXT DEFAULT NULL COMMENT '推荐时锚点配置JSON',
  `recommendation_json` MEDIUMTEXT DEFAULT NULL COMMENT '三类推荐参数完整JSON',
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`run_id`),
  KEY `idx_qfrr_employee_time` (`employee_id`, `create_time`),
  KEY `idx_qfrr_active_version_time` (`active_version_id`, `create_time`),
  KEY `idx_qfrr_score_time` (`evidence_score`, `create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='量化因子参数推荐运行记录';
