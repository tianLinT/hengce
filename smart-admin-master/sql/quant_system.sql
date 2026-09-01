-- A股量化系统增量脚本
-- MySQL 8.x / smart_admin_v3

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `t_quant_security` (
  `security_id` bigint NOT NULL AUTO_INCREMENT COMMENT '标的ID',
  `symbol` varchar(32) NOT NULL COMMENT '统一标的代码，如600000.SH',
  `code` varchar(16) NOT NULL COMMENT '交易所内代码',
  `security_name` varchar(100) DEFAULT NULL COMMENT '标的名称',
  `security_type` varchar(20) NOT NULL COMMENT 'STOCK/ETF/INDEX/FUND/OTHER',
  `market` varchar(10) NOT NULL COMMENT 'SH/SZ/BJ',
  `region` varchar(10) NOT NULL DEFAULT 'CN' COMMENT '地区',
  `industry_code` varchar(64) DEFAULT NULL COMMENT '行业代码/板块代码',
  `industry_name` varchar(100) DEFAULT NULL COMMENT '所属行业',
  `concept_names` varchar(500) DEFAULT NULL COMMENT '相关概念，逗号分隔',
  `style_tag` varchar(64) DEFAULT NULL COMMENT '风格标签：MAIN_BOARD/CHINEXT/STAR/BSE/ETF/CONVERTIBLE_BOND/OTHER',
  `industry_source` varchar(64) DEFAULT NULL COMMENT '行业来源：BAOSTOCK/EASTMONEY/ZHITU/FINANCIAL/MANUAL/RULE',
  `industry_update_time` datetime DEFAULT NULL COMMENT '行业/风格归属更新时间',
  `listing_date` date DEFAULT NULL COMMENT '上市日期',
  `listed_flag` tinyint(1) NOT NULL DEFAULT 1 COMMENT '是否上市',
  `deleted_flag` tinyint(1) NOT NULL DEFAULT 0 COMMENT '删除标识',
  `full_kline_synced_flag` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否完成完整前复权日K同步',
  `full_kline_sync_time` datetime DEFAULT NULL COMMENT '完整日K同步时间',
  `full_kline_sync_count` int NOT NULL DEFAULT 0 COMMENT '最近一次完整同步请求的日K根数',
  `underlying_code` varchar(32) DEFAULT NULL COMMENT '可转债正股代码',
  `underlying_name` varchar(100) DEFAULT NULL COMMENT '可转债正股简称',
  `conversion_price` decimal(18,6) DEFAULT NULL COMMENT '可转债转股价',
  `maturity_date` date DEFAULT NULL COMMENT '可转债到期日',
  `redemption_status` varchar(100) DEFAULT NULL COMMENT '可转债强赎/赎回状态',
  `redemption_status_update_time` datetime DEFAULT NULL COMMENT '可转债强赎状态最近成功同步时间',
  `master_data_status` varchar(32) DEFAULT 'PENDING' COMMENT '主数据覆盖状态：AVAILABLE/PARTIAL/NO_COVERAGE/PENDING',
  `master_data_message` varchar(500) DEFAULT NULL COMMENT '主数据覆盖说明或异常原因',
  `master_data_update_time` datetime DEFAULT NULL COMMENT '主数据最近同步时间',
  `t0_allowed_flag` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否允许当日回转，股票固定为0，ETF按品种配置',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`security_id`),
  UNIQUE KEY `uk_quant_security_symbol` (`symbol`),
  KEY `idx_quant_security_code` (`code`),
  KEY `idx_quant_security_type_market` (`security_type`, `market`),
  KEY `idx_quant_security_industry` (`industry_name`, `security_type`, `listed_flag`, `deleted_flag`),
  KEY `idx_quant_security_style` (`style_tag`, `security_type`, `listed_flag`, `deleted_flag`),
  KEY `idx_quant_security_underlying` (`underlying_code`),
  KEY `idx_quant_security_master_status` (`master_data_status`, `security_type`, `listed_flag`, `deleted_flag`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化标的信息';

CREATE TABLE IF NOT EXISTS `t_quant_security_status_history` (
  `status_id` bigint NOT NULL AUTO_INCREMENT COMMENT '状态历史ID',
  `security_id` bigint NOT NULL COMMENT '标的ID',
  `effective_start_date` date NOT NULL COMMENT '状态生效日期',
  `effective_end_date` date DEFAULT NULL COMMENT '状态失效日期，空表示当前有效',
  `listed_flag` tinyint(1) NOT NULL DEFAULT 1 COMMENT '当期是否上市',
  `st_flag` tinyint(1) NOT NULL DEFAULT 0 COMMENT '当期是否ST/退市整理',
  `security_name` varchar(100) DEFAULT NULL COMMENT '当期证券简称',
  `status_source` varchar(32) NOT NULL COMMENT 'MASTER_SYNC/BASELINE_CURRENT/MANUAL',
  `reliable_flag` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否来自当日可靠状态源',
  `status_note` varchar(500) DEFAULT NULL COMMENT '状态说明',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`status_id`),
  UNIQUE KEY `uk_quant_security_status_start` (`security_id`, `effective_start_date`),
  KEY `idx_quant_security_status_range` (`effective_start_date`, `effective_end_date`, `listed_flag`, `st_flag`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='证券上市与ST状态有效期历史';

CREATE TABLE IF NOT EXISTS `t_quant_security_industry_history` (
  `industry_history_id` bigint NOT NULL AUTO_INCREMENT COMMENT '行业历史ID',
  `security_id` bigint NOT NULL COMMENT '标的ID',
  `effective_start_date` date NOT NULL COMMENT '行业归属生效日期',
  `effective_end_date` date DEFAULT NULL COMMENT '行业归属失效日期，空表示当前有效',
  `industry_code` varchar(64) DEFAULT NULL COMMENT '行业代码/板块代码',
  `industry_name` varchar(100) NOT NULL COMMENT '行业名称',
  `classification` varchar(100) DEFAULT NULL COMMENT '分类标准，如证监会行业/东方财富行业',
  `industry_source` varchar(32) NOT NULL COMMENT 'BAOSTOCK/EASTMONEY/ZHITU/MANUAL',
  `source_update_date` date DEFAULT NULL COMMENT '上游行业数据日期',
  `reliable_flag` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否来自通过全市场质量门槛的可靠快照',
  `industry_note` varchar(500) DEFAULT NULL COMMENT '来源或降级说明',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`industry_history_id`),
  UNIQUE KEY `uk_quant_security_industry_start` (`security_id`, `effective_start_date`),
  KEY `idx_quant_security_industry_range` (`security_id`, `effective_start_date`, `effective_end_date`, `reliable_flag`),
  KEY `idx_quant_security_industry_name` (`industry_name`, `effective_start_date`, `effective_end_date`),
  KEY `idx_quant_security_industry_current` (`effective_end_date`, `reliable_flag`, `industry_source`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='证券行业归属有效期历史';

CREATE TABLE IF NOT EXISTS `t_quant_security_sync_task` (
  `task_id` bigint NOT NULL AUTO_INCREMENT COMMENT '主数据同步任务ID',
  `task_type` varchar(32) NOT NULL DEFAULT 'INCREMENTAL' COMMENT '任务类型：FULL/INCREMENTAL',
  `task_status` varchar(32) NOT NULL DEFAULT 'RUNNING' COMMENT '任务状态：RUNNING/SUCCESS/PARTIAL_SUCCESS/FAILED',
  `total_count` int NOT NULL DEFAULT 0 COMMENT '数据源返回总数',
  `completed_count` int NOT NULL DEFAULT 0 COMMENT '已处理数量',
  `inserted_count` int NOT NULL DEFAULT 0 COMMENT '新增标的数量',
  `updated_count` int NOT NULL DEFAULT 0 COMMENT '更新标的数量',
  `skipped_count` int NOT NULL DEFAULT 0 COMMENT '字段未变化跳过数量',
  `failed_count` int NOT NULL DEFAULT 0 COMMENT '失败数量',
  `source_summary` varchar(255) DEFAULT NULL COMMENT '数据源摘要',
  `message` varchar(1000) DEFAULT NULL COMMENT '任务说明或失败摘要',
  `start_time` datetime DEFAULT NULL COMMENT '开始时间',
  `finish_time` datetime DEFAULT NULL COMMENT '结束时间',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`task_id`),
  KEY `idx_quant_security_sync_task_status` (`task_status`, `start_time`),
  KEY `idx_quant_security_sync_task_time` (`start_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化标的主数据同步任务';

CREATE TABLE IF NOT EXISTS `t_quant_security_sync_detail` (
  `detail_id` bigint NOT NULL AUTO_INCREMENT COMMENT '主数据同步明细ID',
  `task_id` bigint NOT NULL COMMENT '同步任务ID',
  `security_id` bigint DEFAULT NULL COMMENT '本地标的ID',
  `symbol` varchar(32) DEFAULT NULL COMMENT '统一代码',
  `security_name` varchar(100) DEFAULT NULL COMMENT '标的名称',
  `security_type` varchar(32) DEFAULT NULL COMMENT '标的类型',
  `market` varchar(16) DEFAULT NULL COMMENT '市场',
  `sync_action` varchar(32) NOT NULL DEFAULT 'RUNNING' COMMENT 'INSERT/UPDATE/SKIP/FAILED',
  `change_fields` varchar(500) DEFAULT NULL COMMENT '变更字段',
  `error_message` varchar(1000) DEFAULT NULL COMMENT '失败或跳过说明',
  `start_time` datetime DEFAULT NULL COMMENT '开始时间',
  `finish_time` datetime DEFAULT NULL COMMENT '完成时间',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`detail_id`),
  KEY `idx_quant_security_sync_detail_task` (`task_id`, `detail_id`),
  KEY `idx_quant_security_sync_detail_symbol` (`symbol`),
  KEY `idx_quant_security_sync_detail_action` (`sync_action`, `finish_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化标的主数据同步明细';

CREATE TABLE IF NOT EXISTS `t_quant_daily_quote` (
  `daily_quote_id` bigint NOT NULL AUTO_INCREMENT COMMENT '日K ID',
  `security_id` bigint NOT NULL COMMENT '标的ID',
  `trade_date` date NOT NULL COMMENT '交易日期',
  `adjust_type` varchar(30) NOT NULL DEFAULT 'forward' COMMENT '复权类型',
  `open_price` decimal(18,6) DEFAULT NULL,
  `high_price` decimal(18,6) DEFAULT NULL,
  `low_price` decimal(18,6) DEFAULT NULL,
  `close_price` decimal(18,6) DEFAULT NULL,
  `prev_close` decimal(18,6) DEFAULT NULL,
  `volume` bigint DEFAULT NULL COMMENT '成交量',
  `amount` decimal(24,4) DEFAULT NULL COMMENT '成交额',
  `source_timestamp` bigint DEFAULT NULL COMMENT '数据源毫秒时间戳',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`daily_quote_id`),
  UNIQUE KEY `uk_quant_daily_quote` (`security_id`, `trade_date`, `adjust_type`),
  KEY `idx_quant_daily_quote_date` (`trade_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化日K行情';

CREATE TABLE IF NOT EXISTS `t_quant_candidate_rank_snapshot` (
  `snapshot_id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '快照ID',
  `owner_id` BIGINT NOT NULL DEFAULT 0 COMMENT '用户ID，系统上下文使用0',
  `strategy_key` VARCHAR(64) NOT NULL COMMENT '策略隔离键',
  `strategy_version_id` BIGINT DEFAULT NULL COMMENT '启用策略版本ID',
  `security_type` VARCHAR(20) NOT NULL COMMENT 'STOCK/ETF/ALL',
  `quote_date` DATE NOT NULL COMMENT '收盘行情日期',
  `security_id` BIGINT NOT NULL COMMENT '标的ID',
  `industry_name` VARCHAR(100) DEFAULT NULL COMMENT '评分日行业',
  `quote_close` DECIMAL(18,6) DEFAULT NULL COMMENT '评分日收盘价',
  `raw_recommendation_score` DECIMAL(8,2) DEFAULT NULL,
  `multi_horizon_score` DECIMAL(8,2) DEFAULT NULL,
  `stable_recommendation_score` DECIMAL(8,2) DEFAULT NULL,
  `rank_no` INT DEFAULT NULL,
  `selected_flag` TINYINT(1) NOT NULL DEFAULT 0,
  `confidence_score` DECIMAL(8,2) DEFAULT NULL,
  `observation_days` INT NOT NULL DEFAULT 1,
  `stability_status` VARCHAR(32) DEFAULT NULL,
  `invalidation_note` VARCHAR(1000) DEFAULT NULL COMMENT '评分日失效原因',
  `challenger_model_version` VARCHAR(64) DEFAULT NULL COMMENT '挑战者模型版本',
  `challenger_prediction_pct` DECIMAL(12,6) DEFAULT NULL,
  `challenger_confidence` DECIMAL(8,2) DEFAULT NULL,
  `forward_5_trade_date` DATE DEFAULT NULL,
  `forward_5_return_pct` DECIMAL(12,6) DEFAULT NULL,
  `forward_5_benchmark_pct` DECIMAL(12,6) DEFAULT NULL,
  `forward_5_excess_pct` DECIMAL(12,6) DEFAULT NULL,
  `forward_5_benchmark_type` VARCHAR(16) DEFAULT NULL,
  `forward_10_trade_date` DATE DEFAULT NULL,
  `forward_10_return_pct` DECIMAL(12,6) DEFAULT NULL,
  `forward_10_benchmark_pct` DECIMAL(12,6) DEFAULT NULL,
  `forward_10_excess_pct` DECIMAL(12,6) DEFAULT NULL,
  `forward_10_benchmark_type` VARCHAR(16) DEFAULT NULL,
  `forward_20_trade_date` DATE DEFAULT NULL,
  `forward_20_return_pct` DECIMAL(12,6) DEFAULT NULL,
  `forward_20_benchmark_pct` DECIMAL(12,6) DEFAULT NULL,
  `forward_20_excess_pct` DECIMAL(12,6) DEFAULT NULL,
  `forward_20_benchmark_type` VARCHAR(16) DEFAULT NULL,
  `outcome_status` VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  `outcome_update_time` DATETIME DEFAULT NULL,
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`snapshot_id`),
  UNIQUE KEY `uk_qcrs_scope_security` (`owner_id`, `strategy_key`, `security_type`, `quote_date`, `security_id`),
  KEY `idx_qcrs_history` (`owner_id`, `strategy_key`, `security_type`, `security_id`, `quote_date`),
  KEY `idx_qcrs_date_rank` (`quote_date`, `security_type`, `rank_no`),
  KEY `idx_qcrs_outcome_pending` (`selected_flag`, `outcome_status`, `outcome_update_time`, `quote_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化候选排名稳定性快照';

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

CREATE TABLE IF NOT EXISTS `t_quant_watchlist_group` (
  `group_id` bigint NOT NULL AUTO_INCREMENT,
  `employee_id` bigint NOT NULL COMMENT '所属员工',
  `group_name` varchar(60) NOT NULL,
  `sort` int NOT NULL DEFAULT 0,
  `default_flag` tinyint(1) NOT NULL DEFAULT 0,
  `remark` varchar(255) DEFAULT NULL,
  `deleted_flag` tinyint(1) NOT NULL DEFAULT 0,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`group_id`),
  UNIQUE KEY `uk_quant_watchlist_group` (`employee_id`, `group_name`, `deleted_flag`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化自选分组';

CREATE TABLE IF NOT EXISTS `t_quant_watchlist_item` (
  `item_id` bigint NOT NULL AUTO_INCREMENT,
  `group_id` bigint NOT NULL,
  `security_id` bigint NOT NULL,
  `sort` int NOT NULL DEFAULT 0,
  `remark` varchar(255) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`item_id`),
  UNIQUE KEY `uk_quant_watchlist_item` (`group_id`, `security_id`),
  KEY `idx_quant_watchlist_security` (`security_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化自选标的';

CREATE TABLE IF NOT EXISTS `t_quant_strategy` (
  `strategy_id` bigint NOT NULL AUTO_INCREMENT,
  `employee_id` bigint NOT NULL,
  `strategy_name` varchar(100) NOT NULL,
  `strategy_code` varchar(60) NOT NULL,
  `strategy_type` varchar(30) NOT NULL DEFAULT 'CUSTOM' COMMENT 'BUILT_IN/CUSTOM',
  `rule_json` longtext NOT NULL COMMENT '策略规则JSON',
  `enabled_flag` tinyint(1) NOT NULL DEFAULT 1,
  `version` int NOT NULL DEFAULT 1,
  `remark` varchar(500) DEFAULT NULL,
  `deleted_flag` tinyint(1) NOT NULL DEFAULT 0,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`strategy_id`),
  UNIQUE KEY `uk_quant_strategy_code` (`employee_id`, `strategy_code`, `deleted_flag`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化策略';

CREATE TABLE IF NOT EXISTS `t_quant_strategy_binding` (
  `binding_id` bigint NOT NULL AUTO_INCREMENT,
  `strategy_id` bigint NOT NULL,
  `binding_type` varchar(20) NOT NULL COMMENT 'SECURITY/WATCHLIST_GROUP',
  `target_id` bigint NOT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`binding_id`),
  UNIQUE KEY `uk_quant_strategy_binding` (`strategy_id`, `binding_type`, `target_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化策略绑定';

CREATE TABLE IF NOT EXISTS `t_quant_signal` (
  `signal_id` bigint NOT NULL AUTO_INCREMENT,
  `strategy_id` bigint NOT NULL,
  `security_id` bigint NOT NULL,
  `trade_date` date NOT NULL,
  `signal_stage` varchar(20) NOT NULL COMMENT 'INTRADAY/CLOSE',
  `signal_type` varchar(30) NOT NULL COMMENT 'TREND_UP/BUY_WATCH/REDUCE/CLEAR/RISK',
  `trigger_price` decimal(18,6) DEFAULT NULL,
  `ma26` decimal(18,6) DEFAULT NULL,
  `ma60` decimal(18,6) DEFAULT NULL,
  `signal_message` varchar(500) NOT NULL,
  `source_timestamp` bigint DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`signal_id`),
  UNIQUE KEY `uk_quant_signal` (`strategy_id`, `security_id`, `trade_date`, `signal_stage`, `signal_type`),
  KEY `idx_quant_signal_date_type` (`trade_date`, `signal_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化策略信号';

CREATE TABLE IF NOT EXISTS `t_quant_sync_record` (
  `sync_record_id` bigint NOT NULL AUTO_INCREMENT,
  `sync_type` varchar(40) NOT NULL,
  `sync_status` varchar(20) NOT NULL COMMENT 'RUNNING/SUCCESS/FAILED',
  `request_count` int NOT NULL DEFAULT 0,
  `success_count` int NOT NULL DEFAULT 0,
  `fail_count` int NOT NULL DEFAULT 0,
  `message` varchar(1000) DEFAULT NULL,
  `start_time` datetime NOT NULL,
  `finish_time` datetime DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`sync_record_id`),
  KEY `idx_quant_sync_type_time` (`sync_type`, `create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化数据同步记录';

-- 菜单使用3000以上ID，避免与原项目菜单冲突。
INSERT IGNORE INTO `t_menu` (`menu_id`, `menu_name`, `menu_type`, `parent_id`, `sort`, `path`, `component`, `perms_type`, `api_perms`, `web_perms`, `icon`, `context_menu_id`, `frame_flag`, `frame_url`, `cache_flag`, `visible_flag`, `disabled_flag`, `deleted_flag`, `create_user_id`, `create_time`, `update_user_id`, `update_time`) VALUES
(3000, '量化系统', 1, 0, 2, '/quant', NULL, NULL, NULL, NULL, 'StockOutlined', NULL, 0, NULL, 0, 1, 0, 0, 1, NOW(), 1, NOW()),
(3001, '我的自选', 2, 3000, 1, '/quant/watchlist', '/business/quant/watchlist/index.vue', 1, NULL, NULL, 'StarOutlined', NULL, 0, NULL, 1, 1, 0, 0, 1, NOW(), 1, NOW()),
(3002, '标的中心', 2, 3000, 2, '/quant/security', '/business/quant/security/index.vue', 1, NULL, NULL, 'SearchOutlined', NULL, 0, NULL, 1, 1, 0, 0, 1, NOW(), 1, NOW()),
(3003, '策略中心', 2, 3000, 3, '/quant/strategy', '/business/quant/strategy/index.vue', 1, NULL, NULL, 'ExperimentOutlined', NULL, 0, NULL, 1, 1, 0, 0, 1, NOW(), 1, NOW()),
(3004, '信号中心', 2, 3000, 4, '/quant/signal', '/business/quant/signal/index.vue', 1, NULL, NULL, 'AlertOutlined', NULL, 0, NULL, 1, 1, 0, 0, 1, NOW(), 1, NOW()),
(3005, '行情分析', 2, 3000, 5, '/quant/analysis', '/business/quant/analysis/index.vue', 1, NULL, NULL, 'FundOutlined', NULL, 0, NULL, 1, 1, 0, 0, 1, NOW(), 1, NOW()),
(3010, '查询标的', 3, 3002, 1, NULL, NULL, 1, 'quant:security:query', 'quant:security:query', NULL, 3002, 0, NULL, 0, 1, 0, 0, 1, NOW(), 1, NOW()),
(3011, '同步标的', 3, 3002, 2, NULL, NULL, 1, 'quant:security:sync', 'quant:security:sync', NULL, 3002, 0, NULL, 0, 1, 0, 0, 1, NOW(), 1, NOW()),
(3012, '查询自选', 3, 3001, 1, NULL, NULL, 1, 'quant:watchlist:query', 'quant:watchlist:query', NULL, 3001, 0, NULL, 0, 1, 0, 0, 1, NOW(), 1, NOW()),
(3013, '维护自选', 3, 3001, 2, NULL, NULL, 1, 'quant:watchlist:update', 'quant:watchlist:update', NULL, 3001, 0, NULL, 0, 1, 0, 0, 1, NOW(), 1, NOW()),
(3014, '刷新行情', 3, 3001, 3, NULL, NULL, 1, 'quant:watchlist:refresh', 'quant:watchlist:refresh', NULL, 3001, 0, NULL, 0, 1, 0, 0, 1, NOW(), 1, NOW()),
(3015, '查询策略', 3, 3003, 1, NULL, NULL, 1, 'quant:strategy:query', 'quant:strategy:query', NULL, 3003, 0, NULL, 0, 1, 0, 0, 1, NOW(), 1, NOW()),
(3016, '维护策略', 3, 3003, 2, NULL, NULL, 1, 'quant:strategy:update', 'quant:strategy:update', NULL, 3003, 0, NULL, 0, 1, 0, 0, 1, NOW(), 1, NOW()),
(3017, '执行策略', 3, 3003, 3, NULL, NULL, 1, 'quant:strategy:execute', 'quant:strategy:execute', NULL, 3003, 0, NULL, 0, 1, 0, 0, 1, NOW(), 1, NOW()),
(3018, '查询信号', 3, 3004, 1, NULL, NULL, 1, 'quant:signal:query', 'quant:signal:query', NULL, 3004, 0, NULL, 0, 1, 0, 0, 1, NOW(), 1, NOW()),
(3019, '查询行情分析', 3, 3005, 1, NULL, NULL, 1, 'quant:analysis:query', 'quant:analysis:query', NULL, 3005, 0, NULL, 0, 1, 0, 0, 1, NOW(), 1, NOW());

-- 默认将量化菜单授予角色1；其他角色可在系统角色页面中配置。
INSERT INTO `t_role_menu` (`role_id`, `menu_id`, `update_time`, `create_time`)
SELECT 1, m.menu_id, NOW(), NOW()
FROM `t_menu` m
WHERE m.menu_id BETWEEN 3000 AND 3019
  AND NOT EXISTS (
    SELECT 1 FROM `t_role_menu` rm WHERE rm.role_id = 1 AND rm.menu_id = m.menu_id
  );

-- 衡策量化帮助文档。使用固定高位ID，可重复执行并与右侧帮助栏按菜单关联。
INSERT INTO `t_help_doc_catalog` (`help_doc_catalog_id`, 
ame`, `sort`, `parent_id`, `create_time`, `update_time`) VALUES
(3000, '衡策量化操作手册', 1, 0, NOW(), NOW())
ON DUPLICATE KEY UPDATE 
ame` = VALUES(
ame`), `sort` = VALUES(`sort`), `update_time` = NOW();

INSERT INTO `t_help_doc` (`help_doc_id`, `help_doc_catalog_id`, `title`, `content_text`, `content_html`, `attachment`, `sort`, `page_view_count`, `user_view_count`, `author`, `update_time`, `create_time`) VALUES
(30000, 3000, '首次使用与数据准备',
 '首次使用顺序：同步A股与ETF、建立自选分组、加入标的、同步比例前复权日K、建立策略、执行策略、查看信号。',
 '<h2>首次使用顺序</h2><ol><li>在标的中心单击“同步A股与ETF”。</li><li>在我的自选建立分组并加入股票或ETF。</li><li>打开K线，选择比例前复权并同步日K；MA60至少需要60根。</li><li>在策略中心绑定自选分组并保存策略。</li><li>执行策略后到信号中心查看盘中预警。</li></ol><p><strong>注意：</strong>系统不连接券商，不会自动下单；TickFlow API Key只能保存在后端。</p>',
 '', 1, 0, 0, '衡策量化', NOW(), NOW()),
(30001, 3000, '我的自选操作说明',
 '创建和维护自选分组，查看实时行情、MA26、MA60、趋势状态与操作提示。',
 '<h2>我的自选</h2><h3>分组与标的</h3><p>使用左侧加号新建分组；在右上角输入代码或名称，选择标的加入当前分组。普通分组可编辑或删除，删除分组不会删除标的基础资料。</p><h3>行情刷新</h3><p>系统按自选数量在10至120秒间自动刷新。免费额度为每分钟最多10次、每次最多5只，请勿连续点击刷新。</p><h3>趋势提示</h3><ul><li>趋势持有：现价同时位于MA26和MA60上方。</li><li>减仓观察：现价低于MA26但仍位于MA60上方。</li><li>高风险：现价低于MA60。</li><li>数据不足：历史前复权日K不足或行情不可用。</li></ul><p>鼠标移到趋势标签可查看已有持仓与尚未持仓的不同建议。所有提示仅用于研究，不会触发交易。</p>',
 '', 2, 0, 0, '衡策量化', NOW(), NOW()),
(30002, 3000, '标的中心与K线操作说明',
 '同步、查询A股和ETF，加入自选，查看和同步日K及均线。',
 '<h2>标的中心</h2><p>首次使用先单击“同步A股与ETF”。可按代码、名称、类型和市场查询，并从列表直接加入自选。</p><h3>K线</h3><p>单击标的右侧“K线”打开图表。数据不足时单击“同步日K”，完整同步默认拉取最近1500根。</p><table><thead><tr><th>复权方式</th><th>用途</th></tr></thead><tbody><tr><td>比例前复权</td><td>默认策略口径，适合均线分析</td></tr><tr><td>差值前复权</td><td>与使用相同口径的软件对照</td></tr><tr><td>不复权</td><td>查看原始历史成交价格</td></tr></tbody></table><p>红色K线表示上涨，绿色表示下跌；蓝线为MA26，金色线为MA60。</p>',
 '', 3, 0, 0, '衡策量化', NOW(), NOW()),
(30003, 3000, '策略中心与信号说明',
 '配置双均线周期和触发动作，执行策略并查询盘中预警。',
 '<h2>策略中心</h2><p>新建策略时填写名称、绑定自选分组，设置短均线和长均线周期，并为跌破短线、跌破长线、位于双线上方选择动作。短周期必须小于长周期。</p><h3>动作</h3><p>支持关注、趋势转强、买入观察、减仓提醒、清仓提醒和风险警告。动作只是标签，不是自动委托。</p><h3>执行</h3><p>执行会刷新分组行情，以当前价和前N-1个交易日收盘价计算均线，并生成盘中预警。停用策略、历史数据不足或行情不可用时不会生成有效信号。</p><h3>信号中心</h3><p>可按交易日、阶段和动作筛选。当前手动执行只生成盘中预警；自动收盘确认任务尚未实现。</p>',
 '', 4, 0, 0, '衡策量化', NOW(), NOW()),
(30004, 3000, '行情分析与大事件',
 '按日期和主题查看行业概念表现、代表标的行情以及相关新闻事件。',
 '<h2>行情分析</h2><ol><li>选择交易日期。</li><li>选择科技芯片、人工智能、新能源等预设主题，或输入自定义关键词。</li><li>单击“分析行情”。</li></ol><p>今日查询展示最新行业、概念和成分股快照；历史日期展示匹配板块与代表标的的日线行情。热点新闻按关键词和发布日期筛选，可打开原文。</p><p>板块行情与资讯来自东方财富公开接口，股票自选行情继续使用TickFlow。第三方接口变化或休市日期可能导致部分数据为空，页面会给出提示。</p>',
 '', 5, 0, 0, '衡策量化', NOW(), NOW()),
(30005, 3000, '常用名词解释与风险提示',
 '解释标的、ETF、日K、复权、均线、盘中预警、收盘确认和行情延迟。',
 '<h2>常用名词</h2><ul><li><strong>标的：</strong>被行情或策略分析的股票、ETF等证券。</li><li><strong>ETF：</strong>在交易所挂牌交易的基金；当前完整支持，场外基金尚未接入。</li><li><strong>日K：</strong>一个交易日的开盘、最高、最低和收盘行情。</li><li><strong>前复权：</strong>调整历史价格，使除权除息前后的序列连续。</li><li><strong>MA：</strong>最近N个价格的算术平均值。</li><li><strong>盘中预警：</strong>用实时快照计算的临时信号，会随价格变化。</li><li><strong>收盘确认：</strong>用正式收盘日K重新计算的信号。</li><li><strong>行情延迟：</strong>行情时间比当前时间早两分钟以上；休市后出现延迟通常正常。</li></ul><p><strong>风险提示：</strong>均线是滞后指标，行情和资讯可能延迟或缺失，系统结果不构成投资建议。</p>',
 '', 6, 0, 0, '衡策量化', NOW(), NOW())
ON DUPLICATE KEY UPDATE `help_doc_catalog_id` = VALUES(`help_doc_catalog_id`), `title` = VALUES(`title`), `content_text` = VALUES(`content_text`), `content_html` = VALUES(`content_html`), `sort` = VALUES(`sort`), `author` = VALUES(`author`), `update_time` = NOW();

INSERT IGNORE INTO `t_help_doc_relation` (`relation_id`, `relation_name`, `help_doc_id`, `create_time`, `update_time`) VALUES
(3000, '量化系统', 30000, NOW(), NOW()),
(3001, '我的自选', 30001, NOW(), NOW()),
(3002, '标的中心', 30002, NOW(), NOW()),
(3003, '策略中心', 30003, NOW(), NOW()),
(3004, '信号中心', 30003, NOW(), NOW()),
(3005, '行情分析', 30004, NOW(), NOW()),
(3000, '量化系统', 30005, NOW(), NOW());

