export const SECURITY_TYPE_OPTIONS = [
  { label: '股票', value: 'STOCK' },
  { label: 'ETF', value: 'ETF' },
  { label: '指数', value: 'INDEX' },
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
