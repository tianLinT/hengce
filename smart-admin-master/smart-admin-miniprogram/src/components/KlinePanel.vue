<template>
  <view v-if="visible" class="overlay">
    <scroll-view scroll-y enhanced :show-scrollbar="false" class="sheet kline-sheet">
      <view class="sheet-head"><text>{{ security?.securityName || '个股行情' }}</text><button class="text-button" @tap="close">关闭</button></view>
      <view class="chips view-chips">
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
      <canvas v-if="displayRows.length" canvas-id="minuteChart" id="minuteChart" class="chart-canvas" @touchstart="handleChartTouch" @touchmove.stop.prevent="handleChartTouch" />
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
import { computed, getCurrentInstance, nextTick, ref } from 'vue';
import { quantApi } from '@/api';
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
const chartType = ref('line');
const bars = ref([]);
const historyData = ref([]);
const quote = ref();
const fetchedAt = ref('');
const loading = ref(false);
const instance = getCurrentInstance()?.proxy;
let requestVersion = 0;
let drawTimer;
let chartGeometry;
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
const currentPrice = computed(() => quote.value?.lastPrice ?? bars.value[bars.value.length - 1]?.closePrice);
const changePct = computed(() => {
  const current = Number(currentPrice.value); const previous = Number(quote.value?.prevClose);
  return Number.isFinite(current) && Number.isFinite(previous) && previous ? (current - previous) / previous * 100 : quote.value?.changePct;
});

function open(item) {
  uni.hideTabBar({ animation: false, fail: () => {} });
  security.value = item; visible.value = true; viewMode.value = 'minute'; period.value = '1'; historyPeriod.value = 'day'; chartType.value = 'line';
  selectedIndex.value = -1; chartGeometry = undefined;
  bars.value = []; historyData.value = []; quote.value = {}; fetchedAt.value = ''; loadMinute(false);
}
function close() {
  uni.showTabBar({ animation: false, fail: () => {} });
  visible.value = false;
  selectedIndex.value = -1; chartGeometry = undefined;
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
  viewMode.value = value; chartType.value = 'line';
  if (value === 'history' && !historyData.value.length) loadHistory(); else nextTick(scheduleDraw);
}
function changePeriod(value) {
  selectedIndex.value = -1; chartGeometry = undefined;
  if (viewMode.value === 'minute') { period.value = value; bars.value = []; loadMinute(false); }
  else { historyPeriod.value = value; if (value === '5d') chartType.value = 'line'; nextTick(scheduleDraw); }
}
function switchChart(value) {
  chartType.value = historyPeriod.value === '5d' && viewMode.value === 'history' ? 'line' : value;
  scheduleDraw();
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

function draw() {
  const rows = displayRows.value;
  if (!rows.length || !visible.value) return;
  const width = Math.max(280, uni.getSystemInfoSync().windowWidth - 32); const height = 250;
  const padding = { left: 12, right: 46, top: 28, bottom: 30 };
  const bounds = resolvePriceBounds(rows);
  let min = bounds.min; let max = bounds.max;
  if (!Number.isFinite(min) || !Number.isFinite(max)) return;
  if (max === min) { max += 0.01; min -= 0.01; }
  const gap = (max - min) * 0.04; min -= gap; max += gap;
  const plotWidth = width - padding.left - padding.right;
  const x = viewMode.value === 'minute'
    ? (index) => padding.left + tradingMinutePosition(rows[index]) / 240 * plotWidth
    : (index) => padding.left + index / Math.max(1, rows.length - 1) * plotWidth;
  const y = (value) => padding.top + (max - Number(value)) / (max - min) * (height - padding.top - padding.bottom);
  chartGeometry = {
    rows, width, height, padding, y,
    xPositions: rows.map((_, index) => x(index)),
  };
  if (selectedIndex.value >= rows.length) selectedIndex.value = rows.length - 1;
  const context = uni.createCanvasContext('minuteChart', instance);
  context.setFillStyle('#ffffff'); context.fillRect(0, 0, width, height);
  context.setStrokeStyle('#edf0f2'); context.setLineWidth(1);
  [0, 0.5, 1].forEach((ratio) => { const py = padding.top + ratio * (height - padding.top - padding.bottom); context.beginPath(); context.moveTo(padding.left, py); context.lineTo(width - padding.right, py); context.stroke(); });
  if (chartType.value === 'line') drawLine(context, rows, 'closePrice', x, y, '#b42330', 1.8);
  else drawCandles(context, rows, x, y, width, padding);
  if (viewMode.value === 'minute' && chartType.value === 'line') drawLine(context, rows, 'averagePrice', x, y, '#d48806', 1.2);
  if (viewMode.value === 'history') {
    drawLine(context, rows, 'ma5', x, y, '#7b61ff', 1);
    drawLine(context, rows, 'ma10', x, y, '#1677ff', 1);
    drawLine(context, rows, 'ma20', x, y, '#d48806', 1);
    drawLine(context, rows, 'ma60', x, y, '#8c8c8c', 1);
  }
  drawSelection(context, rows, selectedIndex.value, x, y, height, padding);
  context.setFillStyle('#727b84'); context.setFontSize(9);
  context.fillText(max.toFixed(2), width - 42, padding.top + 3); context.fillText(min.toFixed(2), width - 42, height - padding.bottom + 3);
  drawAxisLabels(context, rows, x, width, height, padding);
  context.draw(false);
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
  context.setStrokeStyle('#7f8790'); context.setLineWidth(0.8);
  context.beginPath(); context.moveTo(px, padding.top); context.lineTo(px, height - padding.bottom); context.stroke();
  context.beginPath(); context.moveTo(padding.left, py); context.lineTo(chartGeometry.width - padding.right, py); context.stroke();
  context.setFillStyle('#b42330'); context.beginPath(); context.arc(px, py, 3, 0, Math.PI * 2); context.fill();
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
defineExpose({ open, close });
</script>

<style scoped>
.kline-sheet { height: 92vh; max-height: 92vh; padding-bottom: calc(30rpx + env(safe-area-inset-bottom)); overscroll-behavior: contain; }
.text-button { margin: 0; padding: 0 12rpx; background: transparent; color: #69727b; font-size: 24rpx; line-height: 56rpx; }
.view-chips { padding-bottom: 12rpx; border-bottom: 1rpx solid #edf0f2; margin-bottom: 14rpx; }
.quote-head, .history-head { margin: 20rpx 0; padding: 18rpx 20rpx; border: 1rpx solid #e2e6e9; border-radius: 10rpx; background: #fff; display: flex; justify-content: space-between; }
.quote-head > view { display: flex; flex-direction: column; }
.quote-price { font-size: 42rpx; font-weight: 700; }
.quote-meta { text-align: right; color: #69727b; font-size: 22rpx; gap: 8rpx; }
.history-head { flex-direction: column; gap: 8rpx; color: #28333d; font-size: 24rpx; }
.chart-switch button { min-height: 64rpx; line-height: 64rpx; font-size: 23rpx; }
.chart-canvas { width: 100%; height: 500rpx; margin: 18rpx 0 8rpx; border: 1rpx solid #e7eaed; background: #fff; }
.point-detail { margin: 0 0 14rpx; padding: 16rpx 18rpx; border: 1rpx solid #e0e4e8; border-radius: 8rpx; background: #f8f9fa; }
.point-detail-head { padding-bottom: 10rpx; border-bottom: 1rpx solid #e4e7ea; display: flex; justify-content: space-between; color: #2d3339; font-size: 21rpx; font-weight: 700; }
.point-detail-head text:last-child { color: #8a929b; font-weight: 400; }
.point-detail-grid { padding-top: 10rpx; display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10rpx 14rpx; }
.point-detail-grid view { min-width: 0; display: flex; flex-direction: column; }
.point-detail-grid text:first-child { color: #8a929b; font-size: 19rpx; }
.point-detail-grid text:last-child { margin-top: 3rpx; color: #30363c; font-size: 22rpx; font-weight: 600; overflow-wrap: anywhere; }
.legend { display: flex; justify-content: center; flex-wrap: wrap; gap: 18rpx; margin-bottom: 12rpx; font-size: 19rpx; }
.legend-price { color: #b42330; } .legend-average, .ma20 { color: #d48806; } .ma5 { color: #7b61ff; } .ma10 { color: #1677ff; } .ma60 { color: #8c8c8c; }
</style>
