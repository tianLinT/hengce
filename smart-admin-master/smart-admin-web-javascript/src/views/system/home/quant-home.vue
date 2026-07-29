<template>
  <main class="quant-home">
    <header class="workspace-header">
      <div>
        <span class="kicker">QUANT WORKSPACE</span>
        <h1>{{ greeting }}，这里是衡策量化工作台</h1>
        <p>{{ todayLabel }} · 聚合账户、市场与策略运行状态</p>
      </div>
      <div class="header-actions">
        <div><span>当前策略</span><strong>{{ activeVersion?.versionName || '当前配置' }}</strong></div>
        <a-tooltip title="刷新工作台数据"><a-button :loading="loading" @click="loadDashboard"><ReloadOutlined /></a-button></a-tooltip>
      </div>
    </header>

    <section class="index-strip">
      <div class="strip-label"><StockOutlined /><strong>主要指数</strong><small>{{ formatTime(marketQuoteTime) }}</small></div>
      <div v-if="indexQuotes.length" class="index-list">
        <article v-for="item in indexQuotes.slice(0, 6)" :key="item.code">
          <div><strong>{{ item.name }}</strong><small>{{ item.code }}</small></div>
          <span>{{ formatNumber(item.lastPrice) }}</span>
          <b :class="profitClass(item.changePct)">{{ signedPct(item.changePct) }}</b>
        </article>
      </div>
      <a-empty v-else :image="simpleImage" description="暂无指数行情" />
    </section>

    <section class="metric-grid">
      <article v-for="item in summaryMetrics" :key="item.label" class="metric-item">
        <div class="metric-icon" :class="item.tone"><component :is="item.icon" /></div>
        <div><span>{{ item.label }}</span><strong :class="item.valueClass">{{ item.value }}</strong><small>{{ item.note }}</small></div>
      </article>
    </section>

    <section class="main-grid">
      <div class="panel positions-panel">
        <PanelHeading title="持仓观察" description="按当前行情汇总现有股票与基金持仓" link-text="进入个股决策" @go="go('/quant/decision')" />
        <a-table size="small" row-key="positionId" :columns="positionColumns" :data-source="positionRows" :pagination="false" :loading="loading" :scroll="{ x: 720 }">
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'security'"><strong>{{ record.securityName }}</strong><small class="security-code">{{ record.symbol }}</small></template>
            <template v-else-if="column.dataIndex === 'currentPrice'">{{ formatNumber(record.currentPrice) }}</template>
            <template v-else-if="column.dataIndex === 'marketValue'">{{ formatMoney(record.marketValue) }}</template>
            <template v-else-if="column.dataIndex === 'profitAmount'"><span :class="profitClass(record.profitAmount)">{{ signedMoney(record.profitAmount) }}</span></template>
            <template v-else-if="column.dataIndex === 'profitPct'"><span :class="profitClass(record.profitPct)">{{ signedPct(record.profitPct) }}</span></template>
            <template v-else-if="column.dataIndex === 'positionPct'">{{ formatPct(record.positionPct) }}</template>
          </template>
          <template #emptyText><a-empty :image="simpleImage" description="尚未录入持仓" /></template>
        </a-table>
      </div>

      <aside class="panel risk-panel">
        <PanelHeading title="运行与风控" description="盘前先确认数据、任务和买入闸门" link-text="查看监控" @go="go('/quant/monitor')" />
        <div class="risk-gate" :class="riskGateClass">
          <component :is="monitor.riskGate?.buyAllowed ? CheckCircleFilled : StopFilled" />
          <div><span>新增买入闸门</span><strong>{{ riskGateText }}</strong><small>{{ monitor.riskGate?.reasons?.[0]?.message || '当前未发现阻断条件' }}</small></div>
        </div>
        <div class="health-list">
          <div><span>行情数据完整度</span><strong>{{ formatPct(monitor.dataHealth?.completeRatioPct) }}</strong><small>最新交易日 {{ monitor.dataHealth?.latestQuoteDate || '--' }}</small></div>
          <div><span>最近同步任务</span><strong>{{ taskStatusName(monitor.taskHealth?.latestTaskStatus) }}</strong><small>{{ monitor.taskHealth?.latestTaskMessage || '暂无同步记录' }}</small></div>
          <div><span>开放告警</span><strong>{{ openAlerts.length }}</strong><small>{{ openAlerts[0]?.title || '当前没有待处理告警' }}</small></div>
        </div>
      </aside>
    </section>

    <section class="panel quick-panel">
      <PanelHeading title="常用工作入口" description="按研究、验证、执行和监控流程快速进入" />
      <div class="quick-grid">
        <button v-for="item in quickEntries" :key="item.path" type="button" @click="go(item.path)">
          <span class="quick-icon"><component :is="item.icon" /></span>
          <span><strong>{{ item.title }}</strong><small>{{ item.description }}</small></span>
          <ArrowRightOutlined />
        </button>
      </div>
    </section>

    <section class="panel alert-panel">
      <PanelHeading title="最近风险提醒" description="优先处理未解决的运行和账户异常" />
      <div v-if="openAlerts.length" class="alert-list">
        <article v-for="item in openAlerts.slice(0, 4)" :key="item.alertId">
          <a-tag :color="severityColor(item.severity)">{{ severityName(item.severity) }}</a-tag>
          <div><strong>{{ item.title }}</strong><p>{{ item.content }}</p></div>
          <time>{{ formatTime(item.lastOccurrenceTime) }}</time>
        </article>
      </div>
      <a-empty v-else :image="simpleImage" description="当前没有未解决风险提醒" />
    </section>
  </main>
</template>

<script setup>
  import { computed, defineComponent, h, onActivated, onMounted, reactive, ref } from 'vue';
  import { useRouter } from 'vue-router';
  import { Button, Empty } from 'ant-design-vue';
  import { ArrowRightOutlined, CheckCircleFilled, DashboardOutlined, FundOutlined, LineChartOutlined, ReloadOutlined, SafetyCertificateOutlined, SearchOutlined, SettingOutlined, StarOutlined, StockOutlined, StopFilled } from '@ant-design/icons-vue';
  import { quantApi } from '/@/api/business/quant/quant-api';
  import { quantDecisionApi } from '/@/api/business/quant/quant-decision-api';
  import { quantMonitorApi } from '/@/api/business/quant/quant-monitor-api';
  import { useUserStore } from '/@/store/modules/system/user';

  const PanelHeading = defineComponent({
    props: { title: String, description: String, linkText: String },
    emits: ['go'],
    setup(props, { emit }) {
      return () => h('div', { class: 'panel-heading' }, [
        h('div', [h('h2', props.title), h('p', props.description)]),
        props.linkText ? h(Button, { type: 'link', onClick: () => emit('go') }, { default: () => [props.linkText, h(ArrowRightOutlined)] }) : null,
      ]);
    },
  });

  const router = useRouter();
  const userStore = useUserStore();
  const simpleImage = Empty.PRESENTED_IMAGE_SIMPLE;
  const loading = ref(false);
  const pageMounted = ref(false);
  const lastUpdated = ref('');
  const indexQuotes = ref([]);
  const strategyVersions = ref([]);
  const watchlistGroups = ref([]);
  const portfolio = reactive({ setting: {}, positions: [], totalPositionAmount: 0, totalMarketValue: 0, totalProfitAmount: 0, totalProfitPct: 0, totalPositionPct: 0 });
  const monitor = reactive({ riskGate: null, dataHealth: {}, taskHealth: {}, accountHealth: {}, strategies: [], alerts: [] });
  const greeting = computed(() => userStore.actualName || userStore.loginName || '你好');
  const todayLabel = new Intl.DateTimeFormat('zh-CN', { year: 'numeric', month: 'long', day: 'numeric', weekday: 'long' }).format(new Date());
  const activeVersion = computed(() => strategyVersions.value.find((item) => item.activeFlag));
  const marketQuoteTime = computed(() => indexQuotes.value[0]?.quoteTime || lastUpdated.value);
  const positionRows = computed(() => [...(portfolio.positions || [])].sort((a, b) => Number(b.marketValue || 0) - Number(a.marketValue || 0)).slice(0, 6));
  const watchlistItemCount = computed(() => watchlistGroups.value.reduce((sum, item) => sum + Number(item.itemCount || 0), 0));
  const openAlerts = computed(() => (monitor.alerts || []).filter((item) => item.alertStatus !== 'RESOLVED'));
  const riskGateClass = computed(() => monitor.riskGate ? (monitor.riskGate.buyAllowed ? 'gate-open' : 'gate-blocked') : 'gate-unknown');
  const riskGateText = computed(() => !monitor.riskGate ? '监控数据暂不可用' : monitor.riskGate.buyAllowed ? '允许新增买入' : '暂停新增买入');
  const summaryMetrics = computed(() => [
    { label: '账户总资金', value: formatMoney(portfolio.setting?.totalCapital), note: `已投入 ${formatMoney(portfolio.totalPositionAmount)}`, icon: FundOutlined, tone: 'red' },
    { label: '当前持仓市值', value: formatMoney(portfolio.totalMarketValue), note: `${portfolio.positions?.length || 0} 个持仓标的`, icon: StockOutlined, tone: 'blue' },
    { label: '持仓盈亏', value: signedMoney(portfolio.totalProfitAmount), note: `收益率 ${signedPct(portfolio.totalProfitPct)}`, icon: LineChartOutlined, tone: 'gold', valueClass: profitClass(portfolio.totalProfitAmount) },
    { label: '账户总仓位', value: formatPct(portfolio.totalPositionPct), note: `上限 ${formatPct(portfolio.setting?.maxTotalPositionPct)}`, icon: SafetyCertificateOutlined, tone: 'green' },
    { label: '自选标的', value: String(watchlistItemCount.value), note: `${watchlistGroups.value.length} 个自选分组`, icon: StarOutlined, tone: 'orange' },
  ]);
  const quickEntries = [
    { title: '个股决策', description: '持仓、评分、买卖建议与回测', path: '/quant/decision', icon: DashboardOutlined },
    { title: '行情分析', description: '指数、板块、资金流与大事件', path: '/quant/analysis', icon: FundOutlined },
    { title: '我的自选', description: '维护关注股票和基金分组', path: '/quant/watchlist', icon: StarOutlined },
    { title: '标的中心', description: '检索标的并检查K线数据', path: '/quant/security', icon: SearchOutlined },
    { title: '因子配置', description: '管理权重、阈值和策略版本', path: '/quant/factor-config', icon: SettingOutlined },
    { title: '运行监控', description: '数据质量、告警与风险闸门', path: '/quant/monitor', icon: SafetyCertificateOutlined },
  ];
  const positionColumns = [
    { title: '标的', dataIndex: 'security', width: 180 }, { title: '现价', dataIndex: 'currentPrice', width: 95, align: 'right' },
    { title: '市值', dataIndex: 'marketValue', width: 120, align: 'right' }, { title: '浮动盈亏', dataIndex: 'profitAmount', width: 115, align: 'right' },
    { title: '收益率', dataIndex: 'profitPct', width: 95, align: 'right' }, { title: '仓位', dataIndex: 'positionPct', width: 90, align: 'right' },
  ];

  async function loadDashboard() {
    loading.value = true;
    const results = await Promise.allSettled([quantDecisionApi.getOverview(false), quantApi.getIndexQuotes(), quantDecisionApi.listStrategyVersions(), quantApi.listWatchlistGroups(), quantMonitorApi.overview()]);
    if (results[0].status === 'fulfilled') Object.assign(portfolio, results[0].value.data || {});
    if (results[1].status === 'fulfilled') indexQuotes.value = results[1].value.data || [];
    if (results[2].status === 'fulfilled') strategyVersions.value = results[2].value.data || [];
    if (results[3].status === 'fulfilled') watchlistGroups.value = results[3].value.data || [];
    if (results[4].status === 'fulfilled') Object.assign(monitor, results[4].value.data || {});
    lastUpdated.value = new Date().toISOString();
    loading.value = false;
  }
  function go(path) { router.push(path); }
  function numeric(value) { return Number(value || 0); }
  function formatMoney(value) { return value == null ? '--' : `¥${numeric(value).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`; }
  function signedMoney(value) { if (value == null) return '--'; const number = numeric(value); return `${number > 0 ? '+' : ''}¥${number.toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`; }
  function formatPct(value) { return value == null ? '--' : `${numeric(value).toFixed(2)}%`; }
  function signedPct(value) { if (value == null) return '--'; const number = numeric(value); return `${number > 0 ? '+' : ''}${number.toFixed(2)}%`; }
  function formatNumber(value) { return value == null ? '--' : numeric(value).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 }); }
  function profitClass(value) { const number = numeric(value); return number > 0 ? 'is-up' : number < 0 ? 'is-down' : 'is-flat'; }
  function formatTime(value) { return value ? String(value).replace('T', ' ').slice(0, 16) : '等待行情更新'; }
  function taskStatusName(value) { return ({ SUCCESS: '同步正常', RUNNING: '同步中', FAILED: '同步失败', PARTIAL_SUCCESS: '部分成功' }[value] || '暂无记录'); }
  function severityName(value) { return ({ CRITICAL: '严重', HIGH: '高', MEDIUM: '中', LOW: '低' }[value] || value || '提醒'); }
  function severityColor(value) { return ({ CRITICAL: 'error', HIGH: 'volcano', MEDIUM: 'orange', LOW: 'blue' }[value] || 'default'); }
  onMounted(async () => { await loadDashboard(); pageMounted.value = true; });
  onActivated(() => { if (pageMounted.value) loadDashboard(); });
</script>

<style scoped lang="less">
  .quant-home { min-height: 100%; padding: 20px 24px 36px; background: #f4f6f8; color: #20242a; }
  .workspace-header { min-height: 112px; padding: 22px 24px; border-top: 4px solid #c61f2f; background: #fff; display: flex; align-items: center; justify-content: space-between; gap: 24px; }
  .kicker { color: #b42330; font-size: 11px; font-weight: 700; letter-spacing: 1.2px; }
  .workspace-header h1 { margin: 5px 0 4px; font-size: 24px; line-height: 1.35; letter-spacing: 0; }
  .workspace-header p { margin: 0; color: #7b828c; }
  .header-actions { display: flex; align-items: center; gap: 16px; }
  .header-actions > div { min-width: 190px; text-align: right; }
  .header-actions span, .header-actions strong { display: block; }
  .header-actions span { color: #89909a; font-size: 12px; }
  .header-actions strong { margin-top: 4px; overflow: hidden; font-size: 15px; text-overflow: ellipsis; white-space: nowrap; }
  .index-strip { min-height: 82px; border-top: 1px solid #edf0f3; background: #fff; display: grid; grid-template-columns: 150px minmax(0, 1fr); align-items: stretch; }
  .strip-label { padding: 17px 20px; border-right: 1px solid #edf0f3; display: flex; flex-direction: column; justify-content: center; }
  .strip-label > :deep(svg) { color: #b42330; font-size: 17px; }
  .strip-label strong { margin-top: 5px; } .strip-label small { margin-top: 2px; color: #9198a1; font-size: 11px; }
  .index-list { display: grid; grid-template-columns: repeat(6, minmax(140px, 1fr)); overflow-x: auto; }
  .index-list article { min-width: 140px; padding: 13px 16px; border-right: 1px solid #edf0f3; display: grid; grid-template-columns: 1fr auto; align-content: center; gap: 4px 10px; }
  .index-list article > div { min-width: 0; display: flex; flex-direction: column; }
  .index-list article > div strong { overflow: hidden; font-size: 13px; text-overflow: ellipsis; white-space: nowrap; }
  .index-list article small { color: #9aa0a8; font-size: 10px; }
  .index-list article > span { grid-row: span 2; align-self: center; font-size: 16px; font-weight: 700; }
  .index-list article > b { font-size: 12px; }
  .metric-grid { margin-top: 16px; display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 12px; }
  .metric-item { min-width: 0; min-height: 108px; padding: 17px 18px; border: 1px solid #e3e7eb; background: #fff; display: flex; align-items: center; gap: 14px; }
  .metric-icon { width: 42px; height: 42px; flex: 0 0 42px; border-radius: 6px; display: grid; place-items: center; font-size: 20px; }
  .metric-icon.red { color: #b42330; background: #fff0f1; } .metric-icon.blue { color: #1769aa; background: #eef6fc; } .metric-icon.gold { color: #a86400; background: #fff7e6; } .metric-icon.green { color: #1c7c54; background: #edf8f3; } .metric-icon.orange { color: #b54708; background: #fff4ed; }
  .metric-item > div:last-child { min-width: 0; display: flex; flex-direction: column; }
  .metric-item span { color: #79808a; font-size: 12px; } .metric-item strong { margin-top: 3px; overflow: hidden; font-size: 19px; text-overflow: ellipsis; white-space: nowrap; } .metric-item small { margin-top: 2px; overflow: hidden; color: #9aa0a8; text-overflow: ellipsis; white-space: nowrap; }
  .main-grid { margin-top: 16px; display: grid; grid-template-columns: minmax(0, 1.7fr) minmax(320px, 0.8fr); gap: 16px; }
  .panel { min-width: 0; border: 1px solid #e3e7eb; background: #fff; }
  :deep(.panel-heading) { min-height: 68px; padding: 14px 18px; border-bottom: 1px solid #edf0f3; display: flex; align-items: center; justify-content: space-between; gap: 18px; }
  :deep(.panel-heading h2) { margin: 0; font-size: 16px; letter-spacing: 0; } :deep(.panel-heading p) { margin: 3px 0 0; color: #8b929b; font-size: 12px; }
  .positions-panel :deep(.ant-table-thead > tr > th) { background: #fafbfc; color: #59616b; }
  .security-code { display: block; margin-top: 2px; color: #959ca5; font-size: 11px; }
  .risk-panel { padding-bottom: 15px; }
  .risk-gate { margin: 16px 16px 12px; padding: 16px; border-left: 4px solid; display: flex; align-items: flex-start; gap: 13px; }
  .risk-gate > :deep(svg) { margin-top: 2px; font-size: 22px; } .risk-gate > div { min-width: 0; display: flex; flex-direction: column; } .risk-gate span { font-size: 12px; opacity: .78; } .risk-gate strong { margin-top: 3px; font-size: 17px; } .risk-gate small { margin-top: 4px; line-height: 1.5; }
  .gate-open { border-color: #23815a; color: #176b49; background: #eef8f3; } .gate-blocked { border-color: #c41f30; color: #a41625; background: #fff0f1; } .gate-unknown { border-color: #8a919a; color: #606871; background: #f4f5f6; }
  .health-list { padding: 0 16px; } .health-list > div { padding: 11px 2px; border-bottom: 1px solid #edf0f3; display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: 2px 12px; } .health-list > div:last-child { border-bottom: 0; }
  .health-list span { color: #68717b; } .health-list strong { font-size: 15px; } .health-list small { grid-column: 1 / -1; overflow: hidden; color: #959ca5; text-overflow: ellipsis; white-space: nowrap; }
  .quick-panel, .alert-panel { margin-top: 16px; }
  .quick-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); }
  .quick-grid button { min-width: 0; min-height: 94px; padding: 16px 18px; border: 0; border-right: 1px solid #edf0f3; border-bottom: 1px solid #edf0f3; background: #fff; color: inherit; cursor: pointer; display: grid; grid-template-columns: 38px minmax(0, 1fr) 16px; align-items: center; gap: 12px; text-align: left; }
  .quick-grid button:nth-child(3n) { border-right: 0; } .quick-grid button:nth-last-child(-n + 3) { border-bottom: 0; } .quick-grid button:hover { background: #faf6f6; }
  .quick-icon { width: 38px; height: 38px; border-radius: 6px; color: #b42330; background: #fff0f1; display: grid; place-items: center; font-size: 18px; }
  .quick-grid button > span:nth-child(2) { min-width: 0; display: flex; flex-direction: column; } .quick-grid strong, .quick-grid small { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; } .quick-grid small { margin-top: 3px; color: #8c939c; }
  .alert-list article { min-height: 72px; padding: 13px 18px; border-bottom: 1px solid #edf0f3; display: grid; grid-template-columns: 54px minmax(0, 1fr) 135px; align-items: start; gap: 12px; } .alert-list article:last-child { border-bottom: 0; }
  .alert-list p { margin: 4px 0 0; color: #777f89; line-height: 1.55; } .alert-list time { color: #969da6; font-size: 12px; text-align: right; }
  .is-up { color: #c41f30 !important; } .is-down { color: #16845b !important; } .is-flat { color: #59616b !important; }
  @media (max-width: 1280px) { .metric-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); } }
  @media (max-width: 980px) { .main-grid { grid-template-columns: 1fr; } .quick-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } .quick-grid button:nth-child(3n) { border-right: 1px solid #edf0f3; } .quick-grid button:nth-child(2n) { border-right: 0; } }
  @media (max-width: 700px) { .quant-home { padding: 12px; } .workspace-header { align-items: flex-start; flex-direction: column; } .header-actions { width: 100%; justify-content: space-between; } .header-actions > div { min-width: 0; text-align: left; } .index-strip { grid-template-columns: 1fr; } .strip-label { border-right: 0; border-bottom: 1px solid #edf0f3; } .metric-grid, .quick-grid { grid-template-columns: 1fr; } .quick-grid button { border-right: 0 !important; } .alert-list article { grid-template-columns: 54px minmax(0, 1fr); } .alert-list time { grid-column: 2; text-align: left; } }
</style>
