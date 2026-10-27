export const SECURITY_TYPE_OPTIONS = [
  { label: '股票', value: 'STOCK' },
  { label: 'ETF', value: 'ETF' },
  { label: '指数', value: 'INDEX' },
  { label: '概念板块', value: 'CONCEPT' },
  { label: '基金', value: 'FUND' },
];

export const MARKET_OPTIONS = [
  { label: '沪市', value: 'SH' },
  { label: '深市', value: 'SZ' },
  { label: '北交所', value: 'BJ' },
];

export const SIGNAL_ACTION_OPTIONS = [
  { label: '关注', value: 'WATCH' },
  { label: '趋势转强', value: 'TREND_UP' },
  { label: '买入观察', value: 'BUY_WATCH' },
  { label: '减仓提醒', value: 'REDUCE' },
  { label: '清仓提醒', value: 'CLEAR' },
  { label: '风险警告', value: 'RISK' },
];

export const SIGNAL_ACTION_MAP = Object.fromEntries(SIGNAL_ACTION_OPTIONS.map((item) => [item.value, item.label]));

export const SIGNAL_STAGE_MAP = {
  INTRADAY: '盘中预警',
  CLOSE: '收盘确认',
};

export const QUANT_DECISION_ACTION_MAP = {
  BUY: '买入观察',
  ADD: '加仓观察',
  HOLD: '持有观察',
  REDUCE: '减仓观察',
  SELL: '退出观察',
  EXIT: '退出观察',
  WAIT: '等待观察',
  WATCH: '关注观察',
  WARNING: '风险预警',
  RISK: '风险预警',
  CLEAR: '清仓提醒',
  TREND_UP: '趋势转强',
  BUY_WATCH: '买入观察',
};

export const QUANT_DECISION_ACTION_COLOR = {
  BUY: 'red',
  ADD: 'volcano',
  HOLD: 'green',
  REDUCE: 'orange',
  SELL: 'purple',
  EXIT: 'purple',
  WAIT: 'default',
  WATCH: 'blue',
  WARNING: 'orange',
  RISK: 'red',
  CLEAR: 'purple',
  TREND_UP: 'red',
  BUY_WATCH: 'red',
};

export const QUANT_TRADE_SIDE_MAP = {
  BUY: '参考买入',
  SELL: '参考卖出',
  NONE: '无需操作',
};

export const QUANT_TRADE_SIDE_COLOR = {
  BUY: 'red',
  SELL: 'green',
  NONE: 'default',
};

export const QUANT_QUALITY_STATUS_MAP = {
  COMPLETE: '完整',
  INSUFFICIENT_HISTORY: '历史不足',
  MISSING_LATEST: '缺少最新数据',
  MIDDLE_GAP: '中间缺口',
  PRICE_ANOMALY: '价格异常',
  VOLUME_ANOMALY: '成交量异常',
  DUPLICATE_KLINE: '重复K线',
  ADJUST_ANOMALY: '复权异常',
  NO_TRADING_CALENDAR: '交易日历缺失',
  SYNC_FAILED: '同步失败',
};

export const QUANT_QUALITY_STATUS_COLOR = {
  COMPLETE: 'green',
  INSUFFICIENT_HISTORY: 'orange',
  MISSING_LATEST: 'orange',
  MIDDLE_GAP: 'orange',
  PRICE_ANOMALY: 'red',
  VOLUME_ANOMALY: 'red',
  DUPLICATE_KLINE: 'red',
  ADJUST_ANOMALY: 'red',
  NO_TRADING_CALENDAR: 'orange',
  SYNC_FAILED: 'red',
};

export const QUANT_RISK_LEVEL_MAP = {
  CRITICAL: '严重',
  HIGH: '高风险',
  MEDIUM: '中风险',
  LOW: '低风险',
  INFO: '提示',
};

export const QUANT_RISK_LEVEL_COLOR = {
  CRITICAL: 'error',
  HIGH: 'red',
  MEDIUM: 'orange',
  LOW: 'blue',
  INFO: 'default',
};

export function quantActionLabel(value) { return QUANT_DECISION_ACTION_MAP[value] || SIGNAL_ACTION_MAP[value] || value || '--'; }
export function quantActionColor(value) { return QUANT_DECISION_ACTION_COLOR[value] || 'default'; }
export function quantTradeSideLabel(value) { return QUANT_TRADE_SIDE_MAP[value] || '无需操作'; }
export function quantTradeSideColor(value) { return QUANT_TRADE_SIDE_COLOR[value] || 'default'; }
export function quantQualityLabel(value) { return QUANT_QUALITY_STATUS_MAP[value] || '未检查'; }
export function quantQualityColor(value) { return QUANT_QUALITY_STATUS_COLOR[value] || 'default'; }
export function quantRiskLevelLabel(value) { return QUANT_RISK_LEVEL_MAP[value] || value || '--'; }
export function quantRiskLevelColor(value) { return QUANT_RISK_LEVEL_COLOR[value] || 'default'; }
