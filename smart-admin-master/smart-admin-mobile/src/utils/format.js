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
