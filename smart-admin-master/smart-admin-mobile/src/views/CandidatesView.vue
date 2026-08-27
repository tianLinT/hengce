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

    <PageSection v-if="pool.generatedTime" title="扫描结果" :description="(pool.quoteDate || '--') + ' · ' + (pool.scanScope || '')">
      <MetricGrid :items="summary" />
      <div v-if="pool.dataNote" class="section-body">
        <a-alert :type="pool.fullMarketComparable === false ? 'warning' : 'info'" show-icon :message="pool.dataNote" />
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
            <strong>{{ item.totalScore }}</strong>
            <span>{{ item.intraday ? '盘中临时' : '收盘评分' }}</span>
            <small v-if="item.intraday">收盘 {{ item.closeScore }} · {{ scoreChange(item.scoreChange) }}</small>
          </div>
        </header>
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
const pool = reactive({});
const form = reactive({ mode: 'CLOSE', securityType: 'STOCK', minScore: 50, limit: 20 });
const modeOptions = [{ label: '收盘筛选', value: 'CLOSE' }, { label: '盘中判断', value: 'INTRADAY' }];
const typeOptions = [{ label: 'A股', value: 'STOCK' }, { label: 'ETF', value: 'ETF' }, { label: '全部', value: 'ALL' }];
const candidates = computed(() => pool.candidates || []);
const industryStats = computed(() => {
  if ((pool.industryStats || []).length) return pool.industryStats;
  const map = new Map();
  candidates.value.forEach((item) => {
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
  { label: '最高评分', value: String(pool.highestScore ?? '--') },
]);

function industryNameOf(item) { return item?.industryName || item?.[0] || '行业待补充'; }
function industryCount(item) { return Number(item?.qualifiedCount ?? item?.count ?? item?.[1] ?? 0); }
function industryShare(item) {
  if (item?.concentrationPct != null) return Math.max(8, Math.round(Number(item.concentrationPct || 0)));
  const total = candidates.value.length;
  return total ? Math.max(8, Math.round(industryCount(item) / total * 100)) : 0;
}
function metricNumber(value) { return value == null ? '--' : Number(value).toFixed(1); }
function industryRankText(item) {
  const industry = item.industryName || '行业待补充';
  return item.industryRank ? `${industry} · 行业第${item.industryRank}/${item.industryCandidateCount || '--'}` : industry;
}
function scoreChange(value) {
  const n = Number(value || 0);
  return (n > 0 ? '+' : '') + n + '分';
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

