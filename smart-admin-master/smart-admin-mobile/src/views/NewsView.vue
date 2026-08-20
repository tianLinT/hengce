<template>
  <div class="page-stack news-page">
    <section class="news-query">
      <a-segmented v-model:value="sectorType" :options="sectorTypes" block @change="resetKeyword" />
      <a-input-search
        v-model:value="keyword"
        size="large"
        placeholder="行业、概念或主题，例如芯片"
        enter-button="查询"
        :loading="loading"
        @search="load"
      />
    </section>

    <a-alert v-if="analysis.dataNote || cacheMeta.savedAt" show-icon :type="analysis.realtimeFlag ? 'info' : 'warning'" :message="analysisCacheMessage" />
    <a-alert v-for="warning in analysis.warnings || []" :key="warning" show-icon type="warning" :message="warning" />

    <PageSection title="热门主题" :description="`${analysis.tradeDate || '--'} · ${analysis.marketSource || '等待行情'}`">
      <div class="topic-list">
        <button v-for="item in topicOptions" :key="item" :class="{ active: keyword === item }" @click="selectTopic(item)">{{ item }}</button>
      </div>
    </PageSection>

    <PageSection title="相关板块" description="点击板块继续查看成分股和对应资讯">
      <div v-if="sectorRows.length" class="sector-list">
        <button v-for="item in sectorRows" :key="item.sectorCode || item.sectorName" @click="drillSector(item)">
          <span><strong>{{ item.sectorName }}</strong><small>{{ sectorLabel(item.sectorType) }} · 主力 {{ amount(item.mainNetInflow) }}</small></span>
          <span><b :class="gainClass(item.changePct)">{{ signedPercent(item.changePct) }}</b><RightOutlined /></span>
        </button>
      </div>
      <div v-else class="empty-block"><a-empty description="暂无相关板块" /></div>
    </PageSection>

    <PageSection title="代表标的" description="点击标的穿透到个股决策">
      <div v-if="analysis.relatedSecurities?.length" class="security-list">
        <button v-for="item in analysis.relatedSecurities" :key="item.symbol || item.code" :disabled="decisionLoading" @click="openDecision(item)">
          <span><strong>{{ item.securityName }}</strong><small>{{ item.symbol || item.code }} · {{ item.sectorNames || keyword }}</small></span>
          <span><b>{{ price(item.lastPrice) }}</b><small :class="gainClass(item.changePct)">{{ signedPercent(item.changePct) }}</small></span>
          <RightOutlined />
        </button>
      </div>
      <div v-else class="empty-block"><a-empty description="选择具体板块后查看代表标的" /></div>
    </PageSection>

    <PageSection title="资讯与大事件" :description="`${analysis.newsSource || '公开资讯'} · ${events.length}条`">
      <div v-if="events.length" class="event-list">
        <button v-for="item in events" :key="item.eventId || item.sourceUrl || item.title" @click="showEvent(item)">
          <span class="event-source">{{ item.mediaName || '公开资讯' }}</span>
          <strong>{{ item.title }}</strong>
          <p>{{ item.summary || '点击查看资讯详情和来源' }}</p>
          <time>{{ formatTime(item.publishTime) }}</time>
        </button>
      </div>
      <div v-else class="empty-block"><a-empty :description="loading ? '正在加载资讯' : '所选主题暂无公开资讯'" /></div>
    </PageSection>

    <p class="risk-note">公开资讯仅用于辅助研究，新闻热度不等于买入信号；进入个股决策后仍需结合因子评分、风险门禁和持仓情况判断。</p>
  </div>

  <a-drawer v-model:open="eventVisible" placement="bottom" height="72vh" title="资讯详情">
    <article v-if="selectedEvent" class="event-detail">
      <span>{{ selectedEvent.mediaName || '公开资讯' }} · {{ formatTime(selectedEvent.publishTime) }}</span>
      <h2>{{ selectedEvent.title }}</h2>
      <p>{{ selectedEvent.summary || '该数据源未提供更多摘要，请打开原文查看完整内容。' }}</p>
      <div class="detail-actions">
        <a-button @click="searchRelated">查看相关行情</a-button>
        <a-button v-if="selectedEvent.sourceUrl" type="primary" :href="selectedEvent.sourceUrl" target="_blank" rel="noopener noreferrer">
          打开原文 <ExportOutlined />
        </a-button>
      </div>
    </article>
  </a-drawer>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { message } from 'ant-design-vue';
import { ExportOutlined, RightOutlined } from '@ant-design/icons-vue';
import PageSection from '@/components/PageSection.vue';
import { quantApi } from '@/api';
import { cacheTime, hasRows, readCache, writeCache } from '@/utils/stale-cache';
import { amount, gainClass, price, signedPercent } from '@/utils/format';

const route = useRoute();
const router = useRouter();
const loading = ref(false);
const cacheMeta = ref({ savedAt: 0, stale: false });
const decisionLoading = ref(false);
const keyword = ref(String(route.query.keyword || '全市场'));
const sectorType = ref(normalizeSectorType(route.query.sectorType || 'ALL'));
const eventVisible = ref(false);
const selectedEvent = ref();
const sectorTypes = [{ label: '全部', value: 'ALL' }, { label: '行业', value: 'INDUSTRY' }, { label: '概念', value: 'CONCEPT' }];
const defaults = ['全市场', '科技芯片', '人工智能', '新能源', '医药生物', '金融', '军工', '消费'];
const emptyAnalysis = () => ({ hotSectors: [], relatedSectors: [], relatedSecurities: [], events: [], industryOptions: [], conceptOptions: [], warnings: [] });
const analysis = reactive(emptyAnalysis());
const events = computed(() => analysis.events || []);
const sectorRows = computed(() => (analysis.relatedSectors?.length ? analysis.relatedSectors : analysis.hotSectors || []).slice(0, 20));
const analysisCacheMessage = computed(() => {
  const base = analysis.dataNote || '公开资讯与市场主题';
  return cacheMeta.value.savedAt ? `${base} · 先显示缓存 ${cacheTime(cacheMeta.value.savedAt)}${cacheMeta.value.stale ? '，后台刷新中' : ''}` : base;
});
const topicOptions = computed(() => {
  const source = sectorType.value === 'INDUSTRY' ? analysis.industryOptions : sectorType.value === 'CONCEPT' ? analysis.conceptOptions : defaults;
  return Array.from(new Set(['全市场', ...(source || []), ...defaults])).slice(0, 18);
});

function cacheKey() { return ['mobile:news', sectorType.value, keyword.value.trim() || '全市场'].join(':'); }
async function load(forceRefresh = false) {
  const query = keyword.value.trim() || '全市场';
  keyword.value = query;
  const key = cacheKey();
  const hasContent = hasRows(analysis, ['hotSectors', 'relatedSectors', 'relatedSecurities', 'events']);
  const cached = !forceRefresh && !hasContent ? readCache(key) : null;
  if (cached?.data) {
    Object.assign(analysis, emptyAnalysis(), cached.data);
    cacheMeta.value = { savedAt: cached.savedAt, stale: cached.stale };
  }
  const showLoading = forceRefresh || !hasRows(analysis, ['hotSectors', 'relatedSectors', 'relatedSecurities', 'events']);
  if (showLoading) loading.value = true;
  try {
    const result = await quantApi.analysisOverview({ keyword: query, sectorType: sectorType.value, pageNum: 1, pageSize: 30, forceRefresh });
    const data = result.data || {};
    Object.assign(analysis, emptyAnalysis(), data);
    cacheMeta.value = { savedAt: 0, stale: false };
    if (hasRows(data, ['hotSectors', 'relatedSectors', 'relatedSecurities', 'events'])) writeCache(key, data);
    router.replace({ path: '/news', query: { keyword: query, sectorType: sectorType.value } });
  } finally {
    if (showLoading) loading.value = false;
  }
}
function resetKeyword() { keyword.value = '全市场'; load(); }
function selectTopic(value) { keyword.value = value; load(); }
function drillSector(item) {
  keyword.value = item.sectorName;
  sectorType.value = normalizeSectorType(item.sectorType);
  load();
  window.scrollTo({ top: 0, behavior: 'smooth' });
}
function showEvent(item) { selectedEvent.value = item; eventVisible.value = true; }
function searchRelated() {
  const title = selectedEvent.value?.title || '';
  const matched = [...topicOptions.value].filter((item) => item !== '全市场' && title.includes(item)).sort((a, b) => b.length - a.length)[0];
  keyword.value = matched || keyword.value || '全市场';
  eventVisible.value = false;
  load();
}
async function openDecision(item) {
  const symbol = String(item.symbol || item.code || '');
  if (!symbol) return;
  decisionLoading.value = true;
  try {
    const result = await quantApi.securities({ searchWord: symbol.split('.')[0], pageNum: 1, pageSize: 20 });
    const code = symbol.split('.')[0];
    const security = (result.data?.list || []).find((row) => String(row.symbol || '').split('.')[0] === code);
    if (!security) return message.warning('该标的尚未进入标的中心，请先同步标的资料');
    localStorage.setItem('hengce_mobile_security', JSON.stringify(security));
    router.push('/decision');
  } finally {
    decisionLoading.value = false;
  }
}
function normalizeSectorType(value) {
  const text = String(value || '').toUpperCase();
  if (text.includes('CONCEPT') || value === '概念') return 'CONCEPT';
  if (text.includes('INDUSTRY') || value === '行业') return 'INDUSTRY';
  return 'ALL';
}
function sectorLabel(value) { return normalizeSectorType(value) === 'CONCEPT' ? '概念' : '行业'; }
function formatTime(value) { return value ? String(value).replace('T', ' ').slice(5, 16) : '--'; }
onMounted(load);
</script>

<style scoped>
.news-query{padding:13px;border:1px solid #e0e4e8;border-radius:8px;background:#fff;display:flex;flex-direction:column;gap:10px}.topic-list{padding:12px;display:flex;gap:8px;overflow-x:auto;scrollbar-width:none}.topic-list button{flex:none;min-height:34px;border:1px solid #dfe3e7;border-radius:17px;padding:0 13px;background:#fff;color:#626c76}.topic-list button.active{border-color:#b42330;background:#b42330;color:#fff}.sector-list,.security-list,.event-list{display:flex;flex-direction:column}.sector-list button,.security-list button,.event-list button{width:100%;border:0;border-bottom:1px solid #edf0f2;background:#fff;text-align:left}.sector-list button:last-child,.security-list button:last-child,.event-list button:last-child{border-bottom:0}.sector-list button{min-height:64px;padding:10px 14px;display:flex;align-items:center;justify-content:space-between;gap:10px}.sector-list button>span{display:flex;flex-direction:column}.sector-list button>span:last-child{align-items:flex-end;gap:5px}.sector-list small,.security-list small{margin-top:3px;color:#89919a;font-size:10px}.security-list button{min-height:68px;padding:10px 14px;display:grid;grid-template-columns:minmax(0,1fr) auto 14px;align-items:center;gap:9px}.security-list button>span{min-width:0;display:flex;flex-direction:column}.security-list button>span:nth-child(2){text-align:right}.event-list button{padding:13px 14px;display:grid;grid-template-columns:minmax(0,1fr) auto;gap:5px 10px}.event-list strong{grid-column:1/-1;font-size:14px;line-height:1.45}.event-list p{grid-column:1/-1;margin:0;color:#727b84;font-size:11px;line-height:1.55;display:-webkit-box;overflow:hidden;-webkit-line-clamp:2;-webkit-box-orient:vertical}.event-source,.event-list time{color:#9299a1;font-size:10px}.event-list time{text-align:right}.event-detail>span{color:#8a929b;font-size:11px}.event-detail h2{margin:12px 0;font-size:20px;line-height:1.45;letter-spacing:0}.event-detail p{color:#5f6974;line-height:1.8;white-space:pre-wrap}.detail-actions{margin-top:24px;display:flex;justify-content:flex-end;gap:10px}.risk-note{margin:0;padding:2px 4px 12px;color:#8a6262;font-size:10px;line-height:1.6}
</style>
