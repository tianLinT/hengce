export const TERM_GLOSSARY = {
  qualityStatus: '数据质量：根据日K完整性、最新交易日、重复K线、价格异常、成交量异常等检查出的状态。',
  actualExpectedKline: '实际 / 应有K线：本地已保存的日K数量 / 按交易日历推算理论应有数量。',
  latestExpectedDate: '最后 / 应有最新日：本地日K最新日期 / 按当前时间和交易日历推算应同步到的最新交易日。',
  masterDataStatus: '主数据：行业、概念、风格、可转债正股、转股价、到期日等基础资料是否补齐。',
  qualityDiagnostics: '异常明细：缺K、重复K线、价格异常、成交量异常、连续缺口等检查结果。',
  signalType: '信号类型：系统根据策略规则生成的关注观察、增强观察、降低风险观察、退出观察或风险预警。',
  signalStage: '信号阶段：盘中预警基于实时分时行情，收盘确认基于正式日K。',
  triggerPrice: '触发价格：信号产生时参考的价格，不等同于真实成交价。',
  strategyName: '策略名称：生成该信号或建议的策略配置名称。',
  signalMessage: '信号说明：系统把日线、分钟、风控和数据新鲜度等依据整理后的文字说明。',
};

export function termText(key, fallback = '暂无解释') {
  return TERM_GLOSSARY[key] || fallback;
}