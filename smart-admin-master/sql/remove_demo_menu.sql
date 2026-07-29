-- 永久移除 SmartAdmin 框架自带的“功能Demo”菜单。
-- 本脚本可重复执行，不需要重新执行其他初始化 SQL。
-- 当前菜单结构最多为：目录 -> 菜单 -> 功能点；额外保留一层扩展兼容。

START TRANSACTION;

DELETE role_menu
FROM `t_role_menu` role_menu
INNER JOIN `t_menu` node ON node.`menu_id` = role_menu.`menu_id`
LEFT JOIN `t_menu` parent1 ON parent1.`menu_id` = node.`parent_id`
LEFT JOIN `t_menu` parent2 ON parent2.`menu_id` = parent1.`parent_id`
LEFT JOIN `t_menu` parent3 ON parent3.`menu_id` = parent2.`parent_id`
WHERE node.`menu_name` = '功能Demo'
   OR parent1.`menu_name` = '功能Demo'
   OR parent2.`menu_name` = '功能Demo'
   OR parent3.`menu_name` = '功能Demo';

DELETE node
FROM `t_menu` node
LEFT JOIN `t_menu` parent1 ON parent1.`menu_id` = node.`parent_id`
LEFT JOIN `t_menu` parent2 ON parent2.`menu_id` = parent1.`parent_id`
LEFT JOIN `t_menu` parent3 ON parent3.`menu_id` = parent2.`parent_id`
WHERE node.`menu_name` = '功能Demo'
   OR parent1.`menu_name` = '功能Demo'
   OR parent2.`menu_name` = '功能Demo'
   OR parent3.`menu_name` = '功能Demo';

COMMIT;