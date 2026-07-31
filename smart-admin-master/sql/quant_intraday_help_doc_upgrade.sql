-- 衡策量化：将盘中分时决策操作和名词同步到原帮助文档。
-- 适用：MySQL 5.7 / MySQL 8.0，可重复执行。
-- 只更新帮助文档 30005、30006，不删除目录、关联关系或阅读记录。

SET NAMES utf8mb4;

INSERT INTO `t_help_doc`
(`help_doc_id`, `help_doc_catalog_id`, `title`, `content_text`, `content_html`,
 `attachment`, `sort`, `page_view_count`, `user_view_count`, `author`, `update_time`, `create_time`)
VALUES
(30005, 3000, '常用名词解释、盘中状态与风险提示',
 '解释日K、复权、日线评分、盘中评分、VWAP、EMA、量比、连续确认、冷却期、影子模式、可成交性、T+1和分钟顺序回放。',
 '<h2>基础名词</h2>
  <ul>
    <li><strong>标的：</strong>被行情或策略分析的股票、ETF等证券。</li>
    <li><strong>ETF：</strong>在交易所挂牌交易的基金；当前主要支持场内ETF，场外基金需要独立净值数据源。</li>
    <li><strong>日K：</strong>一个交易日的开盘、最高、最低、收盘、成交量和成交额。</li>
    <li><strong>前复权：</strong>调整历史价格，使除权除息前后的序列连续，便于指标计算。</li>
    <li><strong>MA：</strong>最近N个价格的算术平均值；盘中MA会随现价变化。</li>
    <li><strong>盘中预警：</strong>用实时快照计算的临时信号，会随价格变化。</li>
    <li><strong>收盘确认：</strong>用正式收盘日K重新计算的信号。</li>
  </ul>
  <h2>盘中行情与因子</h2>
  <table><thead><tr><th>名词</th><th>解释</th><th>注意</th></tr></thead><tbody>
    <tr><td>已完成5分钟K</td><td>5分钟周期已结束并通过质量检查的K线</td><td>未完成K线不进入正式盘中状态判断</td></tr>
    <tr><td>VWAP</td><td>当日累计成交额除以累计成交量得到的成交量加权平均价</td><td>09:45前或成交进度不足时容易失真</td></tr>
    <tr><td>VWAP就绪</td><td>当前时间和累计成交进度都达到策略门槛</td><td>未就绪时使用开盘区间辅助确认，不按零分处罚</td></tr>
    <tr><td>EMA5/EMA10</td><td>最近5根、10根分钟K的指数移动平均线，近期数据权重更高</td><td>EMA5高于EMA10不能单独作为买入依据</td></tr>
    <tr><td>动量</td><td>当前价格相对若干根分钟K之前价格的变化幅度</td><td>过高也可能代表追高风险</td></tr>
    <tr><td>量比/量价</td><td>当前分钟成交活跃度及价格变化是否相互配合</td><td>成交量放大不等于主力净流入</td></tr>
    <tr><td>开盘区间</td><td>开盘后最初一段时间形成的最高、最低价格范围</td><td>VWAP未稳定时用于辅助确认</td></tr>
    <tr><td>相对强弱</td><td>个股相对指数或行业基准的同期表现</td><td>基准分钟序列缺失时重新分配其他因子权重</td></tr>
    <tr><td>价格偏离VWAP</td><td>当前价格相对VWAP高出或低出的百分比</td><td>向上偏离过大时显示等待回踩</td></tr>
    <tr><td>日线评分</td><td>历史日K、基本面与风险规则形成的方向评分</td><td>决定买入准入和最大仓位</td></tr>
    <tr><td>盘中评分</td><td>完成分钟K的趋势、动量、量价和风险评分</td><td>只决定时机，不能覆盖日线卖出和统一风控</td></tr>
  </tbody></table>
  <h2>状态与执行名词</h2>
  <table><thead><tr><th>名词</th><th>解释</th></tr></thead><tbody>
    <tr><td>连续确认K线</td><td>条件必须连续成立的完成5分钟K数量，用于防止信号反复。</td></tr>
    <tr><td>冷却期</td><td>同类动作生成后暂不重复提示的时间。</td></tr>
    <tr><td>行情新鲜度</td><td>行情时间距离当前时间允许的最大秒数；超时后停止操作参考。</td></tr>
    <tr><td>参考进入区间</td><td>日线价格带、分钟价格和VWAP合成的参考范围，不是限价委托。</td></tr>
    <tr><td>影子模式</td><td>只记录信号和结果，不开放操作参考；系统始终不会自动下单。</td></tr>
    <tr><td>原始动作</td><td>模型在可成交性检查前产生的方向，行情异常不会抹掉原始风险方向。</td></tr>
    <tr><td>可成交性</td><td>对交易时段、涨跌停、流动性、价格口径和行情时效的独立检查。</td></tr>
    <tr><td>可执行</td><td>规则门槛、行情、数量和可成交性通过；不代表已经成交或必须执行。</td></tr>
    <tr><td>T+1可用数量</td><td>当前允许卖出的持仓数量；A股当日买入部分通常下一交易日才能卖出。</td></tr>
    <tr><td>最大成交参与率</td><td>参考金额占最近分钟平均成交额的上限，用于控制冲击成本。</td></tr>
    <tr><td>价格口径</td><td>实时原始价、前复权指标价及二者的换算关系。</td></tr>
    <tr><td>trace_id</td><td>一次判断或回放的唯一编号，用于还原行情时点、特征和策略版本。</td></tr>
    <tr><td>分钟顺序回放</td><td>按分钟K真实先后顺序逐根重放策略，不允许读取未来分钟数据。</td></tr>
  </tbody></table>
  <h2>可成交性代码</h2>
  <ul>
    <li><strong>TRADEABLE：</strong>连续竞价、行情有效且流动性达到门槛。</li>
    <li><strong>STALE_QUOTE：</strong>行情缺失、过期或当前价格无效。</li>
    <li><strong>AUCTION_ONLY：</strong>集合竞价或开盘前，只观察。</li>
    <li><strong>MARKET_CLOSED：</strong>午休、收盘后或非交易时段。</li>
    <li><strong>LIMIT_UP_PRICE：</strong>买入方向遇到涨停，保守禁止新增买入。</li>
    <li><strong>LIMIT_DOWN_PRICE：</strong>卖出方向遇到跌停，保留退出风险但不标记可成交。</li>
    <li><strong>LOW_LIQUIDITY：</strong>最近分钟平均成交额低于门槛。</li>
    <li><strong>PRICE_BASIS_MISMATCH：</strong>日线复权指标价与实时原始价无法可靠换算。</li>
  </ul>
  <p><strong>风险提示：</strong>行情、资讯和公开接口可能延迟或缺失；所有状态均为规则化研究标签，不构成投资建议，系统不连接券商。</p>',
 '', 6, 0, 0, '衡策量化', NOW(), NOW()),

(30006, 3000, '持仓、候选池、个股决策、盘中判断与回测',
 '从持仓和日线决策进入盘中5分钟执行判断，查看状态、价格区间、数量、风险、参数版本和分钟顺序回放。',
 '<h2>模块关系</h2>
  <p>行情分析识别市场环境；候选池从本地日K筛选标的；日线个股决策决定方向、止损和最大仓位；盘中分时决策使用已完成5分钟K判断时机；持仓提供T+1可用数量；回放验证分钟信号时序。盘中模块不是独立选股器，不能绕过日线方向和统一风控。</p>
  <h2>首次启用或升级</h2>
  <ol>
    <li>备份数据库。</li>
    <li>首次启用执行 <code>sql/quant_intraday_decision_upgrade.sql</code>。</li>
    <li>旧表提示缺少 <code>vwap_enable_time</code> 时执行 <code>sql/quant_intraday_decision_v11_upgrade.sql</code>，不要删除旧表或重跑整库脚本。</li>
    <li>确认MySQL、Java后端和AKShare服务正常，目标标的历史日K充足。</li>
    <li>重启Java后端。</li>
  </ol>
  <h2>PC端操作</h2>
  <ol>
    <li>进入“量化系统 → 个股决策 → 决策分析”。</li>
    <li>选择股票或ETF并点击“开始分析”，先生成日线结论。</li>
    <li>在“盘中分时判断”区域点击“生成盘中判断”。</li>
    <li>先核对行情时间、数据是否有效、日线评分、盘中评分和影子模式。</li>
    <li>再查看价格、VWAP、EMA5/EMA10、量比、进入区间、止损、目标和参考数量。</li>
    <li>持仓标的重点检查T+1可用数量；展开判断依据和风险后人工复核。</li>
    <li>刷新时旧结果保留，页面不会整块置灰；页面没有真实下单按钮。</li>
  </ol>
  <h2>移动端操作</h2>
  <ol>
    <li>进入“决策 → 决策分析”，选择标的并生成日线决策。</li>
    <li>在日线结论下方点击盘中卡片“生成”。</li>
    <li>查看当前参考、双评分、行情有效性、价格/VWAP、进入区间、止损目标和T+1数量。</li>
    <li>展开量价因子、判断依据与风险；刷新只更新数据，不清空旧卡片。</li>
  </ol>
  <h2>状态含义</h2>
  <table><thead><tr><th>状态</th><th>含义</th><th>人工处理</th></tr></thead><tbody>
    <tr><td>数据不足</td><td>行情延迟、分钟K缺口或数量不足</td><td>不操作，检查AKShare和行情时间</td></tr>
    <tr><td>观察/等待确认</td><td>日线方向或分钟连续确认不足</td><td>继续观察，不因单次上涨追入</td></tr>
    <tr><td>等待回踩</td><td>趋势成立但价格偏离VWAP过大</td><td>等待价格回到合理区间后重算</td></tr>
    <tr><td>参考试仓</td><td>日线允许买入且分钟趋势连续确认</td><td>仅作低仓位参考，核对价格与风控</td></tr>
    <tr><td>参考加仓</td><td>已持仓且日线、分钟方向继续成立</td><td>不得超过日线目标仓位和账户上限</td></tr>
    <tr><td>持有观察</td><td>持仓逻辑尚未破坏</td><td>不需要因频繁刷新而交易</td></tr>
    <tr><td>参考减仓</td><td>分钟量价转弱或日线进入减仓区</td><td>核对实际可卖数量</td></tr>
    <tr><td>建议退出</td><td>日线卖出或盘中趋势明显失效</td><td>注意跌停和T+1导致的不可成交部分</td></tr>
    <tr><td>触发止损</td><td>当前价格达到日线止损边界</td><td>风险优先级最高，立即人工复核</td></tr>
    <tr><td>禁止新增买入</td><td>账户、策略或统一买入门禁关闭</td><td>不能新买，退出类提示仍保留</td></tr>
  </tbody></table>
  <h2>参数版本</h2>
  <ul>
    <li>主周期第一版固定为5分钟；1分钟K只用于看盘，不单独触发买卖。</li>
    <li>连续确认K线用于防抖；冷却期防止同类提示重复出现。</li>
    <li>行情新鲜度控制过期门禁；最大VWAP偏离限制追高。</li>
    <li>因子权重合计必须为100%；相对强弱数据不可用时重新归一化其他权重。</li>
    <li>阈值必须满足“退出 &lt; 减仓 &lt; 试仓 &lt;= 加仓”。</li>
    <li>保存参数会创建新版本，旧版本只读保留；默认保持影子模式至少20个交易日。</li>
  </ul>
  <h2>分钟顺序回放</h2>
  <p>选择已经保存分钟K的日期后，系统按已完成5分钟K逐根重放。信号只能使用当时已经可见的数据，并最早观察下一根K线开盘价；A股日内新买入不模拟当日卖出。第一版回放用于验证方向和时序，不等同完整组合回测。</p>
  <h2>日常顺序</h2>
  <ul>
    <li><strong>开盘前：</strong>检查数据质量、账户门禁和持仓可用数量。</li>
    <li><strong>盘中：</strong>日线分析 → 生成盘中判断 → 核对时效和风险 → 人工决定。</li>
    <li><strong>收盘后：</strong>同步正式日K，运行分钟顺序回放并记录异常。</li>
    <li><strong>每周：</strong>汇总影子记录，不因少量结果频繁修改参数。</li>
  </ul>
  <h2>常见问题</h2>
  <ul>
    <li><strong>一直显示数据不足：</strong>检查AKShare、交易日、至少6根完成分钟K、行情新鲜度和增量SQL。</li>
    <li><strong>午间不产生新买入：</strong>11:30至13:00不是连续竞价时段。</li>
    <li><strong>有买入状态但不可执行：</strong>可能是影子模式、冷却期、行情过期、涨停、流动性不足或统一门禁关闭。</li>
    <li><strong>回放没有数据：</strong>目标日期需保存至少7根完成5分钟K，且日线历史不少于60根。</li>
  </ul>
  <p><strong>安全边界：</strong>系统不接入券商、不生成真实委托、不自动下单；结果只用于个人量化研究和人工复核。</p>',
 '', 7, 0, 0, '衡策量化', NOW(), NOW())
ON DUPLICATE KEY UPDATE
 `help_doc_catalog_id` = VALUES(`help_doc_catalog_id`),
 `title` = VALUES(`title`),
 `content_text` = VALUES(`content_text`),
 `content_html` = VALUES(`content_html`),
 `attachment` = VALUES(`attachment`),
 `sort` = VALUES(`sort`),
 `author` = VALUES(`author`),
 `update_time` = NOW();

INSERT INTO `t_help_doc_relation`
(`relation_id`, `relation_name`, `help_doc_id`, `create_time`, `update_time`)
VALUES (3006, '个股决策', 30006, NOW(), NOW())
ON DUPLICATE KEY UPDATE
 `relation_name` = VALUES(`relation_name`),
 `help_doc_id` = VALUES(`help_doc_id`),
 `update_time` = NOW();

SELECT `help_doc_id`, `title`, `update_time`
  FROM `t_help_doc`
 WHERE `help_doc_id` IN (30005, 30006)
 ORDER BY `help_doc_id`;
