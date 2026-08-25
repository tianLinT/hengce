function number(value) { const result = Number(value); return Number.isFinite(result) ? result : null; }
export function price(value) { const result = number(value); return result === null ? '--' : result.toFixed(2); }
export function money(value) { const result = number(value); return result === null ? '--' : `¥${result.toLocaleString('zh-CN', { maximumFractionDigits: 2 })}`; }
export function amount(value) {
  const result = number(value);
  if (result === null) return '--';
  if (Math.abs(result) >= 100000000) return `${(result / 100000000).toFixed(2)}亿`;
  if (Math.abs(result) >= 10000) return `${(result / 10000).toFixed(2)}万`;
  return result.toFixed(0);
}
export function percent(value) { const result = number(value); return result === null ? '--' : `${result.toFixed(2)}%`; }
export function signedPercent(value) { const result = number(value); return result === null ? '--' : `${result > 0 ? '+' : ''}${result.toFixed(2)}%`; }
export function signedMoney(value) { const result = number(value); return result === null ? '--' : `${result > 0 ? '+' : ''}${money(result)}`; }
export function gainClass(value) { const result = number(value); return result > 0 ? 'up' : result < 0 ? 'down' : ''; }
export function dateTime(value) { return value ? String(value).replace('T', ' ').slice(0, 16) : '--'; }
const ACTION_LABELS = { BUY: '关注观察', ADD: '增强观察', HOLD: '持有观察', REDUCE: '降低风险观察', SELL: '退出观察', EXIT: '退出观察', WAIT: '等待观察', WATCH: '关注观察', WARNING: '风险预警', RISK: '风险预警', CLEAR: '退出观察', TREND_UP: '趋势转强', BUY_WATCH: '关注观察' };
const ACTION_CLASSES = { BUY: 'red', ADD: 'red', HOLD: 'green', REDUCE: 'orange', SELL: 'green', EXIT: 'green', WAIT: '', WATCH: 'orange', WARNING: 'orange', RISK: 'red', CLEAR: 'green', TREND_UP: 'red', BUY_WATCH: 'red' };
const QUALITY_LABELS = { COMPLETE: '完整', INSUFFICIENT_HISTORY: '历史不足', MISSING_LATEST: '缺少最新数据', MIDDLE_GAP: '中间缺口', PRICE_ANOMALY: '价格异常', VOLUME_ANOMALY: '成交量异常', DUPLICATE_KLINE: '重复K线', ADJUST_ANOMALY: '复权异常', NO_TRADING_CALENDAR: '交易日历缺失', SYNC_FAILED: '同步失败' };
const QUALITY_CLASSES = { COMPLETE: 'green', INSUFFICIENT_HISTORY: 'orange', MISSING_LATEST: 'orange', MIDDLE_GAP: 'orange', PRICE_ANOMALY: 'red', VOLUME_ANOMALY: 'red', DUPLICATE_KLINE: 'red', ADJUST_ANOMALY: 'red', NO_TRADING_CALENDAR: 'orange', SYNC_FAILED: 'red' };
export function qualityName(value) { return QUALITY_LABELS[value] || '未检查'; }
export function qualityClassName(value) { return QUALITY_CLASSES[value] || 'orange'; }
export function signalName(value) { return ACTION_LABELS[value] || value || '--'; }
export function signalClassName(value) { return ACTION_CLASSES[value] || ''; }