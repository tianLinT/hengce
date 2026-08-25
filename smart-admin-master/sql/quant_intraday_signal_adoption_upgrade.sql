-- 衡策量化：盘中信号人工采纳记录增量脚本
-- 适用：已经具备 t_quant_intraday_decision 的环境。可重复执行，不删除或覆盖业务数据。

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `t_quant_intraday_signal_adoption` (
  `adoption_id` bigint NOT NULL AUTO_INCREMENT COMMENT '采纳记录ID',
  `employee_id` bigint NOT NULL COMMENT '用户ID',
  `decision_id` bigint NOT NULL COMMENT '盘中决策ID',
  `security_id` bigint NOT NULL COMMENT '标的ID',
  `trace_id` varchar(64) DEFAULT NULL COMMENT '决策追踪号',
  `action` varchar(40) DEFAULT NULL COMMENT '决策动作',
  `adoption_status` varchar(32) NOT NULL COMMENT 'EXECUTED已执行/WATCHED观察/IGNORED忽略/CANCELLED取消',
  `execution_side` varchar(16) NOT NULL DEFAULT 'NONE' COMMENT 'BUY/SELL/NONE',
  `execution_price` decimal(18,4) DEFAULT NULL COMMENT '人工记录成交价格',
  `execution_quantity` decimal(18,4) DEFAULT NULL COMMENT '人工记录成交数量',
  `execution_amount` decimal(18,2) DEFAULT NULL COMMENT '人工记录成交金额',
  `execution_time` datetime DEFAULT NULL COMMENT '人工执行时间',
  `follow_price` decimal(18,4) DEFAULT NULL COMMENT '后续归因价格',
  `follow_return_pct` decimal(10,4) DEFAULT NULL COMMENT '后续归因收益率百分数',
  `follow_checked_time` datetime DEFAULT NULL COMMENT '后续归因检查时间',
  `remark` varchar(500) DEFAULT NULL COMMENT '备注',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`adoption_id`),
  UNIQUE KEY `uk_intraday_adoption_employee_decision` (`employee_id`,`decision_id`),
  KEY `idx_intraday_adoption_security_time` (`employee_id`,`security_id`,`update_time`),
  KEY `idx_intraday_adoption_decision` (`decision_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='盘中信号人工采纳记录';
