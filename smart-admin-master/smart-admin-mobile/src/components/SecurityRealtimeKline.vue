<template>
  <a-drawer
    v-model:open="visible"
    placement="bottom"
    height="88vh"
    class="mobile-kline-drawer"
    :destroy-on-close="false"
    @after-open-change="handleOpenChange"
  >
    <template #title>
      <div class="drawer-title">
        <strong>{{ security?.securityName || '分时K线' }}</strong>
        <span>{{ security?.symbol || '--' }}</span>
      </div>
    </template>

    <div class="minute-toolbar">
      <a-segmented v-model:value="period" block :options="periodOptions" @change="changePeriod" />
      <a-button @click="refresh">
        <template #icon><ReloadOutlined /></template>
        刷新
      </a-button>
    </div>

    <a-spin :spinning="loading">
      <div v-if="quote || bars.length" class="quote-primary">
        <span>价格</span>
        <strong :class="priceClass(changeValue)">{{ formatPrice(quote?.lastPrice ?? latestBar?.closePrice) }}</strong>
        <small :class="priceClass(changeValue)">
          {{ formatSigned(quote?.changeAmount ?? changeValue) }}　{{ formatRatioPercent(quote?.changePct) }}
        </small>
      </div>
      <div v-if="quote" class="quote-summary">
        <div><span>今开</span><strong>{{ formatPrice(quote.openPrice) }}</strong></div>
        <div><span>最高</span><strong>{{ formatPrice(quote.highPrice) }}</strong></div>
        <div><span>最低</span><strong>{{ formatPrice(quote.lowPrice) }}</strong></div>
        <div><span>换手率</span><strong>{{ formatPercentPoint(quote.turnoverRate) }}</strong></div>
        <div><span>成交量</span><strong>{{ formatLots(quote.volume) }}</strong></div>
        <div><span>成交额</span><strong>{{ formatAmount(quote.amount) }}</strong></div>
        <div><span>总市值</span><strong>{{ formatAmount(quote.totalMarketValue) }}</strong></div>
        <div><span>流通市值</span><strong>{{ formatAmount(quote.floatMarketValue) }}</strong></div>
        <div><span>市盈率 TTM</span><strong>{{ formatPlainNumber(quote.peTtm) }}</strong></div>
      </div>

      <div v-if="bars.length" class="chart-heading">
        <div><a-tag :color="statusMeta.color">{{ statusMeta.label }}</a-tag><strong>{{ period }}分钟{{ chartType === 'candlestick' ? 'K' : '折线' }}</strong></div>
        <a-segmented v-model:value="chartType" size="small" :options="chartTypeOptions" @change="renderChart" />
      </div>
      <div v-if="bars.length" class="quote-time">行情时间 {{ quote?.quoteTime || fetchedAt || '--' }}</div>
      <div v-show="bars.length" ref="chartRef" class="minute-chart"></div>
      <a-empty v-if="!loading && !bars.length" description="暂无当天分钟K数据" />
    </a-spin>

    <p class="data-note">数据来自 AKShare 公开行情；盘中K线会变化，仅供量化分析参考。</p>
  </a-drawer>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, ref } from 'vue';
import { message } from 'ant-design-vue';
import { ReloadOutlined } from '@ant-design/icons-vue';
import * as echarts from 'echarts';
import { quantApi } from '@/api';

const periodOptions = [
  { label: '1分', value: '1' },
  { label: '5分', value: '5' },
  { label: '15分', value: '15' },
  { label: '30分', value: '30' },
  { label: '60分', value: '60' },
];
const chartTypeOptions = [
  { label: 'K线', value: 'candlestick' },
  { label: '折线', value: 'line' },
];

const visible = ref(false);
const security = ref();
const period = ref('1');
const chartType = ref('line');
const bars = ref([]);
const quote = ref();
const marketStatus = ref('NO_DATA');

const fetchedAt = ref();
const loading = ref(false);
const refreshing = ref(false);
const chartRef = ref();
let chart;
let timer;
const pendingRequests = new Set();

const latestBar = computed(() => bars.value[bars.value.length - 1]);
const changeValue = computed(() => {
  const last = Number(quote.value?.lastPrice ?? latestBar.value?.closePrice);
  const previous = Number(quote.value?.prevClose);
  return Number.isFinite(last) && Number.isFinite(previous) ? last - previous : 0;
});
const statusMeta = computed(() => ({
  PRE_OPEN: { label: '等待开盘', color: 'blue' },
  TRADING: { label: '交易中', color: 'red' },
  BREAK: { label: '午间休市', color: 'orange' },
  CLOSED: { label: '已收盘', color: 'green' },
  NO_DATA: { label: '暂无数据', color: 'default' },
}[marketStatus.value] || { label: '暂无数据', color: 'default' }));

function open(item) {
  if (!['STOCK', 'ETF'].includes(item?.securityType)) {
    message.info('当前分时K线支持A股和ETF，普通场外基金暂无可靠分钟行情');
    return;
  }
  security.value = item;
  period.value = '1';
  chartType.value = 'line';
  bars.value = [];
  quote.value = undefined;

  marketStatus.value = 'NO_DATA';
  fetchedAt.value = undefined;
  visible.value = true;
}

async function loadData(forceRefresh = false) {
  if (!visible.value || !security.value?.securityId) return;
  const requestSecurityId = security.value.securityId;
  const requestPeriod = period.value;
  const requestKey = `${requestSecurityId}:${requestPeriod}`;
  if (pendingRequests.has(requestKey)) return false;

  const showInitialLoading = bars.value.length === 0;
  pendingRequests.add(requestKey);
  if (showInitialLoading) loading.value = true;
  try {
    const response = await quantApi.realtimeSnapshot(requestSecurityId, requestPeriod, forceRefresh);
    if (!visible.value || security.value?.securityId !== requestSecurityId || period.value !== requestPeriod) return false;
    const snapshot = response.data || {};
    bars.value = snapshot.minuteBars || [];
    quote.value = snapshot.quote;
    marketStatus.value = snapshot.marketStatus || 'NO_DATA';
    fetchedAt.value = snapshot.fetchedAt;
    await nextTick();
    renderChart();
    return true;
  } finally {
    pendingRequests.delete(requestKey);
    if (security.value?.securityId === requestSecurityId && period.value === requestPeriod) {
      loading.value = false;
    }
  }
}
async function refresh() {
  if (refreshing.value) return;
  refreshing.value = true;
  try {
    const updated = await loadData(false);
    if (updated && bars.value.length) message.success('实时分时K已刷新');
  } finally {
    refreshing.value = false;
  }
}

async function changePeriod() {
  await loadData(false);
}

function handleOpenChange(opened) {
  if (opened) {
    loadData(false);
    startTimer();
    window.addEventListener('resize', resizeChart);
  } else {
    stopTimer();
    window.removeEventListener('resize', resizeChart);
  }
}

function renderChart() {
  if (!chartRef.value || !bars.value.length) return;
  if (!chart || chart.getDom() !== chartRef.value) {
    chart?.dispose();
    chart = echarts.init(chartRef.value);
  }
  const metricRows = addLineMetrics(bars.value, quote.value?.prevClose);
  const rows = metricRows;
  const labels = formatAxisLabels(rows);
  const labelInterval = createLabelInterval(labels);
  const candles = rows.map((item) => [item.openPrice, item.closePrice, item.lowPrice, item.highPrice]);
  const lineMode = chartType.value === 'line';
  const priceName = lineMode ? '价格' : period.value + '分钟K';
  const priceSeries = lineMode
    ? {
      name: priceName,
      type: 'line',
      data: rows.map((item) => item.closePrice),
      showSymbol: false,
      connectNulls: false,
      lineStyle: { width: 1.8, color: '#1677ff' },
      itemStyle: { color: '#1677ff' },
    }
    : {
      name: priceName,
      type: 'candlestick',
      data: candles,
      itemStyle: { color: '#cf1322', color0: '#07885a', borderColor: '#cf1322', borderColor0: '#07885a' },
    };
  const averageSeries = {
    name: '均价',
    type: 'line',
    data: rows.map((item) => item.averagePrice),
    showSymbol: false,
    connectNulls: false,
    lineStyle: { width: 1.5, color: '#d48806' },
    itemStyle: { color: '#d48806' },
  };
  const start = lineMode ? 0 : rows.length > 80 ? Math.max(0, (rows.length - 80) / rows.length * 100) : 0;
  chart.setOption({
    animation: false,
    tooltip: {
      trigger: 'axis',
      confine: true,
      axisPointer: { type: 'cross' },
      formatter: (params) => formatTooltip(params, rows),
    },
    axisPointer: { link: [{ xAxisIndex: 'all' }] },
    legend: { data: lineMode ? ['价格', '均价', '成交量'] : [priceName, '成交量'], top: 0, itemWidth: 14, textStyle: { fontSize: 10 } },
    grid: [
      { left: 48, right: 12, top: 34, height: '56%' },
      { left: 48, right: 12, top: '73%', height: '12%' },
    ],
    xAxis: [
      {
        type: 'category',
        data: labels,
        boundaryGap: true,
        axisLabel: {
          fontSize: 10,
          hideOverlap: true,
          interval: labelInterval,
          color: (value) => value === '11:30/13:00' ? '#d48806' : '#666',
        },
      },
      { type: 'category', gridIndex: 1, data: labels, boundaryGap: true, axisLabel: { show: false }, axisTick: { show: false } },
    ],
    yAxis: [
      { scale: true, axisLabel: { fontSize: 9, formatter: formatAxisPrice }, splitLine: { lineStyle: { color: '#edf0f2' } } },
      { scale: true, gridIndex: 1, splitNumber: 2, axisLabel: { fontSize: 9, formatter: formatCompact }, splitLine: { show: false } },
    ],
    dataZoom: [
      { type: 'inside', xAxisIndex: [0, 1], start, end: 100 },
      { type: 'slider', xAxisIndex: [0, 1], start, end: 100, bottom: 2, height: 18, borderColor: '#e2e5e8' },
    ],
    series: [
      priceSeries,
      ...(lineMode ? [averageSeries] : []),
      {
        name: '成交量',
        type: 'bar',
        xAxisIndex: 1,
        yAxisIndex: 1,
        data: rows.map((item) => item.volume),
        itemStyle: { color: ({ dataIndex }) => Number(rows[dataIndex]?.closePrice) >= Number(rows[dataIndex]?.openPrice) ? '#e59b9f' : '#78b7a4' },
      },
    ],
  }, true);
  chart.resize();
}

function addLineMetrics(rows, previousCloseValue) {
  const previousClose = Number(previousCloseValue);
  let cumulativeVolume = 0;
  let cumulativeAmount = 0;
  return rows.map((row) => {
    const volume = Number(row.volume);
    const amount = Number(row.amount);
    if (Number.isFinite(volume) && volume > 0) cumulativeVolume += volume;
    if (Number.isFinite(amount) && amount > 0) cumulativeAmount += amount;
    const closePrice = Number(row.closePrice);
    const changeAmount = Number.isFinite(closePrice) && Number.isFinite(previousClose)
      ? closePrice - previousClose : undefined;
    return {
      ...row,
      averagePrice: cumulativeVolume > 0 ? cumulativeAmount / cumulativeVolume : undefined,
      changeAmount,
      changePct: Number.isFinite(changeAmount) && previousClose ? changeAmount / previousClose * 100 : undefined,
    };
  });
}

function formatAxisLabels(rows) {
  let previousTime = '';
  return rows.map((row, index) => {
    const currentTime = String(row.time || '').slice(11, 16);
    let label = currentTime;
    if (index === 0 && currentTime <= '09:35') label = '09:30';
    if (previousTime && previousTime <= '11:30' && currentTime >= '13:00') label = '11:30/13:00';
    if (index === rows.length - 1 && currentTime >= '14:55') label = '15:00';
    previousTime = currentTime;
    return label;
  });
}

function createLabelInterval(labels) {
  return (index, value) => index === 0 || index === labels.length - 1 || value === '11:30/13:00';
}
function formatTooltip(params, rows) {
  const first = Array.isArray(params) ? params[0] : params;
  const row = rows[first?.dataIndex];
  if (!row) return '';

  const title = '<div class="mobile-kline-tooltip"><strong>' + String(row.time || '--').replace('T', ' ') +
    '</strong> <span>' + period.value + '分钟' + (chartType.value === 'line' ? '折线' : 'K') + '</span></div>';
  if (chartType.value === 'line') {
    return [
      title,
      tooltipRow('价格', formatPrice(row.closePrice)),
      tooltipRow('均价', formatPrice(row.averagePrice)),
      tooltipRow('涨跌额', formatSigned(row.changeAmount), changeColor(row.changeAmount)),
      tooltipRow('涨跌幅', formatPercent(row.changePct), changeColor(row.changeAmount)),
      tooltipRow('成交量', formatLots(row.volume)),
    ].join('');
  }
  return [
    title,
    tooltipRow('开盘', formatPrice(row.openPrice)),
    tooltipRow('价格', formatPrice(row.closePrice)),
    tooltipRow('最低', formatPrice(row.lowPrice)),
    tooltipRow('最高', formatPrice(row.highPrice)),
    tooltipRow('成交量', formatVolume(row.volume)),
    tooltipRow('成交额', formatAmount(row.amount)),
  ].join('');
}

function tooltipRow(label, value, color) {
  const style = color ? ' style="color:' + color + '"' : '';
  return '<div class="mobile-kline-tooltip-row"><span>' + label + '</span><b' + style + '>' + value + '</b></div>';
}
function formatPrice(value) {
  const number = Number(value);
  return value != null && value !== '' && Number.isFinite(number) ? number.toFixed(number < 10 ? 3 : 2) : '--';
}
function formatSigned(value) {
  const number = Number(value);
  return value != null && value !== '' && Number.isFinite(number) ? (number > 0 ? '+' : '') + number.toFixed(2) : '--';
}
function formatRatioPercent(value) {
  const number = Number(value);
  return value != null && value !== '' && Number.isFinite(number) ? (number > 0 ? '+' : '') + (number * 100).toFixed(2) + '%' : '--';
}
function formatPercentPoint(value) {
  const number = Number(value);
  return value != null && value !== '' && Number.isFinite(number) ? number.toFixed(2) + '%' : '--';
}
function formatPlainNumber(value) {
  const number = Number(value);
  return value != null && value !== '' && Number.isFinite(number) ? number.toFixed(2) : '--';
}
function formatPercent(value) {
  const number = Number(value);
  return Number.isFinite(number) ? (number > 0 ? '+' : '') + number.toFixed(2) + '%' : '--';
}
function formatLots(value) {
  const number = Number(value);
  return value != null && value !== '' && Number.isFinite(number)
    ? (number / 100).toLocaleString('zh-CN', { maximumFractionDigits: 2 }) + '手'
    : '--';
}
function changeColor(value) {
  return Number(value) > 0 ? '#cf1322' : Number(value) < 0 ? '#07885a' : '#333940';
}
function formatAxisPrice(value) {
  const number = Number(value);
  return Number.isFinite(number) ? number.toFixed(number < 10 ? 2 : 1) : '--';
}
function formatCompact(value) {
  const number = Number(value);
  if (!Number.isFinite(number)) return '--';
  return Math.abs(number) >= 1e8 ? (number / 1e8).toFixed(0) + '亿' : (number / 1e4).toFixed(0) + '万';
}
function formatVolume(value) {
  const number = Number(value);
  if (!Number.isFinite(number)) return '--';
  return Math.abs(number) >= 1e8 ? (number / 1e8).toFixed(2) + '亿股' : (number / 1e4).toFixed(2) + '万股';
}
function formatAmount(value) {
  const number = Number(value);
  if (value == null || value === '' || !Number.isFinite(number)) return '--';
  return Math.abs(number) >= 1e8 ? (number / 1e8).toFixed(2) + '亿元' : (number / 1e4).toFixed(2) + '万元';
}
function priceClass(value) {
  return Number(value) > 0 ? 'price-up' : Number(value) < 0 ? 'price-down' : '';
}
function isTradingTime() {
  const now = new Date();
  const day = now.getDay();
  const time = now.getHours() * 100 + now.getMinutes();
  return day >= 1 && day <= 5 && ((time >= 930 && time <= 1130) || (time >= 1300 && time <= 1500));
}
function startTimer() {
  stopTimer();
  timer = window.setInterval(() => {
    if (visible.value && !document.hidden && isTradingTime()) loadData(false);
  }, 5000);
}
function stopTimer() {
  if (timer) window.clearInterval(timer);
  timer = undefined;
}
function resizeChart() {
  chart?.resize();
}

onBeforeUnmount(() => {
  stopTimer();
  window.removeEventListener('resize', resizeChart);
  chart?.dispose();
});

defineExpose({ open });
</script>

<style scoped>
.drawer-title { min-width: 0; display: flex; align-items: baseline; gap: 8px; }
.drawer-title strong { overflow: hidden; font-size: 15px; text-overflow: ellipsis; white-space: nowrap; }
.drawer-title span { color: #858d96; font-size: 11px; }
.minute-toolbar { display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: 8px; margin-bottom: 12px; }
.quote-primary { display: flex; align-items: baseline; gap: 8px; padding: 9px 12px; border: 1px solid #e1e5e8; border-bottom: 0; border-radius: 7px 7px 0 0; background: #fafbfc; }
.quote-primary > span { color: #818992; font-size: 10px; }
.quote-primary > strong { color: #25313c; font-size: 23px; line-height: 1.2; }
.quote-primary > small { margin-left: auto; color: #69737d; font-size: 11px; white-space: nowrap; }
.quote-summary { overflow: hidden; border: 1px solid #e1e5e8; border-radius: 0 0 7px 7px; display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); }
.quote-summary > div { min-width: 0; min-height: 47px; padding: 7px 4px; border-right: 1px solid #edf0f2; border-bottom: 1px solid #edf0f2; text-align: center; display: flex; flex-direction: column; justify-content: center; gap: 3px; }
.quote-summary > div:nth-child(3n) { border-right: 0; }
.quote-summary > div:nth-last-child(-n + 3) { border-bottom: 0; }
.quote-summary span { color: #818992; font-size: 10px; white-space: nowrap; }
.quote-summary strong { overflow: hidden; color: #25313c; font-size: 12px; text-overflow: ellipsis; white-space: nowrap; }
.chart-heading { min-height: 42px; display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.chart-heading > div { display: flex; align-items: center; gap: 5px; }
.chart-heading :deep(.ant-tag) { margin-inline-end: 0; }
.chart-heading :deep(.ant-segmented) { flex: none; }
.quote-time { margin: -5px 0 4px; color: #858d96; font-size: 10px; text-align: right; }

.minute-chart { width: 100%; height: min(370px, 46vh); min-height: 290px; }
.data-note { margin: 8px 0 0; color: #8a929b; font-size: 10px; line-height: 1.5; text-align: center; }
.price-up { color: #cf1322; }
.price-down { color: #07885a; }
:global(.mobile-kline-tooltip) { margin-bottom: 5px; white-space: nowrap; }
:global(.mobile-kline-tooltip span) { margin-left: 5px; color: #d4380d; font-size: 10px; }
:global(.mobile-kline-tooltip-row) { min-width: 132px; display: flex; justify-content: space-between; gap: 14px; line-height: 21px; }
:global(.mobile-kline-tooltip-row span) { color: #737b84; }

@media (max-width: 360px) {
  .minute-toolbar { grid-template-columns: 1fr; }
  .minute-toolbar :deep(.ant-btn) { width: 100%; }
  .quote-primary { align-items: flex-start; flex-wrap: wrap; }
  .quote-primary > small { margin-left: 0; }
}
</style>