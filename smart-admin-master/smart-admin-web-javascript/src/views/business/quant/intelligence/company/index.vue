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

    <a-alert type="info" show-icon class="source-note" :message="`公开资料 · ${activeViewLabel}${result.persisted ? ' · 已入库' : ''}`" :description="researchDescription" />
    <a-alert v-if="pageError" type="error" show-icon class="source-note" :message="pageError">
      <template #action><a-button size="small" @click="loadData(true)">重新加载</a-button></template>
    </a-alert>
    <a-alert v-for="warning in result.warnings || []" :key="warning" type="warning" show-icon class="source-note" :message="warning" />

    <a-spin :spinning="loading">
      <div v-if="sections.length" class="research-stack">
        <section v-for="section in sections" :key="section.key" class="research-section">
          <header><div><h2>{{ section.title }}</h2><p>共 {{ section.total || 0 }} 条</p></div><a-tag>公开资料</a-tag></header>
          <InsightDataTable :section="section" />
        </section>
      </div>
      <a-empty v-else-if="!loading" description="该标的暂未取得此类公开资料" />
    </a-spin>

    <p class="risk-note">财务指标、盈利预测和研报来自第三方公开数据。预测值不等于公司承诺，使用前应核对公告原文和报告期。</p>
  </div>
</template>

<script setup>
import { computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref } from 'vue';
import { useRouter } from 'vue-router';
import { FundProjectionScreenOutlined } from '@ant-design/icons-vue';
import { quantApi } from '/@/api/business/quant/quant-api';
import { cacheTime, hasRows, readCache, writeCache } from '/@/utils/stale-cache';
import { smartSentry } from '/@/lib/smart-sentry';
import InsightDataTable from '../../market/components/insight-data-table.vue';

const router = useRouter();
const selectedSymbol = ref('000001.SZ');
const selectedName = ref('平安银行');
const searchText = ref('');
const securityOptions = ref([]);
const watchlistSecurities = ref([]);
const searchLoading = ref(false);
const loading = ref(false);
const pageError = ref('');
const cacheMeta = ref({ savedAt: 0, stale: false });
const currentCacheKey = ref('');
const result = ref({ sections: [], warnings: [] });
const view = ref('profile');
let searchTimer;
let searchRequestVersion = 0;
let dataRequestVersion = 0;
let pageActive = true;
let lastLoadedAt = 0;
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
  try {
    const response = await quantApi.listWatchlistSecurities();
    if (!pageActive) return;
    watchlistSecurities.value = response.data || [];
    if (watchlistSecurities.value.length) {
      const first = watchlistSecurities.value[0];
      selectedSymbol.value = first.symbol;
      selectedName.value = first.securityName;
    }
  } catch (error) {
    smartSentry.captureError(error);
    if (pageActive) pageError.value = '自选标的加载失败，仍可直接搜索股票。';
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
    const currentRequestVersion = ++searchRequestVersion;
    searchLoading.value = true;
    try {
      const response = await quantApi.querySecurities({ searchWord: value.trim(), securityType: 'STOCK', pageNum: 1, pageSize: 20 });
      if (!pageActive || currentRequestVersion !== searchRequestVersion) return;
      securityOptions.value = (response.data?.list || []).map((item) => ({
        value: item.symbol,
        label: `${item.securityName} · ${item.symbol}`,
        security: item,
      }));
    } catch (error) {
      smartSentry.captureError(error);
      if (pageActive && currentRequestVersion === searchRequestVersion) pageError.value = '标的搜索失败，请稍后重试。';
    } finally {
      if (currentRequestVersion === searchRequestVersion) searchLoading.value = false;
    }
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
  const currentRequestVersion = ++dataRequestVersion;
  const key = cacheKey();
  const cached = !forceRefresh ? readCache(key) : null;
  if (cached?.data) {
    result.value = cached.data;
    cacheMeta.value = { savedAt: cached.savedAt, stale: cached.stale };
  }
  const keyChanged = currentCacheKey.value !== key;
  const showLoading = forceRefresh || (!cached && (keyChanged || !sections.value.length));
  if (showLoading) loading.value = true;
  pageError.value = '';
  try {
    const response = await quantApi.getCompanyInsight(selectedSymbol.value, { view: view.value, limit: 100, forceRefresh });
    if (!pageActive || currentRequestVersion !== dataRequestVersion) return;
    const data = response.data || { sections: [], warnings: [] };
    result.value = data;
    currentCacheKey.value = key;
    cacheMeta.value = { savedAt: 0, stale: false };
    lastLoadedAt = Date.now();
    if (hasRows(data, ['sections'])) writeCache(key, data);
  } catch (error) {
    smartSentry.captureError(error);
    if (pageActive && currentRequestVersion === dataRequestVersion) pageError.value = '公司资料加载失败，已保留当前可用内容。';
  } finally {
    if (currentRequestVersion === dataRequestVersion) loading.value = false;
  }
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
onActivated(() => {
  pageActive = true;
  if (lastLoadedAt && Date.now() - lastLoadedAt > 60_000) loadData();
});
onDeactivated(() => {
  pageActive = false;
  clearTimeout(searchTimer);
  searchRequestVersion += 1;
  dataRequestVersion += 1;
  searchLoading.value = false;
  loading.value = false;
});
onBeforeUnmount(() => {
  pageActive = false;
  clearTimeout(searchTimer);
  searchRequestVersion += 1;
  dataRequestVersion += 1;
});
</script>

<style scoped lang="less">
.company-page { min-height: 100%; padding: 18px; background: radial-gradient(circle at 18% 0, rgba(201,31,50,.08), transparent 28%), #f3f5f8; color: #20252b; }
.company-hero { position: relative; overflow: hidden; min-height: 176px; padding: 28px 30px; border-radius: 18px; background: linear-gradient(135deg, #8d1422 0%, #bd2638 48%, #262b36 100%); color: #fff; display: flex; align-items: center; justify-content: space-between; gap: 28px; box-shadow: 0 16px 34px rgba(127, 25, 39, .22); }
.company-hero::before { content: ''; position: absolute; inset: -82px -56px auto auto; width: 260px; height: 260px; border-radius: 50%; background: rgba(255,255,255,.12); }
.company-hero > div { position: relative; min-width: 0; }
.company-hero span { display: inline-flex; width: fit-content; padding: 4px 10px; border: 1px solid rgba(255,255,255,.22); border-radius: 999px; background: rgba(255,255,255,.1); color: rgba(255,255,255,.82); font-size: 12px; opacity: 1; }
.company-hero h1 { margin: 12px 0 8px; color: #fff; font-size: 31px; line-height: 1.15; letter-spacing: .5px; }
.company-hero p { margin: 0; color: rgba(255,255,255,.82); font-size: 14px; line-height: 1.7; }
.company-hero .ant-btn { position: relative; flex: none; border-radius: 999px; }
.company-toolbar { margin-top: 16px; padding: 15px 16px; border: 1px solid #e4e8ef; border-radius: 14px; background: rgba(255,255,255,.94); box-shadow: 0 10px 24px rgba(31,45,61,.05); display: flex; align-items: center; justify-content: space-between; gap: 14px; }
.company-toolbar > span { margin-left: auto; color: #8b929c; }
.research-tabs { margin-top: 12px; padding: 0 16px; border: 1px solid #e4e8ef; border-radius: 14px; background: #fff; box-shadow: 0 8px 18px rgba(31,45,61,.04); }
.source-note { margin-top: 12px; border-radius: 10px; }
.research-stack { margin-top: 12px; display: flex; flex-direction: column; gap: 14px; }
.research-section { overflow: hidden; border: 1px solid #e3e8ef; border-radius: 15px; background: #fff; box-shadow: 0 12px 28px rgba(31,45,61,.05); }
.research-section > header { min-height: 74px; padding: 14px 16px; border-bottom: 1px solid #eef1f5; background: linear-gradient(180deg, #fff 0%, #fafbfd 100%); display: flex; align-items: center; justify-content: space-between; gap: 16px; }
.research-section h2 { margin: 0; color: #1f2733; font-size: 17px; letter-spacing: 0; }
.research-section p { margin: 5px 0 0; color: #7d858e; font-size: 12px; }
.risk-note { margin: 14px 2px 0; padding: 11px 13px; border-left: 3px solid #d46b08; border-radius: 8px; background: #fff7e6; color: #826064; font-size: 12px; line-height: 1.7; }
@media (max-width: 760px) {
  .company-page { padding: 12px; }
  .company-hero, .company-toolbar { align-items: flex-start; flex-direction: column; }
  .company-hero { padding: 22px; border-radius: 14px; }
  .company-hero h1 { font-size: 26px; }
  .company-toolbar { width: 100%; }
  .company-toolbar :deep(.ant-select), .company-toolbar :deep(.ant-select-selector), .company-toolbar :deep(.ant-select-auto-complete) { width: 100% !important; }
}
</style>

