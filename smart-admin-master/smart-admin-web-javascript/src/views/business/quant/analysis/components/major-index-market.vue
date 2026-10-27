<template>
  <section class="index-market">
    <div class="section-header index-header">
      <div><LineChartOutlined /><h2>主要指数</h2></div>
      <div class="index-actions">
        <span>公开市场行情 · {{ latestQuoteTime || '--' }}</span>
        <a-button type="text" size="small" :loading="quotesLoading" title="刷新指数行情" @click="loadQuotes(true)">
          <template #icon><ReloadOutlined /></template>
        </a-button>
      </div>
    </div>

    <a-spin :spinning="quotesLoading && !quotes.length">
      <div v-if="quotes.length" class="index-grid">
        <button
          v-for="item in quotes"
          :key="item.code"
          type="button"
          class="index-item"
          :class="[{ active: item.code === selectedCode }, priceClass(item.changePct)]"
          @click="selectIndex(item.code)"
        >
          <span class="index-title"><strong>{{ item.name }}</strong><small>{{ item.code }}</small></span>
          <span class="index-price">{{ formatPrice(item.lastPrice) }}</span>
          <span class="index-change">{{ formatPercent(item.changePct) }} <small>{{ formatSigned(item.changeAmount) }}</small></span>
          <span class="index-metrics">
            <small>开 {{ formatPrice(item.openPrice) }}</small>
            <small>高 {{ formatPrice(item.highPrice) }}</small>
            <small>低 {{ formatPrice(item.lowPrice) }}</small>
            <small>振 {{ formatPercent(item.amplitude, false) }}</small>
            <small>额 {{ formatAmount(item.amount) }}</small>
          </span>
        </button>
      </div>
      <a-empty v-else-if="!quotesLoading" description="指数行情暂时不可用" />
    </a-spin>

    <div class="trend-header">
      <div class="trend-title">
        <strong>{{ selectedQuote?.name || trend.name || '指数走势' }}</strong>
        <span :class="priceClass(selectedQuote?.changePct)">{{ formatPrice(selectedQuote?.lastPrice) }}</span>
        <span :class="priceClass(selectedQuote?.changePct)">{{ formatPercent(selectedQuote?.changePct) }}</span>
      </div>
      <a-segmented v-model:value="period" :options="periodOptions" @change="loadTrend" />
    </div>
    <a-spin :spinning="trendLoading">
      <div v-show="trend.points.length" ref="chartRef" class="index-chart"></div>
      <a-empty v-if="!trendLoading && !trend.points.length" class="trend-empty" description="暂无该周期走势" />
    </a-spin>
  </section>
</template>

<script setup>
  import { computed, nextTick, onActivated, onBeforeUnmount, onDeactivated, onMounted, reactive, ref } from 'vue';
  import { LineChartOutlined, ReloadOutlined } from '@ant-design/icons-vue';
  import * as echarts from 'echarts';
  import { quantApi } from '/@/api/business/quant/quant-api';
  import { smartSentry } from '/@/lib/smart-sentry';

  const quotes = ref([]);
  const selectedCode = ref('000001.SH');
  const period = ref('intraday');
  const quotesLoading = ref(false);
  const trendLoading = ref(false);
  const chartRef = ref();
  const trend = reactive({ name: '', period: '', prevClose: null, points: [] });
  const periodOptions = [
    { label: '分时', value: 'intraday' },
    { label: '5日', value: '5d' },
    { label: '日K', value: 'day' },
    { label: '周K', value: 'week' },
    { label: '月K', value: 'month' },
  ];
  const selectedQuote = computed(() => quotes.value.find((item) => item.code === selectedCode.value));
  const latestQuoteTime = computed(() => {
    const times = quotes.value.map((item) => item.quoteTime).filter(Boolean).sort();
    return times.length ? times[times.length - 1] : '';
  });
  let chart;
  let refreshTimer;
  let componentActive = false;
  let quoteRequestVersion = 0;
  let trendRequestVersion = 0;

  async function loadQuotes(refreshTrend = false) {
    if (quotesLoading.value) return;
    const requestVersion = ++quoteRequestVersion;
    quotesLoading.value = true;
    try {
      const result = await quantApi.getIndexQuotes();
      if (requestVersion !== quoteRequestVersion) return;
      quotes.value = Array.isArray(result.data) ? result.data : [];
      if (quotes.value.length && !quotes.value.some((item) => item.code === selectedCode.value)) {
        selectedCode.value = quotes.value[0].code;
      }
      if (refreshTrend || !trend.points.length) await loadTrend();
    } catch (error) {
      if (requestVersion === quoteRequestVersion) smartSentry.captureError(error);
    } finally {
      if (requestVersion === quoteRequestVersion) quotesLoading.value = false;
    }
  }

  async function selectIndex(code) {
    if (selectedCode.value === code) return;
    selectedCode.value = code;
    await loadTrend();
  }

  async function loadTrend() {
    if (!selectedCode.value) return;
    const code = selectedCode.value;
    const currentPeriod = period.value;
    const requestVersion = ++trendRequestVersion;
    trendLoading.value = true;
    try {
      const result = await quantApi.getIndexTrend(code, currentPeriod);
      if (requestVersion !== trendRequestVersion || code !== selectedCode.value || currentPeriod !== period.value) return;
      Object.assign(trend, { name: '', period: currentPeriod, prevClose: null, points: [] }, result.data || {});
      await nextTick();
      if (requestVersion !== trendRequestVersion || !componentActive) return;
      renderChart();
    } catch (error) {
      if (requestVersion !== trendRequestVersion) return;
      Object.assign(trend, { name: '', period: period.value, prevClose: null, points: [] });
      chart?.clear();
      smartSentry.captureError(error);
    } finally {
      if (requestVersion === trendRequestVersion) trendLoading.value = false;
    }
  }

  function renderChart() {
    if (!chartRef.value || !trend.points.length) return;
    chart ||= echarts.init(chartRef.value);
    const klineFlag = ['day', 'week', 'month'].includes(period.value);
    const times = trend.points.map((item) => item.time);
    const common = {
      animation: false,
      tooltip: { trigger: 'axis', axisPointer: { type: klineFlag ? 'cross' : 'line' } },
      axisPointer: { link: [{ xAxisIndex: 'all' }] },
    };
    if (klineFlag) {
      chart.setOption({
        ...common,
        legend: { data: ['指数K线', '成交量'], top: 5 },
        grid: [
          { left: 62, right: 24, top: 42, height: '62%' },
          { left: 62, right: 24, top: '76%', height: '14%' },
        ],
        xAxis: [
          { type: 'category', data: times, boundaryGap: true, axisLine: { lineStyle: { color: '#c8cbd0' } }, axisLabel: { hideOverlap: true } },
          { type: 'category', gridIndex: 1, data: times, boundaryGap: true, axisLabel: { show: false }, axisTick: { show: false } },
        ],
        yAxis: [
          { scale: true, splitLine: { lineStyle: { color: '#edf0f3' } } },
          { scale: true, gridIndex: 1, splitNumber: 2, axisLabel: { formatter: (value) => formatCompact(value) }, splitLine: { show: false } },
        ],
        dataZoom: [{ type: 'inside', xAxisIndex: [0, 1], start: 50, end: 100 }, { type: 'slider', xAxisIndex: [0, 1], bottom: 4, height: 16, start: 50, end: 100 }],
        series: [
          {
            name: '指数K线', type: 'candlestick', data: trend.points.map((item) => [item.openPrice, item.closePrice, item.lowPrice, item.highPrice]),
            itemStyle: { color: '#cf1322', color0: '#07885a', borderColor: '#cf1322', borderColor0: '#07885a' },
          },
          {
            name: '成交量', type: 'bar', xAxisIndex: 1, yAxisIndex: 1, data: trend.points.map((item) => item.volume),
            itemStyle: { color: '#91a7b5' },
          },
        ],
      }, true);
      return;
    }
    chart.setOption({
      ...common,
      legend: { data: ['指数', '均价'], top: 5 },
      grid: { left: 62, right: 24, top: 42, bottom: 42 },
      xAxis: { type: 'category', data: times, boundaryGap: false, axisLine: { lineStyle: { color: '#c8cbd0' } }, axisLabel: { hideOverlap: true } },
      yAxis: { scale: true, splitLine: { lineStyle: { color: '#edf0f3' } } },
      dataZoom: period.value === '5d' ? [{ type: 'inside', start: 0, end: 100 }] : [],
      series: [
        {
          name: '指数', type: 'line', data: trend.points.map((item) => item.closePrice), showSymbol: false, smooth: false,
          lineStyle: { width: 1.6, color: '#cf1322' }, areaStyle: { color: 'rgba(207, 19, 34, 0.08)' },
          markLine: trend.prevClose == null ? undefined : { silent: true, symbol: 'none', lineStyle: { color: '#9aa4ad', type: 'dashed' }, data: [{ yAxis: trend.prevClose, name: '昨收' }] },
        },
        { name: '均价', type: 'line', data: trend.points.map((item) => item.averagePrice), showSymbol: false, lineStyle: { width: 1.2, color: '#d48806' } },
      ],
    }, true);
  }

  function formatPrice(value) { return value == null || !Number.isFinite(Number(value)) ? '--' : Number(value).toFixed(2); }
  function formatSigned(value) { return value == null || !Number.isFinite(Number(value)) ? '--' : `${Number(value) > 0 ? '+' : ''}${Number(value).toFixed(2)}`; }
  function formatPercent(value, signed = true) {
    return value == null || !Number.isFinite(Number(value)) ? '--' : `${signed && Number(value) > 0 ? '+' : ''}${Number(value).toFixed(2)}%`;
  }
  function formatAmount(value) {
    if (value == null || !Number.isFinite(Number(value))) return '--';
    const number = Number(value);
    return Math.abs(number) >= 1e8 ? `${(number / 1e8).toFixed(1)}亿` : `${(number / 1e4).toFixed(1)}万`;
  }
  function formatCompact(value) { return Math.abs(Number(value)) >= 1e8 ? `${(Number(value) / 1e8).toFixed(0)}亿` : `${(Number(value) / 1e4).toFixed(0)}万`; }
  function priceClass(value) { return Number(value) > 0 ? 'price-up' : Number(value) < 0 ? 'price-down' : ''; }
  function resizeChart() { chart?.resize(); }
  function startRefreshTimer() {
    window.clearInterval(refreshTimer);
    if (!componentActive) return;
    refreshTimer = window.setInterval(() => {
      if (componentActive && !document.hidden) loadQuotes(false);
    }, 30000);
  }
  function stopRefreshTimer() {
    componentActive = false;
    quoteRequestVersion += 1;
    trendRequestVersion += 1;
    quotesLoading.value = false;
    trendLoading.value = false;
    window.clearInterval(refreshTimer);
    refreshTimer = undefined;
  }

  onMounted(() => {
    componentActive = true;
    loadQuotes(true);
    startRefreshTimer();
    window.addEventListener('resize', resizeChart);
  });
  onActivated(() => {
    if (componentActive) return;
    componentActive = true;
    loadQuotes(true);
    startRefreshTimer();
  });
  onDeactivated(stopRefreshTimer);
  onBeforeUnmount(() => {
    stopRefreshTimer();
    window.removeEventListener('resize', resizeChart);
    chart?.dispose();
  });
</script>

<style scoped lang="less">
  .index-market { min-width: 0; border: 1px solid #e4eaf1; border-radius: 8px; margin-bottom: 22px; padding: 14px; background: #fff; box-shadow: 0 8px 22px rgba(21, 35, 52, 0.05); }
  .section-header { display: flex; align-items: center; justify-content: space-between; min-height: 38px; border-bottom: 1px solid #eef2f6; margin-bottom: 12px; }
  .section-header > div:first-child { display: flex; align-items: center; gap: 7px; color: #0f766e; }
  .section-header h2 { margin: 0; color: #172b3a; font-size: 16px; font-weight: 600; letter-spacing: 0; }
  .index-actions { display: flex; align-items: center; color: #87919b; font-size: 12px; }
  .index-grid { display: grid; grid-template-columns: repeat(4, minmax(210px, 1fr)); gap: 10px; }
  .index-item { min-width: 0; border: 1px solid #e6ecf2; border-radius: 8px; padding: 12px 13px; background: linear-gradient(180deg, #fff, #fbfcfe); color: #172b3a; text-align: left; cursor: pointer; transition: border-color 0.2s, box-shadow 0.2s, transform 0.2s; }
  .index-item:hover { border-color: rgba(15, 118, 110, 0.24); box-shadow: 0 8px 18px rgba(21, 35, 52, 0.07); transform: translateY(-1px); }
  .index-item.active { border-color: rgba(15, 118, 110, 0.38); box-shadow: inset 3px 0 0 #0f766e, 0 8px 18px rgba(21, 35, 52, 0.06); background: #f4f9f8; }
  .index-title { display: flex; align-items: baseline; justify-content: space-between; gap: 8px; }
  .index-title strong { overflow: hidden; font-size: 14px; text-overflow: ellipsis; white-space: nowrap; }
  .index-title small { color: #9099a2; font-size: 11px; }
  .index-price { display: inline-block; margin-top: 6px; font-size: 21px; font-weight: 650; line-height: 1; }
  .index-change { margin-left: 10px; font-size: 13px; font-weight: 600; }
  .index-change small { margin-left: 4px; font-size: 11px; font-weight: 400; }
  .index-metrics { display: grid; grid-template-columns: repeat(5, auto); gap: 5px; border-top: 1px dashed #e8edf2; margin-top: 10px; padding-top: 8px; color: #77818b; }
  .index-metrics small { overflow: hidden; font-size: 10px; text-overflow: ellipsis; white-space: nowrap; }
  .trend-header { display: flex; align-items: center; justify-content: space-between; gap: 12px; min-height: 48px; margin-top: 10px; }
  .trend-title { display: flex; align-items: baseline; gap: 10px; }
  .trend-title strong { color: #172b3a; font-size: 15px; }
  .trend-title span { font-size: 14px; font-weight: 600; }
  .index-chart { width: 100%; height: 420px; border: 1px solid #edf1f5; border-radius: 8px; background: #fff; }
  .trend-empty { height: 300px; padding-top: 80px; }
  .price-up { color: #cf1322 !important; }
  .price-down { color: #07885a !important; }
  @media (max-width: 1280px) { .index-grid { grid-template-columns: repeat(3, minmax(210px, 1fr)); } }
  @media (max-width: 900px) { .index-grid { grid-template-columns: repeat(2, minmax(210px, 1fr)); } }
  @media (max-width: 600px) {
    .index-grid { grid-template-columns: 1fr; }
    .index-header, .trend-header { align-items: flex-start; flex-direction: column; padding-bottom: 8px; }
    .index-actions { align-self: stretch; justify-content: space-between; }
    .index-chart { height: 360px; }
  }
</style>

