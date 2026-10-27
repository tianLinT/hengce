<template>
  <main class="validation-page">
    <header class="page-head">
      <div><h1>小资金验证</h1><p>{{ overview.account?.accountName || '尚未建立验证账户' }}</p></div>
      <a-space wrap>
        <a-tooltip title="刷新"><a-button :loading="loading" @click="load"><ReloadOutlined /></a-button></a-tooltip>
        <a-button v-privilege="'quant:live-validation:query'" @click="quantLiveValidationApi.downloadTemplate"><FileTextOutlined />CSV模板</a-button>
        <a-button v-privilege="'quant:live-validation:query'" :disabled="!overview.account" @click="quantLiveValidationApi.exportComparison"><DownloadOutlined />导出对账</a-button>
        <a-button v-privilege="'quant:live-validation:update'" @click="openAccount"><SettingOutlined />验证账户</a-button>
        <a-button v-privilege="'quant:live-validation:import'" :disabled="!canRecord" @click="importVisible = true"><UploadOutlined />批量导入</a-button>
        <a-button type="primary" v-privilege="'quant:live-validation:import'" :disabled="!canRecord" @click="openTrade"><PlusOutlined />录入成交</a-button>
      </a-space>
    </header>

    <a-alert type="warning" show-icon message="这里只记录人工在券商端已经完成的成交，不会连接券商或发送委托。错误记录必须作废后重新录入。" />
    <a-alert v-if="loadError" class="load-error" type="warning" show-icon closable :message="loadError" @close="loadError = ''">
      <template #action><a-button size="small" @click="load">重新加载</a-button></template>
    </a-alert>

    <a-empty v-if="!overview.paperAccount" class="empty-state" description="请先在个股决策的模拟盘创建模拟账户" />
    <a-empty v-else-if="!overview.account" class="empty-state" description="请先建立小资金验证账户">
      <a-button type="primary" @click="openAccount">建立验证账户</a-button>
    </a-empty>

    <template v-else>
      <section class="stage-band">
        <div><span>当前资金阶段</span><strong>{{ overview.account.capitalStagePct }}%</strong></div>
        <div><span>阶段运行</span><strong>{{ overview.summary.daysAtCurrentStage }}天</strong><small>最早复核 {{ overview.summary.earliestStageReviewDate }}</small></div>
        <div><span>计划上限</span><strong>{{ money(overview.summary.plannedCapitalLimit) }}</strong><small>净投入 {{ money(overview.summary.netCashOutflow) }}</small></div>
        <a-tag :color="overview.account.accountStatus === 'RUNNING' ? 'success' : 'warning'">{{ statusName(overview.account.accountStatus) }}</a-tag>
      </section>

      <section class="summary-strip">
        <div><span>真实成交</span><strong>{{ overview.summary.tradeCount }}笔</strong><small>成交额 {{ money(overview.summary.actualTurnover) }}</small></div>
        <div><span>对账匹配率</span><strong>{{ pct(overview.summary.matchRatePct) }}</strong><small>{{ overview.summary.matchedCount }} 已匹配 / {{ overview.summary.unmatchedCount }} 未匹配</small></div>
        <div><span>价格不利偏差</span><strong :class="deviationClass(overview.summary.averageExecutionDeviationPct)">{{ signedPct(overview.summary.averageExecutionDeviationPct) }}</strong><small>正值表示真实成交更差</small></div>
        <div><span>数量完成率</span><strong>{{ pct(overview.summary.averageQuantityCompletionPct) }}</strong><small>相对模拟成交数量</small></div>
        <div><span>费率偏差</span><strong :class="deviationClass(overview.summary.averageFeeRateDeviationPct)">{{ signedPct(overview.summary.averageFeeRateDeviationPct) }}</strong><small>真实费用 {{ money(overview.summary.actualTotalFee) }}</small></div>
      </section>

      <a-alert v-for="warning in overview.summary.warnings" :key="warning" class="summary-warning" type="warning" show-icon :message="warning" />

      <a-tabs v-model:activeKey="activeTab" class="detail-tabs">
        <a-tab-pane key="trades" :tab="`真实成交 ${overview.summary.tradeCount}`">
          <a-table size="small" row-key="liveTradeId" :loading="loading" :columns="tradeColumns" :data-source="overview.trades" :pagination="{ pageSize: 15 }" :scroll="{ x: 1550 }">
            <template #bodyCell="{ column, record }">
              <template v-if="column.dataIndex === 'security'"><div class="security-cell"><strong>{{ record.securityName }}</strong><span>{{ record.symbol }}</span></div></template>
              <template v-else-if="column.dataIndex === 'side'"><a-tag :color="record.side === 'BUY' ? 'red' : 'green'">{{ record.side === 'BUY' ? '买入' : '卖出' }}</a-tag></template>
              <template v-else-if="column.dataIndex === 'tradeStatus'"><a-badge :status="record.tradeStatus === 'ACTIVE' ? 'success' : 'default'" :text="record.tradeStatus === 'ACTIVE' ? '有效' : '已作废'" /></template>
              <template v-else-if="column.dataIndex === 'matchStatus'"><a-tag :color="record.matchStatus === 'MATCHED' ? 'blue' : 'orange'">{{ record.matchStatus === 'MATCHED' ? '已匹配' : '未匹配' }}</a-tag></template>
              <template v-else-if="['price','paperPrice'].includes(column.dataIndex)">{{ price(record[column.dataIndex]) }}</template>
              <template v-else-if="['amount','totalFee'].includes(column.dataIndex)">{{ money(record[column.dataIndex]) }}</template>
              <template v-else-if="['executionDeviationPct','feeRateDeviationPct'].includes(column.dataIndex)"><span :class="deviationClass(record[column.dataIndex])">{{ signedPct(record[column.dataIndex]) }}</span></template>
              <template v-else-if="column.dataIndex === 'quantityCompletionPct'">{{ pct(record.quantityCompletionPct) }}</template>
              <template v-else-if="column.dataIndex === 'action'"><a-button v-if="record.tradeStatus === 'ACTIVE'" type="link" danger size="small" v-privilege="'quant:live-validation:update'" @click="openVoid(record)">作废</a-button><span v-else>{{ record.voidReason }}</span></template>
            </template>
          </a-table>
        </a-tab-pane>
        <a-tab-pane key="weekly" tab="每周偏差">
          <a-table size="small" row-key="weekStart" :columns="weeklyColumns" :data-source="overview.weeklyComparisons" :pagination="false">
            <template #bodyCell="{ column, record }">
              <template v-if="column.dataIndex === 'period'">{{ record.weekStart }} 至 {{ record.weekEnd }}</template>
              <template v-else-if="column.dataIndex === 'match'">{{ record.matchedCount }} / {{ record.tradeCount }}</template>
              <template v-else-if="column.dataIndex === 'averageExecutionDeviationPct'"><span :class="deviationClass(record.averageExecutionDeviationPct)">{{ signedPct(record.averageExecutionDeviationPct) }}</span></template>
              <template v-else-if="column.dataIndex === 'averageQuantityCompletionPct'">{{ pct(record.averageQuantityCompletionPct) }}</template>
              <template v-else-if="['actualTurnover','actualTotalFee'].includes(column.dataIndex)">{{ money(record[column.dataIndex]) }}</template>
            </template>
          </a-table>
        </a-tab-pane>
        <a-tab-pane key="audit" tab="审计记录">
          <a-table size="small" row-key="auditId" :columns="auditColumns" :data-source="overview.audits" :pagination="{ pageSize: 15 }" />
        </a-tab-pane>
      </a-tabs>
    </template>

    <a-modal v-model:open="accountVisible" title="小资金验证账户" width="620px" :confirm-loading="saving" @ok="saveAccount">
      <a-form :model="accountForm" :label-col="{ span: 8 }">
        <a-form-item label="模拟对照账户"><a-input :value="overview.paperAccount?.accountName" disabled /></a-form-item>
        <a-form-item label="验证账户名称" required><a-input v-model:value="accountForm.accountName" maxlength="50" /></a-form-item>
        <a-form-item label="券商账户别名"><a-input v-model:value="accountForm.brokerAlias" maxlength="50" placeholder="不要填写账号、密码或密钥" /></a-form-item>
        <a-form-item label="计划验证资金" required><a-input-number v-model:value="accountForm.initialCapital" :min="1" :precision="2" style="width:100%" /></a-form-item>
        <a-form-item label="资金阶段" required><a-select v-model:value="accountForm.capitalStagePct" :options="stageOptions" /></a-form-item>
        <a-form-item label="账户状态" required><a-segmented v-model:value="accountForm.accountStatus" :options="statusOptions" block /></a-form-item>
        <a-form-item label="说明"><a-textarea v-model:value="accountForm.note" :rows="2" maxlength="500" /></a-form-item>
        <a-form-item label="操作原因" required><a-textarea v-model:value="accountForm.operationReason" :rows="2" maxlength="500" /></a-form-item>
      </a-form>
    </a-modal>

    <a-modal v-model:open="tradeVisible" title="录入真实成交" width="680px" :confirm-loading="saving" @ok="saveTrade">
      <a-form :model="tradeForm" :label-col="{ span: 7 }">
        <a-form-item label="对应模拟成交"><a-select v-model:value="tradeForm.paperFillId" allow-clear show-search option-filter-prop="label" :options="paperFillOptions" @change="selectPaperFill" /></a-form-item>
        <a-form-item label="券商成交编号"><a-input v-model:value="tradeForm.externalTradeId" maxlength="100" /></a-form-item>
        <a-row :gutter="16">
          <a-col :span="12"><a-form-item label="证券代码" :label-col="{ span: 10 }" required><a-input v-model:value="tradeForm.symbol" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="方向" :label-col="{ span: 10 }" required><a-segmented v-model:value="tradeForm.side" :options="sideOptions" block /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="成交数量" :label-col="{ span: 10 }" required><a-input-number v-model:value="tradeForm.quantity" :min="0.0001" :precision="4" style="width:100%" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="成交价格" :label-col="{ span: 10 }" required><a-input-number v-model:value="tradeForm.price" :min="0.000001" :precision="6" style="width:100%" /></a-form-item></a-col>
        </a-row>
        <a-form-item label="成交时间" required><a-date-picker v-model:value="tradeForm.tradeTime" show-time style="width:100%" /></a-form-item>
        <a-row :gutter="16">
          <a-col :span="12"><a-form-item label="佣金" :label-col="{ span: 10 }"><a-input-number v-model:value="tradeForm.commission" :min="0" :precision="2" style="width:100%" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="印花税" :label-col="{ span: 10 }"><a-input-number v-model:value="tradeForm.stampDuty" :min="0" :precision="2" style="width:100%" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="过户费" :label-col="{ span: 10 }"><a-input-number v-model:value="tradeForm.transferFee" :min="0" :precision="2" style="width:100%" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="其他费用" :label-col="{ span: 10 }"><a-input-number v-model:value="tradeForm.otherFee" :min="0" :precision="2" style="width:100%" /></a-form-item></a-col>
        </a-row>
        <a-form-item label="备注"><a-textarea v-model:value="tradeForm.remark" :rows="2" maxlength="500" /></a-form-item>
      </a-form>
    </a-modal>

    <a-modal v-model:open="importVisible" title="批量导入真实成交" :confirm-loading="saving" @ok="importTrades">
      <a-upload-dragger :before-upload="selectImportFile" :file-list="importFiles" accept=".csv" :max-count="1" @remove="removeImportFile">
        <p class="ant-upload-drag-icon"><InboxOutlined /></p><p>选择券商成交 CSV</p>
      </a-upload-dragger>
    </a-modal>

    <a-modal v-model:open="voidVisible" title="作废真实成交" :confirm-loading="saving" ok-text="确认作废" @ok="voidTrade">
      <p>{{ voidForm.securityName }} {{ voidForm.side === 'BUY' ? '买入' : '卖出' }} {{ voidForm.quantity }}股</p>
      <a-textarea v-model:value="voidForm.reason" :rows="3" maxlength="500" placeholder="填写作废原因" />
    </a-modal>
  </main>
</template>

<script setup>
  import { computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, reactive, ref } from 'vue';
  import dayjs from 'dayjs';
  import { message } from 'ant-design-vue';
  import { DownloadOutlined, FileTextOutlined, InboxOutlined, PlusOutlined, ReloadOutlined, SettingOutlined, UploadOutlined } from '@ant-design/icons-vue';
  import { quantLiveValidationApi } from '/@/api/business/quant/quant-live-validation-api';
  import { smartSentry } from '/@/lib/smart-sentry';

  const blankOverview = () => ({ account: null, paperAccount: null, summary: { warnings: [] }, trades: [], weeklyComparisons: [], paperFills: [], audits: [] });
  const overview = reactive(blankOverview());
  const loading = ref(false); const saving = ref(false); const activeTab = ref('trades'); const loadError = ref('');
  const accountVisible = ref(false); const tradeVisible = ref(false); const importVisible = ref(false); const voidVisible = ref(false);
  const importFiles = ref([]); const importFile = ref(null);
  const accountForm = reactive({ paperAccountId: null, accountName: '', brokerAlias: '', initialCapital: 100000, capitalStagePct: 5, accountStatus: 'PREPARING', note: '', operationReason: '' });
  const tradeDefaults = () => ({ validationAccountId: null, paperFillId: null, externalTradeId: '', symbol: '', tradeTime: dayjs(), side: 'BUY', quantity: null, price: null, commission: 0, stampDuty: 0, transferFee: 0, otherFee: 0, remark: '' });
  const tradeForm = reactive(tradeDefaults());
  const voidForm = reactive({ liveTradeId: null, securityName: '', side: '', quantity: null, reason: '' });
  let pageActive = false;
  let loadRequestVersion = 0;
  const stageOptions = [5, 10, 20, 30, 50].map((value) => ({ label: `${value}%`, value }));
  const statusOptions = [{ label: '准备中', value: 'PREPARING' }, { label: '运行中', value: 'RUNNING' }, { label: '已暂停', value: 'PAUSED' }, { label: '已完成', value: 'COMPLETED' }];
  const sideOptions = [{ label: '买入', value: 'BUY' }, { label: '卖出', value: 'SELL' }];
  const canRecord = computed(() => overview.account?.accountStatus === 'RUNNING');
  const paperFillOptions = computed(() => (overview.paperFills || []).map((item) => ({ value: item.fillId, label: `${item.tradeDate} · ${item.securityName} ${item.side === 'BUY' ? '买入' : '卖出'} · ${item.quantity}股 @ ${item.fillPrice}` })));
  const tradeColumns = [
    { title: '真实成交', dataIndex: 'externalTradeId', width: 150 }, { title: '标的', dataIndex: 'security', width: 145 }, { title: '时间', dataIndex: 'tradeTime', width: 165 },
    { title: '方向', dataIndex: 'side', width: 72 }, { title: '数量', dataIndex: 'quantity', width: 90 }, { title: '真实价', dataIndex: 'price', width: 90 },
    { title: '成交额', dataIndex: 'amount', width: 105 }, { title: '费用', dataIndex: 'totalFee', width: 90 }, { title: '匹配', dataIndex: 'matchStatus', width: 85 },
    { title: '模拟价', dataIndex: 'paperPrice', width: 90 }, { title: '价格偏差', dataIndex: 'executionDeviationPct', width: 100 },
    { title: '数量完成', dataIndex: 'quantityCompletionPct', width: 95 }, { title: '费率偏差', dataIndex: 'feeRateDeviationPct', width: 95 },
    { title: '状态', dataIndex: 'tradeStatus', width: 85 }, { title: '操作/原因', dataIndex: 'action', width: 160, fixed: 'right' },
  ];
  const weeklyColumns = [{ title: '周区间', dataIndex: 'period' }, { title: '匹配/成交', dataIndex: 'match' }, { title: '价格不利偏差', dataIndex: 'averageExecutionDeviationPct' }, { title: '数量完成率', dataIndex: 'averageQuantityCompletionPct' }, { title: '真实成交额', dataIndex: 'actualTurnover' }, { title: '真实费用', dataIndex: 'actualTotalFee' }];
  const auditColumns = [{ title: '时间', dataIndex: 'createTime', width: 170 }, { title: '操作', dataIndex: 'operationType', width: 150 }, { title: '摘要', dataIndex: 'operationSummary' }, { title: '原因', dataIndex: 'reason' }];

  async function load() {
    const requestVersion = ++loadRequestVersion;
    loading.value = true;
    loadError.value = '';
    try {
      const data = (await quantLiveValidationApi.overview()).data || {};
      if (requestVersion !== loadRequestVersion) return;
      Object.assign(overview, blankOverview(), data);
    } catch (error) {
      if (requestVersion !== loadRequestVersion) return;
      loadError.value = '小资金验证数据加载失败，已保留当前对账结果。';
      smartSentry.captureError(error);
    } finally {
      if (requestVersion === loadRequestVersion) loading.value = false;
    }
  }
  function openAccount() { const a = overview.account || {}; Object.assign(accountForm, { paperAccountId: overview.paperAccount?.accountId, accountName: a.accountName || '小资金人工验证', brokerAlias: a.brokerAlias || '', initialCapital: Number(a.initialCapital || overview.paperAccount?.initialCash || 100000), capitalStagePct: a.capitalStagePct || 5, accountStatus: a.accountStatus || 'PREPARING', note: a.note || '', operationReason: '' }); accountVisible.value = true; }
  async function saveAccount() { if (!accountForm.accountName.trim() || !accountForm.operationReason.trim()) return message.warning('请填写账户名称和操作原因'); saving.value = true; try { Object.assign(overview, (await quantLiveValidationApi.saveAccount(accountForm)).data); accountVisible.value = false; message.success('验证账户已保存'); } finally { saving.value = false; } }
  function openTrade() { Object.assign(tradeForm, tradeDefaults(), { validationAccountId: overview.account.validationAccountId }); tradeVisible.value = true; }
  function selectPaperFill(fillId) { const fill = overview.paperFills.find((item) => item.fillId === fillId); if (!fill) return; Object.assign(tradeForm, { symbol: fill.symbol, side: fill.side, quantity: Number(fill.quantity), price: Number(fill.fillPrice), tradeTime: dayjs(fill.tradeDate).hour(9).minute(35).second(0) }); }
  async function saveTrade() { if (!tradeForm.symbol || !tradeForm.tradeTime || !tradeForm.quantity || !tradeForm.price) return message.warning('请填写证券、时间、数量和价格'); saving.value = true; try { const payload = { ...tradeForm, tradeTime: tradeForm.tradeTime.format('YYYY-MM-DD HH:mm:ss') }; Object.assign(overview, (await quantLiveValidationApi.saveTrade(payload)).data); tradeVisible.value = false; message.success('真实成交已记录'); } finally { saving.value = false; } }
  function selectImportFile(file) { importFile.value = file; importFiles.value = [file]; return false; }
  function removeImportFile() { importFile.value = null; importFiles.value = []; }
  async function importTrades() { if (!importFile.value) return message.warning('请选择CSV文件'); saving.value = true; try { const result = (await quantLiveValidationApi.importTrades(overview.account.validationAccountId, importFile.value)).data; message.success(`导入${result.importedCount}笔，跳过重复${result.duplicateCount}笔`); importVisible.value = false; removeImportFile(); await load(); } finally { saving.value = false; } }
  function openVoid(record) { Object.assign(voidForm, { liveTradeId: record.liveTradeId, securityName: record.securityName, side: record.side, quantity: record.quantity, reason: '' }); voidVisible.value = true; }
  async function voidTrade() { if (!voidForm.reason.trim()) return message.warning('请填写作废原因'); saving.value = true; try { await quantLiveValidationApi.voidTrade({ liveTradeId: voidForm.liveTradeId, reason: voidForm.reason }); voidVisible.value = false; message.success('真实成交已作废'); await load(); } finally { saving.value = false; } }
  function statusName(value) { return ({ PREPARING: '准备中', RUNNING: '运行中', PAUSED: '已暂停', COMPLETED: '已完成' })[value] || value; }
  function money(value) { return value == null ? '--' : `¥${Number(value).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`; }
  function price(value) { return value == null ? '--' : Number(value).toFixed(4); }
  function pct(value) { return value == null ? '--' : `${Number(value).toFixed(2)}%`; }
  function signedPct(value) { return value == null ? '--' : `${Number(value) > 0 ? '+' : ''}${Number(value).toFixed(2)}%`; }
  function deviationClass(value) { return Number(value || 0) > 0 ? 'adverse' : Number(value || 0) < 0 ? 'favorable' : ''; }
  function deactivatePage() { pageActive = false; loadRequestVersion += 1; loading.value = false; }
  onMounted(() => { pageActive = true; load(); });
  onActivated(() => { if (!pageActive) { pageActive = true; load(); } });
  onDeactivated(deactivatePage);
  onBeforeUnmount(deactivatePage);
</script>

<style scoped lang="less">
  .validation-page { min-height: 100%; padding: 20px 24px 36px; background: #f5f7f9; color: #20242a; }
  .page-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 20px; margin-bottom: 16px; }
  .page-head h1 { margin: 0; font-size: 22px; letter-spacing: 0; } .page-head p { margin: 4px 0 0; color: #707780; }
  .empty-state { padding: 80px 0; }
  .load-error { margin-top: 10px; }
  .stage-band { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)) auto; align-items: center; margin-top: 16px; padding: 16px 18px; border: 1px solid #dfe5ea; border-left: 4px solid #1677ff; background: #fff; }
  .stage-band > div, .summary-strip > div { min-width: 0; display: flex; flex-direction: column; } .stage-band span, .summary-strip span { color: #707780; font-size: 12px; }
  .stage-band strong { margin-top: 3px; font-size: 19px; } .stage-band small, .summary-strip small { color: #8b9199; }
  .summary-strip { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); margin-top: 14px; border: 1px solid #dfe5ea; background: #fff; }
  .summary-strip > div { min-height: 92px; padding: 15px 18px; border-right: 1px solid #edf0f3; justify-content: center; } .summary-strip > div:last-child { border-right: 0; }
  .summary-strip strong { margin: 4px 0 2px; font-size: 18px; } .summary-warning { margin-top: 10px; }
  .detail-tabs { margin-top: 18px; padding: 0 18px 18px; border: 1px solid #dfe5ea; background: #fff; }
  .security-cell { display: flex; flex-direction: column; } .security-cell span { color: #8b9199; font-size: 12px; }
  .adverse { color: #cf1322; } .favorable { color: #237804; }
  @media (max-width: 1000px) { .page-head { flex-direction: column; } .stage-band, .summary-strip { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
  @media (max-width: 640px) { .validation-page { padding: 14px; } .stage-band, .summary-strip { grid-template-columns: 1fr; } .summary-strip > div { border-right: 0; border-bottom: 1px solid #edf0f3; } }
</style>
