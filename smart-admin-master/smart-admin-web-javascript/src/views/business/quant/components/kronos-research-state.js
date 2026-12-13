// Local display checks only. These never approve inference, source quality or trading.
export function kronosInputPreview({ securityId, mode, period, adjustType, rows, loading = false, sourceMatches = false, cached = false } = {}) {
  const base = { code: 'NOT_CONNECTED', label: '模型尚未接入', color: 'blue', totalCount: 0, windowCount: 0,
    cutoff: '--', inferenceAllowed: false, formalAllowed: false, localChecksPassed: false, cached,
    description: '当前尚无可用的Kronos推理结果。接入并完成来源核验后，才能生成走势推演。' };
  const blocked = (code, label, description) => ({ ...base, code, label, color: 'orange', description });
  if (!securityId) return blocked('NO_SECURITY', '未选择标的', '请先打开一个标的的K线。');
  if (mode !== 'history' || period !== 'day') return blocked('UNSUPPORTED_PERIOD', '请切换日线', '首期Kronos推演仅对照日线，分时、周线和月线不参与日线对照。');
  if (adjustType !== 'forward') return blocked('UNSUPPORTED_ADJUSTMENT', '请切换前复权', '首期使用前复权日线；切换后仍需核对观察日复权来源。');
  if (loading || !sourceMatches) return blocked('WAITING_INPUT', '等待当前行情', '当前标的和复权口径的行情尚未加载完成，旧行情不作为本次输入。');
  const available = Array.isArray(rows) ? rows : [];
  const window = available.slice(-512);
  const result = { ...base, totalCount: available.length, windowCount: window.length };
  const dates = [];
  for (const row of window) {
    const date = row?.tradeDate;
    const validDate = typeof date === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(date)
      && Number.isFinite(Date.parse(date)) && new Date(date).toISOString().slice(0, 10) === date;
    const values = ['openPrice', 'highPrice', 'lowPrice', 'closePrice', 'volume', 'amount'].map((key) => row?.[key]);
    const validNumbers = values.every((value) => (typeof value === 'number' || (typeof value === 'string' && value.trim() !== '')) && Number.isFinite(Number(value)));
    const [open, high, low, close, volume, amount] = values.map(Number);
    if (!validDate || !validNumbers || Math.min(open, high, low, close) <= 0 || volume < 0 || amount < 0
      || low > Math.min(open, close) || high < Math.max(open, close) || (dates.length && date <= dates[dates.length - 1])) {
      return { ...result, code: 'INVALID_INPUT', label: '行情字段待核对', color: 'orange',
        description: '最近拟用窗口存在缺失字段、非法价格/量额或重复/倒序日期；不能直接用于推演。' };
    }
    dates.push(date);
  }
  result.cutoff = dates[dates.length - 1] || '--';
  if (window.length < 60) return { ...result, code: 'INSUFFICIENT_INPUT', label: '日线数量不足', color: 'orange',
    description: `首期至少需要60根实际日线，当前仅${window.length}根；请先检查行情覆盖。` };
  return { ...result, localChecksPassed: true };
}

export function kronosPatternContext({ preview, analysis, contextMatches = false, loading = false, failed = false, hasResult = false } = {}) {
  if (!preview?.localChecksPassed) return { label: '暂不可对照', description: '先核对当前前复权日线输入。' };
  if (loading) return { label: '形态研判中', description: hasResult ? '已导入Kronos结果，等待当前日线形态研判完成。' : '等待当前日线研判完成，Kronos尚无结果。' };
  if (failed) return { label: '形态读取失败', description: hasResult ? '已导入Kronos结果，可在智能形态研判中单独重试。' : '可在智能形态研判中单独重试，Kronos尚无结果。' };
  if (!analysis || !contextMatches) return { label: '尚未研判', description: '可点击智能形态研判查看当前结构与确认条件。' };
  if (analysis.latestTradeDate !== preview.cutoff) return { label: '数据截止日不同', description: '形态结果与当前页面行情截止日不同，请刷新后再对照。' };
  if (analysis.status === 'INSUFFICIENT_DATA') return { label: '形态证据不足', description: analysis.summary || '当前形态样本不足，不能判为方向一致。' };
  return { label: analysis.patternName || '已有形态研判', description: '当前形态已返回；等待真实Kronos结果后再核对方向，一致也不自动加分。' };
}
