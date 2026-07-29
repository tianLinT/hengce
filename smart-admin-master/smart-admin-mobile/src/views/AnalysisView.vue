<template>
  <div class="page-stack">
    <div class="index-grid"><article v-for="item in indices.slice(0, 6)" :key="item.code"><span>{{ item.name }}</span><strong>{{ price(item.lastPrice) }}</strong><small :class="gainClass(item.changePct)">{{ quotePercent(item.changePct) }}</small></article></div>
    <div class="chip-scroll"><button v-for="item in flowTypes" :key="item.value" class="chip" :class="{ active: flowType === item.value }" @click="changeFlow(item.value)">{{ item.label }}</button></div>
    <PageSection title="主力资金流向" description="行业与概念板块净流入排序">
      <div v-if="flowRows.length" class="flow-list"><button v-for="(item,index) in flowRows" :key="item.sectorCode || item.sectorName" @click="openSector(item)"><b>{{ index + 1 }}</b><div><strong>{{ item.sectorName }}</strong><span>{{ item.sectorTypeName || item.sectorType }}</span></div><div><strong :class="gainClass(item.mainNetInflow)">{{ amount(item.mainNetInflow) }}</strong><span :class="gainClass(item.changePct)">{{ signedPercent(item.changePct) }}</span></div><RightOutlined /></button></div>
      <div v-else class="empty-block"><a-empty description="暂无资金流数据" /></div>
    </PageSection>
    <PageSection title="行业热度与大事件" description="按关键词筛选市场信息">
      <div class="toolbar"><a-input-search v-model:value="keyword" placeholder="例如：科技、芯片、医药" enter-button="分析" :loading="analysisLoading" @search="loadAnalysis" /><a-button block @click="openNewsCenter">进入资讯中心并查看板块、标的和原文 <RightOutlined /></a-button></div>
      <div v-if="news.length" class="news-list"><button v-for="item in news" :key="item.sourceUrl || item.url || item.title" @click="openNewsItem(item)"><a-tag :color="importanceColor(item.importance)">{{ item.category || '市场' }}</a-tag><div><strong>{{ item.title }}</strong><p>{{ item.summary || item.content }}</p><time>{{ item.publishTime || item.time }}</time></div><RightOutlined /></button></div>
      <div v-else class="empty-block"><a-empty description="输入行业关键词查看热点新闻" /></div>
    </PageSection>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'; import { useRouter } from 'vue-router'; import { RightOutlined } from '@ant-design/icons-vue'; import PageSection from '@/components/PageSection.vue'; import { quantApi } from '@/api'; import { amount, gainClass, price, quotePercent, signedPercent } from '@/utils/format';
const router=useRouter(); const indices=ref([]),flowRows=ref([]),flowType=ref('ALL'),keyword=ref('科技'),news=ref([]),analysisLoading=ref(false); const flowTypes=[{label:'全部',value:'ALL'},{label:'行业',value:'INDUSTRY'},{label:'概念',value:'CONCEPT'}];
async function loadIndices(){indices.value=(await quantApi.indexQuotes()).data||[];} async function changeFlow(value){flowType.value=value; const r=await quantApi.fundFlow(value,20); const d=r.data||{}; flowRows.value=d.sectors||d.items||d.rankings||[];}
async function loadAnalysis(){analysisLoading.value=true;try{const r=await quantApi.analysisOverview({keyword:keyword.value,pageNum:1,pageSize:30});const d=r.data||{};news.value=d.news||d.events||d.hotNews||[];}finally{analysisLoading.value=false;}}
function openSector(item){router.push({path:'/news',query:{keyword:item.sectorName,sectorType:item.sectorType||flowType.value}});} function openNewsCenter(){router.push({path:'/news',query:{keyword:keyword.value||'全市场',sectorType:flowType.value}});} function openNewsItem(item){if(item.sourceUrl||item.url)window.open(item.sourceUrl||item.url,'_blank','noopener,noreferrer');else openNewsCenter();} function importanceColor(v){return v==='HIGH'||v==='重大'?'red':v==='MEDIUM'?'orange':'blue';} onMounted(()=>Promise.allSettled([loadIndices(),changeFlow('ALL'),loadAnalysis()]));
</script>

<style scoped>
.index-grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:8px}.index-grid article{min-height:86px;padding:13px;border:1px solid #e0e4e8;border-radius:8px;background:#fff;display:flex;flex-direction:column}.index-grid span{color:#727b84;font-size:11px}.index-grid strong{margin-top:5px;font-size:18px}.index-grid small{margin-top:3px;font-size:11px}.toolbar{display:flex;flex-direction:column;gap:8px}.flow-list>button{width:100%;min-height:64px;padding:10px 14px;border:0;border-bottom:1px solid #edf0f2;background:#fff;display:grid;grid-template-columns:24px minmax(0,1fr) auto 14px;align-items:center;gap:10px;text-align:left}.flow-list>button>b{color:#a1a7ae}.flow-list>button>div{display:flex;flex-direction:column}.flow-list>button>div:nth-child(3){text-align:right}.flow-list span{margin-top:3px;color:#8a929b;font-size:10px}.news-list button{width:100%;padding:13px 14px;border:0;border-bottom:1px solid #edf0f2;background:#fff;display:grid;grid-template-columns:52px minmax(0,1fr) 14px;gap:10px;text-align:left}.news-list button:last-child{border-bottom:0}.news-list strong{line-height:1.45}.news-list p{margin:5px 0;color:#727b84;font-size:11px;line-height:1.55;display:-webkit-box;overflow:hidden;-webkit-line-clamp:3;-webkit-box-orient:vertical}.news-list time{color:#9aa0a8;font-size:10px}
</style>
