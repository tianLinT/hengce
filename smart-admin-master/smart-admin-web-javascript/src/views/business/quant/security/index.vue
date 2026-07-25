<template>
  <a-form class="smart-query-form">
    <a-row class="smart-query-form-row">
      <a-form-item label="标的" class="smart-query-form-item">
        <a-input v-model:value="queryForm.searchWord" allow-clear placeholder="代码或名称" style="width: 220px" @pressEnter="search" />
      </a-form-item>
      <a-form-item label="类型" class="smart-query-form-item">
        <a-select v-model:value="queryForm.securityType" allow-clear :options="SECURITY_TYPE_OPTIONS" style="width: 120px" />
      </a-form-item>
      <a-form-item label="市场" class="smart-query-form-item">
        <a-select v-model:value="queryForm.market" allow-clear :options="MARKET_OPTIONS" style="width: 120px" />
      </a-form-item>
      <a-form-item class="smart-query-form-item">
        <a-button type="primary" @click="search"><template #icon><SearchOutlined /></template>查询</a-button>
        <a-button class="ml8" @click="reset"><template #icon><ReloadOutlined /></template>重置</a-button>
      </a-form-item>
    </a-row>
  </a-form>

  <a-card size="small" :bordered="false">
    <div class="table-toolbar">
      <a-button type="primary" :loading="syncing" v-privilege="'quant:security:sync'" @click="syncSecurities">
        <template #icon><CloudSyncOutlined /></template>同步A股与ETF
      </a-button>
      <a-button :loading="batchSyncStatus.running" v-privilege="'quant:security:sync'" @click="startBatchKlineSync">
        <template #icon><CloudDownloadOutlined /></template>增量同步日K
      </a-button>
      <a-popconfirm title="完整同步会为全部上市A股和ETF拉取最近500根日K，耗时较长，确认开始吗？" ok-text="开始同步" cancel-text="取消" @confirm="startFullBatchKlineSync">
        <a-button :disabled="batchSyncStatus.running" v-privilege="'quant:security:sync'">
          <template #icon><DatabaseOutlined /></template>完整同步日K
        </a-button>
      </a-popconfirm>
      <span class="toolbar-note">{{ batchSyncNote }}</span>
    </div>
    <a-table size="small" bordered row-key="securityId" :loading="loading" :columns="columns" :data-source="tableData" :pagination="false">
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'securityType'">
          <a-tag :color="record.securityType === 'ETF' ? 'cyan' : 'blue'">{{ typeLabel(record.securityType) }}</a-tag>
        </template>
        <template v-else-if="column.dataIndex === 'listedFlag'">
          <a-badge :status="record.listedFlag ? 'success' : 'default'" :text="record.listedFlag ? '上市' : '停牌/退市'" />
        </template>
        <template v-else-if="column.dataIndex === 'action'">
          <a-button type="link" size="small" @click="openKline(record)">K线</a-button>
          <a-button type="link" size="small" :loading="syncingSecurityId === record.securityId" v-privilege="'quant:security:sync'" @click="syncDailyKline(record)">
            <CloudDownloadOutlined />同步日K
          </a-button>
          <a-button type="link" size="small" v-privilege="'quant:watchlist:update'" @click="openAdd(record)">加入自选</a-button>
        </template>
      </template>
    </a-table>
    <div class="smart-query-table-page">
      <a-pagination v-model:current="queryForm.pageNum" v-model:pageSize="queryForm.pageSize" show-size-changer show-quick-jumper :total="total" @change="loadData" />
    </div>
  </a-card>

  <a-modal v-model:open="addVisible" title="加入自选" @ok="addToWatchlist">
    <a-form :label-col="{ span: 5 }">
      <a-form-item label="标的"><strong>{{ selectedSecurity?.securityName }} {{ selectedSecurity?.symbol }}</strong></a-form-item>
      <a-form-item label="自选分组" required>
        <a-select v-model:value="selectedGroupId" :options="groupOptions" placeholder="请选择自选分组" />
      </a-form-item>
    </a-form>
  </a-modal>
  <SecurityKlineDrawer ref="klineDrawer" />
</template>

<script setup>
  import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue';
  import { message } from 'ant-design-vue';
  import { CloudDownloadOutlined, CloudSyncOutlined, DatabaseOutlined, ReloadOutlined, SearchOutlined } from '@ant-design/icons-vue';
  import { quantApi } from '/@/api/business/quant/quant-api';
  import { MARKET_OPTIONS, SECURITY_TYPE_OPTIONS } from '/@/constants/business/quant/quant-const';
  import { smartSentry } from '/@/lib/smart-sentry';
  import SecurityKlineDrawer from '../components/security-kline-drawer.vue';

  const queryForm = reactive({ searchWord: '', securityType: undefined, market: undefined, pageNum: 1, pageSize: 20 });
  const loading = ref(false);
  const syncing = ref(false);
  const syncingSecurityId = ref();
  const batchSyncStatus = reactive({ running: false, total: 0, processed: 0, success: 0, failed: 0, skipped: 0, currentSecurity: '', message: '' });
  let batchStatusTimer;
  const tableData = ref([]);
  const total = ref(0);
  const groups = ref([]);
  const addVisible = ref(false);
  const selectedSecurity = ref();
  const selectedGroupId = ref();
  const klineDrawer = ref();
  const groupOptions = computed(() => groups.value.map((item) => ({ label: `${item.groupName} (${item.itemCount})`, value: item.groupId })));
  const batchSyncNote = computed(() => batchSyncStatus.running
    ? `${batchSyncStatus.message} ${batchSyncStatus.processed}/${batchSyncStatus.total}，成功 ${batchSyncStatus.success}，失败 ${batchSyncStatus.failed}，跳过 ${batchSyncStatus.skipped}${batchSyncStatus.currentSecurity ? ` · ${batchSyncStatus.currentSecurity}` : ''}`
    : (batchSyncStatus.message || '批量同步默认补充每只标的最近5根前复权日K'));

  const columns = [
    { title: '代码', dataIndex: 'symbol', width: 130 },
    { title: '名称', dataIndex: 'securityName', width: 160 },
    { title: '类型', dataIndex: 'securityType', width: 90 },
    { title: '市场', dataIndex: 'market', width: 80 },
    { title: '上市日期', dataIndex: 'listingDate', width: 110 },
    { title: '状态', dataIndex: 'listedFlag', width: 100 },
    { title: '数据更新时间', dataIndex: 'updateTime', width: 170 },
    { title: '操作', dataIndex: 'action', fixed: 'right', width: 250 },
  ];

  function typeLabel(type) {
    return SECURITY_TYPE_OPTIONS.find((item) => item.value === type)?.label || type;
  }

  async function loadData() {
    loading.value = true;
    try {
      const result = await quantApi.querySecurities(queryForm);
      tableData.value = result.data.list;
      total.value = result.data.total;
    } catch (error) { smartSentry.captureError(error); }
    finally { loading.value = false; }
  }

  function search() { queryForm.pageNum = 1; loadData(); }
  function reset() { Object.assign(queryForm, { searchWord: '', securityType: undefined, market: undefined, pageNum: 1 }); loadData(); }

  async function syncSecurities() {
    syncing.value = true;
    try {
      const result = await quantApi.syncSecurities();
      message.success(result.msg);
      await loadData();
    } catch (error) { smartSentry.captureError(error); }
    finally { syncing.value = false; }
  }

  async function syncDailyKline(record) {
    syncingSecurityId.value = record.securityId;
    try {
      const result = await quantApi.syncKlines({ securityId: record.securityId, count: 500, adjustType: 'forward' });
      message.success(`${record.securityName}：${result.msg || '日K同步完成'}`);
    } catch (error) {
      smartSentry.captureError(error);
    } finally {
      syncingSecurityId.value = undefined;
    }
  }

  async function startBatchKlineSync() {
    await quantApi.startBatchKlineSync();
    message.success('已启动全部标的日K后台同步');
    await loadBatchSyncStatus();
  }

  async function startFullBatchKlineSync() {
    await quantApi.startFullBatchKlineSync();
    message.success('已启动完整日K后台同步，每只标的拉取最近500根');
    await loadBatchSyncStatus();
  }

  async function loadBatchSyncStatus() {
    try {
      Object.assign(batchSyncStatus, (await quantApi.getBatchKlineSyncStatus()).data || {});
      if (!batchSyncStatus.running && batchStatusTimer) {
        clearInterval(batchStatusTimer);
        batchStatusTimer = undefined;
      } else if (batchSyncStatus.running && !batchStatusTimer) {
        batchStatusTimer = setInterval(loadBatchSyncStatus, 5000);
      }
    } catch (error) {
      smartSentry.captureError(error);
    }
  }

  async function loadGroups() {
    const result = await quantApi.listWatchlistGroups();
    groups.value = result.data;
  }

  async function openAdd(record) {
    selectedSecurity.value = record;
    await loadGroups();
    selectedGroupId.value = groups.value[0]?.groupId;
    addVisible.value = true;
  }

  async function addToWatchlist() {
    if (!selectedGroupId.value) return message.warning('请选择自选分组');
    await quantApi.addWatchlistItem({ groupId: selectedGroupId.value, securityId: selectedSecurity.value.securityId });
    message.success('已加入自选');
    addVisible.value = false;
  }

  function openKline(record) { klineDrawer.value.show(record); }
  onMounted(() => { loadData(); loadBatchSyncStatus(); });
  onBeforeUnmount(() => { if (batchStatusTimer) clearInterval(batchStatusTimer); });
</script>

<style scoped lang="less">
  .table-toolbar { display: flex; align-items: center; gap: 12px; margin-bottom: 12px; }
  .toolbar-note { color: #7a8089; font-size: 13px; }
  .ml8 { margin-left: 8px; }
</style>
