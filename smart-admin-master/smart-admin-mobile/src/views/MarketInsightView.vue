<template>
  <div class="page-stack">
    <div class="page-intro"><h1>{{ route.meta.title }}</h1><p>{{ route.meta.description }}</p></div>

    <PageSection title="看盘筛选" description="切换条件后自动刷新">
      <div class="filter-stack">
        <a-select v-if="view === 'flow'" v-model:value="scope" :options="flowScopes" size="large" @change="loadData()" />
        <a-segmented v-if="view === 'changes'" v-model:value="scope" block :options="changeScopes" @change="loadData()" />
        <a-select v-if="view === 'changes' && scope === 'stock'" v-model:value="changeType" show-search :options="changeTypes" size="large" @change="loadData()" />
        <a-select v-if="view === 'limit'" v-model:value="scope" :options="limitScopes" size="large" @change="loadData()" />
        <a-date-picker v-if="view === 'heat' || view === 'limit'" v-model:value="tradeDate" value-format="YYYY-MM-DD" size="large" style="width:100%" @change="loadData()" />
        <a-button type="primary" size="large" block :loading="loading" @click="loadData(true)"><ReloadOutlined />刷新数据</a-button>
      </div>
    </PageSection>

    <a-alert type="info" show-icon :message="`AKShare · ${result.tradeDate || tradeDate}`" :description="cacheDescription" />
    <a-alert v-if="warnings.length" type="warning" show-icon :message="warningTitle" :description="warnings.join('；')" />
    <MarketHeatOverview v-if="view === 'heat' && heatActivity" :section="heatActivity" />

    <a-spin :spinning="loading">
      <PageSection v-for="section in tableSections" :key="section.key" :title="section.title" :description="`共 ${section.total || 0} 条`" flush>
        <InsightSection :section="section" />
      </PageSection>
      <StateBlock v-if="!loading && errorMessage" type="error" title="看盘数据加载失败" :description="errorMessage" action-text="刷新数据" @action="loadData(true)" />
      <StateBlock v-else-if="!loading && !sections.length" type="empty" title="当前没有可用数据" description="可以切换条件或稍后重试。" />
    </a-spin>

    <p class="risk-note">看盘数据不等于买入信号，需结合量化评分、风险门禁和持仓情况判断。</p>
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue';
import { useRoute } from 'vue-router';
import dayjs from 'dayjs';
import { ReloadOutlined } from '@ant-design/icons-vue';
import { quantApi } from '@/api';
import { cacheTime, hasRows, readCache, writeCache } from '@/utils/stale-cache';
import PageSection from '@/components/PageSection.vue';
import StateBlock from '@/components/StateBlock.vue';
import InsightSection from '@/components/InsightSection.vue';
import MarketHeatOverview from '@/components/MarketHeatOverview.vue';

const route = useRoute();
const view = computed(() => route.meta.insightView);
const tradeDate = ref(dayjs().format('YYYY-MM-DD'));
const scope = ref('');
const changeType = ref('大笔买入');
const loading = ref(false);
const errorMessage = ref('');
const cacheMeta = ref({ savedAt: 0, stale: false });
const result = ref({ sections: [], warnings: [] });
const sections = computed(() => result.value.sections || []);
const warnings = computed(() => result.value.warnings || []);
const heatActivity = computed(() => view.value === 'heat' ? sections.value.find(item => item.key === 'market-activity') : null);
const tableSections = computed(() => view.value === 'heat' ? sections.value.filter(item => item.key !== 'market-activity') : sections.value);
const warningTitle = computed(() => `${warnings.value.length}个补充榜单暂不可用，核心市场统计正常`);
const cacheDescription = computed(() => {
  const base = result.value.dataNote || '公开市场数据';
  return cacheMeta.value.savedAt ? `${base} · 先显示缓存 ${cacheTime(cacheMeta.value.savedAt)}${cacheMeta.value.stale ? '，后台刷新中' : ''}` : base;
});
const flowScopes = [
  { label: '行业资金流', value: 'industry' }, { label: '概念资金流', value: 'concept' },
  { label: '个股资金流', value: 'stock' }, { label: '大单追踪', value: 'big-deal' },
  { label: '全市场资金流', value: 'market' },
];
const changeScopes = [{ label: '个股异动', value: 'stock' }, { label: '板块异动', value: 'sector' }];
const limitScopes = [
  { label: '涨停股池', value: 'pool' }, { label: '强势股池', value: 'strong' },
  { label: '炸板股池', value: 'broken' }, { label: '跌停股池', value: 'limit-down' },
  { label: '昨日涨停', value: 'previous' },
];
const changeTypes = [
  '大笔买入','火箭发射','快速反弹','封涨停板','打开跌停板','有大卖盘','竞价上涨',
  '高开5日线','向上缺口','60日新高','60日大幅上涨','加速下跌','高台跳水',
  '大笔卖出','封跌停板','打开涨停板','有大买盘','竞价下跌','低开5日线',
  '向下缺口','60日新低','60日大幅下跌',
].map((value) => ({ label: value, value }));

function resetScope() {
  scope.value = { flow: 'industry', changes: 'stock', limit: 'pool' }[view.value] || '';
}
function cacheKey() {
  return ['mobile:market-insight', view.value, scope.value, tradeDate.value, changeType.value].join(':');
}
async function loadData(forceRefresh = false) {
  const key = cacheKey();
  const cached = !forceRefresh && !sections.value.length ? readCache(key) : null;
  if (cached?.data) {
    result.value = cached.data;
    cacheMeta.value = { savedAt: cached.savedAt, stale: cached.stale };
  }
  const showLoading = forceRefresh || !sections.value.length;
  if (showLoading) loading.value = true;
  try {
    errorMessage.value = '';
    const response = await quantApi.marketInsight(view.value, {
      scope: scope.value, tradeDate: tradeDate.value, changeType: changeType.value,
      limit: 100, forceRefresh,
    });
    const data = response.data || { sections: [], warnings: [] };
    result.value = data;
    cacheMeta.value = { savedAt: 0, stale: false };
    if (hasRows(data, ['sections'])) writeCache(key, data);
  } catch (error) {
    errorMessage.value = error?.msg || error?.message || '网络或数据源暂时不可用，请稍后重试。';
  } finally { if (showLoading) loading.value = false; }
}
watch(view, () => { resetScope(); loadData(); });
onMounted(() => { resetScope(); loadData(); });
</script>

<style scoped>
.filter-stack{padding:12px;display:flex;flex-direction:column;gap:10px}.risk-note{margin:0;padding:2px 4px 12px;color:#8a6262;font-size:10px;line-height:1.6}
</style>
