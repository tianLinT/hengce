<template>
  <a-drawer
    v-model:open="visible"
    placement="bottom"
    :height="drawerHeight"
    :class="['mobile-kline-drawer-panel', largeChart ? 'is-large-chart' : '']"
    :root-class-name="drawerRootClass"
    :destroy-on-close="false"
    @after-open-change="handleOpenChange"
  >
    <template #title>
      <div class="drawer-title">
        <div class="drawer-title-main">
          <strong>{{ security?.securityName || '个股行情' }}</strong>
          <span>{{ security?.symbol || '--' }}</span>
        </div>
        <a-button class="large-chart-button" type="link" size="small" @click.stop="toggleLargeChart"><component :is="largeChart ? FullscreenExitOutlined : FullscreenOutlined" />{{ largeChart ? '退出横屏' : '横屏大图' }}</a-button>
      </div>
    </template>

    <a-segmented v-model:value="viewMode" block :options="viewOptions" class="view-switch" @change="changeView" />
    <div class="detail-health-card">
      <div v-for="item in detailHealthItems" :key="item.label" :class="item.level">
        <span>{{ item.label }}</span>
        <strong>{{ item.value }}</strong>
        <small>{{ item.tip }}</small>
      </div>
    </div>

    <template v-if="viewMode === 'minute'">
      <div class="minute-toolbar">
        <a-segmented v-model:value="period" block :options="periodOptions" @change="changePeriod" />
        <a-button @click="refresh"><template #icon><ReloadOutlined /></template>刷新</a-button>
      </div>

      <a-spin :spinning="loading">
        <div v-if="quote || bars.length" class="quote-primary">
          <span>价格</span>
          <strong :class="priceClass(changeValue)">{{ formatPrice(quote?.lastPrice ?? latestBar?.closePrice) }}</strong>
          <small :class="priceClass(changeValue)">{{ formatSigned(quote?.changeAmount ?? changeValue) }}　{{ formatRatioPercent(quote?.changePct) }}</small>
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
        <div v-if="bars.length" class="chart-display-row">
          <span>{{ minuteFromCache ? (loading ? '已先展示最近缓存，正在刷新' : '最新请求暂无新数据，当前显示缓存') : `行情时间 ${quote?.quoteTime || fetchedAt || '--'}` }}</span>
          <a-segmented v-model:value="volumeMode" size="small" :options="volumeModeOptions" @change="changeVolumeMode" />
        </div>
        <div v-if="chartDecision && bars.length" class="decision-overlay-note">
          <span>决策点 <strong>{{ chartDecision.actionLabel || chartDecision.action || '观望' }}</strong></span>
          <span v-if="chartDecision.stopLoss">止损 {{ formatPrice(chartDecision.stopLoss) }}</span>
          <span v-if="chartDecision.targetPrice">目标 {{ formatPrice(chartDecision.targetPrice) }}</span>
        </div>
        <div v-if="bars.length" class="minute-evidence-strip">
          <span>VWAP <strong>{{ formatPrice(minuteEvidence.vwap) }}</strong></span>
          <span v-if="minuteEvidence.openingHigh">开盘区间 <strong>{{ formatPrice(minuteEvidence.openingLow) }} - {{ formatPrice(minuteEvidence.openingHigh) }}</strong></span>
          <span :class="minuteEvidence.volumeClass">量能 <strong>{{ minuteEvidence.volumeLabel }}</strong></span>
          <span :class="minuteEvidence.freshnessClass">数据 <strong>{{ minuteEvidence.freshnessLabel }}</strong></span>
        </div>
        <div v-if="selectedMinuteRow" class="selected-point-card">
          <div class="selected-point-head">
            <strong>{{ selectedMinuteTitle }}</strong>
            <span>{{ selectedMinuteIndex >= 0 ? '已锁定点位' : '最新点位，点击图表可锁定' }}</span>
          </div>
          <div class="selected-point-grid">
            <div v-for="item in selectedMinuteMetrics" :key="item.label">
              <span>{{ item.label }}</span>
              <strong :class="item.className">{{ item.value }}</strong>
            </div>
          </div>
        </div>
        <div v-show="bars.length" class="chart-frame minute-chart-frame">
          <div v-if="largeChart && selectedMinuteRow" class="large-point-strip">
            <strong>{{ security?.securityName || '个股行情' }}<small>{{ security?.symbol || '--' }}</small></strong>
            <select v-model="period" aria-label="分钟周期" @change="changePeriod">
              <option v-for="item in periodOptions" :key="item.value" :value="item.value">{{ item.label }}</option>
            </select>
            <button type="button" @click.stop="toggleChartType(false)">{{ chartType === 'candlestick' ? 'K线' : '折线' }}</button>
            <button type="button" @click.stop="toggleVolumeMode">{{ volumeModeLabel }}</button>
            <span><em>时间</em><b>{{ selectedMinuteTitle }}</b></span>
            <span v-for="item in selectedMinuteMetrics.slice(0, 5)" :key="item.label"><em>{{ item.label }}</em><b :class="item.className">{{ item.value }}</b></span>
          </div>
          <div ref="chartRef" class="minute-chart"></div>
          <button class="chart-expand-fab" type="button" @click.stop="toggleLargeChart"><component :is="largeChart ? FullscreenExitOutlined : FullscreenOutlined" /></button>
        </div>
        <a-empty v-if="!loading && !bars.length" description="暂无当天分钟K数据" />
      </a-spin>
      <p class="data-note">行情来自公开市场服务；盘中K线会变化，仅供量化分析参考。</p>
    </template>

    <template v-else>
      <div class="history-toolbar">
        <a-segmented v-model:value="historyPeriod" block :options="historyPeriodOptions" @change="changeHistoryPeriod" />
        <a-segmented v-model:value="historyChartType" :options="chartTypeOptions" @change="renderHistoryChart" />
      </div>
      <a-spin :spinning="historyLoading">
        <div v-if="historyRows.length" class="history-heading">
          <strong>{{ historyPeriodLabel }} · {{ historyRows.length }} 根</strong>
          <span>{{ historyRows[0]?.tradeDate }} 至 {{ historyRows[historyRows.length - 1]?.tradeDate }}</span>
        </div>
        <div v-if="historyRows.length" class="chart-display-row history-display-row">
          <span>{{ historyFromCache ? (historyLoading ? '已先展示最近缓存，正在刷新' : '最新请求暂无新数据，当前显示缓存') : '成交量提示始终使用真实值' }}</span>
          <a-segmented v-model:value="volumeMode" size="small" :options="volumeModeOptions" @change="changeVolumeMode" />
        </div>
        <div v-if="selectedHistoryRow" class="selected-point-card history-point-card">
          <div class="selected-point-head">
            <strong>{{ selectedHistoryTitle }}</strong>
            <span>{{ selectedHistoryIndex >= 0 ? '已锁定K线' : '最新K线，点击图表可锁定' }}</span>
          </div>
          <div class="selected-point-grid">
            <div v-for="item in selectedHistoryMetrics" :key="item.label">
              <span>{{ item.label }}</span>
              <strong :class="item.className">{{ item.value }}</strong>
            </div>
          </div>
        </div>
        <div v-show="historyRows.length" class="chart-frame history-chart-frame">
          <div v-if="largeChart && selectedHistoryRow" class="large-point-strip">
            <strong>{{ security?.securityName || '个股行情' }}<small>{{ security?.symbol || '--' }}</small></strong>
            <select v-model="historyPeriod" aria-label="历史周期" @change="changeHistoryPeriod">
              <option v-for="item in historyPeriodOptions" :key="item.value" :value="item.value">{{ item.label }}</option>
            </select>
            <button type="button" @click.stop="toggleChartType(true)">{{ historyChartType === 'candlestick' ? 'K线' : '折线' }}</button>
            <button type="button" @click.stop="toggleVolumeMode">{{ volumeModeLabel }}</button>
            <span><em>日期</em><b>{{ selectedHistoryTitle }}</b></span>
            <span v-for="item in selectedHistoryMetrics.slice(0, 5)" :key="item.label"><em>{{ item.label }}</em><b :class="item.className">{{ item.value }}</b></span>
          </div>
          <div ref="historyChartRef" class="minute-chart history-kline-chart"></div>
          <button class="chart-expand-fab" type="button" @click.stop="toggleLargeChart"><component :is="largeChart ? FullscreenExitOutlined : FullscreenOutlined" /></button>
        </div>
        <a-empty v-if="!historyLoading && !historyRows.length" description="暂无历史K线，请先同步标的数据" />
      </a-spin>
      <p class="data-note">周K、月K由现有前复权日K聚合；五日为最近五个交易日收盘走势。</p>
    </template>
  </a-drawer>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, ref } from 'vue';
import { message } from 'ant-design-vue';
import { FullscreenExitOutlined, FullscreenOutlined, ReloadOutlined } from '@ant-design/icons-vue';
import * as echarts from 'echarts';
import { quantApi } from '@/api';

const viewOptions = [{ label: '分时K线', value: 'minute' }, { label: '历史K线', value: 'history' }];
const historyPeriodOptions = [
  { label: '日K', value: 'day' },
  { label: '周K', value: 'week' },
  { label: '月K', value: 'month' },
  { label: '五日', value: '5d' },
];
const periodOptions = [
  { label: '1分', value: '1' },
  { label: '5分', value: '5' },
  { label: '15分', value: '15' },
  { label: '30分', value: '30' },
  { label: '60分', value: '60' },
];
const drawerRootClass = computed(() => ['mobile-kline-drawer', largeChart.value ? 'is-large-chart' : ''].filter(Boolean).join(' '));
const chartTypeOptions = [
  { label: 'K线', value: 'candlestick' },
  { label: '折线', value: 'line' },
];
const volumeModeOptions = [
  { label: '增强量能', value: 'enhanced' },
  { label: '真实量能', value: 'actual' },
];
const CACHE_PREFIX = 'hengce:mobile-kline:';
const MINUTE_CACHE_TTL = 30 * 60 * 1000;
const HISTORY_CACHE_TTL = 12 * 60 * 60 * 1000;

const visible = ref(false);
const security = ref();
const viewMode = ref('minute');
const period = ref('1');
const chartType = ref('candlestick');
const bars = ref([]);
const quote = ref();
const chartDecision = ref();
const chartDecisions = ref([]);
const marketStatus = ref('NO_DATA');
const historyPeriod = ref('day');
const historyChartType = ref('candlestick');
const volumeMode = ref(readPreference('volume-mode', 'enhanced'));
const historyData = ref([]);
const selectedMinuteIndex = ref(-1);
const selectedHistoryIndex = ref(-1);
const largeChart = ref(false);
const minuteFromCache = ref(false);
const historyFromCache = ref(false);
const drawerHeight = computed(() => largeChart.value ? '100vh' : '90vh');
const volumeModeLabel = computed(() => volumeMode.value === 'actual' ? '真实量能' : '增强量能');

const fetchedAt = ref();
const loading = ref(false);
const historyLoading = ref(false);
const refreshing = ref(false);
const chartRef = ref();
const historyChartRef = ref();
let chart;
let historyChart;
let timer;
const pendingRequests = new Set();

const detailHealthItems = computed(() => {
  const latestDaily = historyRows.value[historyRows.value.length - 1]?.tradeDate || security.value?.latestKlineDate || '--';
  const minuteCount = bars.value.length;
  const industryOk = Boolean(security.value?.industryName);
  const styleOk = Boolean(security.value?.styleTag);
  const masterStatus = security.value?.masterDataStatus || 'PENDING';
  const problem = security.value?.qualityProblemReason || security.value?.masterDataMessage || '暂无同步异常';
  return [
    { label: '最近日K', value: latestDaily, tip: security.value?.expectedLatestKlineDate ? '应有最新 ' + security.value.expectedLatestKlineDate : '本地历史日K', level: latestDaily === '--' ? 'warn' : 'ok' },
    { label: '分时', value: minuteCount ? '可用' : (viewMode.value === 'minute' ? '暂无' : '待刷新'), tip: minuteCount ? '已返回 ' + minuteCount + ' 根分钟K' : '进入分时后刷新', level: minuteCount ? 'ok' : 'warn' },
    { label: '行业/风格', value: industryOk && styleOk ? '完整' : '待补齐', tip: (security.value?.industryName || '行业缺失') + ' · ' + (security.value?.styleTag || '风格缺失'), level: industryOk && styleOk ? 'ok' : 'warn' },
    { label: '异常', value: problem === '暂无同步异常' ? '无' : '有提示', tip: problem, level: problem === '暂无同步异常' ? 'ok' : 'warn' },
    { label: '主数据', value: masterStatusName(masterStatus), tip: security.value?.masterDataMessage || '基础主数据覆盖状态', level: masterStatus === 'AVAILABLE' ? 'ok' : masterStatus === 'PARTIAL' ? 'warn' : 'bad' },
  ];
});const latestBar = computed(() => bars.value[bars.value.length - 1]);
const minuteMetricRows = computed(() => addLineMetrics(bars.value, quote.value?.prevClose));
const selectedMinuteRow = computed(() => {
  const rows = minuteMetricRows.value;
  if (!rows.length) return undefined;
  return selectedMinuteIndex.value >= 0 ? rows[selectedMinuteIndex.value] : rows[rows.length - 1];
});
const selectedMinuteTitle = computed(() => String(selectedMinuteRow.value?.barEnd || selectedMinuteRow.value?.time || '--').replace('T', ' '));
const selectedMinuteMetrics = computed(() => {
  const row = selectedMinuteRow.value;
  if (!row) return [];
  return [
    { label: '价格', value: formatPrice(row.closePrice), className: priceClass(row.changeAmount) },
    { label: '涨跌', value: formatSigned(row.changeAmount), className: priceClass(row.changeAmount) },
    { label: '涨幅', value: formatPercent(row.changePct), className: priceClass(row.changeAmount) },
    { label: '开盘', value: formatPrice(row.openPrice) },
    { label: '最高', value: formatPrice(row.highPrice) },
    { label: '最低', value: formatPrice(row.lowPrice) },
    { label: '成交量', value: formatVolume(row.volume) },
    { label: '成交额', value: formatAmount(row.amount) },
  ];
});
const historyRows = computed(() => buildHistoryRows(historyData.value, historyPeriod.value));
const selectedHistoryRow = computed(() => {
  const rows = historyRows.value;
  if (!rows.length) return undefined;
  return selectedHistoryIndex.value >= 0 ? rows[selectedHistoryIndex.value] : rows[rows.length - 1];
});
const selectedHistoryTitle = computed(() => {
  const row = selectedHistoryRow.value;
  if (!row) return '--';
  return row.periodStart && row.periodStart !== row.tradeDate ? row.periodStart + ' 至 ' + row.tradeDate : row.tradeDate;
});
const selectedHistoryMetrics = computed(() => {
  const row = selectedHistoryRow.value;
  if (!row) return [];
  const rows = historyRows.value;
  const index = selectedHistoryIndex.value >= 0 ? selectedHistoryIndex.value : rows.length - 1;
  const previousClose = Number(rows[index - 1]?.closePrice ?? row.prevClose);
  const change = Number(row.closePrice) - previousClose;
  const changePct = previousClose ? change / previousClose * 100 : undefined;
  return [
    { label: '收盘', value: formatPrice(row.closePrice), className: priceClass(change) },
    { label: '涨跌', value: formatSigned(change), className: priceClass(change) },
    { label: '涨幅', value: formatPercent(changePct), className: priceClass(change) },
    { label: '开盘', value: formatPrice(row.openPrice) },
    { label: '最高', value: formatPrice(row.highPrice) },
    { label: '最低', value: formatPrice(row.lowPrice) },
    { label: '成交量', value: formatVolume(row.volume) },
    { label: '成交额', value: formatAmount(row.amount) },
  ];
});
const historyPeriodLabel = computed(() => ({ day: '日K', week: '周K', month: '月K', '5d': '五日走势' }[historyPeriod.value] || '历史'));
const changeValue = computed(() => {
  const last = Number(quote.value?.lastPrice ?? latestBar.value?.closePrice);
  const previous = Number(quote.value?.prevClose);
  return Number.isFinite(last) && Number.isFinite(previous) ? last - previous : 0;
});
const statusMeta = computed(() => ({
  PRE_OPEN: { label: '等待开盘', color: 'blue' },
  AUCTION_CANCELABLE: { label: '集合竞价', color: 'blue' },
  AUCTION_LOCKED: { label: '竞价锁定', color: 'gold' },
  PRE_OPEN_WAIT: { label: '等待连续竞价', color: 'blue' },
  TRADING: { label: '交易中', color: 'red' },
  TRADING_AM: { label: '上午交易', color: 'red' },
  TRADING_PM: { label: '下午交易', color: 'red' },
  BREAK: { label: '午间休市', color: 'orange' },
  LUNCH_BREAK: { label: '午间休市', color: 'orange' },
  CLOSED: { label: '已收盘', color: 'green' },
  NO_DATA: { label: '暂无数据', color: 'default' },
}[marketStatus.value] || { label: '暂无数据', color: 'default' }));

const minuteEvidence = computed(() => {
  const rows = minuteMetricRows.value;
  const latest = rows[rows.length - 1];
  const openingRows = rows.filter((row) => String(row.barEnd || row.time || '').slice(11, 16) <= '10:00');
  const openingHigh = openingRows.reduce((value, row) => Math.max(value, Number(row.highPrice)), Number.NEGATIVE_INFINITY);
  const openingLow = openingRows.reduce((value, row) => Math.min(value, Number(row.lowPrice)), Number.POSITIVE_INFINITY);
  const previous = rows.slice(Math.max(0, rows.length - 21), Math.max(0, rows.length - 1)).map((row) => Number(row.volume)).filter((value) => Number.isFinite(value) && value > 0);
  const averageVolume = previous.length ? previous.reduce((sum, value) => sum + value, 0) / previous.length : 0;
  const latestVolume = Number(latest?.volume);
  const volumeRatio = averageVolume > 0 && Number.isFinite(latestVolume) ? latestVolume / averageVolume : undefined;
  let freshnessLabel = fetchedAt.value || quote.value?.quoteTime || '--';
  let freshnessClass = '';
  const fetchedTime = fetchedAt.value ? Date.parse(String(fetchedAt.value)) : NaN;
  if (Number.isFinite(fetchedTime)) {
    const ageSeconds = Math.max(0, (Date.now() - fetchedTime) / 1000);
    freshnessLabel = ageSeconds < 60 ? '刚刚' : Math.round(ageSeconds / 60) + '分钟前';
    freshnessClass = ageSeconds > 300 ? 'evidence-warn' : '';
  }
  return {
    vwap: latest?.averagePrice,
    openingHigh: Number.isFinite(openingHigh) ? openingHigh : undefined,
    openingLow: Number.isFinite(openingLow) ? openingLow : undefined,
    volumeLabel: volumeRatio == null ? '样本不足' : (volumeRatio >= 2 ? '异常放大 ' + volumeRatio.toFixed(1) + 'x' : volumeRatio <= 0.5 ? '明显萎缩 ' + volumeRatio.toFixed(1) + 'x' : '正常 ' + volumeRatio.toFixed(1) + 'x'),
    volumeClass: volumeRatio != null && (volumeRatio >= 2 || volumeRatio <= 0.5) ? 'evidence-warn' : '',
    freshnessLabel,
    freshnessClass,
  };
});

function masterStatusName(status) { return { AVAILABLE: '已覆盖', PARTIAL: '部分覆盖', NO_COVERAGE: '未覆盖', PENDING: '待补齐' }[status] || status || '待补齐'; }
function open(item) {
  if (!['STOCK', 'ETF', 'CONVERTIBLE_BOND', 'INDEX'].includes(item?.securityType)) {
    message.info('当前分时K线支持A股、ETF、可转债和主要指数，普通场外基金暂无可靠分钟行情');
    return;
  }
  security.value = item;
  viewMode.value = 'minute';
  period.value = '1';
  chartType.value = 'candlestick';
  bars.value = [];
  quote.value = undefined;
  chartDecision.value = undefined;
  chartDecisions.value = [];
  historyPeriod.value = 'day';
  historyChartType.value = 'candlestick';
  historyData.value = [];
  selectedMinuteIndex.value = -1;
  selectedHistoryIndex.value = -1;
  largeChart.value = false;

  marketStatus.value = 'NO_DATA';
  fetchedAt.value = undefined;
  minuteFromCache.value = restoreMinuteCache(item.securityId, period.value);
  historyFromCache.value = restoreHistoryCache(item.securityId);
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
    const nextBars = snapshot.minuteBars || [];
    const hasSnapshotData = nextBars.length > 0 || snapshot.quote?.lastPrice != null;
    if (hasSnapshotData || (!bars.value.length && quote.value?.lastPrice == null)) {
      bars.value = nextBars;
      if (selectedMinuteIndex.value >= nextBars.length) selectedMinuteIndex.value = nextBars.length - 1;
      quote.value = snapshot.quote;
      marketStatus.value = snapshot.marketStatus || 'NO_DATA';
      fetchedAt.value = snapshot.fetchedAt;
      minuteFromCache.value = false;
      writeCache(minuteCacheKey(requestSecurityId, requestPeriod), {
        bars: nextBars,
        quote: snapshot.quote,
        marketStatus: snapshot.marketStatus || 'NO_DATA',
        fetchedAt: snapshot.fetchedAt,
      });
    }
    if (bars.value.length || quote.value) loadChartDecision(requestSecurityId);
    await nextTick();
    renderChart();
    return hasSnapshotData;
  } finally {
    pendingRequests.delete(requestKey);
    if (security.value?.securityId === requestSecurityId && period.value === requestPeriod) {
      loading.value = false;
    }
  }
}
async function loadHistory() {
  if (!security.value?.securityId || historyLoading.value) return;
  historyLoading.value = true;
  try {
    const response = await quantApi.klines({ securityId: security.value.securityId, count: 1500, adjustType: 'forward' });
    const nextRows = [...(response.data || [])].sort((a, b) => String(a.tradeDate).localeCompare(String(b.tradeDate)));
    if (nextRows.length || !historyData.value.length) {
      historyData.value = nextRows;
      historyFromCache.value = false;
      if (nextRows.length) writeCache(historyCacheKey(security.value.securityId), { rows: nextRows.slice(-500) });
    }
    await nextTick();
    if (viewMode.value === 'history') renderHistoryChart();
  } finally {
    historyLoading.value = false;
  }
}

async function refresh() {
  if (refreshing.value) return;
  refreshing.value = true;
  try {
    const updated = await loadData(true);
    if (updated && bars.value.length) message.success('实时分时K已刷新');
  } finally {
    refreshing.value = false;
  }
}

async function loadChartDecision(securityId) {
  try {
    const response = await quantApi.intradayDecision(securityId, false);
    if (visible.value && security.value?.securityId === securityId) chartDecision.value = response.data || undefined;
  } catch (e) {
    if (visible.value && security.value?.securityId === securityId) chartDecision.value = undefined;
  }
  try {
    const historyResponse = await quantApi.intradayDecisionHistory(securityId, 30);
    if (visible.value && security.value?.securityId === securityId) chartDecisions.value = Array.isArray(historyResponse?.data) ? historyResponse.data : [];
  } catch (e) {
    if (visible.value && security.value?.securityId === securityId) chartDecisions.value = [];
  }
  await nextTick();
  if (visible.value && security.value?.securityId === securityId) renderChart();
}

async function changePeriod() {
  selectedMinuteIndex.value = -1;
  bars.value = [];
  quote.value = undefined;
  marketStatus.value = 'NO_DATA';
  fetchedAt.value = undefined;
  minuteFromCache.value = restoreMinuteCache(security.value?.securityId, period.value);
  await nextTick();
  if (minuteFromCache.value) renderChart();
  await loadData(false);
}

async function changeView() {
  selectedMinuteIndex.value = -1;
  selectedHistoryIndex.value = -1;
  await nextTick();
  if (viewMode.value === 'history') {
    if (!historyData.value.length) await loadHistory();
    else renderHistoryChart();
  } else renderChart();
}

async function changeHistoryPeriod() {
  selectedHistoryIndex.value = -1;
  if (historyPeriod.value === '5d') historyChartType.value = 'line';
  await nextTick();
  renderHistoryChart();
}

function changeVolumeMode() {
  writePreference('volume-mode', volumeMode.value);
  if (viewMode.value === 'minute') renderChart();
  else renderHistoryChart();
}

function toggleVolumeMode() {
  volumeMode.value = volumeMode.value === 'actual' ? 'enhanced' : 'actual';
  changeVolumeMode();
}

function toggleChartType(history) {
  if (history) {
    historyChartType.value = historyChartType.value === 'candlestick' ? 'line' : 'candlestick';
    renderHistoryChart();
  } else {
    chartType.value = chartType.value === 'candlestick' ? 'line' : 'candlestick';
    renderChart();
  }
}

function handleOpenChange(opened) {
  if (opened) {
    loadData(false);
    loadHistory();
    startTimer();
    window.addEventListener('resize', resizeChart);
  } else {
    largeChart.value = false;
    setLargeChartBody(false);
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
  const rows = withMinuteIndicators(metricRows);
  const labels = formatAxisLabels(rows);
  const labelInterval = period.value === '60' ? 0 : 'auto';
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
    name: 'VWAP',
    type: 'line',
    data: rows.map((item) => item.averagePrice),
    showSymbol: false,
    connectNulls: false,
    lineStyle: { width: 1.5, color: '#d48806' },
    itemStyle: { color: '#d48806' },
  };
  const ema5Series = {
    name: 'EMA5', type: 'line', data: rows.map((item) => item.ema5), showSymbol: false,
    connectNulls: false, lineStyle: { width: 1.2, color: '#1677ff' }, itemStyle: { color: '#1677ff' },
  };
  const ema10Series = {
    name: 'EMA10', type: 'line', data: rows.map((item) => item.ema10), showSymbol: false,
    connectNulls: false, lineStyle: { width: 1.2, color: '#7b61ff' }, itemStyle: { color: '#7b61ff' },
  };
  const decisionPoints = buildDecisionPoints(rows, labels);
  const decisionLines = [];
  if (Number(chartDecision.value?.stopLoss) > 0) decisionLines.push({ yAxis: Number(chartDecision.value.stopLoss), name: '止损', lineStyle: { color: '#cf1322', type: 'dashed' }, label: { formatter: '止损' } });
  if (Number(chartDecision.value?.targetPrice) > 0) decisionLines.push({ yAxis: Number(chartDecision.value.targetPrice), name: '目标', lineStyle: { color: '#07885a', type: 'dashed' }, label: { formatter: '目标' } });
  if (Number(minuteEvidence.value.openingHigh) > 0) decisionLines.push({ yAxis: Number(minuteEvidence.value.openingHigh), name: '开盘高', lineStyle: { color: '#d48806', type: 'dotted' }, label: { formatter: '开盘高' } });
  if (Number(minuteEvidence.value.openingLow) > 0) decisionLines.push({ yAxis: Number(minuteEvidence.value.openingLow), name: '开盘低', lineStyle: { color: '#d48806', type: 'dotted' }, label: { formatter: '开盘低' } });
  const overlay = decisionLines.length || decisionPoints.length ? { markLine: decisionLines.length ? { symbol: ['none', 'none'], silent: true, data: decisionLines } : undefined, markPoint: decisionPoints.length ? { data: decisionPoints, silent: true } : undefined } : {};
  Object.assign(priceSeries, overlay);
  const start = period.value === '60' || lineMode ? 0 : rows.length > 80 ? Math.max(0, (rows.length - 80) / rows.length * 100) : 0;
  const isLarge = largeChart.value;
  const chartTextColor = '#666';
  const chartLegendColor = '#333';
  const chartSplitColor = '#edf0f2';
  const chartSliderBorder = '#e2e5e8';
  const priceGrid = isLarge
    ? { left: 8, right: 8, top: 8, height: '62%', containLabel: true }
    : { left: 10, right: 8, top: 34, height: '54%', containLabel: true };
  const volumeGrid = isLarge
    ? { left: 8, right: 8, top: '73%', bottom: 8, containLabel: true }
    : { left: 10, right: 8, top: '70%', bottom: 38, containLabel: true };
  const volumeScale = buildVolumeScale(rows.map((item) => item.volume), isLarge);
  chart.setOption({
    backgroundColor: '#fff',
    animation: false,
    tooltip: {
      trigger: 'axis',
      confine: true,
      axisPointer: { type: 'cross' },
      formatter: (params) => formatTooltip(params, rows),
    },
    axisPointer: { link: [{ xAxisIndex: 'all' }] },
    legend: { data: lineMode ? ['价格', 'VWAP', 'EMA5', 'EMA10', '成交量'] : [priceName, 'VWAP', 'EMA5', 'EMA10', '成交量'], top: 0, itemWidth: isLarge ? 12 : 14, textStyle: { fontSize: isLarge ? 9 : 10, color: chartLegendColor } },
    grid: [priceGrid, volumeGrid],
    xAxis: [
      {
        type: 'category',
        data: labels,
        boundaryGap: true,
        axisLabel: {
          show: !isLarge,
          fontSize: 10,
          hideOverlap: true,
          interval: labelInterval,
          color: (value) => value === '11:30/13:00' ? '#d48806' : chartTextColor,
        },
        axisTick: { show: !isLarge },
        axisLine: { show: !isLarge },
      },
      { type: 'category', gridIndex: 1, data: labels, boundaryGap: true, axisLabel: { show: isLarge, fontSize: 10, fontWeight: 500, margin: 8, hideOverlap: true, interval: labelInterval, color: (value) => value === '11:30/13:00' ? '#d48806' : '#344054' }, axisTick: { show: isLarge, alignWithLabel: true }, axisLine: { show: isLarge, lineStyle: { color: '#d8dee6' } } },
    ],
    yAxis: [
      { scale: true, axisLabel: { fontSize: 9, formatter: formatAxisPrice, color: chartTextColor }, splitLine: { lineStyle: { color: chartSplitColor } } },
      { scale: false, min: 0, max: volumeScale.axisMax, gridIndex: 1, splitNumber: isLarge ? 3 : 2, axisLabel: { fontSize: 9, formatter: volumeScale.axisFormatter, color: chartTextColor }, splitLine: { show: true, lineStyle: { color: '#f2f4f7' } } },
    ],
    dataZoom: isLarge
      ? [{ type: 'inside', xAxisIndex: [0, 1], start, end: 100 }]
      : [
        { type: 'inside', xAxisIndex: [0, 1], start, end: 100 },
        { type: 'slider', xAxisIndex: [0, 1], start, end: 100, bottom: 2, height: 18, borderColor: chartSliderBorder, showDetail: true, brushSelect: true },
      ],
    series: [
      priceSeries,
      averageSeries,
      ema5Series,
      ema10Series,
      {
        name: '成交量',
        type: 'bar',
        xAxisIndex: 1,
        yAxisIndex: 1,
        barMinHeight: volumeMode.value === 'enhanced' ? (isLarge ? 3 : 2) : 0,
        data: volumeScale.data,
        itemStyle: { color: ({ dataIndex }) => Number(rows[dataIndex]?.closePrice) >= Number(rows[dataIndex]?.openPrice) ? '#e59b9f' : '#78b7a4' },
      },
    ],
  }, true);
  if (selectedMinuteIndex.value >= rows.length) selectedMinuteIndex.value = rows.length - 1;
  bindChartSelection();
  chart.resize();
}

function buildDecisionPoints(rows, labels) {
  const decisions = Array.isArray(chartDecisions.value) ? chartDecisions.value : [];
  const points = decisions.filter((item) => item && item.action && item.action !== 'WAIT').slice(-30).map((item) => {
    const timestamp = Date.parse(String(item.signalTime || item.decisionTime || item.quoteTime || ''));
    let index = rows.length - 1;
    if (Number.isFinite(timestamp)) {
      let distance = Number.POSITIVE_INFINITY;
      rows.forEach((row, rowIndex) => {
        const rowTime = Date.parse(String(row.barEnd || row.time || ''));
        if (Number.isFinite(rowTime) && Math.abs(rowTime - timestamp) < distance) {
          distance = Math.abs(rowTime - timestamp);
          index = rowIndex;
        }
      });
    }
    const action = String(item.action).toUpperCase();
    const color = action === 'BUY' ? '#cf1322' : action === 'SELL' || action === 'EXIT' ? '#07885a' : '#d48806';
    return { coord: [Math.min(index, labels.length - 1), rows[Math.min(index, rows.length - 1)].closePrice], value: item.actionLabel || item.action, itemStyle: { color }, label: { show: true, color: '#fff', backgroundColor: color, padding: [2, 4], borderRadius: 3, fontSize: 8 } };
  });
  if (!points.length && chartDecision.value?.action && chartDecision.value.action !== 'WAIT' && rows.length) {
    const action = String(chartDecision.value.action).toUpperCase();
    const color = action === 'BUY' ? '#cf1322' : '#07885a';
    points.push({ coord: [labels.length - 1, rows[rows.length - 1].closePrice], value: chartDecision.value.actionLabel || action, itemStyle: { color }, label: { show: true, color: '#fff', backgroundColor: color, padding: [3, 5], borderRadius: 3, fontSize: 9 } });
  }
  return points;
}

function handleChartClick(params) {
  if (viewMode.value !== 'minute') return;
  setSelectedMinuteIndex(params?.dataIndex);
}

function handleChartAxisPointer(event) {
  if (viewMode.value !== 'minute') return;
  setSelectedMinuteIndex(resolveAxisPointerIndex(event));
}

function setSelectedMinuteIndex(value) {
  const index = Number(value);
  if (!Number.isInteger(index) || index < 0 || index >= minuteMetricRows.value.length) return;
  selectedMinuteIndex.value = index;
}

function bindChartSelection() {
  if (!chart) return;
  chart.off('click', handleChartClick);
  chart.off('updateAxisPointer', handleChartAxisPointer);
  chart.on('click', handleChartClick);
  chart.on('updateAxisPointer', handleChartAxisPointer);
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

function withMinuteIndicators(rows) {
  let ema5;
  let ema10;
  const factor5 = 2 / 6;
  const factor10 = 2 / 11;
  return rows.map((row) => {
    const close = Number(row.closePrice);
    if (!Number.isFinite(close)) return { ...row, ema5: undefined, ema10: undefined };
    ema5 = ema5 == null ? close : close * factor5 + ema5 * (1 - factor5);
    ema10 = ema10 == null ? close : close * factor10 + ema10 * (1 - factor10);
    return { ...row, ema5, ema10 };
  });
}

function formatAxisLabels(rows) {
  let previousTime = '';
  return rows.map((row, index) => {
    const currentTime = String(row.time || '').slice(11, 16);
    if (period.value === '60') return formatSixtyMinuteRange(row, index);
    let label = currentTime;
    if (index === 0 && currentTime <= '09:35') label = '09:30';
    if (previousTime && previousTime <= '11:30' && currentTime >= '13:00') label = '11:30/13:00';
    if (index === rows.length - 1 && currentTime >= '14:55') label = '15:00';
    previousTime = currentTime;
    return label;
  });
}

function formatSixtyMinuteRange(row, index) {
  const ranges = ['09:30-10:30', '10:30-11:30', '13:00-14:00', '14:00-15:00'];
  const start = String(row.barStart || '').slice(11, 16);
  const end = String(row.barEnd || row.time || '').slice(11, 16);
  return start && end && start !== end ? start + '-' + end : (ranges[index] || end || '--');
}


function renderHistoryChart() {
  const rows = historyRows.value;
  if (!historyChartRef.value || !rows.length) return;
  if (!historyChart || historyChart.getDom() !== historyChartRef.value) {
    historyChart?.dispose();
    historyChart = echarts.init(historyChartRef.value);
  }
  const dates = rows.map((item) => item.tradeDate);
  const lineMode = historyChartType.value === 'line' || historyPeriod.value === '5d';
  const priceName = historyPeriodLabel.value + (lineMode ? '收盘线' : '');
  const priceSeries = lineMode
    ? { name: priceName, type: 'line', data: rows.map((item) => item.closePrice), showSymbol: rows.length <= 10, symbolSize: 6, lineStyle: { width: 2, color: '#cf1322' }, itemStyle: { color: '#cf1322' } }
    : { name: priceName, type: 'candlestick', data: rows.map((item) => [item.openPrice, item.closePrice, item.lowPrice, item.highPrice]), itemStyle: { color: '#cf1322', color0: '#07885a', borderColor: '#cf1322', borderColor0: '#07885a' } };
  const averages = [
    { key: 'ma5', name: 'MA5', color: '#7b61ff' }, { key: 'ma10', name: 'MA10', color: '#1677ff' },
    { key: 'ma20', name: 'MA20', color: '#d48806' }, { key: 'ma60', name: 'MA60', color: '#8c8c8c' },
  ];
  const limit = { day: 90, week: 80, month: 60, '5d': 5 }[historyPeriod.value] || 90;
  const start = Math.max(0, (rows.length - Math.min(limit, rows.length)) / rows.length * 100);
  const isLarge = largeChart.value;
  const chartTextColor = '#666';
  const chartLegendColor = '#333';
  const chartSplitColor = '#edf0f2';
  const chartSliderBorder = '#e2e5e8';
  const priceGrid = isLarge
    ? { left: 8, right: 8, top: 6, height: '48%', containLabel: true }
    : { left: 44, right: 10, top: 34, height: '46%', containLabel: true };
  const volumeGrid = isLarge
    ? { left: 8, right: 8, top: '60%', height: '32%', containLabel: true }
    : { left: 44, right: 10, top: '66%', height: '22%', containLabel: true };
  const historyLabelInterval = historyPeriod.value === '5d' ? 0 : 'auto';
  const historyVolumeScale = buildVolumeScale(rows.map((item) => item.volume), isLarge);
  historyChart.setOption({
    backgroundColor: '#fff',
    animation: false,
    tooltip: { trigger: 'axis', confine: true, axisPointer: { type: 'cross' }, formatter: (params) => formatHistoryTooltip(params, rows) },
    legend: { show: !isLarge, data: [priceName, ...averages.map((item) => item.name), '成交量'], top: 0, itemWidth: 12, textStyle: { fontSize: 9, color: chartLegendColor } },
    grid: [priceGrid, volumeGrid],
    xAxis: [
      { type: 'category', data: dates, boundaryGap: true, axisLabel: { show: !isLarge, fontSize: 9, hideOverlap: true, interval: historyLabelInterval, color: chartTextColor }, axisTick: { show: !isLarge }, axisLine: { show: !isLarge } },
      { type: 'category', gridIndex: 1, data: dates, boundaryGap: true, axisLabel: { show: isLarge, fontSize: 10, fontWeight: 500, margin: 8, hideOverlap: true, interval: historyLabelInterval, color: '#344054' }, axisTick: { show: isLarge, alignWithLabel: true }, axisLine: { show: isLarge, lineStyle: { color: '#d8dee6' } } },
    ],
    yAxis: [
      { scale: true, axisLabel: { fontSize: 9, formatter: formatAxisPrice, color: chartTextColor }, splitLine: { lineStyle: { color: chartSplitColor } } },
      { scale: false, min: 0, max: historyVolumeScale.axisMax, gridIndex: 1, splitNumber: isLarge ? 3 : 2, axisLabel: { fontSize: isLarge ? 9 : 8, formatter: historyVolumeScale.axisFormatter, color: chartTextColor }, splitLine: { show: true, lineStyle: { color: '#f2f4f7' } } },
    ],
    dataZoom: historyPeriod.value === '5d' || isLarge
      ? [{ type: 'inside', xAxisIndex: [0, 1], start: historyPeriod.value === '5d' ? 0 : start, end: 100 }]
      : [{ type: 'inside', xAxisIndex: [0, 1], start, end: 100 }, { type: 'slider', xAxisIndex: [0, 1], start, end: 100, bottom: 2, height: 18, showDetail: true, brushSelect: true, borderColor: chartSliderBorder }],
    series: [priceSeries, ...averages.map((item) => ({ name: item.name, type: 'line', data: rows.map((row) => row[item.key]), showSymbol: false, connectNulls: false, lineStyle: { width: 1.1, color: item.color }, itemStyle: { color: item.color } })),
      { name: '成交量', type: 'bar', xAxisIndex: 1, yAxisIndex: 1, barMinHeight: volumeMode.value === 'enhanced' ? (isLarge ? 3 : 2) : 0, barCategoryGap: isLarge ? '8%' : '14%', data: historyVolumeScale.data, itemStyle: { color: ({ dataIndex }) => Number(rows[dataIndex]?.closePrice) >= Number(rows[dataIndex]?.openPrice) ? '#e59b9f' : '#78b7a4' } }],
  }, true);
  if (selectedHistoryIndex.value >= rows.length) selectedHistoryIndex.value = rows.length - 1;
  bindHistoryChartSelection();
  historyChart.resize();
}

function handleHistoryChartClick(params) {
  if (viewMode.value !== 'history') return;
  setSelectedHistoryIndex(params?.dataIndex);
}

function handleHistoryAxisPointer(event) {
  if (viewMode.value !== 'history') return;
  setSelectedHistoryIndex(resolveAxisPointerIndex(event));
}

function setSelectedHistoryIndex(value) {
  const index = Number(value);
  if (!Number.isInteger(index) || index < 0 || index >= historyRows.value.length) return;
  selectedHistoryIndex.value = index;
}

function bindHistoryChartSelection() {
  if (!historyChart) return;
  historyChart.off('click', handleHistoryChartClick);
  historyChart.off('updateAxisPointer', handleHistoryAxisPointer);
  historyChart.on('click', handleHistoryChartClick);
  historyChart.on('updateAxisPointer', handleHistoryAxisPointer);
}

function resolveAxisPointerIndex(event) {
  const axisInfo = Array.isArray(event?.axesInfo) ? event.axesInfo.find((item) => item.axisDim === 'x') || event.axesInfo[0] : undefined;
  const value = axisInfo?.value;
  if (Number.isInteger(Number(value))) return Number(value);
  const seriesData = Array.isArray(event?.seriesData) ? event.seriesData.find((item) => Number.isInteger(Number(item?.dataIndex))) : undefined;
  return seriesData?.dataIndex;
}

function buildHistoryRows(rows, targetPeriod) {
  const sorted = [...rows].sort((a, b) => String(a.tradeDate).localeCompare(String(b.tradeDate)));
  if (targetPeriod === '5d') return withMovingAverages(sorted.slice(-5));
  if (targetPeriod === 'day') return withMovingAverages(sorted);
  const groups = new Map();
  sorted.forEach((row) => {
    const key = targetPeriod === 'week' ? weekKey(row.tradeDate) : String(row.tradeDate || '').slice(0, 7);
    if (!groups.has(key)) groups.set(key, []);
    groups.get(key).push(row);
  });
  return withMovingAverages([...groups.values()].map((items) => {
    const first = items[0]; const last = items[items.length - 1];
    return { ...last, periodStart: first.tradeDate, openPrice: first.openPrice,
      highPrice: Math.max(...items.map((item) => Number(item.highPrice)).filter(Number.isFinite)),
      lowPrice: Math.min(...items.map((item) => Number(item.lowPrice)).filter(Number.isFinite)),
      closePrice: last.closePrice, volume: sumValues(items, 'volume'), amount: sumValues(items, 'amount') };
  }));
}

function weekKey(value) {
  const date = new Date(String(value) + 'T00:00:00Z');
  date.setUTCDate(date.getUTCDate() - ((date.getUTCDay() + 6) % 7));
  return date.toISOString().slice(0, 10);
}
function sumValues(rows, key) { return rows.reduce((sum, row) => sum + (Number(row[key]) || 0), 0); }
function withMovingAverages(rows) {
  return rows.map((row, index) => {
    const result = { ...row };
    [5, 10, 20, 60].forEach((length) => {
      const values = rows.slice(index - length + 1, index + 1).map((item) => Number(item.closePrice));
      result['ma' + length] = index + 1 >= length && values.every(Number.isFinite) ? values.reduce((sum, value) => sum + value, 0) / length : null;
    });
    return result;
  });
}
function formatHistoryTooltip(params, rows) {
  const first = Array.isArray(params) ? params[0] : params;
  const row = rows[first?.dataIndex];
  if (!row) return '';
  const title = row.periodStart && row.periodStart !== row.tradeDate ? row.periodStart + ' 至 ' + row.tradeDate : row.tradeDate;
  return ['<div class="mobile-kline-tooltip"><strong>' + title + '</strong> <span>' + historyPeriodLabel.value + '</span></div>',
    tooltipRow('开盘', formatPrice(row.openPrice)), tooltipRow('收盘', formatPrice(row.closePrice)), tooltipRow('最低', formatPrice(row.lowPrice)), tooltipRow('最高', formatPrice(row.highPrice)),
    tooltipRow('MA5', formatPrice(row.ma5)), tooltipRow('MA10', formatPrice(row.ma10)), tooltipRow('MA20', formatPrice(row.ma20)), tooltipRow('MA60', formatPrice(row.ma60)), tooltipRow('成交量', formatVolume(row.volume))].join('');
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
      tooltipRow('VWAP', formatPrice(row.averagePrice)),
      tooltipRow('成交量', formatLots(row.volume)),
    ].join('');
  }
  return [
    title,
    tooltipRow('开盘', formatPrice(row.openPrice)),
    tooltipRow('价格', formatPrice(row.closePrice)),
    tooltipRow('最低', formatPrice(row.lowPrice)),
    tooltipRow('最高', formatPrice(row.highPrice)),
    tooltipRow('VWAP', formatPrice(row.averagePrice)),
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

function buildVolumeScale(values, isLarge) {
  const actualValues = values.map((value) => {
    const number = Number(value);
    return Number.isFinite(number) && number > 0 ? number : 0;
  });
  if (volumeMode.value === 'actual') {
    return {
      data: actualValues,
      axisMax: ({ max }) => max > 0 ? max * 1.08 : 1,
      axisFormatter: formatCompact,
    };
  }
  const power = isLarge ? 0.48 : 0.44;
  const toDisplay = (value) => value > 0 ? Math.pow(value, power) : 0;
  const fromDisplay = (value) => value > 0 ? Math.pow(value, 1 / power) : 0;
  const displayValues = actualValues.map(toDisplay);
  const maxDisplay = Math.max(1, ...displayValues) * 1.08;
  return {
    data: displayValues,
    axisMax: maxDisplay,
    axisFormatter: (value) => formatCompact(fromDisplay(Number(value))),
  };
}

function minuteCacheKey(securityId, targetPeriod) {
  return `${CACHE_PREFIX}minute:${securityId}:${targetPeriod}`;
}

function historyCacheKey(securityId) {
  return `${CACHE_PREFIX}history:${securityId}`;
}

function readCache(key, ttl) {
  if (typeof sessionStorage === 'undefined') return undefined;
  try {
    const cached = JSON.parse(sessionStorage.getItem(key) || 'null');
    if (!cached?.savedAt || Date.now() - cached.savedAt > ttl) {
      sessionStorage.removeItem(key);
      return undefined;
    }
    return cached.payload;
  } catch {
    return undefined;
  }
}

function writeCache(key, payload) {
  if (typeof sessionStorage === 'undefined') return;
  try {
    sessionStorage.setItem(key, JSON.stringify({ savedAt: Date.now(), payload }));
  } catch {
    // Browsers may reject large history snapshots; the live request remains the source of truth.
  }
}

function restoreMinuteCache(securityId, targetPeriod) {
  if (!securityId) return false;
  const cached = readCache(minuteCacheKey(securityId, targetPeriod), MINUTE_CACHE_TTL);
  if (!cached?.bars?.length) return false;
  bars.value = cached.bars;
  quote.value = cached.quote;
  marketStatus.value = cached.marketStatus || 'NO_DATA';
  fetchedAt.value = cached.fetchedAt;
  return true;
}

function restoreHistoryCache(securityId) {
  if (!securityId) return false;
  const cached = readCache(historyCacheKey(securityId), HISTORY_CACHE_TTL);
  if (!cached?.rows?.length) return false;
  historyData.value = cached.rows;
  return true;
}

function readPreference(key, fallback) {
  if (typeof localStorage === 'undefined') return fallback;
  try {
    return localStorage.getItem(`${CACHE_PREFIX}preference:${key}`) || fallback;
  } catch {
    return fallback;
  }
}

function writePreference(key, value) {
  if (typeof localStorage === 'undefined') return;
  try {
    localStorage.setItem(`${CACHE_PREFIX}preference:${key}`, value);
  } catch {
    // Preference persistence is optional.
  }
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
    if (visible.value && viewMode.value === 'minute' && !document.hidden && isTradingTime()) loadData(false);
  }, 5000);
}
function stopTimer() {
  if (timer) window.clearInterval(timer);
  timer = undefined;
}
function resizeChart() {
  ensureLargeChartHeight();
  chart?.resize();
  historyChart?.resize();
}

function ensureLargeChartHeight() {
  if (typeof window === 'undefined') return;
  if (!largeChart.value) {
    [chartRef.value, historyChartRef.value].forEach((el) => el?.style.removeProperty('height'));
    return;
  }
  const viewportShort = Math.min(window.innerWidth || 0, window.innerHeight || 0);
  const viewportLong = Math.max(window.innerWidth || 0, window.innerHeight || 0);
  const rotated = window.matchMedia && window.matchMedia('(orientation: portrait)').matches;
  const available = Math.max(260, (rotated ? viewportShort : viewportLong) - 128);
  [chartRef.value, historyChartRef.value].forEach((el) => {
    if (el) el.style.height = `${available}px`;
  });
}
function toggleLargeChart() {
  const nextLarge = !largeChart.value;
  largeChart.value = nextLarge;
  setLargeChartBody(nextLarge);
  nextTick(() => {
    resizeChart();
    if (viewMode.value === 'minute') renderChart();
    else renderHistoryChart();
    [60, 140, 260, 420, 680, 980].forEach((delay) => window.setTimeout(() => {
      resizeChart();
      if (viewMode.value === 'minute') renderChart();
      else renderHistoryChart();
    }, delay));
  });
}

function setLargeChartBody(enabled) {
  if (typeof document === 'undefined') return;
  document.body.classList.toggle('mobile-kline-large-open', enabled);
  document.documentElement.classList.toggle('mobile-kline-large-open', enabled);
}

onBeforeUnmount(() => {
  stopTimer();
  window.removeEventListener('resize', resizeChart);
  setLargeChartBody(false);
  chart?.dispose();
  historyChart?.dispose();
});

defineExpose({ open });
</script>

<style scoped>
.detail-health-card { display: flex; gap: 8px; overflow-x: auto; margin: -2px -2px 12px; padding: 2px 2px 4px; scrollbar-width: none; }
.detail-health-card > div { flex: 0 0 132px; min-width: 0; padding: 9px 10px; border: 1px solid #e2e7ec; border-radius: 12px; background: linear-gradient(180deg, #fff, #fafbfc); box-shadow: 0 6px 14px rgba(21,35,52,.05); }
.detail-health-card span { display: block; color: #858d96; font-size: 10px; }
.detail-health-card strong { display: block; margin-top: 3px; overflow: hidden; color: #28323c; font-size: 12px; text-overflow: ellipsis; white-space: nowrap; }
.detail-health-card small { display: block; margin-top: 3px; overflow: hidden; color: #929aa3; font-size: 10px; text-overflow: ellipsis; white-space: nowrap; }
.detail-health-card .ok strong { color: #07885a; }
.detail-health-card .warn strong { color: #ad6800; }
.detail-health-card .bad strong { color: #cf1322; }
.drawer-title { min-width: 0; display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.drawer-title-main { min-width: 0; display: flex; align-items: baseline; gap: 8px; }
.drawer-title strong { overflow: hidden; font-size: 15px; text-overflow: ellipsis; white-space: nowrap; }
.drawer-title span { color: #858d96; font-size: 11px; }
.large-chart-button { flex: none; padding: 0; color: #b42330; display: inline-flex; align-items: center; gap: 3px; }
.view-switch { margin-bottom: 12px; padding: 3px; border-radius: 12px; background: #f2f4f7; }
.history-toolbar { display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: 8px; margin-bottom: 12px; }
.history-heading { display: flex; justify-content: space-between; gap: 8px; margin: 7px 0; color: #69737d; font-size: 10px; }
.history-heading strong { color: #25313c; font-size: 12px; }
.minute-toolbar { display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: 8px; margin-bottom: 12px; }
.quote-primary { display: flex; align-items: baseline; gap: 8px; padding: 11px 13px; border: 1px solid #e1e5e8; border-bottom: 0; border-radius: 12px 12px 0 0; background: linear-gradient(135deg, #fff8f8, #fbfdff); }
.quote-primary > span { color: #818992; font-size: 10px; }
.quote-primary > strong { color: #25313c; font-size: 23px; line-height: 1.2; }
.quote-primary > small { margin-left: auto; color: #69737d; font-size: 11px; white-space: nowrap; }
.quote-summary { overflow: hidden; border: 1px solid #e1e5e8; border-radius: 0 0 12px 12px; display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); background: #fff; }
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
.chart-display-row { min-height: 34px; margin: -3px 0 4px; display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.chart-display-row > span { min-width: 0; overflow: hidden; color: #858d96; font-size: 10px; text-overflow: ellipsis; white-space: nowrap; }
.chart-display-row :deep(.ant-segmented) { flex: none; padding: 2px; border-radius: 9px; background: #f2f4f7; }
.history-display-row { margin-top: 0; }
.selected-point-card { margin: 8px 0 10px; padding: 10px 11px; border: 1px solid #e2e7ec; border-radius: 12px; background: linear-gradient(135deg, #fff7f0, #f8fbff); box-shadow: 0 8px 18px rgba(21,35,52,.045); }
.selected-point-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; padding-bottom: 8px; border-bottom: 1px solid #e9edf1; }
.selected-point-head strong { min-width: 0; color: #26323d; font-size: 12px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.selected-point-head span { flex: none; color: #8a929b; font-size: 10px; }
.selected-point-grid { padding-top: 8px; display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 8px 10px; }
.selected-point-grid div { min-width: 0; }
.selected-point-grid span { display: block; color: #858d96; font-size: 10px; }
.selected-point-grid strong { display: block; margin-top: 2px; color: #28323c; font-size: 12px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }

.chart-frame { position: relative; overflow: hidden; margin-top: 6px; border: 1px solid #e0e6ee; border-radius: 14px; background: #fff; box-shadow: 0 10px 22px rgba(21,35,52,.06); }
.large-point-strip { display: none; }
.minute-chart { width: 100%; height: min(420px, 52vh); min-height: 330px; }
.history-kline-chart { height: min(500px, 62vh); min-height: 430px; }
.chart-expand-fab { position: absolute; right: 10px; bottom: 12px; z-index: 2; width: 34px; height: 34px; border: 0; border-radius: 18px; background: rgba(255,255,255,.9); color: #7b828a; box-shadow: 0 4px 14px rgba(31, 45, 61, .16); display: grid; place-items: center; }
:global(html.mobile-kline-large-open),
:global(body.mobile-kline-large-open) { width: 100% !important; height: 100% !important; overflow: hidden !important; overscroll-behavior: none; }
:global(.mobile-kline-drawer.is-large-chart.ant-drawer) { position: fixed !important; inset: 0 !important; z-index: 2200 !important; width: 100vw !important; height: 100vh !important; width: 100dvw !important; height: 100dvh !important; max-width: none !important; max-height: none !important; overflow: hidden !important; background: #fff !important; }
:global(.mobile-kline-drawer.is-large-chart .ant-drawer-mask) { position: fixed !important; inset: 0 !important; width: 100vw !important; height: 100vh !important; width: 100dvw !important; height: 100dvh !important; background: #fff !important; }
:global(.mobile-kline-drawer.is-large-chart.ant-drawer-bottom .ant-drawer-content-wrapper) { position: fixed !important; inset: 0 !important; width: 100vw !important; height: 100vh !important; width: 100dvw !important; height: 100dvh !important; max-width: none !important; max-height: none !important; transform: none !important; background: #fff !important; overflow: hidden; }
:global(.mobile-kline-drawer.is-large-chart .ant-drawer-content) { position: fixed !important; top: 50% !important; left: 50% !important; right: auto !important; bottom: auto !important; width: 100vh !important; height: 100vw !important; width: 100dvh !important; height: 100dvw !important; min-width: 100vh !important; min-height: 100vw !important; max-width: none !important; max-height: none !important; border-radius: 0 !important; transform: translate(-50%, -50%) rotate(90deg) !important; transform-origin: center center !important; overflow: hidden; background: #fff !important; box-shadow: none; }
:global(.mobile-kline-drawer.is-large-chart .ant-drawer-wrapper-body) { width: 100% !important; height: 100% !important; min-width: 0; min-height: 0; display: flex; flex-direction: column; background: #fff; overflow: hidden; }
:global(.mobile-kline-drawer.is-large-chart .ant-drawer-header) { display: none; }
:global(.mobile-kline-drawer.is-large-chart .ant-drawer-title),
:global(.mobile-kline-drawer.is-large-chart .drawer-title strong) { color: #26323d; }
:global(.mobile-kline-drawer.is-large-chart .drawer-title span) { color: #737c85; }
:global(.mobile-kline-drawer.is-large-chart .ant-drawer-close) { width: 34px; height: 34px; margin-inline-end: 6px; color: #8a929b; }
:global(.mobile-kline-drawer.is-large-chart .large-chart-button) { color: #8a929b; }
:global(.mobile-kline-drawer.is-large-chart .ant-drawer-body) { flex: 1 1 auto; width: 100%; height: 100%; min-width: 0; min-height: 0; padding: max(2px, env(safe-area-inset-top)) max(4px, env(safe-area-inset-right)) max(4px, env(safe-area-inset-bottom)) max(4px, env(safe-area-inset-left)); overflow: hidden; display: flex; flex-direction: column; background: #fff; }
:global(.mobile-kline-drawer.is-large-chart .ant-spin-nested-loading),
:global(.mobile-kline-drawer.is-large-chart .ant-spin-container) { flex: 1 1 auto; width: 100%; min-width: 0; min-height: 0; display: flex; flex-direction: column; }
:global(.mobile-kline-drawer.is-large-chart .ant-spin-container::after) { display: none; }
:global(.mobile-kline-drawer.is-large-chart .detail-health-card),
:global(.mobile-kline-drawer.is-large-chart .view-switch),
:global(.mobile-kline-drawer.is-large-chart .minute-toolbar),
:global(.mobile-kline-drawer.is-large-chart .history-toolbar),
:global(.mobile-kline-drawer.is-large-chart .chart-heading),
:global(.mobile-kline-drawer.is-large-chart .history-heading),
:global(.mobile-kline-drawer.is-large-chart .quote-time),
:global(.mobile-kline-drawer.is-large-chart .chart-display-row),
:global(.mobile-kline-drawer.is-large-chart .quote-primary),
:global(.mobile-kline-drawer.is-large-chart .quote-summary),
:global(.mobile-kline-drawer.is-large-chart .selected-point-card),
:global(.mobile-kline-drawer.is-large-chart .data-note) { display: none; }
:global(.mobile-kline-drawer.is-large-chart .view-switch) { flex: none; margin-bottom: 6px; padding: 2px; border-radius: 14px; background: #f2f4f7; }
:global(.mobile-kline-drawer.is-large-chart .minute-toolbar),
:global(.mobile-kline-drawer.is-large-chart .history-toolbar) { flex: none; grid-template-columns: minmax(0, 1fr) auto; gap: 6px; margin-bottom: 5px; }
:global(.mobile-kline-drawer.is-large-chart .minute-toolbar .ant-segmented),
:global(.mobile-kline-drawer.is-large-chart .history-toolbar .ant-segmented) { border-radius: 14px; background: #f6f7f9; }
:global(.mobile-kline-drawer.is-large-chart .quote-primary) { flex: none; margin-bottom: 3px; padding: 3px 8px; border: 1px solid #e5e9ef; border-radius: 10px; background: #f8fafc; }
:global(.mobile-kline-drawer.is-large-chart .quote-primary > span),
:global(.mobile-kline-drawer.is-large-chart .quote-primary > small),
:global(.mobile-kline-drawer.is-large-chart .history-heading span),
:global(.mobile-kline-drawer.is-large-chart .quote-time) { color: #737c85; }
:global(.mobile-kline-drawer.is-large-chart .quote-primary > strong),
:global(.mobile-kline-drawer.is-large-chart .history-heading strong) { color: #26323d; }
:global(.mobile-kline-drawer.is-large-chart .chart-heading) { flex: none; min-height: 22px; color: #26323d; }
:global(.mobile-kline-drawer.is-large-chart .history-heading) { flex: none; margin: 2px 0 4px; color: #26323d; }
:global(.mobile-kline-drawer.is-large-chart .quote-time) { flex: none; margin: -2px 0 1px; font-size: 9px; }
:global(.mobile-kline-drawer.is-large-chart .chart-frame) { flex: 1 1 auto; display: flex; flex-direction: column; width: 100%; height: 100%; min-width: 0; min-height: 0; margin-top: 0; border: 0; border-radius: 0; background: #fff; box-shadow: none; overflow: hidden; }
:global(.mobile-kline-drawer.is-large-chart .large-point-strip) { position: relative; z-index: 1; flex: 0 0 auto; min-height: 24px; max-height: 28px; margin: 2px 44px 2px 4px; padding: 2px 8px; border: 1px solid rgba(222, 226, 232, .82); border-radius: 14px; background: rgba(255,255,255,.92); display: flex; align-items: center; gap: 10px; overflow-x: auto; overflow-y: hidden; scrollbar-width: none; box-shadow: 0 2px 8px rgba(31,45,61,.06); }
:global(.mobile-kline-drawer.is-large-chart .large-point-strip strong) { flex: 0 0 auto; max-width: 150px; color: #26323d; font-size: 11px; font-weight: 700; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
:global(.mobile-kline-drawer.is-large-chart .large-point-strip span) { flex: 0 0 auto; display: inline-flex; align-items: baseline; gap: 3px; white-space: nowrap; }
:global(.mobile-kline-drawer.is-large-chart .large-point-strip small) { margin-left: 5px; color: #858d96; font-size: 10px; font-weight: 500; }
:global(.mobile-kline-drawer.is-large-chart .large-point-strip::-webkit-scrollbar) { display: none; }
:global(.mobile-kline-drawer.is-large-chart .large-point-strip em) { color: #858d96; font-style: normal; font-size: 9px; }
:global(.mobile-kline-drawer.is-large-chart .large-point-strip b) { color: #26323d; font-size: 11px; }
:global(.mobile-kline-drawer.is-large-chart .large-point-strip select),
:global(.mobile-kline-drawer.is-large-chart .large-point-strip button) { flex: 0 0 auto; height: 22px; padding: 0 8px; border: 1px solid #dfe4ea; border-radius: 7px; background: #f7f8fa; color: #344054; font-size: 10px; line-height: 20px; }
:global(.mobile-kline-drawer.is-large-chart .large-point-strip select) { padding-right: 18px; }
:global(.mobile-kline-drawer.is-large-chart .large-point-strip button:active) { background: #eceff3; }
:global(.mobile-kline-drawer.is-large-chart .minute-chart) { flex: 1 1 auto; width: 100%; height: auto !important; min-width: 0; min-height: 0; max-height: none; background: #fff; }
:global(.mobile-kline-drawer.is-large-chart .chart-expand-fab) { top: 6px; right: 8px; bottom: auto; width: 30px; height: 30px; border-radius: 16px; background: rgba(255,255,255,.92); color: #7b828a; box-shadow: 0 4px 14px rgba(31,45,61,.14); }
@media (orientation: landscape) {
  :global(.mobile-kline-drawer.is-large-chart .ant-drawer-content) { inset: 0 !important; width: 100vw !important; height: 100vh !important; width: 100dvw !important; height: 100dvh !important; min-width: 0 !important; min-height: 0 !important; transform: none !important; }
  :global(.mobile-kline-drawer.is-large-chart .minute-chart) { height: 100% !important; min-height: 0; }
}
.decision-overlay-note { display: flex; flex-wrap: wrap; gap: 6px 12px; margin: 6px 0 2px; color: #7d8690; font-size: 10px; }
.decision-overlay-note strong { color: #172b3a; }
.decision-overlay-note span:nth-child(2) { color: #cf1322; }
.decision-overlay-note span:nth-child(3) { color: #07885a; }
.minute-evidence-strip { display: flex; flex-wrap: wrap; gap: 5px 12px; margin: 5px 0 3px; color: #7d8690; font-size: 10px; }
.minute-evidence-strip strong { color: #344054; font-weight: 600; }
.minute-evidence-strip .evidence-warn, .minute-evidence-strip .evidence-warn strong { color: #cf1322; }
.data-note { margin: 8px 0 0; color: #8a929b; font-size: 10px; line-height: 1.5; text-align: center; }
.price-up { color: #cf1322; }
.price-down { color: #07885a; }
:global(.mobile-kline-tooltip) { margin-bottom: 5px; white-space: nowrap; }
:global(.mobile-kline-tooltip span) { margin-left: 5px; color: #d4380d; font-size: 10px; }
:global(.mobile-kline-tooltip-row) { min-width: 132px; display: flex; justify-content: space-between; gap: 14px; line-height: 21px; }
:global(.mobile-kline-tooltip-row span) { color: #737b84; }

@media (max-width: 360px) {
  .minute-toolbar, .history-toolbar { grid-template-columns: 1fr; }
  .minute-toolbar :deep(.ant-btn) { width: 100%; }
  .quote-primary { align-items: flex-start; flex-wrap: wrap; }
  .quote-primary > small { margin-left: 0; }
}
</style>
