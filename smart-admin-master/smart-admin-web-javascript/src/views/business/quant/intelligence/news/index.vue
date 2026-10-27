<template>
  <div class="news-center">
    <section class="news-hero">
      <div><span>公开资讯聚合</span><h1>财经快讯</h1><p>按媒体、日期和主题查看国内外财经快讯，盘中持续刷新。</p></div>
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

    <section class="source-note-card">
      <div class="source-note-icon">i</div>
      <div class="source-note-main">
        <strong>公开资讯</strong>
        <span>{{ flashDescription }}</span>
      </div>
    </section>
    <a-alert v-for="warning in result.warnings || []" :key="warning" type="warning" show-icon class="warning-note" :message="warning" />
    <a-alert v-if="errorMessage && items.length" type="warning" show-icon class="warning-note" :message="errorMessage" closable @close="errorMessage = ''">
      <template #action><a-button size="small" @click="loadNews(true)">重新加载</a-button></template>
    </a-alert>

    <a-spin :spinning="loading">
      <section v-if="items.length" class="news-list">
        <article v-for="item in items" :key="item.eventId">
          <div class="news-time"><strong>{{ timePart(item.publishTime) }}</strong><span>{{ datePart(item.publishTime) }}</span></div>
          <div class="news-content">
            <div><a-tag color="red">{{ sourceName }}</a-tag><span>{{ sourceName }}</span></div>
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
      <div v-if="selectedItem" class="news-detail"><span>{{ formatTime(selectedItem.publishTime) }}</span><h2>{{ selectedItem.title }}</h2><p>{{ selectedItem.summary }}</p></div>
    </a-drawer>
  </div>
</template>

<script setup>
import { computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref } from 'vue';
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
let pageActive = false;
let requestVersion = 0;
const items = computed(() => result.value.items || []);
const sourceOptions = [
  { label: '聚合资讯', value: 'aggregate' }, { label: '财经资讯', value: 'eastmoney' },
  { label: '快讯资讯', value: 'cls' }, { label: '市场资讯', value: 'sina' },
  { label: '海外资讯', value: 'futu' }, { label: '行情资讯', value: 'ths' },
];
const sourceName = computed(() => sourceOptions.find((item) => item.value === source.value)?.label || '公开资讯');
const flashDescription = computed(() => (result.value.tradeDate || tradeDate.value) + ' · 相同标题跨媒体自动去重 · ' + items.value.length + '条' + (cacheMeta.value.savedAt ? ' · 先显示缓存 ' + cacheTime(cacheMeta.value.savedAt) + (cacheMeta.value.stale ? '，后台刷新中' : '') : ''));
function cacheKey() {
  return ['pc:news-flash', source.value, tradeDate.value, keyword.value.trim() || 'A股'].join(':');
}
async function loadNews(forceRefresh = false) {
  const key = cacheKey();
  const currentRequestVersion = ++requestVersion;
  const cached = !forceRefresh ? readCache(key) : null;
  if (cached?.data) {
    result.value = cached.data;
    cacheMeta.value = { savedAt: cached.savedAt, stale: cached.stale };
  }
  const keyChanged = currentCacheKey.value !== key;
  const showLoading = forceRefresh || (!cached && (keyChanged || items.value.length === 0));
  if (showLoading) loading.value = true;
  errorMessage.value = '';
  try {
    const response = await quantApi.getInsightNews({
      keyword: keyword.value.trim() || 'A股',
      keywords: keyword.value.trim() || 'A股',
      tradeDate: tradeDate.value,
      source: source.value,
      limit: 100,
      forceRefresh,
    });
    if (currentRequestVersion !== requestVersion) return;
    const data = response.data || { items: [], warnings: [] };
    result.value = data;
    currentCacheKey.value = key;
    cacheMeta.value = { savedAt: 0, stale: false };
    if (hasRows(data, ['items'])) writeCache(key, data);
  } catch (error) {
    if (currentRequestVersion === requestVersion) errorMessage.value = '资讯加载失败，已保留上次可用内容，请稍后重试。';
  } finally {
    if (showLoading && currentRequestVersion === requestVersion) loading.value = false;
  }
}
function showDetail(item) { selectedItem.value = item; detailVisible.value = true; }
function formatTime(value) { return String(value || '').replace('T', ' '); }
function datePart(value) { return formatTime(value).slice(0, 10); }
function timePart(value) { return formatTime(value).slice(11, 16); }
function disabledFutureDate(current) { return current && current > dayjs().endOf('day'); }
function startRefreshTimer() {
  window.clearInterval(refreshTimer);
  if (!pageActive) return;
  refreshTimer = window.setInterval(() => {
    if (pageActive && !document.hidden && !loading.value) loadNews();
  }, 60000);
}
function stopRefreshTimer() {
  pageActive = false;
  requestVersion += 1;
  loading.value = false;
  window.clearInterval(refreshTimer);
  refreshTimer = undefined;
}
onMounted(() => {
  pageActive = true;
  loadNews();
  startRefreshTimer();
});
onActivated(() => {
  if (pageActive) return;
  pageActive = true;
  loadNews();
  startRefreshTimer();
});
onDeactivated(stopRefreshTimer);
onBeforeUnmount(stopRefreshTimer);
</script>

<style scoped lang="less">
.news-center {
  min-height: 100%;
  padding: 18px 20px 28px;
  background: linear-gradient(180deg, #f7f8fb 0%, #f2f4f7 100%);
  color: #20252b;
}

.news-hero {
  min-height: 148px;
  padding: 28px 32px;
  border-radius: 22px;
  background:
    radial-gradient(circle at 14% 0%, rgba(255,255,255,.18), transparent 26%),
    linear-gradient(135deg, #b42330 0%, #9f1f2c 52%, #7d1623 100%);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 30px;
  box-shadow: 0 18px 38px rgba(132, 24, 36, .18);
}
.news-hero > div:first-child > span {
  display: inline-flex;
  align-items: center;
  height: 24px;
  padding: 0 10px;
  border-radius: 999px;
  background: rgba(255,255,255,.14);
  color: rgba(255,255,255,.86);
  font-size: 12px;
}
.news-hero h1 {
  margin: 10px 0 8px;
  color: #fff;
  font-size: 30px;
  font-weight: 800;
  letter-spacing: .5px;
}
.news-hero p { margin: 0; color: rgba(255,255,255,.82); line-height: 1.65; }
.news-hero > div:last-child {
  min-width: 168px;
  padding: 16px 18px;
  border: 1px solid rgba(255,255,255,.16);
  border-radius: 18px;
  background: rgba(255,255,255,.1);
  display: flex;
  flex-direction: column;
  backdrop-filter: blur(8px);
}
.news-hero > div:last-child strong { color: #fff; font-size: 34px; line-height: 1; }
.news-hero > div:last-child span { margin-top: 6px; color: rgba(255,255,255,.92); font-weight: 600; }
.news-hero > div:last-child small { margin-top: 10px; color: rgba(255,255,255,.72); }

.news-toolbar {
  margin: 16px 0 14px;
  padding: 16px 18px 10px;
  border: 1px solid #edf0f4;
  border-radius: 18px;
  background: rgba(255,255,255,.96);
  box-shadow: 0 12px 28px rgba(31, 45, 61, .06);
}
.news-toolbar :deep(.ant-form-item) { margin-bottom: 8px; }
.news-toolbar :deep(.ant-select-selector),
.news-toolbar :deep(.ant-picker),
.news-toolbar :deep(.ant-input-affix-wrapper),
.news-toolbar :deep(.ant-input-search-button) { border-radius: 10px; }
.news-toolbar :deep(.ant-btn-primary) {
  border-radius: 10px;
  box-shadow: 0 8px 18px rgba(22, 119, 255, .18);
}

.source-note-card {
  margin-bottom: 12px;
  padding: 16px 18px;
  border: 1px solid #d8e8ff;
  border-radius: 16px;
  background: linear-gradient(135deg, #f5fbff 0%, #eef6ff 100%);
  display: flex;
  align-items: center;
  gap: 14px;
  box-shadow: 0 10px 22px rgba(22, 119, 255, .06);
}
.source-note-icon {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  background: #1677ff;
  color: #fff;
  font-weight: 700;
  line-height: 28px;
  text-align: center;
  font-family: Georgia, serif;
}
.source-note-main { min-width: 0; display: flex; flex-direction: column; gap: 5px; }
.source-note-main strong { color: #203040; font-size: 15px; }
.source-note-main span { color: #4f6072; line-height: 1.65; }
.warning-note { margin-bottom: 10px; border-radius: 12px; }

.news-list { display: flex; flex-direction: column; gap: 12px; }
.news-list article {
  min-height: 118px;
  padding: 18px 20px;
  border: 1px solid #edf0f4;
  border-radius: 18px;
  background: #fff;
  display: grid;
  grid-template-columns: 82px minmax(0,1fr) 88px;
  align-items: start;
  gap: 18px;
  box-shadow: 0 10px 24px rgba(31, 45, 61, .055);
  transition: border-color .18s ease, box-shadow .18s ease, transform .18s ease;
}
.news-list article:hover {
  border-color: #f0b2b9;
  box-shadow: 0 16px 34px rgba(132, 24, 36, .1);
  transform: translateY(-1px);
}
.news-time {
  position: relative;
  padding-left: 14px;
  display: flex;
  flex-direction: column;
}
.news-time::before {
  content: '';
  position: absolute;
  left: 0;
  top: 4px;
  width: 4px;
  height: 38px;
  border-radius: 4px;
  background: linear-gradient(180deg, #b42330, #ffccc7);
}
.news-time strong { color: #1f2933; font-size: 22px; line-height: 1.05; }
.news-time span { margin-top: 5px; color: #8a929a; font-size: 11px; }
.news-content > div { display: flex; align-items: center; gap: 8px; color: #8a929a; font-size: 12px; }
.news-content h2 {
  margin: 8px 0 7px;
  color: #1f2933;
  font-size: 16px;
  font-weight: 700;
  line-height: 1.5;
  letter-spacing: 0;
}
.news-content p {
  margin: 0;
  color: #66727f;
  line-height: 1.72;
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.news-list article > .ant-btn { justify-self: end; color: #4e5969; }
.news-list article > .ant-btn:hover { color: #b42330; }

.risk-note {
  margin: 16px 2px 0;
  padding: 12px 14px;
  border: 1px solid #f2d6d9;
  border-radius: 14px;
  background: #fff7f7;
  color: #826064;
  font-size: 12px;
}
.news-detail > span { color: #7e8790; }
.news-detail h2 { margin: 16px 0; line-height: 1.5; }
.news-detail p { white-space: pre-wrap; line-height: 1.8; }

@media (max-width: 960px) {
  .news-hero { align-items: flex-start; flex-direction: column; }
  .news-hero > div:last-child { min-width: 220px; }
}
@media (max-width: 760px) {
  .news-center { padding: 14px; }
  .news-list article { grid-template-columns: 64px minmax(0,1fr); }
  .news-list article > .ant-btn { grid-column: 2; justify-self: end; }
}
</style>



