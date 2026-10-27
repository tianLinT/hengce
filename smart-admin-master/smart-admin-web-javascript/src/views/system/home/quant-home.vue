<template>
  <main class="quant-home quant-page-surface">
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
    <a-alert v-if="dashboardError" class="dashboard-error" type="warning" show-icon :message="dashboardError">
      <template #action><a-button size="small" @click="loadDashboard">重新加载</a-button></template>
    </a-alert>

    <section class="trade-status-rail">
      <article v-for="item in statusRail" :key="item.label" :class="item.tone">
        <span>{{ item.label }}</span>
        <strong>{{ item.value }}</strong>
        <small>{{ item.hint }}</small>
      </article>
    </section>

    <section class="today-playbook">
      <div class="playbook-main">
        <span>今日操作顺序</span>
        <h2>{{ deskFocus.title }}</h2>
        <p>{{ deskFocus.description }}</p>
      </div>
      <div class="playbook-actions">
        <button v-for="item in todayActions" :key="item.label" type="button" :class="item.tone" @click="go(item.path)">
          <span>{{ item.label }}</span>
          <strong>{{ item.value }}</strong>
          <small>{{ item.detail }}</small>
        </button>
      </div>
    </section>
    <section class="cockpit-grid">
      <article v-for="item in cockpitCards" :key="item.title" class="cockpit-card" :class="item.tone">
        <div class="cockpit-icon"><component :is="item.icon" /></div>
        <div class="cockpit-content">
          <span>{{ item.title }}</span>
          <strong>{{ item.value }}</strong>
          <small>{{ item.hint }}</small>
        </div>
        <a-button v-if="item.path" size="small" type="link" @click="go(item.path)">查看<ArrowRightOutlined /></a-button>
      </article>
    </section>

    <section class="section-title">
      <div>
        <span>01</span>
        <h2>今日市场</h2>
      </div>
      <p>先看指数温度和账户核心数据，再进入持仓和策略动作。</p>
    </section>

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

    <section class="metric-grid quant-kpi-grid">
      <article v-for="item in summaryMetrics" :key="item.label" class="metric-item quant-kpi-card">
        <div class="metric-icon" :class="item.tone"><component :is="item.icon" /></div>
        <div><span>{{ item.label }}</span><strong :class="item.valueClass">{{ item.value }}</strong><small>{{ item.note }}</small></div>
      </article>
    </section>

    <section class="main-grid">
      <div class="panel positions-panel">
        <PanelHeading title="我的持仓" description="按当前行情汇总现有股票与基金持仓" link-text="进入个股决策" @go="go('/quant/decision')" />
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
        <PanelHeading title="风险提醒" description="买入闸门、开放告警和需要优先处理的异常" link-text="查看监控" @go="go('/quant/monitor')" />
        <div class="risk-gate" :class="riskGateClass">
          <component :is="monitor.riskGate?.buyAllowed ? CheckCircleFilled : StopFilled" />
          <div><span>新增买入闸门</span><strong>{{ riskGateText }}</strong><small>{{ monitor.riskGate?.reasons?.[0]?.message || '当前未发现阻断条件' }}</small></div>
        </div>
        <div v-if="openAlerts.length" class="risk-alerts">
          <article v-for="item in openAlerts.slice(0, 3)" :key="item.alertId" :class="severityClass(item.severity)">
            <div class="risk-alert-badge">{{ severityName(item.severity) }}</div>
            <div class="risk-alert-content"><strong>{{ item.title }}</strong><small>{{ item.content || '暂无详情' }}</small></div>
          </article>
        </div>
        <a-empty v-else :image="simpleImage" description="当前没有未解决风险提醒" />
      </aside>
    </section>

    <section class="panel quick-panel">
      <PanelHeading title="快捷入口" description="按研究、验证、执行和监控流程快速进入" />
      <div class="quick-grid">
        <button v-for="item in quickEntries" :key="item.path" type="button" @click="go(item.path)">
          <span class="quick-icon"><component :is="item.icon" /></span>
          <span><strong>{{ item.title }}</strong><small>{{ item.description }}</small></span>
          <ArrowRightOutlined />
        </button>
      </div>
    </section>

    <section class="panel system-panel quant-card">
      <PanelHeading title="系统状态" description="行情数据、同步任务和告警状态，方便判断系统是否适合继续使用" link-text="打开运行监控" @go="go('/quant/monitor')" />
      <div class="system-grid quant-status-grid">
        <div class="system-card quant-status-card" :class="dataHealthLevel">
          <span><i></i>行情数据完整度</span>
          <strong>{{ formatPct(monitor.dataHealth?.completeRatioPct) }}</strong>
          <small>越接近 100% 越适合做研究和回测</small>
        </div>
        <div class="system-card quant-status-card" :class="latestQuoteLevel">
          <span><i></i>最新交易日</span>
          <strong>{{ monitor.dataHealth?.latestQuoteDate || '--' }}</strong>
          <small>日 K / 指标同步到的最近日期</small>
        </div>
        <div class="system-card quant-status-card" :class="taskHealthLevel">
          <span><i></i>最近同步任务</span>
          <strong>{{ taskStatusName(monitor.taskHealth?.latestTaskStatus) }}</strong>
          <small>{{ monitor.taskHealth?.latestTaskMessage || '暂无同步记录' }}</small>
        </div>
        <div class="system-card quant-status-card" :class="alertHealthLevel">
          <span><i></i>开放告警</span>
          <strong>{{ openAlerts.length }}</strong>
          <small>{{ openAlerts[0]?.title || '当前没有待处理告警' }}</small>
        </div>
      </div>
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
  const dashboardError = ref('');
  const pageMounted = ref(false);
  const lastUpdated = ref('');
  function dashboardCacheKey() {
    const userKey = userStore.employeeId || userStore.loginName || 'anonymous';
    return `quant-dashboard-cache-v1:${userKey}`;
  }
  let dashboardRequestVersion = 0;
  let lastDashboardLoadedAt = 0;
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
  const tradePhase = computed(() => getTradePhase(new Date()));
  const marketBreadth = computed(() => {
    const rows = indexQuotes.value || [];
    const up = rows.filter((item) => Number(item.changePct) > 0).length;
    const down = rows.filter((item) => Number(item.changePct) < 0).length;
    const avg = rows.length ? rows.reduce((sum, item) => sum + Number(item.changePct || 0), 0) / rows.length : 0;
    return { up, down, avg };
  });
  const marketMoodText = computed(() => {
    if (!indexQuotes.value.length) return '等待行情';
    if (marketBreadth.value.avg >= 0.6) return '市场偏热';
    if (marketBreadth.value.avg > 0.05) return '市场偏强';
    if (marketBreadth.value.avg <= -0.6) return '市场偏冷';
    if (marketBreadth.value.avg < -0.05) return '市场偏弱';
    return '市场震荡';
  });
  const dataHealthText = computed(() => {
    const ratio = Number(monitor.dataHealth?.completeRatioPct);
    if (!Number.isFinite(ratio)) return '待检查';
    if (ratio >= 90) return '健康';
    if (ratio >= 70) return '需关注';
    return '异常';
  });
  const deskFocus = computed(() => {
    if (dataHealthLevel.value === 'status-bad') return { title: '先暂停策略判断，优先修复数据', description: '数据完整度偏低时，候选池、回测和买入建议都可能失真，先进入运行监控处理同步/行情问题。' };
    if (monitor.riskGate?.buyAllowed === false) return { title: '新增买入闸门关闭，先处理阻断原因', description: monitor.riskGate?.reasons?.[0]?.message || '当前不适合继续新增买入，建议先查看风险闸门和持仓风险。' };
    if (openAlerts.value.length) return { title: '先处理开放告警，再做新标的筛选', description: `当前还有 ${openAlerts.value.length} 条未解决提醒，优先确认止损、减仓、数据异常或系统告警。` };
    if (tradePhase.value.name.includes('盘中')) return { title: '盘中以持仓风控和关键标的观察为主', description: '先看持仓风险和分时确认，再决定是否进入候选池做新增观察。' };
    if (tradePhase.value.name.includes('收盘')) return { title: '收盘后同步日 K，再做复盘和参数验证', description: '适合先确认最新交易日数据，再跑候选池、因子验证和形态复盘。' };
    return { title: '数据、持仓、候选按顺序检查', description: '先确认数据健康，再看持仓风险，最后进入候选池和研究页面做新机会筛选。' };
  });
  const todayActions = computed(() => [
    {
      label: '1 数据检查', value: dataHealthText.value,
      detail: `完整度 ${formatPct(monitor.dataHealth?.completeRatioPct)} · 最新 ${monitor.dataHealth?.latestQuoteDate || '--'}`,
      tone: dataHealthLevel.value === 'status-ok' ? 'ok' : dataHealthLevel.value === 'status-bad' ? 'bad' : 'warn', path: '/quant/monitor',
    },
    {
      label: '2 持仓风险', value: openAlerts.value.length ? `${openAlerts.value.length} 条待处理` : '暂无未解告警',
      detail: monitor.riskGate?.reasons?.[0]?.message || `仓位 ${formatPct(portfolio.totalPositionPct)} · 盈亏 ${signedPct(portfolio.totalProfitPct)}`,
      tone: openAlerts.value.length || monitor.riskGate?.buyAllowed === false ? 'bad' : 'ok', path: '/quant/decision',
    },
    {
      label: '3 候选研究', value: `${watchlistItemCount.value} 个观察`,
      detail: `策略 ${activeVersion.value?.versionName || '当前配置'} · 市场 ${marketMoodText.value}`,
      tone: marketBreadth.value.avg > 0 ? 'rise' : marketBreadth.value.avg < 0 ? 'fall' : 'neutral', path: '/quant/decision',
    },
  ]);
  const statusRail = computed(() => [
    { label: '交易时段', value: tradePhase.value.name, hint: tradePhase.value.hint, tone: tradePhase.value.tone },
    { label: '行情状态', value: indexQuotes.value.length ? '已接入' : '待刷新', hint: formatTime(marketQuoteTime.value), tone: indexQuotes.value.length ? 'ok' : 'warn' },
    { label: '风控闸门', value: riskGateText.value, hint: monitor.riskGate?.reasons?.[0]?.message || '当前未发现阻断条件', tone: monitor.riskGate?.buyAllowed === false ? 'bad' : 'ok' },
    { label: '数据健康', value: dataHealthText.value, hint: `完整度 ${formatPct(monitor.dataHealth?.completeRatioPct)}`, tone: dataHealthLevel.value.replace('status-', '') },
  ]);
  const cockpitCards = computed(() => [
    {
      title: '持仓风险',
      value: openAlerts.value.length ? `${openAlerts.value.length} 条提醒` : '风险平稳',
      hint: openAlerts.value[0]?.title || `当前仓位 ${formatPct(portfolio.totalPositionPct)}，继续关注止损和减仓提醒`,
      icon: SafetyCertificateOutlined,
      tone: openAlerts.value.length ? 'risk' : 'safe',
      path: '/quant/monitor',
    },
    {
      title: '今日候选',
      value: `${watchlistItemCount.value} 个观察`,
      hint: `策略版本：${activeVersion.value?.versionName || '当前配置'}，进入候选池继续扫描`,
      icon: DashboardOutlined,
      tone: 'brand',
      path: '/quant/decision',
    },
    {
      title: '市场温度',
      value: marketMoodText.value,
      hint: `主要指数上涨 ${marketBreadth.value.up} 个，下跌 ${marketBreadth.value.down} 个，均值 ${signedPct(marketBreadth.value.avg)}`,
      icon: StockOutlined,
      tone: marketBreadth.value.avg > 0 ? 'rise' : marketBreadth.value.avg < 0 ? 'fall' : 'neutral',
      path: '/quant/analysis',
    },
    {
      title: '数据健康',
      value: formatPct(monitor.dataHealth?.completeRatioPct),
      hint: `${taskStatusName(monitor.taskHealth?.latestTaskStatus)} · 最新交易日 ${monitor.dataHealth?.latestQuoteDate || '--'}`,
      icon: LineChartOutlined,
      tone: dataHealthLevel.value === 'status-ok' ? 'safe' : dataHealthLevel.value === 'status-bad' ? 'risk' : 'warn',
      path: '/quant/monitor',
    },
  ]);
  const dataHealthLevel = computed(() => {
    const ratio = Number(monitor.dataHealth?.completeRatioPct);
    if (!Number.isFinite(ratio)) return 'status-unknown';
    if (ratio >= 90) return 'status-ok';
    if (ratio >= 70) return 'status-warn';
    return 'status-bad';
  });
  const latestQuoteLevel = computed(() => monitor.dataHealth?.latestQuoteDate ? 'status-ok' : 'status-warn');
  const taskHealthLevel = computed(() => ({ SUCCESS: 'status-ok', RUNNING: 'status-warn', PARTIAL_SUCCESS: 'status-warn', FAILED: 'status-bad' }[monitor.taskHealth?.latestTaskStatus] || 'status-unknown'));
  const alertHealthLevel = computed(() => openAlerts.value.length ? 'status-warn' : 'status-ok');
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
    if (loading.value) return;
    const currentRequestVersion = ++dashboardRequestVersion;
    loading.value = true;
    dashboardError.value = '';
    try {
      // Local portfolio/strategy data renders first. Index and monitor endpoints
      // probe third-party data sources and must not hold the first screen open.
      const results = await Promise.allSettled([
        quantDecisionApi.getOverview(false),
        quantDecisionApi.listStrategyVersions(),
        quantApi.listWatchlistGroups(),
      ]);
      if (currentRequestVersion !== dashboardRequestVersion) return;
      if (results[0].status === 'fulfilled') Object.assign(portfolio, results[0].value.data || {});
      if (results[1].status === 'fulfilled') strategyVersions.value = results[1].value.data || [];
      if (results[2].status === 'fulfilled') watchlistGroups.value = results[2].value.data || [];
      const failedCount = results.filter((item) => item.status === 'rejected').length;
      dashboardError.value = failedCount ? `工作台有 ${failedCount} 项数据暂未更新，当前继续显示上一次结果。` : '';
      lastUpdated.value = new Date().toISOString();
      lastDashboardLoadedAt = Date.now();
      persistDashboardCache();
      // These requests are intentionally detached from the first-screen load.
      Promise.allSettled([quantApi.getIndexQuotes(), quantMonitorApi.overview()]).then((backgroundResults) => {
        if (currentRequestVersion !== dashboardRequestVersion) return;
        if (backgroundResults[0].status === 'fulfilled') indexQuotes.value = backgroundResults[0].value.data || [];
        if (backgroundResults[1].status === 'fulfilled') Object.assign(monitor, backgroundResults[1].value.data || {});
        const backgroundFailures = backgroundResults.filter((item) => item.status === 'rejected').length;
        if (backgroundFailures && !dashboardError.value) dashboardError.value = `行情或运行监控有 ${backgroundFailures} 项数据暂未更新，当前继续显示本地数据。`;
        persistDashboardCache();
      });
    } finally {
      if (currentRequestVersion === dashboardRequestVersion) loading.value = false;
    }
  }
  function persistDashboardCache() {
    try {
      sessionStorage.setItem(dashboardCacheKey(), JSON.stringify({
        savedAt: Date.now(),
        indexQuotes: indexQuotes.value,
        strategyVersions: strategyVersions.value,
        watchlistGroups: watchlistGroups.value,
        portfolio: { ...portfolio, positions: portfolio.positions || [] },
        monitor: { ...monitor, alerts: monitor.alerts || [] },
        lastUpdated: lastUpdated.value,
      }));
    } catch (e) {
      // Storage may be unavailable in private browsing; the live request still works.
    }
  }
  function restoreDashboardCache() {
    try {
      const cached = JSON.parse(sessionStorage.getItem(dashboardCacheKey()) || 'null');
      if (!cached || Date.now() - Number(cached.savedAt || 0) > 5 * 60 * 1000) return;
      indexQuotes.value = cached.indexQuotes || [];
      strategyVersions.value = cached.strategyVersions || [];
      watchlistGroups.value = cached.watchlistGroups || [];
      Object.assign(portfolio, cached.portfolio || {});
      Object.assign(monitor, cached.monitor || {});
      lastUpdated.value = cached.lastUpdated || '';
      lastDashboardLoadedAt = Number(cached.savedAt || 0);
    } catch (e) {
      // Ignore malformed or unavailable cache and fall back to the live request.
    }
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
  function severityName(value) { return ({ CRITICAL: '严重', HIGH: '高', WARNING: '警告', WARN: '警告', MEDIUM: '中', LOW: '低' }[value] || value || '提醒'); }
  function severityColor(value) { return ({ CRITICAL: 'error', HIGH: 'volcano', WARNING: 'orange', WARN: 'orange', MEDIUM: 'orange', LOW: 'blue' }[value] || 'default'); }
  function severityClass(value) { return ({ CRITICAL: 'severity-critical', HIGH: 'severity-high', WARNING: 'severity-warning', WARN: 'severity-warning', MEDIUM: 'severity-medium', LOW: 'severity-low' }[value] || 'severity-default'); }
  function getTradePhase(date) {
    const minutes = date.getHours() * 60 + date.getMinutes();
    const day = date.getDay();
    if (day === 0 || day === 6) return { name: '非交易日', hint: '周末以复盘和数据检查为主', tone: 'neutral' };
    if (minutes < 9 * 60 + 15) return { name: '盘前准备', hint: '适合检查数据、策略和持仓风险', tone: 'info' };
    if (minutes < 9 * 60 + 25) return { name: '集合竞价', hint: '关注开盘强弱和异常跳空', tone: 'warn' };
    if (minutes < 9 * 60 + 30) return { name: '开盘静默', hint: '等待连续竞价确认，不急于判断', tone: 'warn' };
    if (minutes < 11 * 60 + 30) return { name: '上午盘中', hint: '适合看分时、盘口和盘中决策', tone: 'ok' };
    if (minutes < 13 * 60) return { name: '午间休市', hint: '适合复核上午信号和风险提醒', tone: 'neutral' };
    if (minutes < 15 * 60) return { name: '下午盘中', hint: '关注尾盘确认和资金变化', tone: 'ok' };
    return { name: '收盘复盘', hint: '适合同步日K、回测和候选池筛选', tone: 'info' };
  }
  onMounted(async () => {
    restoreDashboardCache();
    await loadDashboard();
    pageMounted.value = true;
  });
  onActivated(() => {
    if (pageMounted.value && Date.now() - lastDashboardLoadedAt > 30_000) loadDashboard();
  });
</script>

<style scoped lang="less">
  .quant-home { min-height: 100%; padding: 20px 24px 36px; background: #f4f6f8; color: #20242a; }
  .dashboard-error { margin-top: 12px; }
  .workspace-header { min-height: 112px; padding: 22px 24px; border-top: 4px solid #c61f2f; background: #fff; display: flex; align-items: center; justify-content: space-between; gap: 24px; }
  .kicker { color: #b42330; font-size: 11px; font-weight: 700; letter-spacing: 1.2px; }
  .workspace-header h1 { margin: 5px 0 4px; font-size: 24px; line-height: 1.35; letter-spacing: 0; }
  .workspace-header p { margin: 0; color: #7b828c; }
  .header-actions { display: flex; align-items: center; gap: 16px; }
  .header-actions > div { min-width: 190px; text-align: right; }
  .header-actions span, .header-actions strong { display: block; }
  .header-actions span { color: #89909a; font-size: 12px; }
  .header-actions strong { margin-top: 4px; overflow: hidden; font-size: 15px; text-overflow: ellipsis; white-space: nowrap; }
  .trade-status-rail { margin-top: 14px; display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 10px; }
  .trade-status-rail article { position: relative; min-height: 78px; padding: 13px 14px 12px 16px; border: 1px solid #e3e8ee; border-radius: 10px; background: #fff; box-shadow: 0 8px 18px rgba(18, 25, 38, .035); overflow: hidden; }
  .trade-status-rail article::before { content: ''; position: absolute; inset: 0 auto 0 0; width: 4px; background: #98a2b3; }
  .trade-status-rail span, .trade-status-rail strong, .trade-status-rail small { display: block; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .trade-status-rail span { color: #667085; font-size: 12px; }
  .trade-status-rail strong { margin-top: 4px; color: #202939; font-size: 18px; }
  .trade-status-rail small { margin-top: 4px; color: #8a94a3; font-size: 12px; }
  .trade-status-rail .ok::before { background: #16845b; }
  .trade-status-rail .warn::before { background: #d48806; }
  .trade-status-rail .bad::before { background: #c41f30; }
  .trade-status-rail .info::before { background: #1677ff; }
  .trade-status-rail .neutral::before, .trade-status-rail .unknown::before { background: #98a2b3; }
  .today-playbook { margin-top: 12px; padding: 16px; border: 1px solid #e3e8ee; border-radius: 14px; background: linear-gradient(135deg, #202939, #344054); color: #fff; display: grid; grid-template-columns: minmax(260px, .85fr) minmax(0, 1.6fr); gap: 16px; box-shadow: 0 14px 30px rgba(18, 25, 38, .12); }
  .playbook-main { min-width: 0; padding: 2px 4px; display: flex; flex-direction: column; justify-content: center; }
  .playbook-main span { color: rgba(255,255,255,.66); font-size: 12px; letter-spacing: .8px; }
  .playbook-main h2 { margin: 6px 0 5px; color: #fff; font-size: 21px; line-height: 1.34; }
  .playbook-main p { margin: 0; color: rgba(255,255,255,.72); line-height: 1.62; }
  .playbook-actions { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; }
  .playbook-actions button { min-width: 0; min-height: 92px; padding: 13px 14px; border: 1px solid rgba(255,255,255,.13); border-radius: 12px; background: rgba(255,255,255,.08); color: #fff; cursor: pointer; text-align: left; display: flex; flex-direction: column; align-items: flex-start; transition: transform .16s ease, background .16s ease, border-color .16s ease; }
  .playbook-actions button:hover { transform: translateY(-1px); background: rgba(255,255,255,.13); border-color: rgba(255,255,255,.24); }
  .playbook-actions span, .playbook-actions strong, .playbook-actions small { max-width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .playbook-actions span { color: rgba(255,255,255,.64); font-size: 12px; }
  .playbook-actions strong { margin-top: 6px; font-size: 19px; line-height: 1.2; }
  .playbook-actions small { margin-top: 7px; color: rgba(255,255,255,.68); }
  .playbook-actions .ok { box-shadow: inset 0 0 0 1px rgba(22, 132, 91, .22); }
  .playbook-actions .warn { box-shadow: inset 0 0 0 1px rgba(212, 136, 6, .24); }
  .playbook-actions .bad { box-shadow: inset 0 0 0 1px rgba(255, 77, 79, .28); }
  .playbook-actions .rise { box-shadow: inset 0 0 0 1px rgba(196, 31, 48, .22); }
  .playbook-actions .fall { box-shadow: inset 0 0 0 1px rgba(22, 132, 91, .22); }  .cockpit-grid { margin-top: 12px; display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; }
  .cockpit-card { position: relative; min-height: 132px; padding: 18px; border: 1px solid #e3e8ee; border-radius: 12px; background: linear-gradient(180deg, #fff, #fbfcfe); box-shadow: 0 10px 24px rgba(18, 25, 38, .045); display: grid; grid-template-columns: 46px minmax(0, 1fr); gap: 14px; overflow: hidden; }
  .cockpit-card::after { content: ''; position: absolute; inset: auto 0 0; height: 3px; background: #98a2b3; opacity: .78; }
  .cockpit-icon { width: 46px; height: 46px; border-radius: 12px; display: grid; place-items: center; font-size: 22px; background: #f2f4f7; color: #667085; }
  .cockpit-content { min-width: 0; display: flex; flex-direction: column; }
  .cockpit-content span { color: #667085; font-size: 12px; }
  .cockpit-content strong { margin-top: 5px; overflow: hidden; color: #202939; font-size: 22px; line-height: 1.2; text-overflow: ellipsis; white-space: nowrap; font-variant-numeric: tabular-nums; }
  .cockpit-content small { margin-top: 6px; color: #8a94a3; line-height: 1.48; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
  .cockpit-card :deep(.ant-btn-link) { position: absolute; right: 10px; bottom: 8px; height: 26px; padding-inline: 6px; color: #667085; }
  .cockpit-card.safe::after, .cockpit-card.safe .cockpit-icon { color: #16845b; background: #edf8f3; }
  .cockpit-card.risk::after, .cockpit-card.risk .cockpit-icon { color: #c41f30; background: #fff0f1; }
  .cockpit-card.warn::after, .cockpit-card.warn .cockpit-icon { color: #d48806; background: #fff7e6; }
  .cockpit-card.brand::after, .cockpit-card.brand .cockpit-icon { color: #b42330; background: #fff0f1; }
  .cockpit-card.rise::after, .cockpit-card.rise .cockpit-icon { color: #c41f30; background: #fff0f1; }
  .cockpit-card.fall::after, .cockpit-card.fall .cockpit-icon { color: #16845b; background: #edf8f3; }
  .cockpit-card.neutral::after, .cockpit-card.neutral .cockpit-icon { color: #59616b; background: #f2f4f7; }
  .section-title { margin-top: 16px; padding: 16px 18px; border: 1px solid #e3e7eb; background: #fff; display: flex; align-items: center; justify-content: space-between; gap: 20px; }
  .section-title > div { display: flex; align-items: center; gap: 10px; }
  .section-title span { width: 28px; height: 28px; border-radius: 50%; background: #fff0f1; color: #b42330; display: grid; place-items: center; font-weight: 700; font-size: 12px; }
  .section-title h2 { margin: 0; font-size: 17px; }
  .section-title p { margin: 0; color: #858d96; font-size: 12px; }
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
  .risk-alerts { padding: 0 16px 8px; display: grid; gap: 10px; }
  .risk-alerts article { position: relative; min-height: 66px; padding: 12px 13px 12px 15px; border: 1px solid #eef1f4; border-radius: 10px; background: #fff; display: grid; grid-template-columns: 52px minmax(0, 1fr); align-items: center; gap: 12px; overflow: hidden; }
  .risk-alerts article::before { content: ''; position: absolute; inset: 0 auto 0 0; width: 4px; background: #d0d5dd; }
  .risk-alert-badge { height: 28px; border-radius: 999px; background: #f2f4f7; color: #667085; display: grid; place-items: center; font-size: 12px; font-weight: 700; }
  .risk-alert-content { min-width: 0; }
  .risk-alert-content strong, .risk-alert-content small { display: block; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .risk-alert-content strong { color: #252f3d; font-size: 13px; }
  .risk-alert-content small { margin-top: 5px; color: #8d949d; font-size: 12px; }
  .risk-alerts .severity-critical, .risk-alerts .severity-high { background: #fff7f7; border-color: #ffd6d9; }
  .risk-alerts .severity-critical::before, .risk-alerts .severity-high::before { background: #c41f30; }
  .risk-alerts .severity-critical .risk-alert-badge, .risk-alerts .severity-high .risk-alert-badge { background: #fff0f1; color: #c41f30; }
  .risk-alerts .severity-warning, .risk-alerts .severity-medium { background: #fffaf0; border-color: #ffe2ad; }
  .risk-alerts .severity-warning::before, .risk-alerts .severity-medium::before { background: #d48806; }
  .risk-alerts .severity-warning .risk-alert-badge, .risk-alerts .severity-medium .risk-alert-badge { background: #fff7e6; color: #ad6800; }
  .risk-alerts .severity-low::before { background: #1677ff; }
  .risk-alerts .severity-low .risk-alert-badge { background: #e6f4ff; color: #1677ff; }
  .quick-panel, .system-panel { margin-top: 16px; }
  .quick-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); }
  .quick-grid button { min-width: 0; min-height: 94px; padding: 16px 18px; border: 0; border-right: 1px solid #edf0f3; border-bottom: 1px solid #edf0f3; background: #fff; color: inherit; cursor: pointer; display: grid; grid-template-columns: 38px minmax(0, 1fr) 16px; align-items: center; gap: 12px; text-align: left; }
  .quick-grid button:nth-child(3n) { border-right: 0; } .quick-grid button:nth-last-child(-n + 3) { border-bottom: 0; } .quick-grid button:hover { background: #faf6f6; }
  .quick-icon { width: 38px; height: 38px; border-radius: 6px; color: #b42330; background: #fff0f1; display: grid; place-items: center; font-size: 18px; }
  .quick-grid button > span:nth-child(2) { min-width: 0; display: flex; flex-direction: column; } .quick-grid strong, .quick-grid small { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; } .quick-grid small { margin-top: 3px; color: #8c939c; }
  .system-grid { padding: 16px; display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; }
  .system-card { position: relative; min-height: 108px; padding: 16px 16px 14px; border: 1px solid #e6eaf0; border-radius: 12px; background: linear-gradient(180deg, #fff, #fafbfc); box-shadow: 0 8px 20px rgba(18, 25, 38, .04); display: flex; flex-direction: column; overflow: hidden; }
  .system-card::before { content: ''; position: absolute; inset: 0 auto 0 0; width: 4px; background: #98a2b3; }
  .system-card span { color: #667085; font-size: 12px; display: flex; align-items: center; gap: 7px; }
  .system-card span i { width: 8px; height: 8px; border-radius: 50%; background: #98a2b3; box-shadow: 0 0 0 4px rgba(152, 162, 179, .14); }
  .system-card strong { margin-top: 9px; color: #202939; font-size: 22px; line-height: 1.15; }
  .system-card small { margin-top: 8px; color: #8a94a3; line-height: 1.45; overflow: hidden; text-overflow: ellipsis; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; }
  .system-card.status-ok::before, .system-card.status-ok span i { background: #16865c; }
  .system-card.status-ok span i { box-shadow: 0 0 0 4px rgba(22, 134, 92, .12); }
  .system-card.status-warn::before, .system-card.status-warn span i { background: #d48806; }
  .system-card.status-warn span i { box-shadow: 0 0 0 4px rgba(212, 136, 6, .13); }
  .system-card.status-bad::before, .system-card.status-bad span i { background: #c41f30; }
  .system-card.status-bad span i { box-shadow: 0 0 0 4px rgba(196, 31, 48, .12); }
  .system-card.status-unknown::before, .system-card.status-unknown span i { background: #98a2b3; }
  .is-up { color: #c41f30 !important; } .is-down { color: #16845b !important; } .is-flat { color: #59616b !important; }
  @media (max-width: 1280px) { .metric-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); } .today-playbook { grid-template-columns: 1fr; } .cockpit-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
  @media (max-width: 980px) { .main-grid { grid-template-columns: 1fr; } .trade-status-rail { grid-template-columns: repeat(2, minmax(0, 1fr)); } .playbook-actions { grid-template-columns: 1fr; } .quick-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } .quick-grid button:nth-child(3n) { border-right: 1px solid #edf0f3; } .quick-grid button:nth-child(2n) { border-right: 0; } .system-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
  @media (max-width: 700px) { .quant-home { padding: 12px; } .workspace-header { align-items: flex-start; flex-direction: column; } .header-actions { width: 100%; justify-content: space-between; } .header-actions > div { min-width: 0; text-align: left; } .section-title { align-items: flex-start; flex-direction: column; } .trade-status-rail, .cockpit-grid { grid-template-columns: 1fr; } .index-strip { grid-template-columns: 1fr; } .strip-label { border-right: 0; border-bottom: 1px solid #edf0f3; } .metric-grid, .quick-grid, .system-grid { grid-template-columns: 1fr; } .quick-grid button { border-right: 0 !important; } }
</style>


