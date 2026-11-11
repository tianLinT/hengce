-- 修复“看盘研究”目录被错误注入为空白页面路由的问题。
-- 目录只负责展开层级；具体页面仍由行情总览、市场热度、资金流向等子菜单承载。

SET NAMES utf8mb4;

UPDATE `t_menu`
SET `path` = NULL,
    `component` = NULL,
    `update_user_id` = 1,
    `update_time` = NOW()
WHERE `menu_id` IN (3100, 3110)
  AND `menu_type` = 1;
