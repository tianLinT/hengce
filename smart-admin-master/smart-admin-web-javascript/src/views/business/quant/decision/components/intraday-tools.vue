<template>
  <div class="intraday-tools">
    <a-space wrap>
      <a-button @click="openConfig"><SettingOutlined />盘中参数版本</a-button>
      <a-button :disabled="!securityId" @click="openReplay"><HistoryOutlined />分钟顺序回放</a-button>
    </a-space>

    <a-modal v-model:open="configVisible" title="盘中策略参数版本" width="780px" :confirm-loading="configSaving" ok-text="创建并启用新版本" @ok="saveConfig">
      <a-alert type="info" show-icon message="保存会创建新版本并停用旧版本，不会改写历史决策；影子模式下只记录信号。" />
      <a-form class="config-form" layout="vertical">
        <div class="form-grid">
          <a-form-item><template #label><TermLabel label="版本名称" :help="termHelp.versionName" /></template><a-input v-model:value="configForm.versionName" maxlength="60" /></a-form-item>
          <a-form-item><template #label><TermLabel label="影子模式" :help="termHelp.shadowModeFlag" /></template><a-switch v-model:checked="configForm.shadowModeFlag" checked-children="开启" un-checked-children="关闭" /></a-form-item>
          <a-form-item><template #label><TermLabel label="连续确认K线" :help="termHelp.confirmBars" /></template><a-input-number v-model:value="configForm.confirmBars" :min="1" :max="6" /></a-form-item>
          <a-form-item><template #label><TermLabel label="状态冷却（分钟）" :help="termHelp.cooldownMinutes" /></template><a-input-number v-model:value="configForm.cooldownMinutes" :min="0" :max="120" /></a-form-item>
          <a-form-item><template #label><TermLabel label="行情新鲜度（秒）" :help="termHelp.freshnessSeconds" /></template><a-input-number v-model:value="configForm.freshnessSeconds" :min="30" :max="900" /></a-form-item>
          <a-form-item><template #label><TermLabel label="最大VWAP偏离（%）" :help="termHelp.maxVwapDeviationPct" /></template><a-input-number v-model:value="configForm.maxVwapDeviationPct" :min="0.5" :max="10" :step="0.1" /></a-form-item>
        </div>
        <h4>因子权重 <small :class="{ invalid: weightTotal !== 100 }">合计 {{ weightTotal }}%</small></h4>
        <div class="weight-grid">
          <a-form-item v-for="item in weightFields" :key="item.key"><template #label><TermLabel :label="item.label" :help="item.help" /></template><a-input-number v-model:value="configForm[item.key]" :min="0" :max="100" /></a-form-item>
        </div>
        <h4>状态阈值</h4>
        <div class="threshold-grid">
          <a-form-item><template #label><TermLabel label="退出" :help="termHelp.sellScore" /></template><a-input-number v-model:value="configForm.sellScore" :min="1" :max="100" /></a-form-item>
          <a-form-item><template #label><TermLabel label="减仓" :help="termHelp.reduceScore" /></template><a-input-number v-model:value="configForm.reduceScore" :min="1" :max="100" /></a-form-item>
          <a-form-item><template #label><TermLabel label="试仓" :help="termHelp.buyScore" /></template><a-input-number v-model:value="configForm.buyScore" :min="1" :max="100" /></a-form-item>
          <a-form-item><template #label><TermLabel label="加仓" :help="termHelp.addScore" /></template><a-input-number v-model:value="configForm.addScore" :min="1" :max="100" /></a-form-item>
        </div>
      </a-form>
      <a-divider>历史版本</a-divider>
      <a-table size="small" row-key="configId" :loading="configLoading" :pagination="false" :data-source="versions" :columns="columns">
        <template #bodyCell="{ column, record }"><template v-if="column.dataIndex === 'activeFlag'"><a-tag :color="record.activeFlag ? 'green' : 'default'">{{ record.activeFlag ? '当前启用' : '历史' }}</a-tag></template><template v-else-if="column.dataIndex === 'shadowModeFlag'">{{ record.shadowModeFlag ? '影子' : '正式展示' }}</template></template>
      </a-table>
    </a-modal>

    <a-modal v-model:open="replayVisible" title="单日分钟顺序回放" :confirm-loading="replayLoading" ok-text="开始回放" @ok="runReplay">
      <a-alert type="info" show-icon message="只读取当前时点之前的已完成5分钟K；首次买入信号以下一根K线开盘价观察，不模拟A股当日卖出。" />
      <a-form class="replay-form" layout="vertical"><a-form-item label="回放交易日"><a-date-picker v-model:value="replayDate" :disabled-date="disableFuture" /></a-form-item></a-form>
      <div v-if="replayResult" class="replay-result">
        <div><span>有效K线</span><strong>{{ replayResult.barCount }}</strong></div><div><span>买入信号</span><strong>{{ replayResult.buySignalCount }}</strong></div>
        <div><span>减仓信号</span><strong>{{ replayResult.reduceSignalCount }}</strong></div><div><span>退出信号</span><strong>{{ replayResult.exitSignalCount }}</strong></div>
        <div><span>首次观察价</span><strong>{{ formatPrice(replayResult.firstBuyPrice) }}</strong></div><div><span>至收盘收益</span><strong>{{ signedPct(replayResult.closeReturnPct) }}</strong></div>
        <p>{{ replayResult.message }}</p>
      </div>
    </a-modal>
  </div>
</template>

<script setup>
import { computed, defineComponent, h, reactive, ref } from 'vue';
import dayjs from 'dayjs';
import { message, Tooltip } from 'ant-design-vue';
import { HistoryOutlined, QuestionCircleOutlined, SettingOutlined } from '@ant-design/icons-vue';
import { quantDecisionApi } from '/@/api/business/quant/quant-decision-api';

const props = defineProps({ securityId: { type: [Number, String], default: undefined } });
const configVisible = ref(false); const configLoading = ref(false); const configSaving = ref(false); const versions = ref([]);
const replayVisible = ref(false); const replayLoading = ref(false); const replayDate = ref(dayjs().subtract(1, 'day')); const replayResult = ref(null);
const configForm = reactive({ versionName: '', shadowModeFlag: true, mainPeriod: '5', confirmBars: 2, cooldownMinutes: 15, freshnessSeconds: 120, vwapWeight: 20, trendWeight: 15, momentumWeight: 15, volumeWeight: 15, openingRangeWeight: 10, relativeStrengthWeight: 10, riskWeight: 15, buyScore: 72, addScore: 78, reduceScore: 48, sellScore: 35, maxVwapDeviationPct: 2.5 });
const termHelp = {
  versionName: '本次参数快照的名称。保存后会生成新版本，旧版本继续保留用于历史决策和回放追溯。',
  shadowModeFlag: '开启后仍计算并记录信号，但不允许作为操作参考。建议新参数先用影子模式观察。',
  confirmBars: '价格连续位于VWAP上方的已完成5分钟K数量。数值越大，信号越稳健但越滞后；通常使用2至3根。',
  cooldownMinutes: '相同试仓或加仓信号再次成为操作参考前的等待时间，用于防止重复追单；退出和止损风险不会因此被隐藏。',
  freshnessSeconds: '允许行情抓取和传输延迟的宽限时间。系统还会叠加当前K线周期判断；过小易误报过期，过大可能使用旧行情。',
  maxVwapDeviationPct: '当前价高于VWAP的最大允许幅度。超过后即使趋势成立也提示等待回踩，同时影响价格位置风险评分；越小越保守。',
  sellScore: '已有持仓且盘中评分小于等于该值时触发退出。调高会更早退出，调低会更能容忍波动。',
  reduceScore: '已有持仓且评分小于等于该值，或短周期趋势转弱时提示减仓。必须高于退出阈值。',
  buyScore: '未持仓、日线允许买入且分钟趋势确认后，评分达到该值才提示试仓。调高会减少买入信号。',
  addScore: '已有持仓、日线允许加仓且分钟趋势确认后，评分达到该值才提示加仓。通常不低于试仓阈值。',
};
const weightFields = [
  { key: 'vwapWeight', label: 'VWAP', help: '分时成交量加权均价。比较当前价与全天VWAP及VWAP方向；9:45前默认暂不参与评分。' },
  { key: 'trendWeight', label: '短周期趋势', help: '比较EMA5、EMA10及当前价位置，识别分钟级多头排列、整理或转弱。' },
  { key: 'momentumWeight', label: '分钟动量', help: '根据最近3根和6根已完成分钟K的涨跌幅衡量短线加速或衰减。' },
  { key: 'volumeWeight', label: '分钟量价', help: '比较最新一分钟成交量与前5根均量，并结合价格动量判断放量上涨是否成立。' },
  { key: 'openingRangeWeight', label: '开盘区间', help: '使用开盘后前3根已完成分钟K的高低区间，判断当前价处于区间下部、上部或已经突破。' },
  { key: 'relativeStrengthWeight', label: '相对强弱', help: '计划比较个股、行业基准和大盘分钟涨幅。当前基准分钟数据尚未接入，因此暂不参与评分，也不会按零分处罚。' },
  { key: 'riskWeight', label: '价格位置风险', help: '依据当前价偏离VWAP的幅度及短线涨跌速度评估追高、超跌和波动风险。' },
];
const TermLabel = defineComponent({
  props: { label: { type: String, required: true }, help: { type: String, required: true } },
  setup(props) {
    return () => h('span', { class: 'term-label' }, [
      props.label,
      h(Tooltip, { title: props.help, overlayStyle: { maxWidth: '360px' } }, { default: () => h(QuestionCircleOutlined, { class: 'term-help-icon' }) }),
    ]);
  },
});
const columns = [{ title: '版本', dataIndex: 'versionNo', width: 70 }, { title: '名称', dataIndex: 'versionName' }, { title: '状态', dataIndex: 'activeFlag', width: 95 }, { title: '模式', dataIndex: 'shadowModeFlag', width: 90 }];
const weightTotal = computed(() => weightFields.reduce((sum, item) => sum + Number(configForm[item.key] || 0), 0));

async function openConfig() {
  configVisible.value = true; configLoading.value = true;
  try {
    const [active, history] = await Promise.all([quantDecisionApi.getIntradayConfig(), quantDecisionApi.listIntradayConfigs()]);
    versions.value = history.data || [];
    const current = active.data || {};
    Object.keys(configForm).forEach((key) => { if (current[key] !== undefined && current[key] !== null) configForm[key] = current[key]; });
    configForm.versionName = `${current.versionName || '盘中策略'}-调整版`;
  } finally { configLoading.value = false; }
}
async function saveConfig() {
  if (!configForm.versionName?.trim()) return message.warning('请输入版本名称');
  if (weightTotal.value !== 100) return message.warning('盘中因子权重合计必须为100%');
  if (!(configForm.sellScore < configForm.reduceScore && configForm.reduceScore < configForm.buyScore && configForm.buyScore <= configForm.addScore)) return message.warning('阈值必须满足：退出 < 减仓 < 试仓 <= 加仓');
  configSaving.value = true;
  try { await quantDecisionApi.saveIntradayConfig({ ...configForm, versionName: configForm.versionName.trim() }); message.success('新版本已创建并启用'); configVisible.value = false; }
  finally { configSaving.value = false; }
}
function openReplay() { replayResult.value = null; replayVisible.value = true; }
async function runReplay() {
  if (!props.securityId || !replayDate.value) return message.warning('请选择回放日期');
  replayLoading.value = true;
  try { replayResult.value = (await quantDecisionApi.runIntradayReplay({ securityId: Number(props.securityId), tradeDate: replayDate.value.format('YYYY-MM-DD') })).data; }
  finally { replayLoading.value = false; }
}
function disableFuture(current) { return current && current.isAfter(dayjs(), 'day'); }
function formatPrice(value) { return value === undefined || value === null ? '--' : Number(value).toFixed(3); }
function signedPct(value) { return value === undefined || value === null ? '--' : `${Number(value) > 0 ? '+' : ''}${Number(value).toFixed(2)}%`; }
</script>

<style scoped>
.intraday-tools { margin: -8px 0 14px; display: flex; justify-content: flex-end; }
.config-form { margin-top: 16px; }.form-grid,.weight-grid,.threshold-grid { display: grid; grid-template-columns: repeat(3,minmax(0,1fr)); gap: 0 14px; }.weight-grid,.threshold-grid { grid-template-columns: repeat(4,minmax(0,1fr)); }.config-form h4 { margin: 4px 0 8px; }.config-form h4 small { margin-left: 8px; color: #07885a; font-weight: 400; }.config-form h4 small.invalid { color: #b42330; }.config-form :deep(.ant-input-number) { width: 100%; }.config-form :deep(.term-label) { display: inline-flex; align-items: center; gap: 5px; }.config-form :deep(.term-help-icon) { color: #8b929b; cursor: help; font-size: 13px; }
.replay-form { margin-top: 16px; }.replay-result { padding: 12px 0; display: grid; grid-template-columns: repeat(3,minmax(0,1fr)); gap: 10px; }.replay-result > div { padding: 10px; background: #f7f8fa; display: flex; flex-direction: column; }.replay-result span { color: #7a8089; font-size: 12px; }.replay-result strong { margin-top: 3px; }.replay-result p { grid-column: 1/-1; color: #7a8089; }
</style>
