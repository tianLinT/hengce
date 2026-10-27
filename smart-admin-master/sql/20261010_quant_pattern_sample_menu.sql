-- 衡策量化：行业样本验证独立菜单
-- 目的：将行业均衡形态验证从运行监控中独立出来，放到“策略决策”下与“因子配置”同级。
-- 执行后请退出登录并重新登录，或刷新菜单缓存。

SET @quant_sample_parent_id = IF(
  EXISTS (SELECT 1 FROM `t_menu` WHERE `menu_id` = 3902 AND `deleted_flag` = 0),
  3902,
  3000
);

INSERT INTO `t_menu`
(`menu_id`,`menu_name`,`menu_type`,`parent_id`,`sort`,`path`,`component`,`perms_type`,`api_perms`,`web_perms`,`icon`,`context_menu_id`,`frame_flag`,`frame_url`,`cache_flag`,`visible_flag`,`disabled_flag`,`deleted_flag`,`create_user_id`,`create_time`,`update_user_id`,`update_time`)
VALUES
(3060,'行业样本验证',2,@quant_sample_parent_id,5,'/quant/pattern-sample','/business/quant/pattern-sample/index.vue',1,NULL,NULL,'ExperimentOutlined',NULL,0,NULL,1,1,0,0,1,NOW(),1,NOW()),
(3061,'查询行业样本验证',3,3060,1,NULL,NULL,1,'quant:security:query','quant:security:query',NULL,3060,0,NULL,0,1,0,0,1,NOW(),1,NOW())
ON DUPLICATE KEY UPDATE
  `menu_name` = VALUES(`menu_name`),
  `menu_type` = VALUES(`menu_type`),
  `parent_id` = VALUES(`parent_id`),
  `sort` = VALUES(`sort`),
  `path` = VALUES(`path`),
  `component` = VALUES(`component`),
  `perms_type` = VALUES(`perms_type`),
  `api_perms` = VALUES(`api_perms`),
  `web_perms` = VALUES(`web_perms`),
  `icon` = VALUES(`icon`),
  `cache_flag` = VALUES(`cache_flag`),
  `visible_flag` = 1,
  `disabled_flag` = 0,
  `deleted_flag` = 0,
  `update_user_id` = 1,
  `update_time` = NOW();

-- 继承已有量化页面权限的角色，避免新菜单因未授权而不可见。
INSERT INTO `t_role_menu` (`role_id`, `menu_id`, `update_time`, `create_time`)
SELECT DISTINCT rm.`role_id`, 3060, NOW(), NOW()
FROM `t_role_menu` rm
WHERE rm.`menu_id` IN (3007, 3902)
  AND NOT EXISTS (SELECT 1 FROM `t_role_menu` x WHERE x.`role_id` = rm.`role_id` AND x.`menu_id` = 3060);

INSERT INTO `t_role_menu` (`role_id`, `menu_id`, `update_time`, `create_time`)
SELECT DISTINCT rm.`role_id`, 3061, NOW(), NOW()
FROM `t_role_menu` rm
WHERE rm.`menu_id` IN (3007, 3902)
  AND NOT EXISTS (SELECT 1 FROM `t_role_menu` x WHERE x.`role_id` = rm.`role_id` AND x.`menu_id` = 3061);

-- 管理员兜底授权。
INSERT INTO `t_role_menu` (`role_id`, `menu_id`, `update_time`, `create_time`)
SELECT 1, `menu_id`, NOW(), NOW()
FROM `t_menu` m
WHERE m.`menu_id` IN (3060,3061)
  AND NOT EXISTS (SELECT 1 FROM `t_role_menu` rm WHERE rm.`role_id` = 1 AND rm.`menu_id` = m.`menu_id`);
