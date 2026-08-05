-- PushPlus多用户现有持仓信号提醒（兼容MySQL 5.7/8.0，可重复执行）
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `t_quant_pushplus_recipient_binding` (
  `binding_id` bigint NOT NULL AUTO_INCREMENT COMMENT '绑定主键',
  `employee_id` bigint NOT NULL COMMENT '系统用户ID',
  `recipient_type` varchar(16) NOT NULL COMMENT 'OWNER管理员本人/FRIEND好友',
  `friend_token` varchar(128) DEFAULT NULL COMMENT 'PushPlus好友令牌，仅后端使用',
  `friend_name` varchar(50) DEFAULT NULL COMMENT '好友备注名称',
  `enabled_flag` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否启用',
  `verified_flag` tinyint(1) NOT NULL DEFAULT 0 COMMENT '是否测试验证成功',
  `last_test_status` varchar(16) DEFAULT NULL COMMENT '最近测试状态',
  `last_test_message` varchar(500) DEFAULT NULL COMMENT '最近测试结果',
  `last_test_time` datetime DEFAULT NULL COMMENT '最近测试时间',
  `remark` varchar(500) DEFAULT NULL COMMENT '备注',
  `deleted_flag` tinyint(1) NOT NULL DEFAULT 0 COMMENT '删除标记',
  `created_by` bigint DEFAULT NULL COMMENT '创建人',
  `create_time` datetime NOT NULL COMMENT '创建时间',
  `update_time` datetime NOT NULL COMMENT '更新时间',
  PRIMARY KEY (`binding_id`),
  UNIQUE KEY `uk_quant_pushplus_binding_employee` (`employee_id`),
  KEY `idx_quant_pushplus_binding_scan` (`enabled_flag`,`verified_flag`,`deleted_flag`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='PushPlus多用户接收人绑定';

-- 默认employee_id=1为Token持有人；实际管理员ID由YAML owner-employee-id控制，服务也会自动补齐。
INSERT INTO `t_quant_pushplus_recipient_binding`
  (`employee_id`,`recipient_type`,`friend_token`,`friend_name`,`enabled_flag`,`verified_flag`,`remark`,`deleted_flag`,`created_by`,`create_time`,`update_time`)
SELECT e.`employee_id`,'OWNER',NULL,'管理员本人',1,1,'PushPlus Token持有人，不传to参数',0,e.`employee_id`,NOW(),NOW()
FROM `t_employee` e
WHERE e.`employee_id`=1 AND e.`deleted_flag`=0
  AND NOT EXISTS (SELECT 1 FROM `t_quant_pushplus_recipient_binding` b WHERE b.`employee_id`=e.`employee_id`);

CREATE TABLE IF NOT EXISTS `t_quant_push_notification` (
  `notification_id` bigint NOT NULL AUTO_INCREMENT COMMENT '通知主键',
  `recipient_binding_id` bigint DEFAULT NULL COMMENT '接收人绑定主键',
  `recipient_type` varchar(16) DEFAULT NULL COMMENT 'OWNER或FRIEND',
  `recipient_mask` varchar(100) DEFAULT NULL COMMENT '脱敏接收人标识',
  `employee_id` bigint NOT NULL COMMENT '提醒所属用户',
  `position_id` bigint DEFAULT NULL COMMENT '持仓主键',
  `security_id` bigint DEFAULT NULL COMMENT '标的主键',
  `decision_id` bigint DEFAULT NULL COMMENT '盘中决策主键',
  `event_type` varchar(32) NOT NULL COMMENT '事件类型',
  `severity` varchar(16) NOT NULL COMMENT '风险级别',
  `dedup_key` varchar(100) NOT NULL COMMENT '时间窗口去重键',
  `signal_action` varchar(32) NOT NULL COMMENT '盘中动作',
  `signal_label` varchar(100) DEFAULT NULL COMMENT '动作说明',
  `current_price` decimal(20,6) DEFAULT NULL COMMENT '决策时价格',
  `held_quantity` decimal(20,4) DEFAULT NULL COMMENT '持仓数量',
  `available_quantity` decimal(20,4) DEFAULT NULL COMMENT '可卖数量',
  `recommended_quantity` decimal(20,4) DEFAULT NULL COMMENT '建议交易数量',
  `recommended_amount` decimal(20,2) DEFAULT NULL COMMENT '建议交易金额',
  `title` varchar(255) NOT NULL COMMENT '推送标题',
  `content` mediumtext NOT NULL COMMENT '推送正文',
  `channel_profile` varchar(16) NOT NULL COMMENT 'MEMBER或FREE',
  `status` varchar(16) NOT NULL COMMENT 'PENDING/SENT/FAILED/EXPIRED',
  `attempt_count` int NOT NULL DEFAULT 0 COMMENT '发送尝试次数',
  `next_retry_time` datetime DEFAULT NULL COMMENT '下次重试时间',
  `valid_until` datetime DEFAULT NULL COMMENT '决策有效截止时间',
  `provider_code` varchar(32) DEFAULT NULL COMMENT 'PushPlus返回码',
  `provider_message` varchar(500) DEFAULT NULL COMMENT 'PushPlus返回说明',
  `sent_time` datetime DEFAULT NULL COMMENT '发送成功时间',
  `create_time` datetime NOT NULL COMMENT '创建时间',
  `update_time` datetime NOT NULL COMMENT '更新时间',
  PRIMARY KEY (`notification_id`),
  UNIQUE KEY `uk_quant_push_dedup` (`dedup_key`),
  KEY `idx_quant_push_user_time` (`employee_id`,`create_time`),
  KEY `idx_quant_push_retry` (`status`,`next_retry_time`),
  KEY `idx_quant_push_position` (`position_id`,`notification_id`),
  KEY `idx_quant_push_recipient` (`recipient_binding_id`,`notification_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='PushPlus持仓信号通知审计记录';

CREATE TABLE IF NOT EXISTS `t_quant_push_notification_silence` (
  `silence_id` bigint NOT NULL AUTO_INCREMENT COMMENT '静默记录主键',
  `employee_id` bigint NOT NULL COMMENT '系统用户ID',
  `security_id` bigint NOT NULL COMMENT '当日不再提醒的标的ID',
  `silence_date` date NOT NULL COMMENT '静默生效日期，次日自动失效',
  `source_notification_id` bigint DEFAULT NULL COMMENT '触发静默操作的通知ID',
  `security_name` varchar(100) DEFAULT NULL COMMENT '标的名称快照',
  `symbol` varchar(32) DEFAULT NULL COMMENT '标的代码快照',
  `reason` varchar(255) DEFAULT NULL COMMENT '静默原因',
  `create_time` datetime NOT NULL COMMENT '创建时间',
  `update_time` datetime NOT NULL COMMENT '更新时间',
  PRIMARY KEY (`silence_id`),
  UNIQUE KEY `uk_quant_push_silence_day` (`employee_id`,`security_id`,`silence_date`),
  KEY `idx_quant_push_silence_lookup` (`employee_id`,`silence_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='PushPlus标的单日静默记录';

-- 兼容已经执行过旧版本SQL的数据库。MySQL 5.7不支持ADD COLUMN IF NOT EXISTS，因此使用元数据判断。
SET @ddl = IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='t_quant_push_notification' AND COLUMN_NAME='recipient_binding_id')=0,
  'ALTER TABLE `t_quant_push_notification` ADD COLUMN `recipient_binding_id` bigint DEFAULT NULL COMMENT ''接收人绑定主键'' AFTER `notification_id`', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl = IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='t_quant_push_notification' AND COLUMN_NAME='recipient_type')=0,
  'ALTER TABLE `t_quant_push_notification` ADD COLUMN `recipient_type` varchar(16) DEFAULT NULL COMMENT ''OWNER或FRIEND'' AFTER `recipient_binding_id`', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl = IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='t_quant_push_notification' AND COLUMN_NAME='recipient_mask')=0,
  'ALTER TABLE `t_quant_push_notification` ADD COLUMN `recipient_mask` varchar(100) DEFAULT NULL COMMENT ''脱敏接收人标识'' AFTER `recipient_type`', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @ddl = IF((SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='t_quant_push_notification' AND INDEX_NAME='idx_quant_push_recipient')=0,
  'ALTER TABLE `t_quant_push_notification` ADD KEY `idx_quant_push_recipient` (`recipient_binding_id`,`notification_id`)', 'SELECT 1');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- PC端“消息提醒”菜单。仅默认管理员角色1获得权限，其他角色需在角色管理中显式授权。
INSERT INTO `t_menu` (`menu_id`,`menu_name`,`menu_type`,`parent_id`,`sort`,`path`,`component`,`perms_type`,`api_perms`,`web_perms`,`icon`,`context_menu_id`,`frame_flag`,`frame_url`,`cache_flag`,`visible_flag`,`disabled_flag`,`deleted_flag`,`create_user_id`,`create_time`,`update_user_id`,`update_time`) VALUES
(3050,'消息提醒',2,3000,10,'/quant/notification','/business/quant/notification/index.vue',1,NULL,NULL,'BellOutlined',NULL,0,NULL,1,1,0,0,1,NOW(),1,NOW()),
(3051,'查询消息提醒',3,3050,1,NULL,NULL,1,'quant:notification:query','quant:notification:query',NULL,3050,0,NULL,0,1,0,0,1,NOW(),1,NOW()),
(3052,'维护消息提醒',3,3050,2,NULL,NULL,1,'quant:notification:manage','quant:notification:manage',NULL,3050,0,NULL,0,1,0,0,1,NOW(),1,NOW())
ON DUPLICATE KEY UPDATE `menu_name`=VALUES(`menu_name`),`parent_id`=VALUES(`parent_id`),`sort`=VALUES(`sort`),`path`=VALUES(`path`),`component`=VALUES(`component`),`api_perms`=VALUES(`api_perms`),`web_perms`=VALUES(`web_perms`),`icon`=VALUES(`icon`),`context_menu_id`=VALUES(`context_menu_id`),`visible_flag`=VALUES(`visible_flag`),`disabled_flag`=VALUES(`disabled_flag`),`deleted_flag`=VALUES(`deleted_flag`),`update_time`=NOW();

INSERT INTO `t_role_menu` (`role_id`,`menu_id`,`update_time`,`create_time`)
SELECT 1,m.`menu_id`,NOW(),NOW() FROM `t_menu` m
WHERE m.`menu_id` IN (3050,3051,3052)
  AND NOT EXISTS (SELECT 1 FROM `t_role_menu` rm WHERE rm.`role_id`=1 AND rm.`menu_id`=m.`menu_id`);

-- 本框架的job_id不是自增字段：已有任务复用原ID，新任务使用当前最大ID+1。
SET @pushplus_job_class = 'net.lab1024.sa.admin.module.business.quant.notification.job.QuantPositionNotificationJob';
SET @pushplus_job_id = COALESCE(
  (SELECT `job_id` FROM `t_smart_job` WHERE BINARY `job_class`=BINARY @pushplus_job_class LIMIT 1),
  (SELECT COALESCE(MAX(`job_id`),0)+1 FROM `t_smart_job`)
);

INSERT INTO `t_smart_job`
  (`job_id`,`job_name`,`job_class`,`trigger_type`,`trigger_value`,`enabled_flag`,`param`,`sort`,`remark`,`update_name`,`update_time`,`create_time`)
VALUES
  (@pushplus_job_id,'PushPlus多用户持仓信号提醒',@pushplus_job_class,'cron','0 */5 9-15 * * MON-FRI',1,'',11,
   '每5分钟扫描已启用且验证成功的接收人持仓；服务内部严格过滤交易日、盘前、午休和收盘后时段',
   'system',NOW(),NOW())
ON DUPLICATE KEY UPDATE
  `job_name`=VALUES(`job_name`),`trigger_type`=VALUES(`trigger_type`),`trigger_value`=VALUES(`trigger_value`),
  `enabled_flag`=VALUES(`enabled_flag`),`param`=VALUES(`param`),`sort`=VALUES(`sort`),
  `remark`=VALUES(`remark`),`update_name`=VALUES(`update_name`),`update_time`=VALUES(`update_time`);


-- 一人一码好友二维码邀请：好友令牌明文不在邀请表重复保存。
CREATE TABLE IF NOT EXISTS `t_quant_pushplus_friend_invite` (
  `invite_id` bigint NOT NULL AUTO_INCREMENT COMMENT '邀请主键',
  `employee_id` bigint NOT NULL COMMENT '所属系统用户ID',
  `invite_code` varchar(100) NOT NULL COMMENT '256位随机一次性回调关联码',
  `qr_code_url` varchar(1000) DEFAULT NULL COMMENT 'PushPlus二维码图片地址',
  `invite_status` varchar(16) NOT NULL COMMENT 'PENDING/BOUND/EXPIRED/CANCELLED/FAILED',
  `expire_time` datetime NOT NULL COMMENT '二维码过期时间',
  `scan_count` int NOT NULL DEFAULT 1 COMMENT '最大扫码次数',
  `pushplus_friend_id` bigint DEFAULT NULL COMMENT 'PushPlus好友ID',
  `friend_name` varchar(50) DEFAULT NULL COMMENT '好友昵称',
  `friend_token_masked` varchar(32) DEFAULT NULL COMMENT '脱敏好友令牌',
  `callback_payload` mediumtext DEFAULT NULL COMMENT '已移除令牌的回调审计内容',
  `bound_binding_id` bigint DEFAULT NULL COMMENT '绑定成功后的接收关系ID',
  `failure_reason` varchar(500) DEFAULT NULL COMMENT '失败、过期或取消原因',
  `created_by` bigint DEFAULT NULL COMMENT '创建人',
  `bound_time` datetime DEFAULT NULL COMMENT '绑定完成时间',
  `create_time` datetime NOT NULL COMMENT '创建时间',
  `update_time` datetime NOT NULL COMMENT '更新时间',
  PRIMARY KEY (`invite_id`),
  UNIQUE KEY `uk_quant_pushplus_invite_code` (`invite_code`),
  KEY `idx_quant_pushplus_invite_user` (`employee_id`,`invite_status`,`invite_id`),
  KEY `idx_quant_pushplus_invite_expire` (`invite_status`,`expire_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='PushPlus一人一码好友邀请';

-- PC端普通用户自助维护自己的提醒；管理员全用户管理页仍为menu_id=3050。
INSERT INTO `t_menu` (`menu_id`,`menu_name`,`menu_type`,`parent_id`,`sort`,`path`,`component`,`perms_type`,`api_perms`,`web_perms`,`icon`,`context_menu_id`,`frame_flag`,`frame_url`,`cache_flag`,`visible_flag`,`disabled_flag`,`deleted_flag`,`create_user_id`,`create_time`,`update_user_id`,`update_time`) VALUES
(3053,'我的提醒',2,3000,9,'/quant/my-notification','/business/quant/notification/self.vue',1,NULL,NULL,'BellOutlined',NULL,0,NULL,1,1,0,0,1,NOW(),1,NOW())
ON DUPLICATE KEY UPDATE `menu_name`=VALUES(`menu_name`),`parent_id`=VALUES(`parent_id`),`sort`=VALUES(`sort`),`path`=VALUES(`path`),`component`=VALUES(`component`),`icon`=VALUES(`icon`),`visible_flag`=1,`disabled_flag`=0,`deleted_flag`=0,`update_time`=NOW();

INSERT INTO `t_role_menu` (`role_id`,`menu_id`,`update_time`,`create_time`)
SELECT 1,3053,NOW(),NOW() FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `t_role_menu` WHERE `role_id`=1 AND `menu_id`=3053);
INSERT INTO `t_role_menu` (`role_id`,`menu_id`,`update_time`,`create_time`)
SELECT 59,3053,NOW(),NOW() FROM DUAL
WHERE EXISTS (SELECT 1 FROM `t_role` WHERE `role_id`=59)
  AND NOT EXISTS (SELECT 1 FROM `t_role_menu` WHERE `role_id`=59 AND `menu_id`=3053);
INSERT INTO `t_role_menu` (`role_id`,`menu_id`,`update_time`,`create_time`)
SELECT 59,3000,NOW(),NOW() FROM DUAL
WHERE EXISTS (SELECT 1 FROM `t_role` WHERE `role_id`=59)
  AND NOT EXISTS (SELECT 1 FROM `t_role_menu` WHERE `role_id`=59 AND `menu_id`=3000);
