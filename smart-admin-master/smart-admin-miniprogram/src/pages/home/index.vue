<template>
  <view class="page stack">
    <view class="section-intro hero"><view><text class="date">{{ today }}</text><text class="title">{{ name }}，你好</text><text class="note">账户、行情与策略状态已汇总</text></view><text class="gate" :class="riskAllowed ? 'safe' : 'blocked'">{{ riskAllowed ? '通过' : '暂停' }}</text></view>
    <PageCard title="主要指数" :note="quoteTime" flush><scroll-view scroll-x class="indices"><view v-for="item in indexQuotes.slice(0,8)" :key="item.code" class="index-item"><text>{{ item.name }}</text><text class="index-price">{{ price(item.lastPrice) }}</text><text :class="gainClass(item.changePct)">{{ signedPercent(item.changePct) }}</text></view></scroll-view></PageCard>
    <PageCard title="账户概览" note="按当前行情估算" flush><MetricGrid :items="metrics" /></PageCard>
    <PageCard title="运行与风控" note="新增观察前先确认风险门禁"><view class="risk-band" :class="riskAllowed ? 'allow' : 'deny'"><text>{{ riskAllowed ? '新增观察通过' : '新增观察暂停' }}</text><text>{{ riskReason }}</text></view><view class="detail-grid"><view><text>数据完整度</text><text>{{ percent(monitor.dataHealth?.completeRatioPct) }}</text></view><view><text>开放告警</text><text>{{ openAlerts.length }}</text></view><view><text>最新交易日</text><text>{{ monitor.dataHealth?.latestQuoteDate || '--' }}</text></view><view><text>同步任务</text><text>{{ taskName(monitor.taskHealth?.latestTaskStatus) }}</text></view></view></PageCard>
    <PageCard title="持仓观察" note="按市值从高到低" flush><view v-if="positions.length"><view v-for="item in positions.slice(0,5)" :key="item.positionId" class="row position-row" @tap="openPositionDecision(item)"><view class="row-main"><text class="name">{{ item.securityName }}</text><text class="muted">{{ item.symbol }} · 仓位 {{ percent(item.positionPct) }}</text></view><view class="value"><text>{{ money(item.marketValue) }}</text><text class="muted" :class="gainClass(item.profitPct)">{{ signedPercent(item.profitPct) }}</text></view><text class="position-arrow">›</text></view></view><view v-else class="empty">尚未录入持仓</view></PageCard>
    <PageCard title="常用入口"><view class="quick-grid"><view v-for="item in quick" :key="item.url" class="quick-item" @tap="go(item.url)"><text class="quick-title">{{ item.title }}</text><text>{{ item.note }}</text></view></view></PageCard>
  </view>
</template>

<script setup>
import { computed, reactive, ref } from 'vue';
import { onPullDownRefresh, onShow } from '@dcloudio/uni-app';
import PageCard from '@/components/PageCard.vue'; import MetricGrid from '@/components/MetricGrid.vue';
import { quantApi } from '@/api'; import { displayName, requireAuth, SELECTED_SECURITY_KEY } from '@/lib/session'; import { go } from '@/lib/navigation';
import { gainClass, money, percent, price, signedMoney, signedPercent } from '@/utils/format';

const name = ref(displayName()); const loading = ref(false); const indexQuotes = ref([]); const portfolio = reactive({ setting: {}, positions: [] }); const monitor = reactive({ riskGate: null, dataHealth: {}, taskHealth: {}, alerts: [] });
const today = new Intl.DateTimeFormat('zh-CN', { month: 'long', day: 'numeric', weekday: 'long' }).format(new Date());
const positions = computed(() => [...(portfolio.positions || [])].sort((a,b)=>Number(b.marketValue||0)-Number(a.marketValue||0)));
const riskAllowed = computed(() => monitor.riskGate?.buyAllowed !== false); const riskReason = computed(() => monitor.riskGate?.reasons?.[0]?.message || '当前未发现阻断条件'); const openAlerts = computed(() => (monitor.alerts || []).filter((item)=>item.alertStatus!=='RESOLVED'));
const quoteTime = computed(() => indexQuotes.value[0]?.quoteTime ? `更新 ${String(indexQuotes.value[0].quoteTime).replace('T',' ').slice(5,16)}` : '等待行情更新');
const metrics = computed(() => [{label:'账户总资金',value:money(portfolio.setting?.totalCapital),note:`投入 ${money(portfolio.totalPositionAmount)}`},{label:'持仓市值',value:money(portfolio.totalMarketValue),note:`${positions.value.length}个标的`},{label:'持仓盈亏',value:signedMoney(portfolio.totalProfitAmount),note:signedPercent(portfolio.totalProfitPct),valueClass:gainClass(portfolio.totalProfitAmount)},{label:'总仓位',value:percent(portfolio.totalPositionPct),note:`上限 ${percent(portfolio.setting?.maxTotalPositionPct)}`}]);
const quick=[{title:'市场热度',note:'热搜与活跃度',url:'/pages/market/insight?view=heat'},{title:'财经快讯',note:'多来源资讯',url:'/pages/market/news-flash'},{title:'资讯大事件',note:'行业与标的穿透',url:'/pages/market/news'},{title:'量化候选池',note:'多条件研究扫描',url:'/pages/quant/candidates'},{title:'模拟盘',note:'计划与撮合',url:'/pages/operation/paper'},{title:'标的中心',note:'日K与质量',url:'/pages/quant/securities'},{title:'策略与因子',note:'版本与权重',url:'/pages/quant/strategies'},{title:'运行监控',note:'风险门禁',url:'/pages/operation/monitor'},{title:'持仓提醒',note:'微信研究与风险提示',url:'/pages/operation/notification'}];
async function load(){if(!requireAuth())return;loading.value=true;const [a,b,c]=await Promise.allSettled([quantApi.overview(false),quantApi.indexQuotes(),quantApi.monitor()]);if(a.status==='fulfilled')Object.assign(portfolio,a.value.data||{});if(b.status==='fulfilled')indexQuotes.value=b.value.data||[];if(c.status==='fulfilled')Object.assign(monitor,c.value.data||{});loading.value=false;uni.stopPullDownRefresh();}
function openPositionDecision(item){uni.setStorageSync(SELECTED_SECURITY_KEY,item);go('/pages/decision/index');}
function taskName(v){return({SUCCESS:'正常',RUNNING:'同步中',FAILED:'失败',PARTIAL_SUCCESS:'部分成功'}[v]||'暂无记录');}
onShow(load); onPullDownRefresh(load);
</script>

<style scoped>
.hero { display: flex; align-items: center; justify-content: space-between; }.hero > view { display:flex;flex-direction:column }.hero .date { color:#bdc4ca;font-size:21rpx }.hero .title { margin-top:10rpx }.gate { width:88rpx;height:88rpx;border-radius:44rpx;display:grid;place-items:center;font-size:22rpx;font-weight:700 }.gate.safe{background:#174e3e;color:#67d6a8}.gate.blocked{background:#662631;color:#ff8291}
.indices { white-space: nowrap; }.index-item { box-sizing:border-box;width:230rpx;min-height:150rpx;padding:24rpx;border-right:1rpx solid #edf0f2;display:inline-flex;flex-direction:column }.index-item text:first-child{color:#707983;font-size:22rpx}.index-price{margin:10rpx 0 5rpx;font-size:31rpx;font-weight:700}
.risk-band{padding:20rpx;border-radius:8rpx;display:flex;flex-direction:column}.risk-band text:first-child{font-weight:700}.risk-band text:last-child{margin-top:6rpx;font-size:21rpx}.risk-band.allow{background:#eaf8f2;color:#136d4b}.risk-band.deny{background:#fff0f1;color:#a8202e}.detail-grid{margin-top:18rpx;display:grid;grid-template-columns:repeat(2,1fr)}.detail-grid view{padding:16rpx;border:1rpx solid #edf0f2;display:flex;flex-direction:column}.detail-grid text:first-child{color:#828a93;font-size:21rpx}.detail-grid text:last-child{margin-top:6rpx;font-weight:700}
.position-row{cursor:pointer}.position-arrow{flex:none;color:#a7aeb5;font-size:34rpx}.quick-grid{display:grid;grid-template-columns:repeat(2,1fr);gap:12rpx}.quick-item{min-height:100rpx;padding:20rpx;border:1rpx solid #e1e5e8;border-radius:8rpx;display:flex;flex-direction:column;color:#858d96;font-size:21rpx}.quick-title{margin-bottom:7rpx;color:#30363d;font-size:27rpx;font-weight:700}
</style>
