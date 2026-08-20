<template>
  <div class="page-stack">
    <section class="home-hero">
      <div><span>{{ today }}</span><h1>{{ session.displayName }}，上午好</h1><p>账户、行情与策略状态已汇总</p></div>
      <SafetyCertificateFilled :class="riskAllowed ? 'safe' : 'blocked'" />
    </section>

    <PageSection title="主要指数" :description="quoteTime">
      <div class="index-scroll">
        <article v-for="item in indexQuotes.slice(0, 8)" :key="item.code">
          <span>{{ item.name }}</span><strong>{{ price(item.lastPrice) }}</strong><small :class="gainClass(item.changePct)">{{ quotePercent(item.changePct) }}</small>
        </article>
        <a-empty v-if="!indexQuotes.length && !loading" description="暂无指数行情" />
      </div>
    </PageSection>

    <PageSection title="账户概览" description="按当前行情估算">
      <MetricGrid :items="metrics" />
    </PageSection>

    <PageSection title="运行与风控" description="新增观察前先确认风险门禁">
      <div class="section-body">
        <div class="status-band" :class="riskAllowed ? 'success' : 'danger'">
          <CheckCircleFilled v-if="riskAllowed" /><StopFilled v-else />
          <div><strong>{{ riskAllowed ? '新增观察通过' : '新增观察暂停' }}</strong><span>{{ riskReason }}</span></div>
        </div>
      </div>
      <div class="two-column-detail">
        <div class="detail-item"><span>数据完整度</span><strong>{{ percent(monitor.dataHealth?.completeRatioPct) }}</strong></div>
        <div class="detail-item"><span>开放告警</span><strong>{{ openAlerts.length }}</strong></div>
        <div class="detail-item"><span>最新交易日</span><strong>{{ monitor.dataHealth?.latestQuoteDate || '--' }}</strong></div>
        <div class="detail-item"><span>同步任务</span><strong>{{ taskName(monitor.taskHealth?.latestTaskStatus) }}</strong></div>
      </div>
    </PageSection>

    <PageSection title="持仓观察" description="按市值从高到低">
      <template #action><a-button type="link" size="small" @click="router.push('/decision')">查看全部</a-button></template>
      <div v-if="positions.length" class="mobile-list">
        <div v-for="item in positions.slice(0, 5)" :key="item.positionId" class="list-row position-row" role="button" tabindex="0" @click="openPositionDecision(item)" @keydown.enter="openPositionDecision(item)">
          <div class="list-row-main"><strong>{{ item.securityName }}</strong><small>{{ item.symbol }} · 仓位 {{ percent(item.positionPct) }}</small></div>
          <div class="list-row-value"><strong>{{ money(item.marketValue) }}</strong><small :class="gainClass(item.profitPct)">{{ signedPercent(item.profitPct) }}</small></div><RightOutlined class="position-arrow" />
        </div>
      </div>
      <div v-else class="empty-block"><a-empty description="尚未录入持仓" /></div>
    </PageSection>

    <PageSection title="常用入口">
      <div class="action-grid">
        <button v-for="item in quick" :key="item.path" class="action-link" @click="router.push(item.path)"><span class="action-link-icon"><component :is="item.icon" /></span><span><strong>{{ item.title }}</strong><small>{{ item.note }}</small></span><RightOutlined /></button>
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
import { quantApi } from '@/api';
import { useSessionStore } from '@/stores/session';
import { gainClass, money, percent, price, quotePercent, signedMoney, signedPercent } from '@/utils/format';

const router = useRouter();
const session = useSessionStore();
const loading = ref(false);
const indexQuotes = ref([]);
const portfolio = reactive({ setting: {}, positions: [] });
const monitor = reactive({ riskGate: null, dataHealth: {}, taskHealth: {}, alerts: [] });
const today = new Intl.DateTimeFormat('zh-CN', { month: 'long', day: 'numeric', weekday: 'long' }).format(new Date());
const positions = computed(() => [...(portfolio.positions || [])].sort((a, b) => Number(b.marketValue || 0) - Number(a.marketValue || 0)));
const riskAllowed = computed(() => monitor.riskGate?.buyAllowed !== false);
const riskReason = computed(() => monitor.riskGate?.reasons?.[0]?.message || '当前未发现阻断条件');
const openAlerts = computed(() => (monitor.alerts || []).filter((item) => item.alertStatus !== 'RESOLVED'));
const quoteTime = computed(() => indexQuotes.value[0]?.quoteTime ? `更新 ${String(indexQuotes.value[0].quoteTime).replace('T', ' ').slice(5, 16)}` : '等待行情更新');
const metrics = computed(() => [
  { label: '账户总资金', value: money(portfolio.setting?.totalCapital), note: `投入 ${money(portfolio.totalPositionAmount)}` },
  { label: '持仓市值', value: money(portfolio.totalMarketValue), note: `${positions.value.length} 个标的` },
  { label: '持仓盈亏', value: signedMoney(portfolio.totalProfitAmount), note: signedPercent(portfolio.totalProfitPct), valueClass: gainClass(portfolio.totalProfitAmount) },
  { label: '总仓位', value: percent(portfolio.totalPositionPct), note: `上限 ${percent(portfolio.setting?.maxTotalPositionPct)}` },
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
async function load() {
  loading.value = true;
  const [overview, quotes, health] = await Promise.allSettled([quantApi.overview(false), quantApi.indexQuotes(), quantApi.monitor()]);
  if (overview.status === 'fulfilled') Object.assign(portfolio, overview.value.data || {});
  if (quotes.status === 'fulfilled') indexQuotes.value = quotes.value.data || [];
  if (health.status === 'fulfilled') Object.assign(monitor, health.value.data || {});
  loading.value = false;
}
function openPositionDecision(item) {
  localStorage.setItem('hengce_mobile_security', JSON.stringify(item));
  router.push('/decision');
}
function taskName(value) { return ({ SUCCESS: '正常', RUNNING: '同步中', FAILED: '失败', PARTIAL_SUCCESS: '部分成功' }[value] || '暂无记录'); }
onMounted(load);
</script>

<style scoped>
.home-hero { min-height: 112px; padding: 18px; border-radius: 8px; background: #262c33; color: #fff; display: flex; align-items: center; justify-content: space-between; gap: 16px; }
.home-hero span { color: #c3c9cf; font-size: 11px; }.home-hero h1 { margin: 5px 0 3px; font-size: 22px; letter-spacing: 0; }.home-hero p { margin: 0; color: #aeb5bc; font-size: 12px; }.home-hero > svg { font-size: 36px; }.home-hero > svg.safe { color: #40b780; }.home-hero > svg.blocked { color: #e45867; }
.position-row { cursor: pointer; transition: background-color .16s ease, transform .12s ease; } .position-row:hover { background: #f8f9fa; } .position-row:active { transform: scale(.995); } .position-row:focus-visible { outline: 2px solid rgba(180,35,48,.28); outline-offset: -2px; } .position-arrow { flex: none; color: #a7aeb5; font-size: 13px; }
.index-scroll { min-height: 92px; overflow-x: auto; display: flex; scrollbar-width: none; }.index-scroll article { min-width: 118px; padding: 14px; border-right: 1px solid #edf0f2; display: flex; flex-direction: column; }.index-scroll article span { color: #737b84; font-size: 11px; }.index-scroll article strong { margin-top: 5px; font-size: 16px; }.index-scroll article small { margin-top: 3px; font-size: 11px; }
</style>
