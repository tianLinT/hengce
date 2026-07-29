<template>
  <div class="page-stack">
    <PageSection title="策略版本" description="移动端快速查看版本状态">
      <div class="mobile-list"><div v-for="item in versions" :key="item.versionId" class="list-row"><div class="list-row-main"><strong>{{item.versionName}}</strong><small>{{item.validationStatusLabel||item.validationStatus||'未验证'}} · {{item.createTime||''}}</small></div><a-tag :color="item.activeFlag?'red':'default'">{{item.activeFlag?'当前生效':'历史版本'}}</a-tag></div><div v-if="!versions.length" class="empty-block"><a-empty description="暂无策略版本" /></div></div>
    </PageSection>
    <PageSection title="当前因子权重" description="总权重应为100">
      <div class="factor-editor"><div v-for="item in factors" :key="item.key"><label><span>{{item.name}}</span><b>{{form[item.key]||0}}</b></label><a-slider v-model:value="form[item.key]" :min="0" :max="100" /></div></div>
    </PageSection>
    <PageSection title="决策阈值" description="买入分 > 持有分 > 卖出分">
      <div class="candidate-form"><a-input-number v-model:value="form.buyScore" addon-before="买入"/><a-input-number v-model:value="form.holdScore" addon-before="持有"/><a-input-number v-model:value="form.sellScore" addon-before="卖出"/><a-input-number v-model:value="form.reducePositionPct" addon-before="减仓" addon-after="%"/></div>
    </PageSection>
    <div class="sticky-action"><a-button @click="load">重置</a-button><a-button type="primary" :loading="saving" @click="save">保存当前配置</a-button></div>
  </div>
</template>

<script setup>
import { onMounted,reactive,ref } from 'vue';import { message } from 'ant-design-vue';import PageSection from '@/components/PageSection.vue';import { quantApi } from '@/api';
const versions=ref([]),saving=ref(false),form=reactive({});const factors=[{key:'trendWeight',name:'趋势'},{key:'momentumWeight',name:'动量'},{key:'volumeWeight',name:'量价'},{key:'riskWeight',name:'波动风险'},{key:'stabilityWeight',name:'稳定性'},{key:'fundamentalWeight',name:'基本面'}];
async function load(){const[a,b]=await Promise.all([quantApi.strategyVersions(),quantApi.factorConfig()]);versions.value=a.data||[];Object.assign(form,b.data||{});}async function save(){const sum=factors.reduce((s,i)=>s+Number(form[i.key]||0),0);if(sum!==100)return message.warning(`当前权重合计${sum}，必须等于100`);if(!(form.buyScore>form.holdScore&&form.holdScore>form.sellScore))return message.warning('买入分必须大于持有分，持有分必须大于卖出分');saving.value=true;try{await quantApi.saveFactorConfig(form);message.success('因子配置已保存');await load();}finally{saving.value=false;}}onMounted(load);
</script>

<style scoped>
.factor-editor>div{padding:10px 14px;border-bottom:1px solid #edf0f2}.factor-editor label{display:flex;justify-content:space-between}.factor-editor b{color:#b42330}.factor-editor .ant-slider{margin:10px 4px 3px}.candidate-form{padding:14px;display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:10px}.candidate-form>*{width:100%}
</style>
