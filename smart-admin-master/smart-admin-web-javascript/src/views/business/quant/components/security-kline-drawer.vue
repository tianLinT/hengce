<template>
  <a-drawer :open="visible" width="min(1080px, 100vw)" class="security-kline-drawer" @close="close">
    <template #title>
      <div class="drawer-title">
        <strong>{{ security?.securityName || '日K行情' }}</strong>
        <span>{{ security?.symbol || '--' }}</span>
        <a-tag v-if="security?.securityType" :color="security.securityType === 'ETF' ? 'cyan' : 'blue'">{{ security.securityType }}</a-tag>
      </div>
    </template>

    <div class="view-toolbar">
      <a-segmented v-model:value="viewMode" :options="viewOptions" @change="changeView" />
      <div v-if="viewMode === 'history'" class="toolbar-actions">
        <a-segmented v-model:value="adjustType" :options="adjustOptions" @change="loadHistoricalData" />
        <a-button type="primary" :loading="syncing" @click="syncData">
          <template #icon><CloudDownloadOutlined /></template>
          同步1500根日K
        </a-button>
      </div>
      <div v-else class="toolbar-actions">
        <a-tag color="orange">知兔盘中数据</a-tag>
        <a-button v-if="security?.securityType === 'STOCK'" type="primary" :loading="intradayRefreshing" @click="refreshIntradayDailyK">
          <template #icon><SyncOutlined /></template>
          刷新盘中日K
        </a-button>
      </div>
    </div>

    <div v-show="viewMode === 'history'" class="kline-view">
      <div class="history-summary">
        <div><span>本次加载</span><strong>{{ dataList.length }} 根</strong></div>
        <div class="range-item"><span>数据范围</span><strong>{{ historyRange }}</strong></div>
        <div><span>最新交易日</span><strong>{{ latestHistory?.tradeDate || '--' }}</strong></div>
        <div><span>数据状态</span><a-tag :color="historyFreshness.color">{{ historyFreshness.label }}</a-tag></div>
      </div>
      <a-alert
        v-if="historyFreshness.stale"
        class="kline-alert"
        type="warning"
        show-icon
        :message="`历史日K最新仅到 ${latestHistory?.tradeDate || '未知日期'}`"
        description="同步数量只代表数据源返回的K线根数，不代表已经覆盖最新交易日。请结合标的上市状态、数据质量和数据源覆盖范围判断。"
      />
      <a-alert v-else-if="!loading && dataList.length > 0 && dataList.length < 60" class="kline-alert" type="warning" show-icon message="K线不足60根，均线与回测结果可能不完整" />
      <a-spin :spinning="loading">
        <div v-show="dataList.length" ref="historyChartRef" class="kline-chart"></div>
        <a-empty v-if="!loading && !dataList.length" class="chart-empty" description="暂无历史日K，请先执行同步" />
      </a-spin>
    </div>

    <div v-show="viewMode === 'intraday'" class="kline-view">
      <a-spin :spinning="intradayLoading">
        <template v-if="intradayDailyK">
          <div class="intraday-headline">
            <div>
              <a-tag color="orange">盘中未收盘</a-tag>
              <strong>{{ intradayDailyK.tradeDate }}</strong>
              <span>独立展示，不写入历史日K，也不参与正式回测</span>
            </div>
            <span>缓存更新时间 {{ intradayFetchedAt || '--' }}</span>
          </div>
          <div class="intraday-summary">
            <div><span>最新</span><strong :class="priceClass(intradayChange)">{{ formatChartPrice(intradayDailyK.closePrice) }}</strong></div>
            <div><span>涨跌</span><strong :class="priceClass(intradayChange)">{{ formatSigned(intradayChange) }}</strong></div>
            <div><span>涨跌幅</span><strong :class="priceClass(intradayChange)">{{ formatPercent(intradayChangePct) }}</strong></div>
            <div><span>开盘</span><strong>{{ formatChartPrice(intradayDailyK.openPrice) }}</strong></div>
            <div><span>最高</span><strong>{{ formatChartPrice(intradayDailyK.highPrice) }}</strong></div>
            <div><span>最低</span><strong>{{ formatChartPrice(intradayDailyK.lowPrice) }}</strong></div>
          </div>
          <div class="intraday-chart-title">
            <div><LineChartOutlined /><strong>盘中日K走势</strong></div>
            <span>最近59个已收盘交易日作为走势参考，橙色标记为今日盘中K线</span>
          </div>
          <div ref="intradayChartRef" class="kline-chart intraday-chart"></div>
        </template>
        <a-empty
          v-else-if="!intradayLoading"
          class="chart-empty"
          :description="security?.securityType === 'STOCK' ? '暂无盘中日K缓存，请点击右上角刷新' : '当前仅股票支持知兔盘中日K'"
        />
      </a-spin>
    </div>
  </a-drawer>
</template>

<script setup>
  import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue';
  import { message } from 'ant-design-vue';
  import { CloudDownloadOutlined, LineChartOutlined, SyncOutlined } from '@ant-design/icons-vue';
  import * as echarts from 'echarts';
  import { quantApi } from '/@/api/business/quant/quant-api';
  import { smartSentry } from '/@/lib/smart-sentry';

  const viewOptions = [
    { label: '历史日K', value: 'history' },
    { label: '盘中日K', value: 'intraday' },
  ];
  const adjustOptions = [
    { label: '比例前复权', value: 'forward' },
    { label: '差值前复权', value: 'forward_additive' },
    { label: '不复权', value: 'none' },
  ];
  const visible = ref(false);
  const security = ref();
  const viewMode = ref('history');
  const adjustType = ref('forward');
  const dataList = ref([]);
  const intradayHistory = ref([]);
  const intradayDailyK = ref();
  const intradayFetchedAt = ref();
  const loading = ref(false);
  const intradayLoading = ref(false);
  const syncing = ref(false);
  const intradayRefreshing = ref(false);
  const historyChartRef = ref();
  const intradayChartRef = ref();
  let historyChart;
  let intradayChart;

  const latestHistory = computed(() => dataList.value[dataList.value.length - 1]);
  const historyRange = computed(() => dataList.value.length
    ? `${dataList.value[0].tradeDate} 至 ${latestHistory.value.tradeDate}` : '--');
  const historyFreshness = computed(() => {
    const latest = latestHistory.value?.tradeDate;
    if (!latest) return { label: '暂无数据', color: 'default', stale: false };
    const lagDays = Math.floor((Date.now() - new Date(`${latest}T00:00:00`).getTime()) / 86400000);
    if (lagDays > 10) return { label: '明显滞后', color: 'red', stale: true };
    const status = security.value?.qualityStatus;
    const statusMap = {
      COMPLETE: { label: '质量完整', color: 'green' },
      INSUFFICIENT_HISTORY: { label: '历史不足', color: 'orange' },
      MISSING_LATEST: { label: '缺少最新', color: 'gold', stale: true },
      MIDDLE_GAP: { label: '存在缺口', color: 'volcano' },
      PRICE_ANOMALY: { label: '价格异常', color: 'red' },
      SYNC_FAILED: { label: '同步失败', color: 'red' },
    };
    return statusMap[status] || { label: '日期正常', color: 'blue', stale: false };
  });
  const intradayChange = computed(() => {
    const close = Number(intradayDailyK.value?.closePrice);
    const previous = Number(intradayDailyK.value?.prevClose);
    return Number.isFinite(close) && Number.isFinite(previous) ? close - previous : undefined;
  });
  const intradayChangePct = computed(() => {
    const previous = Number(intradayDailyK.value?.prevClose);
    return Number.isFinite(intradayChange.value) && previous ? intradayChange.value / previous * 100 : undefined;
  });
  const intradayRows = computed(() => buildIntradayRows(intradayHistory.value, intradayDailyK.value));

  function show(row) {
    security.value = row;
    viewMode.value = 'history';
    adjustType.value = 'forward';
    dataList.value = [];
    intradayHistory.value = [];
    intradayDailyK.value = undefined;
    intradayFetchedAt.value = undefined;
    visible.value = true;
    nextTick(loadAllData);
  }

  function close() { visible.value = false; }

  async function loadAllData() {
    await Promise.all([loadHistoricalData(), loadIntradayData()]);
  }

  async function loadHistoricalData() {
    if (!security.value?.securityId) return;
    loading.value = true;
    try {
      const result = await quantApi.getKlines({ securityId: security.value.securityId, count: 1500, adjustType: adjustType.value });
      dataList.value = sortRows(result.data || []);
      await nextTick();
      renderHistoryChart();
    } catch (error) {
      smartSentry.captureError(error);
    } finally {
      loading.value = false;
    }
  }

  async function loadIntradayData() {
    if (security.value?.securityType !== 'STOCK') return;
    intradayLoading.value = true;
    try {
      const [historyResult, zhituResult] = await Promise.all([
        quantApi.getKlines({ securityId: security.value.securityId, count: 60, adjustType: 'forward' }),
        quantApi.getZhituStockData(security.value.securityId),
      ]);
      intradayHistory.value = sortRows(historyResult.data || []);
      intradayDailyK.value = zhituResult.data?.intradayDailyK;
      intradayFetchedAt.value = zhituResult.data?.intradayDailyKFetchedAt;
      await nextTick();
      if (viewMode.value === 'intraday') renderIntradayChart();
    } catch (error) {
      smartSentry.captureError(error);
    } finally {
      intradayLoading.value = false;
    }
  }

  async function syncData() {
    syncing.value = true;
    try {
      const result = await quantApi.syncKlines({ securityId: security.value.securityId, count: 1500, adjustType: adjustType.value });
      const text = result.msg || '历史日K同步完成';
      if (text.includes('明显滞后') || text.includes('注意')) message.warning(text, 6);
      else message.success(text);
      await Promise.all([loadHistoricalData(), loadIntradayHistory()]);
    } catch (error) {
      smartSentry.captureError(error);
    } finally {
      syncing.value = false;
    }
  }

  async function loadIntradayHistory() {
    if (security.value?.securityType !== 'STOCK') return;
    try {
      const result = await quantApi.getKlines({ securityId: security.value.securityId, count: 60, adjustType: 'forward' });
      intradayHistory.value = sortRows(result.data || []);
    } catch (error) {
      smartSentry.captureError(error);
    }
  }

  async function refreshIntradayDailyK() {
    intradayRefreshing.value = true;
    try {
      const result = await quantApi.refreshZhituIntradayDailyK(security.value.securityId);
      intradayDailyK.value = result.data?.intradayDailyK;
      intradayFetchedAt.value = result.data?.intradayDailyKFetchedAt;
      message.success('盘中日K已刷新，本次使用1次知兔额度');
      await nextTick();
      renderIntradayChart();
    } catch (error) {
      smartSentry.captureError(error);
    } finally {
      intradayRefreshing.value = false;
    }
  }

  async function changeView() {
    await nextTick();
    window.requestAnimationFrame(() => {
      if (viewMode.value === 'history') renderHistoryChart();
      else renderIntradayChart();
    });
  }

  function sortRows(rows) {
    return [...rows].sort((left, right) => `${left.tradeDate}`.localeCompare(`${right.tradeDate}`));
  }

  function buildIntradayRows(history, intraday) {
    if (!intraday?.tradeDate || !intraday?.openPrice || !intraday?.highPrice || !intraday?.lowPrice || !intraday?.closePrice) return [];
    const rows = sortRows(history).slice(-59).map((item) => ({ ...item }));
    const current = { ...intraday, intraday: true };
    if (rows[rows.length - 1]?.tradeDate === current.tradeDate) rows[rows.length - 1] = current;
    else rows.push(current);
    const index = rows.length - 1;
    rows[index].ma26 = averageClose(rows, index, 26);
    rows[index].ma60 = averageClose(rows, index, 60);
    return rows;
  }

  function averageClose(rows, index, period) {
    if (index < period - 1) return null;
    const values = rows.slice(index - period + 1, index + 1).map((item) => Number(item.closePrice));
    if (values.some((value) => !Number.isFinite(value))) return null;
    return Number((values.reduce((sum, value) => sum + value, 0) / period).toFixed(6));
  }

  function renderHistoryChart() {
    if (!historyChartRef.value || !dataList.value.length) return;
    if (!historyChart || historyChart.getDom() !== historyChartRef.value) {
      historyChart?.dispose();
      historyChart = echarts.init(historyChartRef.value);
    }
    renderCandlestickChart(historyChart, dataList.value, false);
  }

  function renderIntradayChart() {
    if (!intradayChartRef.value || !intradayRows.value.length) return;
    if (!intradayChart || intradayChart.getDom() !== intradayChartRef.value) {
      intradayChart?.dispose();
      intradayChart = echarts.init(intradayChartRef.value);
    }
    renderCandlestickChart(intradayChart, intradayRows.value, true);
  }

  function renderCandlestickChart(chart, rows, intradayMode) {
    const dates = rows.map((item) => item.tradeDate);
    const candles = rows.map((item) => {
      const value = [item.openPrice, item.closePrice, item.lowPrice, item.highPrice];
      return item.intraday
        ? { value, itemStyle: { color: '#d46b08', color0: '#d46b08', borderColor: '#d46b08', borderColor0: '#d46b08' } }
        : value;
    });
    const visibleCount = intradayMode ? rows.length : Math.min(160, rows.length);
    const start = rows.length ? Math.max(0, (rows.length - visibleCount) / rows.length * 100) : 0;
    chart.setOption({
      animation: false,
      tooltip: { trigger: 'axis', axisPointer: { type: 'cross' }, formatter: (params) => formatKlineTooltip(params, rows) },
      axisPointer: { link: [{ xAxisIndex: 'all' }] },
      legend: { data: ['日K', 'MA26', 'MA60', '成交量'], top: 5 },
      grid: [
        { left: 62, right: 28, top: 48, height: '62%' },
        { left: 62, right: 28, top: '76%', height: '11%' },
      ],
      xAxis: [
        { type: 'category', data: dates, boundaryGap: true, axisLine: { lineStyle: { color: '#c8cbd0' } }, axisLabel: { hideOverlap: true } },
        { type: 'category', gridIndex: 1, data: dates, boundaryGap: true, axisLabel: { show: false }, axisTick: { show: false } },
      ],
      yAxis: [
        { scale: true, splitLine: { lineStyle: { color: '#edf0f3' } } },
        { scale: true, gridIndex: 1, splitNumber: 2, axisLabel: { formatter: formatCompact }, splitLine: { show: false } },
      ],
      dataZoom: intradayMode
        ? [{ type: 'inside', xAxisIndex: [0, 1], start: 0, end: 100 }]
        : [{ type: 'inside', xAxisIndex: [0, 1], start, end: 100 }, { type: 'slider', xAxisIndex: [0, 1], bottom: 5, height: 18, start, end: 100 }],
      series: [
        {
          name: '日K', type: 'candlestick', data: candles,
          itemStyle: { color: '#cf1322', color0: '#07885a', borderColor: '#cf1322', borderColor0: '#07885a' },
          markPoint: intradayMode ? { symbol: 'pin', symbolSize: 42, itemStyle: { color: '#d46b08' }, data: [{ coord: [dates.length - 1, rows[rows.length - 1].highPrice], value: '盘中' }] } : undefined,
        },
        { name: 'MA26', type: 'line', data: rows.map((item) => item.ma26), showSymbol: false, lineStyle: { width: 1.4, color: '#1677ff' } },
        { name: 'MA60', type: 'line', data: rows.map((item) => item.ma60), showSymbol: false, lineStyle: { width: 1.4, color: '#d48806' } },
        {
          name: '成交量', type: 'bar', xAxisIndex: 1, yAxisIndex: 1, data: rows.map((item) => item.volume),
          itemStyle: { color: (params) => Number(rows[params.dataIndex]?.closePrice) >= Number(rows[params.dataIndex]?.openPrice) ? '#e59b9f' : '#78b7a4' },
        },
      ],
    }, true);
    chart.resize();
  }

  function formatKlineTooltip(params, rows) {
    const first = Array.isArray(params) ? params[0] : params;
    const row = rows[first?.dataIndex];
    if (!row) return '';
    const status = row.intraday ? '<span class="kline-tooltip-status">盘中未收盘</span>' : '';
    return [
      `<div class="kline-tooltip-title"><strong>${row.tradeDate || '--'}</strong>${status}</div>`,
      `<div class="kline-tooltip-row"><span>开盘</span><strong>${formatChartPrice(row.openPrice)}</strong></div>`,
      `<div class="kline-tooltip-row"><span>${row.intraday ? '最新' : '收盘'}</span><strong>${formatChartPrice(row.closePrice)}</strong></div>`,
      `<div class="kline-tooltip-row"><span>最低</span><strong>${formatChartPrice(row.lowPrice)}</strong></div>`,
      `<div class="kline-tooltip-row"><span>最高</span><strong>${formatChartPrice(row.highPrice)}</strong></div>`,
      `<div class="kline-tooltip-row"><span>成交量</span><strong>${formatVolume(row.volume)}</strong></div>`,
      `<div class="kline-tooltip-row"><span>成交额</span><strong>${formatAmount(row.amount)}</strong></div>`,
      `<div class="kline-tooltip-row"><span>MA26</span><strong>${formatChartPrice(row.ma26)}</strong></div>`,
      `<div class="kline-tooltip-row"><span>MA60</span><strong>${formatChartPrice(row.ma60)}</strong></div>`,
    ].join('');
  }

  function formatChartPrice(value) {
    if (value == null || !Number.isFinite(Number(value))) return '--';
    return Number(value).toFixed(Number(value) < 10 ? 3 : 2);
  }
  function formatSigned(value) { return value == null || !Number.isFinite(Number(value)) ? '--' : `${Number(value) > 0 ? '+' : ''}${Number(value).toFixed(2)}`; }
  function formatPercent(value) { return value == null || !Number.isFinite(Number(value)) ? '--' : `${Number(value) > 0 ? '+' : ''}${Number(value).toFixed(2)}%`; }
  function formatCompact(value) {
    const number = Number(value);
    if (!Number.isFinite(number)) return '--';
    return Math.abs(number) >= 1e8 ? `${(number / 1e8).toFixed(0)}亿` : `${(number / 1e4).toFixed(0)}万`;
  }
  function formatVolume(value) {
    const number = Number(value);
    if (!Number.isFinite(number)) return '--';
    return Math.abs(number) >= 1e8 ? `${(number / 1e8).toFixed(2)}亿股` : `${(number / 1e4).toFixed(2)}万股`;
  }
  function formatAmount(value) {
    const number = Number(value);
    if (!Number.isFinite(number)) return '--';
    return Math.abs(number) >= 1e8 ? `${(number / 1e8).toFixed(2)}亿元` : `${(number / 1e4).toFixed(2)}万元`;
  }
  function priceClass(value) { return Number(value) > 0 ? 'price-up' : Number(value) < 0 ? 'price-down' : ''; }
  function resizeCharts() { historyChart?.resize(); intradayChart?.resize(); }

  onMounted(() => window.addEventListener('resize', resizeCharts));
  onBeforeUnmount(() => {
    window.removeEventListener('resize', resizeCharts);
    historyChart?.dispose();
    intradayChart?.dispose();
  });
  defineExpose({ show });
</script>

<style scoped lang="less">
  .drawer-title { display: flex; align-items: center; gap: 9px; min-width: 0; }
  .drawer-title strong { overflow: hidden; color: #172b3a; font-size: 16px; text-overflow: ellipsis; white-space: nowrap; }
  .drawer-title span { color: #7b858f; font-size: 12px; }
  .drawer-title :deep(.ant-tag) { margin-inline-end: 0; }
  .view-toolbar { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 12px; padding-bottom: 14px; border-bottom: 1px solid #e7ebef; }
  .toolbar-actions { display: flex; align-items: center; flex-wrap: wrap; gap: 10px; }
  .toolbar-actions :deep(.ant-tag) { margin-inline-end: 0; }
  .history-summary { display: grid; grid-template-columns: 0.75fr 1.7fr 1fr 0.9fr; border: 1px solid #e3e8eb; border-radius: 6px; margin: 14px 0 12px; }
  .history-summary > div { display: flex; flex-direction: column; justify-content: center; gap: 5px; min-width: 0; min-height: 68px; padding: 10px 15px; border-right: 1px solid #edf0f3; }
  .history-summary > div:last-child { border-right: 0; }
  .history-summary span { color: #7a8089; font-size: 12px; }
  .history-summary strong { overflow: hidden; color: #26323d; font-size: 14px; text-overflow: ellipsis; white-space: nowrap; }
  .history-summary :deep(.ant-tag) { align-self: flex-start; margin-inline-end: 0; }
  .kline-alert { margin-bottom: 12px; }
  .kline-view { min-width: 0; }
  .kline-chart { width: 100%; height: 600px; }
  .chart-empty { height: 420px; padding-top: 120px; }
  .intraday-headline { display: flex; align-items: center; justify-content: space-between; gap: 16px; min-height: 58px; padding: 10px 14px; border-left: 3px solid #d48806; margin: 14px 0 12px; background: #fffaf0; color: #756b5e; font-size: 12px; }
  .intraday-headline > div { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; }
  .intraday-headline :deep(.ant-tag) { margin-inline-end: 0; }
  .intraday-headline strong { color: #332e28; font-size: 14px; }
  .intraday-summary { display: grid; grid-template-columns: repeat(6, minmax(0, 1fr)); border: 1px solid #e3e8eb; border-radius: 6px; }
  .intraday-summary > div { display: flex; flex-direction: column; justify-content: center; min-height: 76px; padding: 11px 14px; border-right: 1px solid #edf0f3; }
  .intraday-summary > div:last-child { border-right: 0; }
  .intraday-summary span { color: #7a8089; font-size: 12px; }
  .intraday-summary strong { margin-top: 5px; color: #25313c; font-size: 18px; }
  .price-up { color: #cf1322 !important; }
  .price-down { color: #07885a !important; }
  .intraday-chart-title { display: flex; align-items: center; justify-content: space-between; gap: 14px; min-height: 44px; margin-top: 10px; border-bottom: 1px solid #edf0f3; }
  .intraday-chart-title > div { display: flex; align-items: center; gap: 7px; color: #0f766e; }
  .intraday-chart-title > div strong { color: #172b3a; }
  .intraday-chart-title > span { color: #87919b; font-size: 12px; }
  .intraday-chart { height: 540px; }
  :global(.kline-tooltip-title) { display: flex; align-items: center; justify-content: space-between; gap: 14px; padding-bottom: 6px; border-bottom: 1px solid #edf0f3; margin-bottom: 5px; }
  :global(.kline-tooltip-status) { color: #d46b08; font-size: 12px; font-weight: 400; }
  :global(.kline-tooltip-row) { display: flex; justify-content: space-between; gap: 24px; min-width: 166px; line-height: 22px; }
  :global(.kline-tooltip-row span) { color: #7a8089; }
  @media (max-width: 760px) {
    .view-toolbar, .intraday-headline, .intraday-chart-title { align-items: flex-start; flex-direction: column; }
    .toolbar-actions { width: 100%; }
    .history-summary { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .history-summary > div:nth-child(2) { border-right: 0; }
    .history-summary > div:nth-child(-n + 2) { border-bottom: 1px solid #edf0f3; }
    .intraday-summary { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .intraday-summary > div { border-bottom: 1px solid #edf0f3; }
    .intraday-summary > div:nth-child(2n) { border-right: 0; }
    .intraday-summary > div:nth-last-child(-n + 2) { border-bottom: 0; }
    .kline-chart { height: 470px; }
  }
</style>
