<template>
  <section class="heat-panel">
    <header><div><span>市场宽度</span><h2>{{ marketMood }}</h2></div><strong>{{ activityRate }}</strong></header>
    <div class="metric-grid">
      <div v-for="metric in metrics" :key="metric.label" :class="`is-${metric.tone}`">
        <span>{{ metric.label }}</span><strong>{{ metric.value }}</strong><small>{{ metric.note }}</small>
      </div>
    </div>
    <div class="breadth-label"><span>上涨 {{ upShare }}%</span><span>平盘 {{ flatShare }}%</span><span>下跌 {{ downShare }}%</span></div>
    <div class="breadth-bar"><i class="up" :style="{width:`${upShare}%`}"/><i class="flat" :style="{width:`${flatShare}%`}"/><i class="down" :style="{width:`${downShare}%`}"/></div>
    <div class="summary-row">
      <div><span>涨跌比</span><strong>{{ advanceDeclineRatio }}</strong></div>
      <div><span>涨跌停差</span><strong :class="limitBalance >= 0 ? 'up-text' : 'down-text'">{{ signed(limitBalance) }}</strong></div>
      <div><span>交易标的</span><strong>{{ activeStockCount.toLocaleString('zh-CN') }}</strong></div>
    </div>
  </section>
</template>

<script setup>
import { computed } from 'vue';

const props=defineProps({section:{type:Object,required:true}});
const values=computed(()=>Object.fromEntries((props.section.rows||[]).map(row=>[String(row.item||'').toLowerCase(),row.value])));
const numberValue=name=>Number(values.value[String(name).toLowerCase()]||0);
const upCount=computed(()=>numberValue('上涨')),downCount=computed(()=>numberValue('下跌')),flatCount=computed(()=>numberValue('平盘'));
const limitUpCount=computed(()=>numberValue('涨停')),limitDownCount=computed(()=>numberValue('跌停'));
const activeStockCount=computed(()=>upCount.value+downCount.value+flatCount.value);
const percent=value=>activeStockCount.value?(value/activeStockCount.value*100).toFixed(1):'0.0';
const upShare=computed(()=>percent(upCount.value)),downShare=computed(()=>percent(downCount.value)),flatShare=computed(()=>percent(flatCount.value));
const activityRate=computed(()=>String(values.value['活跃度']||'--'));
const limitBalance=computed(()=>limitUpCount.value-limitDownCount.value);
const advanceDeclineRatio=computed(()=>downCount.value?(upCount.value/downCount.value).toFixed(2):'--');
const marketMood=computed(()=>Number(upShare.value)>=55?'市场偏强':Number(upShare.value)>=45?'市场均衡':Number(upShare.value)>=35?'市场偏弱':'市场弱势');
const metrics=computed(()=>[
  {label:'上涨',value:upCount.value.toLocaleString('zh-CN'),note:`${upShare.value}%`,tone:'up'},
  {label:'下跌',value:downCount.value.toLocaleString('zh-CN'),note:`${downShare.value}%`,tone:'down'},
  {label:'涨停',value:limitUpCount.value.toLocaleString('zh-CN'),note:`真实 ${numberValue('真实涨停')}`,tone:'up'},
  {label:'跌停',value:limitDownCount.value.toLocaleString('zh-CN'),note:`真实 ${numberValue('真实跌停')}`,tone:'down'},
  {label:'平盘',value:flatCount.value.toLocaleString('zh-CN'),note:`${flatShare.value}%`,tone:'flat'},
  {label:'停牌',value:numberValue('停牌').toLocaleString('zh-CN'),note:'未交易',tone:'flat'},
]);
function signed(value){return value>0?`+${value}`:String(value);}
</script>

<style scoped>
.heat-panel{padding:15px;background:#fff;border:1px solid #e0e4e8}.heat-panel header{display:flex;align-items:flex-end;justify-content:space-between}.heat-panel header span{font-size:11px;color:#89919a}.heat-panel h2{margin:3px 0 0;font-size:19px;letter-spacing:0}.heat-panel header>strong{font-size:25px;color:#b32132}.metric-grid{margin-top:14px;display:grid;grid-template-columns:repeat(3,minmax(0,1fr));border:1px solid #e7e9ec}.metric-grid>div{padding:11px;border-right:1px solid #e7e9ec;border-bottom:1px solid #e7e9ec;display:flex;flex-direction:column}.metric-grid>div:nth-child(3n){border-right:0}.metric-grid>div:nth-child(n+4){border-bottom:0}.metric-grid span{font-size:10px;color:#7b838c}.metric-grid strong{margin:4px 0 2px;font-size:19px}.metric-grid small{font-size:9px;color:#969da4}.is-up strong,.up-text{color:#c51f32}.is-down strong,.down-text{color:#16845b}.is-flat strong{color:#4d5966}.breadth-label{margin-top:14px;display:flex;justify-content:space-between;font-size:9px;color:#737c85}.breadth-bar{height:10px;margin-top:6px;display:flex;overflow:hidden;border-radius:2px;background:#eceff2}.breadth-bar i{display:block;min-width:1px}.breadth-bar .up{background:#c93445}.breadth-bar .flat{background:#aab1b8}.breadth-bar .down{background:#26906a}.summary-row{margin-top:14px;padding-top:12px;border-top:1px solid #eceef0;display:grid;grid-template-columns:repeat(3,minmax(0,1fr))}.summary-row>div{border-right:1px solid #eceef0;text-align:center;display:flex;flex-direction:column}.summary-row>div:last-child{border-right:0}.summary-row span{font-size:9px;color:#7b838c}.summary-row strong{margin-top:3px;font-size:16px}
</style>
