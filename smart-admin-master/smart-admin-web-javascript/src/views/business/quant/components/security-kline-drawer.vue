<template>
  <a-drawer :open="visible" :width="920" :title="`${security?.securityName || ''} ${security?.symbol || ''}`" @close="close">
    <div class="kline-toolbar">
      <a-radio-group v-model:value="adjustType" button-style="solid" @change="loadData">
        <a-radio-button value="forward">比例前复权</a-radio-button>
        <a-radio-button value="forward_additive">差值前复权</a-radio-button>
        <a-radio-button value="none">不复权</a-radio-button>
      </a-radio-group>
      <a-space wrap>
        <a-tag v-if="intradayOverlayActive" color="orange">{{ intradayDailyK.tradeDate }} 盘中未收盘</a-tag>
        <a-button v-if="security?.securityType === 'STOCK'" :loading="intradayRefreshing" @click="refreshIntradayDailyK">
          <template #icon><SyncOutlined /></template>
          刷新盘中日K
        </a-button>
        <a-button type="primary" :loading="syncing" @click="syncData">
          <template #icon><CloudDownloadOutlined /></template>
          同步历史日K
        </a-button>
      </a-space>
    </div>
    <a-alert v-if="intradayDailyK && adjustType === 'forward_additive'" class="kline-alert" type="info" show-icon message="差值前复权不叠加盘中未收盘K线" />
    <a-alert v-if="!loading && dataList.length < 60" type="warning" show-icon message="K线不足60根，请先同步日K数据" />
    <a-spin :spinning="loading">
      <div ref="chartRef" class="kline-chart"></div>
    </a-spin>
  </a-drawer>
</template>

<script setup>
  import { computed, nextTick, onBeforeUnmount, ref } from 'vue';
  import { message } from 'ant-design-vue';
  import { CloudDownloadOutlined, SyncOutlined } from '@ant-design/icons-vue';
  import * as echarts from 'echarts';
  import { quantApi } from '/@/api/business/quant/quant-api';
  import { smartSentry } from '/@/lib/smart-sentry';

  const visible = ref(false);
  const security = ref();
  const adjustType = ref('forward');
  const dataList = ref([]);
  const loading = ref(false);
  const syncing = ref(false);
  const intradayRefreshing = ref(false);
  const intradayDailyK = ref();
  const chartRef = ref();
  let chart;

  const displayList = computed(() => overlayIntradayK(dataList.value, intradayDailyK.value, adjustType.value));
  const intradayOverlayActive = computed(() => displayList.value.length > 0 && intradayDailyK.value
    && displayList.value[displayList.value.length - 1].tradeDate === intradayDailyK.value.tradeDate
    && ['forward', 'none'].includes(adjustType.value));

  function show(row) {
    security.value = row;
    visible.value = true;
    nextTick(loadData);
  }

  function close() {
    visible.value = false;
  }

  async function syncData() {
    syncing.value = true;
    try {
      const result = await quantApi.syncKlines({ securityId: security.value.securityId, count: 1500, adjustType: adjustType.value });
      message.success(result.msg);
      await loadData();
    } catch (error) {
      smartSentry.captureError(error);
    } finally {
      syncing.value = false;
    }
  }

  async function loadData() {
    if (!security.value?.securityId) return;
    loading.value = true;
    try {
      const result = await quantApi.getKlines({ securityId: security.value.securityId, count: 500, adjustType: adjustType.value });
      dataList.value = result.data || [];
      await loadCachedIntradayDailyK();
      nextTick(renderChart);
    } catch (error) {
      smartSentry.captureError(error);
    } finally {
      loading.value = false;
    }
  }

  async function loadCachedIntradayDailyK() {
    intradayDailyK.value = undefined;
    if (security.value?.securityType !== 'STOCK') return;
    try {
      intradayDailyK.value = (await quantApi.getZhituStockData(security.value.securityId)).data?.intradayDailyK;
    } catch (error) {
      smartSentry.captureError(error);
    }
  }

  async function refreshIntradayDailyK() {
    intradayRefreshing.value = true;
    try {
      const result = await quantApi.refreshZhituIntradayDailyK(security.value.securityId);
      intradayDailyK.value = result.data?.intradayDailyK;
      message.success('盘中日K已刷新，本次使用1次知兔额度');
      nextTick(renderChart);
    } catch (error) {
      smartSentry.captureError(error);
    } finally {
      intradayRefreshing.value = false;
    }
  }

  function overlayIntradayK(history, intraday, type) {
    const rows = (history || []).map((item) => ({ ...item }));
    if (!intraday?.tradeDate || !intraday?.openPrice || !intraday?.highPrice || !intraday?.lowPrice
      || !intraday?.closePrice || !['forward', 'none'].includes(type)) return rows;
    const last = rows[rows.length - 1];
    if (last?.tradeDate && intraday.tradeDate < last.tradeDate) return rows;
    const current = { ...intraday, intraday: true };
    if (last?.tradeDate === intraday.tradeDate) rows[rows.length - 1] = { ...last, ...current };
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

  function renderChart() {
    if (!chartRef.value) return;
    chart ||= echarts.init(chartRef.value);
    const rows = displayList.value;
    const dates = rows.map((item) => item.tradeDate);
    const candles = rows.map((item) => [item.openPrice, item.closePrice, item.lowPrice, item.highPrice]);
    chart.setOption({
      animation: false,
      tooltip: { trigger: 'axis', axisPointer: { type: 'cross' } },
      legend: { data: ['日K', 'MA26', 'MA60'] },
      grid: { left: 58, right: 28, top: 48, bottom: 70 },
      xAxis: { type: 'category', data: dates, boundaryGap: true, axisLine: { lineStyle: { color: '#c8cbd0' } } },
      yAxis: { scale: true, splitLine: { lineStyle: { color: '#edf0f3' } } },
      dataZoom: [{ type: 'inside', start: 55, end: 100 }, { type: 'slider', bottom: 18, start: 55, end: 100 }],
      series: [
        { name: '日K', type: 'candlestick', data: candles, itemStyle: { color: '#d4380d', color0: '#07885a', borderColor: '#d4380d', borderColor0: '#07885a' } },
        { name: 'MA26', type: 'line', data: rows.map((item) => item.ma26), showSymbol: false, smooth: false, lineStyle: { width: 1.5, color: '#1677ff' } },
        { name: 'MA60', type: 'line', data: rows.map((item) => item.ma60), showSymbol: false, smooth: false, lineStyle: { width: 1.5, color: '#d48806' } },
      ],
    });
    chart.resize();
  }

  onBeforeUnmount(() => chart?.dispose());
  defineExpose({ show });
</script>

<style scoped lang="less">
  .kline-toolbar { display: flex; justify-content: space-between; margin-bottom: 16px; }
  .kline-alert { margin-bottom: 12px; }
  .kline-chart { width: 100%; height: 560px; }
</style>
