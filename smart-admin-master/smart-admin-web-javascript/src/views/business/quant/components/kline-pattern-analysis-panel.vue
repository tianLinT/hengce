<template>
  <section class="pattern-analysis-panel">
    <div class="pattern-identity">
      <div class="pattern-title-line">
        <RadarChartOutlined />
        <strong>{{ analysis?.patternName || '形态研判' }}</strong>
        <a-tag :color="directionMeta.color">{{ directionMeta.label }}</a-tag>
        <a-tag :color="phaseMeta.color">{{ phaseMeta.label }}</a-tag>
        <a-tag :color="reviewMeta.color">{{ reviewMeta.label }}</a-tag>
      </div>
      <p :title="analysis?.summary || '正在分析历史K线结构…'">{{ analysis?.summary || '正在分析历史K线结构…' }}</p>
      <div class="validation-meta">
        <span>前置趋势 {{ preTrendMeta }}</span>
        <span>环境 {{ marketRegimeMeta }}</span>
        <span>大周期 {{ higherPeriodMeta }}</span>
        <span>因子 {{ factorAlignmentMeta }}</span>
        <span :class="{ 'context-missing': analysis?.momentumStatus === 'CONFLICT' || analysis?.momentumStatus === 'INSUFFICIENT' }">动量 {{ momentumMeta }}</span>
        <span :class="{ 'context-missing': analysis?.marketContextStatus !== 'AVAILABLE' }">板块 {{ marketContextMeta }}</span>
        <span v-if="marketRiskMeta">{{ marketRiskMeta }}</span>
        <span>参数 {{ analysis?.configVersion || '--' }}</span>
      </div>
      <div class="market-context-detail">
        <strong>行业/概念上下文</strong>
        <span>{{ analysis?.industryName || '行业未覆盖' }}</span>
        <span v-if="analysis?.conceptNames"> · {{ analysis.conceptNames }}</span>
        <span v-else class="context-missing"> · 概念未覆盖</span>
        <small>{{ analysis?.marketContextNote || '板块资料仅作参考，不参与形态强度评分。' }}</small>
      </div>
      <div class="pattern-evidence-boundary">
        <span>研判截止 {{ analysis?.latestTradeDate || '--' }} · 因子截止 {{ analysis?.factorQuoteDate || '--' }}</span>
        <span>历史样本 {{ reliabilityEvidenceRange }}</span>
        <small>{{ analysis?.patternReliability?.disclaimer || analysis?.disclaimer || '历史表现不代表未来结果。' }}</small>
      </div>
    </div>

    <div class="confidence-block">
      <span>形态强度</span>
      <strong>{{ analysis?.confidence ?? 0 }}</strong>
      <a-progress :percent="analysis?.confidence || 0" :show-info="false" size="small" :stroke-color="confidenceColor" />
      <a-popover placement="bottom" trigger="hover">
        <template #title>可信等级说明</template>
        <template #content>
          <div class="reliability-popover">
            <div class="reliability-popover-summary">{{ reliabilityNote }}</div>
            <dl>
              <template v-for="row in reliabilityExplainRows" :key="row.label">
                <dt>{{ row.label }}</dt>
                <dd>{{ row.value }}</dd>
              </template>
            </dl>
            <div v-if="reliabilityReasons.length" class="reliability-popover-section">
              <strong>判定原因</strong>
              <ul><li v-for="item in reliabilityReasons" :key="item">{{ item }}</li></ul>
            </div>
            <div v-if="reliabilityActions.length" class="reliability-popover-section">
              <strong>下一步</strong>
              <ul><li v-for="item in reliabilityActions" :key="item">{{ item }}</li></ul>
            </div>
          </div>
        </template>
        <div class="reliability-chip">
          <a-tag :color="reliabilityMeta.color">{{ reliabilityMeta.label }}</a-tag>
          <small>{{ reliabilityDetail }}</small>
          <InfoCircleOutlined />
        </div>
      </a-popover>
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
      <div><span>MACD</span><strong>{{ macdMeta }}</strong></div>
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

    <div v-if="analysis?.scenarios?.length" class="forward-forecast">
      <div class="forward-forecast-head">
        <strong>向后条件路径</strong>
        <small>按当前研判推演，非确定性价格预测</small>
      </div>
      <div class="forward-forecast-grid">
        <span class="forecast-label">周期</span>
        <span v-for="scenario in analysis.scenarios" :key="`forecast-head-${scenario.code}`" class="forecast-label" :style="{ color: scenario.color }">
          {{ scenario.name }}
        </span>
        <template v-for="row in forwardForecastRows" :key="row.horizon">
          <strong class="forecast-horizon">{{ row.horizon }}</strong>
          <span v-for="scenario in row.scenarios" :key="`${row.horizon}-${scenario.code}`" class="forecast-value">
            {{ formatPrice(scenario.price) }}
          </span>
        </template>
      </div>
    </div>

    <div class="pattern-actions">
      <a-popover placement="bottomRight" title="人工复核清单" trigger="click">
        <template #content>
          <div class="review-checklist-popover">
            <div class="review-checklist-summary">
              <strong>{{ reviewMeta.label }}</strong>
              <span>只作为人工复核辅助，不参与自动交易或正式排序。</span>
            </div>
            <ul>
              <li v-for="item in reviewChecklist" :key="item.code" :class="`status-${item.status}`">
                <span>{{ item.label }}</span>
                <a-tag :color="reviewStatusMeta(item.status).color">{{ item.statusLabel || reviewStatusMeta(item.status).label }}</a-tag>
                <p>{{ item.note || '--' }}</p>
              </li>
            </ul>
          </div>
        </template>
        <a-tooltip title="查看人工复核清单"><button type="button"><CheckCircleOutlined /></button></a-tooltip>
      </a-popover>
      <a-tooltip title="留痕跟踪：保存当前研判，后续回填T+5/T+10/T+20">
        <button type="button" :disabled="!analysis || reviewSaving" @click="$emit('save-review')">
          <SaveOutlined :spin="reviewSaving" />
        </button>
      </a-tooltip>
      <a-tooltip title="回填已留痕形态的T+5/T+10/T+20表现">
        <button type="button" :disabled="forwardBackfilling" @click="$emit('backfill-review')">
          <FieldTimeOutlined :spin="forwardBackfilling" />
        </button>
      </a-tooltip>
      <a-popover placement="bottomRight" title="历史跟踪结果" trigger="click">
        <template #content>
          <div class="review-summary-popover">
            <a-spin :spinning="reviewSummaryLoading">
              <div v-if="reviewSummary?.storageAvailable === false" class="review-summary-empty">{{ reviewSummary.note || '历史跟踪结果暂不可用' }}</div>
              <template v-else>
                <div class="review-summary-head">
                  <strong>{{ reviewSummary?.note || '暂无历史跟踪结果' }}</strong>
                  <span>筛选后留痕 {{ reviewSummary?.filteredCount ?? reviewSummary?.totalCount ?? 0 }} · T+5 {{ reviewSummary?.matured5Count || 0 }} · T+10 {{ reviewSummary?.matured10Count || 0 }} · T+20 {{ reviewSummary?.matured20Count || 0 }}</span>
                  <span v-if="reviewSummary?.sourceCount != null && reviewSummary.sourceCount !== reviewSummary.filteredCount">原始留痕 {{ reviewSummary.sourceCount }}</span>
                  <a-tag v-if="reviewSummary?.qualityConclusion" :color="qualityConclusionMeta(reviewSummary.qualityConclusion).color">
                    {{ qualityConclusionMeta(reviewSummary.qualityConclusion).label }}
                  </a-tag>
                  <small v-if="reviewSummary?.qualityNote">{{ reviewSummary.qualityNote }}</small>
                </div>
                <div class="review-summary-filters">
                  <input v-model.trim="summaryFilters.patternType" placeholder="形态类型（如 DOUBLE_BOTTOM）" />
                  <select v-model="summaryFilters.direction">
                    <option value="">全部方向</option>
                    <option value="BULLISH">偏多</option>
                    <option value="BEARISH">偏空</option>
                    <option value="NEUTRAL">震荡</option>
                  </select>
                  <select v-model="summaryFilters.reviewConclusion">
                    <option value="">全部复核结论</option>
                    <option value="READY">可进入复核</option>
                    <option value="OBSERVE">继续观察</option>
                    <option value="RISK">谨慎复核</option>
                    <option value="NO_PATTERN">无明确形态</option>
                  </select>
                  <select v-model="summaryFilters.reliabilityStatus">
                    <option value="">全部可信等级</option>
                    <option value="TRUSTED">可参考</option>
                    <option value="WATCH">继续观察</option>
                    <option value="INSUFFICIENT">样本不足</option>
                    <option value="RISKY">历史风险偏高</option>
                    <option value="NO_SAMPLE">缺少历史样本</option>
                  </select>
                  <label>最低T+20 <input v-model.number="summaryFilters.minimumMatured20" type="number" min="0" max="500" /></label>
                  <label>最低样本 <input v-model.number="summaryFilters.minimumSample" type="number" min="0" max="500" /></label>
                  <label class="review-summary-check"><input v-model="summaryFilters.onlyQualified" type="checkbox" />仅看可复核</label>
                  <label class="review-summary-check"><input v-model="summaryFilters.onlyRisk" type="checkbox" />仅看风险组</label>
                  <div class="review-summary-filter-actions">
                    <button type="button" @click="applySummaryFilter">应用筛选</button>
                    <button type="button" @click="resetSummaryFilter">清空</button>
                  </div>
                </div>
                <div v-if="(reviewSummary?.groups || []).length" class="review-summary-groups">
                  <div v-for="group in reviewSummary.groups.slice(0, 8)" :key="`${group.patternType}-${group.direction}-${group.reviewConclusion}`" class="review-summary-group">
                    <div><strong>{{ group.patternName || group.patternType }}</strong><span>{{ directionLabel(group.direction) }} · {{ group.reviewConclusion }}</span></div>
                    <div><span>{{ group.reliabilityLabel || group.reliabilityStatus || '可信等级未知' }}</span><a-tag :color="group.riskFlag ? 'red' : group.qualified ? 'green' : 'default'">{{ group.qualityLabel || '待判断' }}</a-tag></div>
                    <small>样本 {{ group.sampleCount }} · T+5 {{ formatSummaryMetric(group.averageDirectionReturn5Pct, group.hitRate5Pct) }} · T+10 {{ formatSummaryMetric(group.averageDirectionReturn10Pct, group.hitRate10Pct) }} · T+20 {{ formatSummaryMetric(group.averageDirectionReturn20Pct, group.hitRate20Pct) }}</small>
                    <small v-if="group.qualityNote">{{ group.qualityNote }}</small>
                  </div>
                </div>
                <div v-else class="review-summary-empty">暂无已回填的形态分组结果</div>
              </template>
            </a-spin>
          </div>
        </template>
        <a-tooltip title="查看历史跟踪结果"><button type="button" @click="$emit('show-review-summary', summaryFilters)"><BarChartOutlined /></button></a-tooltip>
      </a-popover>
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
  import { computed, reactive } from 'vue';
  import { BarChartOutlined, CheckCircleOutlined, CloseOutlined, EditOutlined, FieldTimeOutlined, InfoCircleOutlined, RadarChartOutlined, ReloadOutlined, SaveOutlined, WarningOutlined } from '@ant-design/icons-vue';

  const props = defineProps({
    analysis: { type: Object, default: undefined },
    loading: { type: Boolean, default: false },
    reviewSaving: { type: Boolean, default: false },
    forwardBackfilling: { type: Boolean, default: false },
    reviewSummary: { type: Object, default: undefined },
    reviewSummaryLoading: { type: Boolean, default: false },
    scenarioVisibility: { type: Object, required: true },
  });

  const emit = defineEmits(['toggle-scenario', 'refresh', 'convert', 'save-review', 'backfill-review', 'show-review-summary', 'close']);

  const forwardForecastRows = computed(() => [5, 10, 20].map((horizon) => ({
    horizon: `T+${horizon}`,
    scenarios: (props.analysis?.scenarios || []).map((scenario) => ({
      code: scenario.code,
      name: scenario.name,
      color: scenario.color,
      price: projectedPrice(scenario.points || [], horizon),
    })),
  })));

  function projectedPrice(points, horizon) {
    const sorted = points
      .map((point) => ({ bars: Number(point.futureBars || 0), price: Number(point.price) }))
      .filter((point) => Number.isFinite(point.price) && point.bars >= 0)
      .sort((left, right) => left.bars - right.bars);
    if (!sorted.length) return null;
    const exact = sorted.find((point) => point.bars === horizon);
    if (exact) return exact.price;
    const before = [...sorted].reverse().find((point) => point.bars < horizon);
    const after = sorted.find((point) => point.bars > horizon);
    if (!before) return sorted[0].price;
    if (!after || after.bars === before.bars) return before.price;
    return before.price + (after.price - before.price) * (horizon - before.bars) / (after.bars - before.bars);
  }

  const summaryFilters = reactive({
    patternType: '',
    direction: '',
    reviewConclusion: '',
    reliabilityStatus: '',
    minimumMatured20: 10,
    minimumSample: 10,
    onlyQualified: false,
    onlyRisk: false,
  });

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

  const reviewMeta = computed(() => {
    const label = props.analysis?.reviewConclusionLabel;
    return {
      READY: { label: label || '可进入复核', color: 'green' },
      OBSERVE: { label: label || '继续观察', color: 'blue' },
      RISK: { label: label || '谨慎复核', color: 'red' },
      NO_PATTERN: { label: label || '无明确形态', color: 'default' },
    }[props.analysis?.reviewConclusion] || { label: label || '待复核', color: 'default' };
  });

  const reviewChecklist = computed(() => props.analysis?.reviewChecklist || []);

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
  const momentumMeta = computed(() => ({
    ALIGNED: '同向', CONFLICT: '冲突', NEUTRAL: '中性', INSUFFICIENT: '不足',
  }[props.analysis?.momentumStatus] || '--'));
  const macdMeta = computed(() => {
    if (props.analysis?.macdHistogram == null) return '--';
    return `${Number(props.analysis.macdHistogram).toFixed(3)} · ${props.analysis?.volumeConfirmationStatus === 'CONFIRMED' ? '量能确认' : '量能观察'}`;
  });

  const marketContextMeta = computed(() => ({
    AVAILABLE: '已覆盖',
    CONCEPT_UNAVAILABLE: '概念缺失',
    INDUSTRY_UNAVAILABLE: '行业/概念缺失',
  }[props.analysis?.marketContextStatus] || '未载入'));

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

  const reliabilityMeta = computed(() => {
    const status = props.analysis?.patternReliability?.reliabilityStatus;
    const label = props.analysis?.patternReliability?.reliabilityLabel;
    const map = {
      TRUSTED: { label: label || '可参考', color: 'green' },
      WATCH: { label: label || '继续观察', color: 'blue' },
      INSUFFICIENT: { label: label || '样本不足', color: 'gold' },
      RISKY: { label: label || '历史风险偏高', color: 'red' },
      LIFECYCLE_END: { label: label || '形态已结束', color: 'default' },
      NO_SAMPLE: { label: label || '缺少历史样本', color: 'default' },
    };
    return map[status] || { label: label || '历史证据待补', color: 'default' };
  });

  const reliabilityDetail = computed(() => {
    const item = props.analysis?.patternReliability;
    if (!item) return '不是预测胜率';
    if (!item.sampleCount) return item.reliabilityNote || '历史样本待积累';
    return `同类${item.sampleCount}条 · 命中${formatPct(item.hitRatePct)} · 均值${signedPct(item.averageDirectionReturnPct)} · 硬失效${formatPct(item.falseBreakoutRatePct)}`;
  });

  const reliabilityNote = computed(() => props.analysis?.patternReliability?.reliabilityNote || '该等级只用于人工复核参考，不参与自动交易或正式推荐排序。');

  const reliabilityReasons = computed(() => props.analysis?.patternReliability?.decisionReasons || []);

  const reliabilityActions = computed(() => props.analysis?.patternReliability?.nextActions || []);

  const reliabilityExplainRows = computed(() => {
    const item = props.analysis?.patternReliability || {};
    return [
      { label: '匹配形态', value: item.matchedPatternName || props.analysis?.patternName || '--' },
      { label: '匹配方向', value: directionLabel(item.matchedDirection || props.analysis?.direction) },
      { label: '市场样本', value: item.matchedMarketRegimeLabel || regimeLabel(item.matchedMarketRegime) || '--' },
      { label: '样本门槛', value: `${item.sampleCount || 0}/${item.minimumSampleCount || 20} 条，30条以上才可能评为可参考` },
      { label: '历史表现', value: `命中${formatPct(item.hitRatePct)} · 均值${signedPct(item.averageDirectionReturnPct)} · 硬失效${formatPct(item.falseBreakoutRatePct)}` },
      { label: '样本池结论', value: item.sourceConclusion || '--' },
      { label: '证据区间', value: item.evidenceStartDate && item.evidenceEndDate ? `${item.evidenceStartDate} 至 ${item.evidenceEndDate}` : '日期待补充' },
      { label: '证据性质', value: '历史同类形态事件，仅用于人工复核，不是当前形态未来胜率' },
    ];
  });

  const reliabilityEvidenceRange = computed(() => {
    const item = props.analysis?.patternReliability;
    return item?.evidenceStartDate && item?.evidenceEndDate
      ? `${item.evidenceStartDate} 至 ${item.evidenceEndDate}` : '日期待补充';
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
  function formatPct(value) {
    if (value == null || !Number.isFinite(Number(value))) return '--';
    return Number(value).toFixed(1) + '%';
  }
  function signedPct(value) {
    if (value == null || !Number.isFinite(Number(value))) return '--';
    return `${Number(value) > 0 ? '+' : ''}${Number(value).toFixed(2)}%`;
  }
  function reviewStatusMeta(value) {
    return {
      PASS: { label: '通过', color: 'green' },
      WATCH: { label: '观察', color: 'gold' },
      RISK: { label: '风险', color: 'red' },
    }[value] || { label: value || '--', color: 'default' };
  }
  function formatSummaryMetric(average, hitRate) {
    if (average == null && hitRate == null) return '--';
    return `${average == null ? '--' : signedPct(average)} / ${hitRate == null ? '--' : formatPct(hitRate)}`;
  }
  function qualityConclusionMeta(value) {
    return {
      NO_SAMPLE: { label: '暂无样本', color: 'default' },
      WAITING_MATURITY: { label: '等待T+20成熟', color: 'gold' },
      INSUFFICIENT: { label: '样本不足/证据不明确', color: 'orange' },
      POSITIVE: { label: '阶段性正向', color: 'green' },
      RISKY: { label: '历史风险偏高', color: 'red' },
    }[value] || { label: value || '待判断', color: 'default' };
  }
  function applySummaryFilter() {
    const payload = { ...summaryFilters };
    if (!payload.patternType) delete payload.patternType;
    if (!payload.direction) delete payload.direction;
    if (!payload.reviewConclusion) delete payload.reviewConclusion;
    if (!payload.reliabilityStatus) delete payload.reliabilityStatus;
    emit('show-review-summary', payload);
  }
  function resetSummaryFilter() {
    summaryFilters.patternType = '';
    summaryFilters.direction = '';
    summaryFilters.reviewConclusion = '';
    summaryFilters.reliabilityStatus = '';
    summaryFilters.minimumMatured20 = 10;
    summaryFilters.minimumSample = 10;
    summaryFilters.onlyQualified = false;
    summaryFilters.onlyRisk = false;
    emit('show-review-summary', { ...summaryFilters });
  }
  function directionLabel(value) {
    return {
      BULLISH: '偏多',
      BEARISH: '偏空',
      NEUTRAL: '震荡',
    }[value] || value || '--';
  }
  function regimeLabel(value) {
    return {
      UPTREND: '上升趋势',
      DOWNTREND: '下降趋势',
      RANGE: '震荡',
      TREND_UP: '上升趋势',
      TREND_DOWN: '下降趋势',
      SIDEWAYS: '震荡',
      ALL: '同类全样本',
      UNKNOWN: '未知环境',
    }[value] || value || '';
  }
</script>

<style scoped lang="less">
  .pattern-analysis-panel {
    position: relative;
    z-index: 4;
    display: grid;
    grid-template-columns: minmax(330px, 1.8fr) 110px minmax(280px, 1.3fr) minmax(200px, .9fr) minmax(270px, 1fr) auto;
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
  .validation-meta .context-missing { color: #d59b3f; }
  .market-context-detail { display: flex; flex-wrap: wrap; align-items: baseline; gap: 4px 8px; margin-top: 7px; color: #9aa4b0; font-size: 10px; line-height: 1.35; }
  .market-context-detail strong { color: #c7d0da; }
  .market-context-detail small { flex-basis: 100%; color: #707b87; }
  .market-context-detail .context-missing { color: #d59b3f; }
  .pattern-evidence-boundary { display: flex; flex-wrap: wrap; gap: 2px 9px; margin-top: 6px; color: #77818d; font-size: 9px; line-height: 1.4; }
  .pattern-evidence-boundary small { flex-basis: 100%; overflow: hidden; color: #69737f; text-overflow: ellipsis; white-space: nowrap; }
  .confidence-block { display: grid; grid-template-columns: 1fr auto; gap: 3px 8px; }
  .confidence-block > span { color: #77818d; font-size: 10px; }
  .confidence-block > strong { color: #f4c20d; font-size: 20px; line-height: 1; }
  .confidence-block :deep(.ant-progress) { grid-column: 1 / -1; margin: 0; }
  .reliability-chip { grid-column: 1 / -1; display: grid; grid-template-columns: minmax(0, auto) 1fr auto; align-items: center; gap: 4px; cursor: help; }
  .reliability-chip :deep(.ant-tag) { width: fit-content; max-width: 100%; margin-inline-end: 0; overflow: hidden; text-overflow: ellipsis; }
  .reliability-chip small { min-width: 0; color: #77818d; font-size: 10px; line-height: 1.45; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .reliability-chip :deep(.anticon) { color: #66717d; font-size: 11px; }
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
  .forward-forecast { min-width: 270px; }
  .forward-forecast-head { display: flex; align-items: baseline; gap: 7px; margin-bottom: 7px; }
  .forward-forecast-head strong { color: #cfd7e1; font-size: 11px; }
  .forward-forecast-head small { color: #697582; font-size: 9px; }
  .forward-forecast-grid { display: grid; grid-template-columns: 42px repeat(3, minmax(52px, 1fr)); gap: 4px 7px; align-items: center; font-size: 10px; }
  .forecast-label { overflow: hidden; color: #8b96a3; text-overflow: ellipsis; white-space: nowrap; }
  .forecast-horizon { color: #f4c20d; font-weight: 600; }
  .forecast-value { color: #e0e6ed; font-variant-numeric: tabular-nums; text-align: right; }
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
  :global(.reliability-popover) { width: 380px; color: #4b5563; font-size: 12px; line-height: 1.65; }
  :global(.reliability-popover-summary) { margin-bottom: 8px; color: #2f3b48; }
  :global(.reliability-popover dl) { display: grid; grid-template-columns: 72px minmax(0, 1fr); gap: 4px 8px; margin: 0 0 8px; }
  :global(.reliability-popover dt) { color: #8a5a16; font-weight: 600; }
  :global(.reliability-popover dd) { margin: 0; word-break: break-word; }
  :global(.reliability-popover-section) { margin-top: 8px; }
  :global(.reliability-popover-section strong) { color: #2f3b48; }
  :global(.reliability-popover-section ul) { padding-left: 18px; margin: 4px 0 0; }
  :global(.review-checklist-popover) { width: 390px; color: #4b5563; font-size: 12px; }
  :global(.review-checklist-summary) { display: grid; gap: 3px; margin-bottom: 8px; }
  :global(.review-checklist-summary strong) { color: #2f3b48; font-size: 13px; }
  :global(.review-checklist-summary span) { color: #7b8490; }
  :global(.review-checklist-popover ul) { display: grid; gap: 7px; padding: 0; margin: 0; list-style: none; }
  :global(.review-checklist-popover li) { display: grid; grid-template-columns: 70px auto minmax(0, 1fr); align-items: start; gap: 7px; padding: 7px; border: 1px solid #eef0f3; border-radius: 4px; background: #fafafa; }
  :global(.review-checklist-popover li.status-PASS) { border-color: #d9f2e2; background: #f6fffa; }
  :global(.review-checklist-popover li.status-WATCH) { border-color: #f5e7bd; background: #fffaf0; }
  :global(.review-checklist-popover li.status-RISK) { border-color: #f3caca; background: #fff7f7; }
  :global(.review-checklist-popover li > span) { color: #2f3b48; font-weight: 600; }
  :global(.review-checklist-popover li p) { margin: 0; line-height: 1.55; }
  :global(.review-summary-popover) { width: 410px; color: #4b5563; font-size: 12px; }
  :global(.review-summary-head) { display: grid; gap: 4px; margin-bottom: 9px; }
  :global(.review-summary-head strong) { color: #2f3b48; line-height: 1.5; }
  :global(.review-summary-head span) { color: #7b8490; }
  :global(.review-summary-head small) { color: #8b95a1; line-height: 1.5; }
  :global(.review-summary-filters) { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 6px; margin-bottom: 9px; padding: 8px; border: 1px solid #edf0f3; border-radius: 4px; background: #fbfcfd; }
  :global(.review-summary-filters input), :global(.review-summary-filters select) { min-width: 0; height: 28px; padding: 0 6px; border: 1px solid #dfe4ea; border-radius: 3px; color: #4b5563; background: #fff; font-size: 11px; }
  :global(.review-summary-filters > input) { grid-column: 1 / -1; }
  :global(.review-summary-filters label) { display: flex; align-items: center; gap: 4px; color: #7b8490; white-space: nowrap; }
  :global(.review-summary-filters label input[type='number']) { width: 58px; }
  :global(.review-summary-filters .review-summary-check) { font-size: 11px; }
  :global(.review-summary-filter-actions) { display: flex; justify-content: flex-end; gap: 6px; grid-column: 1 / -1; }
  :global(.review-summary-filter-actions button) { padding: 4px 9px; border: 1px solid #dfe4ea; border-radius: 3px; color: #52606d; background: #fff; cursor: pointer; font-size: 11px; }
  :global(.review-summary-filter-actions button:first-child) { border-color: #2f80ed; color: #fff; background: #2f80ed; }
  :global(.review-summary-groups) { display: grid; gap: 6px; max-height: 300px; overflow: auto; }
  :global(.review-summary-group) { padding: 7px 8px; border: 1px solid #edf0f3; border-radius: 4px; background: #fafafa; }
  :global(.review-summary-group > div) { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
  :global(.review-summary-group strong) { color: #2f3b48; }
  :global(.review-summary-group span), :global(.review-summary-group small) { color: #7b8490; }
  :global(.review-summary-group small) { display: block; margin-top: 3px; line-height: 1.5; }
  :global(.review-summary-empty) { color: #7b8490; line-height: 1.6; }
  @media (max-width: 1200px) {
    .pattern-analysis-panel { grid-template-columns: minmax(320px, 1.5fr) 108px minmax(300px, 1.3fr) auto; }
    .scenario-switches, .forward-forecast { display: none; }
  }
</style>
