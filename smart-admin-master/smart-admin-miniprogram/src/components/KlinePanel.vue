<template>
  <view v-if="visible" class="overlay" @tap.self="close">
    <view class="sheet kline-sheet">
      <view class="sheet-head"><text>{{ security?.securityName || '分时K线' }}</text><button class="text-button" @tap="close">关闭</button></view>
      <view class="chips">
        <text v-for="item in periods" :key="item.value" class="chip" :class="{ active: period === item.value }" @tap="changePeriod(item.value)">{{ item.label }}</text>
      </view>
      <view class="quote-head">
        <view><text class="quote-price" :class="gainClass(changePct)">{{ price(currentPrice) }}</text><text class="muted">{{ quote?.quoteTime || fetchedAt || '--' }}</text></view>
        <view class="quote-meta"><text>涨跌 {{ signedPercent(changePct) }}</text><text>成交额 {{ amount(quote?.amount) }}</text></view>
      </view>
      <view class="button-row chart-switch"><button :class="chartType === 'line' ? 'primary-button' : 'secondary-button'" @tap="switchChart('line')">折线</button><button :class="chartType === 'candle' ? 'primary-button' : 'secondary-button'" @tap="switchChart('candle')">K线</button><button class="secondary-button" :loading="loading" @tap="load(true)">刷新</button></view>
      <canvas v-if="bars.length" canvas-id="minuteChart" id="minuteChart" class="chart-canvas" />
      <view v-else-if="!loading" class="empty">暂无当天分钟K数据</view>
      <view v-if="loading" class="empty">正在加载行情...</view>
      <view class="disclaimer">盘中行情用于观察与预警，正式策略信号以已收盘数据确认。</view>
    </view>
  </view>
</template>

<script setup>
import { computed, getCurrentInstance, nextTick, ref } from 'vue';
import { quantApi } from '@/api';
import { amount, gainClass, price, signedPercent } from '@/utils/format';

const visible = ref(false);
const security = ref();
const period = ref('1');
const chartType = ref('line');
const bars = ref([]);
const quote = ref();
const fetchedAt = ref('');
const loading = ref(false);
const instance = getCurrentInstance()?.proxy;
const periods = [{ label: '1分钟', value: '1' }, { label: '5分钟', value: '5' }, { label: '15分钟', value: '15' }];
const currentPrice = computed(() => quote.value?.lastPrice ?? bars.value[bars.value.length - 1]?.closePrice);
const changePct = computed(() => {
  const current = Number(currentPrice.value);
  const previous = Number(quote.value?.prevClose);
  return Number.isFinite(current) && Number.isFinite(previous) && previous ? (current - previous) / previous * 100 : quote.value?.changePct;
});

function open(item) { security.value = item; visible.value = true; bars.value = []; load(true); }
function close() { visible.value = false; }
async function load(forceRefresh = false) {
  if (!security.value?.securityId) return;
  loading.value = true;
  try {
    const response = await quantApi.realtimeSnapshot(security.value.securityId, period.value, forceRefresh);
    const snapshot = response.data || {};
    bars.value = snapshot.minuteBars || [];
    quote.value = snapshot.quote || {};
    fetchedAt.value = snapshot.fetchedAt || '';
    await nextTick();
    draw();
  } finally { loading.value = false; }
}
function changePeriod(value) { period.value = value; bars.value = []; load(true); }
function switchChart(value) { chartType.value = value; draw(); }
function draw() {
  if (!bars.value.length || !visible.value) return;
  const width = Math.max(280, uni.getSystemInfoSync().windowWidth - 32);
  const height = 230;
  const padding = { left: 10, right: 44, top: 14, bottom: 26 };
  const rows = bars.value;
  const lows = rows.map((item) => Number(item.lowPrice ?? item.closePrice)).filter(Number.isFinite);
  const highs = rows.map((item) => Number(item.highPrice ?? item.closePrice)).filter(Number.isFinite);
  let min = Math.min(...lows);
  let max = Math.max(...highs);
  if (!Number.isFinite(min) || !Number.isFinite(max)) return;
  if (max === min) { max += 0.01; min -= 0.01; }
  const x = (index) => padding.left + index / Math.max(1, rows.length - 1) * (width - padding.left - padding.right);
  const y = (value) => padding.top + (max - Number(value)) / (max - min) * (height - padding.top - padding.bottom);
  const context = uni.createCanvasContext('minuteChart', instance);
  context.setFillStyle('#ffffff'); context.fillRect(0, 0, width, height);
  context.setStrokeStyle('#edf0f2'); context.setLineWidth(1);
  [0, 0.5, 1].forEach((ratio) => { const lineY = padding.top + ratio * (height - padding.top - padding.bottom); context.beginPath(); context.moveTo(padding.left, lineY); context.lineTo(width - padding.right, lineY); context.stroke(); });
  if (chartType.value === 'line') {
    context.setStrokeStyle('#b42330'); context.setLineWidth(1.5); context.beginPath();
    rows.forEach((item, index) => { const px = x(index); const py = y(item.closePrice); if (index) context.lineTo(px, py); else context.moveTo(px, py); });
    context.stroke();
  } else {
    const candleWidth = Math.max(1, Math.min(5, (width - padding.left - padding.right) / rows.length * 0.65));
    rows.forEach((item, index) => {
      const open = Number(item.openPrice); const close = Number(item.closePrice); const high = Number(item.highPrice); const low = Number(item.lowPrice);
      const color = close >= open ? '#c51f32' : '#16865c'; const px = x(index);
      context.setStrokeStyle(color); context.setFillStyle(color); context.beginPath(); context.moveTo(px, y(high)); context.lineTo(px, y(low)); context.stroke();
      context.fillRect(px - candleWidth / 2, Math.min(y(open), y(close)), candleWidth, Math.max(1, Math.abs(y(open) - y(close))));
    });
  }
  context.setFillStyle('#727b84'); context.setFontSize(10); context.fillText(max.toFixed(2), width - 40, padding.top + 3); context.fillText(min.toFixed(2), width - 40, height - padding.bottom + 3);
  context.fillText('09:30', padding.left, height - 6); context.fillText('11:30/13:00', width / 2 - 28, height - 6); context.fillText('15:00', width - padding.right - 28, height - 6);
  context.draw();
}
defineExpose({ open, close });
</script>

<style scoped>
.kline-sheet { max-height: 92vh; }
.text-button { margin: 0; padding: 0 12rpx; background: transparent; color: #69727b; font-size: 24rpx; line-height: 56rpx; }
.quote-head { margin: 20rpx 0; padding: 18rpx 20rpx; border: 1rpx solid #e2e6e9; border-radius: 10rpx; background: #fff; display: flex; justify-content: space-between; }
.quote-head > view { display: flex; flex-direction: column; }
.quote-price { font-size: 42rpx; font-weight: 700; }
.quote-meta { text-align: right; color: #69727b; font-size: 22rpx; gap: 8rpx; }
.chart-switch button { min-height: 64rpx; line-height: 64rpx; font-size: 23rpx; }
.chart-canvas { width: 100%; height: 460rpx; margin: 18rpx 0; border: 1rpx solid #e7eaed; background: #fff; }
</style>
