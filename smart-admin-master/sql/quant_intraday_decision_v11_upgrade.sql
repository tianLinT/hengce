-- 衡策量化：盘中分时决策 V1.1 结构增量脚本
-- 适用：已经执行过早期盘中决策脚本、但缺少 V1.1 字段的 MySQL 5.7 / MySQL 8.0 数据库。
-- 特性：按 information_schema 判断列和索引，可重复执行，不删除或覆盖业务数据。
-- 执行要求：先备份数据库，再由用户人工执行；首次全新安装仍先执行 quant_intraday_decision_upgrade.sql。

SET NAMES utf8mb4;

DROP PROCEDURE IF EXISTS `quant_add_column_if_missing`;
DROP PROCEDURE IF EXISTS `quant_add_index_if_missing`;

DELIMITER $$

CREATE PROCEDURE `quant_add_column_if_missing`(
    IN p_table_name VARCHAR(64),
    IN p_column_name VARCHAR(64),
    IN p_column_definition TEXT
)
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM information_schema.COLUMNS
         WHERE TABLE_SCHEMA = DATABASE()
           AND TABLE_NAME = p_table_name
           AND COLUMN_NAME = p_column_name
    ) THEN
        SET @quant_ddl = CONCAT('ALTER TABLE `', p_table_name, '` ADD COLUMN ', p_column_definition);
        PREPARE quant_stmt FROM @quant_ddl;
        EXECUTE quant_stmt;
        DEALLOCATE PREPARE quant_stmt;
    END IF;
END$$

CREATE PROCEDURE `quant_add_index_if_missing`(
    IN p_table_name VARCHAR(64),
    IN p_index_name VARCHAR(64),
    IN p_index_definition TEXT
)
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM information_schema.STATISTICS
         WHERE TABLE_SCHEMA = DATABASE()
           AND TABLE_NAME = p_table_name
           AND INDEX_NAME = p_index_name
    ) THEN
        SET @quant_ddl = CONCAT('ALTER TABLE `', p_table_name, '` ADD ', p_index_definition);
        PREPARE quant_stmt FROM @quant_ddl;
        EXECUTE quant_stmt;
        DEALLOCATE PREPARE quant_stmt;
    END IF;
END$$

DELIMITER ;

-- 一、策略配置：早盘 VWAP 稳定门槛、流动性、成交参与率、复牌预热和账户回撤。
CALL `quant_add_column_if_missing`('t_quant_intraday_strategy_config', 'vwap_enable_time',
    '`vwap_enable_time` time NOT NULL DEFAULT ''09:45:00'' COMMENT ''VWAP核心评分最早启用时间'' AFTER `max_vwap_deviation_pct`');
CALL `quant_add_column_if_missing`('t_quant_intraday_strategy_config', 'min_volume_progress_pct',
    '`min_volume_progress_pct` decimal(8,4) NOT NULL DEFAULT 5.0000 COMMENT ''累计量占昨日成交量最低比例'' AFTER `vwap_enable_time`');
CALL `quant_add_column_if_missing`('t_quant_intraday_strategy_config', 'min_avg_minute_amount',
    '`min_avg_minute_amount` decimal(24,2) NOT NULL DEFAULT 100000.00 COMMENT ''最近分钟平均成交额门槛'' AFTER `min_volume_progress_pct`');
CALL `quant_add_column_if_missing`('t_quant_intraday_strategy_config', 'max_participation_pct',
    '`max_participation_pct` decimal(8,4) NOT NULL DEFAULT 5.0000 COMMENT ''建议金额占分钟成交额上限'' AFTER `min_avg_minute_amount`');
CALL `quant_add_column_if_missing`('t_quant_intraday_strategy_config', 'resume_warmup_bars',
    '`resume_warmup_bars` int NOT NULL DEFAULT 3 COMMENT ''复牌后预热完成K数量'' AFTER `max_participation_pct`');
CALL `quant_add_column_if_missing`('t_quant_intraday_strategy_config', 'max_intraday_drawdown_pct',
    '`max_intraday_drawdown_pct` decimal(8,4) NOT NULL DEFAULT 3.0000 COMMENT ''账户日内最大回撤'' AFTER `resume_warmup_bars`');
CALL `quant_add_column_if_missing`('t_quant_intraday_strategy_config', 'created_by',
    '`created_by` bigint DEFAULT NULL COMMENT ''创建人'' AFTER `max_intraday_drawdown_pct`');
CALL `quant_add_column_if_missing`('t_quant_intraday_strategy_config', 'change_reason',
    '`change_reason` varchar(500) DEFAULT NULL COMMENT ''配置变更原因'' AFTER `created_by`');
CALL `quant_add_column_if_missing`('t_quant_intraday_strategy_config', 'evidence_replay_run_id',
    '`evidence_replay_run_id` bigint DEFAULT NULL COMMENT ''关联回放批次'' AFTER `change_reason`');

-- 二、分钟K：补齐时点、价格口径、去重哈希和换手率快照字段。
CALL `quant_add_column_if_missing`('t_quant_minute_bar', 'bar_start',
    '`bar_start` datetime DEFAULT NULL COMMENT ''K线开始时间'' AFTER `bar_time`');
CALL `quant_add_column_if_missing`('t_quant_minute_bar', 'bar_end',
    '`bar_end` datetime DEFAULT NULL COMMENT ''K线结束时间'' AFTER `bar_start`');
CALL `quant_add_column_if_missing`('t_quant_minute_bar', 'event_time',
    '`event_time` datetime DEFAULT NULL COMMENT ''数据对应市场事件时间'' AFTER `bar_end`');
CALL `quant_add_column_if_missing`('t_quant_minute_bar', 'available_time',
    '`available_time` datetime DEFAULT NULL COMMENT ''数据实际可用于决策的时间'' AFTER `event_time`');
CALL `quant_add_column_if_missing`('t_quant_minute_bar', 'ingested_at',
    '`ingested_at` datetime DEFAULT NULL COMMENT ''本系统接收时间'' AFTER `available_time`');
CALL `quant_add_column_if_missing`('t_quant_minute_bar', 'completed_at',
    '`completed_at` datetime DEFAULT NULL COMMENT ''确认成为完成K线的时间'' AFTER `ingested_at`');
CALL `quant_add_column_if_missing`('t_quant_minute_bar', 'turnover_rate',
    '`turnover_rate` decimal(12,6) DEFAULT NULL COMMENT ''分钟换手率百分数'' AFTER `amount`');
CALL `quant_add_column_if_missing`('t_quant_minute_bar', 'float_shares_snapshot',
    '`float_shares_snapshot` decimal(24,4) DEFAULT NULL COMMENT ''换手率对应流通股本快照'' AFTER `turnover_rate`');
CALL `quant_add_column_if_missing`('t_quant_minute_bar', 'price_basis',
    '`price_basis` varchar(20) NOT NULL DEFAULT ''RAW'' COMMENT ''价格口径'' AFTER `float_shares_snapshot`');
CALL `quant_add_column_if_missing`('t_quant_minute_bar', 'official_prev_close',
    '`official_prev_close` decimal(18,6) DEFAULT NULL COMMENT ''交易所调整后的官方昨收'' AFTER `price_basis`');
CALL `quant_add_column_if_missing`('t_quant_minute_bar', 'adjust_factor_snapshot_id',
    '`adjust_factor_snapshot_id` bigint DEFAULT NULL COMMENT ''时点复权快照ID'' AFTER `official_prev_close`');
CALL `quant_add_column_if_missing`('t_quant_minute_bar', 'payload_hash',
    '`payload_hash` varchar(64) DEFAULT NULL COMMENT ''标准化OHLCV内容哈希'' AFTER `adjust_factor_snapshot_id`');

SET @quant_old_safe_updates = @@SQL_SAFE_UPDATES;
SET SQL_SAFE_UPDATES = 0;
UPDATE `t_quant_minute_bar`
   SET `bar_start` = COALESCE(`bar_start`, `bar_time`),
       `bar_end` = COALESCE(`bar_end`, `bar_time`),
       `event_time` = COALESCE(`event_time`, `bar_time`),
       `available_time` = COALESCE(`available_time`, `bar_time`),
       `ingested_at` = COALESCE(`ingested_at`, `fetched_at`, `create_time`, `bar_time`)
 WHERE `bar_start` IS NULL
    OR `bar_end` IS NULL
    OR `event_time` IS NULL
    OR `available_time` IS NULL
    OR `ingested_at` IS NULL;
SET SQL_SAFE_UPDATES = @quant_old_safe_updates;

ALTER TABLE `t_quant_minute_bar`
    MODIFY COLUMN `bar_start` datetime NOT NULL COMMENT 'K线开始时间',
    MODIFY COLUMN `bar_end` datetime NOT NULL COMMENT 'K线结束时间',
    MODIFY COLUMN `event_time` datetime NOT NULL COMMENT '数据对应市场事件时间',
    MODIFY COLUMN `available_time` datetime NOT NULL COMMENT '数据实际可用于决策的时间',
    MODIFY COLUMN `ingested_at` datetime NOT NULL COMMENT '本系统接收时间';

CALL `quant_add_index_if_missing`('t_quant_minute_bar', 'idx_quant_minute_available',
    'KEY `idx_quant_minute_available` (`security_id`,`available_time`,`completed_flag`)');

-- 三、盘中决策：补齐追踪ID、三阶时序、可成交状态和价格口径。
CALL `quant_add_column_if_missing`('t_quant_intraday_decision', 'trace_id',
    '`trace_id` varchar(64) DEFAULT NULL COMMENT ''全链路追踪ID'' AFTER `config_id`');
CALL `quant_add_column_if_missing`('t_quant_intraday_decision', 'decision_source',
    '`decision_source` varchar(20) NOT NULL DEFAULT ''LIVE'' COMMENT ''LIVE或REPLAY'' AFTER `trace_id`');
CALL `quant_add_column_if_missing`('t_quant_intraday_decision', 'replay_run_id',
    '`replay_run_id` bigint DEFAULT NULL AFTER `decision_source`');
CALL `quant_add_column_if_missing`('t_quant_intraday_decision', 'signal_time',
    '`signal_time` datetime DEFAULT NULL AFTER `decision_time`');
CALL `quant_add_column_if_missing`('t_quant_intraday_decision', 'order_time',
    '`order_time` datetime DEFAULT NULL AFTER `signal_time`');
CALL `quant_add_column_if_missing`('t_quant_intraday_decision', 'fill_time',
    '`fill_time` datetime DEFAULT NULL AFTER `order_time`');
CALL `quant_add_column_if_missing`('t_quant_intraday_decision', 'raw_action',
    '`raw_action` varchar(40) DEFAULT NULL AFTER `market_status`');
CALL `quant_add_column_if_missing`('t_quant_intraday_decision', 'tradability',
    '`tradability` varchar(40) NOT NULL DEFAULT ''UNKNOWN'' AFTER `shadow_mode_flag`');
CALL `quant_add_column_if_missing`('t_quant_intraday_decision', 'executable_flag',
    '`executable_flag` tinyint NOT NULL DEFAULT 0 AFTER `tradability`');
CALL `quant_add_column_if_missing`('t_quant_intraday_decision', 'block_reason',
    '`block_reason` varchar(500) DEFAULT NULL AFTER `executable_flag`');
CALL `quant_add_column_if_missing`('t_quant_intraday_decision', 'trigger_source',
    '`trigger_source` varchar(30) DEFAULT NULL AFTER `block_reason`');
CALL `quant_add_column_if_missing`('t_quant_intraday_decision', 'previous_action',
    '`previous_action` varchar(40) DEFAULT NULL AFTER `trigger_source`');
CALL `quant_add_column_if_missing`('t_quant_intraday_decision', 'transition_reason',
    '`transition_reason` varchar(500) DEFAULT NULL AFTER `previous_action`');
CALL `quant_add_column_if_missing`('t_quant_intraday_decision', 'price_basis',
    '`price_basis` varchar(20) NOT NULL DEFAULT ''RAW'' AFTER `transition_reason`');
CALL `quant_add_column_if_missing`('t_quant_intraday_decision', 'adjust_factor_snapshot_id',
    '`adjust_factor_snapshot_id` bigint DEFAULT NULL AFTER `price_basis`');
CALL `quant_add_column_if_missing`('t_quant_intraday_decision', 'clock_skew_seconds',
    '`clock_skew_seconds` int DEFAULT NULL AFTER `adjust_factor_snapshot_id`');

SET @quant_old_safe_updates = @@SQL_SAFE_UPDATES;
SET SQL_SAFE_UPDATES = 0;
UPDATE `t_quant_intraday_decision`
   SET `trace_id` = CONCAT('LEGACY-', `decision_id`)
 WHERE `trace_id` IS NULL OR `trace_id` = '';
SET SQL_SAFE_UPDATES = @quant_old_safe_updates;

ALTER TABLE `t_quant_intraday_decision`
    MODIFY COLUMN `trace_id` varchar(64) NOT NULL COMMENT '全链路追踪ID';

CALL `quant_add_index_if_missing`('t_quant_intraday_decision', 'uk_intraday_decision_trace',
    'UNIQUE KEY `uk_intraday_decision_trace` (`trace_id`)');
CALL `quant_add_index_if_missing`('t_quant_intraday_decision', 'idx_intraday_decision_replay',
    'KEY `idx_intraday_decision_replay` (`replay_run_id`,`signal_time`)');

-- 四、V1.1 新表。不存在时创建，已存在时保留原数据。
CREATE TABLE IF NOT EXISTS `t_quant_adjust_factor_snapshot` (
  `snapshot_id` bigint NOT NULL AUTO_INCREMENT,
  `security_id` bigint NOT NULL,
  `trade_date` date NOT NULL,
  `price_basis` varchar(20) NOT NULL DEFAULT 'RAW',
  `official_prev_close` decimal(18,6) NOT NULL,
  `reference_adjusted_close` decimal(18,6) NOT NULL,
  `conversion_factor` decimal(24,12) NOT NULL COMMENT '日线指标价转换到当日原始价的因子',
  `available_time` datetime NOT NULL,
  `data_source` varchar(100) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`snapshot_id`),
  UNIQUE KEY `uk_adjust_factor_security_date` (`security_id`,`trade_date`),
  KEY `idx_adjust_factor_available` (`security_id`,`available_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='交易日时点复权换算快照';

CREATE TABLE IF NOT EXISTS `t_quant_intraday_replay_run` (
  `run_id` bigint NOT NULL AUTO_INCREMENT,
  `employee_id` bigint NOT NULL,
  `security_id` bigint NOT NULL,
  `config_id` bigint NOT NULL,
  `trade_date` date NOT NULL,
  `trace_id` varchar(64) NOT NULL,
  `price_basis_snapshot_id` bigint DEFAULT NULL,
  `run_status` varchar(30) NOT NULL,
  `bar_count` int NOT NULL DEFAULT 0,
  `buy_signal_count` int NOT NULL DEFAULT 0,
  `reduce_signal_count` int NOT NULL DEFAULT 0,
  `exit_signal_count` int NOT NULL DEFAULT 0,
  `first_buy_time` datetime DEFAULT NULL,
  `first_buy_price` decimal(18,6) DEFAULT NULL,
  `close_price` decimal(18,6) DEFAULT NULL,
  `close_return_pct` decimal(10,4) DEFAULT NULL,
  `message` varchar(1000) DEFAULT NULL,
  `start_time` datetime NOT NULL,
  `finish_time` datetime DEFAULT NULL,
  PRIMARY KEY (`run_id`),
  UNIQUE KEY `uk_intraday_replay_trace` (`trace_id`),
  KEY `idx_intraday_replay` (`employee_id`,`security_id`,`trade_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='盘中分钟顺序回放记录';

CREATE TABLE IF NOT EXISTS `t_quant_intraday_replay_decision` (
  `replay_decision_id` bigint NOT NULL AUTO_INCREMENT,
  `run_id` bigint NOT NULL,
  `trace_id` varchar(64) NOT NULL,
  `security_id` bigint NOT NULL,
  `signal_time` datetime NOT NULL,
  `order_time` datetime DEFAULT NULL,
  `fill_time` datetime DEFAULT NULL,
  `signal_bar_end` datetime NOT NULL,
  `fill_bar_start` datetime DEFAULT NULL,
  `action` varchar(40) NOT NULL,
  `tradability` varchar(40) NOT NULL DEFAULT 'UNKNOWN',
  `executable_flag` tinyint NOT NULL DEFAULT 0,
  `signal_price` decimal(18,6) DEFAULT NULL,
  `fill_price` decimal(18,6) DEFAULT NULL,
  `reason` varchar(1000) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`replay_decision_id`),
  UNIQUE KEY `uk_replay_decision_trace` (`trace_id`),
  KEY `idx_replay_decision_run` (`run_id`,`signal_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='分钟回放逐次决策与三阶时序';

DROP PROCEDURE IF EXISTS `quant_add_column_if_missing`;
DROP PROCEDURE IF EXISTS `quant_add_index_if_missing`;

-- 校验：结果应返回 9，且 missing_column_count 应为 0。
SELECT COUNT(*) AS `strategy_v11_column_count`
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME = 't_quant_intraday_strategy_config'
   AND COLUMN_NAME IN (
       'vwap_enable_time', 'min_volume_progress_pct', 'min_avg_minute_amount',
       'max_participation_pct', 'resume_warmup_bars', 'max_intraday_drawdown_pct',
       'created_by', 'change_reason', 'evidence_replay_run_id'
   );

SELECT COUNT(*) AS `missing_column_count`
  FROM (
      SELECT 't_quant_intraday_strategy_config' AS table_name, 'vwap_enable_time' AS column_name
      UNION ALL SELECT 't_quant_intraday_strategy_config', 'min_volume_progress_pct'
      UNION ALL SELECT 't_quant_intraday_strategy_config', 'min_avg_minute_amount'
      UNION ALL SELECT 't_quant_intraday_strategy_config', 'max_participation_pct'
      UNION ALL SELECT 't_quant_intraday_strategy_config', 'resume_warmup_bars'
      UNION ALL SELECT 't_quant_intraday_strategy_config', 'max_intraday_drawdown_pct'
      UNION ALL SELECT 't_quant_minute_bar', 'available_time'
      UNION ALL SELECT 't_quant_minute_bar', 'price_basis'
      UNION ALL SELECT 't_quant_intraday_decision', 'trace_id'
      UNION ALL SELECT 't_quant_intraday_decision', 'tradability'
  ) required_columns
 WHERE NOT EXISTS (
     SELECT 1
       FROM information_schema.COLUMNS actual_columns
      WHERE actual_columns.TABLE_SCHEMA = DATABASE()
        AND actual_columns.TABLE_NAME = required_columns.table_name
        AND actual_columns.COLUMN_NAME = required_columns.column_name
 );
