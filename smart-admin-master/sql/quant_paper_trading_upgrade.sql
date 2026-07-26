-- 衡策量化第6阶段：模拟盘与交易台账。
-- MySQL 5.7 / 8.0，可重复执行；不连接券商，不修改历史回测表。

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `t_quant_paper_account` (
  `account_id` bigint NOT NULL AUTO_INCREMENT,
  `employee_id` bigint NOT NULL,
  `account_name` varchar(100) NOT NULL,
  `strategy_version_id` bigint DEFAULT NULL,
  `strategy_version_name` varchar(100) NOT NULL,
  `strategy_config_json` longtext NOT NULL COMMENT '开户时策略参数快照',
  `security_type` varchar(20) NOT NULL DEFAULT 'ALL',
  `candidate_limit` int NOT NULL DEFAULT 20,
  `initial_cash` decimal(20,2) NOT NULL,
  `available_cash` decimal(20,2) NOT NULL,
  `frozen_cash` decimal(20,2) NOT NULL DEFAULT 0,
  `total_equity` decimal(20,2) NOT NULL,
  `max_total_position_pct` decimal(12,4) NOT NULL,
  `max_single_position_pct` decimal(12,4) NOT NULL,
  `risk_budget_pct` decimal(12,4) NOT NULL,
  `max_positions` int NOT NULL,
  `commission_rate` decimal(12,8) NOT NULL,
  `minimum_commission` decimal(20,2) NOT NULL,
  `stamp_duty_rate` decimal(12,8) NOT NULL,
  `transfer_fee_rate` decimal(12,8) NOT NULL,
  `slippage_rate` decimal(12,8) NOT NULL,
  `account_status` varchar(20) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/PAUSED',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`account_id`),
  UNIQUE KEY `uk_quant_paper_account_employee` (`employee_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='模拟交易账户';

CREATE TABLE IF NOT EXISTS `t_quant_paper_plan` (
  `plan_id` bigint NOT NULL AUTO_INCREMENT,
  `account_id` bigint NOT NULL,
  `security_id` bigint NOT NULL,
  `symbol` varchar(32) NOT NULL,
  `security_name` varchar(100) NOT NULL,
  `signal_date` date NOT NULL,
  `side` varchar(10) NOT NULL COMMENT 'BUY/SELL',
  `score` int NOT NULL,
  `reason_json` longtext NOT NULL,
  `target_position_pct` decimal(12,4) NOT NULL,
  `stop_loss` decimal(18,6) DEFAULT NULL,
  `take_profit` decimal(18,6) DEFAULT NULL,
  `strategy_version_id` bigint DEFAULT NULL,
  `strategy_version_name` varchar(100) NOT NULL,
  `strategy_config_json` longtext NOT NULL,
  `data_cutoff_date` date NOT NULL,
  `plan_status` varchar(20) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/EXECUTED/FAILED/CANCELLED',
  `status_note` varchar(500) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`plan_id`),
  UNIQUE KEY `uk_quant_paper_plan_signal` (`account_id`,`security_id`,`signal_date`,`side`),
  KEY `idx_quant_paper_plan_account_status` (`account_id`,`plan_status`,`signal_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='模拟盘次日交易计划';

CREATE TABLE IF NOT EXISTS `t_quant_paper_order` (
  `order_id` bigint NOT NULL AUTO_INCREMENT,
  `account_id` bigint NOT NULL,
  `plan_id` bigint DEFAULT NULL,
  `security_id` bigint NOT NULL,
  `symbol` varchar(32) NOT NULL,
  `security_name` varchar(100) NOT NULL,
  `signal_date` date NOT NULL,
  `order_date` date NOT NULL,
  `side` varchar(10) NOT NULL,
  `requested_quantity` decimal(20,4) NOT NULL DEFAULT 0,
  `filled_quantity` decimal(20,4) NOT NULL DEFAULT 0,
  `order_status` varchar(20) NOT NULL COMMENT 'FILLED/PARTIAL/FAILED/CANCELLED',
  `reason` varchar(500) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`order_id`),
  KEY `idx_quant_paper_order_account_date` (`account_id`,`order_date`,`order_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='模拟盘订单';

CREATE TABLE IF NOT EXISTS `t_quant_paper_fill` (
  `fill_id` bigint NOT NULL AUTO_INCREMENT,
  `account_id` bigint NOT NULL,
  `order_id` bigint NOT NULL,
  `security_id` bigint NOT NULL,
  `symbol` varchar(32) NOT NULL,
  `security_name` varchar(100) NOT NULL,
  `trade_date` date NOT NULL,
  `side` varchar(10) NOT NULL,
  `quantity` decimal(20,4) NOT NULL,
  `fill_price` decimal(18,6) NOT NULL,
  `amount` decimal(20,2) NOT NULL,
  `fee` decimal(20,2) NOT NULL,
  `realized_profit` decimal(20,2) NOT NULL DEFAULT 0,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`fill_id`),
  KEY `idx_quant_paper_fill_account_date` (`account_id`,`trade_date`,`fill_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='模拟盘成交';

CREATE TABLE IF NOT EXISTS `t_quant_paper_ledger` (
  `ledger_id` bigint NOT NULL AUTO_INCREMENT,
  `account_id` bigint NOT NULL,
  `trade_date` date NOT NULL,
  `business_type` varchar(30) NOT NULL COMMENT 'INITIAL/BUY/SELL/FEE/DIVIDEND/ADJUSTMENT/REVERSAL',
  `reference_type` varchar(30) DEFAULT NULL,
  `reference_id` bigint DEFAULT NULL,
  `cash_change` decimal(20,2) NOT NULL,
  `cash_balance` decimal(20,2) NOT NULL,
  `note` varchar(500) NOT NULL,
  `reversal_of_ledger_id` bigint DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`ledger_id`),
  KEY `idx_quant_paper_ledger_account_date` (`account_id`,`trade_date`,`ledger_id`),
  UNIQUE KEY `uk_quant_paper_ledger_reversal` (`reversal_of_ledger_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='模拟盘不可变资金流水';

CREATE TABLE IF NOT EXISTS `t_quant_paper_lot` (
  `lot_id` bigint NOT NULL AUTO_INCREMENT,
  `account_id` bigint NOT NULL,
  `security_id` bigint NOT NULL,
  `symbol` varchar(32) NOT NULL,
  `security_name` varchar(100) NOT NULL,
  `buy_fill_id` bigint NOT NULL,
  `buy_date` date NOT NULL,
  `original_quantity` decimal(20,4) NOT NULL,
  `remaining_quantity` decimal(20,4) NOT NULL,
  `unit_cost` decimal(18,6) NOT NULL COMMENT '含买入费用的单位成本',
  `lot_status` varchar(20) NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN/CLOSED',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`lot_id`),
  KEY `idx_quant_paper_lot_account_security` (`account_id`,`security_id`,`lot_status`,`buy_date`,`lot_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='模拟盘FIFO持仓批次';

CREATE TABLE IF NOT EXISTS `t_quant_paper_nav` (
  `nav_id` bigint NOT NULL AUTO_INCREMENT,
  `account_id` bigint NOT NULL,
  `trade_date` date NOT NULL,
  `available_cash` decimal(20,2) NOT NULL,
  `frozen_cash` decimal(20,2) NOT NULL,
  `market_value` decimal(20,2) NOT NULL,
  `total_equity` decimal(20,2) NOT NULL,
  `realized_profit` decimal(20,2) NOT NULL,
  `unrealized_profit` decimal(20,2) NOT NULL,
  `position_count` int NOT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`nav_id`),
  UNIQUE KEY `uk_quant_paper_nav_account_date` (`account_id`,`trade_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='模拟盘每日净值';
