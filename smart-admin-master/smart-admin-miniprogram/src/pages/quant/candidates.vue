<template>
  <view class="page stack candidates-page">
    <PageCard title="候选条件" note="基于本地完整日K和当前策略扫描">
      <view class="form-grid">
        <picker :range="modes" range-key="label" @change="form.mode = modes[$event.detail.value].value"><view class="picker-field">{{ modeLabel }}</view></picker>
        <picker :range="types" range-key="label" @change="form.securityType = types[$event.detail.value].value"><view class="picker-field">{{ typeLabel }}</view></picker>
        <view><text class="form-label">最低分</text><input v-model="form.minScore" class="input" type="number" /></view>
        <view><text class="form-label">数量</text><input v-model="form.limit" class="input" type="number" /></view>
        <view class="wide"><text class="form-label">日均成交额（万元）</text><input v-model="minAmountWan" class="input" type="digit" /></view>
      </view>
    </PageCard>

    <button class="primary-button" :loading="loading" @tap="scan">{{ form.mode === 'INTRADAY' ? '盘中复评' : '扫描观察池' }}</button>
    <view v-if="pool.generatedTime" class="action-filter">
      <text v-for="item in actionFilterOptions" :key="item.value" :class="{ active: actionFilter === item.value }" @tap="actionFilter = item.value">{{ item.label }}</text>
    </view>

    <PageCard v-if="pool.generatedTime" title="扫描结果" :note="`${pool.quoteDate || '--'} · ${pool.scanScope || ''}`" flush>
      <MetricGrid :items="summary" />
      <text v-if="pool.dataNote" class="data-note">{{ pool.dataNote }}</text>
      <view v-if="pool.recommendationActionNote || (pool.topWatchPoints || []).length" class="action-ribbon">
        <text>{{ pool.recommendationActionNote || '推荐行动分层已生成' }}</text>
        <text>当前显示 {{ candidates.length }} / {{ rawCandidates.length }} 只</text>
        <view v-if="(pool.topWatchPoints || []).length">
          <text v-for="item in pool.topWatchPoints" :key="item">{{ item }}</text>
        </view>
      </view>
      <view v-if="topIndustryStats.length" class="industry-strip">
        <view class="industry-title"><text>行业分布</text><text>观察机会集中度</text></view>
        <view v-for="item in topIndustryStats" :key="item[0]" class="industry-row">
          <text>{{ item[0] }}</text>
          <view><text :style="{ width: industryShare(item[1]) + '%' }"></text></view>
          <text>{{ item[1] }}只</text>
        </view>
      </view>
    </PageCard>

    <view v-if="candidates.length" class="stack">
      <view v-for="(item,index) in candidates" :key="item.securityId" class="card candidate-card">
        <view class="candidate-head">
          <text class="rank">{{ index + 1 }}</text>
          <view class="row-main">
            <text class="name">{{ item.securityName }}</text>
            <text class="muted">{{ item.symbol }} · {{ item.industryName || '行业待补充' }}</text>
            <text :class="['action-badge', actionClass(item.recommendationActionStatus)]">{{ item.recommendationActionLabel || actionStatusText(item.recommendationActionStatus) }}</text>
          </view>
          <view class="score"><text>{{ item.totalScore }}</text><text>{{ item.intraday ? '盘中临时' : '收盘评分' }}</text></view>
        </view>
        <view v-if="item.primaryPositiveSignal || item.primaryWatchPoint || item.recommendationSummary" class="action-note">
          <text>{{ item.primaryPositiveSignal || '综合评分入池' }} · {{ item.manualReviewReadinessLabel || '待复核' }} {{ item.manualReviewReadinessScore ?? '--' }}</text>
          <text>{{ item.primaryWatchPoint || item.recommendationSummary || '等待更多前向表现确认' }}</text>
          <view v-if="(item.recommendationNextSteps || []).length" class="next-step-list">
            <text v-for="step in (item.recommendationNextSteps || []).slice(0,3)" :key="step">• {{ step }}</text>
          </view>
        </view>
        <view class="candidate-metrics">
          <view><text>{{ item.intraday ? '实时现价' : '收盘价' }}</text><text>{{ price(item.intraday ? item.currentPrice : item.closePrice) }}</text></view>
          <view><text>风险线</text><text class="down">{{ price(item.stopLoss) }}</text></view>
          <view><text>观察位</text><text class="up">{{ price(item.targetPrice) }}</text></view>
        </view>
        <view class="candidate-body"><view><text v-for="reason in (item.reasons || []).slice(0,3)" :key="reason" class="status">{{ reason }}</text></view></view>
        <view class="candidate-foot"><text>参考区间 {{ price(item.entryLow) }} - {{ price(item.entryHigh) }}</text><text @tap="decision(item)">个股研判</text></view>
      </view>
    </view>
    <view v-else-if="!loading" class="empty">设置条件后扫描量化观察池</view>
  </view>
</template>

<script setup>
import { computed, reactive, ref } from 'vue';
import { onLoad } from '@dcloudio/uni-app';
import PageCard from '@/components/PageCard.vue';
import MetricGrid from '@/components/MetricGrid.vue';
import { quantApi } from '@/api';
import { requireAuth, SELECTED_SECURITY_KEY } from '@/lib/session';
import { safeRun } from '@/lib/runtime-guard';
import { go } from '@/lib/navigation';
import { price } from '@/utils/format';

const modes = [{ label: '收盘筛选', value: 'CLOSE' }, { label: '盘中判断', value: 'INTRADAY' }];
const types = [{ label: 'A股', value: 'STOCK' }, { label: 'ETF', value: 'ETF' }, { label: '全部', value: 'ALL' }];
const loading = ref(false);
const minAmountWan = ref(0);
const actionFilter = ref('ALL');
const pool = reactive({});
const form = reactive({ mode: 'CLOSE', securityType: 'STOCK', minScore: 50, limit: 20 });
const modeLabel = computed(() => modes.find((i) => i.value === form.mode)?.label);
const typeLabel = computed(() => types.find((i) => i.value === form.securityType)?.label);
const rawCandidates = computed(() => pool.candidates || []);
const candidates = computed(() => {
  const list = rawCandidates.value;
  if (actionFilter.value === 'ALL') return list;
  if (actionFilter.value === 'ACTIONABLE') return list.filter((item) => ['RESEARCH_READY', 'WATCH_WAIT'].includes(item.recommendationActionStatus));
  if (actionFilter.value === 'BLOCKED') return list.filter((item) => ['RISK_BLOCKED', 'EVIDENCE_BLOCKED', 'DATA_BLOCKED'].includes(item.recommendationActionStatus));
  return list.filter((item) => item.recommendationActionStatus === actionFilter.value);
});
const industryStats = computed(() => {
  const map = new Map();
  rawCandidates.value.forEach((item) => {
    const industry = item.industryName || '行业待补充';
    map.set(industry, (map.get(industry) || 0) + 1);
  });
  return [...map.entries()].sort((a, b) => b[1] - a[1]);
});
const topIndustryStats = computed(() => industryStats.value.slice(0, 4));
const summary = computed(() => [
  { label: '扫描模式', value: pool.mode === 'INTRADAY' ? (pool.intradayAvailable ? '盘中复评' : '盘中回退') : '收盘筛选' },
  { label: '数据覆盖', value: (Number(pool.coveragePct || 0)).toFixed(2) + '%', note: (pool.localDataSecurityCount || 0) + '/' + (pool.totalUniverseCount || 0) + '只' },
  { label: '实际扫描', value: String(pool.scannedCount || 0) },
  { label: '实时可用', value: pool.mode === 'INTRADAY' ? (pool.realtimeAvailableCount || 0) + '/' + (pool.realtimeRequestedCount || 0) : '未请求' },
  { label: '入选数量', value: String(pool.qualifiedCount || 0) },
  { label: '可跟进', value: String(pool.actionableCount ?? (actionCount('RESEARCH_READY') + actionCount('WATCH_WAIT'))), note: `重点${pool.researchReadyCount ?? actionCount('RESEARCH_READY')} · 观察${pool.watchWaitCount ?? actionCount('WATCH_WAIT')}` },
  { label: '阻断数量', value: String(blockedCount.value), note: `证据${pool.evidenceBlockedCount ?? actionCount('EVIDENCE_BLOCKED')} · 风险${pool.riskBlockedCount ?? actionCount('RISK_BLOCKED')} · 数据${pool.dataBlockedCount ?? actionCount('DATA_BLOCKED')}` },
  { label: '最高评分', value: String(pool.highestScore ?? '--') },
]);
const blockedCount = computed(() => (pool.evidenceBlockedCount ?? actionCount('EVIDENCE_BLOCKED'))
  + (pool.riskBlockedCount ?? actionCount('RISK_BLOCKED')) + (pool.dataBlockedCount ?? actionCount('DATA_BLOCKED')));
const actionFilterOptions = computed(() => [
  { label: `全部 ${rawCandidates.value.length}`, value: 'ALL' },
  { label: `可跟进 ${pool.actionableCount ?? (actionCount('RESEARCH_READY') + actionCount('WATCH_WAIT'))}`, value: 'ACTIONABLE' },
  { label: `重点 ${pool.researchReadyCount ?? actionCount('RESEARCH_READY')}`, value: 'RESEARCH_READY' },
  { label: `观察 ${pool.watchWaitCount ?? actionCount('WATCH_WAIT')}`, value: 'WATCH_WAIT' },
  { label: `阻断 ${blockedCount.value}`, value: 'BLOCKED' },
]);

function industryShare(count) {
  const total = rawCandidates.value.length;
  return total ? Math.max(8, Math.round(Number(count || 0) / total * 100)) : 0;
}
function actionCount(status) { return rawCandidates.value.filter((item) => item.recommendationActionStatus === status).length; }
function actionStatusText(status) { return ({ RESEARCH_READY: '可重点研究', WATCH_WAIT: '观察等待', EVIDENCE_BLOCKED: '证据不足', RISK_BLOCKED: '风险阻断', DATA_BLOCKED: '数据待确认' })[status] || '待判断'; }
function actionClass(status) { return ({ RESEARCH_READY: 'ready', WATCH_WAIT: 'watch', EVIDENCE_BLOCKED: 'blocked', RISK_BLOCKED: 'risk', DATA_BLOCKED: 'data' })[status] || 'data'; }
async function scan() {
  await safeRun(async () => {
    loading.value = true;
    try {
      Object.assign(pool, (await quantApi.candidates({ ...form, minScore: Number(form.minScore), limit: Number(form.limit), minAverageAmount: Number(minAmountWan.value || 0) * 10000 })).data || {});
    } finally {
      loading.value = false;
    }
  }, '候选池扫描失败');
}
function decision(item) {
  uni.setStorageSync(SELECTED_SECURITY_KEY, item);
  go('/pages/decision/index');
}
onLoad(requireAuth);
</script>

<style scoped>
.form-grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:16rpx}.wide{grid-column:1/-1}.action-filter{display:flex;gap:10rpx;overflow-x:auto;padding:0 4rpx}.action-filter text{flex:0 0 auto;padding:12rpx 18rpx;border-radius:999rpx;background:#f3f6fa;color:#697386;font-size:23rpx}.action-filter text.active{background:#fff1f0;color:#cf1322;font-weight:700}.data-note{padding:20rpx;color:#8a641d;line-height:1.5;display:block}.action-ribbon{margin:14rpx 20rpx 0;padding:18rpx 20rpx;border:1rpx solid #dbeafe;border-radius:24rpx;background:linear-gradient(135deg,#f8fbff,#fff);display:flex;flex-direction:column;gap:8rpx}.action-ribbon>text:first-child{color:#1f2a44;font-size:25rpx;font-weight:700;line-height:1.45}.action-ribbon>text:nth-child(2){color:#7b8794;font-size:21rpx}.action-ribbon view{display:flex;flex-wrap:wrap;gap:8rpx}.action-ribbon view text{padding:5rpx 12rpx;border-radius:999rpx;background:#e6f4ff;color:#0958d9;font-size:20rpx}.industry-strip{margin:14rpx 20rpx 20rpx;padding:20rpx;border:1rpx solid #edf0f5;border-radius:24rpx;background:linear-gradient(135deg,#fff8f8,#fff)}.industry-title{display:flex;align-items:center;justify-content:space-between;margin-bottom:16rpx}.industry-title text:first-child{color:#202631;font-size:27rpx;font-weight:700}.industry-title text:last-child{color:#89919a;font-size:21rpx}.industry-row{display:grid;grid-template-columns:136rpx minmax(0,1fr) 62rpx;align-items:center;gap:14rpx;margin-top:14rpx;font-size:23rpx;color:#606976}.industry-row>text:first-child{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.industry-row>view{height:10rpx;border-radius:999rpx;background:#f1f4f7;overflow:hidden}.industry-row>view>text{display:block;height:100%;border-radius:999rpx;background:linear-gradient(90deg,#cf1322,#f59e0b)}.industry-row>text:last-child{color:#cf1322;text-align:right;font-weight:700}.candidate-card{overflow:hidden;border-radius:28rpx;box-shadow:0 14rpx 30rpx rgba(21,35,52,.07)}.candidate-head{padding:24rpx 24rpx 16rpx;display:grid;grid-template-columns:54rpx minmax(0,1fr) 112rpx;align-items:center;gap:14rpx}.rank{display:flex;align-items:center;justify-content:center;width:46rpx;height:46rpx;border-radius:50%;color:#fff;background:linear-gradient(135deg,#cf1322,#f59e0b);font-size:27rpx;font-weight:700}.score{text-align:right;display:flex;flex-direction:column}.score text:first-child{color:#cf1322;font-size:42rpx;font-weight:800;line-height:1}.score text:last-child{margin-top:6rpx;color:#89919a;font-size:19rpx}.action-badge{width:max-content;margin-top:8rpx;padding:4rpx 12rpx;border-radius:999rpx;font-size:20rpx}.action-badge.ready{background:#f6ffed;color:#389e0d}.action-badge.watch{background:#e6f4ff;color:#0958d9}.action-badge.blocked{background:#fff7e6;color:#d46b08}.action-badge.risk{background:#fff1f0;color:#cf1322}.action-badge.data{background:#f3f6fa;color:#697386}.action-note{margin:0 24rpx 18rpx;padding:16rpx 18rpx;border-radius:20rpx;background:#f8fafc;display:flex;flex-direction:column;gap:6rpx}.action-note>text:first-child{color:#253044;font-size:24rpx;font-weight:700;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.action-note>text:nth-child(2){color:#718096;font-size:21rpx;line-height:1.45}.next-step-list{display:flex;flex-direction:column;gap:4rpx;margin-top:4rpx}.next-step-list text{color:#475569;font-size:20rpx;line-height:1.45}.candidate-metrics{margin:0 24rpx 18rpx;display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:12rpx}.candidate-metrics view{padding:14rpx 16rpx;border-radius:20rpx;background:#f6f8fb;display:flex;flex-direction:column}.candidate-metrics text:first-child{color:#8b949f;font-size:20rpx}.candidate-metrics text:last-child{margin-top:7rpx;color:#202631;font-size:25rpx;font-weight:700}.up{color:#cf1322!important}.down{color:#07885a!important}.candidate-body{padding:0 24rpx 18rpx}.candidate-body>view{display:flex;gap:8rpx;overflow:hidden}.candidate-foot{padding:18rpx 24rpx;border-top:1rpx solid #edf0f2;display:flex;justify-content:space-between;align-items:center;color:#737b85;font-size:21rpx}.candidate-foot text:first-child{max-width:470rpx;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.candidate-foot text:last-child{color:#b42330;font-weight:700}.name{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.muted{margin-top:6rpx}
</style>
