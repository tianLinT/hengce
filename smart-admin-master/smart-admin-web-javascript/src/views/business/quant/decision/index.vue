<template>
  <div class="decision-page">
    <header class="page-toolbar">
      <div>
        <h1>个股决策</h1>
        <p>持仓、风控、量价评分与历史验证</p>
      </div>
      <div class="toolbar-actions">
        <a-tooltip title="刷新持仓行情"><a-button :loading="overviewLoading" @click="loadOverview(true)"><ReloadOutlined /></a-button></a-tooltip>
        <a-button @click="openSetting"><SettingOutlined />账户设置</a-button>
        <a-button type="primary" @click="openPosition"><PlusOutlined />录入持仓</a-button>
      </div>
    </header>

    <section class="account-summary">
      <div class="summary-item"><span>账户总资金</span><strong>{{ formatMoney(overview.setting?.totalCapital) }}</strong></div>
      <div class="summary-item"><span>当前市值</span><strong>{{ formatMoney(overview.totalMarketValue) }}</strong></div>
      <div class="summary-item"><span>持仓盈亏</span><strong :class="profitClass(overview.totalProfitAmount)">{{ signedMoney(overview.totalProfitAmount) }}</strong></div>
      <div class="summary-item"><span>总仓位</span><strong>{{ formatPct(overview.totalPositionPct) }}</strong><small>上限 {{ formatPct(overview.setting?.maxTotalPositionPct) }}</small></div>
    </section>

    <a-alert class="research-alert" type="info" show-icon message="决策来自规则化量价模型，仅用于研究；系统不连接券商，也不会自动下单。" />

    <a-tabs v-model:activeKey="activeTab" class="decision-tabs">
      <a-tab-pane key="positions" tab="现有持仓">
        <a-table row-key="positionId" :loading="overviewLoading" :columns="positionColumns" :data-source="overview.positions" :scroll="{ x: 1380 }">
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'security'">
              <div class="security-cell"><strong>{{ record.securityName }}</strong><span>{{ record.symbol }} · {{ securityTypeName(record.securityType) }}</span></div>
            </template>
            <template v-else-if="column.dataIndex === 'positionAmount'">{{ formatMoney(record.positionAmount) }}</template>
            <template v-else-if="column.dataIndex === 'costPrice'">{{ formatPrice(record.costPrice) }}</template>
            <template v-else-if="column.dataIndex === 'currentPrice'">
              <a-tooltip :title="record.delayedFlag ? '实时行情不可用或已延迟，当前显示最近可用价格' : 'TickFlow实时行情'">
                <span>{{ formatPrice(record.currentPrice) }}</span><ClockCircleOutlined v-if="record.delayedFlag" class="delay-icon" />
              </a-tooltip>
            </template>
            <template v-else-if="column.dataIndex === 'marketValue'">{{ formatMoney(record.marketValue) }}</template>
            <template v-else-if="column.dataIndex === 'profitAmount'"><span :class="profitClass(record.profitAmount)">{{ signedMoney(record.profitAmount) }}</span></template>
            <template v-else-if="column.dataIndex === 'profitPct'"><span :class="profitClass(record.profitPct)">{{ signedPct(record.profitPct) }}</span></template>
            <template v-else-if="column.dataIndex === 'positionPct'">{{ formatPct(record.positionPct) }}</template>
            <template v-else-if="column.dataIndex === 'action'">
              <a-space>
                <a-tooltip title="生成买卖建议"><a-button type="text" size="small" @click="analyzePosition(record)"><LineChartOutlined />分析</a-button></a-tooltip>
                <a-tooltip title="编辑持仓"><a-button type="text" size="small" @click="editPosition(record)"><EditOutlined /></a-button></a-tooltip>
                <a-tooltip title="删除持仓"><a-button type="text" danger size="small" @click="removePosition(record)"><DeleteOutlined /></a-button></a-tooltip>
              </a-space>
            </template>
          </template>
          <template #emptyText><a-empty description="尚未录入持仓"><a-button type="primary" @click="openPosition">录入第一笔持仓</a-button></a-empty></template>
        </a-table>
      </a-tab-pane>

      <a-tab-pane key="candidates" tab="量化候选池">
        <QuantCandidatePool @analyze="analyzeCandidate" />
      </a-tab-pane>

      <a-tab-pane key="analysis" tab="决策分析">
        <div class="analysis-toolbar">
          <div class="target-picker" @click="openSecuritySearch('analysis')">
            <SearchOutlined />
            <div v-if="selectedSecurity"><strong>{{ selectedSecurity.securityName }}</strong><span>{{ selectedSecurity.symbol }}</span></div>
            <span v-else>搜索并选择股票、ETF或基金</span>
          </div>
          <a-button type="primary" :disabled="!selectedSecurity" :loading="analysisLoading" @click="runAnalysis(true)"><ThunderboltOutlined />开始分析</a-button>
        </div>

        <a-empty v-if="!decision" description="选择标的后生成决策" />
        <div v-else class="decision-result">
          <div class="decision-head">
            <div>
              <span class="decision-name">{{ decision.securityName }} <small>{{ decision.symbol }}</small></span>
              <div class="decision-meta">{{ decision.quoteDate || '--' }} · {{ decision.horizon }} · {{ decision.heldFlag ? '已持仓' : '未持仓' }}</div>
            </div>
            <div class="decision-action">
              <a-tag :color="actionColor(decision.action)">{{ decision.actionLabel }}</a-tag>
              <strong>{{ decision.totalScore ?? '--' }}<small>/100</small></strong>
              <span>置信度 {{ decision.confidence || '--' }}</span>
            </div>
          </div>

          <a-alert v-if="!decision.dataSufficient" type="warning" show-icon :message="decision.dataNote" />
          <template v-else>
            <div class="level-grid">
              <div><span>当前价格</span><strong>{{ formatPrice(decision.currentPrice) }}</strong></div>
              <div><span>参考区间</span><strong>{{ formatPrice(decision.entryLow) }} - {{ formatPrice(decision.entryHigh) }}</strong></div>
              <div class="risk-value"><span>ATR止损</span><strong>{{ formatPrice(decision.stopLoss) }}</strong></div>
              <div><span>第一目标</span><strong>{{ formatPrice(decision.targetPrice1) }}</strong></div>
              <div><span>第二目标</span><strong>{{ formatPrice(decision.targetPrice2) }}</strong></div>
              <div><span>建议仓位</span><strong>{{ formatPct(decision.recommendedPositionPct) }}</strong></div>
            </div>

            <div class="factor-section">
              <h3>因子评分</h3>
              <a-alert class="factor-help" type="info" show-icon message="当前五因子：趋势30、动量20、量价15、波动风险20、走势稳定性15。因子暂由后台 QuantDecisionEngine 固定计算，后台自定义管理尚未开放；后续应使用版本化配置并经过回测验证后再启用。" />
              <div class="factor-list">
                <div v-for="factor in decision.factors" :key="factor.factorCode" class="factor-row">
                  <div><strong>{{ factor.factorName }}</strong><span>{{ factor.status }} · {{ factor.description }}</span></div>
                  <a-progress :percent="factorPercent(factor)" :show-info="false" :stroke-color="factorColor(factor)" />
                  <b>{{ factor.score }}/{{ factor.maxScore }}</b>
                </div>
              </div>
            </div>

            <div class="explanation-grid">
              <section><h3><CheckCircleOutlined />判断依据</h3><ul><li v-for="item in decision.reasons" :key="item">{{ item }}</li></ul></section>
              <section><h3><WarningOutlined />风险提醒</h3><ul><li v-for="item in decision.risks" :key="item">{{ item }}</li></ul></section>
            </div>
          </template>
        </div>
      </a-tab-pane>

      <a-tab-pane key="backtest" tab="历史回测">
        <div class="backtest-toolbar">
          <a-button @click="openSecuritySearch('analysis')"><SearchOutlined />{{ selectedSecurity ? `${selectedSecurity.securityName} ${selectedSecurity.symbol}` : '选择回测标的' }}</a-button>
          <a-range-picker v-model:value="backtestRange" />
          <a-input-number v-model:value="backtestForm.initialCapital" :min="1000" :step="10000" addon-before="初始资金" />
          <a-button type="primary" :disabled="!selectedSecurity" :loading="backtestLoading" @click="runBacktest"><PlayCircleOutlined />执行回测</a-button>
        </div>
        <a-alert type="info" show-icon message="回测使用前一交易日评分、下一交易日开盘成交，并计入佣金、印花税和滑点。" />

        <a-empty v-if="!backtestResult" description="设置标的和日期后执行回测" />
        <template v-else>
          <section class="backtest-summary">
            <div><span>策略收益</span><strong :class="profitClass(backtestResult.totalReturnPct)">{{ signedPct(backtestResult.totalReturnPct) }}</strong></div>
            <div><span>同期基准</span><strong :class="profitClass(backtestResult.benchmarkReturnPct)">{{ signedPct(backtestResult.benchmarkReturnPct) }}</strong></div>
            <div><span>年化收益</span><strong :class="profitClass(backtestResult.annualizedReturnPct)">{{ signedPct(backtestResult.annualizedReturnPct) }}</strong></div>
            <div><span>最大回撤</span><strong class="price-down">{{ formatPct(backtestResult.maxDrawdownPct) }}</strong></div>
            <div><span>胜率</span><strong>{{ formatPct(backtestResult.winRatePct) }}</strong></div>
            <div><span>交易次数</span><strong>{{ backtestResult.tradeCount }}</strong></div>
          </section>
          <div ref="equityChartRef" class="equity-chart"></div>
          <h3 class="trade-title">交易记录</h3>
          <a-table size="small" row-key="buyDate" :columns="tradeColumns" :data-source="backtestResult.trades" :pagination="{ pageSize: 10 }">
            <template #bodyCell="{ column, record }">
              <template v-if="['buyPrice', 'sellPrice'].includes(column.dataIndex)">{{ formatPrice(record[column.dataIndex]) }}</template>
              <template v-else-if="column.dataIndex === 'profitAmount'"><span :class="profitClass(record.profitAmount)">{{ signedMoney(record.profitAmount) }}</span></template>
              <template v-else-if="column.dataIndex === 'returnPct'"><span :class="profitClass(record.returnPct)">{{ signedPct(record.returnPct) }}</span></template>
            </template>
          </a-table>
        </template>
      </a-tab-pane>
    </a-tabs>

    <a-modal v-model:open="positionVisible" :title="positionForm.positionId ? '编辑持仓' : '录入现有持仓'" width="680px" :confirm-loading="positionSaving" @ok="savePosition">
      <a-form :model="positionForm" :label-col="{ span: 6 }">
        <a-form-item label="股票 / 基金" required>
          <a-button v-if="!positionForm.securityId" block @click="openSecuritySearch('position')"><SearchOutlined />搜索标的</a-button>
          <div v-else class="selected-target"><div><strong>{{ positionSecurity.securityName }}</strong><span>{{ positionSecurity.symbol }} · {{ securityTypeName(positionSecurity.securityType) }}</span></div><a-button v-if="!positionForm.positionId" type="link" @click="openSecuritySearch('position')">更换</a-button></div>
        </a-form-item>
        <a-row :gutter="16">
          <a-col :span="12"><a-form-item label="持仓数量" :label-col="{ span: 10 }" required><a-input-number v-model:value="positionForm.quantity" :min="0.0001" :precision="4" style="width:100%" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="可用数量" :label-col="{ span: 10 }"><a-input-number v-model:value="positionForm.availableQuantity" :min="0" :precision="4" style="width:100%" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="成本价" :label-col="{ span: 10 }" required><a-input-number v-model:value="positionForm.costPrice" :min="0.000001" :precision="6" style="width:100%" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="持仓金额" :label-col="{ span: 10 }"><a-input-number v-model:value="positionForm.positionAmount" :min="0.01" :precision="2" style="width:100%" placeholder="自动计算" /></a-form-item></a-col>
        </a-row>
        <a-form-item label="首次买入日期"><a-date-picker v-model:value="positionForm.firstBuyDate" style="width:100%" /></a-form-item>
        <a-form-item label="备注"><a-textarea v-model:value="positionForm.remark" :rows="3" maxlength="255" /></a-form-item>
      </a-form>
    </a-modal>

    <a-modal v-model:open="settingVisible" title="账户与风控设置" :confirm-loading="settingSaving" @ok="saveSetting">
      <a-form :model="settingForm" :label-col="{ span: 8 }">
        <a-form-item label="账户总资金" required><a-input-number v-model:value="settingForm.totalCapital" :min="1" :precision="2" style="width:100%" /></a-form-item>
        <a-form-item label="总仓位上限" required><a-input-number v-model:value="settingForm.maxTotalPositionPct" :min="1" :max="100" addon-after="%" style="width:100%" /></a-form-item>
        <a-form-item label="单只仓位上限" required><a-input-number v-model:value="settingForm.maxSinglePositionPct" :min="1" :max="100" addon-after="%" style="width:100%" /></a-form-item>
        <a-form-item label="风险偏好"><a-segmented v-model:value="settingForm.riskProfile" :options="riskOptions" block /><div class="setting-help">稳健=建议仓位×60%，均衡=×80%，进取=×100%；只影响建议仓位，不改变技术评分。</div></a-form-item>
      </a-form>
    </a-modal>

    <a-modal v-model:open="securityVisible" title="选择股票、ETF或基金" :footer="null" width="760px">
      <a-input-search v-model:value="securityKeyword" placeholder="输入代码或名称" :loading="securityLoading" @search="searchSecurities" />
      <a-table class="security-table" size="small" row-key="securityId" :loading="securityLoading" :columns="securityColumns" :data-source="securityResults" :pagination="false">
        <template #bodyCell="{ column, record }"><template v-if="column.dataIndex === 'action'"><a-button type="primary" size="small" @click="chooseSecurity(record)">选择</a-button></template></template>
      </a-table>
    </a-modal>
  </div>
</template>

<script setup>
  import { nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue';
  import dayjs from 'dayjs';
  import * as echarts from 'echarts';
  import { message, Modal } from 'ant-design-vue';
  import { CheckCircleOutlined, ClockCircleOutlined, DeleteOutlined, EditOutlined, LineChartOutlined, PlayCircleOutlined, PlusOutlined, ReloadOutlined, SearchOutlined, SettingOutlined, ThunderboltOutlined, WarningOutlined } from '@ant-design/icons-vue';
  import { quantApi } from '/@/api/business/quant/quant-api';
  import { quantDecisionApi } from '/@/api/business/quant/quant-decision-api';
  import QuantCandidatePool from './components/quant-candidate-pool.vue';

  const activeTab = ref('positions');
  const overviewLoading = ref(false);
  const overview = reactive({ setting: {}, positions: [], totalPositionAmount: 0, totalMarketValue: 0, totalProfitAmount: 0, totalProfitPct: 0, totalPositionPct: 0 });
  const positionVisible = ref(false);
  const positionSaving = ref(false);
  const positionForm = reactive(emptyPosition());
  const positionSecurity = reactive({});
  const settingVisible = ref(false);
  const settingSaving = ref(false);
  const settingForm = reactive({ totalCapital: 100000, maxTotalPositionPct: 70, maxSinglePositionPct: 10, riskProfile: 'BALANCED' });
  const securityVisible = ref(false);
  const securityLoading = ref(false);
  const securityKeyword = ref('');
  const securityResults = ref([]);
  const securityPurpose = ref('analysis');
  const selectedSecurity = ref(null);
  const decision = ref(null);
  const analysisLoading = ref(false);
  const backtestLoading = ref(false);
  const backtestResult = ref(null);
  const backtestRange = ref([]);
  const backtestForm = reactive({ initialCapital: 100000, commissionRate: 0.00025, stampDutyRate: 0.0005, slippageRate: 0.001 });
  const equityChartRef = ref();
  let equityChart;

  const riskOptions = [{ label: '稳健 60%', value: 'CONSERVATIVE' }, { label: '均衡 80%', value: 'BALANCED' }, { label: '进取 100%', value: 'AGGRESSIVE' }];
  const positionColumns = [
    { title: '标的', dataIndex: 'security', width: 180, fixed: 'left' }, { title: '数量/份额', dataIndex: 'quantity', width: 110, align: 'right' },
    { title: '可用数量', dataIndex: 'availableQuantity', width: 110, align: 'right' }, { title: '成本价', dataIndex: 'costPrice', width: 100, align: 'right' },
    { title: '投入金额', dataIndex: 'positionAmount', width: 120, align: 'right' }, { title: '现价', dataIndex: 'currentPrice', width: 110, align: 'right' },
    { title: '当前市值', dataIndex: 'marketValue', width: 120, align: 'right' }, { title: '持仓盈亏', dataIndex: 'profitAmount', width: 120, align: 'right' },
    { title: '收益率', dataIndex: 'profitPct', width: 100, align: 'right' }, { title: '账户仓位', dataIndex: 'positionPct', width: 100, align: 'right' },
    { title: '首次买入', dataIndex: 'firstBuyDate', width: 120 }, { title: '操作', dataIndex: 'action', width: 170, fixed: 'right' },
  ];
  const securityColumns = [{ title: '代码', dataIndex: 'symbol', width: 150 }, { title: '名称', dataIndex: 'securityName' }, { title: '类型', dataIndex: 'securityType', width: 100 }, { title: '市场', dataIndex: 'market', width: 80 }, { title: '操作', dataIndex: 'action', width: 80 }];
  const tradeColumns = [{ title: '买入日期', dataIndex: 'buyDate' }, { title: '买入价', dataIndex: 'buyPrice', align: 'right' }, { title: '卖出日期', dataIndex: 'sellDate' }, { title: '卖出价', dataIndex: 'sellPrice', align: 'right' }, { title: '数量', dataIndex: 'quantity', align: 'right' }, { title: '盈亏', dataIndex: 'profitAmount', align: 'right' }, { title: '收益率', dataIndex: 'returnPct', align: 'right' }, { title: '退出原因', dataIndex: 'exitReason' }];

  function emptyPosition() { return { positionId: undefined, securityId: undefined, quantity: undefined, availableQuantity: undefined, costPrice: undefined, positionAmount: undefined, firstBuyDate: undefined, remark: '' }; }

  async function loadOverview(forceRefresh = false) {
    overviewLoading.value = true;
    try { Object.assign(overview, (await quantDecisionApi.getOverview(forceRefresh)).data); }
    finally { overviewLoading.value = false; }
  }

  function openPosition() { Object.assign(positionForm, emptyPosition()); Object.keys(positionSecurity).forEach((key) => delete positionSecurity[key]); positionVisible.value = true; }
  function editPosition(record) { Object.assign(positionForm, { positionId: record.positionId, securityId: record.securityId, quantity: record.quantity, availableQuantity: record.availableQuantity, costPrice: record.costPrice, positionAmount: record.positionAmount, firstBuyDate: record.firstBuyDate ? dayjs(record.firstBuyDate) : undefined, remark: record.remark }); Object.assign(positionSecurity, record); positionVisible.value = true; }
  async function savePosition() {
    if (!positionForm.securityId || !positionForm.quantity || !positionForm.costPrice) return message.warning('请选择标的并填写持仓数量和成本价');
    positionSaving.value = true;
    try {
      await quantDecisionApi.savePosition({ ...positionForm, firstBuyDate: positionForm.firstBuyDate?.format('YYYY-MM-DD') });
      message.success('持仓已保存'); positionVisible.value = false; await loadOverview(true);
    } finally { positionSaving.value = false; }
  }
  function removePosition(record) { Modal.confirm({ title: '删除持仓', content: `确认删除“${record.securityName}”的当前持仓吗？`, okType: 'danger', onOk: async () => { await quantDecisionApi.deletePosition(record.positionId); message.success('持仓已删除'); await loadOverview(); } }); }

  function openSetting() { Object.assign(settingForm, overview.setting || {}); settingVisible.value = true; }
  async function saveSetting() {
    if (Number(settingForm.maxSinglePositionPct) > Number(settingForm.maxTotalPositionPct)) return message.warning('单只仓位上限不能大于总仓位上限');
    settingSaving.value = true;
    try { await quantDecisionApi.saveSetting(settingForm); message.success('账户设置已保存'); settingVisible.value = false; await loadOverview(); }
    finally { settingSaving.value = false; }
  }

  function openSecuritySearch(purpose) { securityPurpose.value = purpose; securityKeyword.value = ''; securityResults.value = []; securityVisible.value = true; }
  async function searchSecurities() {
    if (!securityKeyword.value.trim()) return message.warning('请输入股票、ETF或基金代码/名称');
    securityLoading.value = true;
    try { securityResults.value = (await quantApi.querySecurities({ searchWord: securityKeyword.value, pageNum: 1, pageSize: 20 })).data.list; }
    finally { securityLoading.value = false; }
  }
  function chooseSecurity(record) {
    if (securityPurpose.value === 'position') { positionForm.securityId = record.securityId; Object.assign(positionSecurity, record); }
    else { selectedSecurity.value = record; decision.value = null; backtestResult.value = null; }
    securityVisible.value = false;
  }
  function analyzePosition(record) { selectedSecurity.value = record; activeTab.value = 'analysis'; runAnalysis(false); }
  function analyzeCandidate(record) { selectedSecurity.value = record; activeTab.value = 'analysis'; runAnalysis(false); }
  async function runAnalysis(forceRefresh) {
    if (!selectedSecurity.value) return;
    analysisLoading.value = true;
    try { decision.value = (await quantDecisionApi.analyze({ securityId: selectedSecurity.value.securityId, forceRefresh })).data; }
    finally { analysisLoading.value = false; }
  }
  async function runBacktest() {
    if (!selectedSecurity.value) return;
    backtestLoading.value = true;
    try {
      const range = backtestRange.value || [];
      backtestResult.value = (await quantDecisionApi.backtest({ ...backtestForm, securityId: selectedSecurity.value.securityId, startDate: range[0]?.format('YYYY-MM-DD'), endDate: range[1]?.format('YYYY-MM-DD') })).data;
      await nextTick(); renderEquityChart();
    } finally { backtestLoading.value = false; }
  }

  function renderEquityChart() {
    if (!equityChartRef.value || !backtestResult.value) return;
    equityChart ||= echarts.init(equityChartRef.value);
    const points = backtestResult.value.equityCurve || [];
    equityChart.setOption({ animation: false, tooltip: { trigger: 'axis' }, legend: { data: ['策略资金', '同期基准'] }, grid: { left: 68, right: 24, top: 48, bottom: 40 }, xAxis: { type: 'category', boundaryGap: false, data: points.map((item) => item.tradeDate) }, yAxis: { type: 'value', scale: true }, series: [{ name: '策略资金', type: 'line', showSymbol: false, data: points.map((item) => item.strategyEquity), lineStyle: { color: '#1677ff', width: 2 } }, { name: '同期基准', type: 'line', showSymbol: false, data: points.map((item) => item.benchmarkEquity), lineStyle: { color: '#7a8089', width: 1 } }] });
    equityChart.resize();
  }

  function formatMoney(value) { return value == null ? '--' : `¥${Number(value).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`; }
  function signedMoney(value) { if (value == null) return '--'; const n = Number(value); return `${n > 0 ? '+' : ''}${formatMoney(n)}`; }
  function formatPrice(value) { return value == null ? '--' : Number(value).toFixed(Number(value) < 10 ? 3 : 2); }
  function formatPct(value) { return value == null ? '--' : `${Number(value).toFixed(2)}%`; }
  function signedPct(value) { if (value == null) return '--'; return `${Number(value) > 0 ? '+' : ''}${Number(value).toFixed(2)}%`; }
  function profitClass(value) { return Number(value) > 0 ? 'price-up' : Number(value) < 0 ? 'price-down' : ''; }
  function securityTypeName(type) { return ({ STOCK: '股票', ETF: 'ETF', FUND: '基金', INDEX: '指数' })[type] || type || '其他'; }
  function actionColor(action) { return ({ BUY: 'red', ADD: 'volcano', HOLD: 'green', REDUCE: 'orange', SELL: 'purple', WAIT: 'default' })[action] || 'default'; }
  function factorPercent(factor) { return Math.round(Number(factor.score) / Number(factor.maxScore) * 100); }
  function factorColor(factor) { const pct = factorPercent(factor); return pct >= 75 ? '#168f63' : pct >= 50 ? '#1677ff' : '#d46b08'; }

  function resizeChart() { equityChart?.resize(); }
  onMounted(() => { loadOverview(); window.addEventListener('resize', resizeChart); });
  onBeforeUnmount(() => { window.removeEventListener('resize', resizeChart); equityChart?.dispose(); });
</script>

<style scoped lang="less">
  .decision-page { min-height: 100%; padding: 18px 20px 28px; background: #f5f7f9; color: #1f2329; }
  .page-toolbar { display: flex; align-items: center; justify-content: space-between; gap: 20px; margin-bottom: 16px; }
  .page-toolbar h1 { margin: 0; font-size: 22px; line-height: 1.4; letter-spacing: 0; }
  .page-toolbar p { margin: 3px 0 0; color: #7a8089; }
  .toolbar-actions { display: flex; gap: 8px; }
  .account-summary, .backtest-summary { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); border: 1px solid #e4e8ed; background: #fff; border-radius: 6px; margin-bottom: 12px; }
  .summary-item, .backtest-summary > div { min-height: 90px; padding: 16px 20px; border-right: 1px solid #edf0f3; display: flex; flex-direction: column; justify-content: center; }
  .summary-item:last-child { border-right: 0; }
  .summary-item span, .backtest-summary span { color: #7a8089; font-size: 13px; }
  .summary-item strong, .backtest-summary strong { margin-top: 5px; font-size: 22px; line-height: 1.25; letter-spacing: 0; }
  .summary-item small { color: #9aa0a8; }
  .research-alert { margin-bottom: 12px; }
  .decision-tabs { padding: 0 16px 18px; border: 1px solid #e4e8ed; background: #fff; border-radius: 6px; }
  .security-cell, .selected-target > div { display: flex; flex-direction: column; }
  .security-cell span, .selected-target span { color: #7a8089; font-size: 12px; }
  .delay-icon { margin-left: 5px; color: #d46b08; }
  .price-up { color: #cf1322; }
  .price-down { color: #07885a; }
  .analysis-toolbar, .backtest-toolbar { display: flex; align-items: center; gap: 10px; margin-bottom: 16px; flex-wrap: wrap; }
  .target-picker { width: min(460px, 100%); min-height: 40px; padding: 7px 12px; border: 1px solid #d9d9d9; border-radius: 6px; display: flex; align-items: center; gap: 10px; cursor: pointer; background: #fff; }
  .target-picker > div { display: flex; gap: 8px; align-items: baseline; }
  .target-picker span { color: #7a8089; }
  .decision-result { border-top: 1px solid #edf0f3; padding-top: 20px; }
  .decision-head { display: flex; align-items: center; justify-content: space-between; gap: 16px; margin-bottom: 18px; }
  .decision-name { font-size: 20px; font-weight: 600; }
  .decision-name small { color: #7a8089; font-size: 13px; font-weight: 400; }
  .decision-meta { color: #7a8089; margin-top: 4px; }
  .decision-action { display: flex; align-items: center; gap: 12px; }
  .decision-action :deep(.ant-tag) { font-size: 16px; padding: 5px 13px; }
  .decision-action strong { font-size: 28px; }
  .decision-action strong small, .decision-action > span { color: #7a8089; font-size: 12px; }
  .level-grid { display: grid; grid-template-columns: repeat(6, minmax(0, 1fr)); border: 1px solid #e4e8ed; border-radius: 6px; margin-bottom: 20px; }
  .level-grid > div { padding: 14px; border-right: 1px solid #edf0f3; display: flex; flex-direction: column; }
  .level-grid > div:last-child { border-right: 0; }
  .level-grid span { color: #7a8089; font-size: 12px; }
  .level-grid strong { margin-top: 5px; font-size: 16px; }
  .level-grid .risk-value strong { color: #07885a; }
  .factor-section h3, .explanation-grid h3, .trade-title { font-size: 15px; margin: 0 0 12px; }
  .factor-help { margin: 0 0 14px; }
  .setting-help { margin-top: 8px; color: #707780; font-size: 12px; line-height: 1.6; }
  .factor-list { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px 28px; }
  .factor-row { display: grid; grid-template-columns: minmax(160px, 1fr) minmax(100px, 1fr) 48px; align-items: center; gap: 12px; }
  .factor-row > div { display: flex; flex-direction: column; }
  .factor-row span { color: #7a8089; font-size: 12px; }
  .factor-row b { text-align: right; }
  .explanation-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 30px; border-top: 1px solid #edf0f3; margin-top: 20px; padding-top: 18px; }
  .explanation-grid h3 { display: flex; align-items: center; gap: 7px; }
  .explanation-grid ul { padding-left: 20px; margin: 0; line-height: 1.9; color: #565c65; }
  .backtest-summary { grid-template-columns: repeat(6, minmax(0, 1fr)); margin-top: 16px; }
  .backtest-summary > div { min-height: 78px; padding: 12px 16px; }
  .backtest-summary > div:last-child { border-right: 0; }
  .backtest-summary strong { font-size: 18px; }
  .equity-chart { width: 100%; height: 360px; margin: 8px 0 20px; }
  .selected-target { min-height: 32px; padding: 5px 10px; border: 1px solid #d9d9d9; border-radius: 6px; display: flex; align-items: center; justify-content: space-between; }
  .security-table { margin-top: 12px; }
  @media (max-width: 1100px) {
    .level-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); }
    .level-grid > div:nth-child(3) { border-right: 0; }
    .backtest-summary { grid-template-columns: repeat(3, minmax(0, 1fr)); }
  }
  @media (max-width: 760px) {
    .decision-page { padding: 12px; }
    .page-toolbar, .decision-head { align-items: flex-start; flex-direction: column; }
    .toolbar-actions { width: 100%; flex-wrap: wrap; }
    .account-summary { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .summary-item:nth-child(2) { border-right: 0; }
    .factor-list, .explanation-grid { grid-template-columns: 1fr; }
    .factor-row { grid-template-columns: minmax(130px, 1fr) minmax(80px, 1fr) 44px; }
    .decision-action { flex-wrap: wrap; }
  }
</style>
