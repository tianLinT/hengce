-- 移动端/小程序注册审核与微信登录升级脚本（MySQL 5.7，可重复执行）

CREATE TABLE IF NOT EXISTS `t_user_registration` (
  `registration_id` bigint NOT NULL AUTO_INCREMENT COMMENT '注册申请主键',
  `application_no` varchar(40) NOT NULL COMMENT '申请编号',
  `source_type` varchar(20) NOT NULL COMMENT '来源：H5/WEIXIN_MP',
  `login_name` varchar(30) NOT NULL COMMENT '申请登录账号',
  `login_pwd` varchar(50) NOT NULL COMMENT '现有密码规则生成的摘要',
  `actual_name` varchar(30) NOT NULL COMMENT '姓名',
  `phone` varchar(15) NOT NULL COMMENT '手机号',
  `email` varchar(100) DEFAULT NULL COMMENT '邮箱',
  `status` varchar(20) NOT NULL COMMENT 'PENDING/APPROVED/REJECTED/CANCELLED',
  `pending_login_name` varchar(30) GENERATED ALWAYS AS (IF(`status`='PENDING',`login_name`,NULL)) STORED COMMENT '并发防重',
  `pending_phone` varchar(15) GENERATED ALWAYS AS (IF(`status`='PENDING',`phone`,NULL)) STORED COMMENT '并发防重',
  `employee_id` bigint DEFAULT NULL COMMENT '审核通过后的员工ID',
  `weixin_app_id` varchar(40) DEFAULT NULL COMMENT '微信小程序AppID',
  `weixin_open_id` varchar(64) DEFAULT NULL COMMENT '微信OpenID，仅后端使用',
  `weixin_union_id` varchar(64) DEFAULT NULL COMMENT '微信UnionID',
  `review_user_id` bigint DEFAULT NULL COMMENT '审核人ID',
  `review_time` datetime DEFAULT NULL COMMENT '审核时间',
  `review_reason` varchar(500) DEFAULT NULL COMMENT '审核说明或驳回原因',
  `create_ip` varchar(64) DEFAULT NULL COMMENT '申请IP',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`registration_id`),
  UNIQUE KEY `uk_registration_application_no` (`application_no`),
  UNIQUE KEY `uk_registration_pending_login` (`pending_login_name`),
  UNIQUE KEY `uk_registration_pending_phone` (`pending_phone`),
  KEY `idx_registration_status_time` (`status`,`create_time`),
  KEY `idx_registration_login_name` (`login_name`),
  KEY `idx_registration_phone` (`phone`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户注册申请';

CREATE TABLE IF NOT EXISTS `t_employee_weixin_binding` (
  `binding_id` bigint NOT NULL AUTO_INCREMENT COMMENT '绑定主键',
  `employee_id` bigint NOT NULL COMMENT '员工ID',
  `app_id` varchar(40) NOT NULL COMMENT '微信小程序AppID',
  `open_id` varchar(64) NOT NULL COMMENT '微信OpenID',
  `union_id` varchar(64) DEFAULT NULL COMMENT '微信UnionID',
  `binding_status` varchar(20) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/DISABLED/UNBOUND',
  `bind_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `last_login_time` datetime DEFAULT NULL,
  `last_login_ip` varchar(64) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`binding_id`),
  UNIQUE KEY `uk_weixin_app_openid` (`app_id`,`open_id`),
  UNIQUE KEY `uk_weixin_employee_app` (`employee_id`,`app_id`),
  KEY `idx_weixin_employee` (`employee_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='员工微信小程序绑定';

CREATE TABLE IF NOT EXISTS `t_user_registration_audit` (
  `audit_id` bigint NOT NULL AUTO_INCREMENT,
  `registration_id` bigint NOT NULL,
  `operation_type` varchar(30) NOT NULL COMMENT 'SUBMIT/RESUBMIT/APPROVE/REJECT',
  `operator_user_id` bigint DEFAULT NULL COMMENT '操作人；公开提交为空',
  `before_status` varchar(20) DEFAULT NULL,
  `after_status` varchar(20) NOT NULL,
  `operation_reason` varchar(500) DEFAULT NULL,
  `operation_ip` varchar(64) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`audit_id`),
  KEY `idx_registration_audit` (`registration_id`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='注册申请审核轨迹';

-- 注册审核页面挂到“组织架构”下。固定ID避免重复执行产生重复菜单。
INSERT INTO `t_menu` (`menu_id`,`menu_name`,`menu_type`,`parent_id`,`sort`,`path`,`component`,`perms_type`,`api_perms`,`web_perms`,`icon`,`context_menu_id`,`frame_flag`,`frame_url`,`cache_flag`,`visible_flag`,`disabled_flag`,`deleted_flag`,`create_user_id`,`create_time`,`update_user_id`,`update_time`)
VALUES (3090,'注册审核',2,45,5,'/organization/registration','/system/registration/index.vue',NULL,NULL,NULL,'UserAddOutlined',NULL,0,NULL,0,1,0,0,1,NOW(),1,NOW())
ON DUPLICATE KEY UPDATE `menu_name`=VALUES(`menu_name`),`parent_id`=VALUES(`parent_id`),`path`=VALUES(`path`),`component`=VALUES(`component`),`deleted_flag`=0;

INSERT INTO `t_menu` (`menu_id`,`menu_name`,`menu_type`,`parent_id`,`sort`,`perms_type`,`api_perms`,`web_perms`,`context_menu_id`,`frame_flag`,`cache_flag`,`visible_flag`,`disabled_flag`,`deleted_flag`,`create_user_id`,`create_time`,`update_user_id`,`update_time`)
VALUES
 (3091,'查询注册申请',3,3090,1,1,'system:registration:query','system:registration:query',3090,0,0,1,0,0,1,NOW(),1,NOW()),
 (3092,'审核注册申请',3,3090,2,1,'system:registration:review','system:registration:review',3090,0,0,1,0,0,1,NOW(),1,NOW())
ON DUPLICATE KEY UPDATE `api_perms`=VALUES(`api_perms`),`web_perms`=VALUES(`web_perms`),`deleted_flag`=0;

-- 管理员角色拥有注册审核菜单；普通量化用户不授予系统审核权限。
INSERT INTO `t_role_menu` (`role_id`,`menu_id`,`update_time`,`create_time`)
SELECT 1,3090,NOW(),NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM `t_role_menu` WHERE `role_id`=1 AND `menu_id`=3090);
INSERT INTO `t_role_menu` (`role_id`,`menu_id`,`update_time`,`create_time`)
SELECT 1,3091,NOW(),NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM `t_role_menu` WHERE `role_id`=1 AND `menu_id`=3091);
INSERT INTO `t_role_menu` (`role_id`,`menu_id`,`update_time`,`create_time`)
SELECT 1,3092,NOW(),NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM `t_role_menu` WHERE `role_id`=1 AND `menu_id`=3092);

