<template>
  <div class="candidate-pool">
    <div class="candidate-toolbar">
      <a-segmented v-model:value="form.securityType" :options="typeOptions" />
      <a-tooltip title="默认50用于先确认本地数据是否完整；正式筛选可调到70或75以上。"><a-input-number v-model:value="form.minScore" :min="50" :max="95" addon-before="最低评分" /></a-tooltip>
      <a-tooltip title="20日日均成交额下限，设为0可先排查是否有日K数据。"><a-input-number v-model:value="minAverageAmountWan" :min="0" :step="1000" addon-before="日均成交额" addon-after="万" /></a-tooltip>
      <a-input-number v-model:value="form.limit" :min="5" :max="100" addon-before="显示" addon-after="只" />
      <a-button type="primary" :loading="loading" @click="scan"><ScanOutlined />扫描候选</a-button>
    </div>

    <a-alert type="info" show-icon :message="pool.dataNote || '候选池使用本地前复权日K扫描，不请求全市场实时行情。'" />
    <div v-if="pool.generatedTime" class="candidate-summary">
      <span>行情日期 <strong>{{ pool.quoteDate || '--' }}</strong></span>
      <span>本地 <strong>{{ pool.localDataSecurityCount || 0 }}</strong> 只</span>
      <span>扫描 <strong>{{ pool.scannedCount }}</strong> 只</span>
      <span>达标 <strong>{{ pool.qualifiedCount }}</strong> 只</span>
      <span>最高分 <strong>{{ pool.highestScore ?? '--' }}</strong></span>
      <span>资金共振 <strong>{{ pool.fundFlowAvailable ? '已启用' : '暂不可用' }}</strong></span>
      <span>{{ pool.scanScope }}</span>
    </div>

    <div v-if="pool.generatedTime" class="candidate-diagnostics">
      <a-tag>日K不足 {{ pool.insufficientHistoryCount || 0 }}</a-tag>
      <a-tag>日期不一致 {{ pool.staleQuoteCount || 0 }}</a-tag>
      <a-tag>ST/退市 {{ pool.excludedNameCount || 0 }}</a-tag>
      <a-tag>成交额过滤 {{ pool.lowLiquidityCount || 0 }}</a-tag>
      <a-tag>指标不足 {{ pool.insufficientMetricCount || 0 }}</a-tag>
      <a-tag>评分不足 {{ pool.belowScoreCount || 0 }}</a-tag>
    </div>
    <a-alert v-if="pool.generatedTime && diagnosticMessage" class="diagnostic-alert" type="warning" show-icon :message="diagnosticMessage" />

    <a-table class="candidate-table" row-key="securityId" :loading="loading" :columns="columns" :data-source="pool.candidates" :scroll="{ x: 1700 }" :pagination="{ pageSize: 20 }">
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'security'">
          <div class="security-cell"><strong>{{ record.securityName }}</strong><span>{{ record.symbol }}</span></div>
        </template>
        <template v-else-if="column.dataIndex === 'candidateLevel'"><a-tag :color="levelColor(record.candidateLevel)">{{ record.candidateLevel }}</a-tag></template>
        <template v-else-if="column.dataIndex === 'totalScore'"><strong class="score-value">{{ record.totalScore }}</strong></template>
        <template v-else-if="column.dataIndex === 'closePrice'">{{ formatPrice(record.closePrice) }}</template>
        <template v-else-if="['changePct', 'return20Pct'].includes(column.dataIndex)"><span :class="priceClass(record[column.dataIndex])">{{ signedPct(record[column.dataIndex]) }}</span></template>
        <template v-else-if="column.dataIndex === 'factorScores'"><span class="factor-text">趋{{ record.trendScore }} · 动{{ record.momentumScore }} · 量{{ record.volumeScore }} · 风{{ record.riskScore }} · 财{{ record.fundamentalScore ?? 0 }}</span></template>
        <template v-else-if="column.dataIndex === 'entryRange'">{{ formatPrice(record.entryLow) }} - {{ formatPrice(record.entryHigh) }}</template>
        <template v-else-if="column.dataIndex === 'stopLoss'"><span class="price-down">{{ formatPrice(record.stopLoss) }}</span></template>
        <template v-else-if="column.dataIndex === 'targetPrice'"><span class="price-up">{{ formatPrice(record.targetPrice) }}</span></template>
        <template v-else-if="column.dataIndex === 'averageAmount20'">{{ formatAmount(record.averageAmount20) }}</template>
        <template v-else-if="column.dataIndex === 'capitalFlowStatus'">
          <a-tooltip :title="record.strongFlowSector ? `${record.strongFlowSector} 主力净流入 ${formatAmount(record.sectorMainNetInflow)}` : '未进入当前强势资金板块前列'">
            <a-tag :color="record.strongFlowSector ? 'red' : 'default'">{{ record.strongFlowSector || '未共振' }}</a-tag>
          </a-tooltip>
        </template>
        <template v-else-if="column.dataIndex === 'riskLevel'"><a-tag :color="riskColor(record.riskLevel)">{{ record.riskLevel }}</a-tag></template>
        <template v-else-if="column.dataIndex === 'action'"><a-button type="link" size="small" @click="$emit('analyze', record)"><LineChartOutlined />详细分析</a-button></template>
      </template>
      <template #emptyText><a-empty :description="emptyDescription" /></template>
    </a-table>
  </div>
</template>

<script setup>
  import { computed, reactive, ref } from 'vue';
  import { LineChartOutlined, ScanOutlined } from '@ant-design/icons-vue';
  import { quantCandidateApi } from '/@/api/business/quant/quant-candidate-api';
  import { smartSentry } from '/@/lib/smart-sentry';

  defineEmits(['analyze']);
  const loading = ref(false);
  const minAverageAmountWan = ref(0);
  const form = reactive({ securityType: 'STOCK', minScore: 50, limit: 20 });
  const pool = reactive({ quoteDate: '', generatedTime: '', localDataSecurityCount: 0, scannedCount: 0, qualifiedCount: 0, insufficientHistoryCount: 0, staleQuoteCount: 0, excludedNameCount: 0, lowLiquidityCount: 0, insufficientMetricCount: 0, belowScoreCount: 0, highestScore: undefined, fundFlowAvailable: false, scanScope: '', dataNote: '', diagnostics: [], candidates: [] });
  const typeOptions = [{ label: 'A股', value: 'STOCK' }, { label: 'ETF', value: 'ETF' }, { label: '全部', value: 'ALL' }];
  const columns = [
    { title: '#', dataIndex: 'rank', width: 52, fixed: 'left' }, { title: '标的', dataIndex: 'security', width: 170, fixed: 'left' },
    { title: '候选结论', dataIndex: 'candidateLevel', width: 105 }, { title: '评分', dataIndex: 'totalScore', width: 70, align: 'center' },
    { title: '收盘价', dataIndex: 'closePrice', width: 90, align: 'right' }, { title: '当日', dataIndex: 'changePct', width: 85, align: 'right' },
    { title: '近20日', dataIndex: 'return20Pct', width: 90, align: 'right' }, { title: '核心因子', dataIndex: 'factorScores', width: 180 },
    { title: '参考买入区间', dataIndex: 'entryRange', width: 150, align: 'right' }, { title: '止损', dataIndex: 'stopLoss', width: 90, align: 'right' },
    { title: '目标', dataIndex: 'targetPrice', width: 90, align: 'right' }, { title: '20日日均额', dataIndex: 'averageAmount20', width: 115, align: 'right' },
    { title: '资金板块共振', dataIndex: 'capitalFlowStatus', width: 140 }, { title: '波动风险', dataIndex: 'riskLevel', width: 90 },
    { title: '操作', dataIndex: 'action', width: 110, fixed: 'right' },
  ];
  const diagnosticMessage = computed(() => (pool.diagnostics || []).join('；'));
  const emptyDescription = computed(() => {
    if (!pool.generatedTime) return '调整条件后扫描本地日K候选池';
    return pool.diagnostics?.[0] || '当前条件没有候选';
  });

  async function scan() {
    loading.value = true;
    try { Object.assign(pool, (await quantCandidateApi.scan({ ...form, minAverageAmount: Number(minAverageAmountWan.value || 0) * 10000 })).data || {}); }
    catch (error) { smartSentry.captureError(error); }
    finally { loading.value = false; }
  }
  function formatPrice(value) { return value == null ? '--' : Number(value).toFixed(Number(value) < 10 ? 3 : 2); }
  function signedPct(value) { return value == null ? '--' : `${Number(value) > 0 ? '+' : ''}${Number(value).toFixed(2)}%`; }
  function formatAmount(value) { if (value == null) return '--'; const n = Math.abs(Number(value)); return n >= 1e8 ? `${(Number(value) / 1e8).toFixed(2)}亿` : `${(Number(value) / 1e4).toFixed(2)}万`; }
  function priceClass(value) { return Number(value) > 0 ? 'price-up' : Number(value) < 0 ? 'price-down' : ''; }
  function levelColor(level) { return level === '重点关注' ? 'red' : level === '参考买入' ? 'volcano' : 'orange'; }
  function riskColor(level) { return level === '较低' ? 'green' : level === '较高' ? 'red' : 'orange'; }
</script>

<style scoped lang="less">
  .candidate-pool { min-width: 0; }
  .candidate-toolbar { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 12px; }
  .candidate-summary { display: flex; align-items: center; gap: 22px; flex-wrap: wrap; min-height: 46px; margin: 10px 0; padding: 8px 14px; border: 1px solid #e7ebef; border-radius: 6px; color: #707780; font-size: 12px; }
  .candidate-summary strong { color: #1f2329; font-size: 15px; }
  .candidate-diagnostics { display: flex; flex-wrap: wrap; gap: 8px; margin: 10px 0 0; }
  .diagnostic-alert { margin-top: 10px; }
  .candidate-table { margin-top: 10px; }
  .security-cell { display: flex; flex-direction: column; }
  .security-cell span { color: #7a8089; font-size: 12px; }
  .score-value { color: #1677ff; font-size: 18px; }
  .factor-text { color: #505761; white-space: nowrap; }
  .price-up { color: #cf1322; font-weight: 600; }
  .price-down { color: #07885a; font-weight: 600; }
</style>
