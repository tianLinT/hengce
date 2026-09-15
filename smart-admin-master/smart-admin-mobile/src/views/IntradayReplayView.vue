<template>
  <div class="page-stack replay-page">
    <div class="page-intro"><h1>分钟回放</h1><p>按历史分钟K复现盘中信号，比较扣费后收益和路径风险</p></div>
    <a-alert type="info" show-icon message="回放仅用于研究验证，不生成真实订单；历史数据不足时不会强行给出结果。" />

    <PageSection title="新建回放" description="先选标的和策略版本，再选择单日或批量验证">
      <div class="replay-form">
        <a-segmented v-model:value="mode" block :options="modeOptions" />
        <button class="target-picker" @click="picker.open()">
          <SearchOutlined />
          <span v-if="selected"><strong>{{ selected.securityName }}</strong><small>{{ selected.symbol }}</small></span>
          <span v-else>选择股票或 ETF</span>
          <RightOutlined />
        </button>
        <a-select v-model:value="configId" allow-clear placeholder="当前启用策略" :options="configOptions" />
        <a-date-picker v-if="mode === 'single'" v-model:value="tradeDate" :disabled-date="disableFuture" placeholder="选择回放日期" />
        <template v-else>
          <a-range-picker v-model:value="dateRange" :disabled-date="disableFuture" />
          <div class="run-limit"><span>最多执行</span><a-input-number v-model:value="maxRuns" :min="1" :max="80" /><span>次</span></div>
        </template>
        <a-button type="primary" size="large" block :loading="running" @click="runReplay">开始回放</a-button>
      </div>
    </PageSection>

    <PageSection v-if="result" title="本次结果" :description="result.message || '回放完成'">
      <MetricGrid :items="resultMetrics" />
      <div v-if="batchFailures.length" class="failure-list">
        <strong>未完成 {{ batchFailures.length }} 项</strong>
        <span v-for="item in batchFailures.slice(0, 5)" :key="item">{{ item }}</span>
      </div>
    </PageSection>

    <PageSection title="策略统计" :description="stats.message || '暂无统计说明'">
      <template #action><a-button type="text" size="small" :loading="loading" @click="loadDashboard">刷新</a-button></template>
      <div v-if="stats.configStats?.length" class="stat-list">
        <article v-for="item in stats.configStats" :key="item.configId || item.versionName">
          <header><strong>{{ item.versionName || `策略 V${item.versionNo || '-'}` }}</strong><a-tag :color="item.activeFlag ? 'green' : 'default'">{{ item.sampleCount || 0 }} 个样本</a-tag></header>
          <div class="stat-grid">
            <div><span>扣费均值</span><b :class="tone(item.avgNetReturnPct)">{{ signedPct(item.avgNetReturnPct) }}</b></div>
            <div><span>胜率</span><b>{{ pct(item.winRatePct) }}</b></div>
            <div><span>跨日复利</span><b :class="tone(item.crossDayCompoundedNetReturnPct)">{{ signedPct(item.crossDayCompoundedNetReturnPct) }}</b></div>
            <div><span>最大回撤</span><b class="risk">{{ pct(item.crossDayMaxDrawdownPct) }}</b></div>
          </div>
        </article>
      </div>
      <StateBlock v-else compact title="暂无分钟回放统计" description="完成一组单日或批量回放后，这里会按策略版本汇总。" />
    </PageSection>

    <PageSection title="最近回放" :description="`显示当前用户最近 ${historyLimit} 条记录`">
      <div v-if="history.length" class="history-list">
        <article v-for="item in history" :key="item.runId" class="history-item" @click="openDetail(item.runId)">
          <header><div><strong>{{ item.securityName || `标的 #${item.securityId}` }}</strong><span>{{ item.symbol || '--' }} · {{ item.tradeDate }}</span></div><a-tag :color="item.runStatus === 'SUCCESS' ? 'green' : 'orange'">{{ item.runStatus === 'SUCCESS' ? '完成' : '未完成' }}</a-tag></header>
          <div class="history-values"><span>扣费后 <b :class="tone(item.netReturnPct)">{{ signedPct(item.netReturnPct) }}</b></span><span>回撤 <b class="risk">{{ pct(item.maePct) }}</b></span><span>信号 {{ item.buySignalCount || 0 }}/{{ item.reduceSignalCount || 0 }}/{{ item.exitSignalCount || 0 }}</span></div>
        </article>
      </div>
      <StateBlock v-else compact title="暂无回放记录" />
    </PageSection>
  </div>
  <SecurityPicker ref="picker" @choose="selected = $event" />
  <a-drawer v-model:open="detailVisible" placement="bottom" height="82vh" title="回放逐次明细">
    <a-spin :spinning="detailLoading">
      <template v-if="detail">
        <p class="detail-note">{{ detail.message }}</p>
        <a-alert v-if="detail.truncated" type="warning" show-icon :message="`明细已截断：共 ${detail.totalDecisionCount || 0} 条，当前显示 ${detail.decisions?.length || 0} 条`" />
        <div class="detail-summary">
          <span>通过 <b class="positive">{{ detail.confirmedCount || 0 }}</b></span>
          <span>未通过 <b class="negative">{{ detail.rejectedCount || 0 }}</b></span>
          <span>数据不足 <b>{{ (detail.insufficientCount || 0) + (detail.unavailableCount || 0) }}</b></span>
        </div>
        <div class="decision-list">
          <article v-for="item in detail.decisions" :key="item.replayDecisionId || item.traceId">
            <header><strong>{{ item.action || 'WAIT' }}</strong><span>{{ formatTime(item.signalTime) }}</span></header>
            <div class="decision-values"><span>信号价 {{ item.signalPrice || '--' }}</span><span>成交价 {{ item.fillPrice || '--' }}</span><span>{{ item.tradability || '--' }}</span></div>
            <div class="decision-confirm" :class="confirmTone(item.secondaryConfirmationStatus)">{{ item.secondaryConfirmationStatus || 'NOT_APPLICABLE' }} · {{ item.secondaryConfirmationNote || '' }}</div>
          </article>
        </div>
        <a-button v-if="detail.hasMore" block :loading="detailMoreLoading" @click="loadMoreDetail">加载后续明细</a-button>
      </template>
      <StateBlock v-else compact title="暂无明细" />
    </a-spin>
  </a-drawer>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue';
import dayjs from 'dayjs';
import { message } from 'ant-design-vue';
import { RightOutlined, SearchOutlined } from '@ant-design/icons-vue';
import MetricGrid from '@/components/MetricGrid.vue';
import PageSection from '@/components/PageSection.vue';
import SecurityPicker from '@/components/SecurityPicker.vue';
import StateBlock from '@/components/StateBlock.vue';
import { quantApi } from '@/api';

const modeOptions = [{ label: '单日回放', value: 'single' }, { label: '批量验证', value: 'batch' }];
const mode = ref('single');
const picker = ref();
const selected = ref();
const tradeDate = ref();
const dateRange = ref([]);
const configId = ref();
const configs = ref([]);
const maxRuns = ref(20);
const running = ref(false);
const loading = ref(false);
const result = ref();
const resultMode = ref('single');
const history = ref([]);
const historyLimit = 20;
const detailVisible = ref(false);
const detailLoading = ref(false);
const detailMoreLoading = ref(false);
const detail = ref();
const stats = reactive({ configStats: [], marketStats: [] });
const configOptions = computed(() => configs.value.map(item => ({
  value: item.configId,
  label: `V${item.versionNo || '-'} ${item.versionName || ''}${item.activeFlag ? '（当前）' : ''}`,
})));
const batchFailures = computed(() => result.value?.failureMessages || []);
const resultMetrics = computed(() => {
  if (!result.value) return [];
  if (resultMode.value === 'batch') return [
    { label: '完成', value: `${result.value.successCount || 0}次` },
    { label: '失败', value: `${result.value.failedCount || 0}次` },
    { label: '受限跳过', value: `${result.value.skippedCount || 0}次` },
    { label: '请求组合', value: `${result.value.requestedCount || 0}次` },
  ];
  return [
    { label: '扣费后收益', value: signedPct(result.value.netReturnPct), tone: result.value.netReturnPct >= 0 ? 'rise' : 'fall' },
    { label: '毛收益', value: signedPct(result.value.grossReturnPct) },
    { label: '最大不利波动', value: pct(result.value.maePct), tone: 'risk' },
    { label: '最大有利波动', value: pct(result.value.mfePct) },
    { label: '费用', value: pct(result.value.feeCostPct) },
    { label: '滑点', value: pct(result.value.slippageCostPct) },
    { label: '买入类信号', value: `${result.value.buySignalCount || 0}次` },
    { label: '分钟K', value: `${result.value.barCount || 0}根` },
    { label: '1分钟通过', value: `${result.value.secondaryConfirmationCount || 0}次` },
    { label: '1分钟未通过', value: `${result.value.secondaryConfirmationRejectedCount || 0}次` },
    { label: '1分钟数据不足', value: `${result.value.secondaryConfirmationUnavailableCount || 0}次` },
  ];
});

async function loadDashboard() {
  loading.value = true;
  try {
    const [configResult, statsResult, historyResult] = await Promise.all([
      quantApi.intradayConfigs(), quantApi.intradayReplayStats(200), quantApi.intradayReplayHistory(historyLimit),
    ]);
    configs.value = configResult.data || [];
    Object.assign(stats, statsResult.data || { configStats: [], marketStats: [] });
    history.value = historyResult.data || [];
  } finally { loading.value = false; }
}
async function runReplay() {
  if (!selected.value?.securityId) return message.warning('请先选择标的');
  if (mode.value === 'single' && !tradeDate.value) return message.warning('请选择回放日期');
  if (mode.value === 'batch' && dateRange.value?.length !== 2) return message.warning('请选择批量回放日期区间');
  running.value = true;
  try {
    const form = mode.value === 'single'
      ? { securityId: selected.value.securityId, tradeDate: tradeDate.value.format('YYYY-MM-DD'), configId: configId.value }
      : { securityIds: [selected.value.securityId], startDate: dateRange.value[0].format('YYYY-MM-DD'), endDate: dateRange.value[1].format('YYYY-MM-DD'), configId: configId.value, maxRuns: maxRuns.value };
    const runningMode = mode.value;
    result.value = (await (runningMode === 'single' ? quantApi.intradayReplay(form) : quantApi.intradayReplayBatch(form))).data;
    resultMode.value = runningMode;
    message.success('分钟回放已完成');
    await loadDashboard();
  } finally { running.value = false; }
}
async function openDetail(runId) {
  detailVisible.value = true;
  detailLoading.value = true;
  detail.value = undefined;
  try { detail.value = (await quantApi.intradayReplayDetail(runId)).data; }
  finally { detailLoading.value = false; }
}
async function loadMoreDetail() {
  if (!detail.value?.hasMore || detailMoreLoading.value) return;
  detailMoreLoading.value = true;
  try {
    const offset = Number(detail.value.nextOffset ?? (Number(detail.value.offset || 0) + Number(detail.value.returnedDecisionCount || detail.value.decisions?.length || 0)));
    const page = (await quantApi.intradayReplayDetail(detail.value.summary?.runId, offset, detail.value.limit || 2000)).data;
    if (page) {
      detail.value = {
        ...page,
        confirmedCount: Number(detail.value.confirmedCount || 0) + Number(page.confirmedCount || 0),
        rejectedCount: Number(detail.value.rejectedCount || 0) + Number(page.rejectedCount || 0),
        insufficientCount: Number(detail.value.insufficientCount || 0) + Number(page.insufficientCount || 0),
        unavailableCount: Number(detail.value.unavailableCount || 0) + Number(page.unavailableCount || 0),
        decisions: [...(detail.value.decisions || []), ...(page.decisions || [])],
      };
    }
  } finally { detailMoreLoading.value = false; }
}
function disableFuture(current) { return current && current.isAfter(dayjs(), 'day'); }
function formatTime(value) { return value ? dayjs(value).format('MM-DD HH:mm') : '--'; }
function confirmTone(value) { return value === 'CONFIRMED' ? 'positive' : value === 'REJECTED' ? 'negative' : ''; }
function pct(value) { const number = Number(value); return Number.isFinite(number) ? `${number.toFixed(2)}%` : '--'; }
function signedPct(value) { const number = Number(value); return Number.isFinite(number) ? `${number > 0 ? '+' : ''}${number.toFixed(2)}%` : '--'; }
function tone(value) { const number = Number(value); return Number.isFinite(number) ? (number > 0 ? 'positive' : number < 0 ? 'negative' : '') : ''; }
onMounted(loadDashboard);
</script>

<style scoped>
.replay-form{padding:14px;display:flex;flex-direction:column;gap:12px}.replay-form :deep(.ant-picker),.replay-form :deep(.ant-select){width:100%}.target-picker{width:100%;min-height:58px;padding:9px 12px;border:1px solid #dfe3e7;border-radius:8px;background:#fff;color:#69727c;display:grid;grid-template-columns:22px minmax(0,1fr) 16px;align-items:center;gap:8px;text-align:left}.target-picker>span{min-width:0;display:flex;flex-direction:column}.target-picker strong,.target-picker small{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.target-picker small{margin-top:2px;color:#9198a1}.run-limit{min-height:40px;display:flex;align-items:center;justify-content:flex-end;gap:8px;color:#69727c;font-size:12px}.run-limit :deep(.ant-input-number){width:88px}.failure-list{padding:12px 14px;border-top:1px solid #edf0f2;background:#fff8f0;display:flex;flex-direction:column;gap:5px}.failure-list span{color:#8c5a18;font-size:11px;line-height:1.45}.stat-list,.history-list{display:flex;flex-direction:column}.stat-list article,.history-list article{padding:13px 14px;border-bottom:1px solid #edf0f2}.stat-list article:last-child,.history-list article:last-child{border-bottom:0}.stat-list header,.history-list header{display:flex;align-items:flex-start;justify-content:space-between;gap:10px}.stat-grid{margin-top:11px;display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:8px}.stat-grid>div{min-height:52px;padding:8px 10px;border-radius:6px;background:#f7f8fa;display:flex;flex-direction:column}.stat-grid span,.history-list header span,.history-values{color:#7d8690;font-size:10px}.stat-grid b{margin-top:3px;font-size:14px}.history-list header>div{min-width:0;display:flex;flex-direction:column}.history-list header span{margin-top:3px}.history-values{margin-top:10px;display:flex;flex-wrap:wrap;gap:7px 14px}.history-values b{margin-left:3px;font-size:12px}.positive{color:#c51f32!important}.negative{color:#16845b!important}.risk{color:#b76a00!important}
.history-item{cursor:pointer}.detail-note{color:#7d8690;font-size:12px;line-height:1.5}.detail-summary{display:flex;gap:16px;padding:10px 0;border-bottom:1px solid #edf0f2;color:#7d8690;font-size:12px}.decision-list{display:flex;flex-direction:column}.decision-list article{padding:12px 0;border-bottom:1px solid #edf0f2}.decision-list header{display:flex;justify-content:space-between;gap:10px}.decision-list header span,.decision-values{color:#7d8690;font-size:11px}.decision-values{display:flex;flex-wrap:wrap;gap:8px 14px;margin-top:6px}.decision-confirm{margin-top:6px;font-size:11px;color:#8c5a18;line-height:1.4}.decision-confirm.positive{color:#c51f32}.decision-confirm.negative{color:#16845b}
</style>
