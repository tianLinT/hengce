-- PushPlus用户级提醒类型偏好（兼容MySQL 5.7/8.0，可重复执行）
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `t_quant_push_notification_preference` (
  `preference_id` bigint NOT NULL AUTO_INCREMENT COMMENT '偏好主键',
  `employee_id` bigint NOT NULL COMMENT '系统用户ID',
  `event_type` varchar(32) NOT NULL COMMENT 'BUY_PROBE/ADD_POSITION/REDUCE_POSITION/SELL_EXIT/STOP_LOSS/DATA_RISK/SYSTEM_RISK',
  `enabled_flag` tinyint(1) NOT NULL DEFAULT 1 COMMENT '该类提醒是否启用',
  `remark` varchar(255) DEFAULT NULL COMMENT '备注',
  `create_time` datetime NOT NULL COMMENT '创建时间',
  `update_time` datetime NOT NULL COMMENT '更新时间',
  PRIMARY KEY (`preference_id`),
  UNIQUE KEY `uk_quant_push_preference_user_type` (`employee_id`,`event_type`),
  KEY `idx_quant_push_preference_user` (`employee_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='PushPlus用户级提醒类型偏好';