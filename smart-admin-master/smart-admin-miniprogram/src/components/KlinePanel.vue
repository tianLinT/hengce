<template>
  <view v-if="visible" class="overlay">
    <scroll-view scroll-y enhanced :show-scrollbar="false" :class="['sheet', 'kline-sheet', largeChart ? 'is-large-chart' : '']">
      <view class="sheet-head"><view class="sheet-title-main"><text>{{ security?.securityName || '个股行情' }}</text><text class="sheet-symbol">{{ security?.symbol || '--' }}</text></view><view class="sheet-actions"><button class="text-button" @tap="toggleLargeChart">{{ largeChart ? '退出横屏' : '横屏大图' }}</button><button class="text-button" @tap="close">关闭</button></view></view>
      <view class="detail-health-card">
        <view v-for="item in detailHealthItems" :key="item.label" :class="item.level">
          <text>{{ item.label }}</text><text class="health-value">{{ item.value }}</text><text class="health-tip">{{ item.tip }}</text>
        </view>
      </view>      <view class="chips view-chips">
        <text v-for="item in views" :key="item.value" class="chip" :class="{ active: viewMode === item.value }" @tap="changeView(item.value)">{{ item.label }}</text>
      </view>
      <view class="chips">
        <text v-for="item in activePeriods" :key="item.value" class="chip" :class="{ active: activePeriod === item.value }" @tap="changePeriod(item.value)">{{ item.label }}</text>
      </view>

      <view v-if="viewMode === 'minute'" class="quote-head">
        <view><text class="quote-price" :class="gainClass(changePct)">{{ price(currentPrice) }}</text><text class="muted">{{ quote?.quoteTime || fetchedAt || '--' }}</text></view>
        <view class="quote-meta"><text>涨跌 {{ signedPercent(changePct) }}</text><text>成交额 {{ amount(quote?.amount) }}</text></view>
      </view>
      <view v-else class="history-head">
        <text>{{ historyPeriodLabel }} · {{ displayRows.length }} 根</text>
        <text class="muted">{{ historyRange }}</text>
      </view>

      <view class="button-row chart-switch">
        <button :class="chartType === 'line' ? 'primary-button' : 'secondary-button'" @tap="switchChart('line')">折线</button>
        <button :class="chartType === 'candle' ? 'primary-button' : 'secondary-button'" @tap="switchChart('candle')">K线</button>
        <button class="secondary-button" :loading="loading" @tap="loadCurrent(true)">刷新</button>
      </view>
      <view v-if="displayRows.length" class="chart-frame"><canvas id="minuteChart" canvas-id="minuteChart" type="2d" class="chart-canvas" :style="chartCanvasStyle" @touchstart="handleChartTouch" @touchmove.stop.prevent="handleChartTouch" /><button class="chart-expand-fab" @tap.stop="toggleLargeChart">{{ largeChart ? '退出' : '放大' }}</button></view>
      <view v-else-if="!loading" class="empty">{{ viewMode === 'minute' ? '暂无当天分钟K数据' : '暂无历史K线，请先同步标的数据' }}</view>
      <view v-if="selectedRow" class="point-detail">
        <view class="point-detail-head"><text>{{ selectedTitle }}</text><text>{{ viewMode === 'minute' ? period + '分钟' : historyPeriodLabel }}</text></view>
        <view class="point-detail-grid">
          <view v-for="item in selectedMetrics" :key="item.label"><text>{{ item.label }}</text><text :class="item.className">{{ item.value }}</text></view>
        </view>
      </view>
      <view v-if="loading" class="empty">正在加载行情...</view>
      <view class="legend" v-if="displayRows.length">
        <text class="legend-price">{{ viewMode === 'minute' ? '价格' : historyPeriodLabel }}</text>
        <text v-if="viewMode === 'minute' && chartType === 'line'" class="legend-average">均价</text>
        <template v-if="viewMode === 'history'">
          <text class="ma5">MA5</text><text class="ma10">MA10</text><text class="ma20">MA20</text><text class="ma60">MA60</text>
        </template>
      </view>
      <view class="disclaimer">{{ viewMode === 'minute' ? '盘中行情用于观察与预警，正式策略信号以已收盘数据确认。' : '周K、月K由现有前复权日K聚合；五日为最近五个交易日收盘走势。' }}</view>
    </scroll-view>
  </view>
</template>

<script setup>
import { computed, getCurrentInstance, nextTick, onBeforeUnmount, ref } from 'vue';
import { quantApi } from '@/api';
import { getCurrentPagePath, isTabPage } from '@/lib/runtime-guard';
import { amount, gainClass, price, signedPercent } from '@/utils/format';

const views = [{ label: '分时K线', value: 'minute' }, { label: '历史K线', value: 'history' }];
const minutePeriods = [
  { label: '1分', value: '1' }, { label: '5分', value: '5' }, { label: '15分', value: '15' },
  { label: '30分', value: '30' }, { label: '60分', value: '60' },
];
const historyPeriods = [
  { label: '日K', value: 'day' }, { label: '周K', value: 'week' },
  { label: '月K', value: 'month' }, { label: '五日', value: '5d' },
];
const visible = ref(false);
const security = ref();
const viewMode = ref('minute');
const period = ref('1');
const historyPeriod = ref('day');
const chartType = ref('candle');
const bars = ref([]);
const historyData = ref([]);
const quote = ref();
const fetchedAt = ref('');
const loading = ref(false);
const largeChart = ref(false);
const systemInfo = uni.getSystemInfoSync();
const normalChartHeight = 360;
function resolveLargeChartHeight() {
  const info = uni.getSystemInfoSync();
  const shortSide = Math.min(Number(info.windowWidth || systemInfo.windowWidth || 390), Number(info.windowHeight || systemInfo.windowHeight || 720));
  return Math.max(270, Math.min(430, shortSide - 88));
}
const chartHeight = computed(() => largeChart.value ? resolveLargeChartHeight() : normalChartHeight);
const chartCanvasStyle = computed(() => `height: ${chartHeight.value}px`);
const instance = getCurrentInstance()?.proxy;
let requestVersion = 0;
let drawTimer;
let chartGeometry;
let tabBarHiddenByPanel = false;
const KLINE_PANEL_STATE_KEY = 'hengce_miniprogram_kline_panel_state';
const selectedIndex = ref(-1);
const activePeriods = computed(() => viewMode.value === 'minute' ? minutePeriods : historyPeriods);
const activePeriod = computed(() => viewMode.value === 'minute' ? period.value : historyPeriod.value);
const historyRows = computed(() => buildHistoryRows(historyData.value, historyPeriod.value));
const visibleHistoryRows = computed(() => {
  const limit = { day: 180, week: 156, month: 120, '5d': 5 }[historyPeriod.value] || 180;
  return historyRows.value.slice(-limit);
});
const displayRows = computed(() => viewMode.value === 'minute' ? addMinuteMetrics(bars.value) : visibleHistoryRows.value);
const selectedRow = computed(() => selectedIndex.value >= 0 ? displayRows.value[selectedIndex.value] : null);
const selectedTitle = computed(() => {
  const row = selectedRow.value;
  if (!row) return '--';
  return viewMode.value === 'minute'
    ? String(row.barEnd || row.time || '').replace('T', ' ').slice(0, 19)
    : String(row.tradeDate || row.periodStart || '--');
});
const selectedMetrics = computed(() => {
  const row = selectedRow.value;
  if (!row) return [];
  if (viewMode.value === 'minute' && chartType.value === 'line') {
    const change = minuteChangePct(row);
    return [
      { label: '价格', value: price(row.closePrice), className: gainClass(change) },
      { label: '均价', value: price(row.averagePrice) },
      { label: '涨跌幅', value: signedPercent(change), className: gainClass(change) },
      { label: '成交量', value: formatVolume(row.volume) },
      { label: '成交额', value: amount(row.amount) },
    ];
  }
  if (viewMode.value === 'minute') {
    const change = minuteChangePct(row);
    return [
      { label: '价格', value: price(row.closePrice), className: gainClass(change) },
      { label: '涨跌幅', value: signedPercent(change), className: gainClass(change) },
      { label: '开盘', value: price(row.openPrice) },
      { label: '最高', value: price(row.highPrice) },
      { label: '最低', value: price(row.lowPrice) },
      { label: '成交量', value: formatVolume(row.volume) },
      { label: '成交额', value: amount(row.amount) },
    ];
  }
  return [
    { label: '开盘', value: price(row.openPrice) },
    { label: '收盘', value: price(row.closePrice) },
    { label: '最高', value: price(row.highPrice) },
    { label: '最低', value: price(row.lowPrice) },
    { label: '成交量', value: formatVolume(row.volume) },
    { label: '成交额', value: amount(row.amount) },
  ];
});
const historyPeriodLabel = computed(() => ({ day: '日K', week: '周K', month: '月K', '5d': '五日走势' }[historyPeriod.value] || '历史'));
const historyRange = computed(() => visibleHistoryRows.value.length ? visibleHistoryRows.value[0].tradeDate + ' 至 ' + visibleHistoryRows.value[visibleHistoryRows.value.length - 1].tradeDate : '--');
const detailHealthItems = computed(() => {
  const latestDaily = visibleHistoryRows.value[visibleHistoryRows.value.length - 1]?.tradeDate || security.value?.latestKlineDate || '--';
  const minuteCount = bars.value.length;
  const industryOk = Boolean(security.value?.industryName);
  const styleOk = Boolean(security.value?.styleTag);
  const masterStatus = security.value?.masterDataStatus || 'PENDING';
  const problem = security.value?.qualityProblemReason || security.value?.masterDataMessage || '暂无同步异常';
  return [
    { label: '最近日K', value: latestDaily, tip: security.value?.expectedLatestKlineDate ? '应有 ' + security.value.expectedLatestKlineDate : '本地日K', level: latestDaily === '--' ? 'warn' : 'ok' },
    { label: '分时', value: minuteCount ? '可用' : (viewMode.value === 'minute' ? '暂无' : '待刷新'), tip: minuteCount ? minuteCount + ' 根分钟K' : '切分时刷新', level: minuteCount ? 'ok' : 'warn' },
    { label: '行业/风格', value: industryOk && styleOk ? '完整' : '待补齐', tip: (security.value?.industryName || '行业缺失') + ' · ' + (security.value?.styleTag || '风格缺失'), level: industryOk && styleOk ? 'ok' : 'warn' },
    { label: '异常', value: problem === '暂无同步异常' ? '无' : '有提示', tip: problem, level: problem === '暂无同步异常' ? 'ok' : 'warn' },
    { label: '主数据', value: masterStatusName(masterStatus), tip: security.value?.masterDataMessage || '主数据状态', level: masterStatus === 'AVAILABLE' ? 'ok' : masterStatus === 'PARTIAL' ? 'warn' : 'bad' },
  ];
});const currentPrice = computed(() => quote.value?.lastPrice ?? bars.value[bars.value.length - 1]?.closePrice);
const changePct = computed(() => {
  const current = Number(currentPrice.value); const previous = Number(quote.value?.prevClose);
  return Number.isFinite(current) && Number.isFinite(previous) && previous ? (current - previous) / previous * 100 : quote.value?.changePct;
});

function masterStatusName(status) { return { AVAILABLE: '已覆盖', PARTIAL: '部分覆盖', NO_COVERAGE: '未覆盖', PENDING: '待补齐' }[status] || status || '待补齐'; }
function currentPagePath() {
  return getCurrentPagePath();
}
function hidePageTabBar() {
  if (!isTabPage()) return;
  tabBarHiddenByPanel = true;
  uni.hideTabBar({ animation: false, fail: () => {} });
}
function restorePageTabBar() {
  if (!tabBarHiddenByPanel && !isTabPage()) return;
  tabBarHiddenByPanel = false;
  uni.showTabBar({ animation: false, fail: () => {} });
}
function persistState() {
  if (!visible.value || !security.value?.securityId) return;
  uni.setStorageSync(KLINE_PANEL_STATE_KEY, {
    page: currentPagePath(), security: security.value, viewMode: viewMode.value,
    period: period.value, historyPeriod: historyPeriod.value, chartType: chartType.value, largeChart: largeChart.value,
    updatedAt: Date.now(),
  });
}
function clearPersistedState() {
  const state = uni.getStorageSync(KLINE_PANEL_STATE_KEY) || {};
  if (!state.page || state.page === currentPagePath()) uni.removeStorageSync(KLINE_PANEL_STATE_KEY);
}
function restoreLast() {
  if (visible.value) return false;
  const state = uni.getStorageSync(KLINE_PANEL_STATE_KEY) || {};
  if (!state.security?.securityId || state.page !== currentPagePath()) return false;
  hidePageTabBar();
  security.value = state.security;
  visible.value = true;
  viewMode.value = state.viewMode === 'history' ? 'history' : 'minute';
  period.value = state.period || '1';
  historyPeriod.value = state.historyPeriod || 'day';
  chartType.value = state.chartType || (historyPeriod.value === '5d' && viewMode.value === 'history' ? 'line' : 'candle');
  largeChart.value = Boolean(state.largeChart);
  selectedIndex.value = -1; chartGeometry = undefined;
  bars.value = []; historyData.value = []; quote.value = {}; fetchedAt.value = '';
  if (viewMode.value === 'history') loadHistory(); else loadMinute(false);
  return true;
}

function open(item) {
  hidePageTabBar();
  security.value = item; visible.value = true; viewMode.value = 'minute'; period.value = '1'; historyPeriod.value = 'day'; chartType.value = 'candle'; largeChart.value = false;
  selectedIndex.value = -1; chartGeometry = undefined;
  bars.value = []; historyData.value = []; quote.value = {}; fetchedAt.value = ''; persistState(); loadMinute(false);
}
function close() {
  restorePageTabBar();
  visible.value = false;
  clearPersistedState();
  selectedIndex.value = -1; chartGeometry = undefined;
  largeChart.value = false;
  requestVersion += 1;
  if (drawTimer) clearTimeout(drawTimer);
  drawTimer = undefined;
}
async function loadMinute(forceRefresh = false) {
  if (!security.value?.securityId) return;
  const version = ++requestVersion;
  loading.value = true;
  try {
    const response = await quantApi.realtimeSnapshot(security.value.securityId, period.value, forceRefresh);
    if (!visible.value || version !== requestVersion) return;
    const snapshot = response.data || {};
    const nextBars = snapshot.minuteBars || [];
    const hasSnapshotData = nextBars.length > 0 || snapshot.quote?.lastPrice != null;
    if (hasSnapshotData || (!bars.value.length && quote.value?.lastPrice == null)) {
      bars.value = nextBars;
      quote.value = snapshot.quote || {};
      fetchedAt.value = snapshot.fetchedAt || '';
    }
    await nextTick();
    persistState();
    scheduleDraw();
  } catch (error) {
    if (version === requestVersion) showChartError(error, '分时行情加载失败');
  } finally {
    if (version === requestVersion) loading.value = false;
  }
}
async function loadHistory() {
  if (!security.value?.securityId) return;
  const version = ++requestVersion;
  loading.value = true;
  try {
    const response = await quantApi.klines({ securityId: security.value.securityId, count: 1500, adjustType: 'forward' });
    if (!visible.value || version !== requestVersion) return;
    historyData.value = [...(response.data || [])].sort((a, b) => String(a.tradeDate).localeCompare(String(b.tradeDate)));
    await nextTick();
    persistState();
    scheduleDraw();
  } catch (error) {
    if (version === requestVersion) showChartError(error, '历史K线加载失败');
  } finally {
    if (version === requestVersion) loading.value = false;
  }
}
function loadCurrent(forceRefresh = false) { return viewMode.value === 'minute' ? loadMinute(forceRefresh) : loadHistory(); }
function changeView(value) {
  selectedIndex.value = -1; chartGeometry = undefined;
  viewMode.value = value; chartType.value = 'candle';
  persistState();
  if (value === 'history' && !historyData.value.length) loadHistory(); else nextTick(scheduleDraw);
}
function changePeriod(value) {
  selectedIndex.value = -1; chartGeometry = undefined;
  if (viewMode.value === 'minute') { period.value = value; bars.value = []; persistState(); loadMinute(false); }
  else { historyPeriod.value = value; if (value === '5d') chartType.value = 'line'; else if (chartType.value === 'line') chartType.value = 'candle'; persistState(); nextTick(scheduleDraw); }
}
function switchChart(value) {
  chartType.value = historyPeriod.value === '5d' && viewMode.value === 'history' ? 'line' : value;
  persistState();
  scheduleDraw();
}
function toggleLargeChart() {
  largeChart.value = !largeChart.value;
  chartGeometry = undefined;
  persistState();
  nextTick(() => {
    scheduleDraw();
    [80, 180, 320].forEach((delay) => setTimeout(scheduleDraw, delay));
  });
}

function scheduleDraw() {
  if (drawTimer) clearTimeout(drawTimer);
  drawTimer = setTimeout(() => {
    drawTimer = undefined;
    try { draw(); } catch (error) { showChartError(error, '图表绘制失败'); }
  }, 16);
}

function showChartError(error, title) {
  console.error(title, error);
  uni.showToast({ title, icon: 'none', duration: 2200 });
}

onBeforeUnmount(() => {
  requestVersion += 1;
  if (drawTimer) clearTimeout(drawTimer);
  drawTimer = undefined;
  if (visible.value || tabBarHiddenByPanel) restorePageTabBar();
});

function draw() {
  const rows = displayRows.value;
  if (!rows.length || !visible.value) return;
  const info = uni.getSystemInfoSync();
  const fallbackWidth = Math.max(300, (largeChart.value ? Number(info.windowHeight) : Number(info.windowWidth)) - 32);
  const expectedHeight = chartHeight.value;
  try {
    uni.createSelectorQuery().in(instance).select('#minuteChart').fields({ node: true, size: true }, (res) => {
      try {
        const width = Math.max(300, Number(res?.width) || fallbackWidth);
        const height = Math.max(220, Number(res?.height) || expectedHeight);
        if (res?.node?.getContext) {
          const dpr = Math.min(3, Math.max(1, Number(uni.getSystemInfoSync().pixelRatio) || 1));
          const canvas = res.node;
          canvas.width = Math.round(width * dpr);
          canvas.height = Math.round(height * dpr);
          const rawContext = canvas.getContext('2d');
          if (rawContext.setTransform) rawContext.setTransform(dpr, 0, 0, dpr, 0, 0);
          else rawContext.scale(dpr, dpr);
          renderChart(createNativeRenderer(rawContext), width, height);
          return;
        }
        renderChart(createUniRenderer(uni.createCanvasContext('minuteChart', instance)), width, height);
      } catch (error) {
        showChartError(error, '图表绘制失败');
      }
    }).exec();
  } catch (error) {
    renderChart(createUniRenderer(uni.createCanvasContext('minuteChart', instance)), fallbackWidth, expectedHeight);
  }
}

function createNativeRenderer(ctx) {
  return {
    setFillStyle: (value) => { ctx.fillStyle = value; },
    setStrokeStyle: (value) => { ctx.strokeStyle = value; },
    setLineWidth: (value) => { ctx.lineWidth = value; },
    setFontSize: (value) => { ctx.font = `${value}px sans-serif`; },
    setLineCap: (value) => { ctx.lineCap = value; },
    fillRect: (...args) => ctx.fillRect(...args),
    clearRect: (...args) => ctx.clearRect(...args),
    beginPath: () => ctx.beginPath(),
    moveTo: (...args) => ctx.moveTo(...args),
    lineTo: (...args) => ctx.lineTo(...args),
    stroke: () => ctx.stroke(),
    fill: () => ctx.fill(),
    arc: (...args) => ctx.arc(...args),
    fillText: (...args) => ctx.fillText(...args),
    draw: () => {},
  };
}

function createUniRenderer(ctx) {
  return {
    setFillStyle: (value) => ctx.setFillStyle(value),
    setStrokeStyle: (value) => ctx.setStrokeStyle(value),
    setLineWidth: (value) => ctx.setLineWidth(value),
    setFontSize: (value) => ctx.setFontSize(value),
    setLineCap: (value) => ctx.setLineCap?.(value),
    fillRect: (...args) => ctx.fillRect(...args),
    clearRect: (...args) => ctx.clearRect?.(...args),
    beginPath: () => ctx.beginPath(),
    moveTo: (...args) => ctx.moveTo(...args),
    lineTo: (...args) => ctx.lineTo(...args),
    stroke: () => ctx.stroke(),
    fill: () => ctx.fill(),
    arc: (...args) => ctx.arc(...args),
    fillText: (...args) => ctx.fillText(...args),
    draw: (...args) => ctx.draw(...args),
  };
}

function renderChart(context, width, height) {
  const rows = displayRows.value;
  if (!rows.length || !visible.value) return;
  const padding = { left: 14, right: 48, top: 24, bottom: 26 };
  const priceBottom = Math.round(height * 0.68);
  const volumeTop = priceBottom + 20;
  const volumeBottom = height - padding.bottom;
  const bounds = resolvePriceBounds(rows);
  let min = bounds.min; let max = bounds.max;
  if (!Number.isFinite(min) || !Number.isFinite(max)) return;
  if (max === min) { max += 0.01; min -= 0.01; }
  const gap = Math.max(0.01, (max - min) * 0.06); min -= gap; max += gap;
  const plotWidth = width - padding.left - padding.right;
  const x = viewMode.value === 'minute'
    ? (index) => padding.left + tradingMinutePosition(rows[index]) / 240 * plotWidth
    : (index) => padding.left + index / Math.max(1, rows.length - 1) * plotWidth;
  const y = (value) => padding.top + (max - Number(value)) / (max - min) * (priceBottom - padding.top);
  const xPositions = rows.map((_, index) => x(index));
  chartGeometry = {
    rows, width, height, padding: { ...padding, priceBottom, volumeTop, volumeBottom }, y, xPositions,
  };
  if (selectedIndex.value >= rows.length) selectedIndex.value = rows.length - 1;

  context.clearRect?.(0, 0, width, height);
  context.setFillStyle('#ffffff'); context.fillRect(0, 0, width, height);
  drawPriceGrid(context, width, padding, priceBottom, volumeTop, volumeBottom);
  drawVolumeBars(context, rows, xPositions, width, padding, volumeTop, volumeBottom);
  if (chartType.value === 'line') drawLine(context, rows, 'closePrice', x, y, '#b42330', 2.2);
  else drawCandles(context, rows, x, y, width, { ...padding, priceBottom });
  if (viewMode.value === 'minute' && chartType.value === 'line') drawLine(context, rows, 'averagePrice', x, y, '#d48806', 1.5);
  if (viewMode.value === 'history') {
    drawLine(context, rows, 'ma5', x, y, '#7b61ff', 1.3);
    drawLine(context, rows, 'ma10', x, y, '#1677ff', 1.3);
    drawLine(context, rows, 'ma20', x, y, '#d48806', 1.3);
    drawLine(context, rows, 'ma60', x, y, '#8c8c8c', 1.2);
  }
  drawSelection(context, rows, selectedIndex.value, x, y, height, { ...padding, priceBottom, volumeTop, volumeBottom });
  context.setFillStyle('#5f6872'); context.setFontSize(10);
  context.fillText(max.toFixed(2), width - 44, padding.top + 4);
  context.fillText(min.toFixed(2), width - 44, priceBottom + 3);
  context.fillText('量', width - 42, volumeTop + 10);
  drawAxisLabels(context, rows, x, width, height, { ...padding, volumeBottom });
  context.draw(false);
}

function drawPriceGrid(context, width, padding, priceBottom, volumeTop, volumeBottom) {
  context.setStrokeStyle('#eef1f4'); context.setLineWidth(1);
  [0, 0.5, 1].forEach((ratio) => {
    const py = Math.round(padding.top + ratio * (priceBottom - padding.top)) + 0.5;
    context.beginPath(); context.moveTo(padding.left, py); context.lineTo(width - padding.right, py); context.stroke();
  });
  context.setStrokeStyle('#e2e6ea');
  context.beginPath(); context.moveTo(padding.left, Math.round(volumeTop) + 0.5); context.lineTo(width - padding.right, Math.round(volumeTop) + 0.5); context.stroke();
  context.beginPath(); context.moveTo(padding.left, Math.round(volumeBottom) + 0.5); context.lineTo(width - padding.right, Math.round(volumeBottom) + 0.5); context.stroke();
}

function drawVolumeBars(context, rows, xPositions, width, padding, volumeTop, volumeBottom) {
  const maxVolume = rows.reduce((max, row) => Math.max(max, Number(row.volume) || 0), 0);
  if (!maxVolume) return;
  const barWidth = resolveBarWidth(xPositions, width, padding, rows.length, 0.72);
  rows.forEach((row, index) => {
    const volume = Number(row.volume) || 0;
    if (!volume) return;
    const open = Number(row.openPrice); const close = Number(row.closePrice);
    const prevClose = Number(rows[index - 1]?.closePrice);
    const up = Number.isFinite(open) && Number.isFinite(close) ? close >= open : Number.isFinite(prevClose) ? close >= prevClose : true;
    const barHeight = Math.max(1, volume / maxVolume * (volumeBottom - volumeTop - 4));
    const x = xPositions[index] - barWidth / 2;
    const y = volumeBottom - barHeight;
    context.setFillStyle(up ? '#f08a96' : '#7cc8a8');
    context.fillRect(Math.round(x), y, Math.max(1, Math.round(barWidth)), barHeight);
  });
}

function resolveBarWidth(xPositions, width, padding, count, ratio = 0.62) {
  const distances = [];
  for (let index = 1; index < xPositions.length; index += 1) {
    const distance = xPositions[index] - xPositions[index - 1];
    if (Number.isFinite(distance) && distance > 0.2) distances.push(distance);
  }
  const fallback = (width - padding.left - padding.right) / Math.max(1, count);
  const base = distances.length ? Math.min(...distances) : fallback;
  return Math.max(1, Math.min(9, base * ratio));
}
function tradingMinutePosition(row) {
  const raw = String(row?.barEnd || row?.time || '');
  const matched = raw.match(/(?:T|\s)(\d{2}):(\d{2})/);
  if (!matched) return 0;
  const minutes = Number(matched[1]) * 60 + Number(matched[2]);
  if (minutes <= 570) return 0;
  if (minutes <= 690) return minutes - 570;
  if (minutes < 780) return 120;
  return Math.max(120, Math.min(240, 120 + minutes - 780));
}

function handleChartTouch(event) {
  const touch = event?.touches?.[0] || event?.changedTouches?.[0];
  if (!touch || !chartGeometry?.rows?.length) return;
  const relativeX = Number(touch.x ?? touch.offsetX);
  if (Number.isFinite(relativeX)) {
    selectChartPoint(relativeX);
    return;
  }
  const clientX = Number(touch.clientX ?? touch.pageX);
  if (!Number.isFinite(clientX)) return;
  uni.createSelectorQuery().in(instance).select('#minuteChart').boundingClientRect((rect) => {
    if (rect) selectChartPoint(clientX - rect.left);
  }).exec();
}

function selectChartPoint(relativeX) {
  const positions = chartGeometry?.xPositions || [];
  if (!positions.length) return;
  const left = chartGeometry.padding.left;
  const right = chartGeometry.width - chartGeometry.padding.right;
  const target = Math.max(left, Math.min(right, Number(relativeX)));
  let nearest = 0; let distance = Infinity;
  positions.forEach((position, index) => {
    const current = Math.abs(position - target);
    if (current < distance) { distance = current; nearest = index; }
  });
  selectedIndex.value = nearest;
  scheduleDraw();
}

function drawSelection(context, rows, index, x, y, height, padding) {
  if (index < 0 || index >= rows.length) return;
  const row = rows[index];
  const value = Number(row.closePrice);
  if (!Number.isFinite(value)) return;
  const px = x(index); const py = y(value);
  context.setStrokeStyle('#6f7780'); context.setLineWidth(1);
  context.beginPath(); context.moveTo(px, padding.top); context.lineTo(px, padding.volumeBottom || height - padding.bottom); context.stroke();
  context.beginPath(); context.moveTo(padding.left, py); context.lineTo(chartGeometry.width - padding.right, py); context.stroke();
  context.setFillStyle('#b42330'); context.beginPath(); context.arc(px, py, 3.5, 0, Math.PI * 2); context.fill();
}

function minuteChangePct(row) {
  const close = Number(row?.closePrice); const previous = Number(quote.value?.prevClose);
  return Number.isFinite(close) && Number.isFinite(previous) && previous ? (close - previous) / previous * 100 : null;
}

function formatVolume(value) {
  const number = Number(value);
  if (!Number.isFinite(number)) return '--';
  const lots = number / 100;
  return Math.abs(lots) >= 10000 ? (lots / 10000).toFixed(2) + '万手' : lots.toLocaleString('zh-CN', { maximumFractionDigits: 2 }) + '手';
}

function resolvePriceBounds(rows) {
  const keys = ['lowPrice', 'highPrice', 'closePrice', 'ma5', 'ma10', 'ma20', 'ma60', 'averagePrice'];
  let min = Infinity; let max = -Infinity;
  rows.forEach((row) => {
    keys.forEach((key) => {
      const value = Number(row[key]);
      if (!Number.isFinite(value)) return;
      if (value < min) min = value;
      if (value > max) max = value;
    });
  });
  return { min, max };
}
function drawLine(context, rows, key, x, y, color, width) {
  context.setStrokeStyle(color); context.setLineWidth(width); context.beginPath(); let started = false;
  rows.forEach((item, index) => { const value = Number(item[key]); if (!Number.isFinite(value)) return; const px = x(index); const py = y(value); if (started) context.lineTo(px, py); else { context.moveTo(px, py); started = true; } });
  if (started) context.stroke();
}
function drawCandles(context, rows, x, y, width, padding) {
  const candleWidth = Math.max(1, Math.min(8, (width - padding.left - padding.right) / rows.length * 0.62));
  rows.forEach((item, index) => {
    const open = Number(item.openPrice); const close = Number(item.closePrice); const high = Number(item.highPrice); const low = Number(item.lowPrice);
    if (![open, close, high, low].every(Number.isFinite)) return;
    const color = close >= open ? '#c51f32' : '#16865c'; const px = x(index);
    context.setStrokeStyle(color); context.setFillStyle(color); context.beginPath(); context.moveTo(px, y(high)); context.lineTo(px, y(low)); context.stroke();
    context.fillRect(px - candleWidth / 2, Math.min(y(open), y(close)), candleWidth, Math.max(1, Math.abs(y(open) - y(close))));
  });
}
function drawAxisLabels(context, rows, x, width, height, padding) {
  context.setFillStyle('#727b84'); context.setFontSize(9);
  if (viewMode.value === 'minute' && period.value === '60') {
    rows.forEach((row, index) => { const label = sixtyMinuteLabel(row, index); context.fillText(label, Math.max(2, Math.min(width - 70, x(index) - 25)), height - 7); });
    return;
  }
  if (viewMode.value === 'minute') {
    context.fillText('09:30', padding.left, height - 7); context.fillText('11:30/13:00', width / 2 - 28, height - 7); context.fillText('15:00', width - padding.right - 26, height - 7); return;
  }
  const first = String(rows[0]?.tradeDate || '').slice(5); const middle = String(rows[Math.floor(rows.length / 2)]?.tradeDate || '').slice(5); const last = String(rows[rows.length - 1]?.tradeDate || '').slice(5);
  context.fillText(first, padding.left, height - 7); context.fillText(middle, width / 2 - 16, height - 7); context.fillText(last, width - padding.right - 24, height - 7);
}
function sixtyMinuteLabel(row, index) {
  const ranges = ['09:30-10:30', '10:30-11:30', '13:00-14:00', '14:00-15:00'];
  const start = String(row.barStart || '').slice(11, 16); const end = String(row.barEnd || row.time || '').slice(11, 16);
  return start && end && start !== end ? start + '-' + end : (ranges[index] || end || '--');
}
function addMinuteMetrics(rows) {
  let volume = 0; let value = 0;
  return rows.map((row) => { volume += Number(row.volume) || 0; value += Number(row.amount) || 0; return { ...row, averagePrice: volume > 0 ? value / volume : null }; });
}
function buildHistoryRows(rows, targetPeriod) {
  const sorted = [...rows].sort((a, b) => String(a.tradeDate).localeCompare(String(b.tradeDate)));
  if (targetPeriod === '5d') return withMovingAverages(sorted.slice(-5));
  if (targetPeriod === 'day') return withMovingAverages(sorted);
  const groups = new Map();
  sorted.forEach((row) => { const key = targetPeriod === 'week' ? weekKey(row.tradeDate) : String(row.tradeDate || '').slice(0, 7); if (!groups.has(key)) groups.set(key, []); groups.get(key).push(row); });
  return withMovingAverages([...groups.values()].map((items) => {
    const first = items[0]; const last = items[items.length - 1];
    return { ...last, periodStart: first.tradeDate, openPrice: first.openPrice, highPrice: Math.max(...items.map((item) => Number(item.highPrice)).filter(Number.isFinite)), lowPrice: Math.min(...items.map((item) => Number(item.lowPrice)).filter(Number.isFinite)), closePrice: last.closePrice, volume: sum(items, 'volume'), amount: sum(items, 'amount') };
  }));
}
function weekKey(value) { const date = new Date(String(value) + 'T00:00:00Z'); date.setUTCDate(date.getUTCDate() - ((date.getUTCDay() + 6) % 7)); return date.toISOString().slice(0, 10); }
function sum(rows, key) { return rows.reduce((total, row) => total + (Number(row[key]) || 0), 0); }
function withMovingAverages(rows) {
  return rows.map((row, index) => { const result = { ...row }; [5, 10, 20, 60].forEach((length) => { const values = rows.slice(index - length + 1, index + 1).map((item) => Number(item.closePrice)); result['ma' + length] = index + 1 >= length && values.every(Number.isFinite) ? values.reduce((total, value) => total + value, 0) / length : null; }); return result; });
}
defineExpose({ open, close, restoreLast });
</script>

<style scoped>
.detail-health-card { display: flex; gap: 12rpx; overflow-x: auto; margin: 0 -2rpx 16rpx; padding: 2rpx 2rpx 6rpx; }
.detail-health-card view { flex: 0 0 214rpx; min-width: 0; padding: 14rpx 16rpx; border: 1rpx solid #e2e7ec; border-radius: 20rpx; background: linear-gradient(180deg,#fff,#fafbfc); box-shadow: 0 8rpx 20rpx rgba(21,35,52,.05); }
.detail-health-card text { display: block; color: #858d96; font-size: 19rpx; }
.detail-health-card .health-value { margin-top: 5rpx; overflow: hidden; color: #28323c; font-size: 23rpx; font-weight: 700; text-overflow: ellipsis; white-space: nowrap; }
.detail-health-card .health-tip { margin-top: 5rpx; overflow: hidden; color: #929aa3; font-size: 19rpx; text-overflow: ellipsis; white-space: nowrap; }
.detail-health-card .ok .health-value { color: #07885a; }
.detail-health-card .warn .health-value { color: #ad6800; }
.detail-health-card .bad .health-value { color: #cf1322; }
.kline-sheet { height: 92vh; max-height: 92vh; padding-bottom: calc(30rpx + env(safe-area-inset-bottom)); overscroll-behavior: contain; }
.kline-sheet.is-large-chart { position: fixed; z-index: 80; top: 50%; left: 50%; width: 100vh; height: 100vw; max-height: none; box-sizing: border-box; padding: 14rpx 20rpx; border-radius: 0; transform: translate(-50%, -50%) rotate(90deg); transform-origin: center center; overflow: hidden; background: #0f1722; color: #dce5ef; }
.kline-sheet.is-large-chart .detail-health-card, .kline-sheet.is-large-chart .point-detail, .kline-sheet.is-large-chart .disclaimer, .kline-sheet.is-large-chart .legend { display: none; }
.kline-sheet.is-large-chart .sheet-head { min-height: 50rpx; color: #eef3f8; }
.kline-sheet.is-large-chart .sheet-symbol, .kline-sheet.is-large-chart .muted, .kline-sheet.is-large-chart .quote-meta { color: #8d99a8; }
.kline-sheet.is-large-chart .text-button { color: #dce5ef; line-height: 48rpx; }
.kline-sheet.is-large-chart .view-chips { padding-bottom: 4rpx; margin-bottom: 6rpx; border-bottom-color: rgba(255,255,255,.08); }
.kline-sheet.is-large-chart .chips { gap: 8rpx; margin-bottom: 6rpx; }
.kline-sheet.is-large-chart .chip { min-height: 44rpx; padding: 0 18rpx; line-height: 44rpx; background: rgba(255,255,255,.08); color: #c8d2dd; }
.kline-sheet.is-large-chart .chip.active { background: #b42330; color: #fff; }
.kline-sheet.is-large-chart .quote-head, .kline-sheet.is-large-chart .history-head { margin: 6rpx 0; padding: 8rpx 14rpx; border-color: rgba(255,255,255,.08); border-radius: 16rpx; background: rgba(255,255,255,.06); box-shadow: none; }
.kline-sheet.is-large-chart .quote-price { font-size: 34rpx; }
.kline-sheet.is-large-chart .button-row { margin: 6rpx 0; }
.kline-sheet.is-large-chart .chart-switch button { min-height: 48rpx; line-height: 48rpx; font-size: 21rpx; }
.sheet-title-main { min-width: 0; display: flex; flex-direction: column; }
.sheet-title-main > text:first-child { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.sheet-symbol { margin-top: 4rpx; color: #8a929b; font-size: 20rpx; }
.sheet-actions { flex: none; display: flex; align-items: center; gap: 10rpx; }
.text-button { margin: 0; padding: 0 12rpx; background: transparent; color: #69727b; font-size: 24rpx; line-height: 56rpx; }
.view-chips { padding-bottom: 12rpx; border-bottom: 1rpx solid #edf0f2; margin-bottom: 14rpx; }
.quote-head, .history-head { margin: 18rpx 0; padding: 20rpx 22rpx; border: 1rpx solid #e2e6e9; border-radius: 20rpx; background: linear-gradient(135deg,#fff8f8,#fbfdff); display: flex; justify-content: space-between; box-shadow: 0 8rpx 20rpx rgba(21,35,52,.045); }
.quote-head > view { display: flex; flex-direction: column; }
.quote-price { font-size: 42rpx; font-weight: 700; }
.quote-meta { text-align: right; color: #69727b; font-size: 22rpx; gap: 8rpx; }
.history-head { flex-direction: column; gap: 8rpx; color: #28333d; font-size: 24rpx; }
.chart-switch button { min-height: 64rpx; line-height: 64rpx; font-size: 23rpx; }
.chart-frame { position: relative; overflow: hidden; border: 1rpx solid #e0e5ea; border-radius: 22rpx; background: #fff; box-shadow: 0 12rpx 28rpx rgba(21,35,52,.06); }
.chart-canvas { width: 100%; min-height: 720rpx; margin: 10rpx 0 4rpx; background: #fff; border-radius: 22rpx; }
.chart-expand-fab { position: absolute; right: 18rpx; bottom: 24rpx; min-width: 84rpx; height: 54rpx; padding: 0 16rpx; border-radius: 30rpx; background: rgba(255,255,255,.92); color: #69727b; font-size: 22rpx; line-height: 54rpx; box-shadow: 0 8rpx 24rpx rgba(31,45,61,.14); }
.is-large-chart .chart-frame { margin-top: 4rpx; border-color: rgba(255,255,255,.08); border-radius: 18rpx; background: #fff; box-shadow: none; }
.is-large-chart .chart-canvas { min-height: 0; margin: 0; border-radius: 18rpx; }
.is-large-chart .chart-expand-fab { right: 16rpx; bottom: 14rpx; background: rgba(15,23,34,.72); color: #fff; box-shadow: 0 8rpx 24rpx rgba(0,0,0,.22); }
.point-detail { margin: 14rpx 0; padding: 18rpx 20rpx; border: 1rpx solid #e0e4e8; border-radius: 20rpx; background: linear-gradient(135deg,#fff7f0,#f8fbff); }
.point-detail-head { padding-bottom: 10rpx; border-bottom: 1rpx solid #e4e7ea; display: flex; justify-content: space-between; color: #2d3339; font-size: 21rpx; font-weight: 700; }
.point-detail-head text:last-child { color: #8a929b; font-weight: 400; }
.point-detail-grid { padding-top: 10rpx; display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10rpx 14rpx; }
.point-detail-grid view { min-width: 0; display: flex; flex-direction: column; }
.point-detail-grid text:first-child { color: #8a929b; font-size: 19rpx; }
.point-detail-grid text:last-child { margin-top: 3rpx; color: #30363c; font-size: 22rpx; font-weight: 600; overflow-wrap: anywhere; }
.legend { display: flex; justify-content: center; flex-wrap: wrap; gap: 18rpx; margin-bottom: 12rpx; font-size: 19rpx; }
.legend-price { color: #b42330; } .legend-average, .ma20 { color: #d48806; } .ma5 { color: #7b61ff; } .ma10 { color: #1677ff; } .ma60 { color: #8c8c8c; }
</style>






