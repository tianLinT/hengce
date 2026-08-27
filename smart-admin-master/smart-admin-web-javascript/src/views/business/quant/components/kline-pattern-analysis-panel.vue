<template>
  <section class="pattern-analysis-panel">
    <div class="pattern-identity">
      <div class="pattern-title-line">
        <RadarChartOutlined />
        <strong>{{ analysis?.patternName || '形态研判' }}</strong>
        <a-tag :color="directionMeta.color">{{ directionMeta.label }}</a-tag>
        <a-tag :color="phaseMeta.color">{{ phaseMeta.label }}</a-tag>
      </div>
      <p :title="analysis?.summary || '正在分析历史K线结构…'">{{ analysis?.summary || '正在分析历史K线结构…' }}</p>
      <div class="validation-meta">
        <span>前置趋势 {{ preTrendMeta }}</span>
        <span>环境 {{ marketRegimeMeta }}</span>
        <span>大周期 {{ higherPeriodMeta }}</span>
        <span>因子 {{ factorAlignmentMeta }}</span>
        <span v-if="marketRiskMeta">{{ marketRiskMeta }}</span>
        <span>参数 {{ analysis?.configVersion || '--' }}</span>
      </div>
    </div>

    <div class="confidence-block">
      <span>形态强度</span>
      <strong>{{ analysis?.confidence ?? 0 }}</strong>
      <a-progress :percent="analysis?.confidence || 0" :show-info="false" size="small" :stroke-color="confidenceColor" />
      <small>不是预测胜率</small>
    </div>

    <div class="pattern-metrics">
      <div><span>基础确认</span><strong>{{ formatPrice(analysis?.confirmationPrice) }}</strong></div>
      <div><span>有效突破</span><strong>{{ formatPrice(analysis?.breakoutBoundaryPrice) }}</strong></div>
      <div><span>软失效</span><strong class="watch-price">{{ formatPrice(analysis?.softInvalidationPrice) }}</strong></div>
      <div><span>硬失效</span><strong class="risk-price">{{ formatPrice(analysis?.hardInvalidationPrice || analysis?.invalidationPrice) }}</strong></div>
      <div>
        <span>第一目标</span>
        <a-tooltip :title="analysis?.targetAdjustmentReason || '按理论目标区间近端计算'">
          <strong>{{ formatPrice(analysis?.firstTargetPrice) }}</strong>
        </a-tooltip>
      </div>
      <div><span>理论目标</span><strong>{{ targetRange }}</strong></div>
      <div><span>盈亏比</span><strong>{{ analysis?.riskRewardRatio == null ? '--' : `${Number(analysis.riskRewardRatio).toFixed(2)}:1` }}</strong></div>
      <div><span>因子评分</span><strong>{{ factorScoreMeta }}</strong></div>
    </div>

    <div class="scenario-switches">
      <span>情景路径 <small>参考权重，不是概率</small></span>
      <a-popover
        v-for="scenario in analysis?.scenarios || []"
        :key="scenario.code"
        placement="top"
        trigger="hover"
      >
        <template #title>{{ scenario.name }}使用条件</template>
        <template #content>
          <div class="scenario-condition-detail">
            <div><span>触发</span><p>{{ scenario.trigger || '等待价格确认' }}</p></div>
            <div><span>失效</span><p>{{ scenario.invalidCondition || '以面板失效价为准' }}</p></div>
          </div>
        </template>
        <button
          type="button"
          :class="{ active: scenarioVisibility[scenario.code] !== false }"
          @click="$emit('toggle-scenario', scenario.code)"
        >
          <i :style="{ background: scenario.color }"></i>
          {{ scenario.name }}
          <small>权重 {{ scenario.weight }}%</small>
        </button>
      </a-popover>
    </div>

    <div class="pattern-actions">
      <a-popover placement="bottomRight" title="判断依据" trigger="click">
        <template #content>
          <ul class="analysis-detail-list"><li v-for="item in analysis?.evidence || []" :key="item">{{ item }}</li></ul>
        </template>
        <a-tooltip title="查看判断依据"><button type="button"><InfoCircleOutlined /></button></a-tooltip>
      </a-popover>
      <a-popover placement="bottomRight" title="风险与限制" trigger="click">
        <template #content>
          <ul class="analysis-detail-list risk-list"><li v-for="item in analysis?.risks || []" :key="item">{{ item }}</li></ul>
        </template>
        <a-tooltip title="查看风险与限制"><button type="button"><WarningOutlined /></button></a-tooltip>
      </a-popover>
      <a-tooltip title="转为可编辑画线"><button type="button" :disabled="!analysis?.scenarios?.length" @click="$emit('convert')"><EditOutlined /></button></a-tooltip>
      <a-tooltip title="重新研判"><button type="button" :disabled="loading" @click="$emit('refresh')"><ReloadOutlined :spin="loading" /></button></a-tooltip>
      <a-tooltip title="关闭研判"><button type="button" @click="$emit('close')"><CloseOutlined /></button></a-tooltip>
    </div>
  </section>
</template>

<script setup>
  import { computed } from 'vue';
  import { CloseOutlined, EditOutlined, InfoCircleOutlined, RadarChartOutlined, ReloadOutlined, WarningOutlined } from '@ant-design/icons-vue';

  const props = defineProps({
    analysis: { type: Object, default: undefined },
    loading: { type: Boolean, default: false },
    scenarioVisibility: { type: Object, required: true },
  });

  defineEmits(['toggle-scenario', 'refresh', 'convert', 'close']);

  const directionMeta = computed(() => ({
    BULLISH: { label: '偏多', color: 'red' },
    BEARISH: { label: '偏空', color: 'green' },
    NEUTRAL: { label: '震荡', color: 'blue' },
  }[props.analysis?.direction] || { label: '观察', color: 'default' }));

  const phaseMeta = computed(() => ({
    CONFIRMED: { label: '已确认', color: 'purple' },
    TARGET_REACHED: { label: '目标已到达', color: 'cyan' },
    TARGET_OVERSHOT: { label: '目标已超越', color: 'geekblue' },
    EXHAUSTED: { label: '形态已耗尽', color: 'default' },
    STALE: { label: '信号已过期', color: 'default' },
    BREAKOUT_PENDING: { label: '突破待确认', color: 'gold' },
    FALSE_BREAKOUT: { label: '疑似假突破', color: 'volcano' },
    INVALIDATED: { label: '形态失效', color: 'red' },
    FORMING: { label: '形成中', color: 'orange' },
    WATCH: { label: '待观察', color: 'default' },
  }[props.analysis?.signalState || props.analysis?.phase] || { label: '待分析', color: 'default' }));

  const preTrendMeta = computed(() => ({
    MATCHED: '匹配',
    MISMATCHED: '不匹配',
    INSUFFICIENT: '证据不足',
    NOT_REQUIRED: '不适用',
  }[props.analysis?.preTrendStatus] || '--'));

  const marketRegimeMeta = computed(() => {
    const name = {
      UPTREND: '上升趋势',
      DOWNTREND: '下降趋势',
      RANGE: '震荡',
      DISABLED: '未启用',
    }[props.analysis?.marketRegime] || '--';
    const adjustment = Number(props.analysis?.marketRegimeAdjustment || 0);
    return adjustment === 0 ? name : name + '（' + (adjustment > 0 ? '+' : '') + adjustment + '分）';
  });

  const higherPeriodMeta = computed(() => {
    const period = props.analysis?.higherPeriod === 'week' ? '周线' : props.analysis?.higherPeriod === 'month' ? '月线' : '';
    const status = {
      ALIGNED: '同向',
      CONFLICT: '冲突',
      NEUTRAL: '中性',
      INSUFFICIENT: '数据不足',
      DISABLED: '未启用',
      NOT_APPLICABLE: '不适用',
    }[props.analysis?.higherPeriodStatus] || '--';
    const adjustment = Number(props.analysis?.higherPeriodAdjustment || 0);
    const score = adjustment === 0 ? '' : ' ' + (adjustment > 0 ? '+' : '') + adjustment + '分';
    return (period ? period + ' ' : '') + status + score;
  });

  const factorAlignmentMeta = computed(() => {
    const label = {
      FACTOR_ALIGNED: '同向确认',
      FACTOR_CONFLICT: '方向冲突',
      FACTOR_WEAK_SUPPORT: '支撑不足',
      FACTOR_NEUTRAL: '中性',
      INSUFFICIENT: '数据不足',
      ERROR: '联动失败',
      NOT_APPLICABLE: '不适用',
    }[props.analysis?.factorAlignmentStatus] || '--';
    const adjustment = Number(props.analysis?.factorAlignmentAdjustment || 0);
    return adjustment === 0 ? label : `${label}（${adjustment > 0 ? '+' : ''}${adjustment}分）`;
  });

  const factorScoreMeta = computed(() => {
    const score = props.analysis?.factorScore == null ? '--' : `${props.analysis.factorScore}分`;
    const action = props.analysis?.factorActionLabel || props.analysis?.factorAction || '--';
    return `${score} · ${action}`;
  });

  const marketRiskMeta = computed(() => {
    const labels = [];
    if (props.analysis?.highVolatilityFlag) labels.push('高波动');
    if (props.analysis?.lowLiquidityFlag) labels.push('低流动性');
    if (props.analysis?.lowLiquidityFlag == null && props.analysis?.marketRegime) labels.push('流动性未知');
    return labels.join(' / ');
  });

  const confidenceColor = computed(() => {
    const value = Number(props.analysis?.confidence || 0);
    return value >= 75 ? '#00d16f' : value >= 55 ? '#f4c20d' : '#77818d';
  });

  const targetRange = computed(() => {
    const low = formatPrice(props.analysis?.theoreticalTargetPriceLow ?? props.analysis?.targetPriceLow);
    const high = formatPrice(props.analysis?.theoreticalTargetPriceHigh ?? props.analysis?.targetPriceHigh);
    return low === '--' || high === '--' ? '--' : `${low} - ${high}`;
  });

  function formatPrice(value) {
    if (value == null || !Number.isFinite(Number(value))) return '--';
    return Number(value).toFixed(Number(value) < 10 ? 3 : 2);
  }
</script>

<style scoped lang="less">
  .pattern-analysis-panel {
    position: relative;
    z-index: 4;
    display: grid;
    grid-template-columns: minmax(360px, 1.9fr) 116px minmax(300px, 1.35fr) minmax(255px, 1fr) auto;
    align-items: center;
    min-height: 96px;
    border-bottom: 1px solid #343a43;
    color: #d8dde6;
    background: #1d2127;
    box-shadow: 0 8px 18px rgba(0, 0, 0, .18);
  }
  .pattern-analysis-panel > div { min-width: 0; padding: 10px 14px; border-right: 1px solid #30363f; }
  .pattern-analysis-panel > div:last-child { border-right: 0; }
  .pattern-title-line { display: flex; align-items: center; gap: 7px; }
  .pattern-title-line > :deep(.anticon) { color: #f4c20d; }
  .pattern-title-line strong { color: #f2f5f8; font-size: 14px; }
  .pattern-title-line :deep(.ant-tag) { margin-inline-end: 0; }
  .pattern-identity p {
    display: -webkit-box;
    overflow: hidden;
    -webkit-box-orient: vertical;
    -webkit-line-clamp: 2;
    margin: 7px 0 0;
    color: #9aa4b0;
    font-size: 11px;
    line-height: 1.55;
    white-space: normal;
    word-break: break-word;
  }
  .validation-meta { display: flex; flex-wrap: wrap; gap: 4px 10px; margin-top: 5px; color: #66717d; font-size: 10px; line-height: 1.35; }
  .confidence-block { display: grid; grid-template-columns: 1fr auto; gap: 3px 8px; }
  .confidence-block > span, .confidence-block > small { color: #77818d; font-size: 10px; }
  .confidence-block > strong { color: #f4c20d; font-size: 20px; line-height: 1; }
  .confidence-block :deep(.ant-progress) { grid-column: 1 / -1; margin: 0; }
  .pattern-metrics { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 9px 18px; }
  .pattern-metrics > div { display: flex; align-items: center; justify-content: space-between; gap: 7px; }
  .pattern-metrics span { color: #77818d; font-size: 10px; }
  .pattern-metrics strong { color: #dfe5ec; font-size: 12px; white-space: nowrap; }
  .pattern-metrics .watch-price { color: #f4c20d; }
  .pattern-metrics .risk-price { color: #ff6b6b; }
  .scenario-switches { display: flex; align-items: center; flex-wrap: wrap; gap: 5px; }
  .scenario-switches > span { width: 100%; color: #77818d; font-size: 10px; }
  .scenario-switches > span small { margin-left: 5px; color: #626b76; }
  .scenario-switches button { display: inline-flex; align-items: center; gap: 5px; height: 25px; padding: 0 7px; border: 1px solid #3d454f; border-radius: 2px; color: #6f7883; background: #252a31; font-size: 10px; cursor: pointer; opacity: .55; }
  .scenario-switches button.active { color: #d6dce4; opacity: 1; }
  .scenario-switches button i { width: 10px; height: 2px; }
  .scenario-switches button small { color: #77818d; }
  .pattern-actions { display: flex; align-items: center; gap: 3px; }
  .pattern-actions button { display: inline-flex; align-items: center; justify-content: center; width: 28px; height: 28px; border: 1px solid transparent; border-radius: 2px; color: #949eaa; background: transparent; cursor: pointer; }
  .pattern-actions button:hover:not(:disabled) { border-color: #46515e; color: #fff; background: #2c333b; }
  .pattern-actions button:disabled { color: #515965; cursor: not-allowed; }
  :global(.analysis-detail-list) { width: 340px; padding-left: 18px; margin: 0; color: #4b5563; font-size: 12px; line-height: 1.75; }
  :global(.analysis-detail-list.risk-list) { color: #7c4a32; }
  :global(.scenario-condition-detail) { width: 300px; color: #4b5563; font-size: 12px; }
  :global(.scenario-condition-detail > div) { display: grid; grid-template-columns: 38px minmax(0, 1fr); gap: 7px; margin-bottom: 7px; }
  :global(.scenario-condition-detail > div:last-child) { margin-bottom: 0; }
  :global(.scenario-condition-detail span) { color: #8a5a16; font-weight: 600; }
  :global(.scenario-condition-detail p) { margin: 0; line-height: 1.6; }
  @media (max-width: 1200px) {
    .pattern-analysis-panel { grid-template-columns: minmax(320px, 1.5fr) 108px minmax(300px, 1.3fr) auto; }
    .scenario-switches { display: none; }
  }
</style>
