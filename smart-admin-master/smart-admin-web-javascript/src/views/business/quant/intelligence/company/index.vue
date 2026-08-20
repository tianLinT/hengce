<template>
  <div class="company-page">
    <section class="company-hero">
      <div><span>公司资料与预期</span><h1>{{ selectedName || '个股研究' }}</h1><p>{{ selectedSymbol }} · 基本资料、财务、预测、研报和公告集中查阅</p></div>
      <a-button ghost size="large" @click="openDecision"><FundProjectionScreenOutlined />进入个股决策</a-button>
    </section>

    <div class="company-toolbar">
      <a-select
        v-model:value="selectedSymbol"
        :options="watchlistOptions"
        placeholder="我的自选股票"
        style="width: min(280px, 100%)"
        @change="selectWatchlistSymbol"
      />
      <a-auto-complete
        v-model:value="searchText"
        :options="securityOptions"
        placeholder="输入股票代码或名称"
        style="width: min(420px, 100%)"
        @search="searchSecurity"
        @select="selectSecurity"
      >
        <a-input-search size="large" enter-button="查询" :loading="searchLoading" @search="useTypedSymbol" />
      </a-auto-complete>
      <span>当前标的：<strong>{{ selectedName || selectedSymbol }}</strong></span>
    </div>

    <a-tabs v-model:active-key="view" class="research-tabs" @change="loadData()">
      <a-tab-pane v-for="item in views" :key="item.value" :tab="item.label" />
    </a-tabs>

    <a-alert type="info" show-icon class="source-note" :message="`AKShare · ${activeViewLabel}${result.persisted ? ' · 已入库' : ''}`" :description="researchDescription" />
    <a-alert v-for="warning in result.warnings || []" :key="warning" type="warning" show-icon class="source-note" :message="warning" />

    <a-spin :spinning="loading">
      <div v-if="sections.length" class="research-stack">
        <section v-for="section in sections" :key="section.key" class="research-section">
          <header><div><h2>{{ section.title }}</h2><p>共 {{ section.total || 0 }} 条</p></div><a-tag>AKShare</a-tag></header>
          <InsightDataTable :section="section" />
        </section>
      </div>
      <a-empty v-else-if="!loading" description="该标的暂未取得此类公开资料" />
    </a-spin>

    <p class="risk-note">财务指标、盈利预测和研报来自第三方公开数据。预测值不等于公司承诺，使用前应核对公告原文和报告期。</p>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue';
import { useRouter } from 'vue-router';
import { FundProjectionScreenOutlined } from '@ant-design/icons-vue';
import { quantApi } from '/@/api/business/quant/quant-api';
import { cacheTime, hasRows, readCache, writeCache } from '/@/utils/stale-cache';
import InsightDataTable from '../../market/components/insight-data-table.vue';

const router = useRouter();
const selectedSymbol = ref('000001.SZ');
const selectedName = ref('平安银行');
const searchText = ref('');
const securityOptions = ref([]);
const watchlistSecurities = ref([]);
const searchLoading = ref(false);
const loading = ref(false);
const cacheMeta = ref({ savedAt: 0, stale: false });
const currentCacheKey = ref('');
const result = ref({ sections: [], warnings: [] });
const view = ref('profile');
let searchTimer;
const views = [
  { label: '基本资料', value: 'profile' }, { label: '财务指标', value: 'financial' },
  { label: '盈利预测', value: 'forecast' }, { label: '机构研报', value: 'research' },
  { label: '公司公告', value: 'announcement' },
];
const sections = computed(() => result.value.sections || []);
const activeViewLabel = computed(() => views.find((item) => item.value === view.value)?.label || '公司资料');
const researchDescription = computed(() => (result.value.symbol || selectedSymbol.value) + ' · 更新于 ' + formatTime(result.value.dataTime) + (cacheMeta.value.savedAt ? ' · 先显示缓存 ' + cacheTime(cacheMeta.value.savedAt) + (cacheMeta.value.stale ? '，后台刷新中' : '') : ''));const watchlistOptions = computed(() => watchlistSecurities.value.map((item) => ({
  label: `${item.securityName} · ${item.symbol}${item.groupName ? `（${item.groupName}）` : ''}`,
  value: item.symbol,
})));

async function loadWatchlistSecurities() {
  const response = await quantApi.listWatchlistSecurities();
  watchlistSecurities.value = response.data || [];
  if (watchlistSecurities.value.length) {
    const first = watchlistSecurities.value[0];
    selectedSymbol.value = first.symbol;
    selectedName.value = first.securityName;
  }
}
function selectWatchlistSymbol(symbol) {
  const item = watchlistSecurities.value.find((security) => security.symbol === symbol);
  selectedName.value = item?.securityName || symbol;
  loadData();
}

function searchSecurity(value) {
  clearTimeout(searchTimer);
  if (!String(value || '').trim()) { securityOptions.value = []; return; }
  searchTimer = setTimeout(async () => {
    searchLoading.value = true;
    try {
      const response = await quantApi.querySecurities({ searchWord: value.trim(), securityType: 'STOCK', pageNum: 1, pageSize: 20 });
      securityOptions.value = (response.data?.list || []).map((item) => ({
        value: item.symbol,
        label: `${item.securityName} · ${item.symbol}`,
        security: item,
      }));
    } finally { searchLoading.value = false; }
  }, 250);
}
function selectSecurity(symbol, option) {
  selectedSymbol.value = symbol;
  selectedName.value = option.security?.securityName || option.label || symbol;
  searchText.value = '';
  loadData();
}
function useTypedSymbol() {
  const value = searchText.value.trim();
  if (!/^\d{6}(\.(SH|SZ|BJ))?$/i.test(value)) return;
  selectedSymbol.value = value;
  selectedName.value = value;
  searchText.value = '';
  loadData();
}
function cacheKey() {
  return ['pc:company-research', selectedSymbol.value || '', view.value].join(':');
}
async function loadData(forceRefresh = false) {
  if (!selectedSymbol.value) return;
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
    const response = await quantApi.getCompanyInsight(selectedSymbol.value, { view: view.value, limit: 100, forceRefresh });
    const data = response.data || { sections: [], warnings: [] };
    result.value = data;
    currentCacheKey.value = key;
    cacheMeta.value = { savedAt: 0, stale: false };
    if (hasRows(data, ['sections'])) writeCache(key, data);
  } finally { if (showLoading) loading.value = false; }
}
function openDecision() { router.push({ path: '/quant/decision', query: { symbol: selectedSymbol.value } }); }
function formatTime(value) { return value ? String(value).replace('T', ' ') : '--'; }
onMounted(async () => {
  try {
    await loadWatchlistSecurities();
  } finally {
    await loadData();
  }
});
</script>

<style scoped lang="less">
.company-page { min-height: 100%; padding: 16px; background: #f4f5f7; color: #20252b; }
.company-hero { min-height: 150px; padding: 26px 30px; background: #a91f2c; color: #fff; display: flex; align-items: center; justify-content: space-between; gap: 24px; }
.company-hero span { font-size: 12px; opacity: .76; }.company-hero h1 { margin: 5px 0 7px; color: #fff; font-size: 29px; letter-spacing: 0; }.company-hero p { margin: 0; color: rgba(255,255,255,.82); }
.company-toolbar { margin-top: 14px; padding: 14px 16px; border: 1px solid #e1e4e8; background: #fff; display: flex; align-items: center; justify-content: space-between; gap: 18px; }
.company-toolbar > span { margin-left: auto; }
.research-tabs { margin: 0; padding: 0 16px; border: 1px solid #e1e4e8; border-top: 0; background: #fff; }.source-note { margin-top: 10px; }
.research-stack { margin-top: 10px; display: flex; flex-direction: column; gap: 14px; }.research-section { border: 1px solid #dfe3e7; background: #fff; }
.research-section > header { min-height: 66px; padding: 12px 16px; border-bottom: 1px solid #e8eaed; display: flex; align-items: center; justify-content: space-between; }.research-section h2 { margin: 0; font-size: 17px; letter-spacing: 0; }.research-section p { margin: 4px 0 0; color: #7d858e; font-size: 12px; }
.risk-note { margin: 14px 2px 0; color: #826064; font-size: 12px; line-height: 1.7; }
@media (max-width: 760px) { .company-hero, .company-toolbar { align-items: flex-start; flex-direction: column; }.company-toolbar { width: 100%; } }
</style>
