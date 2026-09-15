<template>
  <section class="intraday-card">
    <header>
      <div><h3>盘中分时判断</h3><p>5分钟主信号 · 1分钟二次确认</p></div>
      <a-button size="small" :loading="loading" :disabled="!securityId" @click="load(true)"><ReloadOutlined />{{ buttonText }}</a-button>
    </header>

    <div v-if="!result" class="empty-state">点击生成当前标的的盘中时机判断</div>
    <template v-else>
      <div class="action-bar" :class="actionClass">
        <div><span>当前参考</span><strong>{{ result.actionLabel || '--' }}</strong><small>{{ marketStatusLabel }} · 行情 {{ time(result.quoteTime) }}</small><small v-if="result.validUntil" :class="['valid-line', { expired }]">{{ validUntilText }}</small></div>
        <div class="scores"><span><b>{{ result.dailyScore ?? '--' }}</b><small>日线</small></span><span><b>{{ result.intradayScore ?? '--' }}</b><small>盘中</small></span></div>
      </div>
      <div class="badges"><a-tag v-if="result.shadowMode" color="gold">影子模式</a-tag><a-tag :color="result.stale ? 'red' : 'blue'">{{ result.stale ? '行情过期' : '行情有效' }}</a-tag><a-tag :color="tradabilityColor">{{ tradabilityLabel }}</a-tag><a-tag v-if="result.secondaryConfirmationStatus && result.secondaryConfirmationStatus !== 'NOT_APPLICABLE'" :color="secondaryConfirmationColor">{{ secondaryConfirmationLabel }}</a-tag><a-tag v-if="result.validUntil" :color="expired ? 'red' : 'green'">{{ expired ? '结果已过期' : `有效 ${remainingText}` }}</a-tag></div>
      <a-alert v-if="result.stale" type="warning" show-icon message="分钟行情已过期，不作为操作参考" />
      <a-alert v-if="expired" type="warning" show-icon message="盘中判断已超过有效期，请刷新后再参考" />
      <a-alert v-if="result.blockReason" :type="result.rawAction === 'STOP_LOSS' || result.rawAction === 'SELL_EXIT' ? 'error' : 'warning'" show-icon :message="`${result.actionLabel || '当前信号'}，但${result.blockReason}`" />
      <a-alert v-if="result.secondaryConfirmationStatus && result.secondaryConfirmationStatus !== 'NOT_APPLICABLE'" :type="result.secondaryConfirmationStatus === 'CONFIRMED' ? 'success' : 'info'" show-icon :message="result.secondaryConfirmationNote || secondaryConfirmationLabel" />

      <div class="metrics">
        <div><span>价格</span><strong>{{ price(result.currentPrice) }}</strong></div>
        <div><span>VWAP</span><strong>{{ price(result.features?.vwap) }}</strong></div>
        <div><span>EMA5 / EMA10</span><strong>{{ price(result.features?.ema5) }} / {{ price(result.features?.ema10) }}</strong></div>
        <div><span>量比</span><strong>{{ number(result.features?.volumeRatio) }}</strong></div>
        <div><span>参考进入</span><strong>{{ price(result.entryLow) }} - {{ price(result.entryHigh) }}</strong></div>
        <div><span>止损 / 目标</span><strong class="risk-value">{{ price(result.stopLoss) }} / {{ price(result.targetPrice) }}</strong></div>
        <div><span>T+1可用</span><strong>{{ quantity(result.availableQuantity) }}</strong></div>
        <div><span>参考数量</span><strong>{{ quantity(result.recommendedTradeQuantity) }}</strong></div>
      </div>
      <div v-if="result.features?.macd != null || result.features?.kdjK != null || result.features?.bollingerMiddle != null" class="indicator-evidence">
        <span v-if="result.features?.macd != null">MACD {{ number(result.features.macd, 4) }} / {{ number(result.features.macdSignal, 4) }} / {{ number(result.features.macdHistogram, 4) }}</span>
        <span v-if="result.features?.kdjK != null">KDJ {{ number(result.features.kdjK) }} / {{ number(result.features.kdjD) }} / {{ number(result.features.kdjJ) }}</span>
        <span v-if="result.features?.bollingerMiddle != null">布林 {{ price(result.features.bollingerLower) }} - {{ price(result.features.bollingerMiddle) }} - {{ price(result.features.bollingerUpper) }}</span>
        <small>只作证据展示，不参与当前评分</small>
      </div>

      <a-collapse ghost>
        <a-collapse-panel key="factors" header="量价因子明细">
          <div class="factors"><div v-for="factor in result.features?.factors || []" :key="factor.code"><span><b>{{ factor.name }}</b><small>{{ factor.status }} · {{ factor.description }}</small></span><strong>{{ factor.score }}/{{ factor.maxScore }}</strong></div></div>
        </a-collapse-panel>
        <a-collapse-panel key="reason" header="判断依据与风险">
          <h4>判断依据</h4><ul><li v-for="item in result.reasons || []" :key="item">{{ item }}</li></ul>
          <h4>风险与限制</h4><ul><li v-for="item in riskItems" :key="item">{{ item }}</li></ul>
        </a-collapse-panel>
      </a-collapse>
      <p class="execution-note">{{ result.executionNote || '本模块不连接券商，不生成委托，也不会自动交易。' }}</p>
    </template>
  </section>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import dayjs from 'dayjs';
import { ReloadOutlined } from '@ant-design/icons-vue';
import { quantApi } from '@/api';
import { price } from '@/utils/format';

const props = defineProps({ securityId: { type: [Number, String], default: undefined } });
const loading = ref(false); const result = ref(null); const nowTick = ref(Date.now()); let tickTimer = null;
const actionClass = computed(() => `action-${String(result.value?.action || '').toLowerCase()}`);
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
const validUntilText = computed(() => result.value?.validUntil ? `有效至 ${time(result.value.validUntil)} · ${expired.value ? '已过期' : `剩余${remainingText.value}`}` : '');
const buttonText = computed(() => expired.value ? '重新生成' : result.value ? '刷新' : '生成');
const marketStatusLabel = computed(() => ({
  PRE_OPEN: '盘前', AUCTION_CANCELABLE: '集合竞价（可撤单）', AUCTION_LOCKED: '集合竞价（不可撤单）', PRE_OPEN_WAIT: '开盘等待',
  TRADING: '交易中', TRADING_AM: '上午交易', LUNCH_BREAK: '午间休市', TRADING_PM: '下午交易', CLOSED: '已收盘', NO_DATA: '无行情',
}[result.value?.marketStatus] || result.value?.marketStatus || '状态未知'));
const tradabilityLabel = computed(() => ({
  TRADEABLE: '市场可交易', STALE_QUOTE: '行情过期', AUCTION_ONLY: '竞价阶段', MARKET_CLOSED: '非交易时段',
  LIMIT_UP_PRICE: '涨停不可买', LIMIT_UP_WEAK_SEAL: '涨停弱封', LIMIT_UP_SEALED: '涨停封单', LIMIT_UP_STRONG_SEAL: '强封涨停', LIMIT_UP_BROKEN_RISK: '炸板风险',
  LIMIT_DOWN_PRICE: '跌停不可卖', LIMIT_DOWN_WEAK_SEAL: '跌停弱封', LIMIT_DOWN_SEALED: '跌停封单', LIMIT_DOWN_STRONG_SEAL: '强封跌停',
  LOW_LIQUIDITY: '流动性不足', PRICE_BASIS_MISMATCH: '价格口径异常', UNKNOWN: '成交状态未知',
  SECONDARY_CONFIRMATION_BLOCKED: '等待1分钟确认',
}[result.value?.tradability] || result.value?.tradability || '成交状态未知'));
const tradabilityColor = computed(() => result.value?.executable ? 'green' : ['LIMIT_DOWN_PRICE', 'LIMIT_DOWN_WEAK_SEAL', 'LIMIT_DOWN_SEALED', 'LIMIT_DOWN_STRONG_SEAL', 'LIMIT_UP_BROKEN_RISK', 'PRICE_BASIS_MISMATCH', 'STALE_QUOTE'].includes(result.value?.tradability) ? 'red' : 'orange');
const secondaryConfirmationLabel = computed(() => ({
  CONFIRMED: '1分钟确认通过', REJECTED: '1分钟方向未确认', INSUFFICIENT: '1分钟等待确认',
  GAPPED: '1分钟数据不连续', UNAVAILABLE: '1分钟确认不可用',
}[result.value?.secondaryConfirmationStatus] || result.value?.secondaryConfirmationStatus || '1分钟确认未知'));
const secondaryConfirmationColor = computed(() => result.value?.secondaryConfirmationStatus === 'CONFIRMED'
  ? 'green' : result.value?.secondaryConfirmationStatus === 'REJECTED' ? 'red' : 'orange');
const riskItems = computed(() => {
  const list = [...(result.value?.risks || []), ...(result.value?.warnings || [])];
  return list.length ? [...new Set(list)] : ['盘中结论会随行情变化，请在有效期内人工复核。'];
});
onMounted(() => { tickTimer = window.setInterval(() => { nowTick.value = Date.now(); }, 1000); });
onBeforeUnmount(() => { if (tickTimer) window.clearInterval(tickTimer); });
watch(() => props.securityId, () => { result.value = null; });
async function load(forceRefresh) { if (!props.securityId || loading.value) return; loading.value = true; try { result.value = (await quantApi.intradayDecision(props.securityId, forceRefresh)).data; } finally { loading.value = false; } }
function time(value) { return value ? dayjs(value).format('HH:mm:ss') : '--'; }
function number(value, precision = 2) { return value === undefined || value === null ? '--' : Number(value).toFixed(precision); }
function quantity(value) { return value === undefined || value === null ? '--' : Number(value).toLocaleString('zh-CN', { maximumFractionDigits: 4 }); }
</script>

<style scoped>
.intraday-card { overflow: hidden; border: 1px solid #e0e4e8; border-radius: 8px; background: #fff; }
.intraday-card > header { min-height: 62px; padding: 12px 14px; border-bottom: 1px solid #edf0f2; display: flex; align-items: center; justify-content: space-between; gap: 10px; }
.intraday-card h3,.intraday-card h4,.intraday-card p { margin: 0; }.intraday-card h3 { font-size: 15px; }.intraday-card header p { margin-top: 2px; color: #89919a; font-size: 10px; }
.empty-state { padding: 28px 14px; color: #8c8c8c; text-align: center; }
.action-bar { min-height: 96px; padding: 14px; border-left: 4px solid #8c8c8c; background: #f7f8fa; display: flex; align-items: center; justify-content: space-between; gap: 14px; }
.action-bar > div:first-child,.scores span { display: flex; flex-direction: column; }.action-bar span,.action-bar small { color: #737b84; font-size: 10px; }.action-bar > div:first-child strong { margin: 3px 0; font-size: 23px; }.action-bar .valid-line { margin-top: 2px; color: #07885a; }.action-bar .valid-line.expired { color: #b42330; }
.action-buy_probe,.action-add_position { border-color: #b42330; background: #fff4f4; }.action-reduce_position,.action-wait_pullback { border-color: #d48806; background: #fffbe6; }.action-sell_exit,.action-stop_loss { border-color: #07885a; background: #f1faf6; }
.scores { display: flex; gap: 15px; }.scores span { align-items: center; }.scores b { font-size: 24px; line-height: 1; }
.badges { padding: 9px 12px 0; }.intraday-card :deep(.ant-alert) { margin: 9px 12px 0; }
.metrics { margin-top: 10px; display: grid; grid-template-columns: repeat(2,minmax(0,1fr)); border-top: 1px solid #edf0f2; }
.metrics > div { min-height: 57px; padding: 9px 12px; border-right: 1px solid #edf0f2; border-bottom: 1px solid #edf0f2; display: flex; flex-direction: column; gap: 3px; }.metrics > div:nth-child(2n) { border-right: 0; }.metrics span { color: #89919a; font-size: 10px; }.metrics strong { font-size: 13px; overflow-wrap: anywhere; }.risk-value { color: #b42330; }
.indicator-evidence { padding: 9px 12px; display: flex; flex-wrap: wrap; gap: 5px 10px; border-bottom: 1px solid #edf0f2; color: #59636d; font-size: 10px; line-height: 1.4; }.indicator-evidence small { color: #9aa1ab; }
.intraday-card :deep(.ant-collapse-header) { padding: 11px 14px !important; }.intraday-card :deep(.ant-collapse-content-box) { padding: 0 14px 12px !important; }
.factors > div { padding: 8px 0; border-bottom: 1px solid #edf0f2; display: flex; justify-content: space-between; gap: 12px; }.factors span { min-width: 0; display: flex; flex-direction: column; }.factors small { margin-top: 2px; color: #89919a; font-size: 10px; overflow-wrap: anywhere; }.intraday-card ul { margin: 6px 0 12px; padding-left: 19px; }.intraday-card li { padding: 3px 0; line-height: 1.5; }
.execution-note { padding: 10px 14px; border-top: 1px solid #edf0f2; color: #7e8790; font-size: 10px; line-height: 1.5; }
</style>
