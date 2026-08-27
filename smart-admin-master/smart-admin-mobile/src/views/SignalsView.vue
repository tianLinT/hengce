<template>
  <div class="page-stack">
    <PageSection flush><div class="toolbar"><a-date-picker v-model:value="date" style="flex:1"/><a-select v-model:value="form.signalStage" allow-clear placeholder="全部阶段" :options="stages" style="flex:1"/><a-button type="primary" @click="query(true)">查询</a-button></div></PageSection>
    <a-spin :spinning="loading"><div v-if="rows.length" class="signal-list"><article v-for="item in rows" :key="item.signalId"><header><div><strong>{{item.securityName}}</strong><span>{{item.symbol}} · {{item.tradeDate}}</span></div><a-tag :color="signalColor(item.signalType)" @click.stop="showTerm('signalType', '信号类型')">{{signalName(item.signalType)}}</a-tag></header><p @click="showTerm('signalMessage', '信号说明')">{{item.signalMessage}}</p><footer><span><em @click.stop="showTerm('signalStage', '信号阶段')">{{stageName(item.signalStage)}}</em> · <em @click.stop="showTerm('strategyName', '策略名称')">{{item.strategyName}}</em></span><strong @click.stop="showTerm('triggerPrice', '触发价格')">{{price(item.triggerPrice)}}</strong></footer></article></div><StateBlock v-else-if="errorMessage" type="error" title="信号列表加载失败" :description="errorMessage" action-text="重新查询" @action="query(true)" /><StateBlock v-else type="empty" title="暂无信号记录" description="当前日期或阶段没有触发信号。" /></a-spin>
    <a-button v-if="rows.length<total" block @click="loadMore">加载更多</a-button>
  </div>
</template>

<script setup>
import { onMounted,reactive,ref,watch } from 'vue';import dayjs from 'dayjs';import { Modal } from 'ant-design-vue';import PageSection from '@/components/PageSection.vue';import StateBlock from '@/components/StateBlock.vue';import { quantApi } from '@/api';import { price, signalColor, signalName } from '@/utils/format';import { termText } from '@/utils/term-glossary';
const date=ref(),rows=ref([]),total=ref(0),loading=ref(false),errorMessage=ref(''),form=reactive({tradeDate:undefined,signalStage:undefined,signalType:undefined,pageNum:1,pageSize:20});const stages=[{label:'盘中预警',value:'INTRADAY'},{label:'收盘确认',value:'CLOSE'}];watch(date,v=>form.tradeDate=v?.format('YYYY-MM-DD'));
async function query(reset=false){if(reset)form.pageNum=1;loading.value=true;try{errorMessage.value='';const d=(await quantApi.signals(form)).data||{};rows.value=reset?d.list||[]:[...rows.value,...(d.list||[])];total.value=d.total||rows.value.length;}catch(error){errorMessage.value=error?.msg||error?.message||'行情服务暂时不可用，请稍后重试。';}finally{loading.value=false;}}function loadMore(){form.pageNum+=1;query();}function stageName(v){return v==='INTRADAY'?'盘中预警':'收盘确认';}function showTerm(key,title){Modal.info({title,content:termText(key),okText:'知道了'});}onMounted(()=>query(true));
</script>

<style scoped>
.signal-list{display:flex;flex-direction:column;gap:10px}.signal-list article{border:1px solid #e0e4e8;border-radius:8px;background:#fff}.signal-list header{padding:12px 14px;display:flex;justify-content:space-between}.signal-list header>div{display:flex;flex-direction:column}.signal-list header span{margin-top:3px;color:#8a929b;font-size:10px}.signal-list p{margin:0;padding:9px 14px;color:#68717b;font-size:11px;line-height:1.55;border-top:1px solid #edf0f2}.signal-list footer{padding:9px 14px;border-top:1px solid #edf0f2;display:flex;justify-content:space-between;color:#858d96;font-size:10px}.signal-list footer em{font-style:normal;border-bottom:1px dashed #aeb6c2}.signal-list footer strong{color:#333940;font-size:13px;border-bottom:1px dashed #aeb6c2;cursor:pointer}
</style>

