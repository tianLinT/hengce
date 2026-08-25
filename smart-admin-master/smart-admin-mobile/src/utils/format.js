export const numberValue = (value) => Number(value || 0);
export const money = (value) => value == null ? '--' : `¥${numberValue(value).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
export const price = (value) => value == null ? '--' : numberValue(value).toFixed(numberValue(value) < 10 ? 3 : 2);
export const percent = (value) => value == null ? '--' : `${numberValue(value).toFixed(2)}%`;
export const quotePercent = (value) => value == null ? '--' : `${numberValue(value) > 0 ? '+' : ''}${(numberValue(value) * 100).toFixed(2)}%`;
export const signedPercent = (value) => value == null ? '--' : `${numberValue(value) > 0 ? '+' : ''}${numberValue(value).toFixed(2)}%`;
export const signedMoney = (value) => value == null ? '--' : `${numberValue(value) > 0 ? '+' : ''}${money(value)}`;
export const amount = (value) => {
  if (value == null) return '--';
  const number = numberValue(value);
  return number >= 1e8 ? `${(number / 1e8).toFixed(2)}亿` : `${(number / 1e4).toFixed(2)}万`;
};
export const gainClass = (value) => numberValue(value) > 0 ? 'is-up' : numberValue(value) < 0 ? 'is-down' : 'is-flat';
export const dateTime = (value) => value ? String(value).replace('T', ' ').slice(0, 16) : '--';

const ACTION_LABELS = { BUY: '买入观察', ADD: '加仓观察', HOLD: '持有观察', REDUCE: '减仓观察', SELL: '退出观察', EXIT: '退出观察', WAIT: '等待观察', WATCH: '关注观察', WARNING: '风险预警', RISK: '风险预警', CLEAR: '清仓提醒', TREND_UP: '趋势转强', BUY_WATCH: '买入观察' };
const ACTION_COLORS = { BUY: 'red', ADD: 'volcano', HOLD: 'green', REDUCE: 'orange', SELL: 'purple', EXIT: 'purple', WAIT: 'default', WATCH: 'blue', WARNING: 'orange', RISK: 'red', CLEAR: 'purple', TREND_UP: 'red', BUY_WATCH: 'red' };
const TRADE_SIDE_LABELS = { BUY: '参考买入', SELL: '参考卖出', NONE: '无需操作' };
const TRADE_SIDE_COLORS = { BUY: 'red', SELL: 'green', NONE: 'default' };
const QUALITY_LABELS = { COMPLETE: '完整', INSUFFICIENT_HISTORY: '历史不足', MISSING_LATEST: '缺少最新数据', MIDDLE_GAP: '中间缺口', PRICE_ANOMALY: '价格异常', VOLUME_ANOMALY: '成交量异常', DUPLICATE_KLINE: '重复K线', ADJUST_ANOMALY: '复权异常', NO_TRADING_CALENDAR: '交易日历缺失', SYNC_FAILED: '同步失败' };
const QUALITY_COLORS = { COMPLETE: 'green', INSUFFICIENT_HISTORY: 'orange', MISSING_LATEST: 'orange', MIDDLE_GAP: 'orange', PRICE_ANOMALY: 'red', VOLUME_ANOMALY: 'red', DUPLICATE_KLINE: 'red', ADJUST_ANOMALY: 'red', NO_TRADING_CALENDAR: 'orange', SYNC_FAILED: 'red' };
export const signalName = (value) => ACTION_LABELS[value] || value || '--';
export const signalColor = (value) => ACTION_COLORS[value] || 'default';
export const quantActionLabel = signalName;
export const quantActionColor = signalColor;
export const tradeSideName = (value) => TRADE_SIDE_LABELS[value] || '无需操作';
export const tradeSideColor = (value) => TRADE_SIDE_COLORS[value] || 'default';
export const qualityName = (value) => QUALITY_LABELS[value] || '未检查';
export const qualityColor = (value) => QUALITY_COLORS[value] || 'default';