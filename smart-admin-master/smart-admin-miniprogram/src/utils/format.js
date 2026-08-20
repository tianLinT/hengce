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
export function qualityName(value) { return ({ COMPLETE: '完整', INSUFFICIENT_HISTORY: '历史不足', MISSING_LATEST: '缺少最新数据', MIDDLE_GAP: '中间缺口', PRICE_ANOMALY: '价格异常', VOLUME_ANOMALY: '成交量异常', DUPLICATE_KLINE: '重复K线', ADJUST_ANOMALY: '复权异常', NO_TRADING_CALENDAR: '交易日历缺失', SYNC_FAILED: '同步失败' }[value] || '未检查'); }
export function signalName(value) { return ({ BUY: '关注', SELL: '退出观察', HOLD: '持有观察', WARNING: '风险预警' }[value] || value || '--'); }
