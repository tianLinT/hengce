<template>
  <a-drawer :open="visible" :width="920" :title="`${security?.securityName || ''} ${security?.symbol || ''}`" @close="close">
    <div class="kline-toolbar">
      <a-radio-group v-model:value="adjustType" button-style="solid" @change="loadData">
        <a-radio-button value="forward">比例前复权</a-radio-button>
        <a-radio-button value="forward_additive">差值前复权</a-radio-button>
        <a-radio-button value="none">不复权</a-radio-button>
      </a-radio-group>
      <a-button type="primary" :loading="syncing" @click="syncData">
        <template #icon><CloudDownloadOutlined /></template>
        同步日K
      </a-button>
    </div>
    <a-alert v-if="!loading && dataList.length < 60" type="warning" show-icon message="K线不足60根，请先同步日K数据" />
    <a-spin :spinning="loading">
      <div ref="chartRef" class="kline-chart"></div>
    </a-spin>
  </a-drawer>
</template>

<script setup>
  import { nextTick, onBeforeUnmount, ref } from 'vue';
  import { message } from 'ant-design-vue';
  import { CloudDownloadOutlined } from '@ant-design/icons-vue';
  import * as echarts from 'echarts';
  import { quantApi } from '/@/api/business/quant/quant-api';
  import { smartSentry } from '/@/lib/smart-sentry';

  const visible = ref(false);
  const security = ref();
  const adjustType = ref('forward');
  const dataList = ref([]);
  const loading = ref(false);
  const syncing = ref(false);
  const chartRef = ref();
  let chart;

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
      const result = await quantApi.syncKlines({ securityId: security.value.securityId, count: 500, adjustType: adjustType.value });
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
      nextTick(renderChart);
    } catch (error) {
      smartSentry.captureError(error);
    } finally {
      loading.value = false;
    }
  }

  function renderChart() {
    if (!chartRef.value) return;
    chart ||= echarts.init(chartRef.value);
    const dates = dataList.value.map((item) => item.tradeDate);
    const candles = dataList.value.map((item) => [item.openPrice, item.closePrice, item.lowPrice, item.highPrice]);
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
        { name: 'MA26', type: 'line', data: dataList.value.map((item) => item.ma26), showSymbol: false, smooth: false, lineStyle: { width: 1.5, color: '#1677ff' } },
        { name: 'MA60', type: 'line', data: dataList.value.map((item) => item.ma60), showSymbol: false, smooth: false, lineStyle: { width: 1.5, color: '#d48806' } },
      ],
    });
    chart.resize();
  }

  onBeforeUnmount(() => chart?.dispose());
  defineExpose({ show });
</script>

<style scoped lang="less">
  .kline-toolbar { display: flex; justify-content: space-between; margin-bottom: 16px; }
  .kline-chart { width: 100%; height: 560px; }
</style>
