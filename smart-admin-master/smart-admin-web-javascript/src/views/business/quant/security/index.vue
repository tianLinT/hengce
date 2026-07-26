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
      <a-form-item label="数据质量" class="smart-query-form-item">
        <a-select v-model:value="queryForm.qualityStatus" allow-clear :options="QUALITY_STATUS_OPTIONS" style="width: 150px" />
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
      <a-popconfirm title="本次使用1次知兔免费额度，只补充沪深A股代码和名称。确认同步吗？" ok-text="同步" cancel-text="取消" @confirm="syncZhituSecurities">
        <a-button :loading="syncingZhitu" v-privilege="'quant:security:sync'">
          <template #icon><SafetyCertificateOutlined /></template>同步知兔股票
        </a-button>
      </a-popconfirm>
      <a-button :loading="batchSyncStatus.running" v-privilege="'quant:security:sync'" @click="startBatchKlineSync">
        <template #icon><CloudDownloadOutlined /></template>增量同步日K
      </a-button>
      <a-popconfirm title="完整同步会为全部上市A股和ETF拉取最近1500根日K（约6年），耗时较长；质量完整的标的会自动跳过。确认开始吗？" ok-text="开始同步" cancel-text="取消" @confirm="startFullBatchKlineSync">
        <a-button :disabled="batchSyncStatus.running" v-privilege="'quant:security:sync'">
          <template #icon><DatabaseOutlined /></template>完整同步日K
        </a-button>
      </a-popconfirm>
      <a-button :disabled="batchSyncStatus.running" v-privilege="'quant:security:sync'" @click="retryIncompleteKlineSync">
        <template #icon><SyncOutlined /></template>重试异常标的
      </a-button>
      <a-button :loading="qualityChecking" :disabled="batchSyncStatus.running" v-privilege="'quant:security:sync'" @click="checkDataQuality">
        <template #icon><CheckCircleOutlined /></template>检查数据质量
      </a-button>
      <a-button @click="openTaskHistory"><template #icon><HistoryOutlined /></template>同步记录</a-button>
      <span class="toolbar-note">{{ batchSyncNote }}</span>
    </div>
    <a-table size="small" bordered row-key="securityId" :loading="loading" :columns="columns" :data-source="tableData" :pagination="false" :scroll="{ x: 1500 }">
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'securityType'">
          <a-tag :color="record.securityType === 'ETF' ? 'cyan' : 'blue'">{{ typeLabel(record.securityType) }}</a-tag>
        </template>
        <template v-else-if="column.dataIndex === 'listedFlag'">
          <a-badge :status="record.listedFlag ? 'success' : 'default'" :text="record.listedFlag ? '上市' : '停牌/退市'" />
        </template>
        <template v-else-if="column.dataIndex === 'qualityStatus'">
          <a-tooltip :title="record.qualityProblemReason || '尚未执行质量检查'">
            <a-tag :color="qualityColor(record.qualityStatus)">{{ record.qualityStatusLabel || qualityLabel(record.qualityStatus) }}</a-tag>
          </a-tooltip>
        </template>
        <template v-else-if="column.dataIndex === 'klineCount'">
          {{ record.actualKlineCount ?? '-' }} / {{ record.expectedKlineCount ?? '-' }}
        </template>
        <template v-else-if="column.dataIndex === 'action'">
          <a-button type="link" size="small" @click="openKline(record)">K线</a-button>
          <a-button v-if="record.securityType === 'STOCK'" type="link" size="small" @click="openZhituData(record)">知兔资料</a-button>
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

  <a-modal v-model:open="taskHistoryVisible" title="日K同步记录" width="1100px" :footer="null">
    <a-table size="small" row-key="taskId" :loading="taskHistoryLoading" :columns="taskColumns" :data-source="taskHistory" :pagination="false" :scroll="{ x: 980 }">
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'taskStatus'">
          <a-tag :color="taskStatusColor(record.taskStatus)">{{ taskStatusLabel(record.taskStatus) }}</a-tag>
        </template>
        <template v-else-if="column.dataIndex === 'action'">
          <a-button type="link" size="small" @click="loadTaskDetails(record)">查看明细</a-button>
        </template>
      </template>
    </a-table>
    <a-divider v-if="selectedTask">任务 {{ selectedTask.taskId }} 明细</a-divider>
    <a-table v-if="selectedTask" size="small" row-key="detailId" :loading="taskDetailLoading" :columns="detailColumns" :data-source="taskDetails" :pagination="{ pageSize: 10 }" :scroll="{ x: 850 }" />
  </a-modal>

  <a-drawer v-model:open="zhituVisible" :title="`${selectedZhituSecurity?.securityName || ''} · 知兔补充数据`" width="900">
    <template #extra>
      <a-popconfirm title="将刷新实时行情、盘中日K、公司详情、财务指标和历史涨跌停，最多使用5次今日免费额度。确认刷新吗？" ok-text="刷新" cancel-text="取消" @confirm="refreshZhituData">
        <a-button type="primary" :loading="zhituRefreshing" v-privilege="'quant:security:sync'">
          <ReloadOutlined />更新知兔数据
        </a-button>
      </a-popconfirm>
    </template>
    <a-spin :spinning="zhituLoading">
      <a-alert v-if="!zhituData.configured" type="warning" show-icon message="知兔数据源尚未启用或未配置后端证书" />
      <a-alert v-else type="info" show-icon :message="`今日额度 ${zhituData.usedToday || 0} / ${zhituData.dailyLimit || 200}，剩余 ${zhituData.remainingToday ?? 0}`" />
      <a-alert v-for="warning in zhituData.warnings" :key="warning" class="zhitu-warning" type="warning" show-icon :message="warning" />

      <template v-if="zhituData.realtimeQuote">
        <div class="drawer-section-title">实时行情校验 <span>{{ zhituData.quoteFetchedAt }}</span></div>
        <a-row :gutter="16" class="quote-grid">
          <a-col :span="6"><a-statistic title="最新价" :value="zhituData.realtimeQuote.lastPrice" :precision="2" /></a-col>
          <a-col :span="6"><a-statistic title="涨跌幅" :value="zhituData.realtimeQuote.changePct" suffix="%" :precision="2" /></a-col>
          <a-col :span="6"><a-statistic title="换手率" :value="zhituData.realtimeQuote.turnoverRate" suffix="%" :precision="2" /></a-col>
          <a-col :span="6"><a-statistic title="成交额" :value="formatAmount(zhituData.realtimeQuote.amount)" /></a-col>
        </a-row>
        <a-descriptions size="small" bordered :column="4">
          <a-descriptions-item label="开/高/低">{{ priceRange(zhituData.realtimeQuote) }}</a-descriptions-item>
          <a-descriptions-item label="市盈率">{{ formatNumber(zhituData.realtimeQuote.peRatio) }}</a-descriptions-item>
          <a-descriptions-item label="市净率">{{ formatNumber(zhituData.realtimeQuote.pbRatio) }}</a-descriptions-item>
          <a-descriptions-item label="量比">{{ formatNumber(zhituData.realtimeQuote.volumeRatio) }}</a-descriptions-item>
          <a-descriptions-item label="总市值">{{ formatAmount(zhituData.realtimeQuote.totalMarketValue) }}</a-descriptions-item>
          <a-descriptions-item label="流通市值">{{ formatAmount(zhituData.realtimeQuote.floatMarketValue) }}</a-descriptions-item>
          <a-descriptions-item label="60日涨跌">{{ formatPercent(zhituData.realtimeQuote.change60Pct) }}</a-descriptions-item>
          <a-descriptions-item label="年初至今">{{ formatPercent(zhituData.realtimeQuote.changeYearPct) }}</a-descriptions-item>
        </a-descriptions>
      </template>

      <template v-if="zhituData.intradayDailyK">
        <div class="drawer-section-title">盘中实时日K <span>未收盘，仅图表展示 · {{ zhituData.intradayDailyKFetchedAt }}</span></div>
        <a-descriptions size="small" bordered :column="4">
          <a-descriptions-item label="交易日">{{ zhituData.intradayDailyK.tradeDate }}</a-descriptions-item>
          <a-descriptions-item label="开盘">{{ formatNumber(zhituData.intradayDailyK.openPrice) }}</a-descriptions-item>
          <a-descriptions-item label="最高">{{ formatNumber(zhituData.intradayDailyK.highPrice) }}</a-descriptions-item>
          <a-descriptions-item label="最低/最新">{{ formatNumber(zhituData.intradayDailyK.lowPrice) }} / {{ formatNumber(zhituData.intradayDailyK.closePrice) }}</a-descriptions-item>
        </a-descriptions>
      </template>

      <template v-if="zhituData.companyProfile">
        <div class="drawer-section-title">上市公司详情 <span>{{ zhituData.profileFetchedAt }}</span></div>
        <a-descriptions size="small" bordered :column="2">
          <a-descriptions-item label="公司全称">{{ zhituData.companyProfile.companyName || '-' }}</a-descriptions-item>
          <a-descriptions-item label="上市日期">{{ zhituData.companyProfile.listingDate || '-' }}</a-descriptions-item>
          <a-descriptions-item label="所属行业">{{ zhituData.companyProfile.industry || '-' }}</a-descriptions-item>
          <a-descriptions-item label="企业性质">{{ zhituData.companyProfile.enterpriseType || '-' }}</a-descriptions-item>
          <a-descriptions-item label="概念" :span="2">{{ zhituData.companyProfile.concepts || '-' }}</a-descriptions-item>
          <a-descriptions-item label="经营范围" :span="2">{{ zhituData.companyProfile.businessScope || '-' }}</a-descriptions-item>
          <a-descriptions-item label="注册地址" :span="2">{{ zhituData.companyProfile.registeredAddress || '-' }}</a-descriptions-item>
          <a-descriptions-item label="网站" :span="2"><a :href="zhituData.companyProfile.website" target="_blank" rel="noopener noreferrer">{{ zhituData.companyProfile.website || '-' }}</a></a-descriptions-item>
        </a-descriptions>
        <p v-if="zhituData.companyProfile.description" class="company-description">{{ zhituData.companyProfile.description }}</p>
      </template>

      <template v-if="zhituData.financialMetrics?.length">
        <div class="drawer-section-title">财务指标 <span>按披露日可见 · {{ zhituData.financialFetchedAt }}</span></div>
        <a-table size="small" row-key="reportDate" :columns="financialColumns" :data-source="zhituData.financialMetrics" :pagination="false" :scroll="{ x: 900 }">
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex.endsWith('Pct')">{{ formatPercent(record[column.dataIndex]) }}</template>
            <template v-else-if="column.dataIndex === 'operatingCashRevenueRatio'">{{ formatNumber(record.operatingCashRevenueRatio) }}</template>
          </template>
        </a-table>
      </template>

      <template v-if="zhituData.recentLimitPrices?.length">
        <div class="drawer-section-title">历史涨跌停价格 <span>已缓存 {{ zhituData.limitPriceCount }} 个交易日 · {{ zhituData.limitPriceFetchedAt }}</span></div>
        <a-table size="small" row-key="tradeDate" :columns="limitPriceColumns" :data-source="zhituData.recentLimitPrices" :pagination="false" />
      </template>
      <a-empty v-if="zhituData.configured && !zhituData.hasData && !zhituLoading" description="尚未缓存该股票的知兔数据" />
    </a-spin>
  </a-drawer>
  <SecurityKlineDrawer ref="klineDrawer" />
</template>

<script setup>
  import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue';
  import { message } from 'ant-design-vue';
  import { CheckCircleOutlined, CloudDownloadOutlined, CloudSyncOutlined, DatabaseOutlined, HistoryOutlined, ReloadOutlined, SafetyCertificateOutlined, SearchOutlined, SyncOutlined } from '@ant-design/icons-vue';
  import { quantApi } from '/@/api/business/quant/quant-api';
  import { MARKET_OPTIONS, SECURITY_TYPE_OPTIONS } from '/@/constants/business/quant/quant-const';
  import { smartSentry } from '/@/lib/smart-sentry';
  import SecurityKlineDrawer from '../components/security-kline-drawer.vue';

  const QUALITY_STATUS_OPTIONS = [
    { label: '完整', value: 'COMPLETE' },
    { label: '历史不足', value: 'INSUFFICIENT_HISTORY' },
    { label: '缺少最新数据', value: 'MISSING_LATEST' },
    { label: '中间缺口', value: 'MIDDLE_GAP' },
    { label: '价格异常', value: 'PRICE_ANOMALY' },
    { label: '同步失败', value: 'SYNC_FAILED' },
    { label: '未检查', value: 'UNCHECKED' },
  ];
  const queryForm = reactive({ searchWord: '', securityType: undefined, market: undefined, qualityStatus: undefined, pageNum: 1, pageSize: 20 });
  const loading = ref(false);
  const syncing = ref(false);
  const syncingZhitu = ref(false);
  const qualityChecking = ref(false);
  const syncingSecurityId = ref();
  const batchSyncStatus = reactive({ running: false, total: 0, processed: 0, success: 0, failed: 0, skipped: 0, pending: 0, currentSecurity: '', message: '' });
  let batchStatusTimer;
  const tableData = ref([]);
  const total = ref(0);
  const groups = ref([]);
  const addVisible = ref(false);
  const selectedSecurity = ref();
  const selectedGroupId = ref();
  const klineDrawer = ref();
  const taskHistoryVisible = ref(false);
  const taskHistoryLoading = ref(false);
  const taskDetailLoading = ref(false);
  const taskHistory = ref([]);
  const taskDetails = ref([]);
  const selectedTask = ref();
  const zhituVisible = ref(false);
  const zhituLoading = ref(false);
  const zhituRefreshing = ref(false);
  const selectedZhituSecurity = ref();
  const blankZhituData = () => ({ configured: false, hasData: false, usedToday: 0, dailyLimit: 200, remainingToday: 0, warnings: [], intradayDailyK: null, financialMetrics: [], recentLimitPrices: [] });
  const zhituData = reactive(blankZhituData());

  const groupOptions = computed(() => groups.value.map((item) => ({ label: `${item.groupName} (${item.itemCount})`, value: item.groupId })));
  const batchSyncNote = computed(() => batchSyncStatus.running
    ? `${batchSyncStatus.message} ${batchSyncStatus.processed}/${batchSyncStatus.total}，成功 ${batchSyncStatus.success}，失败 ${batchSyncStatus.failed}，待处理 ${batchSyncStatus.pending}${batchSyncStatus.estimatedRemainingSeconds ? `，预计剩余 ${formatDuration(batchSyncStatus.estimatedRemainingSeconds)}` : ''}${batchSyncStatus.currentSecurity ? ` · ${batchSyncStatus.currentSecurity}` : ''}`
    : (batchSyncStatus.message || '批量同步默认补充每只标的最近5根前复权日K'));

  const columns = [
    { title: '代码', dataIndex: 'symbol', width: 130 },
    { title: '名称', dataIndex: 'securityName', width: 150 },
    { title: '类型', dataIndex: 'securityType', width: 85 },
    { title: '市场', dataIndex: 'market', width: 70 },
    { title: '上市日期', dataIndex: 'listingDate', width: 105 },
    { title: '状态', dataIndex: 'listedFlag', width: 95 },
    { title: '数据质量', dataIndex: 'qualityStatus', width: 120 },
    { title: '实际/应有K线', dataIndex: 'klineCount', width: 125 },
    { title: '最后交易日', dataIndex: 'latestKlineDate', width: 110 },
    { title: '问题原因', dataIndex: 'qualityProblemReason', ellipsis: true, width: 260 },
    { title: '操作', dataIndex: 'action', fixed: 'right', width: 325 },
  ];
  const financialColumns = [
    { title: '报告期', dataIndex: 'reportDate', width: 110 },
    { title: '披露日', dataIndex: 'disclosureDate', width: 110 },
    { title: 'ROE', dataIndex: 'roePct', width: 90 },
    { title: '营收增长', dataIndex: 'revenueGrowthPct', width: 105 },
    { title: '净利增长', dataIndex: 'netProfitGrowthPct', width: 105 },
    { title: '毛利率', dataIndex: 'grossMarginPct', width: 90 },
    { title: '净利率', dataIndex: 'netMarginPct', width: 90 },
    { title: '负债率', dataIndex: 'debtRatioPct', width: 90 },
    { title: '经营现金/营收', dataIndex: 'operatingCashRevenueRatio', width: 130 },
  ];
  const limitPriceColumns = [
    { title: '交易日', dataIndex: 'tradeDate' },
    { title: '涨停价', dataIndex: 'upperLimitPrice', customRender: ({ text }) => formatNumber(text) },
    { title: '跌停价', dataIndex: 'lowerLimitPrice', customRender: ({ text }) => formatNumber(text) },
  ];
  const taskColumns = [
    { title: '任务', dataIndex: 'taskId', width: 65 },
    { title: '类型', dataIndex: 'taskType', width: 135 },
    { title: '状态', dataIndex: 'taskStatus', width: 105 },
    { title: '进度', customRender: ({ record }) => `${record.completedCount}/${record.totalCount}`, width: 90 },
    { title: '成功', dataIndex: 'successCount', width: 65 },
    { title: '失败', dataIndex: 'failedCount', width: 65 },
    { title: '跳过', dataIndex: 'skippedCount', width: 65 },
    { title: '开始时间', dataIndex: 'startTime', width: 165 },
    { title: '说明', dataIndex: 'message', ellipsis: true, width: 250 },
    { title: '操作', dataIndex: 'action', width: 85 },
  ];
  const detailColumns = [
    { title: '代码', dataIndex: 'symbol', width: 120 },
    { title: '请求', dataIndex: 'requestCount', width: 65 },
    { title: '返回', dataIndex: 'returnCount', width: 65 },
    { title: '写入', dataIndex: 'writeCount', width: 65 },
    { title: '结果', dataIndex: 'syncResult', width: 85 },
    { title: '错误原因', dataIndex: 'errorMessage', ellipsis: true, width: 280 },
    { title: '完成时间', dataIndex: 'finishTime', width: 165 },
  ];

  function typeLabel(type) { return SECURITY_TYPE_OPTIONS.find((item) => item.value === type)?.label || type; }
  function qualityLabel(status) { return QUALITY_STATUS_OPTIONS.find((item) => item.value === status)?.label || '未检查'; }
  function qualityColor(status) {
    return { COMPLETE: 'green', INSUFFICIENT_HISTORY: 'orange', MISSING_LATEST: 'gold', MIDDLE_GAP: 'volcano', PRICE_ANOMALY: 'red', SYNC_FAILED: 'red' }[status] || 'default';
  }
  function taskStatusLabel(status) { return { RUNNING: '执行中', SUCCESS: '成功', PARTIAL_SUCCESS: '部分成功', FAILED: '失败' }[status] || status; }
  function taskStatusColor(status) { return { RUNNING: 'processing', SUCCESS: 'green', PARTIAL_SUCCESS: 'orange', FAILED: 'red' }[status] || 'default'; }
  function formatDuration(seconds) {
    if (seconds < 60) return `${seconds}秒`;
    if (seconds < 3600) return `${Math.ceil(seconds / 60)}分钟`;
    return `${Math.floor(seconds / 3600)}小时${Math.ceil((seconds % 3600) / 60)}分钟`;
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
  function reset() {
    Object.assign(queryForm, { searchWord: '', securityType: undefined, market: undefined, qualityStatus: undefined, pageNum: 1 });
    loadData();
  }

  async function syncSecurities() {
    syncing.value = true;
    try {
      const result = await quantApi.syncSecurities();
      message.success(result.msg);
      await loadData();
    } catch (error) { smartSentry.captureError(error); }
    finally { syncing.value = false; }
  }

  async function syncZhituSecurities() {
    syncingZhitu.value = true;
    try {
      const result = await quantApi.syncZhituSecurities();
      message.success(result.msg || '知兔股票清单同步完成');
      await loadData();
    } catch (error) { smartSentry.captureError(error); }
    finally { syncingZhitu.value = false; }
  }

  async function syncDailyKline(record) {
    syncingSecurityId.value = record.securityId;
    try {
      const result = await quantApi.syncKlines({ securityId: record.securityId, count: 1500, adjustType: 'forward' });
      message.success(`${record.securityName}：${result.msg || '日K同步完成'}`);
      await loadData();
    } catch (error) { smartSentry.captureError(error); }
    finally { syncingSecurityId.value = undefined; }
  }

  async function startBatchKlineSync() {
    await quantApi.startBatchKlineSync();
    message.success('已启动全部标的日K后台同步');
    await loadBatchSyncStatus();
  }

  async function startFullBatchKlineSync() {
    await quantApi.startFullBatchKlineSync();
    message.success('已启动完整日K后台同步，目标为每只标的最近1500根');
    await loadBatchSyncStatus();
  }

  async function retryIncompleteKlineSync() {
    await quantApi.retryIncompleteKlineSync();
    message.success('已启动失败/不完整标的重试，完整标的会自动跳过');
    await loadBatchSyncStatus();
  }

  async function checkDataQuality() {
    qualityChecking.value = true;
    try {
      const result = await quantApi.checkKlineDataQuality();
      message.success(result.msg || '数据质量检查完成');
      await loadData();
    } catch (error) { smartSentry.captureError(error); }
    finally { qualityChecking.value = false; }
  }

  async function loadBatchSyncStatus() {
    try {
      Object.assign(batchSyncStatus, (await quantApi.getBatchKlineSyncStatus()).data || {});
      if (!batchSyncStatus.running && batchStatusTimer) {
        clearInterval(batchStatusTimer);
        batchStatusTimer = undefined;
        await loadData();
      } else if (batchSyncStatus.running && !batchStatusTimer) {
        batchStatusTimer = setInterval(loadBatchSyncStatus, 5000);
      }
    } catch (error) { smartSentry.captureError(error); }
  }

  async function openTaskHistory() {
    taskHistoryVisible.value = true;
    taskHistoryLoading.value = true;
    selectedTask.value = undefined;
    taskDetails.value = [];
    try { taskHistory.value = (await quantApi.getKlineSyncTasks()).data || []; }
    catch (error) { smartSentry.captureError(error); }
    finally { taskHistoryLoading.value = false; }
  }

  async function loadTaskDetails(task) {
    selectedTask.value = task;
    taskDetailLoading.value = true;
    try { taskDetails.value = (await quantApi.getKlineSyncTaskDetails(task.taskId)).data || []; }
    catch (error) { smartSentry.captureError(error); }
    finally { taskDetailLoading.value = false; }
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

  async function openZhituData(record) {
    selectedZhituSecurity.value = record;
    zhituVisible.value = true;
    await loadZhituData();
  }

  async function loadZhituData() {
    zhituLoading.value = true;
    try { Object.assign(zhituData, blankZhituData(), (await quantApi.getZhituStockData(selectedZhituSecurity.value.securityId)).data || {}); }
    catch (error) { smartSentry.captureError(error); }
    finally { zhituLoading.value = false; }
  }

  async function refreshZhituData() {
    zhituRefreshing.value = true;
    try {
      Object.assign(zhituData, blankZhituData(), (await quantApi.refreshZhituStockData(selectedZhituSecurity.value.securityId)).data || {});
      message.success('知兔补充数据已更新');
    } catch (error) { smartSentry.captureError(error); }
    finally { zhituRefreshing.value = false; }
  }

  function formatNumber(value) { return value == null || value === '' ? '-' : Number(value).toFixed(2); }
  function formatPercent(value) { return value == null || value === '' ? '-' : `${Number(value) > 0 ? '+' : ''}${Number(value).toFixed(2)}%`; }
  function formatAmount(value) {
    const number = Number(value);
    if (!Number.isFinite(number)) return '-';
    if (Math.abs(number) >= 100000000) return `${(number / 100000000).toFixed(2)}亿`;
    if (Math.abs(number) >= 10000) return `${(number / 10000).toFixed(2)}万`;
    return number.toFixed(2);
  }
  function priceRange(quote) { return `${formatNumber(quote.openPrice)} / ${formatNumber(quote.highPrice)} / ${formatNumber(quote.lowPrice)}`; }

  function openKline(record) { klineDrawer.value.show(record); }
  onMounted(() => { loadData(); loadBatchSyncStatus(); });
  onBeforeUnmount(() => { if (batchStatusTimer) clearInterval(batchStatusTimer); });
</script>

<style scoped lang="less">
  .table-toolbar { display: flex; align-items: center; flex-wrap: wrap; gap: 10px; margin-bottom: 12px; }
  .toolbar-note { flex: 1 1 360px; color: #7a8089; font-size: 13px; line-height: 22px; }
  .ml8 { margin-left: 8px; }
  .zhitu-warning { margin-top: 8px; }
  .drawer-section-title { display: flex; align-items: baseline; justify-content: space-between; margin: 22px 0 10px; color: #172b3a; font-size: 16px; font-weight: 600; }
  .drawer-section-title span { color: #87919b; font-size: 12px; font-weight: 400; }
  .quote-grid { margin-bottom: 14px; }
  .company-description { max-height: 120px; overflow-y: auto; margin: 12px 0 0; color: #59636e; line-height: 1.7; }
</style>
