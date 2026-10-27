<template>
  <div class="insight-page" :class="`view-${view}`">
    <section class="insight-hero">
      <div class="hero-copy">
        <span class="hero-eyebrow">A股实时看盘 · {{ viewName }}</span>
        <h1>{{ title }}</h1>
        <p>{{ description }}</p>
        <div class="hero-tags">
          <span>{{ result.tradeDate || tradeDate }}</span>
          <span>{{ cacheMeta.savedAt ? '缓存先行，后台刷新' : '实时刷新' }}</span>
          <span v-if="warnings.length">{{ warnings.length }} 个补充榜单待恢复</span>
        </div>
      </div>
      <div class="hero-dashboard">
        <div class="hero-main-metric">
          <span>{{ heroLabel }}</span>
          <strong>{{ formatNumber(heroValue) }}</strong>
          <small>{{ result.dataTime ? formatTime(result.dataTime) : '等待刷新' }}</small>
        </div>
        <div class="hero-mini-grid">
          <div><span>榜单</span><b>{{ tableSections.length }}</b></div>
          <div><span>记录</span><b>{{ formatNumber(totalRows) }}</b></div>
          <div><span>状态</span><b>{{ warnings.length ? '部分可用' : '正常' }}</b></div>
        </div>
      </div>
    </section>

    <section class="insight-control-card">
      <div class="control-title">
        <div>
          <strong>筛选条件</strong>
          <span>按范围、日期和数量快速切换观察口径</span>
        </div>
        <a-button type="primary" :loading="loading" @click="loadData(true)"><ReloadOutlined />刷新数据</a-button>
      </div>
      <a-form class="smart-query-form insight-toolbar" layout="inline">
        <a-form-item v-if="view === 'flow'" label="资金范围">
          <a-segmented v-model:value="scope" :options="flowScopes" @change="loadData()" />
        </a-form-item>
        <a-form-item v-if="view === 'changes'" label="异动范围">
          <a-segmented v-model:value="scope" :options="changeScopes" @change="loadData()" />
        </a-form-item>
        <a-form-item v-if="view === 'changes' && scope === 'stock'" label="异动类型">
          <a-select v-model:value="changeType" show-search :options="changeTypes" style="width: 180px" @change="loadData()" />
        </a-form-item>
        <a-form-item v-if="view === 'limit'" label="复盘范围">
          <a-segmented v-model:value="scope" :options="limitScopes" @change="loadData()" />
        </a-form-item>
        <a-form-item v-if="view === 'heat' || view === 'limit'" label="交易日期">
          <a-date-picker v-model:value="tradeDate" value-format="YYYY-MM-DD" :disabled-date="disabledFutureDate" @change="loadData()" />
        </a-form-item>
        <a-form-item label="显示数量">
          <a-select v-model:value="limit" :options="limitOptions" style="width: 100px" @change="loadData()" />
        </a-form-item>
      </a-form>
    </section>

    <section class="insight-summary-strip">
      <div v-for="item in summaryCards" :key="item.label" class="summary-card" :class="`tone-${item.tone}`">
        <span>{{ item.label }}</span>
        <strong>{{ item.value }}</strong>
        <small>{{ item.note }}</small>
      </div>
    </section>

    <a-alert class="source-note" type="info" show-icon :message="`公开市场数据 · ${result.tradeDate || tradeDate}`" :description="cacheDescription" />
    <a-alert v-if="warnings.length" class="warning-note" type="warning" show-icon :message="warningTitle" :description="warnings.join('；')" />
    <a-alert v-if="errorMessage" class="error-note" type="error" show-icon :message="errorMessage">
      <template #action><a-button size="small" @click="loadData(true)">重新加载</a-button></template>
    </a-alert>

    <MarketHeatOverview v-if="view === 'heat' && heatActivity" :section="heatActivity" :data-time="result.dataTime" />

    <a-spin :spinning="loading">
      <div v-if="tableSections.length" class="dataset-stack">
        <section v-for="(section, index) in tableSections" :key="section.key" class="dataset-section">
          <header>
            <div class="section-title-block">
              <span class="section-index">{{ String(index + 1).padStart(2, '0') }}</span>
              <div>
                <h2>{{ section.title }}</h2>
                <p>{{ sectionSummary(section) }}</p>
              </div>
            </div>
            <div class="section-meta">
              <a-tag :color="sectionTone(section.key)">{{ sourceLabel(section.key) }}</a-tag>
              <span>{{ section.rows?.length || 0 }}/{{ section.total || 0 }}</span>
            </div>
          </header>
          <InsightDataTable :section="section" />
        </section>
      </div>
      <QuantState v-else-if="errorMessage" type="error" title="看盘数据加载失败" :description="errorMessage" action-text="刷新数据" @action="loadData(true)" />
      <QuantState v-else-if="!loading" type="empty" title="当前筛选没有可用数据" description="可以切换日期、范围或稍后重试；公开市场数据偶尔会出现空返回。" />
    </a-spin>

    <p class="risk-note">热度、资金、异动和涨停数据用于观察市场状态，不等于买入信号；真实交易仍需结合量化评分、风险门禁和持仓情况人工确认。</p>
  </div>
</template>

<script setup>
import { computed, onActivated, onMounted, ref } from 'vue';
import dayjs from 'dayjs';
import { ReloadOutlined } from '@ant-design/icons-vue';
import { quantApi } from '/@/api/business/quant/quant-api';
import { cacheTime, hasRows, readCache, writeCache } from '/@/utils/stale-cache';
import { smartSentry } from '/@/lib/smart-sentry';
import InsightDataTable from './insight-data-table.vue';
import QuantState from '/@/views/business/quant/components/QuantState.vue';
import MarketHeatOverview from './market-heat-overview.vue';

const props = defineProps({
  view: { type: String, required: true },
  title: { type: String, required: true },
  description: { type: String, required: true },
});

const today = dayjs().format('YYYY-MM-DD');
const tradeDate = ref(today);
const loading = ref(false);
const errorMessage = ref('');
const cacheMeta = ref({ savedAt: 0, stale: false });
const currentCacheKey = ref('');
const result = ref({ sections: [], warnings: [] });
let requestVersion = 0;
let requestInFlight = false;
let lastLoadAt = 0;
const scope = ref({ flow: 'industry', changes: 'stock', limit: 'pool' }[props.view] || '');
const changeType = ref('大笔买入');
const limit = ref(100);
const sections = computed(() => result.value.sections || []);
const totalRows = computed(() => sections.value.reduce((total, item) => total + Number(item.total || 0), 0));
const warnings = computed(() => result.value.warnings || []);
const heatActivity = computed(() => props.view === 'heat' ? sections.value.find((item) => item.key === 'market-activity') : null);
const tableSections = computed(() => props.view === 'heat' ? sections.value.filter((item) => item.key !== 'market-activity') : sections.value);
const activityValue = computed(() => heatActivity.value?.rows?.find((item) => item.item === '活跃度')?.value || '--');
const upCount = computed(() => Number(heatActivity.value?.rows?.find((item) => item.item === '上涨')?.value || 0));
const downCount = computed(() => Number(heatActivity.value?.rows?.find((item) => item.item === '下跌')?.value || 0));
const upShare = computed(() => upCount.value + downCount.value ? upCount.value / (upCount.value + downCount.value) * 100 : 0);
const marketMood = computed(() => upShare.value >= 55 ? '偏强' : upShare.value >= 45 ? '均衡' : upShare.value >= 35 ? '偏弱' : '弱势');
const warningTitle = computed(() => `${warnings.value.length}个补充榜单暂不可用，核心市场统计正常`);
const cacheDescription = computed(() => {
  const base = result.value.dataNote || '盘中数据会持续变化。';
  return cacheMeta.value.savedAt ? base + ' · 先显示缓存 ' + cacheTime(cacheMeta.value.savedAt) + (cacheMeta.value.stale ? '，后台刷新中' : '') : base;
});
const heroValue = computed(() => props.view === 'heat' && heatActivity.value ? activityValue.value : totalRows.value);
const heroLabel = computed(() => props.view === 'heat' && heatActivity.value ? `市场活跃度 · ${marketMood.value}` : '当前记录');
const viewName = computed(() => ({ heat: '市场热度', flow: '资金流向', changes: '盘中异动', limit: '涨停复盘' })[props.view] || '看盘研究');
const activeScopeLabel = computed(() => {
  const options = props.view === 'flow' ? flowScopes : props.view === 'changes' ? changeScopes : props.view === 'limit' ? limitScopes : [];
  return options.find((item) => item.value === scope.value)?.label || '全局';
});
const summaryCards = computed(() => [
  { label: '当前范围', value: activeScopeLabel.value, note: props.view === 'changes' && scope.value === 'stock' ? changeType.value : '当前筛选口径', tone: 'blue' },
  { label: '榜单数量', value: `${tableSections.value.length} 个`, note: '当前页面可分析的数据块', tone: 'gray' },
  { label: '记录总数', value: formatNumber(totalRows.value), note: `单榜最多展示 ${limit.value} 条`, tone: 'red' },
  { label: '数据时间', value: result.value.dataTime ? formatTime(result.value.dataTime).slice(11, 16) : '--', note: result.value.tradeDate || tradeDate.value, tone: warnings.value.length ? 'orange' : 'green' },
]);

const flowScopes = [
  { label: '行业', value: 'industry' }, { label: '概念', value: 'concept' },
  { label: '个股', value: 'stock' }, { label: '大单', value: 'big-deal' }, { label: '全市场', value: 'market' },
];
const changeScopes = [{ label: '个股异动', value: 'stock' }, { label: '板块异动', value: 'sector' }];
const limitScopes = [
  { label: '涨停池', value: 'pool' }, { label: '强势股', value: 'strong' },
  { label: '炸板股', value: 'broken' }, { label: '跌停股', value: 'limit-down' }, { label: '昨日涨停', value: 'previous' },
];
const changeTypes = [
  '大笔买入', '火箭发射', '快速反弹', '封涨停板', '打开跌停板', '有大卖盘', '竞价上涨',
  '高开5日线', '向上缺口', '60日新高', '60日大幅上涨', '加速下跌', '高台跳水',
  '大笔卖出', '封跌停板', '打开涨停板', '有大买盘', '竞价下跌', '低开5日线',
  '向下缺口', '60日新低', '60日大幅下跌',
].map((value) => ({ label: value, value }));
const limitOptions = [50, 100, 200, 500].map((value) => ({ label: value, value }));

function cacheKey() {
  return ['pc:market-insight', props.view, scope.value, tradeDate.value, changeType.value, limit.value].join(':');
}
async function loadData(forceRefresh = false) {
  const currentRequestVersion = ++requestVersion;
  requestInFlight = true;
  const key = cacheKey();
  const cached = !forceRefresh ? readCache(key) : null;
  if (cached?.data) {
    result.value = cached.data;
    cacheMeta.value = { savedAt: cached.savedAt, stale: cached.stale };
  }
  const keyChanged = currentCacheKey.value !== key;
  const showLoading = forceRefresh || (!cached && (keyChanged || !sections.value.length));
  if (showLoading) loading.value = true;
  try {
    const response = await quantApi.getMarketInsight(props.view, {
      scope: scope.value,
      tradeDate: tradeDate.value,
      changeType: changeType.value,
      limit: limit.value,
      forceRefresh,
    });
    if (currentRequestVersion !== requestVersion) return;
    const data = response.data || { sections: [], warnings: [] };
    result.value = data;
    currentCacheKey.value = key;
    cacheMeta.value = { savedAt: 0, stale: false };
    errorMessage.value = '';
    lastLoadAt = Date.now();
    if (hasRows(data, ['sections'])) writeCache(key, data);
  } catch (error) {
    if (currentRequestVersion !== requestVersion) return;
    errorMessage.value = '看盘数据加载失败，当前仍保留上一次可用结果。';
    smartSentry.captureError(error);
  } finally {
    if (currentRequestVersion === requestVersion) {
      requestInFlight = false;
      if (showLoading) loading.value = false;
    }
  }
}
function disabledFutureDate(current) { return current && current > dayjs().endOf('day'); }
function formatTime(value) { return String(value).replace('T', ' '); }
function formatNumber(value) {
  if (value === '--') return value;
  const number = Number(value || 0);
  return Number.isFinite(number) ? number.toLocaleString('zh-CN') : String(value || '--');
}
function sourceLabel(key) {
  if (key.includes('activity')) return '市场宽度';
  if (key.includes('search')) return '热点搜索';
  if (key.includes('fund-flow')) return '资金榜单';
  if (key.includes('limit')) return '涨跌停池';
  if (key.includes('change')) return '异动榜单';
  return '公开数据';
}
function sectionTone(key) {
  if (key.includes('fund-flow')) return 'blue';
  if (key.includes('limit')) return 'red';
  if (key.includes('change')) return 'orange';
  if (key.includes('search')) return 'purple';
  return 'default';
}
function sectionSummary(section) {
  const total = Number(section.total || 0).toLocaleString('zh-CN');
  const shown = Number(section.rows?.length || 0).toLocaleString('zh-CN');
  return `返回 ${total} 条，当前展示 ${shown} 条 · 点击表头可按字段排序查看`;
}

onMounted(() => loadData());
onActivated(() => {
  if (loading.value || requestInFlight) return;
  if (lastLoadAt && Date.now() - lastLoadAt < 60 * 1000) return;
  loadData();
});
</script>

<style scoped lang="less">
.insight-page { min-height: 100%; padding: 18px; background: radial-gradient(circle at 20% 0, rgba(201,31,50,.08), transparent 28%), #f3f5f8; color: #20252b; }
.insight-hero { position: relative; overflow: hidden; min-height: 188px; padding: 28px 30px; border-radius: 18px; background: linear-gradient(135deg, #8d1422 0%, #bd2638 48%, #262b36 100%); color: #fff; display: grid; grid-template-columns: minmax(0, 1fr) 360px; align-items: stretch; gap: 28px; box-shadow: 0 16px 34px rgba(127, 25, 39, .22); }
.insight-hero::before { content: ''; position: absolute; inset: -80px -60px auto auto; width: 260px; height: 260px; border-radius: 50%; background: rgba(255,255,255,.12); }
.hero-copy { position: relative; min-width: 0; display: flex; flex-direction: column; justify-content: center; }
.hero-eyebrow { width: fit-content; padding: 4px 10px; border: 1px solid rgba(255,255,255,.22); border-radius: 999px; background: rgba(255,255,255,.1); color: rgba(255,255,255,.82); font-size: 12px; }
.insight-hero h1 { margin: 12px 0 8px; color: #fff; font-size: 31px; line-height: 1.15; letter-spacing: .5px; }
.insight-hero p { max-width: 760px; margin: 0; color: rgba(255,255,255,.82); font-size: 14px; line-height: 1.7; }
.hero-tags { margin-top: 18px; display: flex; flex-wrap: wrap; gap: 8px; }
.hero-tags span { padding: 5px 10px; border-radius: 999px; background: rgba(255,255,255,.12); color: rgba(255,255,255,.86); font-size: 12px; }
.hero-dashboard { position: relative; padding: 16px; border: 1px solid rgba(255,255,255,.18); border-radius: 16px; background: rgba(18, 22, 30, .26); backdrop-filter: blur(8px); display: grid; grid-template-rows: 1fr auto; gap: 14px; }
.hero-main-metric { display: flex; flex-direction: column; justify-content: center; }
.hero-main-metric span, .hero-main-metric small, .hero-mini-grid span { color: rgba(255,255,255,.72); }
.hero-main-metric strong { margin: 8px 0 6px; color: #fff; font-size: 38px; line-height: 1; }
.hero-mini-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px; }
.hero-mini-grid div { min-width: 0; padding: 10px; border-radius: 12px; background: rgba(255,255,255,.1); display: flex; flex-direction: column; gap: 4px; }
.hero-mini-grid b { color: #fff; font-size: 16px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.insight-control-card { margin: 16px 0 12px; padding: 15px 16px; border: 1px solid #e4e8ef; border-radius: 14px; background: rgba(255,255,255,.94); box-shadow: 0 10px 24px rgba(31,45,61,.05); }
.control-title { margin-bottom: 12px; display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; }
.control-title strong { display: block; color: #1f2733; font-size: 15px; }.control-title span { color: #7b838e; font-size: 12px; }
.insight-toolbar { margin: 0; padding: 0; background: transparent; border: 0; }
.insight-summary-strip { margin-bottom: 12px; display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; }
.summary-card { min-width: 0; padding: 14px 16px; border: 1px solid #e7ebf1; border-radius: 14px; background: #fff; box-shadow: 0 8px 18px rgba(31,45,61,.04); display: flex; flex-direction: column; gap: 5px; }
.summary-card span { color: #7b838e; font-size: 12px; }.summary-card strong { color: #1f2733; font-size: 22px; line-height: 1.15; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }.summary-card small { color: #8b929c; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.summary-card.tone-red { border-top: 3px solid #cf1322; }.summary-card.tone-blue { border-top: 3px solid #1677ff; }.summary-card.tone-green { border-top: 3px solid #168f63; }.summary-card.tone-orange { border-top: 3px solid #d46b08; }.summary-card.tone-gray { border-top: 3px solid #69717d; }
.source-note, .warning-note, .error-note { margin-bottom: 12px; border-radius: 10px; }
.dataset-stack { display: flex; flex-direction: column; gap: 14px; }
.dataset-section { overflow: hidden; border: 1px solid #e3e8ef; border-radius: 15px; background: #fff; box-shadow: 0 12px 28px rgba(31,45,61,.05); }
.dataset-section > header { min-height: 74px; padding: 14px 16px; border-bottom: 1px solid #eef1f5; background: linear-gradient(180deg, #fff 0%, #fafbfd 100%); display: flex; align-items: center; justify-content: space-between; gap: 16px; }
.section-title-block { min-width: 0; display: flex; align-items: center; gap: 12px; }
.section-index { flex: none; width: 38px; height: 38px; border-radius: 12px; background: #f4f6fa; color: #a11d2b; font-weight: 700; display: inline-flex; align-items: center; justify-content: center; }
.dataset-section h2 { margin: 0; color: #1f2733; font-size: 17px; letter-spacing: 0; }.dataset-section p { margin: 5px 0 0; color: #7d858e; font-size: 12px; }
.section-meta { flex: none; display: flex; align-items: center; gap: 8px; color: #8b929c; font-size: 12px; }
.risk-note { margin: 14px 2px 0; padding: 11px 13px; border-left: 3px solid #d46b08; border-radius: 8px; background: #fff7e6; color: #826064; font-size: 12px; line-height: 1.7; }
:deep(.price-up) { color: #c51f32; font-weight: 600; }:deep(.price-down) { color: #16845b; font-weight: 600; }
:deep(.ant-segmented) { border-radius: 999px; background: #f2f4f7; }
:deep(.ant-table-thead > tr > th) { background: #f7f9fc; color: #4d5966; font-weight: 600; }
@media (max-width: 1180px) { .insight-hero { grid-template-columns: 1fr; }.hero-dashboard { grid-template-columns: 1fr; }.insight-summary-strip { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
@media (max-width: 760px) { .insight-page { padding: 12px; }.insight-hero { padding: 22px; border-radius: 14px; }.insight-hero h1 { font-size: 26px; }.control-title { flex-direction: column; }.control-title .ant-btn { width: 100%; }.insight-summary-strip { grid-template-columns: 1fr; }.dataset-section > header { align-items: flex-start; flex-direction: column; }.section-meta { width: 100%; justify-content: space-between; } }
</style>
