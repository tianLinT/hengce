-- 衡策量化第5阶段：滚动样本外与稳健性验证。
-- MySQL 5.7 / 8.0，可重复执行，不修改已有回测记录。

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `t_quant_rolling_backtest_run` (
  `run_id` bigint NOT NULL AUTO_INCREMENT,
  `employee_id` bigint NOT NULL,
  `strategy_version_id` bigint DEFAULT NULL,
  `strategy_version_name` varchar(100) NOT NULL,
  `strategy_config_json` longtext NOT NULL COMMENT '策略参数不可变快照',
  `pool_description` varchar(200) NOT NULL,
  `security_count` int NOT NULL,
  `benchmark_code` varchar(20) NOT NULL,
  `start_date` date NOT NULL,
  `end_date` date NOT NULL,
  `data_cutoff_date` date DEFAULT NULL,
  `training_months` int NOT NULL,
  `validation_months` int NOT NULL,
  `step_months` int NOT NULL,
  `window_count` int NOT NULL,
  `qualified_window_count` int NOT NULL,
  `average_validation_return_pct` decimal(12,4) NOT NULL,
  `average_excess_return_pct` decimal(12,4) NOT NULL,
  `average_max_drawdown_pct` decimal(12,4) NOT NULL,
  `sensitivity_risk` tinyint(1) NOT NULL DEFAULT 0,
  `conclusion` varchar(30) NOT NULL COMMENT 'UNSTABLE/NEED_MORE_DATA/READY_FOR_PAPER',
  `conclusion_label` varchar(50) NOT NULL,
  `description` varchar(500) NOT NULL,
  `survivor_bias_note` varchar(500) NOT NULL,
  `parameters_json` longtext NOT NULL COMMENT '股票池、资金、成本和窗口参数快照',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`run_id`),
  KEY `idx_quant_rolling_run_owner_time` (`employee_id`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='滚动样本外验证运行';

CREATE TABLE IF NOT EXISTS `t_quant_rolling_backtest_window` (
  `window_id` bigint NOT NULL AUTO_INCREMENT,
  `run_id` bigint NOT NULL,
  `sequence_no` int NOT NULL,
  `training_start_date` date NOT NULL,
  `training_end_date` date NOT NULL,
  `validation_start_date` date NOT NULL,
  `validation_end_date` date NOT NULL,
  `training_return_pct` decimal(12,4) NOT NULL,
  `validation_return_pct` decimal(12,4) NOT NULL,
  `benchmark_return_pct` decimal(12,4) DEFAULT NULL,
  `excess_return_pct` decimal(12,4) DEFAULT NULL,
  `max_drawdown_pct` decimal(12,4) NOT NULL,
  `sharpe_ratio` decimal(12,4) NOT NULL,
  `trade_count` int NOT NULL,
  `market_regime` varchar(30) NOT NULL,
  `market_regime_label` varchar(50) NOT NULL,
  `qualified` tinyint(1) NOT NULL,
  `qualification_notes_json` longtext NOT NULL,
  PRIMARY KEY (`window_id`),
  UNIQUE KEY `uk_quant_rolling_window_run_seq` (`run_id`,`sequence_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='滚动验证窗口结果';

CREATE TABLE IF NOT EXISTS `t_quant_rolling_backtest_sensitivity` (
  `sensitivity_id` bigint NOT NULL AUTO_INCREMENT,
  `run_id` bigint NOT NULL,
  `scenario_code` varchar(30) NOT NULL,
  `scenario_label` varchar(100) NOT NULL,
  `buy_score` int NOT NULL,
  `average_return_pct` decimal(12,4) NOT NULL,
  `average_max_drawdown_pct` decimal(12,4) NOT NULL,
  `profitable_window_count` int NOT NULL,
  `qualified_window_count` int NOT NULL,
  `sensitive_flag` tinyint(1) NOT NULL,
  `note` varchar(500) NOT NULL,
  PRIMARY KEY (`sensitivity_id`),
  UNIQUE KEY `uk_quant_rolling_sensitivity_run_scenario` (`run_id`,`scenario_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='滚动验证参数敏感性摘要';
