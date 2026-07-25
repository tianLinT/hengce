-- 衡策量化：主力资金流向与量化候选池帮助文档增量
-- 可重复执行；本期不新增业务表和菜单。

SET NAMES utf8mb4;

INSERT INTO `t_help_doc` (`help_doc_id`, `help_doc_catalog_id`, `title`, `content_text`, `content_html`, `attachment`, `sort`, `page_view_count`, `user_view_count`, `author`, `update_time`, `create_time`) VALUES
(30004, 3000, '行情分析、主力资金流向与大事件',
 '按日期和主题查看指数、行业概念表现、主力资金净流入净流出、代表标的和热点新闻。',
 '<h2>行情分析、资金流向与大事件</h2><h3>页面关系</h3><p>指数用于判断市场环境，主力资金流向用于识别资金偏好的行业和概念，主题板块用于缩小研究范围，代表标的用于进入个股决策，新闻用于核对事件风险。资金流向和新闻不会直接触发买入。</p><h3>主力资金流向</h3><p>页面分别列出主力净流入和净流出前列，可切换全部、行业和概念。主力净额通常按超大单与大单净额合计，并同时展示超大单、大单、中单和小单。</p><ul><li><strong>主力净流入：</strong>大额主动买入资金多于主动卖出。</li><li><strong>主力净流出：</strong>大额主动卖出资金多于主动买入。</li><li><strong>主力占比：</strong>主力净额相对板块成交额的比例。</li><li><strong>板块共振：</strong>候选股票所属板块同时位于主力净流入前列。</li></ul><p>概念板块成分相互重叠，不能把所有概念净流入直接相加理解为全市场净流入。盘中数据持续变化，收盘后用于复盘更稳定。</p><h3>操作顺序</h3><ol><li>先看主要指数方向和走势。</li><li>查看行业主力净流入与净流出。</li><li>选择主题，核对板块涨跌、资金和相关新闻。</li><li>从代表标的或量化候选池进入个股决策。</li><li>结合持仓和风控人工决定，不自动下单。</li></ol>',
 '', 5, 0, 0, '衡策量化', NOW(), NOW()),
(30006, 3000, '持仓、量化候选池、个股决策与回测',
 '维护股票和基金持仓，从本地日K扫描量化候选池，生成买卖参考，并通过历史回测验证规则。',
 '<h2>持仓、候选池与个股决策</h2><h3>模块顺序</h3><p>行情分析识别市场和资金方向；量化候选池从本地日K筛选技术面达标标的；个股决策结合是否持仓、成本和仓位生成建议；回测验证同一规则的历史表现；持仓页持续跟踪实际结果。</p><h3>量化候选池</h3><ol><li>选择A股、ETF或全部。</li><li>设置最低评分、最低20日日均成交额和显示数量。</li><li>单击“扫描候选”。</li><li>核对行情日期、扫描数量和资金板块共振。</li><li>单击“详细分析”进入个股决策。</li></ol><p>候选池只扫描数据库中已有且最近180天内至少有60根前复权日K的标的，过滤名称包含ST或退市、行情日期落后和流动性不足的标的。重点关注、参考买入和等待确认都是研究标签。</p><h3>资金共振</h3><p>候选标的若属于当前主力净流入前列板块，会显示板块名称和净流入金额。资金共振只作为附加证据，不直接提高技术评分，避免短时资金数据改变模型口径。</p><h3>风险提示</h3><p>候选池不处理全部公告、涨跌停、停牌和次日跳空；日K不足时应先同步数据。系统不连接券商，不会自动下单。</p>',
 '', 7, 0, 0, '衡策量化', NOW(), NOW())
ON DUPLICATE KEY UPDATE `help_doc_catalog_id` = VALUES(`help_doc_catalog_id`), `title` = VALUES(`title`), `content_text` = VALUES(`content_text`), `content_html` = VALUES(`content_html`), `sort` = VALUES(`sort`), `author` = VALUES(`author`), `update_time` = NOW();

INSERT INTO `t_help_doc_relation` (`relation_id`, `relation_name`, `help_doc_id`, `create_time`, `update_time`) VALUES
(3005, '行情分析', 30004, NOW(), NOW()),
(3006, '个股决策', 30006, NOW(), NOW())
ON DUPLICATE KEY UPDATE `relation_name` = VALUES(`relation_name`), `help_doc_id` = VALUES(`help_doc_id`), `update_time` = NOW();
