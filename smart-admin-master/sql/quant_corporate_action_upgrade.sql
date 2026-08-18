-- 衡策量化：企业行为事件表（现金分红、送股、转增、配股、拆并股）。
-- MySQL 5.7 / 8.0，可重复执行；仅建表和索引，不改历史回测结果。

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `t_quant_corporate_action` (
  `action_id` bigint NOT NULL AUTO_INCREMENT COMMENT '企业行为主键',
  `security_id` bigint NOT NULL COMMENT '证券主键',
  `symbol` varchar(32) NOT NULL COMMENT '证券代码快照',
  `security_name` varchar(100) DEFAULT NULL COMMENT '证券名称快照',
  `ex_date` date NOT NULL COMMENT '除权除息日',
  `record_date` date DEFAULT NULL COMMENT '股权登记日',
  `payment_date` date DEFAULT NULL COMMENT '现金到账或新增股份上市日',
  `action_type` varchar(20) NOT NULL COMMENT 'DIVIDEND/BONUS/TRANSFER/RIGHTS/SPLIT/MERGED/MIXED',
  `cash_dividend_per_share` decimal(18,8) NOT NULL DEFAULT 0 COMMENT '每股现金分红，元/股',
  `bonus_share_ratio` decimal(18,8) NOT NULL DEFAULT 0 COMMENT '送股比例，10送2记0.2',
  `transfer_share_ratio` decimal(18,8) NOT NULL DEFAULT 0 COMMENT '转增比例，10转3记0.3',
  `rights_issue_ratio` decimal(18,8) NOT NULL DEFAULT 0 COMMENT '配股比例，10配3记0.3',
  `rights_issue_price` decimal(18,6) DEFAULT NULL COMMENT '配股价格',
  `split_ratio` decimal(18,8) NOT NULL DEFAULT 1 COMMENT '拆并股比例，拆股>1，合股<1',
  `disclosure_date` date DEFAULT NULL COMMENT '披露日，用于PIT校验',
  `data_source` varchar(30) NOT NULL DEFAULT 'MANUAL' COMMENT 'AKSHARE/MANUAL/TUSHARE等',
  `raw_text` varchar(1000) DEFAULT NULL COMMENT '原始事件说明',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`action_id`),
  UNIQUE KEY `uk_quant_corp_action` (`security_id`,`ex_date`,`action_type`,`data_source`),
  KEY `idx_quant_corp_action_ex_date` (`ex_date`),
  KEY `idx_quant_corp_action_symbol` (`symbol`,`ex_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化企业行为事件';
DROP PROCEDURE IF EXISTS `sp_quant_corporate_action_result_upgrade`;
DELIMITER $$
CREATE PROCEDURE `sp_quant_corporate_action_result_upgrade`()
BEGIN
  IF EXISTS (
    SELECT 1 FROM information_schema.TABLES
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_quant_portfolio_backtest_run'
  ) THEN
    IF NOT EXISTS (
      SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_quant_portfolio_backtest_run'
        AND COLUMN_NAME = 'adjust_type'
    ) THEN
      ALTER TABLE `t_quant_portfolio_backtest_run`
        ADD COLUMN `adjust_type` varchar(32) NOT NULL DEFAULT 'forward'
        COMMENT '回测价格复权口径：forward/forward_additive/none' AFTER `security_count`;
    END IF;

    IF NOT EXISTS (
      SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_quant_portfolio_backtest_run'
        AND COLUMN_NAME = 'corporate_action_count'
    ) THEN
      ALTER TABLE `t_quant_portfolio_backtest_run`
        ADD COLUMN `corporate_action_count` int NOT NULL DEFAULT 0
        COMMENT '回测区间触发的企业行为事件数量' AFTER `adjust_type`;
    END IF;

    IF NOT EXISTS (
      SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_quant_portfolio_backtest_run'
        AND COLUMN_NAME = 'corporate_action_cash_amount'
    ) THEN
      ALTER TABLE `t_quant_portfolio_backtest_run`
        ADD COLUMN `corporate_action_cash_amount` decimal(18,2) NOT NULL DEFAULT 0
        COMMENT '企业行为现金变化金额，现金分红为正、配股支出为负' AFTER `corporate_action_count`;
    END IF;

    IF NOT EXISTS (
      SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_quant_portfolio_backtest_run'
        AND COLUMN_NAME = 'corporate_action_share_delta'
    ) THEN
      ALTER TABLE `t_quant_portfolio_backtest_run`
        ADD COLUMN `corporate_action_share_delta` decimal(18,2) NOT NULL DEFAULT 0
        COMMENT '企业行为股数变化' AFTER `corporate_action_cash_amount`;
    END IF;

    IF NOT EXISTS (
      SELECT 1 FROM information_schema.COLUMNS
      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_quant_portfolio_backtest_run'
        AND COLUMN_NAME = 'corporate_action_note'
    ) THEN
      ALTER TABLE `t_quant_portfolio_backtest_run`
        ADD COLUMN `corporate_action_note` varchar(500) DEFAULT NULL
        COMMENT '企业行为处理摘要' AFTER `corporate_action_share_delta`;
    END IF;
  END IF;
END$$
DELIMITER ;

CALL `sp_quant_corporate_action_result_upgrade`();
DROP PROCEDURE IF EXISTS `sp_quant_corporate_action_result_upgrade`;