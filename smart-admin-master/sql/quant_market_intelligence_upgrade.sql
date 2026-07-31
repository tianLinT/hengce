-- 衡策量化：一体化看盘与资讯研究菜单
-- MySQL 8.x；可重复执行，不需要重跑 quant_system.sql。

SET NAMES utf8mb4;

UPDATE t_menu
SET menu_name = '投研与量化', update_time = NOW()
WHERE menu_id = 3000;

-- 3100号段避开现有3040-3042小资金验证权限。
INSERT INTO t_menu
(menu_id, menu_name, menu_type, parent_id, sort, path, component,
 perms_type, api_perms, web_perms, icon, context_menu_id,
 frame_flag, frame_url, cache_flag, visible_flag, disabled_flag,
 deleted_flag, create_user_id, create_time, update_user_id, update_time)
VALUES
(3100, '看盘中心', 1, 3000, 5, '/quant/market', NULL, NULL, NULL, NULL, 'LineChartOutlined', NULL, 0, NULL, 0, 1, 0, 0, 1, NOW(), 1, NOW()),
(3101, '市场热度', 2, 3100, 2, '/quant/market/heat', '/business/quant/market/heat/index.vue', 1, NULL, NULL, 'FireOutlined', NULL, 0, NULL, 1, 1, 0, 0, 1, NOW(), 1, NOW()),
(3102, '资金流向', 2, 3100, 3, '/quant/market/flow', '/business/quant/market/flow/index.vue', 1, NULL, NULL, 'StockOutlined', NULL, 0, NULL, 1, 1, 0, 0, 1, NOW(), 1, NOW()),
(3103, '盘中异动', 2, 3100, 4, '/quant/market/changes', '/business/quant/market/changes/index.vue', 1, NULL, NULL, 'ThunderboltOutlined', NULL, 0, NULL, 1, 1, 0, 0, 1, NOW(), 1, NOW()),
(3104, '涨停复盘', 2, 3100, 5, '/quant/market/limit', '/business/quant/market/limit/index.vue', 1, NULL, NULL, 'RiseOutlined', NULL, 0, NULL, 1, 1, 0, 0, 1, NOW(), 1, NOW()),
(3110, '资讯研究', 1, 3000, 6, '/quant/intelligence', NULL, NULL, NULL, NULL, 'ReadOutlined', NULL, 0, NULL, 0, 1, 0, 0, 1, NOW(), 1, NOW()),
(3111, '财经快讯', 2, 3110, 1, '/quant/intelligence/news', '/business/quant/intelligence/news/index.vue', 1, NULL, NULL, 'NotificationOutlined', NULL, 0, NULL, 1, 1, 0, 0, 1, NOW(), 1, NOW()),
(3112, '个股研究', 2, 3110, 2, '/quant/intelligence/company', '/business/quant/intelligence/company/index.vue', 1, NULL, NULL, 'FileSearchOutlined', NULL, 0, NULL, 1, 1, 0, 0, 1, NOW(), 1, NOW()),
(3121, '查询市场热度', 3, 3101, 1, NULL, NULL, 1, 'quant:insight:query', 'quant:insight:query', NULL, 3101, 0, NULL, 0, 1, 0, 0, 1, NOW(), 1, NOW()),
(3122, '查询资金流向', 3, 3102, 1, NULL, NULL, 1, 'quant:insight:query', 'quant:insight:query', NULL, 3102, 0, NULL, 0, 1, 0, 0, 1, NOW(), 1, NOW()),
(3123, '查询盘中异动', 3, 3103, 1, NULL, NULL, 1, 'quant:insight:query', 'quant:insight:query', NULL, 3103, 0, NULL, 0, 1, 0, 0, 1, NOW(), 1, NOW()),
(3124, '查询涨停复盘', 3, 3104, 1, NULL, NULL, 1, 'quant:insight:query', 'quant:insight:query', NULL, 3104, 0, NULL, 0, 1, 0, 0, 1, NOW(), 1, NOW()),
(3125, '查询财经快讯', 3, 3111, 1, NULL, NULL, 1, 'quant:insight:query', 'quant:insight:query', NULL, 3111, 0, NULL, 0, 1, 0, 0, 1, NOW(), 1, NOW()),
(3126, '查询个股研究', 3, 3112, 1, NULL, NULL, 1, 'quant:insight:query', 'quant:insight:query', NULL, 3112, 0, NULL, 0, 1, 0, 0, 1, NOW(), 1, NOW())
ON DUPLICATE KEY UPDATE
 menu_name = VALUES(menu_name), menu_type = VALUES(menu_type),
 parent_id = VALUES(parent_id), sort = VALUES(sort),
 path = VALUES(path), component = VALUES(component),
 api_perms = VALUES(api_perms), web_perms = VALUES(web_perms),
 icon = VALUES(icon), context_menu_id = VALUES(context_menu_id),
 visible_flag = 1, disabled_flag = 0, deleted_flag = 0,
 update_user_id = 1, update_time = NOW();

UPDATE t_menu
SET menu_name = '行情总览', parent_id = 3100, sort = 1,
    update_user_id = 1, update_time = NOW()
WHERE menu_id = 3005;

INSERT INTO t_role_menu (role_id, menu_id, update_time, create_time)
SELECT 1, m.menu_id, NOW(), NOW()
FROM t_menu m
WHERE m.menu_id IN (3100,3101,3102,3103,3104,3110,3111,3112,3121,3122,3123,3124,3125,3126)
  AND NOT EXISTS (
    SELECT 1 FROM t_role_menu rm
    WHERE rm.role_id = 1 AND rm.menu_id = m.menu_id
  );

INSERT INTO t_help_doc
(help_doc_id, help_doc_catalog_id, title, content_text, content_html,
 attachment, sort, page_view_count, user_view_count, author,
 update_time, create_time)
VALUES
(30007, 3000, '实时看盘中心操作说明',
 '说明市场热度、资金流向、盘中异动和涨停复盘的用途、关系和风险。',
 '<h2>实时看盘中心</h2><p>看盘中心用于观察市场状态，不直接修改量化评分。</p><h3>推荐顺序</h3><ol><li>行情总览：先确认指数、板块和市场环境。</li><li>市场热度：观察人气榜、热搜和上涨下跌家数。</li><li>资金流向：查看行业、概念和个股资金方向。</li><li>盘中异动：跟踪大笔买卖、快速涨跌和板块异动。</li><li>涨停复盘：收盘后分析连板、封板、炸板和跌停股池。</li></ol><h3>名词</h3><ul><li><strong>净额：</strong>流入资金减去流出资金。</li><li><strong>异动：</strong>行情在短时间出现显著价格或成交变化。</li><li><strong>炸板：</strong>触及涨停后重新打开。</li><li><strong>连板数：</strong>连续涨停的交易日数量。</li></ul><p><strong>注意：</strong>公开数据可能延迟或临时中断；热度、资金和涨停都不是自动买入信号。</p>',
 '', 8, 0, 0, '衡策量化', NOW(), NOW()),
(30008, 3000, '资讯与个股研究操作说明',
 '说明财经快讯、主题资讯、公司资料、财务指标、盈利预测、研报和公告。',
 '<h2>资讯研究</h2><h3>财经快讯</h3><p>可切换聚合、东方财富、财联社、新浪、富途和同花顺。选择日期并输入行业或主题词筛选；相同标题会自动去重。</p><h3>个股研究</h3><ol><li>输入股票代码或名称选择标的。</li><li>基本资料查看公司与上市信息。</li><li>财务指标查看最近报告期的收入、利润、ROE和现金流等。</li><li>盈利预测和机构研报用于理解市场预期。</li><li>公司公告用于核对正式披露。</li></ol><p><strong>注意：</strong>预测和研报属于第三方观点，不等于公司承诺；新闻和公告应打开原文核对。</p>',
 '', 9, 0, 0, '衡策量化', NOW(), NOW())
ON DUPLICATE KEY UPDATE
 title = VALUES(title), content_text = VALUES(content_text),
 content_html = VALUES(content_html), sort = VALUES(sort),
 author = VALUES(author), update_time = NOW();

INSERT INTO t_help_doc_relation
(relation_id, relation_name, help_doc_id, create_time, update_time)
VALUES
(3100, '看盘中心', 30007, NOW(), NOW()),
(3101, '市场热度', 30007, NOW(), NOW()),
(3102, '资金流向', 30007, NOW(), NOW()),
(3103, '盘中异动', 30007, NOW(), NOW()),
(3104, '涨停复盘', 30007, NOW(), NOW()),
(3110, '资讯研究', 30008, NOW(), NOW()),
(3111, '财经快讯', 30008, NOW(), NOW()),
(3112, '个股研究', 30008, NOW(), NOW())
ON DUPLICATE KEY UPDATE
 relation_name = VALUES(relation_name), help_doc_id = VALUES(help_doc_id),
 update_time = NOW();
