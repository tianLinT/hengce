<template>
  <div class="page-stack">
    <PageSection flush><div class="toolbar"><a-date-picker v-model:value="date" style="flex:1"/><a-select v-model:value="form.signalStage" allow-clear placeholder="全部阶段" :options="stages" style="flex:1"/><a-button type="primary" @click="query(true)">查询</a-button></div></PageSection>
    <a-spin :spinning="loading"><div v-if="rows.length" class="signal-list"><article v-for="item in rows" :key="item.signalId"><header><div><strong>{{item.securityName}}</strong><span>{{item.symbol}} · {{item.tradeDate}}</span></div><a-tag :color="signalColor(item.signalType)">{{signalName(item.signalType)}}</a-tag></header><p>{{item.signalMessage}}</p><footer><span>{{stageName(item.signalStage)}} · {{item.strategyName}}</span><strong>{{price(item.triggerPrice)}}</strong></footer></article></div><div v-else class="empty-block"><a-empty description="暂无信号记录"/></div></a-spin>
    <a-button v-if="rows.length<total" block @click="loadMore">加载更多</a-button>
  </div>
</template>

<script setup>
import { onMounted,reactive,ref,watch } from 'vue';import dayjs from 'dayjs';import PageSection from '@/components/PageSection.vue';import { quantApi } from '@/api';import { price } from '@/utils/format';
const date=ref(),rows=ref([]),total=ref(0),loading=ref(false),form=reactive({tradeDate:undefined,signalStage:undefined,signalType:undefined,pageNum:1,pageSize:20});const stages=[{label:'盘中预警',value:'INTRADAY'},{label:'收盘确认',value:'CLOSE'}];watch(date,v=>form.tradeDate=v?.format('YYYY-MM-DD'));
async function query(reset=false){if(reset)form.pageNum=1;loading.value=true;try{const d=(await quantApi.signals(form)).data||{};rows.value=reset?d.list||[]:[...rows.value,...(d.list||[])];total.value=d.total||rows.value.length;}finally{loading.value=false;}}function loadMore(){form.pageNum+=1;query();}function signalName(v){return({BUY:'买入',SELL:'卖出',HOLD:'持有',WARNING:'预警'}[v]||v);}function signalColor(v){return v==='BUY'?'red':v==='SELL'?'green':'orange';}function stageName(v){return v==='INTRADAY'?'盘中预警':'收盘确认';}onMounted(()=>query(true));
</script>

<style scoped>
.signal-list{display:flex;flex-direction:column;gap:10px}.signal-list article{border:1px solid #e0e4e8;border-radius:8px;background:#fff}.signal-list header{padding:12px 14px;display:flex;justify-content:space-between}.signal-list header>div{display:flex;flex-direction:column}.signal-list header span{margin-top:3px;color:#8a929b;font-size:10px}.signal-list p{margin:0;padding:9px 14px;color:#68717b;font-size:11px;line-height:1.55;border-top:1px solid #edf0f2}.signal-list footer{padding:9px 14px;border-top:1px solid #edf0f2;display:flex;justify-content:space-between;color:#858d96;font-size:10px}.signal-list footer strong{color:#333940;font-size:13px}
</style>
