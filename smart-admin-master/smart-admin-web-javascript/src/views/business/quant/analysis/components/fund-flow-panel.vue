<template>
  <section class="fund-flow-section">
    <div class="flow-header">
      <div class="flow-title">
        <SwapOutlined />
        <div><h2>主力资金流向</h2><span>{{ flow.dataSource ? '公开资金流向' : '公开板块资金流向' }}</span></div>
      </div>
      <div class="flow-actions">
        <a-segmented v-model:value="sectorType" :options="typeOptions" @change="loadFlow" />
        <a-tooltip title="刷新资金流向"><a-button :loading="loading" @click="loadFlow"><ReloadOutlined /></a-button></a-tooltip>
      </div>
    </div>

    <a-alert v-if="errorMessage" class="flow-error" type="error" show-icon :message="errorMessage">
      <template #action><a-button size="small" @click="loadFlow">重新加载</a-button></template>
    </a-alert>
    <div class="flow-summary">
      <div><span>行业主力净额</span><strong :class="flowClass(flow.industryMainNetInflow)">{{ formatAmount(flow.industryMainNetInflow) }}</strong></div>
      <div><span>净流入板块</span><strong class="flow-in">{{ flow.inflowSectorCount ?? '--' }}</strong></div>
      <div><span>净流出板块</span><strong class="flow-out">{{ flow.outflowSectorCount ?? '--' }}</strong></div>
      <div><span>更新时间</span><strong class="time-value">{{ flow.dataTime || '--' }}</strong></div>
    </div>

    <a-alert class="flow-note" type="info" show-icon :message="flow.dataNote" />

    <div class="flow-grid">
      <div class="flow-table-panel">
        <div class="table-title"><ArrowUpOutlined /><strong>主力净流入前列</strong><span>资金正在流入</span></div>
        <a-table size="small" row-key="sectorCode" :loading="loading" :columns="columns" :data-source="flow.inflowSectors" :pagination="false" :scroll="{ x: 820, y: 390 }">
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'sectorName'"><div class="sector-cell"><button type="button" title="查看该板块分析" @click="selectSector(record)">{{ record.sectorName }}</button><a-tag>{{ sectorTypeLabel(record.sectorType) }}</a-tag></div></template>
            <template v-else-if="column.dataIndex === 'changePct'"><span :class="flowClass(record.changePct)">{{ formatPercent(record.changePct) }}</span></template>
            <template v-else-if="column.dataIndex === 'mainNetInflow'"><span class="flow-in">{{ formatAmount(record.mainNetInflow) }}</span></template>
            <template v-else-if="column.dataIndex === 'mainNetInflowPct'">{{ formatPercent(record.mainNetInflowPct) }}</template>
            <template v-else-if="['superLargeNetInflow', 'largeNetInflow', 'mediumNetInflow', 'smallNetInflow'].includes(column.dataIndex)"><span :class="flowClass(record[column.dataIndex])">{{ formatAmount(record[column.dataIndex]) }}</span></template>
          </template>
        </a-table>
      </div>

      <div class="flow-table-panel">
        <div class="table-title out-title"><ArrowDownOutlined /><strong>主力净流出前列</strong><span>资金正在流出</span></div>
        <a-table size="small" row-key="sectorCode" :loading="loading" :columns="columns" :data-source="flow.outflowSectors" :pagination="false" :scroll="{ x: 820, y: 390 }">
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'sectorName'"><div class="sector-cell"><button type="button" title="查看该板块分析" @click="selectSector(record)">{{ record.sectorName }}</button><a-tag>{{ sectorTypeLabel(record.sectorType) }}</a-tag></div></template>
            <template v-else-if="column.dataIndex === 'changePct'"><span :class="flowClass(record.changePct)">{{ formatPercent(record.changePct) }}</span></template>
            <template v-else-if="column.dataIndex === 'mainNetInflow'"><span class="flow-out">{{ formatAmount(record.mainNetInflow) }}</span></template>
            <template v-else-if="column.dataIndex === 'mainNetInflowPct'">{{ formatPercent(record.mainNetInflowPct) }}</template>
            <template v-else-if="['superLargeNetInflow', 'largeNetInflow', 'mediumNetInflow', 'smallNetInflow'].includes(column.dataIndex)"><span :class="flowClass(record[column.dataIndex])">{{ formatAmount(record[column.dataIndex]) }}</span></template>
          </template>
        </a-table>
      </div>
    </div>
  </section>
</template>

<script setup>
  import { onActivated, onMounted, reactive, ref } from 'vue';
  import { ArrowDownOutlined, ArrowUpOutlined, ReloadOutlined, SwapOutlined } from '@ant-design/icons-vue';
  import { quantFundFlowApi } from '/@/api/business/quant/quant-fund-flow-api';
  import { smartSentry } from '/@/lib/smart-sentry';

  const emit = defineEmits(['select-sector']);

  const loading = ref(false);
  const errorMessage = ref('');
  const sectorType = ref('ALL');
  const typeOptions = [{ label: '全部', value: 'ALL' }, { label: '行业', value: 'INDUSTRY' }, { label: '概念', value: 'CONCEPT' }];
  const flow = reactive({ dataTime: '', dataSource: '', dataNote: '', industryMainNetInflow: undefined, inflowSectorCount: 0, outflowSectorCount: 0, inflowSectors: [], outflowSectors: [] });
  const columns = [
    { title: '#', dataIndex: 'rank', width: 48, fixed: 'left' },
    { title: '板块', dataIndex: 'sectorName', width: 160, fixed: 'left' },
    { title: '涨跌幅', dataIndex: 'changePct', width: 86, align: 'right' },
    { title: '主力净额', dataIndex: 'mainNetInflow', width: 110, align: 'right' },
    { title: '主力占比', dataIndex: 'mainNetInflowPct', width: 92, align: 'right' },
    { title: '超大单', dataIndex: 'superLargeNetInflow', width: 105, align: 'right' },
    { title: '大单', dataIndex: 'largeNetInflow', width: 105, align: 'right' },
    { title: '中单', dataIndex: 'mediumNetInflow', width: 105, align: 'right' },
    { title: '小单', dataIndex: 'smallNetInflow', width: 105, align: 'right' },
  ];
  let requestVersion = 0;
  let lastLoadAt = 0;

  async function loadFlow() {
    const currentRequestVersion = ++requestVersion;
    loading.value = true;
    try {
      const response = await quantFundFlowApi.getOverview(sectorType.value, 10);
      if (currentRequestVersion !== requestVersion) return;
      Object.assign(flow, response.data || {});
      errorMessage.value = '';
      lastLoadAt = Date.now();
    }
    catch (error) {
      if (currentRequestVersion !== requestVersion) return;
      errorMessage.value = '资金流向加载失败，当前仍保留上一次可用结果。';
      smartSentry.captureError(error);
    }
    finally {
      if (currentRequestVersion === requestVersion) loading.value = false;
    }
  }
  function formatPercent(value) { return value == null || !Number.isFinite(Number(value)) ? '--' : `${Number(value) > 0 ? '+' : ''}${Number(value).toFixed(2)}%`; }
  function formatAmount(value) {
    if (value == null || !Number.isFinite(Number(value))) return '--';
    const number = Number(value); const sign = number < 0 ? '-' : number > 0 ? '+' : ''; const absolute = Math.abs(number);
    return absolute >= 1e8 ? `${sign}${(absolute / 1e8).toFixed(2)}亿` : `${sign}${(absolute / 1e4).toFixed(2)}万`;
  }
  function flowClass(value) { return Number(value) > 0 ? 'flow-in' : Number(value) < 0 ? 'flow-out' : ''; }
  function sectorTypeLabel(value) { return `${value || ''}`.toUpperCase().includes('CONCEPT') || value === '概念' ? '概念' : '行业'; }
  function selectSector(record) { emit('select-sector', record); }
  onMounted(loadFlow);
  onActivated(() => {
    if (loading.value) return;
    if (lastLoadAt && Date.now() - lastLoadAt < 60 * 1000) return;
    loadFlow();
  });
</script>

<style scoped lang="less">
  .fund-flow-section { min-width: 0; border: 1px solid #e4eaf1; border-radius: 8px; margin: 4px 0 22px; padding: 14px; background: #fff; box-shadow: 0 8px 22px rgba(21, 35, 52, 0.05); }
  .flow-header { display: flex; align-items: center; justify-content: space-between; gap: 16px; min-height: 46px; border-bottom: 1px solid #eef2f6; margin-bottom: 12px; }
  .flow-title, .flow-title > div, .flow-actions { display: flex; align-items: center; gap: 8px; }
  .flow-title { color: #0f766e; }
  .flow-title > div { align-items: baseline; }
  .flow-title h2 { margin: 0; color: #172b3a; font-size: 16px; letter-spacing: 0; }
  .flow-title span { color: #87919b; font-size: 12px; }
  .flow-summary { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); overflow: hidden; border: 1px solid #e4eaf1; border-radius: 8px; background: linear-gradient(180deg, #fff, #fbfcfe); }
  .flow-summary > div { min-height: 72px; padding: 12px 16px; border-right: 1px solid #edf0f3; display: flex; flex-direction: column; justify-content: center; }
  .flow-summary > div:last-child { border-right: 0; }
  .flow-summary span { color: #7a8089; font-size: 12px; }
  .flow-summary strong { margin-top: 4px; font-size: 18px; }
  .flow-summary .time-value { color: #414851; font-size: 13px; }
  .flow-note, .flow-error { margin: 10px 0; }
  .flow-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 18px; }
  .flow-table-panel { min-width: 0; border: 1px solid #e4eaf1; border-radius: 8px; padding: 12px; background: #fbfcfe; }
  .table-title { display: flex; align-items: center; gap: 7px; min-height: 36px; border-bottom: 1px solid #eef2f6; margin-bottom: 8px; color: #cf1322; }
  .table-title span { margin-left: auto; color: #8b939c; font-size: 12px; }
  .out-title { color: #07885a; }
  .sector-cell { display: flex; align-items: center; justify-content: space-between; gap: 6px; }
  .sector-cell button { min-width: 0; overflow: hidden; border: 0; padding: 0; background: transparent; color: #172b3a; font: inherit; font-weight: 600; text-align: left; text-overflow: ellipsis; white-space: nowrap; cursor: pointer; }
  .sector-cell button:hover { color: #0f766e; text-decoration: underline; text-underline-offset: 3px; }
  :deep(.ant-table-thead > tr > th) { background: #f6f8fb; color: #526070; font-weight: 600; }
  :deep(.ant-table-tbody > tr:hover > td) { background: #f4f9f8; }
  .flow-in { color: #cf1322; font-weight: 600; }
  .flow-out { color: #07885a; font-weight: 600; }
  @media (max-width: 1100px) { .flow-grid { grid-template-columns: 1fr; } }
  @media (max-width: 700px) {
    .flow-header { align-items: flex-start; flex-direction: column; padding-bottom: 8px; }
    .flow-actions { width: 100%; flex-wrap: wrap; }
    .flow-summary { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .flow-summary > div:nth-child(2) { border-right: 0; }
  }
</style>

