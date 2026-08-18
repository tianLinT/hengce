<template>
  <div class="page-stack">
    <PageSection title="策略版本" description="移动端快速查看版本状态">
      <div class="mobile-list">
        <div v-for="item in versions" :key="item.versionId" class="list-row">
          <div class="list-row-main"><strong>{{ item.versionName }}</strong><small>{{ item.validationStatusLabel || item.validationStatus || '未验证' }} · {{ item.createTime || '' }}</small></div>
          <a-tag :color="item.activeFlag ? 'red' : 'default'">{{ item.activeFlag ? '当前生效' : '历史版本' }}</a-tag>
        </div>
        <div v-if="!versions.length" class="empty-block"><a-empty description="暂无策略版本" /></div>
      </div>
    </PageSection>

    <PageSection title="盘中策略名词解释" :description="intradayConfig ? `当前：${intradayConfig.versionName || '启用版本'}` : '点击各组查看参数作用'">
      <div v-if="intradayConfig" class="intraday-summary">
        <div><span>主周期</span><strong>{{ intradayConfig.mainPeriod || 5 }}分钟</strong></div>
        <div><span>确认K线</span><strong>{{ intradayConfig.confirmBars ?? '--' }}根</strong></div>
        <div><span>行情宽限</span><strong>{{ intradayConfig.freshnessSeconds ?? '--' }}秒</strong></div>
        <div><span>运行模式</span><strong>{{ intradayConfig.shadowModeFlag ? '影子' : '正式' }}</strong></div>
      </div>
      <a-collapse class="term-collapse" ghost accordion>
        <a-collapse-panel v-for="group in intradayTermGroups" :key="group.key" :header="group.title">
          <dl class="term-list">
            <div v-for="item in group.items" :key="item.name"><dt>{{ item.name }}</dt><dd>{{ item.help }}</dd></div>
          </dl>
        </a-collapse-panel>
      </a-collapse>
    </PageSection>

    <PageSection title="当前因子权重" description="修改后需保存为新版本，并经过验证/人工确认后启用">
      <div class="factor-editor"><div v-for="item in factors" :key="item.key"><label><span>{{ item.name }}</span><b>{{ form[item.key] || 0 }}</b></label><a-slider v-model:value="form[item.key]" :min="0" :max="100" /></div></div>
    </PageSection>
    <PageSection title="决策阈值" description="买入分 > 持有分 > 卖出分">
      <div class="candidate-form"><a-input-number v-model:value="form.buyScore" addon-before="买入"/><a-input-number v-model:value="form.holdScore" addon-before="持有"/><a-input-number v-model:value="form.sellScore" addon-before="卖出"/><a-input-number v-model:value="form.reducePositionPct" addon-before="减仓" addon-after="%"/></div>
    </PageSection>
    <PageSection title="保存为策略版本" description="不会直接覆盖当前启用配置"><div class="version-form"><a-input v-model:value="versionForm.versionName" placeholder="版本名称，例如：趋势增强V1" /><a-textarea v-model:value="versionForm.remark" :rows="3" maxlength="255" placeholder="必填：说明本次调参目标、适用范围和后续验证方式" /></div></PageSection><div class="sticky-action"><a-button @click="load">重置</a-button><a-button type="primary" :loading="saving" @click="save">保存为新版本</a-button></div>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue';
import { message } from 'ant-design-vue';
import PageSection from '@/components/PageSection.vue';
import { quantApi } from '@/api';

const versions = ref([]);
const saving = ref(false);
const form = reactive({});
const versionForm = reactive({ versionName: '', remark: '' });
const intradayConfig = ref(null);
const factors = [{ key: 'trendWeight', name: '趋势' }, { key: 'momentumWeight', name: '动量' }, { key: 'volumeWeight', name: '量价' }, { key: 'riskWeight', name: '波动风险' }, { key: 'stabilityWeight', name: '稳定性' }, { key: 'fundamentalWeight', name: '基本面' }];
const intradayTermGroups = [
  { key: 'control', title: '基础控制参数', items: [
    { name: '影子模式', help: '只计算并保存信号，不允许作为操作参考。新参数建议先用影子模式观察。' },
    { name: '连续确认K线', help: '价格连续位于VWAP上方的已完成5分钟K数量。越大越稳健但越滞后，通常为2至3根。' },
    { name: '状态冷却', help: '相同试仓或加仓信号再次生效前的等待时间，用于避免重复追单；不隐藏退出和止损风险。' },
    { name: '行情新鲜度', help: '允许行情抓取和传输延迟的宽限时间。过小容易误报过期，过大可能使用旧行情。' },
    { name: '最大VWAP偏离', help: '当前价高于VWAP的最大允许幅度。超过后提示等待回踩并降低价格位置风险得分，越小越保守。' },
  ] },
  { key: 'factor', title: '盘中因子', items: [
    { name: 'VWAP', help: '分时成交量加权均价，比较当前价与全天均价及均价方向；9:45前默认暂不参与评分。' },
    { name: '短周期趋势', help: '比较EMA5、EMA10和当前价位置，判断分钟级多头排列、整理或转弱。' },
    { name: '分钟动量', help: '根据最近3根和6根已完成分钟K涨跌幅，衡量短线加速或衰减。' },
    { name: '分钟量价', help: '比较最新一分钟成交量与前5根均量，并结合价格方向判断量价是否配合。' },
    { name: '开盘区间', help: '使用开盘后前3根已完成分钟K的高低区间，判断当前价处于下部、上部或突破。' },
    { name: '相对强弱', help: '计划比较个股、行业基准和大盘分钟涨幅。当前基准分钟数据尚未接入，暂不参与评分，也不会按零分处罚。' },
    { name: '价格位置风险', help: '依据价格偏离VWAP幅度及短线涨跌速度，评估追高、超跌和波动风险。' },
  ] },
  { key: 'threshold', title: '状态阈值', items: [
    { name: '退出', help: '已有持仓且评分小于等于该值时触发退出。调高会更早退出，调低会更能容忍波动。' },
    { name: '减仓', help: '已有持仓且评分小于等于该值，或短周期趋势转弱时提示减仓。' },
    { name: '试仓', help: '未持仓、日线允许买入且分钟趋势确认后，评分达到该值才提示试仓；调高会减少信号。' },
    { name: '加仓', help: '已有持仓、日线允许加仓且分钟趋势确认后，评分达到该值才提示加仓。' },
  ] },
];

async function load() {
  const [versionResult, factorResult, intradayResult] = await Promise.allSettled([
    quantApi.strategyVersions(), quantApi.factorConfig(), quantApi.intradayConfig(),
  ]);
  if (versionResult.status === 'fulfilled') versions.value = versionResult.value.data || [];
  if (factorResult.status === 'fulfilled') Object.assign(form, factorResult.value.data || {});
  if (intradayResult.status === 'fulfilled') intradayConfig.value = intradayResult.value.data || null;
}
function buildDefaultVersionName() {
  const now = new Date();
  const pad = (value) => String(value).padStart(2, '0');
  return `策略版本-${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}-${pad(now.getHours())}${pad(now.getMinutes())}`;
}
async function save() {
  const sum = factors.reduce((total, item) => total + Number(form[item.key] || 0), 0);
  if (sum !== 100) return message.warning(`当前权重合计${sum}，必须等于100`);
  if (!(Number(form.buyScore) > Number(form.holdScore) && Number(form.holdScore) > Number(form.sellScore))) return message.warning('买入分必须大于持有分，持有分必须大于卖出分');
  if (!versionForm.versionName.trim()) versionForm.versionName = buildDefaultVersionName();
  if (!versionForm.remark.trim()) return message.warning('请填写本次参数调整原因');
  saving.value = true;
  try {
    await quantApi.saveStrategyVersion({ ...form, ...versionForm });
    message.success('策略版本已保存，请完成滚动验证或人工确认后再启用');
    Object.assign(versionForm, { versionName: '', remark: '' });
    await load();
  } finally { saving.value = false; }
}
onMounted(load);
</script>

<style scoped>
.factor-editor > div { padding: 10px 14px; border-bottom: 1px solid #edf0f2; }
.factor-editor label { display: flex; justify-content: space-between; }
.factor-editor b { color: #b42330; }
.factor-editor .ant-slider { margin: 10px 4px 3px; }
.candidate-form { padding: 14px; display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; }
.candidate-form > * { width: 100%; }
.version-form { padding: 14px; display: grid; gap: 10px; }
.intraday-summary { padding: 12px 14px; display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; border-bottom: 1px solid #edf0f2; }
.intraday-summary > div { min-height: 52px; padding: 9px 11px; border: 1px solid #e2e5e9; border-radius: 6px; display: flex; flex-direction: column; }
.intraday-summary span { color: #858d96; font-size: 11px; }
.intraday-summary strong { margin-top: 3px; font-size: 14px; }
.term-collapse :deep(.ant-collapse-header) { padding: 12px 14px !important; font-weight: 600; }
.term-collapse :deep(.ant-collapse-content-box) { padding: 0 14px 12px !important; }
.term-list { margin: 0; }
.term-list > div { padding: 9px 0; border-bottom: 1px solid #edf0f2; }
.term-list > div:last-child { border-bottom: 0; }
.term-list dt { color: #24292f; font-weight: 600; }
.term-list dd { margin: 4px 0 0; color: #747d87; font-size: 12px; line-height: 1.6; }
</style>