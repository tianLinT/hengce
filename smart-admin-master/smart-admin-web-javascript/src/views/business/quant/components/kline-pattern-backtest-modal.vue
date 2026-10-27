<template>
  <a-modal v-model:open="visible" width="1120px" :title="modalTitle" :footer="null" destroy-on-close>
    <a-alert
      type="info"
      show-icon
      message="每个观察日只读取当日及以前K线，确认信号从下一根K线开始评价；方向收益用于验证形态，不代表A股可直接做空。"
    />
    <div class="backtest-toolbar">
      <a-range-picker v-model:value="dateRange" />
      <a-input-number v-model:value="form.forwardBars" :min="5" :max="120" addon-before="观察K数" />
      <a-input-number v-model:value="form.minConfidence" :min="0" :max="100" addon-before="最低强度" />
      <a-input-number v-model:value="form.trainingBars" :min="20" :max="1000" addon-before="训练K数" />
      <a-input-number v-model:value="form.validationBars" :min="5" :max="500" addon-before="验证K数" />
      <a-input-number v-model:value="form.stepBars" :min="5" :max="500" addon-before="滚动步长" />
      <a-input-number v-model:value="form.maxWindows" :min="1" :max="12" addon-before="最大窗口" />
      <a-button type="primary" :loading="loading" @click="runBacktest">开始验证</a-button>
      <a-button :loading="forwardLoading" @click="loadForwardSummary">刷新样本池</a-button>
      <a-button v-if="strategyVersionId" @click="returnToConfig">返回参数版本</a-button>
    </div>

    <template v-if="result">
      <a-alert
        class="result-conclusion"
        :type="result.conclusion === 'READY_FOR_CONFIG_REVIEW' ? 'success' : result.conclusion === 'UNSTABLE' ? 'warning' : 'info'"
        show-icon
        :message="result.conclusionLabel"
        :description="result.description"
      />
      <section class="backtest-summary">
        <div><span>有效样本</span><strong>{{ result.sampleCount || 0 }}</strong></div>
        <div><span>目标命中率</span><strong>{{ pct(result.hitRatePct) }}</strong></div>
        <div><span>平均方向收益</span><strong :class="numberClass(result.averageDirectionReturnPct)">{{ signedPct(result.averageDirectionReturnPct) }}</strong></div>
        <div><span>盈亏比</span><strong>{{ number(result.payoffRatio) }}</strong></div>
        <div><span>事件序列回撤</span><strong class="negative">{{ pct(result.maxDrawdownPct) }}</strong></div>
        <div><span>硬失效率</span><strong>{{ pct(result.falseBreakoutRatePct) }}</strong></div>
        <div><span>目标/失效/到期</span><strong>{{ result.targetHitCount || 0 }} / {{ result.invalidatedCount || 0 }} / {{ result.horizonCount || 0 }}</strong></div>
        <div><span>样本外窗口</span><strong>{{ result.qualifiedWindowCount || 0 }} / {{ result.windowCount || 0 }}</strong></div>
      </section>

      <a-tabs>
        <a-tab-pane key="events" tab="确认事件">
          <a-table
            size="small"
            row-key="sequenceNo"
            :columns="eventColumns"
            :data-source="result.events || []"
            :pagination="{ pageSize: 8 }"
            :scroll="{ x: 1250 }"
          >
            <template #headerCell="{ column }">
              <a-tooltip :title="column.help" placement="topLeft">
                <span class="table-header-help">{{ column.title }}<QuestionCircleOutlined /></span>
              </a-tooltip>
            </template>
            <template #bodyCell="{ column, record }">
              <template v-if="column.dataIndex === 'direction'">
                <a-tag :color="record.direction === 'BULLISH' ? 'red' : 'green'">{{ record.direction === 'BULLISH' ? '偏多' : '偏空' }}</a-tag>
              </template>
              <template v-else-if="column.dataIndex === 'outcome'">
                <a-tag :color="outcomeMeta(record).color">{{ outcomeMeta(record).label }}</a-tag>
              </template>
              <template v-else-if="column.dataIndex === 'directionReturnPct'">
                <span :class="numberClass(record.directionReturnPct)">{{ signedPct(record.directionReturnPct) }}</span>
              </template>
              <template v-else-if="column.dataIndex === 'entryPrice' || column.dataIndex === 'exitPrice'">
                {{ price(record[column.dataIndex]) }}
              </template>
            </template>
          </a-table>
        </a-tab-pane>
        <a-tab-pane key="windows" tab="滚动样本外">
          <a-table
            size="small"
            row-key="sequenceNo"
            :columns="windowColumns"
            :data-source="result.windows || []"
            :pagination="false"
            :scroll="{ x: 1100 }"
          >
            <template #headerCell="{ column }">
              <a-tooltip :title="column.help" placement="topLeft">
                <span class="table-header-help">{{ column.title }}<QuestionCircleOutlined /></span>
              </a-tooltip>
            </template>
            <template #bodyCell="{ column, record }">
              <template v-if="column.dataIndex === 'qualified'">
                <a-tag :color="record.qualified ? 'green' : 'orange'">{{ record.qualified ? '通过' : '未通过' }}</a-tag>
              </template>
              <template v-else-if="['trainingHitRatePct', 'validationHitRatePct', 'validationMaxDrawdownPct', 'validationFalseBreakoutRatePct'].includes(column.dataIndex)">
                {{ pct(record[column.dataIndex]) }}
              </template>
              <template v-else-if="column.dataIndex === 'validationAverageReturnPct'">
                <span :class="numberClass(record.validationAverageReturnPct)">{{ signedPct(record.validationAverageReturnPct) }}</span>
              </template>
              <template v-else-if="column.dataIndex === 'qualificationNotes'">
                {{ (record.qualificationNotes || []).join('；') || '达到当前门槛' }}
              </template>
            </template>
          </a-table>
        </a-tab-pane>
        <a-tab-pane key="forward" tab="前向样本池">
          <a-spin :spinning="forwardLoading">
            <template v-if="forwardSummary">
              <a-alert
                class="forward-alert"
                :type="forwardSummary.conclusion === 'OBSERVABLE' ? 'success' : forwardSummary.conclusion === 'NO_SAMPLE' ? 'info' : 'warning'"
                show-icon
                :message="forwardSummary.conclusionLabel"
                :description="forwardSummary.note"
              />
              <section class="backtest-summary forward-summary">
                <div><span>最近运行</span><strong>{{ forwardSummary.runCount || 0 }}</strong></div>
                <div><span>去重有效样本</span><strong>{{ forwardSummary.sampleCount || 0 }}</strong></div>
                <div><span>目标命中率</span><strong>{{ pct(forwardSummary.hitRatePct) }}</strong></div>
                <div><span>平均方向收益</span><strong :class="numberClass(forwardSummary.averageDirectionReturnPct)">{{ signedPct(forwardSummary.averageDirectionReturnPct) }}</strong></div>
                <div><span>硬失效率</span><strong>{{ pct(forwardSummary.falseBreakoutRatePct) }}</strong></div>
                <div><span>排除重复事件</span><strong>{{ forwardSummary.duplicateExcludedCount || 0 }}</strong></div>
                <div><span>未成熟事件</span><strong>{{ forwardSummary.unresolvedCount || 0 }}</strong></div>
                <div><span>最近验证时间</span><strong class="small-strong">{{ forwardSummary.lastRunTime || '--' }}</strong></div>
              </section>
              <a-divider orientation="left">失败原因归因</a-divider>
              <a-table
                size="small"
                row-key="reasonCode"
                :columns="failureReasonColumns"
                :data-source="forwardSummary.failureReasonStats || []"
                :pagination="false"
              >
                <template #bodyCell="{ column, record }">
                  <template v-if="column.dataIndex === 'sharePct'">{{ pct(record.sharePct) }}</template>
                  <template v-else-if="column.dataIndex === 'averageDirectionReturnPct'">
                    <span :class="numberClass(record.averageDirectionReturnPct)">{{ signedPct(record.averageDirectionReturnPct) }}</span>
                  </template>
                </template>
              </a-table>
              <a-divider orientation="left">时间稳定性（三段等日期切分）</a-divider>
              <a-table
                size="small"
                row-key="segmentNo"
                :columns="timeSegmentColumns"
                :data-source="forwardSummary.timeSegmentStats || []"
                :pagination="false"
                :scroll="{ x: 900 }"
              >
                <template #bodyCell="{ column, record }">
                  <template v-if="column.dataIndex === 'averageDirectionReturnPct'">
                    <span :class="numberClass(record.averageDirectionReturnPct)">{{ signedPct(record.averageDirectionReturnPct) }}</span>
                  </template>
                  <template v-else-if="['hitRatePct', 'falseBreakoutRatePct'].includes(column.dataIndex)">{{ pct(record[column.dataIndex]) }}</template>
                </template>
              </a-table>
              <a-divider orientation="left">市场环境统计</a-divider>
              <a-table
                size="small"
                row-key="marketRegime"
                :columns="forwardRegimeColumns"
                :data-source="forwardSummary.regimeStats || []"
                :pagination="false"
              >
                <template #bodyCell="{ column, record }">
                  <template v-if="column.dataIndex === 'averageDirectionReturnPct'">
                    <span :class="numberClass(record.averageDirectionReturnPct)">{{ signedPct(record.averageDirectionReturnPct) }}</span>
                  </template>
                  <template v-else-if="['hitRatePct', 'falseBreakoutRatePct'].includes(column.dataIndex)">{{ pct(record[column.dataIndex]) }}</template>
                </template>
              </a-table>
              <a-divider orientation="left">高风险形态 × 市场环境</a-divider>
              <a-table
                size="small"
                :row-key="record => `risk-${record.patternType}-${record.direction}-${record.marketRegime}`"
                :columns="forwardPatternColumns"
                :data-source="forwardSummary.riskPatternRegimeStats || []"
                :pagination="false"
                :scroll="{ x: 980 }"
              >
                <template #bodyCell="{ column, record }">
                  <template v-if="column.dataIndex === 'direction'">
                    <a-tag :color="record.direction === 'BULLISH' ? 'red' : 'green'">{{ record.direction === 'BULLISH' ? '偏多' : '偏空' }}</a-tag>
                  </template>
                  <template v-else-if="column.dataIndex === 'averageDirectionReturnPct'">
                    <span :class="numberClass(record.averageDirectionReturnPct)">{{ signedPct(record.averageDirectionReturnPct) }}</span>
                  </template>
                  <template v-else-if="['hitRatePct', 'falseBreakoutRatePct'].includes(column.dataIndex)">{{ pct(record[column.dataIndex]) }}</template>
                </template>
              </a-table>
              <a-divider orientation="left">形态 × 市场环境</a-divider>
              <a-table
                size="small"
                :row-key="record => `${record.patternType}-${record.direction}-${record.marketRegime}`"
                :columns="forwardPatternColumns"
                :data-source="forwardSummary.patternRegimeStats || []"
                :pagination="{ pageSize: 8 }"
                :scroll="{ x: 980 }"
              >
                <template #bodyCell="{ column, record }">
                  <template v-if="column.dataIndex === 'direction'">
                    <a-tag :color="record.direction === 'BULLISH' ? 'red' : 'green'">{{ record.direction === 'BULLISH' ? '偏多' : '偏空' }}</a-tag>
                  </template>
                  <template v-else-if="column.dataIndex === 'averageDirectionReturnPct'">
                    <span :class="numberClass(record.averageDirectionReturnPct)">{{ signedPct(record.averageDirectionReturnPct) }}</span>
                  </template>
                  <template v-else-if="['hitRatePct', 'falseBreakoutRatePct'].includes(column.dataIndex)">{{ pct(record[column.dataIndex]) }}</template>
                </template>
              </a-table>
            </template>
            <a-empty v-else description="暂无前向样本池统计，点击刷新样本池或先执行一次历史验证" />
          </a-spin>
        </a-tab-pane>
      </a-tabs>
    </template>
    <a-empty v-else class="empty-state" description="设置区间后开始严格时点验证" />
  </a-modal>
</template>

<script setup>
  import { computed, reactive, ref } from 'vue';
  import dayjs from 'dayjs';
  import { message } from 'ant-design-vue';
  import { QuestionCircleOutlined } from '@ant-design/icons-vue';
  import { quantApi } from '/@/api/business/quant/quant-api';
  import { smartSentry } from '/@/lib/smart-sentry';

  const props = defineProps({
    security: { type: Object, default: undefined },
    period: { type: String, default: 'day' },
    adjustType: { type: String, default: 'forward' },
  });
  const emit = defineEmits(['completed', 'return']);
  const strategyVersionId = ref();
  const strategyVersionName = ref('');
  const modalTitle = computed(() => strategyVersionId.value
    ? '草稿参数验证 · ' + strategyVersionName.value
    : 'K线形态历史验证');

  const visible = ref(false);
  const loading = ref(false);
  const forwardLoading = ref(false);
  const result = ref();
  const forwardSummary = ref();
  const dateRange = ref([dayjs().subtract(3, 'year'), dayjs()]);
  const form = reactive({
    forwardBars: 20,
    minConfidence: 55,
    trainingBars: 250,
    validationBars: 60,
    stepBars: 60,
    maxWindows: 6,
  });

  const eventColumns = [
    { title: '形态', dataIndex: 'patternName', width: 110, fixed: 'left' },
    { title: '方向', dataIndex: 'direction', width: 75 },
    { title: '首次出现', dataIndex: 'firstSignalDate', width: 105 },
    { title: '确认日期', dataIndex: 'confirmationDate', width: 105 },
    { title: '下一K进入', dataIndex: 'entryDate', width: 105 },
    { title: '进入价', dataIndex: 'entryPrice', width: 90 },
    { title: '结果日期', dataIndex: 'exitDate', width: 105 },
    { title: '结果价', dataIndex: 'exitPrice', width: 90 },
    { title: '结果', dataIndex: 'outcome', width: 95 },
    { title: '方向收益', dataIndex: 'directionReturnPct', width: 100 },
    { title: '持有K数', dataIndex: 'holdingBars', width: 85 },
    { title: '强度', dataIndex: 'confidence', width: 70 },
    { title: '参数版本', dataIndex: 'configVersion', width: 170 },
  ];

  const windowColumns = [
    { title: '窗口', dataIndex: 'sequenceNo', width: 65 },
    { title: '训练区间', key: 'training', customRender: ({ record }) => record.trainingStartDate + ' - ' + record.trainingEndDate, width: 205 },
    { title: '验证区间', key: 'validation', customRender: ({ record }) => record.validationStartDate + ' - ' + record.validationEndDate, width: 205 },
    { title: '训练/验证样本', key: 'samples', customRender: ({ record }) => record.trainingSampleCount + ' / ' + record.validationSampleCount, width: 120 },
    { title: '训练命中', dataIndex: 'trainingHitRatePct', width: 90 },
    { title: '验证命中', dataIndex: 'validationHitRatePct', width: 90 },
    { title: '验证收益', dataIndex: 'validationAverageReturnPct', width: 90 },
    { title: '验证回撤', dataIndex: 'validationMaxDrawdownPct', width: 90 },
    { title: '硬失效率', dataIndex: 'validationFalseBreakoutRatePct', width: 90 },
    { title: '结论', dataIndex: 'qualified', width: 80 },
    { title: '未通过原因', dataIndex: 'qualificationNotes', width: 260 },
  ];

  const forwardRegimeColumns = [
    { title: '市场环境', dataIndex: 'marketRegimeLabel', width: 120 },
    { title: '样本', dataIndex: 'sampleCount', width: 80 },
    { title: '目标命中率', dataIndex: 'hitRatePct', width: 105 },
    { title: '平均方向收益', dataIndex: 'averageDirectionReturnPct', width: 120 },
    { title: '硬失效率', dataIndex: 'falseBreakoutRatePct', width: 95 },
    { title: '平均强度', dataIndex: 'averageConfidence', width: 90 },
    { title: '最近确认', dataIndex: 'lastConfirmationDate', width: 110 },
    { title: '结论', dataIndex: 'conclusion', width: 100 },
  ];

  const forwardPatternColumns = [
    { title: '形态', dataIndex: 'patternName', width: 130, fixed: 'left' },
    { title: '方向', dataIndex: 'direction', width: 75 },
    { title: '市场环境', dataIndex: 'marketRegimeLabel', width: 115 },
    { title: '样本', dataIndex: 'sampleCount', width: 75 },
    { title: '目标命中率', dataIndex: 'hitRatePct', width: 105 },
    { title: '平均方向收益', dataIndex: 'averageDirectionReturnPct', width: 120 },
    { title: '硬失效率', dataIndex: 'falseBreakoutRatePct', width: 95 },
    { title: '平均强度', dataIndex: 'averageConfidence', width: 90 },
    { title: '最近确认', dataIndex: 'lastConfirmationDate', width: 110 },
    { title: '结论', dataIndex: 'conclusion', width: 100 },
  ];
  const failureReasonColumns = [
    { title: '失败原因', dataIndex: 'reasonLabel', width: 260 },
    { title: '次数', dataIndex: 'count', width: 80 },
    { title: '失败样本占比', dataIndex: 'sharePct', width: 120 },
    { title: '平均方向收益', dataIndex: 'averageDirectionReturnPct', width: 130 },
    { title: '最近确认', dataIndex: 'lastConfirmationDate', width: 120 },
  ];
  const timeSegmentColumns = [
    { title: '时间段', dataIndex: 'segmentLabel', width: 85 },
    { title: '日期范围', key: 'dateRange', customRender: ({ record }) => `${record.startDate} - ${record.endDate}`, width: 215 },
    { title: '样本', dataIndex: 'sampleCount', width: 75 },
    { title: '目标命中率', dataIndex: 'hitRatePct', width: 105 },
    { title: '平均方向收益', dataIndex: 'averageDirectionReturnPct', width: 120 },
    { title: '硬失效率', dataIndex: 'falseBreakoutRatePct', width: 95 },
    { title: '结论', dataIndex: 'conclusion', width: 100 },
  ];
  const tableHeaderHelp = {
    patternName: '在该段历史K线中识别并最终确认的经典技术形态，例如双底、双顶、楔形或三重底。',
    direction: '形态确认后的理论方向。偏多表示预期向上，偏空表示预期向下；偏空仅用于验证走势，不代表A股可直接做空。',
    firstSignalDate: '算法第一次观察到形态雏形的日期。此时可能尚未突破，不能视为可执行信号。',
    confirmationDate: '形态满足收盘突破、ATR缓冲、连续站稳及量价等规则后正式确认的日期。',
    entryDate: '确认日之后第一根可用K线的日期。从下一根K线开始评价，可以避免使用确认日收盘后才知道的信息成交。',
    entryPrice: '下一根K线用于计算验证收益的参考进入价格，不包含真实交易的手续费和滑点。',
    exitDate: '首次命中目标、触发硬失效，或达到最大观察K数时的日期。',
    exitPrice: '结果日期对应的评价价格，用于计算本次形态事件的方向收益。',
    outcome: '目标命中：先到理论目标；硬失效：先触及失效位；观察到期：期限内二者都未发生。',
    directionReturnPct: '按形态方向统一计算的验证收益。偏多按涨幅计算，偏空按价格下跌幅度计算，因此不等于账户实际收益。',
    holdingBars: '从下一K进入到结果发生之间经过的K线根数，单位随当前日线、周线或月线周期变化。',
    confidence: '综合结构完整度、突破确认、成交量、市场环境和大周期关系得到的历史信号评分，不等于真实胜率。',
    configVersion: '生成本次历史事件时使用的不可变参数版本号，用于结果追溯和版本对比。',
    sequenceNo: '滚动样本外验证窗口的顺序编号。每个窗口都先使用训练区间，再评价其后的验证区间。',
    training: '窗口内用于观察历史表现和形成基准的较早时间段，不使用后续验证区间的数据。',
    validation: '紧随训练区间之后的独立样本外时间段，用于检查参数在未参与训练的数据上是否仍有效。',
    samples: '该窗口训练区间和验证区间各自包含的有效确认事件数量。样本太少时结论不稳定。',
    trainingHitRatePct: '训练区间内先到达目标位的事件占比，用于比较样本外表现是否明显衰减。',
    validationHitRatePct: '样本外验证区间内先到达目标位的事件占比，是发布门槛的核心指标之一。',
    validationAverageReturnPct: '验证区间所有事件的平均方向收益，用于验证形态方向，不等于真实账户收益。',
    validationMaxDrawdownPct: '按验证事件时间顺序累计方向收益时出现的最大峰谷回撤，用于衡量结果稳定性。',
    validationFalseBreakoutRatePct: '验证区间内突破确认后又触发硬失效的事件占比，数值越低通常代表假突破越少。',
    qualified: '该窗口是否同时满足最低样本、命中率、平均收益、最大回撤和硬失效率门槛。',
    qualificationNotes: '窗口未达到发布门槛的具体原因；通过时显示达到当前门槛。',
  };
  [...eventColumns, ...windowColumns].forEach((column) => {
    column.help = tableHeaderHelp[column.dataIndex || column.key];
  });

  function open(versionId, versionName) {
    strategyVersionId.value = versionId;
    strategyVersionName.value = versionName || '';
    result.value = undefined;
    applyPeriodDefaults();
    visible.value = true;
    loadForwardSummary();
  }

  function returnToConfig() {
    visible.value = false;
    emit('return');
  }

  function applyPeriodDefaults() {
    const defaults = {
      day: { trainingBars: 250, validationBars: 60, stepBars: 60 },
      week: { trainingBars: 60, validationBars: 20, stepBars: 20 },
      month: { trainingBars: 36, validationBars: 12, stepBars: 12 },
    }[props.period] || { trainingBars: 250, validationBars: 60, stepBars: 60 };
    Object.assign(form, defaults);
  }

  async function runBacktest() {
    if (!props.security?.securityId) return message.warning('请先选择标的');
    if (!dateRange.value?.[0] || !dateRange.value?.[1]) return message.warning('请选择回测日期范围');
    loading.value = true;
    try {
      const payload = {
        securityId: props.security.securityId,
        adjustType: props.adjustType,
        period: props.period,
        startDate: dateRange.value[0].format('YYYY-MM-DD'),
        endDate: dateRange.value[1].format('YYYY-MM-DD'),
        ...form,
      };
      const response = strategyVersionId.value
        ? await quantApi.backtestPatternConfigVersion(strategyVersionId.value, payload)
        : await quantApi.backtestKlinePattern(payload);
      result.value = response.data;
      emit('completed', { versionId: strategyVersionId.value, result: response.data });
      message.success('形态历史验证完成，运行编号 ' + response.data.runId);
      loadForwardSummary();
    } catch (error) {
      smartSentry.captureError(error);
    } finally {
      loading.value = false;
    }
  }

  async function loadForwardSummary() {
    if (!props.security?.securityId) return;
    forwardLoading.value = true;
    try {
      const response = await quantApi.getKlinePatternForwardSummary({
        securityId: props.security.securityId,
        period: props.period,
        adjustType: props.adjustType,
        limit: 30,
      });
      forwardSummary.value = response.data;
    } catch (error) {
      smartSentry.captureError(error);
    } finally {
      forwardLoading.value = false;
    }
  }
  function outcomeMeta(record) {
    if (record?.outcome === 'INVALIDATED' && record.targetReachedDate
      && record.targetReachedDate === record.invalidationDate) {
      return { label: '同K冲突·按止损', color: 'volcano' };
    }
    const value = record?.outcome;
    return {
      TARGET_HIT: { label: '目标命中', color: 'green' },
      INVALIDATED: { label: '硬失效', color: 'red' },
      HORIZON: { label: '观察到期', color: 'blue' },
      NO_NEXT_BAR: { label: '无下一K', color: 'default' },
    }[value] || { label: value || '--', color: 'default' };
  }

  function number(value) { return value == null ? '--' : Number(value).toFixed(2); }
  function pct(value) { return value == null ? '--' : Number(value).toFixed(2) + '%'; }
  function signedPct(value) {
    if (value == null) return '--';
    const numberValue = Number(value);
    return (numberValue > 0 ? '+' : '') + numberValue.toFixed(2) + '%';
  }
  function price(value) { return value == null ? '--' : Number(value).toFixed(Number(value) < 10 ? 3 : 2); }
  function numberClass(value) { return Number(value) > 0 ? 'positive' : Number(value) < 0 ? 'negative' : ''; }

  defineExpose({ open });
</script>

<style scoped lang="less">
  .backtest-toolbar { display: flex; flex-wrap: wrap; align-items: center; gap: 9px; margin: 14px 0; }
  .backtest-toolbar :deep(.ant-input-number-group-wrapper) { width: 145px; }
  .result-conclusion { margin-bottom: 12px; }
  .forward-alert { margin-bottom: 12px; }
  .forward-summary { margin-bottom: 10px; }
  .small-strong { font-size: 13px !important; }
  .backtest-summary { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); border: 1px solid #e5e9ef; }
  .backtest-summary > div { min-height: 72px; padding: 12px 15px; border-right: 1px solid #edf0f4; border-bottom: 1px solid #edf0f4; }
  .backtest-summary span { display: block; color: #7a828d; font-size: 12px; }
  .backtest-summary strong { display: block; margin-top: 6px; color: #242b35; font-size: 18px; }
  .table-header-help { display: inline-flex; align-items: center; gap: 4px; cursor: help; white-space: nowrap; }
  .table-header-help :deep(svg) { color: #8b96a3; font-size: 12px; }
  .positive { color: #d4380d !important; }
  .negative { color: #237804 !important; }
  .empty-state { padding: 64px 0 44px; }
  @media (max-width: 900px) {
    .backtest-summary { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  }
</style>



