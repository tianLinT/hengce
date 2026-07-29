-- 衡策量化第4阶段：共享资金组合回测
-- MySQL 5.7 / 8.0，可重复执行，不修改已有回测数据。

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `t_quant_portfolio_backtest_run` (
  `run_id` bigint NOT NULL AUTO_INCREMENT COMMENT '组合回测运行ID',
  `employee_id` bigint NOT NULL COMMENT '运行用户',
  `strategy_version_id` bigint DEFAULT NULL COMMENT '策略版本ID',
  `strategy_version_name` varchar(100) NOT NULL COMMENT '策略版本名称快照',
  `pool_type` varchar(20) NOT NULL COMMENT 'MARKET/WATCHLIST',
  `security_type` varchar(20) NOT NULL COMMENT 'STOCK/ETF/ALL',
  `watchlist_group_id` bigint DEFAULT NULL COMMENT '自选分组ID',
  `pool_description` varchar(200) NOT NULL COMMENT '股票池口径快照',
  `security_count` int NOT NULL COMMENT '参与标的数',
  `benchmark_code` varchar(20) NOT NULL COMMENT '真实市场基准代码',
  `benchmark_status` varchar(20) NOT NULL COMMENT 'AVAILABLE/MISSING',
  `start_date` date NOT NULL,
  `end_date` date NOT NULL,
  `initial_capital` decimal(20,2) NOT NULL,
  `final_equity` decimal(20,2) NOT NULL,
  `final_cash` decimal(20,2) NOT NULL,
  `total_return_pct` decimal(12,4) NOT NULL,
  `annualized_return_pct` decimal(12,4) NOT NULL,
  `max_drawdown_pct` decimal(12,4) NOT NULL,
  `sharpe_ratio` decimal(12,4) NOT NULL,
  `sortino_ratio` decimal(12,4) DEFAULT NULL,
  `calmar_ratio` decimal(12,4) NOT NULL,
  `turnover_rate_pct` decimal(12,4) NOT NULL,
  `total_fee` decimal(20,2) NOT NULL,
  `fee_ratio_pct` decimal(12,4) NOT NULL DEFAULT 0,
  `profit_factor` decimal(12,4) DEFAULT NULL,
  `trade_count` int NOT NULL,
  `failed_order_count` int NOT NULL,
  `max_observed_position_count` int NOT NULL,
  `benchmark_return_pct` decimal(12,4) DEFAULT NULL,
  `excess_return_pct` decimal(12,4) DEFAULT NULL,
  `benchmark_note` varchar(255) DEFAULT NULL,
  `industry_concentration_status` varchar(255) DEFAULT NULL,
  `parameters_json` longtext NOT NULL COMMENT '运行参数快照',
  `execution_audit_note` varchar(500) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`run_id`),
  KEY `idx_quant_portfolio_run_owner_time` (`employee_id`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='组合回测运行记录';

CREATE TABLE IF NOT EXISTS `t_quant_portfolio_backtest_order` (
  `order_id` bigint NOT NULL AUTO_INCREMENT,
  `run_id` bigint NOT NULL,
  `signal_date` date DEFAULT NULL,
  `trade_date` date NOT NULL,
  `security_id` bigint NOT NULL,
  `symbol` varchar(32) NOT NULL,
  `security_name` varchar(100) NOT NULL,
  `side` varchar(10) NOT NULL COMMENT 'BUY/SELL',
  `order_status` varchar(20) NOT NULL COMMENT 'FILLED/FAILED',
  `requested_quantity` decimal(20,4) NOT NULL DEFAULT 0,
  `filled_quantity` decimal(20,4) NOT NULL DEFAULT 0,
  `fill_price` decimal(18,6) DEFAULT NULL,
  `amount` decimal(20,2) NOT NULL DEFAULT 0,
  `fee` decimal(20,2) NOT NULL DEFAULT 0,
  `score` int DEFAULT NULL,
  `reason` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`order_id`),
  KEY `idx_quant_portfolio_order_run_date` (`run_id`,`trade_date`,`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='组合回测订单与成交';

CREATE TABLE IF NOT EXISTS `t_quant_portfolio_backtest_snapshot` (
  `snapshot_id` bigint NOT NULL AUTO_INCREMENT,
  `run_id` bigint NOT NULL,
  `trade_date` date NOT NULL,
  `cash` decimal(20,2) NOT NULL,
  `market_value` decimal(20,2) NOT NULL,
  `total_equity` decimal(20,2) NOT NULL,
  `position_pct` decimal(12,4) NOT NULL,
  `position_count` int NOT NULL,
  `benchmark_equity` decimal(20,2) DEFAULT NULL,
  PRIMARY KEY (`snapshot_id`),
  UNIQUE KEY `uk_quant_portfolio_snapshot_run_date` (`run_id`,`trade_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='组合回测每日账户快照';

CREATE TABLE IF NOT EXISTS `t_quant_portfolio_backtest_holding` (
  `holding_id` bigint NOT NULL AUTO_INCREMENT,
  `run_id` bigint NOT NULL,
  `trade_date` date NOT NULL,
  `security_id` bigint NOT NULL,
  `symbol` varchar(32) NOT NULL,
  `security_name` varchar(100) NOT NULL,
  `quantity` decimal(20,4) NOT NULL,
  `average_cost` decimal(18,6) NOT NULL,
  `close_price` decimal(18,6) NOT NULL,
  `market_value` decimal(20,2) NOT NULL,
  `unrealized_profit` decimal(20,2) NOT NULL,
  `position_pct` decimal(12,4) NOT NULL,
  PRIMARY KEY (`holding_id`),
  UNIQUE KEY `uk_quant_portfolio_holding_run_date_security` (`run_id`,`trade_date`,`security_id`),
  KEY `idx_quant_portfolio_holding_run_security` (`run_id`,`security_id`,`trade_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='组合回测每日持仓快照';
