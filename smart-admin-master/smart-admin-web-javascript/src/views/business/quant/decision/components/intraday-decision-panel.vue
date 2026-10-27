<template>
  <section class="intraday-panel">
    <div class="panel-head">
      <div>
        <div class="title-line">
          <h3>盘中分时判断</h3>
          <a-tag v-if="result?.shadowMode" color="gold">影子模式</a-tag>
          <a-tag v-if="result" :color="statusColor">{{ marketStatusLabel }}</a-tag>
          <a-tag v-if="result" :color="tradabilityColor">{{ tradabilityLabel }}</a-tag>
          <a-tag v-if="result?.secondaryConfirmationStatus && result.secondaryConfirmationStatus !== 'NOT_APPLICABLE'" :color="secondaryConfirmationColor">{{ secondaryConfirmationLabel }}</a-tag>
          <a-tag v-if="result?.validUntil" :color="expired ? 'red' : 'green'">{{ expired ? '结果已过期' : `有效 ${remainingText}` }}</a-tag>
        </div>
        <p>日线决定方向，5分钟形成主信号，1分钟确认新增买入时机；仅供研究和人工操作参考。</p>
      </div>
      <a-button :type="result ? 'default' : 'primary'" :disabled="!securityId" :loading="loading" @click="loadDecision(true)">
        <ReloadOutlined v-if="result" />{{ decisionButtonText }}
      </a-button>
    </div>

    <a-empty v-if="!result" :description="securityId ? '点击生成当前标的的盘中判断' : '请先选择并分析标的'" />
    <template v-else>
      <div class="decision-strip" :class="actionClass">
        <div>
          <span>当前参考</span>
          <strong>{{ result.actionLabel || '--' }}</strong>
          <small>{{ result.executionNote || '当前结果不会触发任何真实委托。' }}</small>
        </div>
        <div class="score-pair">
          <span><b>{{ result.dailyScore ?? '--' }}</b><small>日线</small></span>
          <span><b>{{ result.intradayScore ?? '--' }}</b><small>盘中</small></span>
        </div>
      </div>

      <a-alert v-if="result.stale" class="panel-alert" type="warning" show-icon message="分钟行情已过期，本次判断不允许作为交易参考。" />
      <a-alert v-if="expired" class="panel-alert" type="warning" show-icon message="盘中判断已超过有效期，请重新刷新后再参考。" />
      <a-alert v-if="result.blockReason" class="panel-alert" :type="result.rawAction === 'STOP_LOSS' || result.rawAction === 'SELL_EXIT' ? 'error' : 'warning'" show-icon :message="`${result.actionLabel || '当前信号'}，但${result.blockReason}`" />
      <a-alert v-if="result.warnings?.length" class="panel-alert" type="warning" show-icon :message="result.warnings.join('；')" />

      <div class="quote-meta">
        <span>行情时间 {{ formatTime(result.quoteTime) }}</span>
        <span>结果有效至 {{ formatTime(result.validUntil) }}<b v-if="result.validUntil" :class="{ expired }"> · {{ expired ? '已过期' : `剩余${remainingText}` }}</b></span>
        <span>策略 {{ result.configName || '--' }} v{{ result.configVersion || '--' }}</span>
        <span v-if="result.secondaryConfirmationStatus && result.secondaryConfirmationStatus !== 'NOT_APPLICABLE'">1分钟确认 {{ result.secondaryConfirmationNote || '--' }}</span>
        <span>价格口径 {{ result.priceBasis || '--' }}</span>
        <span>追踪号 {{ result.traceId || '--' }}</span>
      </div>

      <div class="metric-grid">
        <div><span>当前价格</span><strong>{{ formatPrice(result.currentPrice) }}</strong></div>
        <div><span>VWAP</span><strong>{{ formatPrice(result.features?.vwap) }}</strong></div>
        <div><span>EMA5 / EMA10</span><strong>{{ formatPrice(result.features?.ema5) }} / {{ formatPrice(result.features?.ema10) }}</strong></div>
        <div><span>量比</span><strong>{{ formatNumber(result.features?.volumeRatio, 2) }}</strong></div>
        <div><span>参考进入区间</span><strong>{{ formatPrice(result.entryLow) }} - {{ formatPrice(result.entryHigh) }}</strong></div>
        <div class="risk"><span>风险止损</span><strong>{{ formatPrice(result.stopLoss) }}</strong></div>
        <div><span>参考目标</span><strong>{{ formatPrice(result.targetPrice) }}</strong></div>
        <div><span>VWAP偏离</span><strong>{{ signedPct(result.features?.priceToVwapPct) }}</strong></div>
      </div>

      <div v-if="result.features?.macd != null || result.features?.kdjK != null || result.features?.bollingerMiddle != null" class="indicator-evidence">
        <span v-if="result.features?.macd != null">MACD <b>{{ formatNumber(result.features.macd, 4) }}</b> / 信号 <b>{{ formatNumber(result.features.macdSignal, 4) }}</b> / 柱 <b>{{ formatNumber(result.features.macdHistogram, 4) }}</b></span>
        <span v-if="result.features?.kdjK != null">KDJ <b>{{ formatNumber(result.features.kdjK, 2) }}</b> / <b>{{ formatNumber(result.features.kdjD, 2) }}</b> / <b>{{ formatNumber(result.features.kdjJ, 2) }}</b></span>
        <span v-if="result.features?.bollingerMiddle != null">布林带 <b>{{ formatPrice(result.features.bollingerLower) }}</b> - <b>{{ formatPrice(result.features.bollingerMiddle) }}</b> - <b>{{ formatPrice(result.features.bollingerUpper) }}</b></span>
        <small>技术指标仅作证据展示，当前不参与盘中评分。</small>
      </div>

      <div class="position-reference">
        <div><span>当前持仓</span><strong>{{ formatQuantity(result.heldQuantity) }}</strong></div>
        <div><span>T+1可用数量</span><strong>{{ formatQuantity(result.availableQuantity) }}</strong></div>
        <div><span>参考操作数量</span><strong>{{ formatQuantity(result.recommendedTradeQuantity) }}</strong></div>
        <div><span>参考操作金额</span><strong>{{ formatMoney(result.recommendedTradeAmount) }}</strong></div>
        <div><span>参考目标仓位</span><strong>{{ formatPct(result.targetPositionPct) }}</strong></div>
      </div>
      <div class="adoption-card">
        <div class="adoption-main">
          <div>
            <h4>信号采纳记录</h4>
            <p v-if="latestAdoption">已记录：<a-tag :color="adoptionStatusColor(latestAdoption.adoptionStatus)">{{ latestAdoption.adoptionStatusLabel }}</a-tag><span>{{ formatTime(latestAdoption.updateTime) }}</span></p>
            <p v-else>记录人工是否执行，后续可用于评估盘中信号质量。</p>
          </div>
          <a-space wrap>
            <a-button size="small" type="primary" :disabled="!result.decisionId" @click="openAdoption('EXECUTED')">已执行</a-button>
            <a-button size="small" :disabled="!result.decisionId" @click="openAdoption('WATCHED')">观察未执行</a-button>
            <a-button size="small" danger :disabled="!result.decisionId" @click="openAdoption('IGNORED')">忽略</a-button>
          </a-space>
        </div>
        <div v-if="recentAdoptions.length" class="adoption-recent">
          <span v-for="item in recentAdoptions.slice(0, 4)" :key="item.adoptionId">
            {{ formatTime(item.updateTime) }} · {{ item.adoptionStatusLabel }}<b v-if="item.executionAmount"> · {{ formatMoney(item.executionAmount) }}</b>
          </span>
        </div>
      </div>

      <div v-if="result.features?.factors?.length" class="factor-grid">
        <div v-for="factor in result.features.factors" :key="factor.code">
          <div><strong>{{ factor.name }}</strong><span>{{ factor.status }}</span></div>
          <a-progress :percent="factorPercent(factor)" :show-info="false" :stroke-color="factorColor(factor)" />
          <b>{{ factor.score }}/{{ factor.maxScore }}</b>
          <small>{{ factor.description }}</small>
        </div>
      </div>

      <div class="explain-grid">
        <section><h4>判断依据</h4><ul><li v-for="item in result.reasons || []" :key="item">{{ item }}</li></ul></section>
        <section><h4>风险与限制</h4><ul><li v-for="item in riskItems" :key="item">{{ item }}</li></ul></section>
      </div>
      <p class="disclaimer">本模块不连接券商、不生成委托、不自动交易。请结合实时行情、可用资金和可卖数量人工复核。</p>
    </template>

    <a-modal v-model:open="adoptionVisible" title="记录信号采纳" :confirm-loading="adoptionLoading" ok-text="保存记录" @ok="saveAdoption">
      <a-form layout="vertical">
        <a-form-item label="采纳状态">
          <a-tag :color="adoptionStatusColor(adoptionForm.adoptionStatus)">{{ adoptionStatusLabel(adoptionForm.adoptionStatus) }}</a-tag>
        </a-form-item>
        <template v-if="adoptionForm.adoptionStatus === 'EXECUTED'">
          <a-form-item label="执行价格">
            <a-input-number v-model:value="adoptionForm.executionPrice" :min="0" :precision="4" style="width: 100%" @change="refreshAdoptionAmount" />
          </a-form-item>
          <a-form-item label="执行数量">
            <a-input-number v-model:value="adoptionForm.executionQuantity" :min="0" :precision="4" style="width: 100%" @change="refreshAdoptionAmount" />
          </a-form-item>
          <a-form-item label="执行金额">
            <a-input-number v-model:value="adoptionForm.executionAmount" :min="0" :precision="2" style="width: 100%" />
          </a-form-item>
          <a-form-item label="执行时间">
            <a-date-picker v-model:value="adoptionForm.executionTime" show-time style="width: 100%" />
          </a-form-item>
        </template>
        <a-form-item label="备注">
          <a-textarea v-model:value="adoptionForm.remark" :rows="3" placeholder="例如：已按参考价附近人工买入；或因为流动性/仓位原因暂不执行" />
        </a-form-item>
      </a-form>
    </a-modal>
  </section>
</template>

<script setup>
  import { computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, reactive, ref, watch } from 'vue';
  import dayjs from 'dayjs';
  import { ReloadOutlined } from '@ant-design/icons-vue';
  import { message } from 'ant-design-vue';
  import { quantDecisionApi } from '/@/api/business/quant/quant-decision-api';

  const props = defineProps({ securityId: { type: [Number, String], default: undefined } });
  const loading = ref(false);
  const result = ref(null);
  const nowTick = ref(Date.now());
  const latestAdoption = ref(null);
  const recentAdoptions = ref([]);
  const adoptionVisible = ref(false);
  const adoptionLoading = ref(false);
  const adoptionForm = reactive({
    decisionId: undefined,
    adoptionStatus: 'EXECUTED',
    executionPrice: undefined,
    executionQuantity: undefined,
    executionAmount: undefined,
    executionTime: undefined,
    remark: '',
  });
  let tickTimer = null;

  const actionClass = computed(() => `action-${String(result.value?.action || 'NO_DATA').toLowerCase()}`);
  const expired = computed(() => {
    if (!result.value?.validUntil) return false;
    const expireAt = dayjs(result.value.validUntil).valueOf();
    return Number.isFinite(expireAt) && expireAt <= nowTick.value;
  });
  const remainingText = computed(() => {
    if (!result.value?.validUntil) return '--';
    const diff = dayjs(result.value.validUntil).valueOf() - nowTick.value;
    if (!Number.isFinite(diff) || diff <= 0) return '0秒';
    const seconds = Math.ceil(diff / 1000);
    if (seconds < 60) return `${seconds}秒`;
    const minutes = Math.floor(seconds / 60);
    const rest = seconds % 60;
    return `${minutes}分${rest.toString().padStart(2, '0')}秒`;
  });
  const decisionButtonText = computed(() => expired.value ? '重新生成盘中判断' : result.value ? '刷新盘中判断' : '生成盘中判断');
  const continuousStatuses = ['TRADING', 'TRADING_AM', 'TRADING_PM'];
  const statusColor = computed(() => continuousStatuses.includes(result.value?.marketStatus) ? 'green' : result.value?.stale ? 'red' : 'default');
  const marketStatusLabel = computed(() => ({
    PRE_OPEN: '盘前', AUCTION_CANCELABLE: '集合竞价（可撤单）', AUCTION_LOCKED: '集合竞价（不可撤单）',
    PRE_OPEN_WAIT: '开盘等待', TRADING: '交易中', TRADING_AM: '上午交易', LUNCH_BREAK: '午间休市',
    TRADING_PM: '下午交易', CLOSED: '已收盘', NO_DATA: '无行情',
  }[result.value?.marketStatus] || result.value?.marketStatus || '状态未知'));
  const tradabilityLabel = computed(() => ({
    TRADEABLE: '市场可交易', STALE_QUOTE: '行情过期', AUCTION_ONLY: '竞价阶段', MARKET_CLOSED: '非交易时段',
    LIMIT_UP_PRICE: '涨停不可买', LIMIT_UP_WEAK_SEAL: '涨停弱封', LIMIT_UP_SEALED: '涨停封单', LIMIT_UP_STRONG_SEAL: '强封涨停', LIMIT_UP_BROKEN_RISK: '炸板风险',
    LIMIT_DOWN_PRICE: '跌停不可卖', LIMIT_DOWN_WEAK_SEAL: '跌停弱封', LIMIT_DOWN_SEALED: '跌停封单', LIMIT_DOWN_STRONG_SEAL: '强封跌停',
    LOW_LIQUIDITY: '流动性不足',
    PRICE_BASIS_MISMATCH: '价格口径异常', SECONDARY_CONFIRMATION_BLOCKED: '等待1分钟确认', UNKNOWN: '成交状态未知',
  }[result.value?.tradability] || result.value?.tradability || '成交状态未知'));
  const tradabilityColor = computed(() => result.value?.executable ? 'green' : ['LIMIT_DOWN_PRICE', 'LIMIT_DOWN_WEAK_SEAL', 'LIMIT_DOWN_SEALED', 'LIMIT_DOWN_STRONG_SEAL', 'LIMIT_UP_BROKEN_RISK', 'PRICE_BASIS_MISMATCH', 'STALE_QUOTE'].includes(result.value?.tradability) ? 'red' : 'orange');
  const secondaryConfirmationLabel = computed(() => ({
    CONFIRMED: '1分钟确认通过', REJECTED: '1分钟方向未确认', INSUFFICIENT: '1分钟等待确认',
    GAPPED: '1分钟数据不连续', UNAVAILABLE: '1分钟确认不可用',
  }[result.value?.secondaryConfirmationStatus] || result.value?.secondaryConfirmationStatus || '1分钟确认未知'));
  const secondaryConfirmationColor = computed(() => result.value?.secondaryConfirmationStatus === 'CONFIRMED'
    ? 'green' : result.value?.secondaryConfirmationStatus === 'REJECTED' ? 'red' : 'orange');
  const riskItems = computed(() => {
    const items = [...(result.value?.risks || []), ...(result.value?.warnings || [])];
    return items.length ? [...new Set(items)] : ['盘中信号可能随行情变化，仅在结果有效期内作为人工参考。'];
  });

  function startTickTimer() {
    if (tickTimer) return;
    nowTick.value = Date.now();
    tickTimer = window.setInterval(() => { nowTick.value = Date.now(); }, 1000);
  }
  function stopTickTimer() {
    if (tickTimer) window.clearInterval(tickTimer);
    tickTimer = null;
  }
  onMounted(startTickTimer);
  onActivated(startTickTimer);
  onDeactivated(stopTickTimer);
  onBeforeUnmount(stopTickTimer);
  watch(() => props.securityId, () => { result.value = null; latestAdoption.value = null; recentAdoptions.value = []; });

  async function loadDecision(forceRefresh) {
    if (!props.securityId || loading.value) return;
    loading.value = true;
    try {
      const response = await quantDecisionApi.getIntradayDecision(props.securityId, forceRefresh);
      result.value = response.data;
      await loadAdoptionInfo();
    } finally {
      loading.value = false;
    }
  }

  async function loadAdoptionInfo() {
    latestAdoption.value = null;
    recentAdoptions.value = [];
    if (!result.value?.decisionId) return;
    try {
      const [current, recent] = await Promise.all([
        quantDecisionApi.getIntradayAdoptionByDecision(result.value.decisionId),
        quantDecisionApi.getIntradayAdoptionRecent(result.value.securityId, 8),
      ]);
      latestAdoption.value = current.data || null;
      recentAdoptions.value = recent.data || [];
    } catch (e) {
      latestAdoption.value = null;
      recentAdoptions.value = [];
    }
  }

  function openAdoption(status) {
    if (!result.value?.decisionId) return;
    adoptionForm.decisionId = result.value.decisionId;
    adoptionForm.adoptionStatus = status;
    adoptionForm.executionPrice = status === 'EXECUTED' ? Number(result.value.currentPrice || 0) : undefined;
    adoptionForm.executionQuantity = status === 'EXECUTED' ? Number(result.value.recommendedTradeQuantity || 0) : undefined;
    adoptionForm.executionAmount = status === 'EXECUTED' ? Number(result.value.recommendedTradeAmount || 0) : undefined;
    adoptionForm.executionTime = status === 'EXECUTED' ? dayjs() : undefined;
    adoptionForm.remark = latestAdoption.value?.remark || '';
    refreshAdoptionAmount();
    adoptionVisible.value = true;
  }

  function refreshAdoptionAmount() {
    if (adoptionForm.adoptionStatus !== 'EXECUTED') return;
    const price = Number(adoptionForm.executionPrice || 0);
    const quantity = Number(adoptionForm.executionQuantity || 0);
    if (price > 0 && quantity > 0) adoptionForm.executionAmount = Number((price * quantity).toFixed(2));
  }

  async function saveAdoption() {
    if (!adoptionForm.decisionId) return;
    refreshAdoptionAmount();
    adoptionLoading.value = true;
    try {
      const payload = {
        ...adoptionForm,
        executionTime: adoptionForm.executionTime ? dayjs(adoptionForm.executionTime).format('YYYY-MM-DD HH:mm:ss') : undefined,
      };
      latestAdoption.value = (await quantDecisionApi.saveIntradayAdoption(payload)).data;
      message.success('信号采纳记录已保存');
      adoptionVisible.value = false;
      await loadAdoptionInfo();
    } finally {
      adoptionLoading.value = false;
    }
  }

  function adoptionStatusLabel(status) { return ({ EXECUTED: '已执行', WATCHED: '观察未执行', IGNORED: '已忽略', CANCELLED: '已取消' }[status] || status || '--'); }
  function adoptionStatusColor(status) { return ({ EXECUTED: 'green', WATCHED: 'blue', IGNORED: 'orange', CANCELLED: 'default' }[status] || 'default'); }
  function formatTime(value) { return value ? dayjs(value).format('MM-DD HH:mm:ss') : '--'; }
  function formatNumber(value, digits = 2) { return value === undefined || value === null ? '--' : Number(value).toFixed(digits); }
  function formatPrice(value) { return formatNumber(value, 3); }
  function formatMoney(value) { return value === undefined || value === null ? '--' : `¥${Number(value).toLocaleString('zh-CN', { maximumFractionDigits: 2 })}`; }
  function formatQuantity(value) { return value === undefined || value === null ? '--' : Number(value).toLocaleString('zh-CN', { maximumFractionDigits: 4 }); }
  function formatPct(value) { return value === undefined || value === null ? '--' : `${formatNumber(value, 2)}%`; }
  function signedPct(value) { return value === undefined || value === null ? '--' : `${Number(value) > 0 ? '+' : ''}${formatNumber(value, 2)}%`; }
  function factorPercent(factor) { return factor.maxScore > 0 ? Math.max(0, Math.min(100, Math.round(Number(factor.score || 0) / Number(factor.maxScore) * 100))) : 0; }
  function factorColor(factor) { const pct = factorPercent(factor); return pct >= 70 ? '#b42330' : pct >= 45 ? '#d48806' : '#07885a'; }
</script>

<style scoped>
  .intraday-panel { margin: 20px 0; padding: 20px 0; border-top: 1px solid #edf0f3; border-bottom: 1px solid #edf0f3; }
  .panel-head, .title-line, .quote-meta, .position-reference { display: flex; align-items: center; }
  .panel-head { justify-content: space-between; gap: 16px; }
  .title-line { gap: 8px; }
  h3, h4, p { margin: 0; }
  .panel-head h3 { font-size: 17px; }
  .panel-head p { margin-top: 5px; color: #7a8089; }
  .decision-strip { min-height: 104px; margin-top: 16px; padding: 17px 20px; border-left: 4px solid #8c8c8c; background: #f7f8fa; display: flex; justify-content: space-between; align-items: center; gap: 20px; }
  .decision-strip > div:first-child { min-width: 0; display: flex; flex-direction: column; }
  .decision-strip > div:first-child span, .decision-strip small { color: #717983; }
  .decision-strip > div:first-child strong { margin: 3px 0; font-size: 25px; }
  .action-buy_probe, .action-add_position { border-color: #b42330; background: #fff5f5; }
  .action-reduce_position, .action-wait_pullback { border-color: #d48806; background: #fffbe6; }
  .action-sell_exit, .action-stop_loss { border-color: #07885a; background: #f2fbf7; }
  .score-pair { display: flex; gap: 24px; flex: 0 0 auto; }
  .score-pair span { display: flex; flex-direction: column; align-items: center; }
  .score-pair b { font-size: 28px; line-height: 1.1; }
  .score-pair small { margin-top: 3px; }
  .panel-alert { margin-top: 12px; }
  .quote-meta { margin: 12px 0; gap: 20px; flex-wrap: wrap; color: #7a8089; font-size: 12px; }
  .quote-meta b { font-weight: 500; color: #07885a; }
  .quote-meta b.expired { color: #b42330; }
  .metric-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); border: 1px solid #e8ebef; }
  .metric-grid > div, .position-reference > div { min-width: 0; padding: 13px 15px; display: flex; flex-direction: column; gap: 4px; }
  .metric-grid > div { border-right: 1px solid #edf0f3; border-bottom: 1px solid #edf0f3; }
  .metric-grid > div:nth-child(4n) { border-right: 0; }
  .metric-grid > div:nth-last-child(-n + 4) { border-bottom: 0; }
  .metric-grid span, .position-reference span { color: #7a8089; font-size: 12px; }
  .metric-grid strong, .position-reference strong { font-size: 15px; overflow-wrap: anywhere; }
  .metric-grid .risk strong { color: #b42330; }
  .indicator-evidence { margin-top: 10px; padding: 9px 12px; display: flex; flex-wrap: wrap; align-items: center; gap: 6px 14px; border: 1px solid #e8ebef; background: #fafbfc; color: #6b7280; font-size: 12px; }
  .indicator-evidence b { color: #1f2937; font-weight: 600; }
  .indicator-evidence small { color: #9aa1ab; }
  .adoption-card { margin-top: 12px; padding: 14px 16px; border: 1px solid #e8ebef; background: linear-gradient(135deg, #fbfcff 0%, #f7f8fa 100%); }
  .adoption-main { display: flex; align-items: center; justify-content: space-between; gap: 16px; }
  .adoption-main h4 { margin-bottom: 4px; }
  .adoption-main p { color: #7a8089; }
  .adoption-main p span { margin-left: 4px; }
  .adoption-recent { margin-top: 10px; display: flex; gap: 8px 14px; flex-wrap: wrap; color: #7a8089; font-size: 12px; }
  .adoption-recent b { font-weight: 500; color: #3f4652; }
  .position-reference { margin-top: 12px; background: #f7f8fa; flex-wrap: wrap; }
  .position-reference > div { flex: 1 1 150px; }
  .factor-grid { margin-top: 16px; display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px 20px; }
  .factor-grid > div { min-width: 0; padding: 11px 0; display: grid; grid-template-columns: minmax(100px, 1fr) 120px 52px; align-items: center; gap: 10px; border-bottom: 1px solid #edf0f3; }
  .factor-grid > div > div { min-width: 0; display: flex; flex-direction: column; }
  .factor-grid span, .factor-grid small { color: #7a8089; font-size: 12px; }
  .factor-grid b { text-align: right; }
  .factor-grid small { grid-column: 1 / -1; overflow-wrap: anywhere; }
  .explain-grid { margin-top: 16px; display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 18px; }
  .explain-grid section { padding: 15px; background: #f7f8fa; }
  .explain-grid ul { margin: 8px 0 0; padding-left: 20px; }
  .explain-grid li { padding: 3px 0; line-height: 1.55; }
  .disclaimer { margin-top: 14px; color: #8c8c8c; font-size: 12px; }
  @media (max-width: 900px) { .metric-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } .metric-grid > div:nth-child(2n) { border-right: 0; } .metric-grid > div:nth-child(-n + 6) { border-bottom: 1px solid #edf0f3; } .factor-grid { grid-template-columns: 1fr; } }
</style>
