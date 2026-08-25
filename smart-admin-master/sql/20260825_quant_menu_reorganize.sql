-- 衡策量化：PC 菜单规整
-- 目的：将原来集中在“投研与量化/量化系统”下的菜单拆成多个一级业务分组。
-- 说明：
-- 1. 仅调整 t_menu / t_role_menu，不修改业务数据。
-- 2. 可重复执行；权限点仍挂在原页面菜单下，避免按钮权限失效。
-- 3. 执行后需要重新登录或刷新前端菜单缓存。

-- 新增四个一级目录。使用 3900 段，避开已存在的 3000-3126 量化菜单。
INSERT INTO `t_menu`
(`menu_id`,`menu_name`,`menu_type`,`parent_id`,`sort`,`path`,`component`,`perms_type`,`api_perms`,`web_perms`,`icon`,`context_menu_id`,`frame_flag`,`frame_url`,`cache_flag`,`visible_flag`,`disabled_flag`,`deleted_flag`,`create_user_id`,`create_time`,`update_user_id`,`update_time`)
VALUES
(3900,'看盘研究',1,0,2,NULL,NULL,NULL,NULL,NULL,'LineChartOutlined',NULL,0,NULL,0,1,0,0,1,NOW(),1,NOW()),
(3901,'标的资产',1,0,3,NULL,NULL,NULL,NULL,NULL,'SearchOutlined',NULL,0,NULL,0,1,0,0,1,NOW(),1,NOW()),
(3902,'策略决策',1,0,4,NULL,NULL,NULL,NULL,NULL,'DashboardOutlined',NULL,0,NULL,0,1,0,0,1,NOW(),1,NOW()),
(3903,'验证运维',1,0,5,NULL,NULL,NULL,NULL,NULL,'SafetyCertificateOutlined',NULL,0,NULL,0,1,0,0,1,NOW(),1,NOW())
ON DUPLICATE KEY UPDATE
  `menu_name` = VALUES(`menu_name`),
  `menu_type` = VALUES(`menu_type`),
  `parent_id` = VALUES(`parent_id`),
  `sort` = VALUES(`sort`),
  `path` = VALUES(`path`),
  `component` = VALUES(`component`),
  `icon` = VALUES(`icon`),
  `visible_flag` = 1,
  `disabled_flag` = 0,
  `deleted_flag` = 0,
  `update_user_id` = 1,
  `update_time` = NOW();

-- 隐藏旧入口，防止菜单继续全部堆在一个“投研与量化/量化系统”下面。
-- 保留记录和角色授权，便于回滚，也避免旧脚本/历史帮助文档引用找不到 menu_id。
UPDATE `t_menu`
SET `menu_name` = '量化旧入口',
    `path` = NULL,
    `component` = NULL,
    `visible_flag` = 0,
    `disabled_flag` = 0,
    `deleted_flag` = 0,
    `sort` = 90,
    `update_user_id` = 1,
    `update_time` = NOW()
WHERE `menu_id` = 3000;

-- 看盘研究：保留“看盘中心/资讯研究”二级目录；行情总览挂在看盘中心。
UPDATE `t_menu`
SET `parent_id` = 3900, `sort` = 1, `visible_flag` = 1, `disabled_flag` = 0, `deleted_flag` = 0, `update_user_id` = 1, `update_time` = NOW()
WHERE `menu_id` = 3100;

UPDATE `t_menu`
SET `parent_id` = 3900, `sort` = 2, `visible_flag` = 1, `disabled_flag` = 0, `deleted_flag` = 0, `update_user_id` = 1, `update_time` = NOW()
WHERE `menu_id` = 3110;

UPDATE `t_menu`
SET `menu_name` = '行情总览',
    `parent_id` = CASE WHEN EXISTS (SELECT 1 FROM (SELECT `menu_id` FROM `t_menu` WHERE `menu_id` = 3100) AS x) THEN 3100 ELSE 3900 END,
    `sort` = 1,
    `visible_flag` = 1,
    `disabled_flag` = 0,
    `deleted_flag` = 0,
    `update_user_id` = 1,
    `update_time` = NOW()
WHERE `menu_id` = 3005;

-- 标的资产。
UPDATE `t_menu`
SET `parent_id` = 3901, `sort` = 1, `visible_flag` = 1, `disabled_flag` = 0, `deleted_flag` = 0, `update_user_id` = 1, `update_time` = NOW()
WHERE `menu_id` = 3001;

UPDATE `t_menu`
SET `parent_id` = 3901, `sort` = 2, `visible_flag` = 1, `disabled_flag` = 0, `deleted_flag` = 0, `update_user_id` = 1, `update_time` = NOW()
WHERE `menu_id` = 3002;

-- 策略决策。
UPDATE `t_menu`
SET `parent_id` = 3902, `sort` = 1, `visible_flag` = 1, `disabled_flag` = 0, `deleted_flag` = 0, `update_user_id` = 1, `update_time` = NOW()
WHERE `menu_id` = 3006;

UPDATE `t_menu`
SET `parent_id` = 3902, `sort` = 2, `visible_flag` = 1, `disabled_flag` = 0, `deleted_flag` = 0, `update_user_id` = 1, `update_time` = NOW()
WHERE `menu_id` = 3003;

UPDATE `t_menu`
SET `parent_id` = 3902, `sort` = 3, `visible_flag` = 1, `disabled_flag` = 0, `deleted_flag` = 0, `update_user_id` = 1, `update_time` = NOW()
WHERE `menu_id` = 3004;

UPDATE `t_menu`
SET `parent_id` = 3902, `sort` = 4, `visible_flag` = 1, `disabled_flag` = 0, `deleted_flag` = 0, `update_user_id` = 1, `update_time` = NOW()
WHERE `menu_id` = 3007;

-- 验证运维。
UPDATE `t_menu`
SET `parent_id` = 3903, `sort` = 1, `visible_flag` = 1, `disabled_flag` = 0, `deleted_flag` = 0, `update_user_id` = 1, `update_time` = NOW()
WHERE `menu_id` = 3009;

UPDATE `t_menu`
SET `parent_id` = 3903, `sort` = 2, `visible_flag` = 1, `disabled_flag` = 0, `deleted_flag` = 0, `update_user_id` = 1, `update_time` = NOW()
WHERE `menu_id` = 3008;

UPDATE `t_menu`
SET `parent_id` = 3903, `sort` = 3, `visible_flag` = 1, `disabled_flag` = 0, `deleted_flag` = 0, `update_user_id` = 1, `update_time` = NOW()
WHERE `menu_id` = 3053;

UPDATE `t_menu`
SET `parent_id` = 3903, `sort` = 4, `visible_flag` = 1, `disabled_flag` = 0, `deleted_flag` = 0, `update_user_id` = 1, `update_time` = NOW()
WHERE `menu_id` = 3050;

-- 兜底：如果后续新增过量化页面仍挂在 3000 下，先移动到“策略决策”，避免旧入口隐藏后菜单丢失。
UPDATE `t_menu`
SET `parent_id` = 3902,
    `sort` = COALESCE(`sort`, 99) + 20,
    `visible_flag` = 1,
    `disabled_flag` = 0,
    `deleted_flag` = 0,
    `update_user_id` = 1,
    `update_time` = NOW()
WHERE `parent_id` = 3000
  AND `menu_type` IN (1, 2)
  AND `menu_id` <> 3000;

-- 给已有量化权限的角色补上新一级目录权限。
INSERT INTO `t_role_menu` (`role_id`, `menu_id`, `update_time`, `create_time`)
SELECT DISTINCT seed.`role_id`, seed.`menu_id`, NOW(), NOW()
FROM (
  SELECT rm.`role_id`, 3900 AS `menu_id`
  FROM `t_role_menu` rm
  WHERE rm.`menu_id` IN (3005, 3100, 3101, 3102, 3103, 3104, 3110, 3111, 3112)
  UNION ALL
  SELECT rm.`role_id`, 3901 AS `menu_id`
  FROM `t_role_menu` rm
  WHERE rm.`menu_id` IN (3001, 3002)
  UNION ALL
  SELECT rm.`role_id`, 3902 AS `menu_id`
  FROM `t_role_menu` rm
  WHERE rm.`menu_id` IN (3003, 3004, 3006, 3007)
  UNION ALL
  SELECT rm.`role_id`, 3903 AS `menu_id`
  FROM `t_role_menu` rm
  WHERE rm.`menu_id` IN (3008, 3009, 3050, 3053)
) seed
WHERE NOT EXISTS (
  SELECT 1
  FROM `t_role_menu` exists_rm
  WHERE exists_rm.`role_id` = seed.`role_id`
    AND exists_rm.`menu_id` = seed.`menu_id`
);

-- 管理员兜底授权，防止个别环境管理员角色之前没有完整量化页权限。
INSERT INTO `t_role_menu` (`role_id`, `menu_id`, `update_time`, `create_time`)
SELECT 1, m.`menu_id`, NOW(), NOW()
FROM `t_menu` m
WHERE m.`menu_id` IN (3900, 3901, 3902, 3903)
  AND NOT EXISTS (
    SELECT 1
    FROM `t_role_menu` rm
    WHERE rm.`role_id` = 1
      AND rm.`menu_id` = m.`menu_id`
  );