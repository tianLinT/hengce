<template>
  <section class="etf-capital-section">
    <div class="capital-header">
      <div class="capital-title">
        <BankOutlined />
        <div><h2>ETF资金与国家队持仓</h2><span>{{ overview.dataSource || '公开ETF资金跟踪数据' }}</span></div>
      </div>
      <div class="capital-actions">
        <a-select v-model:value="selectedGroup" :options="groupOptions" style="width: 220px" @change="changeGroup" />
        <a-select
          v-model:value="selectedCode"
          show-search
          option-filter-prop="label"
          :options="etfOptions"
          style="width: 230px"
          @change="loadDetail"
        />
        <a-tooltip title="重新读取ETF资金数据（后端30分钟缓存）">
          <a-button :loading="loading" @click="loadOverview(selectedGroup)"><ReloadOutlined /></a-button>
        </a-tooltip>
      </div>
    </div>

    <a-alert v-if="errorMessage" class="capital-error" type="error" show-icon :message="errorMessage">
      <template #action><a-button size="small" @click="loadOverview(selectedGroup)">重新加载</a-button></template>
    </a-alert>
    <a-alert
      v-if="overview.dataNote"
      class="capital-note"
      type="info"
      show-icon
      message="ETF资金用于观察配置行为，不等同于盘中主力资金"
      :description="overview.dataNote"
    />

    <a-spin :spinning="loading">
      <template v-if="selectedEtf">
        <div class="capital-summary">
          <div class="temperature-item">
            <span>资金温度</span>
            <div><strong :class="flowClass(selectedEtf.capitalTemperature - 50)">{{ selectedEtf.capitalTemperature ?? '--' }}</strong><small>/ 100</small></div>
            <a-progress :percent="selectedEtf.capitalTemperature || 0" :show-info="false" size="small" :stroke-color="temperatureColor(selectedEtf.capitalTemperature)" />
            <small>{{ selectedEtf.temperatureLabel || '数据不足' }}</small>
          </div>
          <div><span>当日估算净申赎</span><strong :class="flowClass(selectedEtf.dailyFlowAmountYi)">{{ formatYi(selectedEtf.dailyFlowAmountYi) }}</strong><small>{{ selectedEtf.latestDate || '--' }}</small></div>
          <div><span>近5日估算净申赎</span><strong :class="flowClass(selectedEtf.flow5dYi)">{{ formatYi(selectedEtf.flow5dYi) }}</strong><small>历史分位 {{ formatPercentile(selectedEtf.flow5dPercentile) }}</small></div>
          <div><span>近20日估算净申赎</span><strong :class="flowClass(selectedEtf.flow20dYi)">{{ formatYi(selectedEtf.flow20dYi) }}</strong><small>历史分位 {{ formatPercentile(selectedEtf.flow20dPercentile) }}</small></div>
          <div><span>最新披露持仓</span><strong>{{ formatPercent(selectedEtf.holdingRatioPct) }}</strong><small>{{ selectedEtf.latestReportDate || '暂无披露日期' }}</small></div>
          <div><span>披露持仓金额</span><strong>{{ formatYi(selectedEtf.holdingValueYi) }}</strong><small>汇金、证金及关联主体合计</small></div>
        </div>

        <div class="signal-strip">
          <div><span>申赎判断</span><a-tag :color="signalColor(selectedEtf.flow5dYi)">{{ selectedEtf.flowSignal || '数据不足' }}</a-tag></div>
          <div><span>价格资金关系</span><a-tag color="blue">{{ selectedEtf.divergenceSignal || '数据不足' }}</a-tag></div>
          <div><span>最近更新</span><strong>{{ overview.dataTime || selectedEtf.latestDate || '--' }}</strong></div>
        </div>

        <div class="capital-grid">
          <div class="ranking-panel">
            <div class="panel-title"><div><FundProjectionScreenOutlined /><strong>{{ overview.selectedGroup }}资金排序</strong></div><span>按近5日净申赎排列</span></div>
            <a-table
              size="small"
              row-key="code"
              :columns="columns"
              :data-source="overview.etfs"
              :pagination="false"
              :scroll="{ x: 850, y: 390 }"
              :custom-row="tableRow"
              :row-class-name="rowClassName"
            >
              <template #bodyCell="{ column, record }">
                <template v-if="column.dataIndex === 'etf'">
                  <button type="button" class="etf-link" @click.stop="selectEtf(record)"><strong>{{ record.name }}</strong><span>{{ record.code }}.{{ record.exchange }}</span></button>
                </template>
                <template v-else-if="column.dataIndex === 'flow5dYi'"><span :class="flowClass(record.flow5dYi)">{{ formatYi(record.flow5dYi) }}</span></template>
                <template v-else-if="column.dataIndex === 'flow20dYi'"><span :class="flowClass(record.flow20dYi)">{{ formatYi(record.flow20dYi) }}</span></template>
                <template v-else-if="column.dataIndex === 'capitalTemperature'">
                  <span v-if="record.capitalTemperature != null" :class="flowClass(record.capitalTemperature - 50)">{{ record.capitalTemperature }}</span><span v-else>--</span>
                </template>
                <template v-else-if="column.dataIndex === 'holdingRatioPct'">{{ formatPercent(record.holdingRatioPct) }}</template>
                <template v-else-if="column.dataIndex === 'flowSignal'"><a-tag :color="signalColor(record.flow5dYi)">{{ record.flowSignal || '暂无日度数据' }}</a-tag></template>
              </template>
              <template #emptyText><a-empty description="当前分组暂无可展示ETF资金数据" /></template>
            </a-table>
          </div>

          <div class="trend-panel">
            <div class="panel-title"><div><LineChartOutlined /><strong>{{ selectedEtf.name }}资金趋势</strong></div><span>最近{{ detail.series?.length || 0 }}个交易日</span></div>
            <div v-show="detail.series?.length" ref="chartRef" class="capital-chart"></div>
            <a-empty v-if="!detailLoading && !detail.series?.length" description="暂无价格和ETF份额数据" />
          </div>
        </div>

        <div class="disclosure-panel">
          <div class="panel-title"><div><AuditOutlined /><strong>汇金、证金及关联主体持仓披露</strong></div><span>定期报告数据，不代表当前实时持仓</span></div>
          <a-table size="small" row-key="reportDate" :columns="disclosureColumns" :data-source="detail.disclosures" :pagination="false">
            <template #bodyCell="{ column, record }">
              <template v-if="column.dataIndex === 'holdingRatioPct'">{{ formatPercent(record.holdingRatioPct) }}</template>
              <template v-else-if="column.dataIndex === 'holdingValueYi'">{{ formatYi(record.holdingValueYi) }}</template>
              <template v-else-if="column.dataIndex === 'totalSharesYi'">{{ formatShares(record.totalSharesYi) }}</template>
            </template>
            <template #emptyText><a-empty description="暂无机构持仓披露" /></template>
          </a-table>
        </div>

        <div class="basis-note">
          <span>价格口径：{{ detail.priceBasis || '--' }}</span>
          <span>成交额口径：{{ detail.turnoverBasis || '--' }}</span>
          <span>份额口径：{{ detail.sharesBasis || '--' }}</span>
        </div>
      </template>
      <a-empty v-else-if="!loading" description="ETF资金公开数据暂不可用" />
    </a-spin>
  </section>
</template>

<script setup>
  import { computed, nextTick, onActivated, onBeforeUnmount, onMounted, reactive, ref } from 'vue';
  import { AuditOutlined, BankOutlined, FundProjectionScreenOutlined, LineChartOutlined, ReloadOutlined } from '@ant-design/icons-vue';
  import * as echarts from 'echarts';
  import { quantEtfCapitalApi } from '/@/api/business/quant/quant-etf-capital-api';
  import { smartSentry } from '/@/lib/smart-sentry';

  const loading = ref(false);
  const detailLoading = ref(false);
  const errorMessage = ref('');
  const selectedGroup = ref();
  const selectedCode = ref();
  const chartRef = ref();
  const overview = reactive({ dataSource: '', dataNote: '', dataTime: '', selectedGroup: '', groups: [], etfs: [] });
  const detail = reactive({ summary: undefined, priceBasis: '', turnoverBasis: '', sharesBasis: '', series: [], disclosures: [] });
  let chart;
  let overviewRequestVersion = 0;
  let detailRequestVersion = 0;
  let lastLoadAt = 0;

  const columns = [
    { title: 'ETF', dataIndex: 'etf', width: 190, fixed: 'left' },
    { title: '近5日净申赎', dataIndex: 'flow5dYi', width: 120, align: 'right' },
    { title: '近20日净申赎', dataIndex: 'flow20dYi', width: 125, align: 'right' },
    { title: '资金温度', dataIndex: 'capitalTemperature', width: 90, align: 'center' },
    { title: '披露持仓比例', dataIndex: 'holdingRatioPct', width: 115, align: 'right' },
    { title: '申赎状态', dataIndex: 'flowSignal', width: 135, align: 'center' },
  ];
  const disclosureColumns = [
    { title: '报告日期', dataIndex: 'reportDate', width: 140 },
    { title: '合计持仓比例', dataIndex: 'holdingRatioPct', width: 150, align: 'right' },
    { title: '披露持仓金额', dataIndex: 'holdingValueYi', width: 150, align: 'right' },
    { title: '复权持有份额', dataIndex: 'totalSharesYi', width: 150, align: 'right' },
  ];

  const groupOptions = computed(() => overview.groups.map((item) => ({
    label: `${item.groupName}（${item.availableCount}/${item.etfCount}）`, value: item.groupName,
  })));
  const etfOptions = computed(() => overview.etfs.filter((item) => item.dashboardEligible)
    .map((item) => ({ label: `${item.name} ${item.code}`, value: item.code })));
  const selectedEtf = computed(() => overview.etfs.find((item) => item.code === selectedCode.value) || detail.summary);

  async function loadOverview(group) {
    const currentRequestVersion = ++overviewRequestVersion;
    detailRequestVersion += 1;
    loading.value = true;
    try {
      const result = await quantEtfCapitalApi.getOverview(group);
      if (currentRequestVersion !== overviewRequestVersion) return;
      Object.assign(overview, result.data || { groups: [], etfs: [] });
      selectedGroup.value = overview.selectedGroup;
      const available = overview.etfs.filter((item) => item.dashboardEligible);
      if (!available.some((item) => item.code === selectedCode.value)) selectedCode.value = available[0]?.code;
      errorMessage.value = '';
      if (selectedCode.value) await loadDetail(selectedCode.value);
      else clearDetail();
      lastLoadAt = Date.now();
    } catch (error) {
      if (currentRequestVersion !== overviewRequestVersion) return;
      smartSentry.captureError(error);
      errorMessage.value = 'ETF资金数据加载失败，当前仍保留上一次可用结果。';
    } finally {
      if (currentRequestVersion === overviewRequestVersion) loading.value = false;
    }
  }

  async function changeGroup(group) {
    selectedCode.value = undefined;
    await loadOverview(group);
  }

  async function loadDetail(code) {
    if (!code) return;
    const currentRequestVersion = ++detailRequestVersion;
    detailLoading.value = true;
    try {
      const result = await quantEtfCapitalApi.getDetail(code, 180);
      if (currentRequestVersion !== detailRequestVersion) return;
      Object.assign(detail, result.data || { series: [], disclosures: [] });
      await nextTick();
      renderChart();
      errorMessage.value = '';
    } catch (error) {
      if (currentRequestVersion !== detailRequestVersion) return;
      smartSentry.captureError(error);
      errorMessage.value = 'ETF资金详情加载失败，当前仍保留上一次可用结果。';
    } finally {
      if (currentRequestVersion === detailRequestVersion) detailLoading.value = false;
    }
  }

  function selectEtf(record) {
    if (!record.dashboardEligible) return;
    selectedCode.value = record.code;
    loadDetail(record.code);
  }

  function tableRow(record) { return { onClick: () => selectEtf(record) }; }
  function rowClassName(record) { return record.code === selectedCode.value ? 'selected-etf-row' : record.dashboardEligible ? 'clickable-etf-row' : 'disabled-etf-row'; }

  function clearDetail() {
    Object.assign(detail, { summary: undefined, priceBasis: '', turnoverBasis: '', sharesBasis: '', series: [], disclosures: [] });
    chart?.clear();
  }

  function renderChart() {
    if (!chartRef.value || !detail.series?.length) return;
    if (!chart || chart.getDom() !== chartRef.value) {
      chart?.dispose();
      chart = echarts.init(chartRef.value);
    }
    const rows = detail.series;
    const dates = rows.map((item) => item.date);
    chart.setOption({
      animation: false,
      tooltip: { trigger: 'axis', axisPointer: { type: 'cross' }, valueFormatter: (value) => formatNumber(value) },
      legend: { data: ['前复权价格', '估算净申赎'], top: 4 },
      grid: [
        { left: 64, right: 28, top: 42, height: '52%' },
        { left: 64, right: 28, top: '70%', height: '17%' },
      ],
      xAxis: [
        { type: 'category', data: dates, boundaryGap: false, axisLabel: { hideOverlap: true } },
        { type: 'category', gridIndex: 1, data: dates, boundaryGap: true, axisLabel: { show: false } },
      ],
      yAxis: [
        { type: 'value', scale: true, splitLine: { lineStyle: { color: '#edf0f3' } } },
        { type: 'value', gridIndex: 1, scale: true, axisLabel: { formatter: (value) => `${value}亿` }, splitLine: { show: false } },
      ],
      dataZoom: [{ type: 'inside', xAxisIndex: [0, 1], start: 0, end: 100 }],
      series: [
        { name: '前复权价格', type: 'line', data: rows.map((item) => item.closePrice), showSymbol: false, connectNulls: true, lineStyle: { width: 1.8, color: '#1677ff' }, areaStyle: { color: 'rgba(22,119,255,.06)' } },
        { name: '估算净申赎', type: 'bar', xAxisIndex: 1, yAxisIndex: 1, data: rows.map((item) => item.flowAmountYi), itemStyle: { color: (params) => Number(rows[params.dataIndex]?.flowAmountYi) >= 0 ? '#cf1322' : '#07885a' } },
      ],
    }, true);
    chart.resize();
  }

  function formatNumber(value) { return value == null || !Number.isFinite(Number(value)) ? '--' : Number(value).toFixed(3); }
  function formatYi(value) { return value == null || !Number.isFinite(Number(value)) ? '--' : `${Number(value) > 0 ? '+' : ''}${Number(value).toFixed(2)}亿元`; }
  function formatShares(value) { return value == null || !Number.isFinite(Number(value)) ? '--' : `${Number(value).toFixed(2)}亿份`; }
  function formatPercent(value) { return value == null || !Number.isFinite(Number(value)) ? '--' : `${Number(value).toFixed(2)}%`; }
  function formatPercentile(value) { return value == null || !Number.isFinite(Number(value)) ? '--' : `${Number(value).toFixed(1)}%`; }
  function flowClass(value) { return Number(value) > 0 ? 'flow-in' : Number(value) < 0 ? 'flow-out' : ''; }
  function signalColor(value) { return Number(value) > 0 ? 'red' : Number(value) < 0 ? 'green' : 'default'; }
  function temperatureColor(value) { return Number(value) >= 60 ? '#cf1322' : Number(value) <= 40 ? '#07885a' : '#d48806'; }
  function resizeChart() { chart?.resize(); }

  onMounted(() => {
    loadOverview();
    window.addEventListener('resize', resizeChart);
  });
  onActivated(() => {
    if (loading.value) return;
    if (lastLoadAt && Date.now() - lastLoadAt < 60 * 1000) return;
    loadOverview(selectedGroup.value);
  });
  onBeforeUnmount(() => {
    window.removeEventListener('resize', resizeChart);
    chart?.dispose();
  });
</script>

<style scoped lang="less">
  .etf-capital-section { min-width: 0; border: 1px solid #e4eaf1; border-radius: 8px; margin: 4px 0 22px; padding: 14px; background: #fff; box-shadow: 0 8px 22px rgba(21, 35, 52, 0.05); }
  .capital-header { display: flex; align-items: center; justify-content: space-between; gap: 18px; min-height: 48px; border-bottom: 1px solid #eef2f6; margin-bottom: 12px; }
  .capital-title, .capital-title > div, .capital-actions, .panel-title, .panel-title > div, .signal-strip > div { display: flex; align-items: center; gap: 8px; }
  .capital-title { color: #b42318; }
  .capital-title > div { align-items: baseline; }
  .capital-title h2 { margin: 0; color: #172b3a; font-size: 16px; letter-spacing: 0; }
  .capital-title span, .panel-title span { color: #87919b; font-size: 12px; }
  .capital-note, .capital-error { margin-bottom: 12px; }
  .capital-summary { display: grid; grid-template-columns: repeat(6, minmax(0, 1fr)); overflow: hidden; border: 1px solid #e4eaf1; border-radius: 8px; background: #fbfcfe; }
  .capital-summary > div { min-height: 98px; border-right: 1px solid #edf0f3; padding: 13px 15px; display: flex; flex-direction: column; justify-content: center; }
  .capital-summary > div:last-child { border-right: 0; }
  .capital-summary span { color: #737d87; font-size: 12px; }
  .capital-summary strong { margin-top: 5px; color: #27313b; font-size: 18px; }
  .capital-summary small { margin-top: 4px; color: #8a939c; font-size: 11px; line-height: 1.4; }
  .temperature-item > div { display: flex; align-items: baseline; }
  .temperature-item > div small { margin-left: 3px; }
  .temperature-item :deep(.ant-progress) { margin-top: 5px; }
  .signal-strip { display: grid; grid-template-columns: 1fr 1.4fr 1.2fr; border: 1px solid #edf0f3; border-top: 0; padding: 9px 14px; background: #fff; }
  .signal-strip > div { min-width: 0; }
  .signal-strip span { color: #7a838d; font-size: 12px; }
  .signal-strip strong { overflow: hidden; color: #414b55; font-size: 12px; text-overflow: ellipsis; white-space: nowrap; }
  .capital-grid { display: grid; grid-template-columns: minmax(560px, 1.15fr) minmax(440px, .85fr); gap: 16px; margin-top: 16px; }
  .ranking-panel, .trend-panel, .disclosure-panel { min-width: 0; border: 1px solid #e5eaf0; border-radius: 8px; background: #fff; overflow: hidden; }
  .panel-title { justify-content: space-between; min-height: 44px; border-bottom: 1px solid #eef1f4; padding: 0 13px; }
  .panel-title > div { color: #8f1d18; }
  .panel-title strong { color: #27313b; font-size: 14px; }
  .capital-chart { width: 100%; height: 430px; }
  .etf-link { display: flex; min-width: 0; border: 0; padding: 0; background: transparent; flex-direction: column; text-align: left; cursor: pointer; }
  .etf-link strong { max-width: 165px; overflow: hidden; color: #26323c; font-size: 13px; text-overflow: ellipsis; white-space: nowrap; }
  .etf-link span { margin-top: 2px; color: #8a929b; font-size: 11px; }
  .disclosure-panel { margin-top: 16px; }
  .basis-note { display: flex; gap: 18px; border-top: 1px solid #eef1f4; margin-top: 12px; padding-top: 10px; color: #7b848d; font-size: 11px; line-height: 1.5; }
  .basis-note span { flex: 1; }
  .flow-in { color: #cf1322 !important; font-weight: 600; }
  .flow-out { color: #07885a !important; font-weight: 600; }
  :deep(.clickable-etf-row) { cursor: pointer; }
  :deep(.selected-etf-row) { background: #fff1f0; cursor: pointer; }
  :deep(.disabled-etf-row) { color: #9da4ab; background: #fafafa; }
  @media (max-width: 1380px) {
    .capital-summary { grid-template-columns: repeat(3, minmax(0, 1fr)); }
    .capital-summary > div:nth-child(3) { border-right: 0; }
    .capital-grid { grid-template-columns: 1fr; }
  }
  @media (max-width: 760px) {
    .capital-header { align-items: flex-start; flex-direction: column; padding-bottom: 10px; }
    .capital-title > div { align-items: flex-start; flex-direction: column; }
    .capital-actions { width: 100%; flex-wrap: wrap; }
    .capital-actions :deep(.ant-select) { width: 100% !important; }
    .capital-summary { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .capital-summary > div:nth-child(3) { border-right: 1px solid #edf0f3; }
    .capital-summary > div:nth-child(2n) { border-right: 0; }
    .signal-strip { grid-template-columns: 1fr; gap: 8px; }
    .capital-grid { display: block; }
    .trend-panel { margin-top: 14px; }
    .basis-note { flex-direction: column; gap: 5px; }
    .capital-chart { height: 360px; }
  }
</style>
