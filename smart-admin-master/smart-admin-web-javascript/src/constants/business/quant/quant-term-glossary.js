export const QUANT_TERM_GLOSSARY = {
  symbol: '证券代码：交易所或系统中的统一代码，用来匹配行情、K线、持仓和自选。',
  securityName: '标的名称：股票、ETF、可转债、指数等在系统中的展示名称。',
  securityType: '标的类型：区分股票、ETF、基金、指数、可转债等，不同类型的数据源和交易规则可能不同。',
  market: '市场：标的所属交易市场，例如沪市、深市、北交所。',
  industryName: '行业：标的所属行业，用于行业暴露、相对强弱和因子分组验证。',
  styleTag: '风格：系统按板块或类型归类的风格标签，例如主板、创业板、科创板、ETF、可转债等。',
  industrySource: '来源：行业、风格或主数据字段的来源，例如 AKShare、东财、知兔、规则回填或人工维护。',
  listingDate: '上市日期：标的开始上市交易的日期，历史不足或新股判断会用到。',
  listedFlag: '上市状态：是否仍处于正常上市交易状态，停牌、退市或异常标的会影响同步和信号生成。',
  masterDataStatus: '主数据覆盖：行业、概念、风格、可转债正股、转股价、到期日等基础资料是否补齐。',
  convertibleInfo: '可转债信息：可转债对应正股、转股价、到期日等资料，用于识别债股联动和转债基础属性。',
  qualityStatus: '数据质量：根据日K完整性、最新交易日、重复K线、价格异常、成交量异常等检查出的状态。',
  klineCount: '实际/应有K线：本地已保存的日K数量 / 按交易日历推算理论应有数量。',
  actualKlineCount: '实际K线数量：本地数据库中已经保存的日K条数。',
  expectedKlineCount: '应有K线数量：按交易日历和同步区间推算应存在的日K条数。',
  latestKlineDate: '最后交易日：本地日K中最新一条交易日期。',
  expectedLatestKlineDate: '应有最新日：按当前时间、交易日历和收盘规则推算应同步到的最新交易日。',
  qualityDiagnostics: '异常明细：缺K、重复K线、价格异常、成交量异常、连续缺口等检查结果。',
  qualityProblemReason: '问题原因：数据质量检查发现异常时的具体说明。',

  versionName: '版本名称：一次策略参数快照的名称，便于回溯本次调参目标和验证结果。',
  validationStatus: '验证状态：策略版本经过滚动验证、模拟验证或人工风险确认后的启用状态。',
  factorEvidence: '因子证据：当前策略版本最近几次因子分层验证摘要和风险标签。',
  weights: '六项权重：趋势、动量、量价、风险、稳定性、基本面在综合评分中的占比。',
  rules: '核心规则：买入、持有、减仓、清仓分数线，以及 ATR 止损/止盈等风控参数。',
  createTime: '创建时间：该版本、任务或验证记录生成的时间。',
  strategyVersionName: '策略/口径：本次验证使用的策略版本、持有周期、分层数量等计算口径。',
  dateRange: '验证区间：本次因子验证覆盖的历史交易日期范围。',
  sample: '样本：参与本次验证的标的数量和评分观察样本数量。',
  totalSpreadPct: '高低差：高分组未来收益率减去低分组未来收益率。为正通常说明评分有基础区分度。',
  returnRange: '高/低分组：高分组和低分组在未来持有周期内的平均收益对比。',
  conclusion: '结论：系统基于收益差、样本数量、分组稳定性和敏感性给出的摘要判断。',

  reportDate: '报告期：财务报表所属期间，不等于投资者看到该数据的日期。',
  disclosureDate: '披露日：财务数据正式披露日期，回测只能在披露日之后使用，避免未来数据泄漏。',
  roePct: 'ROE：净资产收益率，衡量公司用股东权益赚钱的能力。',
  revenueGrowthPct: '营收增长：营业收入同比增长率，反映业务规模扩张或收缩。',
  netProfitGrowthPct: '净利增长：归母净利润同比增长率，反映利润增速。',
  grossMarginPct: '毛利率：毛利润占营收的比例，反映产品或服务盈利空间。',
  netMarginPct: '净利率：净利润占营收的比例，反映最终盈利能力。',
  debtRatioPct: '负债率：总负债占总资产比例，过高可能带来偿债和经营压力。',
  operatingCashRevenueRatio: '经营现金/营收：经营现金流与营业收入的比例，用于观察收入质量。',
  tradeDate: '交易日：行情、K线或涨跌停价格对应的交易日期。',
  upperLimitPrice: '涨停价：按交易规则计算出的当日最高可成交价格。',
  lowerLimitPrice: '跌停价：按交易规则计算出的当日最低可成交价格。',

  taskId: '任务：后台同步或检查任务编号，用于排查日志和查看明细。',
  taskType: '任务类型：区分日K同步、主数据同步、质量检查等任务。',
  taskStatus: '状态：任务当前执行状态，例如执行中、成功、部分成功、失败。',
  progress: '进度：已完成数量 / 总数量。',
  successCount: '成功：本次任务成功处理的标的或记录数量。',
  failedCount: '失败：本次任务处理失败的数量，需要查看明细定位原因。',
  skippedCount: '跳过：数据未变化、已有完整数据或不满足同步条件而跳过的数量。',
  insertedCount: '新增：主数据同步中新写入的标的数量。',
  updatedCount: '更新：主数据同步中发生字段变更并写入的标的数量。',
  sourceSummary: '数据源：本次同步使用的数据来源摘要。',
  startTime: '开始时间：后台任务开始执行的时间。',
  message: '说明：任务执行过程中的摘要消息，失败时通常包含主要原因。',
  requestCount: '请求：本标的向数据源发起请求的次数。',
  returnCount: '返回：数据源返回的原始数据条数。',
  writeCount: '写入：最终写入本地数据库的数据条数。',
  syncResult: '结果：单个标的同步结果，例如成功、跳过或失败。',
  errorMessage: '错误原因：同步失败、字段缺失或数据源异常的具体原因。',
  finishTime: '完成时间：该明细或任务处理结束的时间。',
  syncAction: '动作：主数据同步对该标的执行的操作，例如新增、更新、跳过、失败。',
  changeFields: '变更字段：本次主数据同步中发生变化的字段列表。',
  action: '操作：当前行可以执行的查看、同步、启用、删除等动作。',

  signalType: '信号类型：系统根据策略规则生成的买入观察、加仓观察、减仓观察、退出观察或风险预警。',
  signalStage: '信号阶段：盘中预警基于实时分时行情，收盘确认基于正式日K。',
  triggerPrice: '触发价格：信号产生时参考的价格，不等同于真实成交价。',
  score: '评分：按趋势、动量、量价、风险、稳定性、基本面等因子计算的综合分。',
};

export function quantTermHelp(key, fallback = '') {
  return QUANT_TERM_GLOSSARY[key] || fallback || '';
}

export function withQuantColumnHelp(columns) {
  return columns.map((column) => {
    const key = column.dataIndex || column.key;
    return { ...column, help: column.help || QUANT_TERM_GLOSSARY[key] || '' };
  });
}
