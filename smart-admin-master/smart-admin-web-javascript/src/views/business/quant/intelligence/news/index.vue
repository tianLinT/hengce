<template>
  <div class="news-center">
    <section class="news-hero">
      <div><span>AKShare资讯聚合</span><h1>财经快讯</h1><p>按媒体、日期和主题查看国内外财经快讯，盘中持续刷新。</p></div>
      <div><strong>{{ items.length }}</strong><span>当前资讯</span><small>{{ result.fetchedAt ? formatTime(result.fetchedAt) : '等待查询' }}</small></div>
    </section>

    <a-form class="smart-query-form news-toolbar" layout="inline">
      <a-form-item label="资讯来源">
        <a-select v-model:value="source" :options="sourceOptions" style="width: 200px" @change="loadNews()" />
      </a-form-item>
      <a-form-item label="发布日期">
        <a-date-picker v-model:value="tradeDate" value-format="YYYY-MM-DD" :disabled-date="disabledFutureDate" @change="loadNews()" />
      </a-form-item>
      <a-form-item label="主题筛选">
        <a-input-search v-model:value="keyword" allow-clear placeholder="A股、芯片、医药等" style="width: 240px" @search="loadNews()" />
      </a-form-item>
      <a-form-item>
        <a-button type="primary" :loading="loading" @click="loadNews(true)"><ReloadOutlined />刷新资讯</a-button>
      </a-form-item>
    </a-form>

    <a-alert type="info" show-icon class="source-note" :message="result.source || 'AKShare公开资讯'" :description="flashDescription" />
    <a-alert v-for="warning in result.warnings || []" :key="warning" type="warning" show-icon class="source-note" :message="warning" />

    <a-spin :spinning="loading">
      <section v-if="items.length" class="news-list">
        <article v-for="item in items" :key="item.eventId">
          <div class="news-time"><strong>{{ timePart(item.publishTime) }}</strong><span>{{ datePart(item.publishTime) }}</span></div>
          <div class="news-content">
            <div><a-tag color="red">{{ item.mediaName || '公开资讯' }}</a-tag><span>{{ sourceName }}</span></div>
            <h2>{{ item.title }}</h2>
            <p>{{ item.summary || '暂无摘要' }}</p>
          </div>
          <a-button v-if="item.sourceUrl" type="link" :href="item.sourceUrl" target="_blank">原文 <ExportOutlined /></a-button>
          <a-button v-else type="text" @click="showDetail(item)">详情 <RightOutlined /></a-button>
        </article>
      </section>
      <QuantState v-else-if="errorMessage" type="error" title="资讯加载失败" :description="errorMessage" action-text="重新加载" @action="loadNews(true)" />
      <QuantState v-else-if="!loading" type="empty" title="所选日期和主题没有匹配资讯" description="可以换一个主题、日期或资讯来源再试。" />
    </a-spin>

    <p class="risk-note">新闻热度用于解释市场事件，不是买卖信号；重大消息需打开原文核对发布时间和上下文。</p>

    <a-drawer v-model:open="detailVisible" title="资讯详情" width="560">
      <div v-if="selectedItem" class="news-detail"><span>{{ selectedItem.mediaName }} · {{ formatTime(selectedItem.publishTime) }}</span><h2>{{ selectedItem.title }}</h2><p>{{ selectedItem.summary }}</p></div>
    </a-drawer>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue';
import dayjs from 'dayjs';
import { ExportOutlined, ReloadOutlined, RightOutlined } from '@ant-design/icons-vue';
import { quantApi } from '/@/api/business/quant/quant-api';
import { cacheTime, hasRows, readCache, writeCache } from '/@/utils/stale-cache';
import QuantState from '/@/views/business/quant/components/QuantState.vue';

const source = ref('aggregate');
const tradeDate = ref(dayjs().format('YYYY-MM-DD'));
const keyword = ref('A股');
const loading = ref(false);
const errorMessage = ref('');
const cacheMeta = ref({ savedAt: 0, stale: false });
const currentCacheKey = ref('');
const result = ref({ items: [], warnings: [] });
const detailVisible = ref(false);
const selectedItem = ref(null);
let refreshTimer;
const items = computed(() => result.value.items || []);
const sourceOptions = [
  { label: '聚合资讯', value: 'aggregate' }, { label: '东方财富', value: 'eastmoney' },
  { label: '财联社', value: 'cls' }, { label: '新浪财经', value: 'sina' },
  { label: '富途', value: 'futu' }, { label: '同花顺', value: 'ths' },
];
const sourceName = computed(() => sourceOptions.find((item) => item.value === source.value)?.label || '公开资讯');
const flashDescription = computed(() => (result.value.tradeDate || tradeDate.value) + ' · 相同标题跨媒体自动去重 · ' + items.value.length + '条' + (cacheMeta.value.savedAt ? ' · 先显示缓存 ' + cacheTime(cacheMeta.value.savedAt) + (cacheMeta.value.stale ? '，后台刷新中' : '') : ''));
function cacheKey() {
  return ['pc:news-flash', source.value, tradeDate.value, keyword.value.trim() || 'A股'].join(':');
}
async function loadNews(forceRefresh = false) {
  const key = cacheKey();
  const cached = !forceRefresh ? readCache(key) : null;
  if (cached?.data) {
    result.value = cached.data;
    cacheMeta.value = { savedAt: cached.savedAt, stale: cached.stale };
  }
  const keyChanged = currentCacheKey.value !== key;
  const showLoading = forceRefresh || (!cached && (keyChanged || items.value.length === 0));
  if (showLoading) loading.value = true;
  try {
    const response = await quantApi.getInsightNews({
      keyword: keyword.value.trim() || 'A股',
      keywords: keyword.value.trim() || 'A股',
      tradeDate: tradeDate.value,
      source: source.value,
      limit: 100,
      forceRefresh,
    });
    const data = response.data || { items: [], warnings: [] };
    result.value = data;
    currentCacheKey.value = key;
    cacheMeta.value = { savedAt: 0, stale: false };
    if (hasRows(data, ['items'])) writeCache(key, data);
  } finally {
    if (showLoading) loading.value = false;
  }
}
function showDetail(item) { selectedItem.value = item; detailVisible.value = true; }
function formatTime(value) { return String(value || '').replace('T', ' '); }
function datePart(value) { return formatTime(value).slice(0, 10); }
function timePart(value) { return formatTime(value).slice(11, 16); }
function disabledFutureDate(current) { return current && current > dayjs().endOf('day'); }
onMounted(() => {
  loadNews();
  refreshTimer = window.setInterval(() => {
    if (!document.hidden) loadNews();
  }, 60000);
});
onBeforeUnmount(() => window.clearInterval(refreshTimer));
</script>

<style scoped lang="less">
.news-center { min-height: 100%; padding: 16px; background: #f4f5f7; color: #20252b; }
.news-hero { min-height: 156px; padding: 26px 30px; background: #a91f2c; color: #fff; display: flex; align-items: center; justify-content: space-between; gap: 30px; }
.news-hero > div:first-child > span { font-size: 12px; opacity: .76; }.news-hero h1 { margin: 5px 0 7px; color: #fff; font-size: 29px; letter-spacing: 0; }.news-hero p { margin: 0; color: rgba(255,255,255,.82); }
.news-hero > div:last-child { min-width: 150px; display: flex; flex-direction: column; }.news-hero > div:last-child strong { font-size: 32px; }.news-hero > div:last-child small { margin-top: 8px; opacity: .72; }
.news-toolbar { margin: 14px 0; padding: 14px 16px; border: 1px solid #e1e4e8; background: #fff; }.source-note { margin-bottom: 10px; }
.news-list { border: 1px solid #dfe3e7; background: #fff; }
.news-list article { min-height: 116px; padding: 17px 18px; border-bottom: 1px solid #e8eaed; display: grid; grid-template-columns: 82px minmax(0,1fr) 90px; align-items: start; gap: 16px; }
.news-list article:last-child { border-bottom: 0; }.news-time { display: flex; flex-direction: column; }.news-time strong { font-size: 20px; }.news-time span { color: #8a929a; font-size: 11px; }
.news-content > div { display: flex; align-items: center; gap: 8px; color: #8a929a; font-size: 11px; }.news-content h2 { margin: 8px 0 5px; font-size: 16px; line-height: 1.45; letter-spacing: 0; }.news-content p { margin: 0; color: #69727c; line-height: 1.65; }
.risk-note { margin: 14px 2px 0; color: #826064; font-size: 12px; }.news-detail > span { color: #7e8790; }.news-detail h2 { margin: 16px 0; line-height: 1.5; }.news-detail p { white-space: pre-wrap; line-height: 1.8; }
@media (max-width: 760px) { .news-list article { grid-template-columns: 64px minmax(0,1fr); }.news-list article > .ant-btn { grid-column: 2; justify-self: end; }.news-hero { align-items: flex-start; flex-direction: column; } }
</style>
