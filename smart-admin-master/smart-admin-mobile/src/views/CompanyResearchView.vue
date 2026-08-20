<template>
  <div class="page-stack">
    <div class="page-intro"><h1>{{ selected?.securityName || '个股研究' }}</h1><p>{{ selected?.symbol || '选择股票查看公司资料' }}</p></div>
    <a-select v-if="watchlistOptions.length" :value="selected?.symbol" :options="watchlistOptions" size="large" placeholder="我的自选股票" @change="chooseWatchlist" />
    <a-button size="large" block @click="picker.open(selected?.symbol || '')"><SearchOutlined />选择研究标的</a-button>
    <SecurityPicker ref="picker" @choose="chooseSecurity" />

    <a-tabs v-model:active-key="view" class="research-tabs" @change="loadData()">
      <a-tab-pane v-for="item in views" :key="item.value" :tab="item.short" />
    </a-tabs>
    <a-alert type="info" show-icon :message="`AKShare · ${activeLabel}${result.persisted ? ' · 已入库' : ''}`" :description="researchDescription" />
    <a-alert v-for="warning in result.warnings || []" :key="warning" type="warning" show-icon :message="warning" />

    <a-spin :spinning="loading">
      <PageSection v-for="section in sections" :key="section.key" :title="section.title" :description="`共 ${section.total || 0} 条`" flush>
        <InsightSection :section="section" />
      </PageSection>
      <div v-if="!loading && !sections.length" class="empty-block"><a-empty description="该标的暂无此类资料" /></div>
    </a-spin>

    <a-button v-if="selected" type="primary" size="large" block @click="$router.push({path:'/decision',query:{securityId:selected.securityId}})"><FundProjectionScreenOutlined />进入个股决策</a-button>
    <p class="risk-note">盈利预测和研报是第三方观点，应结合正式公告核验。</p>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue';
import { FundProjectionScreenOutlined, SearchOutlined } from '@ant-design/icons-vue';
import { quantApi } from '@/api';
import { cacheTime, hasRows, readCache, writeCache } from '@/utils/stale-cache';
import PageSection from '@/components/PageSection.vue';
import SecurityPicker from '@/components/SecurityPicker.vue';
import InsightSection from '@/components/InsightSection.vue';

const picker=ref(),selected=ref({securityName:'平安银行',symbol:'000001.SZ'}),watchlistSecurities=ref([]),view=ref('profile'),loading=ref(false),cacheMeta=ref({savedAt:0,stale:false}),result=ref({sections:[],warnings:[]});
const views=[{short:'资料',label:'基本资料',value:'profile'},{short:'财务',label:'财务指标',value:'financial'},{short:'预测',label:'盈利预测',value:'forecast'},{short:'研报',label:'机构研报',value:'research'},{short:'公告',label:'公司公告',value:'announcement'}];
const sections=computed(()=>result.value.sections||[]),activeLabel=computed(()=>views.find(item=>item.value===view.value)?.label||'公司资料');
const researchDescription=computed(()=>`更新于 ${formatTime(result.value.dataTime)}${cacheMeta.value.savedAt ? ` · 先显示缓存 ${cacheTime(cacheMeta.value.savedAt)}${cacheMeta.value.stale ? '，后台刷新中' : ''}` : ''}`);
const watchlistOptions=computed(()=>watchlistSecurities.value.map(item=>({label:`${item.securityName} · ${item.symbol}${item.groupName?`（${item.groupName}）`:''}`,value:item.symbol})));
async function loadWatchlist(){const r=await quantApi.watchSecurities();watchlistSecurities.value=r.data||[];if(watchlistSecurities.value.length)selected.value=watchlistSecurities.value[0];}
function chooseWatchlist(symbol){const item=watchlistSecurities.value.find(row=>row.symbol===symbol);if(item){selected.value=item;loadData();}}
function chooseSecurity(item){selected.value=item;loadData();}
function cacheKey(){return ['mobile:company-research',selected.value?.symbol||'',view.value].join(':');}
async function loadData(forceRefresh=false){if(!selected.value?.symbol)return;const key=cacheKey();const cached=!forceRefresh&&!sections.value.length?readCache(key):null;if(cached?.data){result.value=cached.data;cacheMeta.value={savedAt:cached.savedAt,stale:cached.stale};}const showLoading=forceRefresh||!sections.value.length;if(showLoading)loading.value=true;try{const r=await quantApi.companyInsight(selected.value.symbol,{view:view.value,limit:100,forceRefresh});const data=r.data||{sections:[],warnings:[]};result.value=data;cacheMeta.value={savedAt:0,stale:false};if(hasRows(data,['sections']))writeCache(key,data);}finally{if(showLoading)loading.value=false;}}
function formatTime(value){return value?String(value).replace('T',' '):'--';}
onMounted(async()=>{try{await loadWatchlist();}finally{await loadData();}});
</script>

<style scoped>
.research-tabs{padding:0 8px;background:#fff;border:1px solid #e0e4e8}.risk-note{margin:0;padding:2px 4px 12px;color:#8a6262;font-size:10px}
</style>
