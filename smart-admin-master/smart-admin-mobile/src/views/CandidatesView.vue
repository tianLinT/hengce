<template>
  <div class="page-stack candidates-page">
    <PageSection title="候选条件" description="基于本地完整日K和当前策略扫描">
      <div class="candidate-form">
        <a-segmented class="mode-picker" v-model:value="form.mode" :options="modeOptions" />
        <a-select v-model:value="form.securityType" :options="typeOptions" />
        <a-input-number v-model:value="form.minScore" :min="50" :max="95" addon-before="最低分" />
        <a-input-number v-model:value="form.limit" :min="5" :max="100" addon-before="数量" />
        <a-input-number v-model:value="minAmountWan" :min="0" addon-before="日均成交" addon-after="万" />
      </div>
    </PageSection>

    <a-button type="primary" size="large" block :loading="loading" @click="scan">
      {{ form.mode === 'INTRADAY' ? '盘中复评' : '扫描候选' }}
    </a-button>
    <a-segmented v-if="pool.generatedTime" class="action-filter" v-model:value="actionFilter" :options="actionFilterOptions" block />

    <PageSection v-if="pool.generatedTime" title="扫描结果" :description="(pool.quoteDate || '--') + ' · ' + (pool.scanScope || '')">
      <MetricGrid :items="summary" />
      <div v-if="pool.dataNote" class="section-body">
        <a-alert :type="pool.fullMarketComparable === false ? 'warning' : 'info'" show-icon :message="pool.dataNote" />
      </div>
      <div v-if="pool.multiHorizonEvidenceStatus !== 'AVAILABLE'" class="section-body">
        <a-alert :type="pool.multiHorizonEvidenceStatus === 'ERROR' ? 'error' : 'warning'" show-icon
          :message="'多周期证据：' + evidenceStatusText(pool.multiHorizonEvidenceStatus)"
          :description="pool.multiHorizonEvidenceNote || '当前保持横截面基础排序。'" />
      </div>
      <div v-if="topIndustryStats.length" class="industry-strip">
        <div class="industry-title"><strong>行业分布</strong><span>看机会是否过度集中</span></div>
        <div v-for="item in topIndustryStats" :key="industryNameOf(item)" class="industry-row">
          <span>{{ industryNameOf(item) }}</span>
          <i><b :style="{ width: industryShare(item) + '%' }"></b></i>
          <strong>{{ industryCount(item) }}只</strong>
          <small>入选{{ item.selectedCount || 0 }} · 均分{{ metricNumber(item.averageScore) }}</small>
        </div>
      </div>
      <div v-if="pool.diagnostics?.length" class="diagnostics">
        <span v-for="item in pool.diagnostics.slice(0,3)" :key="item">{{ item }}</span>
      </div>
      <div v-if="pool.recommendationActionNote || (pool.topWatchPoints || []).length" class="action-ribbon">
        <strong>{{ pool.recommendationActionNote || '推荐行动分层已生成' }}</strong>
        <small>当前显示 {{ candidates.length }} / {{ rawCandidates.length }} 只</small>
        <div v-if="(pool.topWatchPoints || []).length">
          <a-tag v-for="item in pool.topWatchPoints" :key="item" color="blue">{{ item }}</a-tag>
        </div>
      </div>
      <div v-if="(pool.horizonEvidences || []).length" class="horizon-evidence">
        <div class="evidence-head">
          <strong>多周期验证</strong>
          <span>Top-10 已扣交易成本</span>
        </div>
        <div class="evidence-grid">
          <div v-for="item in pool.horizonEvidences" :key="item.holdingDays">
            <span>{{ item.holdingDays }}日</span>
            <strong :class="valueClass(item.topKNetReturnPct)">{{ signedPercent(item.topKNetReturnPct) }}</strong>
            <small>RankIC {{ metricFour(item.rankIcMean) }} · 换手 {{ percent(item.topKTurnoverPct) }}</small>
          </div>
        </div>
        <div v-if="(pool.groupStabilities || []).length" class="group-evidence">
          <a-tag v-for="item in pool.groupStabilities.slice(0, 6)" :key="item.dimensionType + '-' + item.groupName" :color="groupColor(item.stabilityStatus)">
            {{ item.groupName }} {{ signedPercent(item.netSpreadPct) }}
          </a-tag>
        </div>
      </div>
    </PageSection>

    <div v-if="candidates.length" class="candidate-list">
      <article v-for="(item,index) in candidates" :key="item.securityId" class="candidate-card">
        <header>
          <b>{{ index + 1 }}</b>
          <div class="candidate-main">
            <strong>{{ item.securityName }}</strong>
            <span>{{ item.symbol }} · {{ industryRankText(item) }}</span>
          </div>
          <div class="score-card">
            <strong>{{ metricNumber(item.recommendationScore) }}</strong>
            <span>稳定推荐分</span>
            <small>横截面 {{ metricNumber(item.rawRecommendationScore) }} · 多周期 {{ metricNumber(item.multiHorizonScore) }}</small>
            <small>旧总分 {{ item.absoluteScore ?? item.totalScore ?? '--' }}</small>
            <small v-if="item.intraday">收盘 {{ item.closeScore }} · {{ scoreChange(item.scoreChange) }}</small>
          </div>
        </header>
        <div class="ranking-strip">
          <span>市场 <strong>{{ formatPercentile(item.marketPercentile) }}</strong></span>
          <span>行业 <strong>{{ formatPercentile(item.industryPercentile) }}</strong></span>
          <span>中性 <strong>{{ formatPercentile(item.industryNeutralPercentile) }}</strong></span>
          <a-tag :color="crossSectionStatusColor(item.crossSectionStatus)">{{ crossSectionStatusText(item.crossSectionStatus) }}</a-tag>
        </div>
        <div v-if="item.rankingNote" class="ranking-note">{{ item.rankingNote }}</div>
        <div class="stability-strip">
          <a-tag :color="confidenceColor(item.confidenceLevel)">{{ stabilityText(item.stabilityStatus) }}</a-tag>
          <a-tag :color="actionStatusColor(item.recommendationActionStatus)">{{ item.recommendationActionLabel || actionStatusText(item.recommendationActionStatus) }}</a-tag>
          <span>置信度 <strong>{{ confidence(item.recommendationConfidence) }}</strong></span>
          <span>观察 <strong>{{ item.observationDays || 0 }}日</strong></span>
          <span>排名 <strong>{{ rankChangeText(item.rankChange) }}</strong></span>
        </div>
        <div v-if="item.primaryPositiveSignal || item.primaryWatchPoint || item.recommendationSummary" class="action-note">
          <strong>{{ item.primaryPositiveSignal || '综合评分入池' }} · {{ item.manualReviewReadinessLabel || '待复核' }} {{ item.manualReviewReadinessScore ?? '--' }}</strong>
          <span>{{ item.primaryWatchPoint || item.recommendationSummary || '等待更多前向表现确认' }}</span>
          <ul v-if="(item.recommendationNextSteps || []).length">
            <li v-for="step in (item.recommendationNextSteps || []).slice(0, 3)" :key="step">{{ step }}</li>
          </ul>
        </div>
        <div v-if="(item.horizonScores || []).length" class="candidate-horizons">
          <span v-for="horizon in item.horizonScores" :key="horizon.holdingDays">{{ horizon.holdingDays }}日 <strong>{{ metricNumber(horizon.score) }}</strong></span>
        </div>
        <div v-if="(item.invalidationReasons || []).length" class="invalidation-note">
          {{ item.invalidationReasons.slice(0, 2).join('；') }}
        </div>
        <div class="candidate-metrics">
          <div><span>{{ item.intraday ? '实时现价' : '收盘价' }}</span><strong>{{ price(item.intraday ? item.currentPrice : item.closePrice) }}</strong></div>
          <div><span>止损线</span><strong class="down">{{ price(item.stopLoss) }}</strong></div>
          <div><span>观察目标</span><strong class="up">{{ price(item.targetPrice) }}</strong></div>
        </div>
        <div class="candidate-reasons">
          <a-tag v-for="reason in (item.reasons || []).slice(0,3)" :key="reason">{{ reason }}</a-tag>
          <a-tag v-if="!item.fundamentalAvailable">基本面未参与</a-tag>
        </div>
        <footer>
          <span>买入区间 {{ price(item.entryLow) }} - {{ price(item.entryHigh) }}</span>
          <a-button type="link" @click="analyze(item)">个股决策</a-button>
        </footer>
      </article>
    </div>

    <div v-else-if="!loading" class="empty-block"><a-empty description="设置条件后扫描量化候选" /></div>
  </div>
</template>

<script setup>
import { computed, reactive, ref } from 'vue';
import { useRouter } from 'vue-router';
import PageSection from '@/components/PageSection.vue';
import MetricGrid from '@/components/MetricGrid.vue';
import { quantApi } from '@/api';
import { price } from '@/utils/format';

const router = useRouter();
const loading = ref(false);
const minAmountWan = ref(0);
const actionFilter = ref('ALL');
const pool = reactive({});
const form = reactive({ mode: 'CLOSE', securityType: 'STOCK', minScore: 50, limit: 20 });
const modeOptions = [{ label: '收盘筛选', value: 'CLOSE' }, { label: '盘中判断', value: 'INTRADAY' }];
const typeOptions = [{ label: 'A股', value: 'STOCK' }, { label: 'ETF', value: 'ETF' }, { label: '全部', value: 'ALL' }];
const rawCandidates = computed(() => pool.candidates || []);
const candidates = computed(() => {
  const list = rawCandidates.value;
  if (actionFilter.value === 'ALL') return list;
  if (actionFilter.value === 'ACTIONABLE') return list.filter((item) => ['RESEARCH_READY', 'WATCH_WAIT'].includes(item.recommendationActionStatus));
  if (actionFilter.value === 'BLOCKED') return list.filter((item) => ['RISK_BLOCKED', 'EVIDENCE_BLOCKED', 'DATA_BLOCKED'].includes(item.recommendationActionStatus));
  return list.filter((item) => item.recommendationActionStatus === actionFilter.value);
});
const industryStats = computed(() => {
  if ((pool.industryStats || []).length) return pool.industryStats;
  const map = new Map();
  rawCandidates.value.forEach((item) => {
    const industry = item.industryName || '行业待补充';
    map.set(industry, (map.get(industry) || 0) + 1);
  });
  return [...map.entries()].sort((a, b) => b[1] - a[1])
    .map(([industryName, count]) => ({ industryName, qualifiedCount: count, selectedCount: count }));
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
  { label: '最高推荐分', value: metricNumber(candidates.value[0]?.recommendationScore) },
  { label: '稳定排序', value: pool.rankingHistoryAvailable ? '历史可用' : '降级', note: rankingMethodText(pool.rankingMethodVersion) },
  { label: '多周期证据', value: evidenceStatusText(pool.multiHorizonEvidenceStatus), note: pool.multiHorizonEvidenceMethodVersion || '暂无协议版本' },
  { label: '最高旧总分', value: String(pool.highestScore ?? '--') },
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

function industryNameOf(item) { return item?.industryName || item?.[0] || '行业待补充'; }
function industryCount(item) { return Number(item?.qualifiedCount ?? item?.count ?? item?.[1] ?? 0); }
function industryShare(item) {
  if (item?.concentrationPct != null) return Math.max(8, Math.round(Number(item.concentrationPct || 0)));
  const total = rawCandidates.value.length;
  return total ? Math.max(8, Math.round(industryCount(item) / total * 100)) : 0;
}
function actionCount(status) { return rawCandidates.value.filter((item) => item.recommendationActionStatus === status).length; }
function metricNumber(value) { return value == null ? '--' : Number(value).toFixed(1); }
function metricFour(value) { return value == null ? '--' : Number(value).toFixed(4); }
function percent(value) { return value == null ? '--' : `${Number(value).toFixed(1)}%`; }
function signedPercent(value) {
  if (value == null) return '--';
  const number = Number(value);
  return `${number > 0 ? '+' : ''}${number.toFixed(2)}%`;
}
function valueClass(value) { return Number(value) > 0 ? 'up' : Number(value) < 0 ? 'down' : ''; }
function formatPercentile(value) { return value == null ? '--' : `P${Number(value).toFixed(1)}`; }
function crossSectionStatusText(status) { return ({ AVAILABLE: '全市场有效', LOCAL_SAMPLE: '本地样本', SMALL_SAMPLE: '小样本回退', INDUSTRY_MISSING: '行业缺失', TYPE_FALLBACK: '同类不足' })[status] || '待计算'; }
function crossSectionStatusColor(status) { return status === 'AVAILABLE' ? 'green' : status === 'LOCAL_SAMPLE' ? 'blue' : status === 'SMALL_SAMPLE' ? 'orange' : 'default'; }
function industryRankText(item) {
  const industry = item.industryName || '行业待补充';
  return item.industryRank ? `${industry} · 行业第${item.industryRank}/${item.industryCandidateCount || '--'}` : industry;
}
function scoreChange(value) {
  const n = Number(value || 0);
  return (n > 0 ? '+' : '') + n + '分';
}
function rankingMethodText(value) { return ({ MULTI_HORIZON_STABILITY_V1: '多周期稳定 V1', MULTI_HORIZON_STABILITY_V2: '多周期稳定 V2', MULTI_HORIZON_STABILITY_V3: '合格证据稳定 V3' })[value] || value || '旧排序'; }
function evidenceStatusText(value) { return ({ AVAILABLE: '已通过并参与排序', UNQUALIFIED: '验证未通过', MISSING: '尚未生成', INCOMPATIBLE: '协议不兼容', INVALID: '结果无效', ERROR: '读取失败', SIMULATION: '模拟不读取' })[value] || '状态未知'; }
function stabilityText(value) { return ({ STABLE: '相对稳定', OBSERVING: '观察中', RANK_JUMP: '排名跳变', HORIZON_DIVERGED: '周期分歧', NEGATIVE_EVIDENCE: '证据偏弱', EVIDENCE_MISSING: '证据不足' })[value] || '待观察'; }
function confidenceColor(value) { return ({ HIGH: 'green', MEDIUM: 'blue', LOW: 'orange' })[value] || 'default'; }
function actionStatusText(status) { return ({ RESEARCH_READY: '可重点研究', WATCH_WAIT: '观察等待', EVIDENCE_BLOCKED: '证据不足', RISK_BLOCKED: '风险阻断', DATA_BLOCKED: '数据待确认' })[status] || '待判断'; }
function actionStatusColor(status) { return ({ RESEARCH_READY: 'green', WATCH_WAIT: 'blue', EVIDENCE_BLOCKED: 'orange', RISK_BLOCKED: 'red', DATA_BLOCKED: 'default' })[status] || 'default'; }
function groupColor(value) { return ({ POSITIVE: 'green', WEAK: 'orange', INSUFFICIENT: 'default' })[value] || 'default'; }
function confidence(value) { return value == null ? '--' : `${Number(value).toFixed(1)}%`; }
function rankChangeText(value) {
  if (value == null) return '新入选';
  const number = Number(value);
  if (number === 0) return '持平';
  return number > 0 ? `上升${number}` : `下降${Math.abs(number)}`;
}
async function scan() {
  loading.value = true;
  try {
    Object.assign(pool, (await quantApi.candidates({ ...form, minAverageAmount: Number(minAmountWan.value || 0) * 10000 })).data || {});
  } finally {
    loading.value = false;
  }
}
function analyze(item) {
  localStorage.setItem('hengce_mobile_security', JSON.stringify(item));
  router.push('/decision');
}
</script>

<style scoped>
.candidates-page { padding-bottom: 14px; }
.candidate-form { padding: 14px; display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; }
.mode-picker { grid-column: 1 / -1; }
.candidate-form > * { width: 100%; }
.action-filter { width: 100%; }
.section-body { margin-top: 10px; }
.industry-strip { margin-top: 12px; padding: 12px; border: 1px solid #edf0f5; border-radius: 14px; background: linear-gradient(135deg, #fff8f8, #ffffff); }
.industry-title { display: flex; align-items: baseline; justify-content: space-between; margin-bottom: 10px; }
.industry-title strong { color: #202631; font-size: 14px; }
.industry-title span { color: #89919a; font-size: 11px; }
.industry-row { display: grid; grid-template-columns: 78px minmax(0, 1fr) 38px; align-items: center; gap: 8px; margin-top: 8px; color: #606976; font-size: 12px; }
.industry-row small { grid-column: 1 / -1; color: #9aa2ad; font-size: 10px; }
.industry-row > span { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.industry-row i { height: 6px; border-radius: 999px; background: #f1f4f7; overflow: hidden; }
.industry-row b { display: block; height: 100%; border-radius: inherit; background: linear-gradient(90deg, #cf1322, #f59e0b); }
.industry-row strong { color: #cf1322; text-align: right; }
.diagnostics { padding: 10px 0 0; display: flex; flex-direction: column; gap: 5px; }
.diagnostics span { color: #9a6510; font-size: 11px; line-height: 1.5; }
.action-ribbon { margin-top: 10px; padding: 11px 12px; border: 1px solid #dbeafe; border-radius: 12px; background: linear-gradient(135deg, #f8fbff, #fff); display: flex; flex-direction: column; gap: 5px; }
.action-ribbon strong { color: #1f2a44; font-size: 13px; line-height: 1.45; }
.action-ribbon small { color: #7b8794; font-size: 11px; }
.action-ribbon div { display: flex; flex-wrap: wrap; gap: 5px; }
.action-ribbon .ant-tag { margin: 0; }
.horizon-evidence { margin-top: 12px; padding-top: 12px; border-top: 1px solid #edf0f2; }
.evidence-head { display: flex; align-items: baseline; justify-content: space-between; }
.evidence-head strong { color: #202631; font-size: 14px; }
.evidence-head span { color: #89919a; font-size: 10px; }
.evidence-grid { margin-top: 9px; display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 7px; }
.evidence-grid > div { min-width: 0; padding: 9px; border-radius: 10px; background: #f6f8fb; display: flex; flex-direction: column; }
.evidence-grid span { color: #7d8794; font-size: 10px; }
.evidence-grid strong { margin-top: 3px; color: #293241; font-size: 15px; }
.evidence-grid small { margin-top: 3px; overflow: hidden; color: #8d96a2; font-size: 9px; text-overflow: ellipsis; white-space: nowrap; }
.group-evidence { margin-top: 8px; display: flex; gap: 5px; overflow-x: auto; scrollbar-width: none; }
.group-evidence::-webkit-scrollbar { display: none; }
.group-evidence .ant-tag { flex: 0 0 auto; margin: 0; border-radius: 999px; }
.candidate-list { display: flex; flex-direction: column; gap: 12px; }
.candidate-card { overflow: hidden; border: 1px solid #e5eaf0; border-radius: 16px; background: linear-gradient(180deg, #fff, #fbfcfe); box-shadow: 0 10px 22px rgba(21, 35, 52, 0.06); }
.candidate-card header { padding: 14px; display: grid; grid-template-columns: 32px minmax(0, 1fr) 70px; align-items: center; gap: 10px; }
.candidate-card header > b { display: inline-flex; align-items: center; justify-content: center; width: 28px; height: 28px; border-radius: 50%; color: #fff; background: linear-gradient(135deg, #cf1322, #f59e0b); font-size: 15px; }
.candidate-main { min-width: 0; display: flex; flex-direction: column; }
.candidate-main strong { overflow: hidden; color: #202631; font-size: 16px; text-overflow: ellipsis; white-space: nowrap; }
.candidate-main span { margin-top: 3px; color: #89919a; font-size: 11px; }
.score-card { text-align: right; display: flex; flex-direction: column; }
.score-card strong { color: #cf1322; font-size: 24px; line-height: 1; }
.score-card span, .score-card small { margin-top: 3px; color: #89919a; font-size: 10px; white-space: nowrap; }
.ranking-strip { margin: 0 14px 10px; padding: 9px 10px; display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)) auto; align-items: center; gap: 6px; border-radius: 12px; background: #f6f8fb; }
.ranking-strip > span { display: flex; flex-direction: column; color: #8b949f; font-size: 10px; }
.ranking-strip > span strong { margin-top: 2px; color: #354052; font-size: 12px; }
.ranking-strip .ant-tag { margin: 0; white-space: nowrap; }
.ranking-note { margin: -2px 14px 10px; color: #8a6330; font-size: 10px; line-height: 1.45; }
.stability-strip { margin: 0 14px 9px; display: flex; align-items: center; gap: 8px; color: #89919a; font-size: 10px; }
.stability-strip .ant-tag { margin: 0; }
.stability-strip span { white-space: nowrap; }
.stability-strip strong { color: #354052; font-weight: 600; }
.action-note { margin: 0 14px 9px; padding: 9px 10px; border-radius: 12px; background: #f8fafc; display: flex; flex-direction: column; gap: 4px; }
.action-note strong { overflow: hidden; color: #253044; font-size: 12px; text-overflow: ellipsis; white-space: nowrap; }
.action-note span { display: -webkit-box; overflow: hidden; color: #718096; font-size: 11px; line-height: 1.45; -webkit-line-clamp: 2; -webkit-box-orient: vertical; }
.action-note ul { margin: 2px 0 0; padding-left: 16px; color: #475569; font-size: 10px; line-height: 1.45; }
.action-note li { margin: 0; }
.candidate-horizons { margin: 0 14px 9px; padding: 7px 9px; display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 5px; border-radius: 10px; background: #fff7f7; color: #8b7375; font-size: 10px; }
.candidate-horizons span { text-align: center; white-space: nowrap; }
.candidate-horizons strong { color: #a61d24; }
.invalidation-note { margin: -2px 14px 10px; padding-left: 8px; border-left: 2px solid #faad14; color: #8a6330; font-size: 10px; line-height: 1.5; }
.candidate-metrics { margin: 0 14px 12px; display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px; }
.candidate-metrics div { padding: 9px 10px; border-radius: 12px; background: #f6f8fb; display: flex; flex-direction: column; }
.candidate-metrics span { color: #8b949f; font-size: 10px; }
.candidate-metrics strong { margin-top: 4px; color: #202631; font-size: 14px; }
.up { color: #cf1322 !important; }
.down { color: #07885a !important; }
.candidate-reasons { padding: 0 14px 12px; display: flex; gap: 5px; overflow: hidden; }
.candidate-reasons .ant-tag { margin: 0; border-radius: 999px; }
.candidate-card footer { min-height: 46px; padding: 6px 8px 6px 14px; border-top: 1px solid #edf0f2; display: flex; align-items: center; justify-content: space-between; }
.candidate-card footer span { color: #737b85; font-size: 11px; }
</style>

