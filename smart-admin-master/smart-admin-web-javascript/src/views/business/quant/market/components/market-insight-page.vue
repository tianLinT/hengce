<template>
  <div class="insight-page">
    <section class="insight-hero">
      <div><span>A股实时看盘</span><h1>{{ title }}</h1><p>{{ description }}</p></div>
      <div class="hero-status"><strong>{{ heroValue }}</strong><span>{{ heroLabel }}</span><small>{{ result.dataTime ? formatTime(result.dataTime) : '等待刷新' }}</small></div>
    </section>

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
      <a-form-item>
        <a-button type="primary" :loading="loading" @click="loadData(true)"><ReloadOutlined />刷新数据</a-button>
      </a-form-item>
    </a-form>

    <a-alert class="source-note" type="info" show-icon :message="`公开市场数据 · ${result.tradeDate || tradeDate}`" :description="cacheDescription" />
    <a-alert v-if="warnings.length" class="warning-note" type="warning" show-icon :message="warningTitle" :description="warnings.join('；')" />

    <MarketHeatOverview v-if="view === 'heat' && heatActivity" :section="heatActivity" :data-time="result.dataTime" />

    <a-spin :spinning="loading">
      <div v-if="tableSections.length" class="dataset-stack">
        <section v-for="section in tableSections" :key="section.key" class="dataset-section">
          <header><div><h2>{{ section.title }}</h2><p>返回 {{ section.total || 0 }} 条，当前展示 {{ section.rows?.length || 0 }} 条</p></div><a-tag color="red">{{ sourceLabel(section.key) }}</a-tag></header>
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
import { computed, onMounted, ref } from 'vue';
import dayjs from 'dayjs';
import { ReloadOutlined } from '@ant-design/icons-vue';
import { quantApi } from '/@/api/business/quant/quant-api';
import { cacheTime, hasRows, readCache, writeCache } from '/@/utils/stale-cache';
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
});const heroValue = computed(() => props.view === 'heat' && heatActivity.value ? activityValue.value : totalRows.value);
const heroLabel = computed(() => props.view === 'heat' && heatActivity.value ? `市场活跃度 · ${marketMood.value}` : '当前记录');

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
    const data = response.data || { sections: [], warnings: [] };
    result.value = data;
    currentCacheKey.value = key;
    cacheMeta.value = { savedAt: 0, stale: false };
    if (hasRows(data, ['sections'])) writeCache(key, data);
  } finally {
    if (showLoading) loading.value = false;
  }
}
function disabledFutureDate(current) { return current && current > dayjs().endOf('day'); }
function formatTime(value) { return String(value).replace('T', ' '); }
function sourceLabel(key) {
  if (key.includes('activity')) return '市场热度';
  if (key.includes('search')) return '热点搜索';
  if (key.includes('fund-flow')) return '资金流向';
  return '公开数据';
}

onMounted(() => loadData());
</script>

<style scoped lang="less">
.insight-page { min-height: 100%; padding: 16px; background: #f4f5f7; color: #20252b; }
.insight-hero { min-height: 156px; padding: 26px 30px; background: #a91f2c; color: #fff; display: flex; align-items: center; justify-content: space-between; gap: 28px; }
.insight-hero > div:first-child > span { font-size: 12px; opacity: .76; }
.insight-hero h1 { margin: 5px 0 7px; color: #fff; font-size: 29px; letter-spacing: 0; }
.insight-hero p { max-width: 720px; margin: 0; color: rgba(255,255,255,.82); }
.hero-status { min-width: 150px; padding-left: 24px; border-left: 1px solid rgba(255,255,255,.25); display: flex; flex-direction: column; }
.hero-status strong { font-size: 32px; line-height: 1; }.hero-status span { margin-top: 6px; }.hero-status small { margin-top: 10px; opacity: .72; }
.insight-toolbar { margin: 14px 0; padding: 14px 16px; background: #fff; border: 1px solid #e1e4e8; }
.source-note, .warning-note { margin-bottom: 10px; }
.dataset-stack { display: flex; flex-direction: column; gap: 14px; }
.dataset-section { background: #fff; border: 1px solid #e0e3e7; }
.dataset-section > header { min-height: 66px; padding: 12px 16px; border-bottom: 1px solid #e8eaed; display: flex; align-items: center; justify-content: space-between; gap: 16px; }
.dataset-section h2 { margin: 0; font-size: 17px; letter-spacing: 0; }.dataset-section p { margin: 4px 0 0; color: #7d858e; font-size: 12px; }
.risk-note { margin: 14px 2px 0; color: #826064; font-size: 12px; line-height: 1.7; }
:deep(.price-up) { color: #c51f32; font-weight: 600; }:deep(.price-down) { color: #16845b; font-weight: 600; }
@media (max-width: 900px) { .insight-hero { align-items: flex-start; flex-direction: column; }.hero-status { width: 100%; padding: 14px 0 0; border-left: 0; border-top: 1px solid rgba(255,255,255,.25); } }
</style>

