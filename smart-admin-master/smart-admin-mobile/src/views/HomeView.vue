<template>
  <div class="page-stack">
    <section class="home-hero quant-card">
      <div><span>{{ today }}</span><h1>{{ session.displayName }}，{{ greeting }}</h1><p>今日市场、持仓、风险与系统状态已汇总</p></div>
      <SafetyCertificateFilled :class="riskAllowed ? 'safe' : 'blocked'" />
    </section>
    <StateBlock v-if="!loading && homeRequestFailed" type="error" title="首页数据暂时不可用" description="网络或行情服务没有返回数据，已有本地内容不会被清空。" action-text="重新加载" @action="load" />

    <PageSection title="今日市场" :description="quoteTime">
      <div class="index-scroll">
        <article v-for="item in indexQuotes.slice(0, 8)" :key="item.code">
          <span>{{ item.name }}</span><strong>{{ price(item.lastPrice) }}</strong><small :class="gainClass(item.changePct)">{{ quotePercent(item.changePct) }}</small>
        </article>
        <StateBlock v-if="!indexQuotes.length && !loading" compact title="暂无指数行情" description="稍后刷新，或到实时看盘查看单个标的行情。" />
      </div>
    </PageSection>

    <PageSection title="我的持仓" description="账户核心指标和持仓观察">
      <template #action><a-button type="link" size="small" @click="router.push('/decision')">查看全部</a-button></template>
      <MetricGrid :items="metrics" />
      <div v-if="positions.length" class="mobile-list holding-list">
        <div v-for="item in positions.slice(0, 5)" :key="item.positionId" class="list-row position-row" role="button" tabindex="0" @click="openPositionDecision(item)" @keydown.enter="openPositionDecision(item)">
          <div class="list-row-main"><strong>{{ item.securityName }}</strong><small>{{ item.symbol }} · 仓位 {{ percent(item.positionPct) }}</small></div>
          <div class="list-row-value"><strong>{{ money(item.marketValue) }}</strong><small :class="gainClass(item.profitPct)">{{ signedPercent(item.profitPct) }}</small></div><RightOutlined class="position-arrow" />
        </div>
      </div>
      <StateBlock v-else compact title="尚未录入持仓" description="录入持仓后，首页会直接显示市值、仓位和浮动盈亏。" />
    </PageSection>

    <PageSection title="风险提醒" description="先看能不能新增买入，再看开放告警">
      <div class="section-body">
        <div class="status-band" :class="riskAllowed ? 'success' : 'danger'">
          <CheckCircleFilled v-if="riskAllowed" /><StopFilled v-else />
          <div><strong>{{ riskAllowed ? '新增观察通过' : '新增观察暂停' }}</strong><span>{{ riskReason }}</span></div>
        </div>
      </div>
      <div v-if="openAlerts.length" class="alert-stack">
        <article v-for="item in openAlerts.slice(0, 3)" :key="item.alertId" class="alert-item">
          <span class="severity" :class="String(item.severity || '').toLowerCase()">{{ severityName(item.severity) }}</span>
          <div><strong>{{ item.title }}</strong><small>{{ item.content || '暂无详情' }}</small></div>
        </article>
      </div>
      <StateBlock v-else compact title="当前没有开放告警" description="没有开放告警不代表可以买入，还要结合策略评分和人工判断。" />
    </PageSection>


    <PageSection title="微信持仓提醒" :description="notificationSummary">
      <template #action><a-button type="link" size="small" @click="router.push('/notifications')">设置</a-button></template>
      <div class="notify-status-card" :class="notificationTone">
        <div class="notify-status-main">
          <span class="notify-icon"><NotificationOutlined /></span>
          <div><strong>{{ notificationHeadline }}</strong><span>{{ notificationDetail }}</span></div>
        </div>
        <div class="notify-actions">
          <a-tag :color="notificationTone === 'on' ? 'green' : notificationTone === 'paused' ? 'orange' : 'default'">{{ notificationTone === 'on' ? '推送正常' : notificationTone === 'paused' ? '待启用' : '待绑定' }}</a-tag>
          <button type="button" @click="router.push('/notifications')">查看提醒<RightOutlined /></button>
        </div>
      </div>
      <div v-if="latestNotification" class="latest-notice-row" role="button" tabindex="0" @click="router.push('/notifications')" @keydown.enter="router.push('/notifications')">
        <span class="notice-speaker"><NotificationOutlined /></span>
        <div class="latest-notice-main"><strong>{{ auditLabel(latestNotification.title || latestNotification.signalLabel || '持仓提醒') }}</strong><small>{{ formatNoticeTime(latestNotification.sentTime || latestNotification.createTime) }} · {{ auditLabel(latestNotification.signalLabel || latestNotification.signalAction) || '研究提示' }}</small></div>
        <a-tag :color="latestNotification.status === 'SENT' ? 'green' : latestNotification.status === 'FAILED' ? 'red' : 'orange'">{{ latestNotification.status === 'SENT' ? '已发送' : latestNotification.status === 'FAILED' ? '失败' : '待发送' }}</a-tag>
      </div>
    </PageSection>
    <PageSection title="快捷入口" description="研究、验证、执行和监控常用路径">
      <div class="action-grid">
        <button v-for="item in quick" :key="item.path" class="action-link" @click="router.push(item.path)"><span class="action-link-icon"><component :is="item.icon" /></span><span><strong>{{ item.title }}</strong><small>{{ item.note }}</small></span><RightOutlined /></button>
      </div>
    </PageSection>

    <PageSection title="系统状态" description="判断行情同步和运行监控是否正常">
      <div class="two-column-detail status-detail">
        <div class="detail-item quant-status-card status-ok"><span>数据完整度</span><strong>{{ percent(monitor.dataHealth?.completeRatioPct) }}</strong><small>越接近 100% 越适合研究</small></div>
        <div class="detail-item quant-status-card status-ok"><span>最新交易日</span><strong>{{ monitor.dataHealth?.latestQuoteDate || '--' }}</strong><small>日 K 同步最近日期</small></div>
        <div class="detail-item quant-status-card"><span>同步任务</span><strong>{{ taskName(monitor.taskHealth?.latestTaskStatus) }}</strong><small>{{ monitor.taskHealth?.latestTaskMessage || '暂无同步记录' }}</small></div>
        <div class="detail-item quant-status-card" :class="openAlerts.length ? 'status-warn' : 'status-ok'"><span>开放告警</span><strong>{{ openAlerts.length }}</strong><small>{{ openAlerts[0]?.title || '当前没有待处理告警' }}</small></div>
      </div>
    </PageSection>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue';
import { useRouter } from 'vue-router';
import { CheckCircleFilled, CompassOutlined, DatabaseOutlined, ExperimentOutlined, FireOutlined, NotificationOutlined, RightOutlined, SafetyCertificateFilled, SettingOutlined, StarOutlined, StopFilled } from '@ant-design/icons-vue';
import PageSection from '@/components/PageSection.vue';
import MetricGrid from '@/components/MetricGrid.vue';
import StateBlock from '@/components/StateBlock.vue';
import { quantApi } from '@/api';
import { useSessionStore } from '@/stores/session';
import { gainClass, money, percent, price, quotePercent, signedMoney, signedPercent } from '@/utils/format';

const router = useRouter();
const session = useSessionStore();
const loading = ref(false);
const indexQuotes = ref([]);
const portfolio = reactive({ setting: {}, positions: [] });
const monitor = reactive({ riskGate: null, dataHealth: {}, taskHealth: {}, alerts: [] });
const notification = reactive({});
const notificationHistory = ref([]);
const notificationSilences = ref([]);
const failedRequests = ref(0);
const primaryRequestsFailed = ref(0);
function homeCacheKey() {
  const userKey = session.user?.employeeId || session.user?.loginName || 'anonymous';
  return `hengce-mobile-home-cache-v1:${userKey}`;
}
const today = new Intl.DateTimeFormat('zh-CN', { month: 'long', day: 'numeric', weekday: 'long' }).format(new Date());
const greeting = computed(() => { const hour = new Date().getHours(); if (hour < 6) return '夜深了'; if (hour < 12) return '上午好'; if (hour < 14) return '中午好'; if (hour < 18) return '下午好'; return '晚上好'; });
const positions = computed(() => [...(portfolio.positions || [])].sort((a, b) => Number(b.marketValue || 0) - Number(a.marketValue || 0)));
const riskAllowed = computed(() => monitor.riskGate?.buyAllowed !== false);
const riskReason = computed(() => monitor.riskGate?.reasons?.[0]?.message || '当前未发现阻断条件');
const openAlerts = computed(() => (monitor.alerts || []).filter((item) => item.alertStatus !== 'RESOLVED'));
const quoteTime = computed(() => indexQuotes.value[0]?.quoteTime ? `更新 ${String(indexQuotes.value[0].quoteTime).replace('T', ' ').slice(5, 16)}` : '等待行情更新');
const latestNotification = computed(() => notificationHistory.value[0]);
const homeRequestFailed = computed(() => primaryRequestsFailed.value === 2);
const notificationTone = computed(() => notification.enabledFlag ? 'on' : notification.verifiedFlag || notification.bindingId ? 'paused' : 'off');
const notificationHeadline = computed(() => notification.enabledFlag ? '提醒已启用' : notification.verifiedFlag ? '提醒已暂停' : notification.bindingId ? '已绑定待测试' : '尚未绑定提醒');
const notificationSummary = computed(() => notification.enabledFlag ? '微信消息通道正常' : notification.bindingId ? '已绑定但未启用，建议测试或开启' : '绑定后可接收持仓研究和风险提示');
const notificationDetail = computed(() => {
  if (notificationSilences.value.length) return `今日已静默 ${notificationSilences.value.length} 个标的，明天自动恢复`;
  if (latestNotification.value) return `最近：${auditLabel(latestNotification.value.title || latestNotification.value.signalLabel || '持仓提醒')}`;
  return notification.enabledFlag ? '暂无最近通知，符合条件时会推送' : '进入设置页完成绑定、测试和启用';
});
const metrics = computed(() => [
  { label: '账户总资金', value: money(portfolio.setting?.totalCapital), note: `投入 ${money(portfolio.totalPositionAmount)}`, tone: 'brand' },
  { label: '持仓市值', value: money(portfolio.totalMarketValue), note: `${positions.value.length} 个标的`, tone: 'info' },
  { label: '持仓盈亏', value: signedMoney(portfolio.totalProfitAmount), note: signedPercent(portfolio.totalProfitPct), valueClass: gainClass(portfolio.totalProfitAmount), tone: Number(portfolio.totalProfitAmount || 0) >= 0 ? 'rise' : 'fall' },
  { label: '总仓位', value: percent(portfolio.totalPositionPct), note: `上限 ${percent(portfolio.setting?.maxTotalPositionPct)}`, tone: 'risk' },
]);
const quick = [
  { title: '市场热度', note: '人气、热搜和活跃度', path: '/market-heat', icon: FireOutlined },
  { title: '财经快讯', note: '多来源实时资讯', path: '/news-flash', icon: NotificationOutlined },
  { title: '资讯与大事件', note: '行业热点与标的穿透', path: '/news', icon: NotificationOutlined },
  { title: '量化候选池', note: '多条件研究扫描', path: '/candidates', icon: ExperimentOutlined },
  { title: '模拟盘', note: '计划、撮合与净值', path: '/paper', icon: CompassOutlined },
  { title: '标的中心', note: '日K与质量状态', path: '/securities', icon: DatabaseOutlined },
  { title: '策略与因子', note: '版本和参数权重', path: '/strategies', icon: SettingOutlined },
  { title: '我的自选', note: '关注股票与基金', path: '/watchlist', icon: StarOutlined },
  { title: '持仓提醒', note: '微信研究与风险提示', path: '/notifications', icon: NotificationOutlined },
  { title: '运行监控', note: '告警和风险门禁', path: '/monitor', icon: SafetyCertificateFilled },
];
let loadVersion = 0;
async function load() {
  const currentVersion = ++loadVersion;
  loading.value = true;
  failedRequests.value = 0;
  // 首屏只等待本地账户与风控摘要；行情、通知属于增强内容，延后加载。
  const [overview, health] = await Promise.allSettled([quantApi.overview(false), quantApi.monitor()]);
  if (currentVersion !== loadVersion) return;
  primaryRequestsFailed.value = [overview, health].filter((item) => item.status === 'rejected').length;
  failedRequests.value = primaryRequestsFailed.value;
  if (overview.status === 'fulfilled') Object.assign(portfolio, overview.value.data || {});
  if (health.status === 'fulfilled') Object.assign(monitor, health.value.data || {});
  persistHomeCache();
  loading.value = false;
  // 让首屏先完成一次绘制，再请求第三方行情和通知历史。
  setTimeout(() => loadSecondary(currentVersion), 0);
}
async function loadSecondary(currentVersion) {
  const [quotes, noticeStatus, noticeHistory, noticeSilence] = await Promise.allSettled([
    quantApi.indexQuotes(),
    quantApi.notificationSelf(),
    quantApi.notificationHistory(3),
    quantApi.notificationTodaySilences(),
  ]);
  if (currentVersion !== loadVersion) return;
  failedRequests.value += [quotes, noticeStatus, noticeHistory, noticeSilence]
    .filter((item) => item.status === 'rejected').length;
  if (quotes.status === 'fulfilled') indexQuotes.value = quotes.value.data || [];
  if (noticeStatus.status === 'fulfilled') Object.assign(notification, noticeStatus.value.data || {});
  if (noticeHistory.status === 'fulfilled') notificationHistory.value = noticeHistory.value.data || [];
  if (noticeSilence.status === 'fulfilled') notificationSilences.value = noticeSilence.value.data || [];
  persistHomeCache();
}
function persistHomeCache() {
  try {
    sessionStorage.setItem(homeCacheKey(), JSON.stringify({
      savedAt: Date.now(),
      indexQuotes: indexQuotes.value,
      portfolio: { ...portfolio, positions: portfolio.positions || [] },
      monitor: { ...monitor, alerts: monitor.alerts || [] },
      notification: { ...notification },
      notificationHistory: notificationHistory.value,
      notificationSilences: notificationSilences.value,
    }));
  } catch (e) {
    // Storage may be unavailable in private browsing; live requests remain the source of truth.
  }
}
function restoreHomeCache() {
  try {
    const cached = JSON.parse(sessionStorage.getItem(homeCacheKey()) || 'null');
    if (!cached || Date.now() - Number(cached.savedAt || 0) > 5 * 60 * 1000) return;
    indexQuotes.value = cached.indexQuotes || [];
    Object.assign(portfolio, cached.portfolio || {});
    Object.assign(monitor, cached.monitor || {});
    Object.assign(notification, cached.notification || {});
    notificationHistory.value = cached.notificationHistory || [];
    notificationSilences.value = cached.notificationSilences || [];
  } catch (e) {
    // Ignore malformed or unavailable cache and fall back to live data.
  }
}
function openPositionDecision(item) {
  localStorage.setItem('hengce_mobile_security', JSON.stringify(item));
  router.push('/decision');
}
function taskName(value) { return ({ SUCCESS: '正常', RUNNING: '同步中', FAILED: '失败', PARTIAL_SUCCESS: '部分成功' }[value] || '暂无记录'); }
function severityName(value) { return ({ CRITICAL: '严重', WARNING: '警告', INFO: '提示', HIGH: '高', MEDIUM: '中', LOW: '低' }[value] || '提醒'); }
function auditLabel(value) { return String(value || '').replace(/买入/g, '关注').replace(/卖出/g, '退出观察').replace(/加仓/g, '增强观察').replace(/减仓/g, '降低风险观察').replace(/止损/g, '风险线').replace(/清仓/g, '退出观察').replace(/交易/g, '研究'); }
function formatNoticeTime(value) { return value ? String(value).replace('T', ' ').slice(5, 16) : '--'; }
onMounted(() => {
  restoreHomeCache();
  load();
});
</script>

<style scoped>
.home-hero { min-height: 112px; padding: 18px; border-radius: 8px; background: #262c33; color: #fff; display: flex; align-items: center; justify-content: space-between; gap: 16px; }
.home-hero span { color: #c3c9cf; font-size: 11px; }.home-hero h1 { margin: 5px 0 3px; font-size: 22px; letter-spacing: 0; }.home-hero p { margin: 0; color: #aeb5bc; font-size: 12px; }.home-hero > svg { font-size: 36px; }.home-hero > svg.safe { color: #40b780; }.home-hero > svg.blocked { color: #e45867; }
.position-row { cursor: pointer; transition: background-color .16s ease, transform .12s ease; } .position-row:hover { background: #f8f9fa; } .position-row:active { transform: scale(.995); } .position-row:focus-visible { outline: 2px solid rgba(180,35,48,.28); outline-offset: -2px; } .position-arrow { flex: none; color: #a7aeb5; font-size: 13px; }
.index-scroll { min-height: 92px; overflow-x: auto; display: flex; scrollbar-width: none; }.index-scroll article { min-width: 118px; padding: 14px; border-right: 1px solid #edf0f2; display: flex; flex-direction: column; }.index-scroll article span { color: #737b84; font-size: 11px; }.index-scroll article strong { margin-top: 5px; font-size: 16px; }.index-scroll article small { margin-top: 3px; font-size: 11px; }
.holding-list { margin-top: 12px; }
.notify-status-card { margin-top: 2px; padding: 14px; border: 1px solid #edf0f2; border-radius: 16px; background: linear-gradient(135deg, #fff, #f8fafc); display: flex; align-items: center; justify-content: space-between; gap: 12px; box-shadow: 0 8px 20px rgba(31,45,61,.05); }
.notify-status-card.on { border-color: #cfeedd; background: linear-gradient(135deg, #f7fffb, #fff); }
.notify-status-card.paused { border-color: #ffe0ad; background: linear-gradient(135deg, #fffaf0, #fff); }
.notify-status-card.off { border-color: #e5e9ef; }
.notify-status-main { min-width: 0; display: flex; align-items: center; gap: 12px; }
.notify-icon { flex: none; width: 38px; height: 38px; border-radius: 13px; background: #fff1f0; color: #b42330; display: grid; place-items: center; font-size: 18px; }
.notify-status-card.on .notify-icon { background: #e9fff3; color: #127449; }
.notify-status-main div { min-width: 0; display: flex; flex-direction: column; gap: 3px; }
.notify-status-main strong { color: #242a31; font-size: 15px; }
.notify-status-main span { color: #68717a; font-size: 12px; line-height: 1.45; }
.notify-actions { flex: none; display: flex; flex-direction: column; align-items: flex-end; gap: 8px; }
.notify-actions button { height: 30px; padding: 0 10px; border: 0; border-radius: 999px; background: #b42330; color: #fff; font-size: 12px; display: inline-flex; align-items: center; gap: 2px; }
.latest-notice-row { margin-top: 10px; padding: 12px; border: 1px solid #edf0f2; border-radius: 14px; background: #fff; display: grid; grid-template-columns: 26px minmax(0, 1fr) auto; align-items: start; gap: 10px; cursor: pointer; }
.notice-speaker { color: #8b929c; font-size: 16px; }
.latest-notice-main { min-width: 0; display: flex; flex-direction: column; gap: 3px; }
.latest-notice-main strong { overflow: hidden; color: #242a31; font-size: 14px; line-height: 1.35; text-overflow: ellipsis; white-space: nowrap; }
.latest-notice-main small { color: #737c85; font-size: 11px; line-height: 1.45; }
.alert-stack { margin-top: 12px; display: grid; gap: 8px; }.alert-item { padding: 12px; border: 1px solid #edf0f2; border-radius: 8px; background: #fff; display: grid; grid-template-columns: 44px minmax(0, 1fr); gap: 10px; }.alert-item strong, .alert-item small { display: block; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }.alert-item small { margin-top: 3px; color: #7f8790; font-size: 11px; }.severity { height: 22px; border-radius: 999px; background: #eef1f5; color: #68727e; display: grid; place-items: center; font-size: 11px; }.severity.critical { background: #fff1f0; color: #cf1322; }.severity.warning { background: #fff7e6; color: #d48806; }.severity.info { background: #e6f4ff; color: #1677ff; }.severity.high { background: #fff2e8; color: #d4380d; }.severity.medium { background: #fff7e6; color: #d48806; }.severity.low { background: #e6f4ff; color: #1677ff; }
.status-detail .detail-item small { margin-top: 4px; color: #9aa0a8; font-size: 11px; line-height: 1.35; }
</style>

