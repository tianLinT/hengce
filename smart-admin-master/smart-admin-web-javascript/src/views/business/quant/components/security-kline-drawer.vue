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
        <a-segmented v-model:value="historyPeriod" :options="historyPeriodOptions" @change="changeHistoryPeriod" />
        <a-segmented v-model:value="historyChartType" :options="historyChartTypeOptions" @change="renderHistoryChart" />
        <a-segmented v-model:value="adjustType" :options="adjustOptions" @change="loadHistoricalData" />
        <a-button type="primary" :loading="syncing" @click="syncData">
          <template #icon><CloudDownloadOutlined /></template>
          同步1500根日K
        </a-button>
      </div>
      <div v-else class="toolbar-actions">
        <a-tag color="green">AKShare · 新浪优先 / 东方财富备用</a-tag>
        <a-segmented v-if="viewMode === 'minute'" v-model:value="minutePeriod" :options="minutePeriodOptions" @change="changeMinutePeriod" />
        <a-segmented v-if="viewMode === 'minute'" v-model:value="minuteChartType" :options="minuteChartTypeOptions" @change="renderMinuteChart" />
        <a-button type="primary" @click="refreshRealtimeData">
          <template #icon><SyncOutlined /></template>
          刷新实时行情
        </a-button>
      </div>
    </div>

    <div v-show="viewMode === 'history'" class="kline-view">
      <div class="history-summary">
        <div><span>{{ historyPeriodLabel }}数据</span><strong>{{ historyRows.length }} 根</strong></div>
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
        <div v-show="historyRows.length" ref="historyChartRef" class="kline-chart"></div>
        <a-empty v-if="!loading && !dataList.length" class="chart-empty" description="暂无历史日K，请先执行同步" />
      </a-spin>
    </div>

    <div v-show="viewMode === 'minute'" class="kline-view">
      <a-spin :spinning="intradayLoading">
        <div v-if="minuteBars.length" class="minute-headline">
          <div>
            <a-tag :color="marketStatusMeta.color">{{ marketStatusMeta.label }}</a-tag>
            <strong>{{ minutePeriod }}分钟{{ minuteChartType === 'candlestick' ? 'K' : '折线' }}</strong>
            <span>仅按当前标的请求，共 {{ minuteBars.length }} 根</span>
          </div>
          <span>行情时间 {{ realtimeQuote?.quoteTime || '--' }} · 服务刷新 {{ intradayFetchedAt || '--' }}</span>
        </div>

        <div v-if="realtimeQuote" class="realtime-quote-panel">
          <div class="quote-primary">
            <span>价格</span>
            <strong :class="priceClass(realtimeQuote.changeAmount)">{{ formatChartPrice(realtimeQuote.lastPrice) }}</strong>
            <small :class="priceClass(realtimeQuote.changeAmount)">
              {{ formatSigned(realtimeQuote.changeAmount) }}　{{ formatRatioPercent(realtimeQuote.changePct) }}
            </small>
          </div>
          <div class="quote-metrics">
            <div><span>今开</span><strong>{{ formatChartPrice(realtimeQuote.openPrice) }}</strong></div>
            <div><span>最高</span><strong>{{ formatChartPrice(realtimeQuote.highPrice) }}</strong></div>
            <div><span>最低</span><strong>{{ formatChartPrice(realtimeQuote.lowPrice) }}</strong></div>
            <div><span>换手率</span><strong>{{ formatPercentPoint(realtimeQuote.turnoverRate) }}</strong></div>
            <div><span>成交量</span><strong>{{ formatLots(realtimeQuote.volume) }}</strong></div>
            <div><span>成交额</span><strong>{{ formatAmount(realtimeQuote.amount) }}</strong></div>
            <div><span>总市值</span><strong>{{ formatAmount(realtimeQuote.totalMarketValue) }}</strong></div>
            <div><span>流通市值</span><strong>{{ formatAmount(realtimeQuote.floatMarketValue) }}</strong></div>
            <div><span>市盈率 TTM</span><strong>{{ formatNumber(realtimeQuote.peTtm) }}</strong></div>
          </div>
        </div>

        <div v-show="minuteBars.length" ref="minuteChartRef" class="kline-chart minute-chart"></div>
        <a-empty
          v-if="!intradayLoading && !minuteBars.length"
          class="chart-empty"
          description="暂无当天分钟K，请确认AKShare服务已启动"
        />
      </a-spin>
    </div>
  </a-drawer>
</template>

<script setup>
  import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue';
  import { message } from 'ant-design-vue';
  import { CloudDownloadOutlined, SyncOutlined } from '@ant-design/icons-vue';
  import * as echarts from 'echarts';
  import { quantApi } from '/@/api/business/quant/quant-api';
  import { smartSentry } from '/@/lib/smart-sentry';

  const viewOptions = [
    { label: '历史K线', value: 'history' },

    { label: '分时K线', value: 'minute' },
  ];
  const historyPeriodOptions = [
    { label: '日K', value: 'day' },
    { label: '周K', value: 'week' },
    { label: '月K', value: 'month' },
    { label: '五日', value: '5d' },
  ];
  const historyChartTypeOptions = [
    { label: '折线', value: 'line' },
    { label: 'K线', value: 'candlestick' },
  ];
  const minutePeriodOptions = [
    { label: '1分', value: '1' },
    { label: '5分', value: '5' },
    { label: '15分', value: '15' },
    { label: '30分', value: '30' },
    { label: '60分', value: '60' },
  ];
  const minuteChartTypeOptions = [
    { label: 'K线', value: 'candlestick' },
    { label: '折线', value: 'line' },
  ];

  const adjustOptions = [
    { label: '比例前复权', value: 'forward' },
    { label: '差值前复权', value: 'forward_additive' },
    { label: '不复权', value: 'none' },
  ];
  const visible = ref(false);
  const security = ref();
  const viewMode = ref('minute');
  const adjustType = ref('forward');
  const historyPeriod = ref('day');
  const historyChartType = ref('line');
  const dataList = ref([]);

  const realtimeQuote = ref();
  const minuteBars = ref([]);
  const minutePeriod = ref('1');
  const minuteChartType = ref('line');
  const marketStatus = ref('NO_DATA');

  const intradayFetchedAt = ref();
  const loading = ref(false);
  const intradayLoading = ref(false);
  const syncing = ref(false);
  const intradayRefreshing = ref(false);
  const historyChartRef = ref();

  const minuteChartRef = ref();
  let historyChart;

  let minuteChart;
  let realtimeTimer;
  const pendingRealtimeRequests = new Set();

  const historyRows = computed(() => buildHistoryRows(dataList.value, historyPeriod.value));
  const latestHistory = computed(() => historyRows.value[historyRows.value.length - 1]);
  const historyRange = computed(() => historyRows.value.length
    ? `${historyRows.value[0].tradeDate} 至 ${latestHistory.value.tradeDate}` : '--');
  const historyPeriodLabel = computed(() => ({ day: '日K', week: '周K', month: '月K', '5d': '五日走势' }[historyPeriod.value] || '历史'));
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
  const marketStatusMeta = computed(() => {
    const values = {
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
    };
    return values[marketStatus.value] || values.NO_DATA;
  });


  function show(row) {
    security.value = row;
    viewMode.value = 'minute';
    adjustType.value = 'forward';
    historyPeriod.value = 'day';
    historyChartType.value = 'line';
    dataList.value = [];

    realtimeQuote.value = undefined;
    minuteBars.value = [];
    minutePeriod.value = '1';
    minuteChartType.value = 'line';
    marketStatus.value = 'NO_DATA';

    intradayFetchedAt.value = undefined;
    visible.value = true;
    startRealtimeTimer();
    nextTick(loadAllData);
  }

  function close() {
    visible.value = false;
    stopRealtimeTimer();
  }

  async function loadAllData() {
    await Promise.all([loadHistoricalData(), loadRealtimeData(false)]);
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

  async function loadRealtimeData(forceRefresh = false, notify = false) {
    if (!security.value?.securityId || !['STOCK', 'ETF'].includes(security.value.securityType)) return;
    const requestSecurityId = security.value.securityId;
    const requestPeriod = minutePeriod.value;
    const requestKey = `${requestSecurityId}:${requestPeriod}`;
    if (pendingRealtimeRequests.has(requestKey)) return;

    const showInitialLoading = minuteBars.value.length === 0;
    pendingRealtimeRequests.add(requestKey);
    if (showInitialLoading) intradayLoading.value = true;
    try {
      const result = await quantApi.getRealtimeSnapshot(requestSecurityId, requestPeriod, forceRefresh);
      if (security.value?.securityId !== requestSecurityId || minutePeriod.value !== requestPeriod) return;
      const snapshot = result.data || {};

      const nextBars = snapshot.minuteBars || [];
      const hasSnapshotData = nextBars.length > 0 || snapshot.quote?.lastPrice != null;
      if (hasSnapshotData || (!minuteBars.value.length && realtimeQuote.value?.lastPrice == null)) {
        realtimeQuote.value = snapshot.quote;
        minuteBars.value = nextBars;
        marketStatus.value = snapshot.marketStatus || 'NO_DATA';
        intradayFetchedAt.value = snapshot.fetchedAt;
      }
      await nextTick();

      if (viewMode.value === 'minute') renderMinuteChart();
      if (notify) message.success('实时行情已刷新');
    } catch (error) {
      smartSentry.captureError(error);
    } finally {
      pendingRealtimeRequests.delete(requestKey);
      if (security.value?.securityId === requestSecurityId && minutePeriod.value === requestPeriod) {
        intradayLoading.value = false;
      }
    }
  }
  async function syncData() {
    syncing.value = true;
    try {
      const result = await quantApi.syncKlines({ securityId: security.value.securityId, count: 1500, adjustType: adjustType.value });
      const text = result.msg || '历史日K同步完成';
      if (text.includes('明显滞后') || text.includes('注意')) message.warning(text, 6);
      else message.success(text);
      await loadHistoricalData();
    } catch (error) {
      smartSentry.captureError(error);
    } finally {
      syncing.value = false;
    }
  }

  async function refreshRealtimeData() {
    if (intradayRefreshing.value) return;
    intradayRefreshing.value = true;
    try {
      await loadRealtimeData(false, true);
    } finally {
      intradayRefreshing.value = false;
    }
  }

  async function changeMinutePeriod() {
    await loadRealtimeData(false);
  }

  async function changeHistoryPeriod() {
    if (historyPeriod.value === '5d') historyChartType.value = 'line';
    await nextTick();
    renderHistoryChart();
  }


  async function changeView() {
    await nextTick();
    window.requestAnimationFrame(() => {
      if (viewMode.value === 'history') renderHistoryChart();
      else renderMinuteChart();
    });
  }

  function sortRows(rows) {
    return [...rows].sort((left, right) => `${left.tradeDate}`.localeCompare(`${right.tradeDate}`));
  }

  function renderHistoryChart() {
    if (!historyChartRef.value || !historyRows.value.length) return;
    if (!historyChart || historyChart.getDom() !== historyChartRef.value) {
      historyChart?.dispose();
      historyChart = echarts.init(historyChartRef.value);
    }
    renderHistorySeries(historyChart, historyRows.value);
  }

  function renderMinuteChart() {
    if (!minuteChartRef.value || !minuteBars.value.length) return;
    if (!minuteChart || minuteChart.getDom() !== minuteChartRef.value) {
      minuteChart?.dispose();
      minuteChart = echarts.init(minuteChartRef.value);
    }
    const metricRows = addMinuteLineMetrics(minuteBars.value, realtimeQuote.value?.prevClose);
    const rows = metricRows;
    const labels = formatMinuteAxisLabels(rows);
    const labelInterval = minutePeriod.value === '60' ? 0 : createMinuteLabelInterval(labels);
    const candles = rows.map((item) => [item.openPrice, item.closePrice, item.lowPrice, item.highPrice]);
    const lineMode = minuteChartType.value === 'line';
    const priceName = lineMode ? '价格' : minutePeriod.value + '分钟K';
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
    const legendData = lineMode ? ['价格', '均价', '成交量'] : [priceName, '成交量'];
    const start = minutePeriod.value === '60' || lineMode ? 0 : rows.length > 120 ? Math.max(0, (rows.length - 120) / rows.length * 100) : 0;
    minuteChart.setOption({
      animation: false,
      tooltip: {
        trigger: 'axis',
        axisPointer: { type: 'cross' },
        formatter: (params) => formatMinuteTooltip(params, rows),
      },
      legend: { data: legendData, top: 5 },
      grid: [
        { left: 62, right: 28, top: 48, height: '62%' },
        { left: 62, right: 28, top: '76%', height: '11%' },
      ],
      xAxis: [
        { type: 'category', data: labels, boundaryGap: true, axisLabel: { hideOverlap: minutePeriod.value !== '60', interval: labelInterval, fontSize: minutePeriod.value === '60' ? 11 : 12, color: (value) => value === '11:30/13:00' ? '#d48806' : '#666' } },
        { type: 'category', gridIndex: 1, data: labels, boundaryGap: true, axisLabel: { show: false }, axisTick: { show: false } },
      ],
      yAxis: [
        { scale: true, splitLine: { lineStyle: { color: '#edf0f3' } } },
        { scale: true, gridIndex: 1, splitNumber: 2, axisLabel: { formatter: formatCompact }, splitLine: { show: false } },
      ],
      dataZoom: [
        { type: 'inside', xAxisIndex: [0, 1], start, end: 100 },
        { type: 'slider', xAxisIndex: [0, 1], bottom: 5, height: 18, start, end: 100 },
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
          itemStyle: { color: (params) => Number(rows[params.dataIndex]?.closePrice) >= Number(rows[params.dataIndex]?.openPrice) ? '#e59b9f' : '#78b7a4' },
        },
      ],
    }, true);
    minuteChart.resize();
  }

  function addMinuteLineMetrics(rows, previousCloseValue) {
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

  function formatMinuteAxisLabels(rows) {
    let previousTime = '';
    return rows.map((row, index) => {
      const currentTime = String(row.time || '').slice(11, 16);
      if (minutePeriod.value === '60') return formatSixtyMinuteRange(row, index);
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
    if (start && end && start !== end && start >= '09:30' && end <= '15:00') return `${start}-${end}`;
    return ranges[index] || end || '--';
  }

  function createMinuteLabelInterval(labels) {
    return (index, value) => index === 0 || index === labels.length - 1 || value === '11:30/13:00';
  }
  function renderHistorySeries(chart, rows) {
    const dates = rows.map((item) => item.tradeDate);
    const candles = rows.map((item) => [item.openPrice, item.closePrice, item.lowPrice, item.highPrice]);
    const lineMode = historyChartType.value === 'line' || historyPeriod.value === '5d';
    const priceName = historyPeriodLabel.value + (lineMode ? '收盘线' : '');
    const visibleLimit = { day: 160, week: 120, month: 120, '5d': 5 }[historyPeriod.value] || 160;
    const visibleCount = Math.min(visibleLimit, rows.length);
    const start = rows.length ? Math.max(0, (rows.length - visibleCount) / rows.length * 100) : 0;
    const priceSeries = lineMode
      ? {
        name: priceName,
        type: 'line',
        data: rows.map((item) => item.closePrice),
        showSymbol: rows.length <= 10,
        symbolSize: 7,
        lineStyle: { width: 2, color: '#cf1322' },
        itemStyle: { color: '#cf1322' },
      }
      : {
        name: priceName,
        type: 'candlestick',
        data: candles,
        itemStyle: { color: '#cf1322', color0: '#07885a', borderColor: '#cf1322', borderColor0: '#07885a' },
      };
    const movingAverages = [
      { key: 'ma5', name: 'MA5', color: '#7b61ff' },
      { key: 'ma10', name: 'MA10', color: '#1677ff' },
      { key: 'ma20', name: 'MA20', color: '#d48806' },
      { key: 'ma60', name: 'MA60', color: '#8c8c8c' },
    ];
    chart.setOption({
      animation: false,
      tooltip: { trigger: 'axis', axisPointer: { type: 'cross' }, formatter: (params) => formatKlineTooltip(params, rows) },
      axisPointer: { link: [{ xAxisIndex: 'all' }] },
      legend: { data: [priceName, ...movingAverages.map((item) => item.name), '成交量'], top: 5 },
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
      dataZoom: historyPeriod.value === '5d'
        ? [{ type: 'inside', xAxisIndex: [0, 1], start: 0, end: 100 }]
        : [{ type: 'inside', xAxisIndex: [0, 1], start, end: 100 }, { type: 'slider', xAxisIndex: [0, 1], bottom: 5, height: 18, start, end: 100 }],
      series: [
        priceSeries,
        ...movingAverages.map((item) => ({
          name: item.name,
          type: 'line',
          data: rows.map((row) => row[item.key]),
          showSymbol: false,
          connectNulls: false,
          lineStyle: { width: 1.25, color: item.color },
          itemStyle: { color: item.color },
        })),
        {
          name: '成交量', type: 'bar', xAxisIndex: 1, yAxisIndex: 1, data: rows.map((item) => item.volume),
          itemStyle: { color: (params) => Number(rows[params.dataIndex]?.closePrice) >= Number(rows[params.dataIndex]?.openPrice) ? '#e59b9f' : '#78b7a4' },
        },
      ],
    }, true);
    chart.resize();
  }

  function buildHistoryRows(rows, period) {
    const sorted = sortRows(rows);
    if (period === '5d') return withMovingAverages(sorted.slice(-5));
    if (period === 'day') return withMovingAverages(sorted);
    const groups = new Map();
    sorted.forEach((row) => {
      const key = period === 'week' ? weekKey(row.tradeDate) : String(row.tradeDate || '').slice(0, 7);
      if (!groups.has(key)) groups.set(key, []);
      groups.get(key).push(row);
    });
    const aggregated = [...groups.values()].map((items) => {
      const first = items[0];
      const last = items[items.length - 1];
      return {
        ...last,
        tradeDate: last.tradeDate,
        periodStart: first.tradeDate,
        openPrice: first.openPrice,
        highPrice: Math.max(...items.map((item) => Number(item.highPrice)).filter(Number.isFinite)),
        lowPrice: Math.min(...items.map((item) => Number(item.lowPrice)).filter(Number.isFinite)),
        closePrice: last.closePrice,
        volume: sumValues(items, 'volume'),
        amount: sumValues(items, 'amount'),
      };
    });
    return withMovingAverages(aggregated);
  }

  function weekKey(value) {
    const date = new Date(`${value}T00:00:00Z`);
    const offset = (date.getUTCDay() + 6) % 7;
    date.setUTCDate(date.getUTCDate() - offset);
    return date.toISOString().slice(0, 10);
  }

  function sumValues(rows, key) {
    return rows.reduce((sum, row) => sum + (Number(row[key]) || 0), 0);
  }

  function withMovingAverages(rows) {
    const periods = [5, 10, 20, 60];
    return rows.map((row, index) => {
      const result = { ...row };
      periods.forEach((length) => {
        if (index + 1 < length) result[`ma${length}`] = null;
        else {
          const values = rows.slice(index - length + 1, index + 1).map((item) => Number(item.closePrice));
          result[`ma${length}`] = values.every(Number.isFinite)
            ? values.reduce((sum, value) => sum + value, 0) / length : null;
        }
      });
      return result;
    });
  }
  function formatKlineTooltip(params, rows) {
    const first = Array.isArray(params) ? params[0] : params;
    const row = rows[first?.dataIndex];
    if (!row) return '';
    const periodText = row.periodStart && row.periodStart !== row.tradeDate ? `${row.periodStart} 至 ${row.tradeDate}` : (row.tradeDate || '--');
    return [
      `<div class="kline-tooltip-title"><strong>${periodText}</strong><span class="kline-tooltip-status">${historyPeriodLabel.value}</span></div>`,
      `<div class="kline-tooltip-row"><span>开盘</span><strong>${formatChartPrice(row.openPrice)}</strong></div>`,
      `<div class="kline-tooltip-row"><span>收盘</span><strong>${formatChartPrice(row.closePrice)}</strong></div>`,
      `<div class="kline-tooltip-row"><span>最低</span><strong>${formatChartPrice(row.lowPrice)}</strong></div>`,
      `<div class="kline-tooltip-row"><span>最高</span><strong>${formatChartPrice(row.highPrice)}</strong></div>`,
      `<div class="kline-tooltip-row"><span>成交量</span><strong>${formatVolume(row.volume)}</strong></div>`,
      `<div class="kline-tooltip-row"><span>成交额</span><strong>${formatAmount(row.amount)}</strong></div>`,
      `<div class="kline-tooltip-row"><span>MA5</span><strong>${formatChartPrice(row.ma5)}</strong></div>`,
      `<div class="kline-tooltip-row"><span>MA10</span><strong>${formatChartPrice(row.ma10)}</strong></div>`,
      `<div class="kline-tooltip-row"><span>MA20</span><strong>${formatChartPrice(row.ma20)}</strong></div>`,
      `<div class="kline-tooltip-row"><span>MA60</span><strong>${formatChartPrice(row.ma60)}</strong></div>`,
    ].join('');
  }

  function formatMinuteTooltip(params, rows) {
    const first = Array.isArray(params) ? params[0] : params;
    const row = rows[first?.dataIndex];
    if (!row) return '';

    const title = '<div class="kline-tooltip-title"><strong>' + (row.time?.replace('T', ' ') || '--') +
      '</strong><span class="kline-tooltip-status">' + minutePeriod.value + '分钟' +
      (minuteChartType.value === 'line' ? '折线' : 'K') + '</span></div>';
    if (minuteChartType.value === 'line') {
      return [
        title,
        '<div class="kline-tooltip-row"><span>价格</span><strong>' + formatChartPrice(row.closePrice) + '</strong></div>',
        '<div class="kline-tooltip-row"><span>均价</span><strong>' + formatChartPrice(row.averagePrice) + '</strong></div>',
        '<div class="kline-tooltip-row"><span>涨跌额</span><strong style="color:' + tooltipPriceColor(row.changeAmount) + '">' + formatSigned(row.changeAmount) + '</strong></div>',
        '<div class="kline-tooltip-row"><span>涨跌幅</span><strong style="color:' + tooltipPriceColor(row.changeAmount) + '">' + formatPercent(row.changePct) + '</strong></div>',
        '<div class="kline-tooltip-row"><span>成交量</span><strong>' + formatLots(row.volume) + '</strong></div>',
      ].join('');
    }
    return [
      title,
      '<div class="kline-tooltip-row"><span>开盘</span><strong>' + formatChartPrice(row.openPrice) + '</strong></div>',
      '<div class="kline-tooltip-row"><span>价格</span><strong>' + formatChartPrice(row.closePrice) + '</strong></div>',
      '<div class="kline-tooltip-row"><span>最低</span><strong>' + formatChartPrice(row.lowPrice) + '</strong></div>',
      '<div class="kline-tooltip-row"><span>最高</span><strong>' + formatChartPrice(row.highPrice) + '</strong></div>',
      '<div class="kline-tooltip-row"><span>成交量</span><strong>' + formatVolume(row.volume) + '</strong></div>',
      '<div class="kline-tooltip-row"><span>成交额</span><strong>' + formatAmount(row.amount) + '</strong></div>',
    ].join('');
  }
  function formatChartPrice(value) {
    if (value == null || !Number.isFinite(Number(value))) return '--';
    return Number(value).toFixed(Number(value) < 10 ? 3 : 2);
  }
  function formatSigned(value) { return value == null || !Number.isFinite(Number(value)) ? '--' : `${Number(value) > 0 ? '+' : ''}${Number(value).toFixed(2)}`; }
  function formatRatioPercent(value) { return value == null || !Number.isFinite(Number(value)) ? '--' : `${Number(value) > 0 ? '+' : ''}${(Number(value) * 100).toFixed(2)}%`; }
  function formatPercentPoint(value) { return value == null || !Number.isFinite(Number(value)) ? '--' : `${Number(value).toFixed(2)}%`; }
  function formatNumber(value) { return value == null || !Number.isFinite(Number(value)) ? '--' : Number(value).toFixed(2); }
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
  function formatLots(value) {
    const number = Number(value);
    if (value == null || value === '' || !Number.isFinite(number)) return '--';
    return (number / 100).toLocaleString('zh-CN', { maximumFractionDigits: 2 }) + '手';
  }
  function formatAmount(value) {
    const number = Number(value);
    if (value == null || value === '' || !Number.isFinite(number)) return '--';
    return Math.abs(number) >= 1e8 ? `${(number / 1e8).toFixed(2)}亿元` : `${(number / 1e4).toFixed(2)}万元`;
  }
  function priceClass(value) { return Number(value) > 0 ? 'price-up' : Number(value) < 0 ? 'price-down' : ''; }
  function tooltipPriceColor(value) { return Number(value) > 0 ? '#cf1322' : Number(value) < 0 ? '#07885a' : '#333940'; }
  function isRealtimeWindow() {
    const now = new Date();
    const day = now.getDay();
    const hhmm = now.getHours() * 100 + now.getMinutes();
    return day >= 1 && day <= 5 && ((hhmm >= 930 && hhmm <= 1130) || (hhmm >= 1300 && hhmm <= 1500));
  }

  function startRealtimeTimer() {
    stopRealtimeTimer();
    realtimeTimer = window.setInterval(() => {
      if (!visible.value || document.hidden || viewMode.value === 'history' || !isRealtimeWindow()) return;
      loadRealtimeData(false);
    }, 5000);
  }

  function stopRealtimeTimer() {
    if (realtimeTimer) window.clearInterval(realtimeTimer);
    realtimeTimer = undefined;
  }


  function resizeCharts() { historyChart?.resize(); minuteChart?.resize(); }

  onMounted(() => window.addEventListener('resize', resizeCharts));
  onBeforeUnmount(() => {
    stopRealtimeTimer();
    window.removeEventListener('resize', resizeCharts);
    historyChart?.dispose();

    minuteChart?.dispose();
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
  .minute-headline { display: flex; align-items: center; justify-content: space-between; gap: 16px; min-height: 58px; padding: 10px 14px; border-left: 3px solid #07885a; margin: 14px 0 12px; background: #f6ffed; color: #59656e; font-size: 12px; }
  .minute-headline > div { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; }
  .minute-headline :deep(.ant-tag) { margin-inline-end: 0; }
  .minute-headline strong { color: #172b3a; font-size: 14px; }
  .realtime-quote-panel { display: grid; grid-template-columns: 180px minmax(0, 1fr); overflow: hidden; border: 1px solid #e3e8eb; border-radius: 6px; margin-bottom: 12px; background: #fff; }
  .quote-primary { display: flex; flex-direction: column; justify-content: center; min-height: 132px; padding: 18px 22px; border-right: 1px solid #e9edf0; background: #fafbfc; }
  .quote-primary > span { color: #7a8089; font-size: 12px; }
  .quote-primary > strong { margin-top: 4px; color: #25313c; font-size: 30px; line-height: 1.2; }
  .quote-primary > small { margin-top: 5px; color: #69737d; font-size: 12px; }
  .quote-metrics { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); }
  .quote-metrics > div { display: flex; align-items: center; justify-content: space-between; gap: 8px; min-width: 0; min-height: 44px; padding: 8px 14px; border-right: 1px solid #edf0f3; border-bottom: 1px solid #edf0f3; }
  .quote-metrics > div:nth-child(3n) { border-right: 0; }
  .quote-metrics > div:nth-last-child(-n + 3) { border-bottom: 0; }
  .quote-metrics span { color: #7a8089; font-size: 12px; white-space: nowrap; }
  .quote-metrics strong { overflow: hidden; color: #25313c; font-size: 14px; text-overflow: ellipsis; white-space: nowrap; }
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
  .minute-chart { height: 540px; }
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
    .realtime-quote-panel { grid-template-columns: 1fr; }
    .quote-primary { min-height: auto; border-right: 0; border-bottom: 1px solid #e9edf0; }
    .intraday-summary { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .intraday-summary > div { border-bottom: 1px solid #edf0f3; }
    .intraday-summary > div:nth-child(2n) { border-right: 0; }
    .intraday-summary > div:nth-last-child(-n + 2) { border-bottom: 0; }
    .kline-chart { height: 470px; }
  }
</style>
