-- K线画线快照持久化表
-- MySQL 5.7/8.0 可重复执行；用于按用户、标的、周期保存PC端K线画线结果。

CREATE TABLE IF NOT EXISTS `t_quant_kline_drawing` (
  `drawing_id` bigint NOT NULL AUTO_INCREMENT COMMENT '画线快照ID',
  `employee_id` bigint NOT NULL COMMENT '所属用户ID',
  `security_id` bigint NOT NULL COMMENT '标的ID',
  `chart_mode` varchar(20) NOT NULL COMMENT '图表模式：history/minute',
  `period` varchar(20) NOT NULL COMMENT '周期：day/week/month/1/5/15/30/60等',
  `adjust_type` varchar(20) NOT NULL COMMENT '复权方式：forward/backward/none/realtime',
  `drawing_count` int NOT NULL DEFAULT 0 COMMENT '画线数量',
  `locked_flag` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否锁定画线',
  `hidden_flag` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否隐藏画线',
  `payload_json` longtext NOT NULL COMMENT '画线快照JSON',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`drawing_id`),
  UNIQUE KEY `uk_quant_kline_drawing_context` (`employee_id`, `security_id`, `chart_mode`, `period`, `adjust_type`),
  KEY `idx_quant_kline_drawing_security` (`security_id`, `chart_mode`, `period`),
  KEY `idx_quant_kline_drawing_update` (`employee_id`, `update_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='量化K线画线快照';