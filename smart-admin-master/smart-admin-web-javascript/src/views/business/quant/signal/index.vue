<template>
  <a-form class="smart-query-form">
    <a-row class="smart-query-form-row">
      <a-form-item label="交易日" class="smart-query-form-item"><a-date-picker v-model:value="tradeDate" value-format="YYYY-MM-DD" /></a-form-item>
      <a-form-item label="阶段" class="smart-query-form-item"><a-select v-model:value="queryForm.signalStage" allow-clear style="width: 130px" :options="stageOptions" /></a-form-item>
      <a-form-item label="信号" class="smart-query-form-item"><a-select v-model:value="queryForm.signalType" allow-clear style="width: 140px" :options="SIGNAL_ACTION_OPTIONS" /></a-form-item>
      <a-form-item class="smart-query-form-item"><a-button type="primary" @click="search"><SearchOutlined />查询</a-button><a-button class="ml8" @click="reset"><ReloadOutlined />重置</a-button></a-form-item>
    </a-row>
  </a-form>
  <a-alert v-if="loadError" class="load-error" type="warning" show-icon closable :message="loadError" @close="loadError = ''">
    <template #action><a-button size="small" @click="loadData">重新加载</a-button></template>
  </a-alert>
  <a-card size="small" :bordered="false">
    <a-table size="small" bordered row-key="signalId" :loading="loading" :columns="columns" :data-source="tableData" :pagination="false" :scroll="{ x: 1280 }">
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'security'"><div class="security-cell"><strong>{{ record.securityName }}</strong><span>{{ record.symbol }}</span></div></template>
        <template v-else-if="column.dataIndex === 'signalStage'"><a-tag :color="record.signalStage === 'CLOSE' ? 'green' : 'blue'">{{ SIGNAL_STAGE_MAP[record.signalStage] || record.signalStage }}</a-tag></template>
        <template v-else-if="column.dataIndex === 'signalType'"><a-tag :color="signalColor(record.signalType)">{{ SIGNAL_ACTION_MAP[record.signalType] || record.signalType }}</a-tag></template>
        <template v-else-if="column.dataIndex === 'triggerPrice'">{{ formatPrice(record.triggerPrice) }}</template>
      </template>
      <template #emptyText><a-empty description="暂无策略信号，请先在策略中心执行策略" /></template>
    </a-table>
    <div class="smart-query-table-page"><a-pagination v-model:current="queryForm.pageNum" v-model:pageSize="queryForm.pageSize" :total="total" show-size-changer @change="loadData" /></div>
  </a-card>
</template>

<script setup>
  import { onActivated, onBeforeUnmount, onDeactivated, onMounted, reactive, ref, watch } from 'vue';
  import { ReloadOutlined, SearchOutlined } from '@ant-design/icons-vue';
  import { quantApi } from '/@/api/business/quant/quant-api';
  import { SIGNAL_ACTION_MAP, SIGNAL_ACTION_OPTIONS, SIGNAL_STAGE_MAP } from '/@/constants/business/quant/quant-const';
  import { smartSentry } from '/@/lib/smart-sentry';

  const tradeDate = ref();
  const queryForm = reactive({ tradeDate: undefined, signalStage: undefined, signalType: undefined, pageNum: 1, pageSize: 20 });
  const tableData = ref([]);
  const total = ref(0);
  const loading = ref(false);
  const loadError = ref('');
  let pageActive = false;
  let loadRequestVersion = 0;
  const stageOptions = [{ label: '盘中预警', value: 'INTRADAY' }, { label: '收盘确认', value: 'CLOSE' }];
  const columns = [
    { title: '交易日', dataIndex: 'tradeDate', width: 110 },
    { title: '标的', dataIndex: 'security', width: 160 },
    { title: '策略', dataIndex: 'strategyName', width: 180 },
    { title: '阶段', dataIndex: 'signalStage', width: 100 },
    { title: '信号', dataIndex: 'signalType', width: 110 },
    { title: '触发价格', dataIndex: 'triggerPrice', width: 100, align: 'right' },
    { title: '短均线', dataIndex: 'ma26', width: 100, align: 'right' },
    { title: '长均线', dataIndex: 'ma60', width: 100, align: 'right' },
    { title: '触发说明', dataIndex: 'signalMessage' },
    { title: '生成时间', dataIndex: 'createTime', width: 170 },
  ];
  watch(tradeDate, (value) => { queryForm.tradeDate = value; });
  async function loadData() {
    const requestVersion = ++loadRequestVersion;
    loading.value = true;
    loadError.value = '';
    try {
      const result = await quantApi.querySignals(queryForm);
      if (requestVersion !== loadRequestVersion) return;
      tableData.value = result.data.list;
      total.value = result.data.total;
    } catch (error) {
      if (requestVersion !== loadRequestVersion) return;
      loadError.value = '信号记录加载失败，已保留当前数据。';
      smartSentry.captureError(error);
    } finally {
      if (requestVersion === loadRequestVersion) loading.value = false;
    }
  }
  function search() { queryForm.pageNum = 1; loadData(); }
  function reset() { tradeDate.value = undefined; Object.assign(queryForm, { tradeDate: undefined, signalStage: undefined, signalType: undefined, pageNum: 1 }); loadData(); }
  function formatPrice(value) { return value == null ? '--' : Number(value).toFixed(Number(value) < 10 ? 3 : 2); }
  function signalColor(type) { return ['RISK', 'CLEAR'].includes(type) ? 'red' : type === 'REDUCE' ? 'orange' : ['TREND_UP', 'BUY_WATCH'].includes(type) ? 'green' : 'default'; }
  function deactivatePage() { pageActive = false; loadRequestVersion += 1; loading.value = false; }
  onMounted(() => { pageActive = true; loadData(); });
  onActivated(() => { if (!pageActive) { pageActive = true; loadData(); } });
  onDeactivated(deactivatePage);
  onBeforeUnmount(deactivatePage);
</script>

<style scoped lang="less">
  .ml8 { margin-left: 8px; }
  .load-error { margin-bottom: 12px; }
  .security-cell { display: flex; flex-direction: column; line-height: 1.45; }
  .security-cell span { color: #7a8089; font-size: 12px; }
</style>
