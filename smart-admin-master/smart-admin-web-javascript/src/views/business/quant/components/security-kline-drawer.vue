<template>
  <a-drawer :open="visible" width="min(1480px, 100vw)" class="security-kline-drawer" @close="close">
    <template #title>
      <div class="drawer-title">
        <strong>{{ security?.securityName || '个股走势' }}</strong>
        <span>{{ security?.symbol || '--' }}</span>
        <a-tag v-if="security?.securityType" :color="security.securityType === 'ETF' ? 'cyan' : 'blue'">{{ security.securityType }}</a-tag>
      </div>
    </template>

    <section :class="['market-terminal', { 'drawing-open': drawingPanelOpen, 'pattern-open': patternVisible }]">
      <div class="instrument-strip">
        <div class="instrument-identity">
          <div class="identity-line">
            <span :class="['market-dot', marketStatusMeta.dot]"></span>
            <strong>{{ security?.securityName || '--' }}</strong>
            <span>{{ security?.symbol || '--' }}</span>
            <a-tag :color="marketStatusMeta.color">{{ marketStatusMeta.label }}</a-tag>
          </div>
          <small>{{ activePeriodLabel }} · {{ activeChartType === 'line' ? '折线' : 'K线' }}</small>
          <div class="market-context-line">
            <span>{{ security?.industryName || '行业未覆盖' }}</span>
            <span v-if="security?.conceptNames"> · {{ security.conceptNames }}</span>
            <span v-else class="context-missing"> · 概念未覆盖</span>
          </div>
        </div>
        <div class="live-price">
          <strong :class="priceClass(displayChangeAmount)">{{ formatChartPrice(displayPrice) }}</strong>
          <span :class="priceClass(displayChangeAmount)">{{ formatSigned(displayChangeAmount) }}　{{ formatPercent(displayChangePct) }}</span>
        </div>
        <div class="quote-metric-list">
          <div v-for="item in quoteMetricItems" :key="item.label">
            <span>{{ item.label }}</span>
            <strong>{{ item.value }}</strong>
          </div>
        </div>
        <div class="quote-clock">
          <span>行情时间</span>
          <strong>{{ realtimeQuote?.quoteTime || latestHistory?.tradeDate || '--' }}</strong>
          <small>{{ viewMode === 'minute' ? `服务刷新 ${intradayFetchedAt || '--'}` : '前复权历史行情' }}</small>
        </div>
      </div>

      <header class="terminal-toolbar">
        <nav class="period-tabs" aria-label="行情周期">
          <button
            v-for="item in primaryPeriods"
            :key="item.key"
            type="button"
            :class="['period-tab', { active: isPeriodActive(item) }]"
            @click="selectPeriod(item)"
          >
            {{ item.label }}
          </button>
          <a-dropdown :trigger="['click']">
            <button type="button" :class="['period-tab', 'more-period-tab', { active: morePeriodActive }]">
              {{ morePeriodActive ? activePeriodLabel : '更多周期' }}
              <DownOutlined />
            </button>
            <template #overlay>
              <a-menu class="period-dropdown-menu" @click="selectPeriodByKey">
                <a-menu-item-group title="历史周期">
                  <a-menu-item v-for="item in extendedHistoryPeriods" :key="item.key" :class="{ selected: isPeriodActive(item) }">
                    <CheckOutlined v-if="isPeriodActive(item)" /><span v-else class="period-check-space"></span>{{ item.label }}
                  </a-menu-item>
                </a-menu-item-group>
                <a-menu-divider />
                <a-menu-item-group title="分钟周期">
                  <a-menu-item v-for="item in extendedMinutePeriods" :key="item.key" :class="{ selected: isPeriodActive(item) }">
                    <CheckOutlined v-if="isPeriodActive(item)" /><span v-else class="period-check-space"></span>{{ item.label }}
                  </a-menu-item>
                </a-menu-item-group>
              </a-menu>
            </template>
          </a-dropdown>
        </nav>
        <div class="terminal-actions">
          <div class="toolbar-group data-group">
            <a-select
              v-if="viewMode === 'history'"
              v-model:value="adjustType"
              size="small"
              class="adjust-select"
              :options="adjustOptions"
              @change="handleAdjustTypeChange"
            />
            <span class="source-badge"><i></i>公开行情</span>
            <span v-if="cacheBadgeText" class="cache-badge">{{ cacheBadgeText }}</span>
          </div>
          <div class="toolbar-group chart-group">
            <span class="toolbar-label">图形</span>
            <a-select
              v-model:value="indicatorPreset"
              size="small"
              class="indicator-preset-select"
              :options="indicatorPresetOptions"
              @change="handleIndicatorPresetChange"
            />
            <div class="chart-type-switch">
              <a-tooltip title="折线图">
                <a-button size="small" type="text" :class="{ active: activeChartType === 'line' }" @click="selectChartType('line')">
                  <LineChartOutlined />
                </a-button>
              </a-tooltip>
              <a-tooltip title="K线图">
                <a-button
                  size="small"
                  type="text"
                  :disabled="viewMode === 'history' && historyPeriod === '5d'"
                  :class="{ active: activeChartType === 'candlestick' }"
                  @click="selectChartType('candlestick')"
                >
                  <StockOutlined />
                </a-button>
              </a-tooltip>
            </div>
          </div>
          <div class="toolbar-group analysis-group">
            <span class="toolbar-label">分析</span>
            <a-tooltip title="画线分析工具">
              <a-button size="small" type="text" :class="['tool-icon', { active: drawingPanelOpen }]" @click="toggleDrawingPanel"><EditOutlined /></a-button>
            </a-tooltip>
            <a-tooltip :title="patternToolTip">
              <a-button size="small" type="text" :loading="patternLoading" :disabled="!patternSupported" :aria-pressed="patternVisible" :class="['analysis-text-button', { active: patternVisible }]" @click="togglePatternAnalysis"><RadarChartOutlined />智能形态研判</a-button>
            </a-tooltip>
            <a-tooltip title="独立模型走势研究；点击查看输入条件与接入状态">
              <a-button size="small" type="text" :aria-pressed="kronosPanelOpen" :class="['analysis-text-button', 'kronos-button', { active: kronosPanelOpen }]" @click="kronosPanelOpen = !kronosPanelOpen"><LineChartOutlined />Kronos走势推演<span class="research-badge">研究版</span></a-button>
            </a-tooltip>
            <a-tooltip title="形态历史验证">
              <a-button size="small" type="text" :disabled="!patternSupported" class="tool-icon" @click="openPatternBacktest"><ExperimentOutlined /></a-button>
            </a-tooltip>
            <a-tooltip title="形态参数版本">
              <a-button v-privilege="'quant:factor:update'" size="small" type="text" class="tool-icon" @click="openPatternConfig"><SettingOutlined /></a-button>
            </a-tooltip>
          </div>
          <div class="toolbar-group refresh-group">
            <a-tooltip :title="viewMode === 'minute' ? '刷新实时行情' : '重新加载历史数据'">
              <a-button size="small" type="text" class="tool-icon" @click="refreshActiveView"><SyncOutlined /></a-button>
            </a-tooltip>
            <a-tooltip v-if="viewMode === 'history'" title="同步1500根历史日K">
              <a-button size="small" type="text" class="tool-icon" :loading="syncing" @click="syncData"><CloudDownloadOutlined /></a-button>
            </a-tooltip>
          </div>
        </div>
      </header>

      <div class="analysis-strip">
        <div class="detail-health-strip">
          <div v-for="item in detailHealthItems" :key="item.label" :class="['detail-health-item', item.level]">
            <span>{{ item.label }}</span>
            <strong>{{ item.value }}</strong>
            <small>{{ item.tip }}</small>
          </div>
        </div>
        <div class="indicator-strip">
          <strong>{{ activePeriodLabel }}</strong>
          <span class="indicator-symbol">{{ security?.securityName || '--' }}</span>
          <span v-for="item in indicatorItems" :key="item.name" :style="{ color: item.color }">
            {{ item.name }}:{{ formatChartPrice(item.value) }}
          </span>
          <span class="indicator-count">{{ activeRows.length }} 根</span>
        </div>
      </div>
      <div v-if="viewMode === 'minute' && selectedMinuteRow" class="selected-point-strip">
        <div class="selected-point-title">
          <strong>{{ selectedMinuteTitle }}</strong>
          <span>{{ selectedMinuteIndex >= 0 ? '已锁定点位' : '最新点位，点击图表可锁定' }}</span>
        </div>
        <div class="selected-point-metrics">
          <div v-for="item in selectedMinuteMetrics" :key="item.label">
            <span>{{ item.label }}</span>
            <strong :class="item.className">{{ item.value }}</strong>
          </div>
        </div>
      </div>

      <KlineDrawingToolbar
        v-if="drawingPanelOpen"
        :state="drawingState"
        @tool-change="setDrawingTool"
        @style-change="setDrawingStyle"
        @command="handleDrawingCommand"
        @close="closeDrawingPanel"
      />
      <div v-if="drawingPanelOpen" :class="['drawing-sync-strip', drawingSaveState.status]">
        <span>{{ drawingSaveState.label }}</span>
        <small>{{ drawingSaveState.message }}</small>
      </div>

      <KlineKronosResearchPanel
        v-if="kronosPanelOpen"
        :security="security"
        :preview="kronosPreview"
        :comparison="kronosComparison"
        :snapshot="kronosSnapshot"
        :snapshots="kronosSnapshots"
        :binding="kronosBinding"
        :importing="kronosImporting"
        :import-error="kronosImportError"
        :evaluation="kronosEvaluation"
        :evaluations="kronosCurrentEvaluations"
        :evaluation-importing="kronosEvaluationImporting"
        :evaluation-error="kronosEvaluationError"
        :pattern-supported="patternSupported"
        @import-file="importKronosFile"
        @select-snapshot="selectKronosSnapshot"
        @remove-snapshot="removeKronosSnapshot"
        @import-evaluation="importKronosEvaluation"
        @select-evaluation="kronosSelectedEvaluationId = $event"
        @remove-evaluation="removeKronosEvaluation"
        @close="kronosPanelOpen = false"
        @show-pattern="showPatternFromKronos"
        @use-daily="useKronosDailyView"
      />
      <KlinePatternAnalysisPanel
        v-if="patternVisible"
        :analysis="patternAnalysis"
        :loading="patternLoading"
        :review-saving="patternReviewSaving"
        :forward-backfilling="patternForwardBackfilling"
        :review-summary="patternReviewSummary"
        :review-summary-loading="patternReviewSummaryLoading"
        :scenario-visibility="patternScenarioVisibility"
        @toggle-scenario="togglePatternScenario"
        @refresh="loadPatternAnalysis(true)"
        @convert="convertPatternToDrawings"
        @save-review="savePatternManualReview"
        @backfill-review="backfillPatternManualReview"
        @show-review-summary="loadPatternReviewSummary"
        @close="closePatternAnalysis"
      />
      <a-alert
        v-if="patternError"
        class="pattern-error"
        type="warning"
        show-icon
        :message="patternError"
      >
        <template #action><a-button size="small" @click="loadPatternAnalysis(true)">重新研判</a-button></template>
      </a-alert>

      <div v-show="viewMode === 'history'" class="chart-stage">
        <a-spin :spinning="loading && !historyRows.length">
          <div v-show="historyRows.length" ref="historyChartRef" class="kline-chart"></div>
          <a-empty v-if="!loading && !dataList.length" class="chart-empty" description="暂无历史K线，请先同步数据" />
        </a-spin>
      </div>

      <div v-show="viewMode === 'minute'" class="chart-stage">
        <a-spin :spinning="intradayLoading && !minuteRows.length">
          <div v-show="minuteRows.length" ref="minuteChartRef" class="kline-chart"></div>
          <a-empty v-if="!intradayLoading && !minuteRows.length" class="chart-empty" description="暂无当天分钟行情，请稍后刷新或检查行情服务" />
        </a-spin>
      </div>
    </section>
    <KlinePatternBacktestModal
      ref="patternBacktestModalRef"
      :security="security"
      :period="historyPeriod"
      :adjust-type="adjustType"
      @completed="handlePatternBacktestCompleted"
      @return="returnToPatternConfig"
    />
    <KlinePatternConfigModal ref="patternConfigModalRef" @validate="openDraftPatternBacktest" />
  </a-drawer>
</template>

<script setup>
  import { computed, nextTick, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref } from 'vue';
  import { Modal, message } from 'ant-design-vue';
  import { CheckOutlined, CloudDownloadOutlined, DownOutlined, EditOutlined, ExperimentOutlined, LineChartOutlined, RadarChartOutlined, SettingOutlined, StockOutlined, SyncOutlined } from '@ant-design/icons-vue';
  import * as echarts from 'echarts';
  import { quantApi } from '/@/api/business/quant/quant-api';
  import { cacheTime, readCache, writeCache } from '/@/utils/stale-cache';
  import { smartSentry } from '/@/lib/smart-sentry';
  import { useUserStore } from '/@/store/modules/system/user';
  import KlineDrawingToolbar from './kline-drawing-toolbar.vue';
  import KlinePatternAnalysisPanel from './kline-pattern-analysis-panel.vue';
  import KlinePatternBacktestModal from './kline-pattern-backtest-modal.vue';
  import KlinePatternConfigModal from './kline-pattern-config-modal.vue';
  import { createKlineDrawingManager } from './kline-drawing-manager';
  import { createPatternChartSeries, formatPatternTooltip } from './kline-pattern-series';
  import KlineKronosResearchPanel from './kline-kronos-research-panel.vue';
  import { kronosInputPreview, kronosPatternContext } from './kronos-research-state';
  import { readKronosSnapshot, bindKronosSnapshot, kronosDirectionComparison } from './kronos-offline-result';
  import { readKronosEvaluation } from './kronos-evaluation-result';

  const terminalPeriods = [
    { key: 'minute-1', label: '分时', mode: 'minute', period: '1', chartType: 'candlestick' },
    { key: 'history-day', label: '日K', mode: 'history', period: 'day', chartType: 'candlestick' },
    { key: 'history-week', label: '周K', mode: 'history', period: 'week', chartType: 'candlestick' },
    { key: 'history-month', label: '月K', mode: 'history', period: 'month', chartType: 'candlestick' },
    { key: 'history-5d', label: '5日', mode: 'history', period: '5d', chartType: 'line' },
    { key: 'history-quarter', label: '季K', mode: 'history', period: 'quarter', chartType: 'candlestick' },
    { key: 'history-year', label: '年K', mode: 'history', period: 'year', chartType: 'candlestick' },
    { key: 'minute-5', label: '5分', mode: 'minute', period: '5', chartType: 'candlestick' },
    { key: 'minute-15', label: '15分', mode: 'minute', period: '15', chartType: 'candlestick' },
    { key: 'minute-30', label: '30分', mode: 'minute', period: '30', chartType: 'candlestick' },
    { key: 'minute-60', label: '60分', mode: 'minute', period: '60', chartType: 'candlestick' },
  ];
  const primaryPeriods = terminalPeriods.filter((item) => ['minute-1', 'history-5d', 'history-day', 'history-week', 'history-month'].includes(item.key));
  const extendedHistoryPeriods = terminalPeriods.filter((item) => ['history-quarter', 'history-year'].includes(item.key));
  const extendedMinutePeriods = terminalPeriods.filter((item) => item.mode === 'minute' && item.period !== '1');
  const adjustOptions = [
    { label: '前复权', value: 'forward' },
    { label: '差值前复权', value: 'forward_additive' },
    { label: '不复权', value: 'none' },
  ];
  const maDefinitions = [
    { key: 'ma5', name: 'MA5', color: '#27a9ff' },
    { key: 'ma10', name: 'MA10', color: '#f4c20d' },
    { key: 'ma20', name: 'MA20', color: '#f044a8' },
    { key: 'ma30', name: 'MA30', color: '#13cbd3' },
    { key: 'ma60', name: 'MA60', color: '#536dfe' },
  ];
  const volumeMaDefinitions = [
    { key: 'vma5', name: 'VMA5', color: '#f4c20d' },
    { key: 'vma10', name: 'VMA10', color: '#d8dde6' },
    { key: 'vma20', name: 'VMA20', color: '#27a9ff' },
  ];
  const indicatorPresetOptions = [
    { label: '精简指标', value: 'core' },
    { label: '短线指标', value: 'short' },
    { label: '全部均线', value: 'all' },
    { label: '只看价格', value: 'price' },
  ];
  const indicatorPresetMap = {
    core: { ma: ['ma5', 'ma20', 'ma60'], vma: ['vma5', 'vma10'] },
    short: { ma: ['ma5', 'ma10', 'ma20'], vma: ['vma5'] },
    all: { ma: maDefinitions.map((item) => item.key), vma: volumeMaDefinitions.map((item) => item.key) },
    price: { ma: [], vma: [] },
  };
  const terminalColors = {
    background: '#16181d', panel: '#1b1e24', grid: '#2b3038', axis: '#848d99', text: '#d8dde6', up: '#ff3b3b', down: '#00d16f', muted: '#77808c',
  };

  const visible = ref(false);
  const security = ref();
  const viewMode = ref('history');
  const adjustType = ref('forward');
  const historyPeriod = ref('day');
  const historyChartType = ref('candlestick');
  const minutePeriod = ref('1');
  const minuteChartType = ref('candlestick');
  const indicatorPreset = ref('core');
  const dataList = ref([]);
  const realtimeQuote = ref();
  const minuteBars = ref([]);
  const selectedMinuteIndex = ref(-1);
  const marketStatus = ref('NO_DATA');
  const intradayFetchedAt = ref();
  const loading = ref(false);
  const intradayLoading = ref(false);
  const syncing = ref(false);
  const intradayRefreshing = ref(false);
  const klineCacheMeta = ref({ historySavedAt: 0, minuteSavedAt: 0, stale: false });
  const historyChartRef = ref();
  const minuteChartRef = ref();
  const pendingRealtimeRequests = new Set();
  const historicalCache = new Map();
  const pendingHistoricalRequests = new Map();
  const HISTORY_REQUEST_COUNT = 800;
  const HISTORY_CACHE_MAX_AGE = 7 * 24 * 60 * 60 * 1000;
  const MINUTE_CACHE_MAX_AGE = 10 * 60 * 1000;
  let historyChart;
  let minuteChart;
  let realtimeTimer;
  let componentActive = true;
  const userStore = useUserStore();
  const drawingPanelOpen = ref(false);
  const drawingState = ref({
    tool: 'select', style: { color: '#f4c20d', width: 2, lineType: 'solid' }, selectedId: undefined,
    count: 0, canUndo: false, canRedo: false, locked: false, visible: true, drawing: false,
  });
  const drawingSaveState = ref({ status: 'idle', label: '画线本地缓存', message: '打开画线工具后会自动加载服务器快照' });
  let drawingSaveTimer;
  let drawingRemoteContextKey = '';
  const drawingManager = createKlineDrawingManager({
    onStateChange: (state) => { drawingState.value = state; },
    onSnapshotChange: (snapshot) => scheduleSaveDrawingSnapshot(snapshot),
  });
  const patternBacktestModalRef = ref();
  const patternConfigModalRef = ref();
  const patternPanelOpen = ref(false);
  const kronosPanelOpen = ref(false);
  const kronosSnapshots = ref([]);
  const kronosSelectedId = ref('');
  const kronosImporting = ref(false);
  const kronosImportError = ref('');
  let kronosImportVersion = 0;
  const kronosEvaluations = ref([]);
  const kronosSelectedEvaluationId = ref('');
  const kronosEvaluationImporting = ref(false);
  const kronosEvaluationError = ref('');
  let kronosEvaluationImportVersion = 0;
  const historyDataContextKey = ref('');
  const patternRequestedByUser = ref(false);
  const patternLoading = ref(false);
  const patternReviewSaving = ref(false);
  const patternForwardBackfilling = ref(false);
  const patternReviewSummaryLoading = ref(false);
  const patternReviewSummary = ref();
  const patternError = ref('');
  const patternAnalysis = ref();
  const patternContextKey = ref('');
  const patternScenarioVisibility = ref({ MAIN: true, ALTERNATE: true, INVALID: true });
  let patternRequestVersion = 0;
  let patternAbortController;

  const historyRows = computed(() => buildHistoryRows(dataList.value, historyPeriod.value));
  const minuteRows = computed(() => withIndicators(addMinuteMetrics(minuteBars.value, realtimeQuote.value?.prevClose)));
  const selectedMinuteRow = computed(() => {
    const rows = minuteRows.value;
    if (!rows.length) return undefined;
    return selectedMinuteIndex.value >= 0 ? rows[selectedMinuteIndex.value] : rows[rows.length - 1];
  });
  const selectedMinuteTitle = computed(() => String(selectedMinuteRow.value?.barEnd || selectedMinuteRow.value?.time || '--').replace('T', ' '));
  const selectedMinuteMetrics = computed(() => {
    const row = selectedMinuteRow.value;
    if (!row) return [];
    return [
      { label: '价格', value: formatChartPrice(row.closePrice), className: priceClass(row.changeAmount) },
      { label: '涨跌', value: formatSigned(row.changeAmount), className: priceClass(row.changeAmount) },
      { label: '涨幅', value: formatPercent(row.changePct), className: priceClass(row.changeAmount) },
      { label: '开盘', value: formatChartPrice(row.openPrice) },
      { label: '最高', value: formatChartPrice(row.highPrice) },
      { label: '最低', value: formatChartPrice(row.lowPrice) },
      { label: '成交量', value: formatVolume(row.volume) },
      { label: '成交额', value: formatAmount(row.amount) },
    ];
  });
  const activeRows = computed(() => viewMode.value === 'history' ? historyRows.value : minuteRows.value);
  const activeRow = computed(() => activeRows.value[activeRows.value.length - 1]);
  const latestHistory = computed(() => historyRows.value[historyRows.value.length - 1]);
  const activeChartType = computed(() => viewMode.value === 'history' ? historyChartType.value : minuteChartType.value);
  const activePeriodLabel = computed(() => terminalPeriods.find((item) => isPeriodActive(item))?.label || '行情');
  const morePeriodActive = computed(() => [...extendedHistoryPeriods, ...extendedMinutePeriods].some((item) => isPeriodActive(item)));
  const patternSupported = computed(() => viewMode.value === 'history' && ['day', 'week', 'month'].includes(historyPeriod.value));
  const patternVisible = computed(() => patternRequestedByUser.value && patternPanelOpen.value);
  const patternToolTip = computed(() => patternSupported.value ? '智能形态研判' : '形态研判支持日线、周线和月线');
  const kronosInputContext = computed(() => ({
    securityId: security.value?.securityId, mode: viewMode.value, period: historyPeriod.value,
    adjustType: adjustType.value, rows: dataList.value, loading: loading.value,
    sourceMatches: historyDataContextKey.value === historyDataCacheKey(),
    cached: Boolean(klineCacheMeta.value.historySavedAt || klineCacheMeta.value.stale),
  }));
  const kronosPreview = computed(() => kronosInputPreview(kronosInputContext.value));
  const kronosSnapshot = computed(() => kronosSnapshots.value.find((item) => item.id === kronosSelectedId.value));
  const kronosBinding = computed(() => bindKronosSnapshot(kronosSnapshot.value, kronosInputContext.value));
  const kronosCurrentEvaluations = computed(() => kronosEvaluations.value.filter((item) => item.snapshotId === kronosSnapshot.value?.id));
  const kronosEvaluation = computed(() => kronosCurrentEvaluations.value.find((item) => item.id === kronosSelectedEvaluationId.value) || kronosCurrentEvaluations.value.at(-1));
  const kronosComparison = computed(() => (patternContextKey.value === currentPatternContextKey() && !patternLoading.value && !patternError.value
    ? kronosDirectionComparison(kronosSnapshot.value, patternAnalysis.value, kronosBinding.value.matched) : null) || kronosPatternContext({
    preview: kronosPreview.value, analysis: patternAnalysis.value,
    contextMatches: patternContextKey.value === currentPatternContextKey(),
    loading: patternLoading.value, failed: Boolean(patternError.value),
    hasResult: kronosBinding.value.matched,
  }));
  const displayPrice = computed(() => realtimeQuote.value?.lastPrice ?? activeRow.value?.closePrice);
  const displayChangeAmount = computed(() => {
    if (realtimeQuote.value?.changeAmount != null) return Number(realtimeQuote.value.changeAmount);
    const rows = activeRows.value;
    if (rows.length < 2) return undefined;
    return Number(rows[rows.length - 1].closePrice) - Number(rows[rows.length - 2].closePrice);
  });
  const displayChangePct = computed(() => {
    if (realtimeQuote.value?.changePct != null) return Number(realtimeQuote.value.changePct) * 100;
    const rows = activeRows.value;
    if (rows.length < 2 || !Number(rows[rows.length - 2].closePrice)) return undefined;
    return displayChangeAmount.value / Number(rows[rows.length - 2].closePrice) * 100;
  });
  const visibleMaDefinitions = computed(() => {
    const keys = indicatorPresetMap[indicatorPreset.value]?.ma || indicatorPresetMap.core.ma;
    return maDefinitions.filter((item) => keys.includes(item.key));
  });
  const visibleVolumeMaDefinitions = computed(() => {
    const keys = indicatorPresetMap[indicatorPreset.value]?.vma || indicatorPresetMap.core.vma;
    return volumeMaDefinitions.filter((item) => keys.includes(item.key));
  });
  const indicatorItems = computed(() => visibleMaDefinitions.value
    .map((item) => ({ ...item, value: activeRow.value?.[item.key] }))
    .filter((item) => Number.isFinite(Number(item.value))));
  const quoteMetricItems = computed(() => {
    const quote = realtimeQuote.value || activeRow.value || {};
    return [
      { label: '今开', value: formatChartPrice(quote.openPrice) },
      { label: '最高', value: formatChartPrice(quote.highPrice) },
      { label: '最低', value: formatChartPrice(quote.lowPrice) },
      { label: '成交量', value: formatLots(quote.volume) },
      { label: '成交额', value: formatAmount(quote.amount) },
      { label: '换手率', value: formatPercentPoint(quote.turnoverRate) },
    ];
  });
    const cacheBadgeText = computed(() => {
    const savedAt = viewMode.value === 'history' ? klineCacheMeta.value.historySavedAt : klineCacheMeta.value.minuteSavedAt;
    if (!savedAt) return '';
    return '缓存 ' + cacheTime(savedAt) + (klineCacheMeta.value.stale ? ' · 后台刷新中' : '');
  });
  const detailHealthItems = computed(() => {
    const latestDaily = latestHistory.value?.tradeDate || security.value?.latestKlineDate || '--';
    const minuteCount = minuteRows.value.length;
    const minuteTip = viewMode.value === 'minute'
      ? (minuteCount ? `已返回 ${minuteCount} 根分钟K` : '当前未返回分钟K')
      : '切到分时后自动刷新';
    const industryOk = Boolean(security.value?.industryName);
    const styleOk = Boolean(security.value?.styleTag);
    const masterStatus = security.value?.masterDataStatus || 'PENDING';
    const problem = security.value?.qualityProblemReason || security.value?.masterDataMessage || '暂无同步异常';
    return [
      { label: '最近日K', value: latestDaily, tip: security.value?.expectedLatestKlineDate ? `应有最新 ${security.value.expectedLatestKlineDate}` : '来自本地前复权日K', level: latestDaily === '--' ? 'warn' : 'ok' },
      { label: '分时状态', value: minuteCount ? '可用' : (viewMode.value === 'minute' ? '暂无' : '待刷新'), tip: minuteTip, level: minuteCount ? 'ok' : 'warn' },
      { label: '行业/风格', value: industryOk && styleOk ? '完整' : '待补齐', tip: `${security.value?.industryName || '行业缺失'} · ${security.value?.styleTag || '风格缺失'}`, level: industryOk && styleOk ? 'ok' : 'warn' },
      { label: '主数据', value: masterStatusLabel(masterStatus), tip: security.value?.masterDataMessage || '基础主数据覆盖状态', level: masterStatus === 'AVAILABLE' ? 'ok' : masterStatus === 'PARTIAL' ? 'warn' : 'bad' },
      { label: '同步异常', value: problem === '暂无同步异常' ? '无' : '有提示', tip: problem, level: problem === '暂无同步异常' ? 'ok' : 'warn' },
    ];
  });
const marketStatusMeta = computed(() => {
    const values = {
      PRE_OPEN: { label: '等待开盘', color: 'blue', dot: 'waiting' }, AUCTION_CANCELABLE: { label: '集合竞价', color: 'blue', dot: 'waiting' },
      AUCTION_LOCKED: { label: '竞价锁定', color: 'gold', dot: 'waiting' }, PRE_OPEN_WAIT: { label: '等待开盘', color: 'blue', dot: 'waiting' },
      TRADING: { label: '交易中', color: 'red', dot: 'online' }, TRADING_AM: { label: '上午交易', color: 'red', dot: 'online' },
      TRADING_PM: { label: '下午交易', color: 'red', dot: 'online' }, BREAK: { label: '午间休市', color: 'orange', dot: 'waiting' },
      LUNCH_BREAK: { label: '午间休市', color: 'orange', dot: 'waiting' }, CLOSED: { label: '已收盘', color: 'green', dot: 'closed' },
      NO_DATA: { label: '暂无数据', color: 'default', dot: 'closed' },
    };
    return values[marketStatus.value] || values.NO_DATA;
  });

  function show(row) {
    kronosEvaluationImportVersion += 1;
    kronosEvaluations.value = [];
    kronosSelectedEvaluationId.value = '';
    kronosEvaluationError.value = '';
    kronosEvaluationImporting.value = false;
    kronosImportVersion += 1;
    kronosSnapshots.value = [];
    kronosSelectedId.value = '';
    kronosImportError.value = '';
    kronosImporting.value = false;
    kronosPanelOpen.value = false;
    historyDataContextKey.value = '';
    security.value = row;
    viewMode.value = 'history';
    adjustType.value = 'forward';
    historyPeriod.value = 'day';
    historyChartType.value = 'candlestick';
    minutePeriod.value = '1';
    minuteChartType.value = 'candlestick';
    dataList.value = [];
    realtimeQuote.value = undefined;
    minuteBars.value = [];
    selectedMinuteIndex.value = -1;
    marketStatus.value = 'NO_DATA';
    intradayFetchedAt.value = undefined;
    klineCacheMeta.value = { historySavedAt: 0, minuteSavedAt: 0, stale: false };
    resetPatternAnalysis();
    visible.value = true;
    startRealtimeTimer();
    nextTick(loadAllData);
  }

  function close() {
    kronosEvaluationImportVersion += 1;
    kronosEvaluationImporting.value = false;
    kronosImportVersion += 1;
    kronosImporting.value = false;
    kronosPanelOpen.value = false;
    visible.value = false;
    if (drawingSaveTimer) clearTimeout(drawingSaveTimer);
    drawingManager.cancel();
    stopRealtimeTimer();
  }

  function historyDataCacheKey(securityId = security.value?.securityId, currentAdjustType = adjustType.value) {
    return ['pc:kline-history', securityId || 'unknown', currentAdjustType || 'forward'].join(':');
  }

  function minuteDataCacheKey(securityId = security.value?.securityId, period = minutePeriod.value) {
    return ['pc:kline-minute', securityId || 'unknown', period || '1'].join(':');
  }

  function clearPersistentCache(key) {
    try { window.localStorage.removeItem('hengce_cache:' + key); } catch (error) {}
  }

  function applyHistoryRowsFromCache(cacheKey, requestSecurityId, requestAdjustType) {
    const cached = readCache(cacheKey, HISTORY_CACHE_MAX_AGE);
    if (!cached?.data?.length) return false;
    if (security.value?.securityId !== requestSecurityId || adjustType.value !== requestAdjustType) return false;
    const rows = sortRows(cached.data);
    historicalCache.set(cacheKey.replace(/^pc:kline-history:/, ''), rows);
    dataList.value = rows;
    historyDataContextKey.value = cacheKey;
    klineCacheMeta.value = { ...klineCacheMeta.value, historySavedAt: cached.savedAt, stale: cached.stale };
    nextTick(() => { if (viewMode.value === 'history') renderHistoryChart(); });
    return true;
  }

  function applyMinuteSnapshotFromCache(cacheKey, requestSecurityId, requestPeriod) {
    const cached = readCache(cacheKey, MINUTE_CACHE_MAX_AGE);
    if (!cached?.data) return false;
    if (security.value?.securityId !== requestSecurityId || minutePeriod.value !== requestPeriod) return false;
    const snapshot = cached.data || {};
    realtimeQuote.value = snapshot.quote;
    minuteBars.value = snapshot.minuteBars || [];
    marketStatus.value = snapshot.marketStatus || 'NO_DATA';
    intradayFetchedAt.value = snapshot.fetchedAt;
    klineCacheMeta.value = { ...klineCacheMeta.value, minuteSavedAt: cached.savedAt, stale: cached.stale };
    nextTick(() => { if (viewMode.value === 'minute') renderMinuteChart(); });
    return true;
  }
  async function loadAllData() {
    await Promise.all([loadHistoricalData(), loadRealtimeData(false)]);
  }

  async function loadHistoricalData() {
    if (!security.value?.securityId) return;
    const requestSecurityId = security.value.securityId;
    const requestAdjustType = adjustType.value;
    const cacheKey = `${requestSecurityId}:${requestAdjustType}`;
    const persistentCacheKey = historyDataCacheKey(requestSecurityId, requestAdjustType);
    const cachedRows = historicalCache.get(cacheKey);
    if (cachedRows?.length) {
      dataList.value = cachedRows;
      historyDataContextKey.value = persistentCacheKey;
      await nextTick();
      if (viewMode.value === 'history') renderHistoryChart();
      return;
    }
    const hasPersistentCache = applyHistoryRowsFromCache(persistentCacheKey, requestSecurityId, requestAdjustType);
    const pending = pendingHistoricalRequests.get(cacheKey);
    if (pending) {
      await pending;
      return;
    }
    if (!hasPersistentCache) loading.value = true;
    const request = (async () => {
      try {
        const result = await quantApi.getKlines({ securityId: requestSecurityId, count: HISTORY_REQUEST_COUNT, adjustType: requestAdjustType });
        const rows = sortRows(result.data || []);
        historicalCache.set(cacheKey, rows);
        if (rows.length) writeCache(persistentCacheKey, rows);
        if (security.value?.securityId !== requestSecurityId || adjustType.value !== requestAdjustType) return;
        dataList.value = rows;
        historyDataContextKey.value = persistentCacheKey;
        klineCacheMeta.value = { ...klineCacheMeta.value, historySavedAt: 0, stale: false };
        await nextTick();
        if (viewMode.value === 'history') renderHistoryChart();
      } catch (error) {
        smartSentry.captureError(error);
      } finally {
        loading.value = false;
      }
    })();
    pendingHistoricalRequests.set(cacheKey, request);
    try {
      await request;
    } finally {
      pendingHistoricalRequests.delete(cacheKey);
    }
  }
  async function loadRealtimeData(forceRefresh = false, notify = false) {
    if (!security.value?.securityId || !['STOCK', 'ETF', 'CONVERTIBLE_BOND', 'INDEX'].includes(security.value.securityType)) return;
    const requestSecurityId = security.value.securityId;
    const requestPeriod = minutePeriod.value;
    const requestKey = `${requestSecurityId}:${requestPeriod}`;
    const persistentCacheKey = minuteDataCacheKey(requestSecurityId, requestPeriod);
    if (pendingRealtimeRequests.has(requestKey)) return;
    pendingRealtimeRequests.add(requestKey);
    const hasPersistentCache = !forceRefresh && applyMinuteSnapshotFromCache(persistentCacheKey, requestSecurityId, requestPeriod);
    if (!hasPersistentCache && !minuteBars.value.length) intradayLoading.value = true;
    try {
      const result = await quantApi.getRealtimeSnapshot(requestSecurityId, requestPeriod, forceRefresh);
      if (security.value?.securityId !== requestSecurityId || minutePeriod.value !== requestPeriod) return;
      const snapshot = result.data || {};
      const nextBars = snapshot.minuteBars || [];
      if (nextBars.length || snapshot.quote?.lastPrice != null || (!minuteBars.value.length && realtimeQuote.value?.lastPrice == null)) {
        realtimeQuote.value = snapshot.quote;
        minuteBars.value = nextBars;
        if (selectedMinuteIndex.value >= nextBars.length) selectedMinuteIndex.value = nextBars.length - 1;
        marketStatus.value = snapshot.marketStatus || 'NO_DATA';
        intradayFetchedAt.value = snapshot.fetchedAt;
        if (nextBars.length || snapshot.quote?.lastPrice != null) writeCache(persistentCacheKey, snapshot);
        klineCacheMeta.value = { ...klineCacheMeta.value, minuteSavedAt: 0, stale: false };
      }
      await nextTick();
      if (viewMode.value === 'minute') renderMinuteChart();
      if (notify) message.success('实时行情已刷新');
    } catch (error) {
      smartSentry.captureError(error);
    } finally {
      pendingRealtimeRequests.delete(requestKey);
      if (security.value?.securityId === requestSecurityId && minutePeriod.value === requestPeriod) intradayLoading.value = false;
    }
  }

  async function syncData() {
    syncing.value = true;
    try {
      const result = await quantApi.syncKlines({ securityId: security.value.securityId, count: 1500, adjustType: adjustType.value });
      const text = result.msg || '历史日K同步完成';
      text.includes('滞后') || text.includes('注意') ? message.warning(text, 6) : message.success(text);
      historicalCache.delete([security.value?.securityId, adjustType.value].join(':'));
      clearPersistentCache(historyDataCacheKey());
      await loadHistoricalData();
    } catch (error) {
      smartSentry.captureError(error);
    } finally {
      syncing.value = false;
    }
  }

  async function refreshActiveView() {
    if (viewMode.value === 'history') {
      historicalCache.delete([security.value?.securityId, adjustType.value].join(':'));
      clearPersistentCache(historyDataCacheKey());
      return loadHistoricalData();
    }
    if (intradayRefreshing.value) return;
    intradayRefreshing.value = true;
    try {
      await loadRealtimeData(false, true);
    } finally {
      intradayRefreshing.value = false;
    }
  }

  function isPeriodActive(item) {
    return item.mode === viewMode.value && item.period === (item.mode === 'history' ? historyPeriod.value : minutePeriod.value);
  }

  function selectPeriodByKey({ key }) {
    const item = terminalPeriods.find((period) => period.key === key);
    if (item) selectPeriod(item);
  }

  async function selectPeriod(item) {
    resetPatternAnalysis();
    viewMode.value = item.mode;
    if (item.mode === 'history') {
      historyPeriod.value = item.period;
      historyChartType.value = item.chartType;
      await nextTick();
      renderHistoryChart();
      return;
    }
    const changed = minutePeriod.value !== item.period;
    minutePeriod.value = item.period;
    minuteChartType.value = item.chartType;
    selectedMinuteIndex.value = -1;
    await nextTick();
    if (changed) await loadRealtimeData(false);
    else renderMinuteChart();
  }

  async function selectChartType(type) {
    if (viewMode.value === 'history') {
      if (historyPeriod.value === '5d' && type === 'candlestick') return;
      historyChartType.value = type;
      await nextTick();
      renderHistoryChart();
    } else {
      minuteChartType.value = type;
      await nextTick();
      renderMinuteChart();
    }
  }

  async function handleIndicatorPresetChange() {
    await nextTick();
    if (viewMode.value === 'history') renderHistoryChart();
    else renderMinuteChart();
  }

  function openPatternBacktest() {
    if (!patternSupported.value) return;
    patternBacktestModalRef.value?.open();
  }

  function openPatternConfig() {
    patternConfigModalRef.value?.open();
  }

  function openDraftPatternBacktest(record) {
    patternBacktestModalRef.value?.open(record.versionId, record.versionName);
  }

  function handlePatternBacktestCompleted(payload) {
    if (payload?.versionId) patternConfigModalRef.value?.refresh();
  }

  function returnToPatternConfig() {
    patternConfigModalRef.value?.open();
  }
  function currentPatternContextKey() {
    return [security.value?.securityId || 'unknown', historyPeriod.value, adjustType.value].join(':');
  }

  function resetPatternAnalysis() {
    patternRequestVersion += 1;
    patternAbortController?.abort();
    patternAbortController = undefined;
    patternLoading.value = false;
    patternRequestedByUser.value = false;
    patternPanelOpen.value = false;
    patternAnalysis.value = undefined;
    patternError.value = '';
    patternContextKey.value = '';
    patternScenarioVisibility.value = { MAIN: true, ALTERNATE: true, INVALID: true };
  }

  async function handleAdjustTypeChange() {
    resetPatternAnalysis();
    await loadHistoricalData();
  }

  async function togglePatternAnalysis() {
    if (!patternSupported.value) return;
    if (patternVisible.value && patternContextKey.value === currentPatternContextKey()) {
      closePatternAnalysis();
      return;
    }
    patternRequestedByUser.value = true;
    await loadPatternAnalysis(false);
  }

  async function showPatternFromKronos() {
    if (!patternSupported.value) return;
    patternRequestedByUser.value = true;
    await loadPatternAnalysis(false);
  }

  async function importKronosFile(file) {
    if (kronosImporting.value) return;
    const version = ++kronosImportVersion;
    kronosImportError.value = '';
    kronosImporting.value = true;
    try {
      if (file.size > 8 * 1024 * 1024) throw new Error('离线文件超过8MiB，请检查导出内容。');
      const text = await file.text();
      if (version !== kronosImportVersion || !visible.value) return;
      const snapshot = readKronosSnapshot(text.replace(/^\uFEFF/, ''));
      if (String(snapshot.request.security_id) !== String(security.value?.securityId)) throw new Error('文件属于另一标的，请打开对应K线后导入。');
      if (!kronosSnapshots.value.some((item) => item.id === snapshot.id)) {
        if (kronosSnapshots.value.length >= 5) throw new Error('本页已暂存5份研究结果，请先移除一份；原始文件不受影响。');
        kronosSnapshots.value = [...kronosSnapshots.value, snapshot];
      }
      selectKronosSnapshot(snapshot.id);
    } catch (error) {
      if (version === kronosImportVersion) kronosImportError.value = error?.message || '研究文件校验失败，已保留原结果。';
    } finally {
      if (version === kronosImportVersion) kronosImporting.value = false;
    }
  }

  function removeKronosSnapshot(id) {
    kronosEvaluations.value = kronosEvaluations.value.filter((item) => item.snapshotId !== id);
    kronosSnapshots.value = kronosSnapshots.value.filter((item) => item.id !== id);
    if (kronosSelectedId.value === id) selectKronosSnapshot(kronosSnapshots.value.at(-1)?.id || '');
  }

  function selectKronosSnapshot(id) {
    if (id && !kronosSnapshots.value.some((item) => item.id === id)) return;
    if (kronosSelectedId.value !== id) {
      kronosEvaluationImportVersion += 1;
      kronosEvaluationImporting.value = false;
      kronosEvaluationError.value = '';
      kronosSelectedEvaluationId.value = '';
    }
    kronosSelectedId.value = id;
  }

  async function importKronosEvaluation(file) {
    if (kronosEvaluationImporting.value || !kronosSnapshot.value) return;
    const snapshot = kronosSnapshot.value, version = ++kronosEvaluationImportVersion;
    kronosEvaluationImporting.value = true;
    kronosEvaluationError.value = '';
    try {
      if (file.size > 8 * 1024 * 1024) throw new Error('评价报告超过8MiB，请检查导出内容。');
      const text = await file.text();
      if (version !== kronosEvaluationImportVersion || !visible.value) return;
      if (kronosSnapshot.value?.id !== snapshot.id) throw new Error('所选预测已切换，请重新导入对应评价。');
      const evaluation = readKronosEvaluation(text.replace(/^\uFEFF/, ''), snapshot);
      if (!kronosEvaluations.value.some((item) => item.id === evaluation.id)) {
        if (kronosEvaluations.value.length >= 10) throw new Error('本页已暂存10份评价，请先移除一份。');
        kronosEvaluations.value = [...kronosEvaluations.value, evaluation];
      }
      kronosSelectedEvaluationId.value = evaluation.id;
    } catch (error) {
      if (version === kronosEvaluationImportVersion) kronosEvaluationError.value = `${error?.message || '评价报告校验失败'}；已保留原有效评价。`;
    } finally {
      if (version === kronosEvaluationImportVersion) kronosEvaluationImporting.value = false;
    }
  }

  function removeKronosEvaluation(id) {
    kronosEvaluations.value = kronosEvaluations.value.filter((item) => item.id !== id);
    if (kronosSelectedEvaluationId.value === id) kronosSelectedEvaluationId.value = '';
  }

  async function useKronosDailyView() {
    if (adjustType.value !== 'forward') {
      adjustType.value = 'forward';
      await handleAdjustTypeChange();
    }
    await selectPeriod(terminalPeriods.find((item) => item.key === 'history-day'));
  }

  async function loadPatternAnalysis(force = false) {
    if (!patternRequestedByUser.value || !patternSupported.value || !security.value?.securityId || (patternLoading.value && !force)) return;
    const contextKey = currentPatternContextKey();
    if (!force && patternAnalysis.value && patternContextKey.value === contextKey) {
      patternPanelOpen.value = true;
      nextTick(renderHistoryChart);
      return;
    }
    const currentRequestVersion = ++patternRequestVersion;
    const requestSecurityId = security.value.securityId;
    const requestPeriod = historyPeriod.value;
    const requestAdjustType = adjustType.value;
    patternAbortController?.abort();
    const requestController = new AbortController();
    patternAbortController = requestController;
    patternLoading.value = true;
    patternError.value = '';
    try {
      const result = await quantApi.analyzeKlinePattern(
        { securityId: requestSecurityId, adjustType: requestAdjustType, period: requestPeriod, count: 600 },
        { signal: requestController.signal },
      );
      if (currentRequestVersion !== patternRequestVersion || currentPatternContextKey() !== contextKey) return;
      patternAnalysis.value = result.data;
      if (result.data?.industryName || result.data?.conceptNames) {
        security.value = {
          ...security.value,
          industryName: result.data.industryName || security.value.industryName,
          conceptNames: result.data.conceptNames || security.value.conceptNames,
        };
      }
      patternContextKey.value = contextKey;
      patternScenarioVisibility.value = { MAIN: true, ALTERNATE: true, INVALID: true };
      patternPanelOpen.value = true;
      if (result.data?.status === 'INSUFFICIENT_DATA') message.warning(result.data.summary || '历史K线不足，无法完成形态研判');
      await nextTick();
      renderHistoryChart();
    } catch (error) {
      if (currentRequestVersion !== patternRequestVersion || error?.code === 'ERR_CANCELED' || requestController.signal.aborted) return;
      const timeout = error?.code === 'ECONNABORTED' || String(error?.message || '').includes('timeout');
      const reason = error?.response?.data?.msg || error?.data?.msg || error?.msg;
      patternError.value = timeout
        ? '形态研判超过20秒已停止。当前数据源可能不可用，请确认本地K线已同步后重试。'
        : (reason || '形态研判暂时失败，已保留上一份结果。');
      if (!patternAnalysis.value) {
        patternRequestedByUser.value = false;
        patternPanelOpen.value = false;
      }
      smartSentry.captureError(error);
    } finally {
      if (currentRequestVersion === patternRequestVersion) patternLoading.value = false;
      if (patternAbortController === requestController) patternAbortController = undefined;
    }
  }

  function closePatternAnalysis() {
    patternRequestVersion += 1;
    patternAbortController?.abort();
    patternAbortController = undefined;
    patternLoading.value = false;
    patternRequestedByUser.value = false;
    patternPanelOpen.value = false;
    nextTick(() => { renderHistoryChart(); resizeCharts(); });
  }

  function togglePatternScenario(code) {
    patternScenarioVisibility.value = { ...patternScenarioVisibility.value, [code]: patternScenarioVisibility.value[code] === false };
    renderHistoryChart();
  }

  function convertPatternToDrawings() {
    const analysis = patternAnalysis.value;
    const rows = historyRows.value;
    if (!analysis?.scenarios?.length || !rows.length) return;
    const axisLabels = appendHistoryProjectionSpace(rows.map((item) => item.periodLabel || item.tradeDate), historyPeriod.value);
    const items = analysis.scenarios
      .filter((scenario) => patternScenarioVisibility.value[scenario.code] !== false)
      .map((scenario) => ({
        type: 'polyline',
        style: { color: scenario.color, width: scenario.code === 'MAIN' ? 2 : 1, lineType: scenario.code === 'INVALID' ? 'dashed' : 'solid' },
        points: (scenario.points || []).map((point) => patternPointToDrawingPoint(point, analysis, rows, axisLabels)).filter(Boolean),
      }))
      .filter((item) => item.points.length >= 2);
    if (analysis.confirmationPrice != null) items.push({ type: 'horizontal', points: [{ index: rows.length - 1, xKey: axisLabels[rows.length - 1], price: Number(analysis.confirmationPrice) }], style: { color: '#f4c20d', width: 1, lineType: 'dashed' } });
    if (analysis.invalidationPrice != null) items.push({ type: 'horizontal', points: [{ index: rows.length - 1, xKey: axisLabels[rows.length - 1], price: Number(analysis.invalidationPrice) }], style: { color: '#ff4d4f', width: 1, lineType: 'dashed' } });
    const count = drawingManager.importDrawings(items);
    if (count) {
      drawingPanelOpen.value = true;
      drawingManager.setTool('select');
      message.success('已转为 ' + count + ' 个可编辑画线');
      nextTick(resizeCharts);
    }
  }

  async function savePatternManualReview() {
    if (!security.value?.securityId || !patternAnalysis.value || patternReviewSaving.value) return;
    patternReviewSaving.value = true;
    try {
      const response = await quantApi.saveKlinePatternManualReview({
        securityId: security.value.securityId,
        symbol: security.value.symbol,
        securityName: security.value.securityName,
        securityType: security.value.securityType,
        period: historyPeriod.value,
        adjustType: adjustType.value,
        analysisDate: patternAnalysis.value.latestTradeDate || latestHistory.value?.tradeDate,
        reviewAction: patternAnalysis.value.reviewConclusion === 'RISK' ? 'WATCH' : 'TRACK',
        reviewNote: patternAnalysis.value.reviewConclusionLabel || 'K线智能形态研判留痕',
        analysis: patternAnalysis.value,
      });
      const data = response?.data || {};
      if (data.storageAvailable === false) {
        message.warning(data.message || 'K线形态复核留痕暂不可用，请先执行相关SQL');
      } else {
        message.success(data.message || '已保存K线形态复核留痕');
      }
    } catch (error) {
      message.error('保存K线形态复核留痕失败');
      smartSentry.captureError(error);
    } finally {
      patternReviewSaving.value = false;
    }
  }

  async function backfillPatternManualReview() {
    if (patternForwardBackfilling.value) return;
    patternForwardBackfilling.value = true;
    try {
      const response = await quantApi.backfillKlinePatternManualReview(100);
      const data = response?.data || {};
      if (data.storageAvailable === false) {
        message.warning(data.message || 'K线形态复核前向字段暂不可用，请先执行相关SQL');
      } else {
        message.success(data.message || `已回填${data.updatedCount || 0}条K线形态复核表现`);
        if ((data.notes || []).length) message.info(data.notes[0]);
      }
    } catch (error) {
      message.error('回填K线形态复核表现失败');
      smartSentry.captureError(error);
    } finally {
      patternForwardBackfilling.value = false;
    }
  }

  async function loadPatternReviewSummary(filter = {}) {
    if (patternReviewSummaryLoading.value) return;
    patternReviewSummaryLoading.value = true;
    try {
      const response = await quantApi.getKlinePatternManualReviewSummary({ limit: 500, ...filter });
      patternReviewSummary.value = response?.data || {};
    } catch (error) {
      patternReviewSummary.value = { storageAvailable: false, note: '读取历史跟踪结果失败' };
      smartSentry.captureError(error);
    } finally {
      patternReviewSummaryLoading.value = false;
    }
  }

  function patternPointToDrawingPoint(point, analysis, rows, axisLabels) {
    let index;
    if (Number(point.futureBars) > 0) index = Math.min(axisLabels.length - 1, rows.length - 1 + Number(point.futureBars));
    else if (point.tradeDate) index = rows.findIndex((row) => String(row.tradeDate) === String(point.tradeDate));
    if (!(index >= 0) && Number.isFinite(Number(point.barIndex)) && Number.isFinite(Number(analysis.sampleSize))) index = rows.length - Number(analysis.sampleSize) + Number(point.barIndex);
    if (!(index >= 0)) index = rows.length - 1;
    index = Math.max(0, Math.min(axisLabels.length - 1, index));
    return { index, xKey: axisLabels[index], price: Number(point.price) };
  }

  function toggleDrawingPanel() {
    drawingPanelOpen.value = !drawingPanelOpen.value;
    if (!drawingPanelOpen.value) drawingManager.setTool('select');
    nextTick(() => {
      resizeCharts();
      drawingManager.render();
    });
  }

  function closeDrawingPanel() {
    drawingPanelOpen.value = false;
    drawingManager.setTool('select');
    nextTick(resizeCharts);
  }

  function setDrawingTool(tool) {
    drawingManager.setTool(tool);
  }

  function setDrawingStyle(style) {
    drawingManager.setStyle(style);
  }

  function handleDrawingCommand(command) {
    if (command === 'undo') drawingManager.undo();
    if (command === 'redo') drawingManager.redo();
    if (command === 'lock') drawingManager.toggleLock();
    if (command === 'visibility') drawingManager.toggleVisibility();
    if (command === 'delete') drawingManager.deleteSelected();
    if (command === 'clear') {
      Modal.confirm({
        title: '清空当前周期画线？',
        content: '只会清空 ' + (security.value?.securityName || '当前标的') + ' 的' + activePeriodLabel.value + '画线，其他周期不受影响。',
        okText: '清空',
        okType: 'danger',
        cancelText: '取消',
        onOk: () => drawingManager.clear(),
      });
    }
  }

  function drawingContext(mode = viewMode.value, period = mode === 'history' ? historyPeriod.value : minutePeriod.value) {
    if (!security.value?.securityId) return undefined;
    return {
      securityId: security.value.securityId,
      chartMode: mode,
      period,
      adjustType: mode === 'history' ? adjustType.value : 'realtime',
    };
  }

  function drawingContextKey(context) {
    if (!context) return '';
    return [context.securityId, context.chartMode, context.period, context.adjustType].join(':');
  }

  function drawingStorageKey(mode, period) {
    const employeeId = userStore.employeeId || 'anonymous';
    const context = drawingContext(mode, period);
    return ['hengce:kline-drawings:v1', employeeId, context?.securityId || 'unknown', context?.chartMode || mode, context?.period || period, context?.adjustType || 'forward'].join(':');
  }

  function attachDrawingChart(chartInstance, labels, mode, period) {
    const context = drawingContext(mode, period);
    drawingManager.attach(chartInstance, { labels, storageKey: drawingStorageKey(mode, period) });
    loadServerDrawingSnapshot(context);
  }

  async function loadServerDrawingSnapshot(context) {
    const key = drawingContextKey(context);
    if (!key || drawingRemoteContextKey === key) return;
    drawingRemoteContextKey = key;
    drawingSaveState.value = { status: 'loading', label: '正在加载画线', message: '优先读取服务器保存的标注，本地缓存作为兜底' };
    try {
      const response = await quantApi.getKlineDrawing(context);
      if (drawingContextKey(drawingContext()) !== key) return;
      const payloadJson = response?.data?.payloadJson;
      if (payloadJson) {
        drawingManager.replaceSnapshot(JSON.parse(payloadJson));
        drawingSaveState.value = { status: 'synced', label: '画线已同步', message: `服务器快照 ${response.data.drawingCount || 0} 个标注` };
      } else {
        drawingSaveState.value = { status: 'idle', label: '使用本地画线', message: '服务器暂无快照，新画线会自动保存' };
      }
    } catch (error) {
      smartSentry.captureError(error);
      drawingSaveState.value = { status: 'local', label: '画线本地暂存', message: '服务器快照加载失败，当前使用浏览器本地缓存' };
    }
  }

  function scheduleSaveDrawingSnapshot(snapshot) {
    const context = drawingContext();
    if (!context) return;
    const key = drawingContextKey(context);
    if (drawingSaveTimer) clearTimeout(drawingSaveTimer);
    drawingSaveState.value = { status: 'saving', label: '画线待保存', message: '正在准备同步到服务器' };
    drawingSaveTimer = setTimeout(() => saveDrawingSnapshot(context, key, snapshot), 800);
  }

  async function saveDrawingSnapshot(context, key, snapshot) {
    try {
      const drawingCount = Array.isArray(snapshot?.drawings) ? snapshot.drawings.length : 0;
      if (!drawingCount && !snapshot?.locked && !snapshot?.hidden) {
        await quantApi.deleteKlineDrawing(context);
        if (drawingContextKey(drawingContext()) === key) drawingSaveState.value = { status: 'synced', label: '画线已清空', message: '服务器快照已删除' };
        return;
      }
      const payloadJson = JSON.stringify(snapshot || { version: 1, drawings: [] });
      await quantApi.saveKlineDrawing({
        ...context,
        drawingCount,
        lockedFlag: Boolean(snapshot?.locked),
        hiddenFlag: Boolean(snapshot?.hidden),
        payloadJson,
      });
      if (drawingContextKey(drawingContext()) === key) drawingSaveState.value = { status: 'synced', label: '画线已同步', message: `${drawingCount} 个标注已保存到服务器` };
    } catch (error) {
      smartSentry.captureError(error);
      if (drawingContextKey(drawingContext()) === key) drawingSaveState.value = { status: 'local', label: '画线本地暂存', message: '服务器保存失败，已保留在本地缓存' };
    }
  }

  function handleMinuteChartClick(params) {
    if (viewMode.value !== 'minute') return;
    const index = Number(params?.dataIndex);
    if (!Number.isInteger(index) || index < 0 || index >= minuteRows.value.length) return;
    selectedMinuteIndex.value = index;
  }

  function bindMinuteChartSelection() {
    if (!minuteChart) return;
    minuteChart.off('click', handleMinuteChartClick);
    minuteChart.on('click', handleMinuteChartClick);
  }

  function renderHistoryChart() {
    const rows = historyRows.value;
    if (!historyChartRef.value || !rows.length) return;
    if (!historyChart || historyChart.getDom() !== historyChartRef.value) {
      historyChart?.dispose();
      historyChart = echarts.init(historyChartRef.value);
    }
    const dates = rows.map((item) => item.periodLabel || item.tradeDate);
    const axisDates = patternVisible.value ? appendHistoryProjectionSpace(dates, historyPeriod.value) : [...dates];
    const lineMode = historyChartType.value === 'line' || historyPeriod.value === '5d';
    const priceName = lineMode ? '收盘价' : `${activePeriodLabel.value}K线`;
    const visibleLimit = { day: 180, week: 130, month: 100, quarter: 80, year: 30, '5d': 5 }[historyPeriod.value] || 180;
    const start = rows.length > visibleLimit ? (rows.length - visibleLimit) / axisDates.length * 100 : 0;
    const priceSeries = lineMode ? createPriceLine(priceName, rows) : createCandlestick(priceName, rows);
    const patternSeries = patternVisible.value ? createPatternChartSeries(patternAnalysis.value, rows, axisDates, patternScenarioVisibility.value) : [];
    priceSeries.markLine = createLastPriceMark(rows);
    if (!lineMode) priceSeries.markPoint = createHighLowMarks(rows);
    historyChart.setOption({
      ...baseChartOption(),
      legend: createLegend([priceName, ...visibleMaDefinitions.value.map((item) => item.name), '成交量', ...visibleVolumeMaDefinitions.value.map((item) => item.name)]),
      grid: createGrids(62, 68),
      xAxis: createCategoryAxes(axisDates, (value) => formatHistoryAxis(value)),
      yAxis: createHistoryAxes(),
      dataZoom: createDataZoom(start),
      tooltip: createTooltip((params) => formatHistoryTooltip(params, rows)),
      series: [
        priceSeries,
        ...createMaSeries(rows, visibleMaDefinitions.value),
        createVolumeSeries(rows, 1),
        ...createVolumeMaSeries(rows, visibleVolumeMaDefinitions.value, 1, 1),
        ...patternSeries,
      ],
    }, true, true);
    historyChart.resize();
    attachDrawingChart(historyChart, axisDates, 'history', historyPeriod.value);
  }

  function appendHistoryProjectionSpace(values, period) {
    // 保证 T+5/T+10/T+20 三档条件路径都有独立的横轴位置。
    const count = { day: 24, week: 24, month: 24, quarter: 20, year: 20 }[period] || 0;
    if (!count || !values.length) return [...values];
    const result = [...values];
    const last = String(values[values.length - 1] || '');
    if (period === 'quarter') {
      const matched = last.match(/^(\d{4})-Q([1-4])$/);
      if (!matched) return result;
      let year = Number(matched[1]);
      let quarter = Number(matched[2]);
      for (let index = 0; index < count; index += 1) {
        quarter += 1;
        if (quarter > 4) { quarter = 1; year += 1; }
        result.push(`${year}-Q${quarter}`);
      }
      return result;
    }
    if (period === 'year') {
      const year = Number(last.slice(0, 4));
      for (let index = 1; index <= count; index += 1) result.push(String(year + index));
      return result;
    }
    const date = new Date(`${last.length === 7 ? `${last}-01` : last}T00:00:00`);
    if (Number.isNaN(date.getTime())) return result;
    if (period === 'month') {
      for (let index = 0; index < count; index += 1) {
        date.setMonth(date.getMonth() + 1, 1);
        result.push(`${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}`);
      }
      return result;
    }
    const dayStep = period === 'week' ? 7 : 1;
    while (result.length < values.length + count) {
      date.setDate(date.getDate() + dayStep);
      if (period === 'day' && (date.getDay() === 0 || date.getDay() === 6)) continue;
      result.push(formatDateKey(date));
    }
    return result;
  }

  function formatDateKey(date) {
    return [date.getFullYear(), String(date.getMonth() + 1).padStart(2, '0'), String(date.getDate()).padStart(2, '0')].join('-');
  }

  function renderMinuteChart() {
    const rows = minuteRows.value;
    if (!minuteChartRef.value || !rows.length) return;
    if (!minuteChart || minuteChart.getDom() !== minuteChartRef.value) {
      minuteChart?.dispose();
      minuteChart = echarts.init(minuteChartRef.value);
    }
    const labels = formatMinuteAxisLabels(rows);
    const lineMode = minuteChartType.value === 'line';
    const priceName = lineMode ? '价格' : `${minutePeriod.value}分钟K`;
    const start = !lineMode && minutePeriod.value !== '60' && rows.length > 140 ? (rows.length - 140) / rows.length * 100 : 0;
    const bounds = calculateMinuteBounds(rows, realtimeQuote.value?.prevClose);
    const priceSeries = lineMode ? createPriceLine(priceName, rows) : createCandlestick(priceName, rows);
    priceSeries.markLine = createMinutePriceMarks(rows, realtimeQuote.value?.prevClose);
    if (!lineMode) priceSeries.markPoint = createHighLowMarks(rows);
    const mainSeries = lineMode
      ? [priceSeries, createAveragePriceSeries(rows)]
      : [priceSeries, ...createMaSeries(rows, visibleMaDefinitions.value)];
    minuteChart.setOption({
      ...baseChartOption(),
      legend: createLegend([...mainSeries.map((item) => item.name), '成交量', ...visibleVolumeMaDefinitions.value.map((item) => item.name)]),
      grid: createGrids(64, 72),
      xAxis: createCategoryAxes(labels, (value, index) => createMinuteLabelInterval(labels)(index, value) ? value : ''),
      yAxis: createMinuteAxes(bounds),
      dataZoom: createDataZoom(start),
      tooltip: createTooltip((params) => formatMinuteTooltip(params, rows)),
      series: [...mainSeries, createVolumeSeries(rows, 2), ...createVolumeMaSeries(rows, visibleVolumeMaDefinitions.value, 1, 2)],
    }, true, true);
    if (selectedMinuteIndex.value >= rows.length) selectedMinuteIndex.value = rows.length - 1;
    bindMinuteChartSelection();
    minuteChart.resize();
    attachDrawingChart(minuteChart, labels, 'minute', minutePeriod.value);
  }

  function baseChartOption() {
    return {
      animation: false,
      backgroundColor: terminalColors.background,
      textStyle: { color: terminalColors.text, fontFamily: 'Arial, Microsoft YaHei, sans-serif' },
      axisPointer: {
        link: [{ xAxisIndex: 'all' }],
        snap: true,
        label: {
          show: true,
          margin: 6,
          padding: [3, 7],
          borderRadius: 4,
          backgroundColor: '#0f1720',
          color: '#dbe6f3',
          borderColor: '#405061',
          borderWidth: 1,
          fontSize: 11,
        },
        lineStyle: { color: 'rgba(219,230,243,.68)', width: 1, type: 'dashed' },
      },
    };
  }

  function createLegend(data) {
    return { data, top: 8, left: 12, itemWidth: 16, itemHeight: 8, textStyle: { color: '#b9c0ca', fontSize: 11 }, inactiveColor: '#4d5561' };
  }

  function createGrids(left, right) {
    return [
      { left, right, top: 48, height: '57%' },
      { left, right, top: '70%', height: '20%' },
    ];
  }

  function createCategoryAxes(labels, formatter) {
    const common = {
      type: 'category', data: labels, boundaryGap: true,
      axisLine: { lineStyle: { color: '#3a4049' } }, axisTick: { show: false },
      axisPointer: {
        snap: true,
        lineStyle: { color: 'rgba(219,230,243,.68)', width: 1, type: 'dashed' },
        label: { backgroundColor: '#0f1720', color: '#dbe6f3', borderColor: '#405061', borderWidth: 1 },
      },
    };
    return [
      { ...common, axisLabel: { show: false } },
      { ...common, gridIndex: 1, axisLabel: { color: terminalColors.axis, fontSize: 11, hideOverlap: true, formatter } },
    ];
  }

  function createHistoryAxes() {
    return [
      { type: 'value', scale: true, position: 'right', axisLabel: { color: '#ff5a5f', formatter: formatAxisPrice }, axisLine: { show: true, lineStyle: { color: '#3a4049' } }, splitLine: { lineStyle: { color: terminalColors.grid } } },
      { type: 'value', scale: true, gridIndex: 1, position: 'right', splitNumber: 3, axisLabel: { color: terminalColors.axis, formatter: formatCompact }, axisLine: { show: true, lineStyle: { color: '#3a4049' } }, splitLine: { lineStyle: { color: terminalColors.grid } } },
    ];
  }

  function createMinuteAxes(bounds) {
    return [
      { type: 'value', scale: true, min: bounds.min, max: bounds.max, position: 'left', axisLabel: { color: terminalColors.axis, formatter: formatAxisPrice }, splitLine: { lineStyle: { color: terminalColors.grid } } },
      { type: 'value', min: -bounds.percent, max: bounds.percent, position: 'right', axisLabel: { color: (value) => Number(value) > 0 ? terminalColors.up : Number(value) < 0 ? terminalColors.down : terminalColors.text, formatter: (value) => `${Number(value).toFixed(2)}%` }, splitLine: { show: false } },
      { type: 'value', scale: true, gridIndex: 1, position: 'right', splitNumber: 3, axisLabel: { color: terminalColors.axis, formatter: formatCompact }, splitLine: { lineStyle: { color: terminalColors.grid } } },
    ];
  }

  function createDataZoom(start) {
    return [
      { type: 'inside', xAxisIndex: [0, 1], start, end: 100 },
      { type: 'slider', xAxisIndex: [0, 1], bottom: 3, height: 16, start, end: 100, borderColor: '#343a43', backgroundColor: '#20242b', fillerColor: 'rgba(39,169,255,.14)', handleStyle: { color: '#697583' }, textStyle: { color: '#727b87' } },
    ];
  }

  function createTooltip(formatter) {
    return {
      trigger: 'axis',
      confine: true,
      transitionDuration: 0,
      axisPointer: {
        type: 'cross',
        snap: true,
        crossStyle: { color: 'rgba(219,230,243,.72)', width: 1, type: 'dashed' },
        lineStyle: { color: 'rgba(219,230,243,.72)', width: 1, type: 'dashed' },
        label: { backgroundColor: '#101820', borderColor: '#425061', borderWidth: 1, color: '#e8eef7', padding: [3, 7] },
      },
      backgroundColor: 'rgba(11,15,20,.98)',
      borderColor: 'rgba(76,91,110,.95)',
      borderWidth: 1,
      padding: 0,
      textStyle: { color: '#e4e8ee', fontSize: 12 },
      extraCssText: 'border-radius:10px;box-shadow:0 12px 34px rgba(0,0,0,.45);backdrop-filter:blur(8px);',
      formatter,
    };
  }

  function createPriceLine(name, rows) {
    return { name, type: 'line', data: rows.map((item) => item.closePrice), showSymbol: rows.length <= 10, symbolSize: 6, connectNulls: false, lineStyle: { width: 1.8, color: '#27a9ff' }, itemStyle: { color: '#27a9ff' } };
  }

  function createCandlestick(name, rows) {
    return { name, type: 'candlestick', data: rows.map((item) => [item.openPrice, item.closePrice, item.lowPrice, item.highPrice]), itemStyle: { color: terminalColors.up, color0: terminalColors.down, borderColor: terminalColors.up, borderColor0: terminalColors.down } };
  }

  function createMaSeries(rows, definitions) {
    return definitions.map((item) => ({ name: item.name, type: 'line', data: rows.map((row) => row[item.key]), showSymbol: false, connectNulls: false, lineStyle: { width: 1.1, color: item.color }, itemStyle: { color: item.color }, emphasis: { disabled: true } }));
  }

  function createAveragePriceSeries(rows) {
    return { name: '均价', type: 'line', data: rows.map((item) => item.averagePrice), showSymbol: false, connectNulls: false, lineStyle: { width: 1.25, color: '#f0a83b' }, itemStyle: { color: '#f0a83b' } };
  }

  function createVolumeSeries(rows, yAxisIndex) {
    return {
      name: '成交量', type: 'bar', xAxisIndex: 1, yAxisIndex, barMinWidth: 1, barMaxWidth: 12, barMinHeight: 2,
      barGap: '5%', data: rows.map((item) => item.volume),
      itemStyle: { color: (params) => Number(rows[params.dataIndex]?.closePrice) >= Number(rows[params.dataIndex]?.openPrice) ? terminalColors.up : terminalColors.down },
    };
  }

  function createVolumeMaSeries(rows, definitions, xAxisIndex, yAxisIndex) {
    return definitions.map((item) => ({ name: item.name, type: 'line', xAxisIndex, yAxisIndex, data: rows.map((row) => row[item.key]), showSymbol: false, connectNulls: false, lineStyle: { width: 1, color: item.color }, itemStyle: { color: item.color }, emphasis: { disabled: true } }));
  }

  function createLastPriceMark(rows) {
    const value = rows[rows.length - 1]?.closePrice;
    return { silent: true, symbol: 'none', data: [{ yAxis: value }], lineStyle: { color: '#7f8995', width: 1, type: 'dashed' }, label: { color: '#e6ebf1', backgroundColor: '#39414b', padding: [2, 5], formatter: () => formatChartPrice(value) } };
  }

  function createMinutePriceMarks(rows, previousCloseValue) {
    const last = rows[rows.length - 1]?.closePrice;
    const data = [{ yAxis: last, name: '当前价', lineStyle: { color: '#88929e', type: 'dashed' }, label: { formatter: formatChartPrice(last) } }];
    if (Number.isFinite(Number(previousCloseValue))) data.push({ yAxis: Number(previousCloseValue), name: '昨收', lineStyle: { color: '#69727d', type: 'solid' }, label: { formatter: `昨收 ${formatChartPrice(previousCloseValue)}` } });
    return { silent: true, symbol: 'none', data, label: { color: '#dce2e9', backgroundColor: '#39414b', padding: [2, 5] } };
  }

  function createHighLowMarks(rows) {
    const maxItem = rows.reduce((best, item, index) => !best || Number(item.highPrice) > best.value ? { value: Number(item.highPrice), index } : best, null);
    const minItem = rows.reduce((best, item, index) => !best || Number(item.lowPrice) < best.value ? { value: Number(item.lowPrice), index } : best, null);
    return {
      silent: true, symbol: 'circle', symbolSize: 4,
      data: [
        { name: '区间高点', coord: [maxItem.index, maxItem.value], value: maxItem.value, label: { position: 'top' } },
        { name: '区间低点', coord: [minItem.index, minItem.value], value: minItem.value, label: { position: 'bottom' } },
      ],
      itemStyle: { color: '#e7edf5' }, label: { show: true, color: '#e7edf5', formatter: (params) => formatChartPrice(params.value) },
    };
  }

  function calculateMinuteBounds(rows, previousCloseValue) {
    const previousClose = Number(previousCloseValue) || Number(rows[0]?.openPrice) || Number(rows[0]?.closePrice) || 1;
    const values = rows.flatMap((row) => [row.lowPrice, row.highPrice, row.closePrice, row.averagePrice]).map(Number).filter(Number.isFinite);
    const distance = Math.max(...values.map((value) => Math.abs(value - previousClose)), previousClose * 0.005) * 1.08;
    return { min: Number((previousClose - distance).toFixed(4)), max: Number((previousClose + distance).toFixed(4)), percent: Number((distance / previousClose * 100).toFixed(2)) };
  }

  function sortRows(rows) {
    return rows.map(normalizeHistoricalVolume)
      .sort((left, right) => `${left.tradeDate}`.localeCompare(`${right.tradeDate}`));
  }

  // Old history used “lots” while AKShare uses shares. The amount/volume/price ratio
  // is near 100 for lots and near 1 for shares, making this conversion idempotent.
  function normalizeHistoricalVolume(row) {
    const volume = Number(row?.volume);
    const amount = Number(row?.amount);
    const closePrice = Number(row?.closePrice);
    if (!(volume > 0) || !(amount > 0) || !(closePrice > 0)) return { ...row };
    const unitRatio = amount / volume / closePrice;
    return unitRatio >= 50 && unitRatio <= 150 ? { ...row, volume: volume * 100 } : { ...row };
  }

  function buildHistoryRows(rows, period) {
    const sorted = sortRows(rows);
    if (period === 'day') return withIndicators(sorted);
    if (period === '5d') return withIndicators(sorted).slice(-5);
    const groups = new Map();
    sorted.forEach((row) => {
      const key = historyGroupKey(row.tradeDate, period);
      if (!groups.has(key)) groups.set(key, []);
      groups.get(key).push(row);
    });
    return withIndicators([...groups.values()].map((items) => {
      const first = items[0];
      const last = items[items.length - 1];
      return {
        ...last, tradeDate: last.tradeDate, periodStart: first.tradeDate,
        periodLabel: historyGroupKey(last.tradeDate, period), openPrice: first.openPrice,
        highPrice: Math.max(...items.map((item) => Number(item.highPrice)).filter(Number.isFinite)),
        lowPrice: Math.min(...items.map((item) => Number(item.lowPrice)).filter(Number.isFinite)),
        closePrice: last.closePrice, volume: sumValues(items, 'volume'), amount: sumValues(items, 'amount'),
      };
    }));
  }

  function addMinuteMetrics(rows, previousCloseValue) {
    const previousClose = Number(previousCloseValue);
    let cumulativeVolume = 0;
    let cumulativeAmount = 0;
    return rows.map((row) => {
      const volume = Number(row.volume);
      const amount = Number(row.amount);
      if (Number.isFinite(volume) && volume > 0) cumulativeVolume += volume;
      if (Number.isFinite(amount) && amount > 0) cumulativeAmount += amount;
      const closePrice = Number(row.closePrice);
      const changeAmount = Number.isFinite(closePrice) && Number.isFinite(previousClose) ? closePrice - previousClose : undefined;
      return { ...row, averagePrice: cumulativeVolume > 0 ? cumulativeAmount / cumulativeVolume : undefined, changeAmount, changePct: Number.isFinite(changeAmount) && previousClose ? changeAmount / previousClose * 100 : undefined };
    });
  }

  function withIndicators(rows) {
    return rows.map((row, index) => {
      const result = { ...row };
      [5, 10, 20, 30, 60].forEach((period) => { result[`ma${period}`] = movingAverage(rows, index, period, 'closePrice'); });
      [5, 10, 20].forEach((period) => { result[`vma${period}`] = movingAverage(rows, index, period, 'volume'); });
      return result;
    });
  }

  function movingAverage(rows, index, period, key) {
    if (index + 1 < period) return null;
    const values = rows.slice(index - period + 1, index + 1).map((item) => Number(item[key]));
    return values.every(Number.isFinite) ? values.reduce((sum, value) => sum + value, 0) / period : null;
  }

  function historyGroupKey(value, period) {
    const text = String(value || '');
    if (period === 'week') return weekKey(value);
    if (period === 'quarter') {
      const month = Number(text.slice(5, 7));
      return `${text.slice(0, 4)}-Q${Math.floor((month - 1) / 3) + 1}`;
    }
    if (period === 'year') return text.slice(0, 4);
    return text.slice(0, 7);
  }

  function weekKey(value) {
    const date = new Date(`${value}T00:00:00Z`);
    const offset = (date.getUTCDay() + 6) % 7;
    date.setUTCDate(date.getUTCDate() - offset);
    return date.toISOString().slice(0, 10);
  }

  function sumValues(rows, key) {
    return rows.reduce((sum, row) => sum + (Number(row[key]) || 0), 0);
  }

  function formatMinuteAxisLabels(rows) {
    let previousTime = '';
    return rows.map((row, index) => {
      const currentTime = String(row.time || '').slice(11, 16);
      if (minutePeriod.value === '60') return formatSixtyMinuteRange(row, index);
      let label = currentTime;
      if (index === 0 && currentTime <= '09:35') label = '09:30';
      if (previousTime && previousTime <= '11:30' && currentTime >= '13:00') label = '11:30/13:00';
      if (index === rows.length - 1 && currentTime >= '14:55') label = '15:00';
      previousTime = currentTime;
      return label;
    });
  }

  function formatSixtyMinuteRange(row, index) {
    const ranges = ['09:30-10:30', '10:30-11:30', '13:00-14:00', '14:00-15:00'];
    const start = String(row.barStart || '').slice(11, 16);
    const end = String(row.barEnd || row.time || '').slice(11, 16);
    if (start && end && start !== end && start >= '09:30' && end <= '15:00') return `${start}-${end}`;
    return ranges[index] || end || '--';
  }

  function createMinuteLabelInterval(labels) {
    const anchors = new Set(['09:30', '10:30', '11:30/13:00', '14:00', '15:00']);
    return (index, value) => index === 0 || index === labels.length - 1 || anchors.has(value);
  }

  function formatHistoryTooltip(params, rows) {
    const first = Array.isArray(params) ? params[0] : params;
    const index = first?.dataIndex;
    const row = rows[index];
    if (!row) return formatPatternTooltip(params);
    const previousClose = Number(rows[index - 1]?.closePrice ?? row.prevClose);
    const change = Number(row.closePrice) - previousClose;
    const changePct = previousClose ? change / previousClose * 100 : undefined;
    const amplitude = previousClose ? (Number(row.highPrice) - Number(row.lowPrice)) / previousClose * 100 : undefined;
    const periodText = row.periodStart && row.periodStart !== row.tradeDate ? `${row.periodStart} 至 ${row.tradeDate}` : row.tradeDate;
    return tooltipHtml(periodText, activePeriodLabel.value, [
      ['开盘', formatChartPrice(row.openPrice)], ['收盘', formatChartPrice(row.closePrice)], ['最高', formatChartPrice(row.highPrice)], ['最低', formatChartPrice(row.lowPrice)],
      ['涨跌', formatSigned(change), tooltipPriceColor(change)], ['涨幅', formatPercent(changePct), tooltipPriceColor(change)], ['振幅', formatPercent(amplitude)],
      ['成交量', formatVolume(row.volume)], ['成交额', formatAmount(row.amount)], ['换手率', formatPercentPoint(row.turnoverRate)],
      ...visibleMaDefinitions.value.map((item) => [item.name, formatChartPrice(row[item.key]), item.color]),
    ]);
  }

  function formatMinuteTooltip(params, rows) {
    const first = Array.isArray(params) ? params[0] : params;
    const row = rows[first?.dataIndex];
    if (!row) return '';
    const metrics = minuteChartType.value === 'line'
      ? [['价格', formatChartPrice(row.closePrice)], ['均价', formatChartPrice(row.averagePrice)], ['涨跌', formatSigned(row.changeAmount), tooltipPriceColor(row.changeAmount)], ['涨幅', formatPercent(row.changePct), tooltipPriceColor(row.changeAmount)]]
      : [['开盘', formatChartPrice(row.openPrice)], ['价格', formatChartPrice(row.closePrice)], ['最高', formatChartPrice(row.highPrice)], ['最低', formatChartPrice(row.lowPrice)], ['涨跌', formatSigned(row.changeAmount), tooltipPriceColor(row.changeAmount)], ['涨幅', formatPercent(row.changePct), tooltipPriceColor(row.changeAmount)]];
    return tooltipHtml(String(row.time || '').replace('T', ' '), `${minutePeriod.value}分钟${minuteChartType.value === 'line' ? '折线' : 'K'}`, [...metrics, ['成交量', formatVolume(row.volume)], ['成交额', formatAmount(row.amount)]]);
  }

  function tooltipHtml(title, status, rows) {
    const content = rows.map(([label, value, color], index) => `<div class="kline-tooltip-row ${index < 6 ? 'major' : ''}"><span>${label}</span><strong${color ? ` style="color:${color}"` : ''}>${value}</strong></div>`).join('');
    return `<div class="kline-tooltip-card"><div class="kline-tooltip-title"><strong>${title || '--'}</strong><span>${status || '行情'}</span></div><div class="kline-tooltip-grid">${content}</div><div class="kline-tooltip-hint">十字光标定位 · 滚轮缩放 · 拖拽平移</div></div>`;
  }

  function formatHistoryAxis(value) {
    const text = String(value || '');
    if (historyPeriod.value === 'quarter') return text.replace('-', ' ');
    if (historyPeriod.value === 'year') return text;
    return historyPeriod.value === 'month' ? text.slice(0, 7) : text.slice(5).replace('-', '/');
  }
  function formatAxisPrice(value) { return Number(value).toFixed(Number(value) < 10 ? 3 : 2); }
  function formatChartPrice(value) { return value == null || !Number.isFinite(Number(value)) ? '--' : Number(value).toFixed(Number(value) < 10 ? 3 : 2); }
  function formatSigned(value) { return value == null || !Number.isFinite(Number(value)) ? '--' : `${Number(value) > 0 ? '+' : ''}${Number(value).toFixed(2)}`; }
  function formatPercent(value) { return value == null || !Number.isFinite(Number(value)) ? '--' : `${Number(value) > 0 ? '+' : ''}${Number(value).toFixed(2)}%`; }
  function formatPercentPoint(value) { return value == null || !Number.isFinite(Number(value)) ? '--' : `${Number(value).toFixed(2)}%`; }
  function formatCompact(value) { const number = Number(value); return !Number.isFinite(number) ? '--' : Math.abs(number) >= 1e8 ? `${(number / 1e8).toFixed(1)}亿` : `${(number / 1e4).toFixed(1)}万`; }
  function formatVolume(value) { const number = Number(value); return !Number.isFinite(number) ? '--' : Math.abs(number) >= 1e8 ? `${(number / 1e8).toFixed(2)}亿股` : `${(number / 1e4).toFixed(2)}万股`; }
  function formatLots(value) { const number = Number(value); return value == null || !Number.isFinite(number) ? '--' : `${(number / 100).toLocaleString('zh-CN', { maximumFractionDigits: 2 })}手`; }
  function formatAmount(value) { const number = Number(value); return value == null || !Number.isFinite(number) ? '--' : Math.abs(number) >= 1e8 ? `${(number / 1e8).toFixed(2)}亿元` : `${(number / 1e4).toFixed(2)}万元`; }
  function priceClass(value) { return Number(value) > 0 ? 'price-up' : Number(value) < 0 ? 'price-down' : ''; }
  function masterStatusLabel(status) { return { AVAILABLE: '已覆盖', PARTIAL: '部分覆盖', NO_COVERAGE: '未覆盖', PENDING: '待补齐' }[status] || status || '待补齐'; }
  function tooltipPriceColor(value) { return Number(value) > 0 ? terminalColors.up : Number(value) < 0 ? terminalColors.down : terminalColors.text; }

  function isRealtimeWindow() {
    const now = new Date();
    const day = now.getDay();
    const hhmm = now.getHours() * 100 + now.getMinutes();
    return day >= 1 && day <= 5 && ((hhmm >= 930 && hhmm <= 1130) || (hhmm >= 1300 && hhmm <= 1500));
  }

  function startRealtimeTimer() {
    stopRealtimeTimer();
    if (!componentActive) return;
    realtimeTimer = window.setInterval(() => {
      if (!componentActive || !visible.value || document.hidden || viewMode.value === 'history' || !isRealtimeWindow()) return;
      loadRealtimeData(false);
    }, 5000);
  }

  function stopRealtimeTimer() {
    if (realtimeTimer) window.clearInterval(realtimeTimer);
    realtimeTimer = undefined;
  }

  function resizeCharts() {
    historyChart?.resize();
    minuteChart?.resize();
    drawingManager.render();
  }

  onMounted(() => { componentActive = true; window.addEventListener('resize', resizeCharts); });
  onActivated(() => {
    componentActive = true;
    if (visible.value) startRealtimeTimer();
  });
  onDeactivated(() => {
    componentActive = false;
    stopRealtimeTimer();
  });
  onBeforeUnmount(() => {
    kronosEvaluationImportVersion += 1;
    kronosImportVersion += 1;
    componentActive = false;
    patternAbortController?.abort();
    patternAbortController = undefined;
    stopRealtimeTimer();
    if (drawingSaveTimer) clearTimeout(drawingSaveTimer);
    window.removeEventListener('resize', resizeCharts);
    drawingManager.destroy();
    historyChart?.dispose();
    minuteChart?.dispose();
  });
  defineExpose({ show });
</script>

<style scoped lang="less">
  :global(.security-kline-drawer .ant-drawer-header) { border-bottom-color: #2c3139; background: #1b1e24; }
  :global(.security-kline-drawer .ant-drawer-title), :global(.security-kline-drawer .ant-drawer-close) { color: #dce2e9; }
  :global(.security-kline-drawer .ant-drawer-body) { padding: 0; background: #16181d; }
  .drawer-title { display: flex; align-items: center; gap: 9px; min-width: 0; }
  .drawer-title strong { overflow: hidden; color: #f1f4f8; font-size: 16px; text-overflow: ellipsis; white-space: nowrap; }
  .drawer-title span { color: #929ba7; font-size: 12px; }
  .drawer-title :deep(.ant-tag) { margin-inline-end: 0; }
  .market-terminal { min-width: 900px; min-height: calc(100vh - 56px); color: #d8dde6; background: radial-gradient(circle at 18% 0, rgba(41,182,246,.08), transparent 28%), #14171c; }
  .instrument-strip { position: sticky; top: 0; z-index: 6; display: grid; grid-template-columns: minmax(210px, 1.05fr) 176px minmax(500px, 2.7fr) minmax(210px, .95fr); min-height: 86px; border-bottom: 1px solid #303844; background: linear-gradient(135deg, #1d2128 0%, #171a20 68%, #15181e 100%); box-shadow: 0 10px 28px rgba(0,0,0,.18); }
  .instrument-strip > div { position: relative; min-width: 0; padding: 15px 18px; border-right: 1px solid rgba(68,78,92,.72); }
  .instrument-strip > div:last-child { border-right: 0; }
  .instrument-identity::before { position: absolute; left: 0; top: 16px; bottom: 16px; width: 3px; border-radius: 0 3px 3px 0; background: linear-gradient(180deg, #29b6f6, #f0b849); content: ''; }
  .identity-line { display: flex; align-items: center; gap: 8px; }
  .identity-line strong { overflow: hidden; color: #f5f7fa; font-size: 17px; letter-spacing: .2px; text-overflow: ellipsis; white-space: nowrap; }
  .identity-line > span:not(.market-dot) { color: #8f9aaa; font-size: 12px; }
  .identity-line :deep(.ant-tag) { margin-inline-end: 0; border-radius: 999px; }
  .instrument-identity small { display: block; margin-top: 9px; color: #778393; }
  .market-context-line { display: flex; gap: 4px; margin-top: 5px; overflow: hidden; color: #a0abb7; font-size: 11px; line-height: 1.35; text-overflow: ellipsis; white-space: nowrap; }
  .market-context-line .context-missing { color: #d59b3f; }
  .market-dot { flex: 0 0 auto; width: 7px; height: 7px; border-radius: 50%; background: #68717d; }
  .market-dot.online { background: #ff3b3b; box-shadow: 0 0 0 5px rgba(255,59,59,.11); }
  .market-dot.waiting { background: #f4c20d; box-shadow: 0 0 0 5px rgba(244,194,13,.1); }
  .market-dot.closed { background: #00d16f; box-shadow: 0 0 0 5px rgba(0,209,111,.1); }
  .live-price { display: flex; flex-direction: column; justify-content: center; }
  .live-price strong { color: #eef2f6; font-size: 31px; line-height: 1; font-family: DINAlternate, DIN, Arial, sans-serif; letter-spacing: .4px; }
  .live-price span { margin-top: 8px; color: #9ba4af; font-size: 12px; }
  .quote-metric-list { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 9px 18px; align-content: center; }
  .quote-metric-list > div { display: flex; align-items: center; justify-content: space-between; gap: 8px; min-width: 0; padding: 0 2px 6px; border-bottom: 1px dashed rgba(73,84,98,.42); }
  .quote-metric-list span, .quote-clock span, .quote-clock small { color: #758191; font-size: 11px; white-space: nowrap; }
  .quote-metric-list strong { overflow: hidden; color: #d5dbe4; font-size: 12px; text-overflow: ellipsis; white-space: nowrap; }
  .quote-clock { display: flex; flex-direction: column; justify-content: center; }
  .quote-clock strong { margin: 6px 0; overflow: hidden; color: #dbe1e8; font-size: 12px; text-overflow: ellipsis; white-space: nowrap; }
  .price-up { color: #ff4d4f !important; }
  .price-down { color: #00d16f !important; }
  .terminal-toolbar { position: sticky; top: 86px; z-index: 5; display: flex; align-items: center; justify-content: space-between; min-height: 46px; padding: 7px 14px; border-bottom: 1px solid #2f3742; background: rgba(28,32,39,.96); backdrop-filter: blur(10px); }
  .period-tabs { display: flex; align-items: stretch; gap: 5px; }
  .period-tab { min-width: 50px; height: 30px; padding: 0 11px; border: 1px solid #3b4450; border-radius: 7px; outline: 0; color: #bdc6d1; background: #252a32; font-size: 12px; cursor: pointer; transition: border-color .15s, color .15s, background .15s, box-shadow .15s; }
  .period-tab:hover { border-color: #4fa8d8; color: #fff; background: #2b333d; }
  .period-tab.active { border-color: #29b6f6; color: #fff; background: linear-gradient(135deg, #126b98, #0f89bd); box-shadow: 0 6px 16px rgba(41,182,246,.18); }
  .more-period-tab { display: inline-flex; align-items: center; justify-content: center; gap: 6px; min-width: 84px; }
  .terminal-toolbar { flex-wrap: wrap; gap: 7px; }
  .terminal-actions { display: flex; flex: 1 1 740px; flex-wrap: wrap; align-items: center; justify-content: flex-end; gap: 7px; min-width: 0; }
  .toolbar-group { display: inline-flex; flex: 0 0 auto; align-items: center; gap: 5px; min-height: 31px; padding: 3px 5px; border: 1px solid rgba(63,73,86,.86); border-radius: 10px; background: linear-gradient(180deg, rgba(39,45,54,.96), rgba(29,34,42,.96)); box-shadow: inset 0 1px 0 rgba(255,255,255,.035); white-space: nowrap; }
  .toolbar-label { padding: 0 4px 0 3px; color: #788493; font-size: 11px; line-height: 1; white-space: nowrap; }
  .data-group { padding-left: 7px; }
  .refresh-group { padding: 3px; }
  .adjust-select { width: 104px; }
  .indicator-preset-select { width: 96px; }
  .indicator-preset-select :deep(.ant-select-selector) { height: 25px !important; border-color: #3a4049 !important; color: #d5dbe3 !important; background: #20262e !important; border-radius: 8px !important; }
  .indicator-preset-select :deep(.ant-select-selection-item) { line-height: 23px !important; }
  .indicator-preset-select :deep(.ant-select-arrow) { color: #89929d; }
  .adjust-select :deep(.ant-select-selector) { height: 25px !important; border-color: #3a4049 !important; color: #d5dbe3 !important; background: #20262e !important; border-radius: 8px !important; }
  .adjust-select :deep(.ant-select-selection-item) { line-height: 23px !important; }
  .adjust-select :deep(.ant-select-arrow) { color: #89929d; }
  .source-badge { display: inline-flex; align-items: center; gap: 6px; height: 24px; padding: 0 9px; border: 1px solid #37414c; border-radius: 999px; color: #93a0ad; font-size: 11px; background: rgba(255,255,255,.02); white-space: nowrap; }
  .cache-badge { height: 24px; padding: 0 9px; border: 1px solid #42402d; border-radius: 999px; color: #f0b849; font-size: 11px; line-height: 22px; background: rgba(240,184,73,.08); white-space: nowrap; }
  .source-badge i { width: 6px; height: 6px; border-radius: 50%; background: #00d16f; box-shadow: 0 0 0 3px rgba(0,209,111,.12); }
  .chart-type-switch { display: inline-flex; flex: 0 0 auto; overflow: hidden; border: 1px solid #3a4049; border-radius: 8px; background: #20262e; }
  .chart-type-switch :deep(.ant-btn) { flex: 0 0 31px; width: 31px; min-width: 31px; height: 25px; padding: 0 !important; border-radius: 0; color: #89929d; }
  .chart-type-switch :deep(.ant-btn + .ant-btn) { border-left: 1px solid #3a4049; }
  .chart-type-switch :deep(.ant-btn.active) { color: #38bdf8; background: linear-gradient(180deg, #263d4b, #21323d); }
  .analysis-group, .refresh-group { flex: 0 0 auto; gap: 4px; }
  .analysis-text-button { display: inline-flex; align-items: center; gap: 5px; height: 27px; padding: 0 7px; color: #c3cedd; font-size: 11px; }
  .analysis-text-button.active { color: #65caff; background: #243b4a; }
  .kronos-button { color: #cbbbf2; }
  .kronos-button.active { color: #e4d7ff; background: #423457; }
  .research-badge { padding: 0 4px; border: 1px solid #6e5c92; border-radius: 4px; color: #cbbbf2; font-size: 10px; line-height: 16px; }
  .tool-icon { display: inline-flex; flex: 0 0 30px; align-items: center; justify-content: center; width: 30px; min-width: 30px; height: 28px; min-height: 28px; padding: 0 !important; border-radius: 8px; color: #a7afb9 !important; line-height: 1; }
  .tool-icon :deep(.anticon) { flex: 0 0 auto; line-height: 1; }
  .tool-icon:hover { color: #38bdf8 !important; background: #27313c !important; }
  .tool-icon.active { color: #38bdf8 !important; background: #243a48 !important; box-shadow: inset 0 0 0 1px rgba(56,189,248,.18); }
  .analysis-strip { display: grid; grid-template-columns: minmax(410px, 1.35fr) minmax(360px, 1fr); gap: 10px; padding: 10px 12px; border-bottom: 1px solid #2d323a; background: linear-gradient(180deg, #171a20 0%, #15181d 100%); }
  .detail-health-strip { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 8px; min-width: 0; }
  .detail-health-item { min-width: 0; padding: 8px 10px; border: 1px solid #303844; border-radius: 10px; background: linear-gradient(180deg, #20252d, #1b2027); }
  .detail-health-item span { display: block; color: #77808c; font-size: 11px; }
  .detail-health-item strong { display: block; margin-top: 4px; overflow: hidden; color: #dce2ea; font-size: 13px; text-overflow: ellipsis; white-space: nowrap; }
  .detail-health-item small { display: block; margin-top: 4px; overflow: hidden; color: #747e8a; font-size: 11px; text-overflow: ellipsis; white-space: nowrap; }
  .detail-health-item.ok { border-color: rgba(0,209,111,.28); }
  .detail-health-item.ok strong { color: #00d16f; }
  .detail-health-item.warn { border-color: rgba(244,194,13,.35); }
  .detail-health-item.warn strong { color: #f4c20d; }
  .detail-health-item.bad { border-color: rgba(255,77,79,.35); }
  .detail-health-item.bad strong { color: #ff4d4f; }
  .indicator-strip { display: flex; flex-wrap: wrap; align-items: center; gap: 8px 12px; min-height: 100%; padding: 10px 12px; border: 1px solid #303844; border-radius: 10px; color: #aeb6c0; background: linear-gradient(180deg, #20242b, #1b1f26); font-size: 12px; }
  .indicator-strip > strong { color: #f0b849; }
  .indicator-symbol { color: #edf1f5; }
  .indicator-count { margin-left: auto; color: #6f7884; }
  .chart-stage { min-width: 0; margin: 10px 12px 12px; border: 1px solid #262d36; border-radius: 12px; background: #111419; box-shadow: inset 0 1px 0 rgba(255,255,255,.03); }
  .chart-stage :deep(.ant-spin-nested-loading), .chart-stage :deep(.ant-spin-container) { min-height: inherit; }
  .kline-chart { width: 100%; height: calc(100vh - 280px); min-height: 540px; max-height: 790px; }
  .market-terminal.drawing-open .kline-chart { height: calc(100vh - 322px); min-height: 500px; }
  .market-terminal.pattern-open .kline-chart { height: calc(100vh - 368px); min-height: 450px; }
  .market-terminal.drawing-open.pattern-open .kline-chart { height: calc(100vh - 410px); min-height: 420px; }
  .pattern-error { margin: 8px 12px 0; }
  .chart-empty { height: 520px; padding-top: 150px; background: #16181d; }
  .chart-empty :deep(.ant-empty-description) { color: #727c88; }
  .drawing-sync-strip { display: flex; align-items: center; gap: 10px; height: 25px; padding: 0 14px; border-bottom: 1px solid #30353d; background: #1d2128; font-size: 11px; }
  .drawing-sync-strip span { color: #d8dde6; }
  .drawing-sync-strip small { color: #7f8996; }
  .drawing-sync-strip.synced span { color: #67d39a; }
  .drawing-sync-strip.saving span, .drawing-sync-strip.loading span { color: #f4c20d; }
  .drawing-sync-strip.local span { color: #ff9f43; }
  :global(.period-dropdown-menu.ant-dropdown-menu) { min-width: 230px; padding: 8px; border: 1px solid #3a414b; border-radius: 8px; background: #20242a; box-shadow: 0 10px 28px rgba(0,0,0,.4); }
  :global(.period-dropdown-menu .ant-dropdown-menu-item-group-title) { padding: 5px 8px; color: #8f99a6 !important; font-size: 11px; }
  :global(.period-dropdown-menu .ant-dropdown-menu-item-group-list) { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 3px; margin: 0; }
  :global(.period-dropdown-menu .ant-dropdown-menu-item) { display: flex; align-items: center; min-height: 31px; padding: 5px 9px; color: #d7dde5 !important; font-size: 12px; }
  :global(.period-dropdown-menu .ant-dropdown-menu-title-content) { color: inherit !important; }
  :global(.period-dropdown-menu .ant-dropdown-menu-item:hover) { color: #fff !important; background: #2b333c; }
  :global(.period-dropdown-menu .ant-dropdown-menu-item.selected) { color: #38bdf8 !important; background: #243642; }
  :global(.period-dropdown-menu .ant-dropdown-menu-item-divider) { border-color: #343a43; }
  :global(.period-dropdown-menu .anticon), :global(.period-check-space) { width: 13px; margin-right: 5px; }
  :global(.kline-tooltip-card) { width: 248px; overflow: hidden; border-radius: 10px; font-family: Arial, Microsoft YaHei, sans-serif; }
  :global(.kline-tooltip-title) { display: flex; align-items: center; justify-content: space-between; gap: 18px; padding: 9px 10px 8px; border-bottom: 1px solid rgba(67,78,92,.82); background: linear-gradient(180deg, rgba(28,35,45,.98), rgba(18,23,31,.98)); }
  :global(.kline-tooltip-title strong) { overflow: hidden; color: #edf4ff; font-size: 12px; text-overflow: ellipsis; white-space: nowrap; }
  :global(.kline-tooltip-title span) { flex: 0 0 auto; color: #f0b849; font-size: 11px; }
  :global(.kline-tooltip-grid) { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 0; padding: 6px 8px 7px; }
  :global(.kline-tooltip-row) { display: flex; justify-content: space-between; gap: 10px; min-width: 0; padding: 3px 4px; line-height: 18px; }
  :global(.kline-tooltip-row.major strong) { color: #f2f6fb; font-size: 12px; }
  :global(.kline-tooltip-row span) { flex: 0 0 auto; color: #89939f; font-size: 11px; }
  :global(.kline-tooltip-row strong) { overflow: hidden; color: #d5dce6; font-size: 11px; font-weight: 600; text-align: right; text-overflow: ellipsis; white-space: nowrap; }
  :global(.kline-tooltip-hint) { padding: 6px 10px 7px; border-top: 1px solid rgba(67,78,92,.62); color: #6f7a87; background: rgba(255,255,255,.018); font-size: 10px; }
  @media (max-width: 1100px) {
    .market-terminal { min-width: 760px; }
    .instrument-strip { grid-template-columns: 1.2fr .8fr 2fr; }
    .quote-clock { display: none; }
    .instrument-strip > div:nth-child(3) { border-right: 0; }
    .terminal-toolbar { align-items: flex-start; flex-direction: column; gap: 7px; top: 86px; }
    .period-tabs { overflow-x: auto; width: 100%; padding-bottom: 2px; }
    .terminal-actions { width: 100%; justify-content: flex-start; }
    .analysis-strip { grid-template-columns: 1fr; }
    .kline-chart { height: 620px; }
  }
  .selected-point-strip { margin: 10px 12px 0; padding: 10px 12px; border: 1px solid #2a313b; border-radius: 10px; background: linear-gradient(135deg, rgba(39,169,255,.09), rgba(22,24,29,.96)); display: flex; align-items: center; justify-content: space-between; gap: 14px; }
  .selected-point-title { min-width: 190px; display: flex; flex-direction: column; gap: 4px; }
  .selected-point-title strong { color: #e8edf4; font-size: 13px; }
  .selected-point-title span { color: #7f8a96; font-size: 11px; }
  .selected-point-metrics { flex: 1; display: grid; grid-template-columns: repeat(8, minmax(70px, 1fr)); gap: 8px; }
  .selected-point-metrics div { min-width: 0; }
  .selected-point-metrics span { display: block; color: #76818e; font-size: 11px; }
  .selected-point-metrics strong { display: block; margin-top: 3px; color: #dce2ea; font-size: 12px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
</style>
