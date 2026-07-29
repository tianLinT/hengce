<template>
  <div class="page-stack">
    <a-alert type="warning" show-icon message="这里只展示人工在券商端已经完成的成交，不连接券商，也不会发送委托" />
    <template v-if="overview.account">
      <PageSection :title="overview.account.accountName" :description="`${statusName(overview.account.accountStatus)} · 当前${overview.account.capitalStagePct}%资金阶段`"><MetricGrid :items="metrics"/></PageSection>
      <a-alert v-for="warning in overview.summary?.warnings||[]" :key="warning" type="warning" show-icon :message="warning"/>
      <PageSection title="真实成交" :description="`${overview.trades?.length||0}笔记录`"><div v-if="overview.trades?.length" class="trade-list"><article v-for="item in overview.trades" :key="item.liveTradeId"><header><div><strong>{{item.securityName}}</strong><span>{{item.symbol}} · {{dateTime(item.tradeTime)}}</span></div><a-tag :color="item.side==='BUY'?'red':'green'">{{item.side==='BUY'?'买入':'卖出'}}</a-tag></header><div class="two-column-detail"><div class="detail-item"><span>数量 / 价格</span><strong>{{item.quantity}} / {{price(item.price)}}</strong></div><div class="detail-item"><span>成交额</span><strong>{{money(item.amount)}}</strong></div><div class="detail-item"><span>模拟价格</span><strong>{{price(item.paperPrice)}}</strong></div><div class="detail-item"><span>价格偏差</span><strong>{{signedPercent(item.executionDeviationPct)}}</strong></div></div></article></div><div v-else class="empty-block"><a-empty description="暂无真实成交记录"/></div></PageSection>
    </template>
    <div v-else class="empty-block"><a-empty :description="overview.paperAccount?'尚未建立小资金验证账户':'请先创建模拟账户'"/></div>
  </div>
</template>

<script setup>
import { computed,onMounted,reactive } from 'vue';import PageSection from '@/components/PageSection.vue';import MetricGrid from '@/components/MetricGrid.vue';import { quantApi } from '@/api';import { dateTime,money,percent,price,signedPercent } from '@/utils/format';
const overview=reactive({account:null,paperAccount:null,summary:{warnings:[]},trades:[]});const metrics=computed(()=>[{label:'真实成交',value:`${overview.summary?.tradeCount||0}笔`,note:`成交额${money(overview.summary?.actualTurnover)}`},{label:'对账匹配率',value:percent(overview.summary?.matchRatePct),note:`未匹配${overview.summary?.unmatchedCount||0}笔`},{label:'价格不利偏差',value:signedPercent(overview.summary?.averageExecutionDeviationPct),note:'正值表示真实成交更差'},{label:'数量完成率',value:percent(overview.summary?.averageQuantityCompletionPct),note:`费用${money(overview.summary?.actualTotalFee)}`}]);async function load(){Object.assign(overview,(await quantApi.validation()).data||{});}function statusName(v){return({PREPARING:'准备中',RUNNING:'运行中',PAUSED:'已暂停',COMPLETED:'已完成'}[v]||v);}onMounted(load);
</script>

<style scoped>
.trade-list{display:flex;flex-direction:column}.trade-list article{border-bottom:1px solid #edf0f2}.trade-list article:last-child{border-bottom:0}.trade-list header{padding:12px 14px;display:flex;justify-content:space-between}.trade-list header>div{display:flex;flex-direction:column}.trade-list header span{margin-top:3px;color:#89919a;font-size:10px}
</style>
