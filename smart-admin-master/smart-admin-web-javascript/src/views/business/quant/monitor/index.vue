<template>
  <main class="monitor-page">
    <header class="page-head">
      <div>
        <h1>运行监控</h1>
        <p>最后评估 {{ formatTime(overview.riskGate?.evaluatedTime) }}</p>
      </div>
      <div class="head-actions">
        <a-tooltip title="重新评估"><a-button :loading="loading" @click="loadOverview"><ReloadOutlined /></a-button></a-tooltip>
        <a-button v-privilege="'quant:monitor:update'" @click="openPolicy"><SettingOutlined />监控参数</a-button>
        <a-dropdown v-privilege="'quant:monitor:update'">
          <a-button><FileTextOutlined />生成报告<DownOutlined /></a-button>
          <template #overlay>
            <a-menu @click="generateReport"><a-menu-item key="WEEKLY">生成本周周报</a-menu-item><a-menu-item key="MONTHLY">生成本月月报</a-menu-item></a-menu>
          </template>
        </a-dropdown>
      </div>
    </header>

    <section class="gate-band" :class="overview.riskGate?.buyAllowed ? 'gate-open' : 'gate-blocked'">
      <div class="gate-icon"><CheckCircleOutlined v-if="overview.riskGate?.buyAllowed" /><StopOutlined v-else /></div>
      <div>
        <span>统一买入门禁</span>
        <strong>{{ overview.riskGate?.buyAllowed ? '允许新增买入' : '暂停新增买入' }}</strong>
        <small>卖出、减仓和清仓始终允许</small>
      </div>
      <a-tag :color="overview.riskGate?.buyAllowed ? 'success' : 'error'">{{ overview.riskGate?.gateStatus || '--' }}</a-tag>
    </section>

    <a-alert v-for="reason in overview.riskGate?.reasons || []" :key="reason.code" class="gate-reason"
      :type="reason.severity === 'CRITICAL' ? 'error' : 'warning'" show-icon :message="reason.message">
      <template #description>{{ typeName(reason.type) }} · {{ reason.code }}</template>
    </a-alert>

    <section class="health-grid">
      <a-card size="small" class="health-item">
        <template #title><DatabaseOutlined />数据</template>
        <strong>{{ formatPct(overview.dataHealth.completeRatioPct) }}</strong>
        <span>完整 {{ overview.dataHealth.completeCount }}/{{ overview.dataHealth.qualityTotalCount }}</span>
        <small>最新 {{ overview.dataHealth.latestQuoteDate || '--' }} · 预期 {{ overview.dataHealth.expectedTradeDate || '--' }}</small>
      </a-card>
      <a-card size="small" class="health-item source-health" :class="sourceStatusClass(primaryDataSource?.status)">
        <template #title><ApiOutlined />数据源</template>
        <strong>{{ sourceStatusName(primaryDataSource?.status) }}</strong>
        <span>{{ primaryDataSource?.sourceName || 'AKShare本地服务' }} · {{ formatLatency(primaryDataSource?.lastLatencyMillis) }}</span>
        <small>{{ sourceHealthText }}</small>
      </a-card>
      <a-card size="small" class="health-item">
        <template #title><SyncOutlined />任务</template>
        <strong>{{ taskStatusName(overview.taskHealth.latestTaskStatus) }}</strong>
        <span>连续失败 {{ overview.taskHealth.consecutiveFailures || 0 }} 次</span>
        <small>{{ overview.taskHealth.latestTaskMessage || '暂无同步任务记录' }}</small>
      </a-card>
      <a-card size="small" class="health-item">
        <template #title><WalletOutlined />模拟账户</template>
        <strong>{{ overview.accountHealth.accountPresent ? formatMoney(overview.accountHealth.totalEquity) : '未开户' }}</strong>
        <span>日收益 {{ signedPct(overview.accountHealth.dailyReturnPct) }} · 回撤 {{ formatPct(overview.accountHealth.maxDrawdownPct) }}</span>
        <small>连续亏损 {{ overview.accountHealth.consecutiveLosses || 0 }} 笔 · 总仓位 {{ formatPct(overview.accountHealth.totalPositionPct) }}</small>
      </a-card>
      <a-card size="small" class="health-item">
        <template #title><DeploymentUnitOutlined />策略</template>
        <strong>{{ activeStrategyCount }} / {{ overview.strategies.length }}</strong>
        <span>运行中 / 已纳管</span>
        <small>{{ overview.industryConcentrationStatus }}</small>
      </a-card>
    </section>

    <section class="drift-band">
      <div class="section-head"><h2>策略漂移</h2><span>模拟盘最近 20 / 60 个交易日</span></div>
      <a-table size="small" row-key="windowTradingDays" :columns="driftColumns" :data-source="driftRows" :pagination="false" :scroll="{ x: 880 }">
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'windowTradingDays'">近 {{ record.windowTradingDays }} 日</template>
          <template v-else-if="column.dataIndex === 'period'">{{ record.startDate || '--' }} 至 {{ record.endDate || '--' }}</template>
          <template v-else-if="['fillRatePct', 'sellWinRatePct', 'returnPct', 'maxDrawdownPct'].includes(column.dataIndex)">{{ formatPct(record[column.dataIndex]) }}</template>
          <template v-else-if="column.dataIndex === 'profitLossRatio'">{{ record.profitLossRatio == null ? '--' : Number(record.profitLossRatio).toFixed(2) }}</template>
        </template>
      </a-table>
    </section>

    <a-tabs v-model:activeKey="activeTab" class="monitor-tabs">
      <a-tab-pane key="alerts" :tab="`告警 ${openAlertCount}`">
        <a-table size="small" row-key="alertId" :loading="loading" :columns="alertColumns" :data-source="overview.alerts" :pagination="{ pageSize: 10 }" :scroll="{ x: 1050 }">
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'severity'"><a-tag :color="severityColor(record.severity)">{{ severityName(record.severity) }}</a-tag></template>
            <template v-else-if="column.dataIndex === 'alertStatus'"><a-badge :status="alertStatusColor(record.alertStatus)" :text="alertStatusName(record.alertStatus)" /></template>
            <template v-else-if="column.dataIndex === 'action'">
              <a-button v-if="record.alertStatus === 'OPEN'" type="link" size="small" v-privilege="'quant:monitor:update'" @click="openAcknowledge(record)">确认</a-button>
              <span v-else>--</span>
            </template>
          </template>
          <template #emptyText><a-empty description="暂无告警" /></template>
        </a-table>
      </a-tab-pane>

      <a-tab-pane key="strategies" tab="策略生命周期">
        <a-table size="small" row-key="lifecycleId" :columns="strategyColumns" :data-source="overview.strategies" :pagination="false" :scroll="{ x: 920 }">
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'strategyScope'">{{ record.strategyScope === 'CUSTOM' ? '自定义策略' : '因子版本' }}</template>
            <template v-else-if="column.dataIndex === 'strategyState'"><a-tag :color="stateColor(record.strategyState)">{{ stateName(record.strategyState) }}</a-tag></template>
            <template v-else-if="column.dataIndex === 'action'">
              <a-button type="link" size="small" :disabled="record.strategyState === 'RETIRED'" v-privilege="'quant:monitor:strategy'" @click="openState(record)">变更状态</a-button>
            </template>
          </template>
        </a-table>
      </a-tab-pane>

      <a-tab-pane key="reports" tab="周报与月报">
        <a-table size="small" row-key="reportId" :columns="reportColumns" :data-source="overview.reports" :pagination="{ pageSize: 10 }">
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'reportType'">{{ record.reportType === 'WEEKLY' ? '周报' : '月报' }}</template>
            <template v-else-if="column.dataIndex === 'overallStatus'"><a-tag :color="record.overallStatus === 'OPEN' ? 'success' : 'error'">{{ record.overallStatus }}</a-tag></template>
          </template>
        </a-table>
      </a-tab-pane>

      <a-tab-pane key="audits" tab="审计记录">
        <a-table size="small" row-key="auditId" :columns="auditColumns" :data-source="overview.audits" :pagination="{ pageSize: 10 }" :scroll="{ x: 900 }" />
      </a-tab-pane>
    </a-tabs>

    <a-drawer :open="policyVisible" width="520" title="监控参数" @close="policyVisible = false">
      <a-form :model="policyForm" :label-col="{ span: 10 }">
        <a-form-item label="数据最多落后交易日"><a-input-number v-model:value="policyForm.maxStaleTradingDays" :min="0" :max="20" /></a-form-item>
        <a-form-item label="最低数据完整率"><a-input-number v-model:value="policyForm.minCompleteRatioPct" :min="0" :max="100" addon-after="%" /></a-form-item>
        <a-form-item label="连续任务失败阈值"><a-input-number v-model:value="policyForm.taskFailureThreshold" :min="1" :max="20" addon-after="次" /></a-form-item>
        <a-form-item label="单日亏损上限"><a-input-number v-model:value="policyForm.maxDailyLossPct" :min="0.01" :max="100" addon-after="%" /></a-form-item>
        <a-form-item label="最大回撤上限"><a-input-number v-model:value="policyForm.maxDrawdownPct" :min="0.01" :max="100" addon-after="%" /></a-form-item>
        <a-form-item label="连续亏损阈值"><a-input-number v-model:value="policyForm.maxConsecutiveLosses" :min="1" :max="100" addon-after="笔" /></a-form-item>
        <a-form-item label="启用统一阈值"><a-switch v-model:checked="policyForm.enabledFlag" /></a-form-item>
        <a-form-item label="修改原因" required><a-textarea v-model:value="policyForm.operationReason" :rows="3" maxlength="500" /></a-form-item>
      </a-form>
      <div class="drawer-footer"><a-button @click="policyVisible = false">取消</a-button><a-button type="primary" :loading="saving" @click="savePolicy">保存</a-button></div>
    </a-drawer>

    <a-modal v-model:open="stateVisible" title="变更策略状态" :confirm-loading="saving" @ok="saveState">
      <a-form :model="stateForm" :label-col="{ span: 6 }">
        <a-form-item label="策略"><strong>{{ stateForm.strategyName }}</strong></a-form-item>
        <a-form-item label="目标状态" required><a-select v-model:value="stateForm.strategyState" :options="stateOptions" /></a-form-item>
        <a-form-item label="变更原因" required><a-textarea v-model:value="stateForm.reason" :rows="3" maxlength="500" /></a-form-item>
      </a-form>
    </a-modal>

    <a-modal v-model:open="ackVisible" title="确认告警" :confirm-loading="saving" @ok="acknowledge">
      <p class="modal-alert-title">{{ ackForm.title }}</p>
      <a-textarea v-model:value="ackForm.note" :rows="3" maxlength="500" placeholder="填写确认说明" />
    </a-modal>
  </main>
</template>

<script setup>
  import { computed, onMounted, reactive, ref } from 'vue';
  import { message } from 'ant-design-vue';
  import {
    ApiOutlined, CheckCircleOutlined, DatabaseOutlined, DeploymentUnitOutlined, DownOutlined, FileTextOutlined,
    ReloadOutlined, SettingOutlined, StopOutlined, SyncOutlined, WalletOutlined,
  } from '@ant-design/icons-vue';
  import { quantMonitorApi } from '/@/api/business/quant/quant-monitor-api';
  import { smartSentry } from '/@/lib/smart-sentry';

  const emptyOverview = () => ({
    riskGate: { buyAllowed: true, gateStatus: 'OPEN', reasons: [] }, policy: {},
    dataHealth: { staleTradingDays: 0, qualityTotalCount: 0, completeCount: 0, completeRatioPct: 0 },
    taskHealth: { consecutiveFailures: 0 },
    accountHealth: { accountPresent: false, totalEquity: 0, dailyReturnPct: 0, maxDrawdownPct: 0, consecutiveLosses: 0, totalPositionPct: 0 },
    drift20: { windowTradingDays: 20, orderCount: 0, filledOrderCount: 0, fillRatePct: 0, completedSellCount: 0, sellWinRatePct: 0, returnPct: 0, maxDrawdownPct: 0 },
    drift60: { windowTradingDays: 60, orderCount: 0, filledOrderCount: 0, fillRatePct: 0, completedSellCount: 0, sellWinRatePct: 0, returnPct: 0, maxDrawdownPct: 0 },
    strategies: [], alerts: [], reports: [], audits: [], dataSources: [], industryConcentrationStatus: '',
  });
  const overview = reactive(emptyOverview());
  const loading = ref(false);
  const saving = ref(false);
  const activeTab = ref('alerts');
  const policyVisible = ref(false);
  const stateVisible = ref(false);
  const ackVisible = ref(false);
  const policyForm = reactive({});
  const stateForm = reactive({});
  const ackForm = reactive({});
  const activeStrategyCount = computed(() => overview.strategies.filter((item) => ['PAPER', 'ACTIVE'].includes(item.strategyState)).length);
  const openAlertCount = computed(() => overview.alerts.filter((item) => item.alertStatus !== 'RESOLVED').length);
  const driftRows = computed(() => [overview.drift20, overview.drift60]);
  const primaryDataSource = computed(() => (overview.dataSources || []).find((item) => item.sourceCode === 'AKSHARE') || (overview.dataSources || [])[0]);
  const sourceHealthText = computed(() => {
    const item = primaryDataSource.value || {};
    if (item.lastError) return `${item.lastOperation || '请求'}失败${item.consecutiveFailures ? ' ' + item.consecutiveFailures + '次' : ''}：${item.lastError}`;
    if (item.lastSuccessTime) return `最近成功 ${formatTime(item.lastSuccessTime)} · ${item.note || '状态正常'}`;
    return item.note || '尚未发起数据源健康检查';
  });
  const stateOptions = ['TESTING', 'PAPER', 'ACTIVE', 'PAUSED', 'RETIRED'].map((value) => ({ label: stateName(value), value }));

  const alertColumns = [
    { title: '级别', dataIndex: 'severity', width: 90 }, { title: '类型', dataIndex: 'alertType', width: 90, customRender: ({ text }) => typeName(text) },
    { title: '告警内容', dataIndex: 'content', width: 390 }, { title: '状态', dataIndex: 'alertStatus', width: 110 },
    { title: '次数', dataIndex: 'occurrenceCount', width: 70 }, { title: '最近发生', dataIndex: 'lastOccurrenceTime', width: 170 },
    { title: '操作', dataIndex: 'action', width: 80, fixed: 'right' },
  ];
  const strategyColumns = [
    { title: '策略', dataIndex: 'strategyName', width: 220 }, { title: '类型', dataIndex: 'strategyScope', width: 110 },
    { title: '状态', dataIndex: 'strategyState', width: 100 }, { title: '状态原因', dataIndex: 'stateReason' },
    { title: '变更时间', dataIndex: 'stateChangedTime', width: 170 }, { title: '操作', dataIndex: 'action', width: 100, fixed: 'right' },
  ];
  const reportColumns = [
    { title: '类型', dataIndex: 'reportType', width: 80 }, { title: '期间', width: 220, customRender: ({ record }) => `${record.periodStart} 至 ${record.periodEnd}` },
    { title: '门禁状态', dataIndex: 'overallStatus', width: 110 }, { title: '生成时摘要', dataIndex: 'summary' }, { title: '生成时间', dataIndex: 'createTime', width: 170 },
  ];
  const auditColumns = [
    { title: '操作', dataIndex: 'operationType', width: 190 }, { title: '对象', dataIndex: 'targetType', width: 150 },
    { title: '原因', dataIndex: 'operationReason' }, { title: '操作人', dataIndex: 'operatorId', width: 100 }, { title: '时间', dataIndex: 'createTime', width: 170 },
  ];
  const driftColumns = [
    { title: '窗口', dataIndex: 'windowTradingDays', width: 90 }, { title: '期间', dataIndex: 'period', width: 220 },
    { title: '订单', dataIndex: 'orderCount', width: 80, align: 'right' }, { title: '已成交', dataIndex: 'filledOrderCount', width: 80, align: 'right' },
    { title: '成交率', dataIndex: 'fillRatePct', width: 90, align: 'right' }, { title: '完成卖出', dataIndex: 'completedSellCount', width: 90, align: 'right' },
    { title: '卖出胜率', dataIndex: 'sellWinRatePct', width: 95, align: 'right' }, { title: '盈亏比', dataIndex: 'profitLossRatio', width: 85, align: 'right' },
    { title: '窗口收益', dataIndex: 'returnPct', width: 95, align: 'right' }, { title: '最大回撤', dataIndex: 'maxDrawdownPct', width: 95, align: 'right' },
  ];

  async function loadOverview() {
    loading.value = true;
    try { applyOverview((await quantMonitorApi.overview()).data); }
    catch (error) { smartSentry.captureError(error); }
    finally { loading.value = false; }
  }
  function applyOverview(data) { Object.assign(overview, emptyOverview(), data || {}); }
  function openPolicy() { Object.assign(policyForm, overview.policy, { operationReason: '' }); policyVisible.value = true; }
  async function savePolicy() {
    if (!policyForm.operationReason?.trim()) return message.warning('请填写修改原因');
    saving.value = true;
    try { applyOverview((await quantMonitorApi.savePolicy({ ...policyForm, operationReason: policyForm.operationReason.trim() })).data); policyVisible.value = false; message.success('监控参数已保存并重新评估'); }
    finally { saving.value = false; }
  }
  function openState(record) { Object.assign(stateForm, { strategyScope: record.strategyScope, strategyRefId: record.strategyRefId, strategyName: record.strategyName, strategyState: record.strategyState, reason: '' }); stateVisible.value = true; }
  async function saveState() {
    if (!stateForm.reason?.trim()) return message.warning('请填写状态变更原因');
    saving.value = true;
    try { applyOverview((await quantMonitorApi.changeStrategyState({ ...stateForm, reason: stateForm.reason.trim() })).data); stateVisible.value = false; message.success('策略状态已变更'); }
    finally { saving.value = false; }
  }
  function openAcknowledge(record) { Object.assign(ackForm, { alertId: record.alertId, title: record.content, note: '' }); ackVisible.value = true; }
  async function acknowledge() {
    if (!ackForm.note?.trim()) return message.warning('请填写确认说明');
    saving.value = true;
    try { applyOverview((await quantMonitorApi.acknowledgeAlert({ alertId: ackForm.alertId, note: ackForm.note.trim() })).data); ackVisible.value = false; message.success('告警已确认'); }
    finally { saving.value = false; }
  }
  async function generateReport({ key }) { applyOverview((await quantMonitorApi.generateReport({ reportType: key })).data); activeTab.value = 'reports'; message.success(key === 'WEEKLY' ? '周报快照已生成' : '月报快照已生成'); }

  function formatTime(value) { return value ? String(value).replace('T', ' ') : '--'; }
  function formatPct(value) { return `${Number(value || 0).toFixed(2)}%`; }
  function signedPct(value) { const number = Number(value || 0); return `${number > 0 ? '+' : ''}${number.toFixed(2)}%`; }
  function formatMoney(value) { return `¥${Number(value || 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`; }
  function typeName(value) { return ({ DATA: '数据', TASK: '任务', ACCOUNT: '账户', STRATEGY: '策略' })[value] || value || '--'; }
  function severityName(value) { return ({ INFO: '提示', WARNING: '警告', CRITICAL: '严重' })[value] || value; }
  function severityColor(value) { return ({ INFO: 'blue', WARNING: 'orange', CRITICAL: 'red' })[value] || 'default'; }
  function alertStatusName(value) { return ({ OPEN: '待确认', ACKNOWLEDGED: '已确认', RESOLVED: '已恢复' })[value] || value; }
  function alertStatusColor(value) { return ({ OPEN: 'error', ACKNOWLEDGED: 'warning', RESOLVED: 'success' })[value] || 'default'; }
  function stateName(value) { return ({ TESTING: '测试中', PAPER: '模拟验证', ACTIVE: '运行中', PAUSED: '已暂停', RETIRED: '已停用' })[value] || value; }
  function stateColor(value) { return ({ TESTING: 'blue', PAPER: 'cyan', ACTIVE: 'green', PAUSED: 'orange', RETIRED: 'default' })[value] || 'default'; }
  function taskStatusName(value) { return ({ RUNNING: '执行中', SUCCESS: '成功', PARTIAL_SUCCESS: '部分成功', FAILED: '失败' })[value] || '暂无任务'; }
  function sourceStatusName(value) { return ({ UP: '正常', DOWN: '异常', DISABLED: '未启用', UNKNOWN: '未知' })[value] || '未知'; }
  function sourceStatusClass(value) { return ({ UP: 'source-up', DOWN: 'source-down', DISABLED: 'source-disabled' })[value] || 'source-unknown'; }
  function formatLatency(value) { return value == null ? '--ms' : `${Number(value).toFixed(0)}ms`; }
  onMounted(loadOverview);
</script>

<style scoped lang="less">
  .monitor-page { min-height: 100%; padding: 18px 20px 28px; background: #f5f7f9; color: #1f2329; }
  .page-head { display: flex; align-items: center; justify-content: space-between; gap: 16px; margin-bottom: 14px; }
  .page-head h1 { margin: 0; font-size: 24px; line-height: 1.35; letter-spacing: 0; }
  .page-head p { margin: 3px 0 0; color: #707780; font-size: 13px; }
  .head-actions { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
  .gate-band { min-height: 96px; display: flex; align-items: center; gap: 16px; padding: 18px 22px; border: 1px solid; background: #fff; }
  .gate-open { border-color: #a7d8c2; box-shadow: inset 4px 0 #168f63; }
  .gate-blocked { border-color: #efb1b5; box-shadow: inset 4px 0 #cf1322; }
  .gate-icon { width: 44px; height: 44px; display: grid; place-items: center; font-size: 29px; color: #168f63; }
  .gate-blocked .gate-icon { color: #cf1322; }
  .gate-band > div:nth-child(2) { min-width: 0; display: flex; flex: 1; flex-direction: column; }
  .gate-band span, .gate-band small { color: #707780; }
  .gate-band strong { margin: 2px 0; font-size: 21px; letter-spacing: 0; }
  .gate-reason { margin-top: 10px; }
  .health-grid { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 12px; margin: 14px 0; }
  .health-item { min-width: 0; border-radius: 6px; }
  .health-item :deep(.ant-card-head-title) { display: flex; align-items: center; gap: 7px; font-size: 14px; }
  .health-item :deep(.ant-card-body) { min-height: 118px; display: flex; flex-direction: column; gap: 5px; }
  .health-item strong { font-size: 20px; letter-spacing: 0; }
  .health-item span { color: #424852; }
  .health-item small { margin-top: auto; color: #707780; line-height: 1.45; overflow-wrap: anywhere; }
  .source-health { border-top: 3px solid #8c8c8c; }
  .source-up { border-top-color: #168f63; }
  .source-down { border-top-color: #cf1322; }
  .source-disabled { border-top-color: #8c8c8c; }
  .monitor-tabs { padding: 0 16px 16px; border: 1px solid #e4e7eb; background: #fff; }
  .drift-band { margin-bottom: 14px; padding: 14px 16px 16px; border: 1px solid #e4e7eb; background: #fff; }
  .section-head { display: flex; align-items: baseline; justify-content: space-between; gap: 12px; margin-bottom: 10px; }
  .section-head h2 { margin: 0; font-size: 16px; letter-spacing: 0; }
  .section-head span { color: #707780; font-size: 12px; }
  .drawer-footer { position: absolute; right: 0; bottom: 0; width: 100%; display: flex; justify-content: flex-end; gap: 8px; padding: 10px 16px; border-top: 1px solid #e9e9e9; background: #fff; }
  .modal-alert-title { padding: 10px 12px; border-left: 3px solid #d46b08; background: #fff7e6; overflow-wrap: anywhere; }
  @media (max-width: 1300px) { .health-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); } }
  @media (max-width: 1100px) { .health-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
  @media (max-width: 720px) {
    .monitor-page { padding: 12px; }
    .page-head { align-items: flex-start; flex-direction: column; }
    .head-actions { width: 100%; }
    .gate-band { align-items: flex-start; padding: 16px; }
    .health-grid { grid-template-columns: 1fr; }
    .monitor-tabs { padding: 0 10px 10px; }
  }
</style>
