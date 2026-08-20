<template>
  <div class="page-stack">
    <div class="page-intro"><h1>财经快讯</h1><p>按来源、日期和主题筛选实时财经信息</p></div>
    <PageSection title="资讯筛选" description="仅加载当前选择的数据源">
      <div class="filter-stack">
        <a-select v-model:value="source" :options="sourceOptions" size="large" @change="loadNews()" />
        <a-date-picker v-model:value="tradeDate" value-format="YYYY-MM-DD" size="large" style="width:100%" @change="loadNews()" />
        <a-input-search v-model:value="keyword" size="large" placeholder="A股、芯片、医药等" enter-button="查询" @search="loadNews()" />
      </div>
    </PageSection>
    <a-alert type="info" show-icon :message="result.source || 'AKShare公开资讯'" :description="flashDescription" />
    <a-alert v-for="warning in result.warnings || []" :key="warning" type="warning" show-icon :message="warning" />
    <a-spin :spinning="loading">
      <PageSection v-if="items.length" title="快讯列表" :description="`更新于 ${formatTime(result.fetchedAt)}`" flush>
        <div class="flash-list">
          <button v-for="item in items" :key="item.eventId" @click="openItem(item)">
            <time>{{ formatTime(item.publishTime).slice(11,16) }}</time>
            <span><small>{{ item.mediaName }}</small><strong>{{ item.title }}</strong><p>{{ item.summary }}</p></span>
            <RightOutlined />
          </button>
        </div>
      </PageSection>
      <div v-else-if="!loading" class="empty-block"><a-empty description="没有匹配资讯" /></div>
    </a-spin>
    <p class="risk-note">新闻热度不等于交易信号，重大消息请核对原文。</p>

    <a-drawer v-model:open="detailVisible" placement="bottom" height="72vh" title="资讯详情">
      <div v-if="selected" class="flash-detail"><span>{{ selected.mediaName }} · {{ formatTime(selected.publishTime) }}</span><h2>{{ selected.title }}</h2><p>{{ selected.summary }}</p><a-button v-if="selected.sourceUrl" type="primary" block :href="selected.sourceUrl" target="_blank">打开原文 <ExportOutlined /></a-button></div>
    </a-drawer>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue';
import dayjs from 'dayjs';
import { ExportOutlined, RightOutlined } from '@ant-design/icons-vue';
import { quantApi } from '@/api';
import { cacheTime, hasRows, readCache, writeCache } from '@/utils/stale-cache';
import PageSection from '@/components/PageSection.vue';

const source=ref('aggregate'),tradeDate=ref(dayjs().format('YYYY-MM-DD')),keyword=ref('A股'),loading=ref(false),cacheMeta=ref({savedAt:0,stale:false}),result=ref({items:[],warnings:[]}),detailVisible=ref(false),selected=ref(null);
const items=computed(()=>result.value.items||[]);
const flashDescription=computed(()=>`${result.value.tradeDate || tradeDate.value} · ${items.value.length}条${cacheMeta.value.savedAt ? ` · 先显示缓存 ${cacheTime(cacheMeta.value.savedAt)}${cacheMeta.value.stale ? '，后台刷新中' : ''}` : ''}`);
let refreshTimer;
const sourceOptions=[
  {label:'聚合资讯',value:'aggregate'},{label:'东方财富',value:'eastmoney'},{label:'财联社',value:'cls'},
  {label:'新浪财经',value:'sina'},{label:'富途',value:'futu'},{label:'同花顺',value:'ths'},
];
function cacheKey(){return ['mobile:news-flash',source.value,tradeDate.value,keyword.value.trim()||'A股'].join(':');}
async function loadNews(forceRefresh=false){const key=cacheKey();const cached=!forceRefresh&&!items.value.length?readCache(key):null;if(cached?.data){result.value=cached.data;cacheMeta.value={savedAt:cached.savedAt,stale:cached.stale};}const showLoading=forceRefresh||!items.value.length;if(showLoading)loading.value=true;try{const r=await quantApi.insightNews({keyword:keyword.value.trim()||'A股',keywords:keyword.value.trim()||'A股',tradeDate:tradeDate.value,source:source.value,limit:100,forceRefresh});const data=r.data||{items:[],warnings:[]};result.value=data;cacheMeta.value={savedAt:0,stale:false};if(hasRows(data,['items']))writeCache(key,data);}finally{if(showLoading)loading.value=false;}}
function openItem(item){if(item.sourceUrl)window.open(item.sourceUrl,'_blank','noopener,noreferrer');else{selected.value=item;detailVisible.value=true;}}
function formatTime(value){return value?String(value).replace('T',' '):'--';}
onMounted(()=>{loadNews();refreshTimer=window.setInterval(()=>{if(!document.hidden)loadNews();},60000);});
onBeforeUnmount(()=>window.clearInterval(refreshTimer));
</script>

<style scoped>
.filter-stack{padding:12px;display:flex;flex-direction:column;gap:10px}.flash-list button{width:100%;min-height:92px;padding:12px 14px;border:0;border-bottom:1px solid #edf0f2;background:#fff;display:grid;grid-template-columns:38px minmax(0,1fr) 14px;gap:10px;text-align:left}.flash-list time{font-weight:700}.flash-list button>span{min-width:0;display:flex;flex-direction:column}.flash-list small{color:#a52330;font-size:10px}.flash-list strong{margin-top:3px;line-height:1.4}.flash-list p{margin:4px 0 0;color:#747d86;font-size:10px;line-height:1.5;display:-webkit-box;overflow:hidden;-webkit-line-clamp:2;-webkit-box-orient:vertical}.flash-detail>span{color:#808891;font-size:11px}.flash-detail h2{margin:14px 0;font-size:20px;line-height:1.45}.flash-detail p{line-height:1.8;white-space:pre-wrap}.flash-detail .ant-btn{margin-top:22px}.risk-note{margin:0;padding:2px 4px 12px;color:#8a6262;font-size:10px}
</style>
