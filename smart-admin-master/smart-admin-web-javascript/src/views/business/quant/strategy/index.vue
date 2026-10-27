<template>
  <a-form class="smart-query-form">
    <a-row class="smart-query-form-row">
      <a-form-item label="策略名称" class="smart-query-form-item"><a-input v-model:value="queryForm.searchWord" allow-clear style="width: 220px" /></a-form-item>
      <a-form-item label="状态" class="smart-query-form-item">
        <a-select v-model:value="queryForm.enabledFlag" allow-clear style="width: 120px" :options="[{ label: '已启用', value: true }, { label: '已停用', value: false }]" />
      </a-form-item>
      <a-form-item class="smart-query-form-item"><a-button type="primary" @click="search"><SearchOutlined />查询</a-button></a-form-item>
    </a-row>
  </a-form>

  <a-alert v-if="loadError" class="load-error" type="warning" show-icon closable :message="loadError" @close="loadError = ''">
    <template #action><a-button size="small" @click="loadData">重新加载</a-button></template>
  </a-alert>

  <a-card size="small" :bordered="false">
    <div class="strategy-toolbar">
      <a-button type="primary" v-privilege="'quant:strategy:update'" @click="openModal()"><PlusOutlined />新建均线策略</a-button>
    </div>
    <a-table size="small" bordered row-key="strategyId" :loading="loading" :columns="columns" :data-source="tableData" :pagination="false">
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'periods'"><a-tag color="blue">MA{{ record.shortPeriod }}</a-tag><a-tag color="orange">MA{{ record.longPeriod }}</a-tag></template>
        <template v-else-if="column.dataIndex === 'actions'">
          <div class="action-summary"><span>短线下破：<a-tag :color="actionColor(record.belowShortAction)">{{ actionLabel(record.belowShortAction) }}</a-tag></span><span>长线下破：<a-tag :color="actionColor(record.belowLongAction)">{{ actionLabel(record.belowLongAction) }}</a-tag></span><span>双线上方：<a-tag :color="actionColor(record.aboveBothAction)">{{ actionLabel(record.aboveBothAction) }}</a-tag></span></div>
        </template>
        <template v-else-if="column.dataIndex === 'enabledFlag'"><a-badge :status="record.enabledFlag ? 'success' : 'default'" :text="record.enabledFlag ? '已启用' : '已停用'" /></template>
        <template v-else-if="column.dataIndex === 'action'">
          <a-button type="link" size="small" @click="openModal(record)">编辑</a-button>
          <a-button type="link" size="small" :loading="executingId === record.strategyId" @click="execute(record)">执行</a-button>
          <a-button type="link" danger size="small" @click="remove(record)">删除</a-button>
        </template>
      </template>
    </a-table>
    <div class="smart-query-table-page"><a-pagination v-model:current="queryForm.pageNum" v-model:pageSize="queryForm.pageSize" :total="total" show-size-changer @change="loadData" /></div>
  </a-card>

  <a-drawer :open="modalVisible" :width="620" :title="form.strategyId ? '编辑策略' : '新建均线策略'" @close="modalVisible = false">
    <a-alert type="info" show-icon message="盘中价格用于预警，收盘正式信号将在同步正式日K后确认" class="mb16" />
    <a-form :model="form" :label-col="{ span: 7 }">
      <a-form-item label="策略名称" required><a-input v-model:value="form.strategyName" maxlength="100" /></a-form-item>
      <a-form-item label="应用自选分组" required><a-select v-model:value="form.groupId" :options="groupOptions" /></a-form-item>
      <a-form-item label="均线周期">
        <a-space><a-input-number v-model:value="form.shortPeriod" :min="2" :max="250" addon-before="短线" /><a-input-number v-model:value="form.longPeriod" :min="3" :max="500" addon-before="长线" /></a-space>
      </a-form-item>
      <a-divider orientation="left">触发动作</a-divider>
      <a-form-item :label="`跌破MA${form.shortPeriod}`"><a-select v-model:value="form.belowShortAction" :options="SIGNAL_ACTION_OPTIONS" /></a-form-item>
      <a-form-item :label="`跌破MA${form.longPeriod}`"><a-select v-model:value="form.belowLongAction" :options="SIGNAL_ACTION_OPTIONS" /></a-form-item>
      <a-form-item label="价格位于双线上方"><a-select v-model:value="form.aboveBothAction" :options="SIGNAL_ACTION_OPTIONS" /></a-form-item>
      <a-form-item label="启用策略"><a-switch v-model:checked="form.enabledFlag" /></a-form-item>
      <a-form-item label="备注"><a-textarea v-model:value="form.remark" :rows="3" maxlength="500" /></a-form-item>
    </a-form>
    <div class="drawer-footer"><a-button @click="modalVisible = false">取消</a-button><a-button type="primary" :loading="saving" @click="save">保存策略</a-button></div>
  </a-drawer>
</template>

<script setup>
  import { computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, reactive, ref } from 'vue';
  import { message, Modal } from 'ant-design-vue';
  import { PlusOutlined, SearchOutlined } from '@ant-design/icons-vue';
  import { quantApi } from '/@/api/business/quant/quant-api';
  import { SIGNAL_ACTION_OPTIONS, quantActionColor, quantActionLabel } from '/@/constants/business/quant/quant-const';
  import { smartSentry } from '/@/lib/smart-sentry';

  const queryForm = reactive({ searchWord: '', enabledFlag: undefined, pageNum: 1, pageSize: 20 });
  const tableData = ref([]);
  const total = ref(0);
  const loading = ref(false);
  const loadError = ref('');
  const groups = ref([]);
  const modalVisible = ref(false);
  const saving = ref(false);
  const executingId = ref();
  let pageActive = false;
  let loadRequestVersion = 0;
  const defaultForm = { strategyId: undefined, strategyName: 'MA26/MA60趋势策略', groupId: undefined, shortPeriod: 26, longPeriod: 60, belowShortAction: 'REDUCE', belowLongAction: 'RISK', aboveBothAction: 'TREND_UP', enabledFlag: true, remark: '' };
  const form = reactive({ ...defaultForm });
  const groupOptions = computed(() => groups.value.map((item) => ({ label: `${item.groupName} (${item.itemCount})`, value: item.groupId })));
  const columns = [
    { title: '策略名称', dataIndex: 'strategyName', width: 190 },
    { title: '应用分组', dataIndex: 'groupName', width: 150 },
    { title: '均线参数', dataIndex: 'periods', width: 150 },
    { title: '规则动作', dataIndex: 'actions' },
    { title: '版本', dataIndex: 'version', width: 70, align: 'center' },
    { title: '状态', dataIndex: 'enabledFlag', width: 90 },
    { title: '更新时间', dataIndex: 'updateTime', width: 170 },
    { title: '操作', dataIndex: 'action', fixed: 'right', width: 170 },
  ];

  async function loadData() {
    const requestVersion = ++loadRequestVersion;
    loading.value = true;
    loadError.value = '';
    try {
      const result = await quantApi.queryStrategies(queryForm);
      if (requestVersion !== loadRequestVersion) return;
      tableData.value = result.data.list;
      total.value = result.data.total;
    } catch (error) {
      if (requestVersion !== loadRequestVersion) return;
      loadError.value = '策略列表加载失败，已保留当前数据。';
      smartSentry.captureError(error);
    } finally {
      if (requestVersion === loadRequestVersion) loading.value = false;
    }
  }
  function search() { queryForm.pageNum = 1; loadData(); }
  function actionLabel(value) { return quantActionLabel(value); }
  function actionColor(value) { return quantActionColor(value); }

  async function openModal(record) {
    if (!groups.value.length) { const result = await quantApi.listWatchlistGroups(); groups.value = result.data; }
    Object.assign(form, record ? { ...defaultForm, ...record } : { ...defaultForm, groupId: groups.value[0]?.groupId });
    modalVisible.value = true;
  }
  async function save() {
    if (!form.strategyName?.trim() || !form.groupId) return message.warning('请填写策略名称并选择自选分组');
    if (form.shortPeriod >= form.longPeriod) return message.warning('短均线周期必须小于长均线周期');
    saving.value = true;
    try { await quantApi.saveStrategy(form); message.success('策略已保存'); modalVisible.value = false; await loadData(); }
    catch (error) { smartSentry.captureError(error); }
    finally { saving.value = false; }
  }
  async function execute(record) {
    executingId.value = record.strategyId;
    try { const result = await quantApi.executeStrategy({ strategyId: record.strategyId, signalStage: 'INTRADAY' }); message.success(result.msg); }
    catch (error) { smartSentry.captureError(error); }
    finally { executingId.value = undefined; }
  }
  function remove(record) {
    Modal.confirm({ title: '删除策略', content: `确认删除“${record.strategyName}”吗？历史信号将保留。`, okType: 'danger', onOk: async () => { await quantApi.deleteStrategy(record.strategyId); message.success('策略已删除'); await loadData(); } });
  }
  function deactivatePage() { pageActive = false; loadRequestVersion += 1; loading.value = false; }
  onMounted(() => { pageActive = true; loadData(); });
  onActivated(() => { if (!pageActive) { pageActive = true; loadData(); } });
  onDeactivated(deactivatePage);
  onBeforeUnmount(deactivatePage);
</script>

<style scoped lang="less">
  .strategy-toolbar { margin-bottom: 12px; }
  .load-error { margin-bottom: 12px; }
  .action-summary { display: flex; flex-wrap: wrap; gap: 4px 14px; color: #4f5660; }
  .mb16 { margin-bottom: 16px; }
  .drawer-footer { position: absolute; right: 0; bottom: 0; width: 100%; display: flex; justify-content: flex-end; gap: 8px; padding: 10px 16px; border-top: 1px solid #e9e9e9; background: #fff; }
</style>
