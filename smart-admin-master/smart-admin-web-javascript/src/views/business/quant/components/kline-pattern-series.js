const TERMINAL_TEXT = '#d8dde6';

/** 将后端形态研判转换为ECharts情景路径、颈线和关键点系列。 */
export function createPatternChartSeries(analysis, rows, axisLabels, scenarioVisibility = {}) {
  if (!analysis || !Array.isArray(rows) || !rows.length || !Array.isArray(axisLabels) || !axisLabels.length) return [];
  const series = [];
  const scenarios = Array.isArray(analysis.scenarios) ? analysis.scenarios : [];
  scenarios.forEach((scenario) => {
    if (scenarioVisibility[scenario.code] === false) return;
    const data = Array(axisLabels.length).fill(null);
    (scenario.points || []).forEach((point) => {
      const index = resolvePointIndex(point, analysis, rows, axisLabels);
      if (index < 0) return;
      data[index] = {
        value: Number(point.price),
        patternPoint: point,
        itemStyle: { color: scenario.color },
        label: {
          show: Boolean(point.label),
          formatter: point.label,
          position: scenario.direction === 'BEARISH' ? 'bottom' : 'top',
          color: scenario.color,
          fontSize: 10,
          backgroundColor: 'rgba(22,24,29,.76)',
          padding: [2, 4],
        },
      };
    });
    if (data.filter(Boolean).length < 2) return;
    series.push({
      name: `情景·${scenario.name}`,
      type: 'line',
      xAxisIndex: 0,
      yAxisIndex: 0,
      data,
      connectNulls: true,
      showSymbol: true,
      symbol: 'circle',
      symbolSize: 6,
      z: 12,
      silent: false,
      animation: false,
      lineStyle: { color: scenario.color, width: scenario.code === 'MAIN' ? 2 : 1.5, type: scenario.code === 'INVALID' ? 'dashed' : 'solid', opacity: scenario.code === 'MAIN' ? 1 : 0.82 },
      itemStyle: { color: scenario.color, borderColor: '#16181d', borderWidth: 1 },
      emphasis: { focus: 'series' },
      patternScenario: scenario,
    });
  });

  const necklineSeries = createNecklineSeries(analysis, rows, axisLabels);
  if (necklineSeries) series.push(necklineSeries);

  const anchorData = (analysis.anchors || []).map((anchor) => {
    const index = resolveHistoricalIndex(anchor, analysis, rows);
    if (index < 0 || index >= axisLabels.length) return null;
    return {
      name: anchor.label,
      value: [axisLabels[index], Number(anchor.price)],
      patternAnchor: anchor,
      label: { formatter: anchor.label },
    };
  }).filter(Boolean);
  if (anchorData.length) {
    series.push({
      name: '形态关键点',
      type: 'scatter',
      xAxisIndex: 0,
      yAxisIndex: 0,
      data: anchorData,
      symbol: 'circle',
      symbolSize: 7,
      z: 14,
      itemStyle: { color: '#f4c20d', borderColor: '#16181d', borderWidth: 2 },
      label: { show: true, position: 'top', color: '#f4c20d', fontSize: 10, backgroundColor: 'rgba(22,24,29,.78)', padding: [2, 4] },
      emphasis: { scale: 1.35 },
    });
  }
  return series;
}

function createNecklineSeries(analysis, rows, axisLabels) {
  const anchors = (analysis.anchors || []).filter((item) => item.role === 'NECKLINE');
  if (!anchors.length || analysis.confirmationPrice == null) return undefined;
  const firstIndex = resolveHistoricalIndex(anchors[0], analysis, rows);
  const secondIndex = anchors.length > 1 ? resolveHistoricalIndex(anchors[anchors.length - 1], analysis, rows) : rows.length - 1;
  if (firstIndex < 0 || secondIndex < 0) return undefined;
  const data = Array(axisLabels.length).fill(null);
  data[firstIndex] = Number(anchors[0].price);
  data[Math.min(axisLabels.length - 1, rows.length + 3)] = Number(analysis.confirmationPrice);
  return {
    name: '形态·颈线',
    type: 'line',
    xAxisIndex: 0,
    yAxisIndex: 0,
    data,
    connectNulls: true,
    showSymbol: false,
    z: 10,
    silent: true,
    animation: false,
    lineStyle: { color: '#f0b849', width: 1.2, type: 'dashed', opacity: 0.9 },
    endLabel: { show: true, formatter: `确认 ${formatPrice(analysis.confirmationPrice)}`, color: '#f0b849', fontSize: 10, backgroundColor: '#252a31', padding: [2, 4] },
  };
}

function resolvePointIndex(point, analysis, rows, axisLabels) {
  const futureBars = Number(point.futureBars || 0);
  if (futureBars > 0) return Math.min(axisLabels.length - 1, rows.length - 1 + futureBars);
  return resolveHistoricalIndex(point, analysis, rows);
}

function resolveHistoricalIndex(point, analysis, rows) {
  if (point?.tradeDate) {
    const date = String(point.tradeDate);
    const matched = rows.findIndex((row) => String(row.tradeDate) === date);
    if (matched >= 0) return matched;
  }
  const barIndex = Number(point?.barIndex);
  const sampleSize = Number(analysis?.sampleSize);
  if (Number.isFinite(barIndex) && Number.isFinite(sampleSize)) {
    return Math.max(0, Math.min(rows.length - 1, rows.length - sampleSize + barIndex));
  }
  return rows.length - 1;
}

export function formatPatternTooltip(params) {
  const items = Array.isArray(params) ? params : [params];
  const item = items.find((entry) => entry?.data?.patternPoint || entry?.data?.patternAnchor);
  if (!item) return '';
  const point = item.data.patternPoint || item.data.patternAnchor;
  const scenario = item.seriesName || '形态研判';
  return [
    `<div class="kline-tooltip-title"><strong>${scenario}</strong><span>情景分析</span></div>`,
    `<div class="kline-tooltip-row"><span>节点</span><strong>${point.label || '--'}</strong></div>`,
    `<div class="kline-tooltip-row"><span>周期</span><strong>${Number(point.futureBars) > 0 ? `T+${point.futureBars}` : '当前'}</strong></div>`,
    `<div class="kline-tooltip-row"><span>价格</span><strong style="color:${item.color || TERMINAL_TEXT}">${formatPrice(point.price)}</strong></div>`,
  ].join('');
}

function formatPrice(value) {
  const number = Number(value);
  return Number.isFinite(number) ? number.toFixed(number < 10 ? 3 : 2) : '--';
}
