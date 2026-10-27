<template>
  <div class="page-stack">
    <div class="chip-scroll">
      <button v-for="item in tabs" :key="item.key" class="chip" :class="{ active: tab === item.key }" @click="tab = item.key">{{ item.label }}</button>
    </div>

    <template v-if="tab === 'analysis'">
      <button class="target-picker" @click="picker.open()"><SearchOutlined /><span v-if="selected"><strong>{{ selected.securityName }}</strong><small>{{ selected.symbol }}</small></span><span v-else>选择股票、ETF或基金</span><RightOutlined /></button>
      <a-button type="primary" size="large" block :disabled="!selected" :loading="loading" @click="analyze">生成量化决策</a-button>
      <template v-if="decision">
        <section class="decision-summary">
          <div><span>{{ decision.securityName }} · {{ decision.quoteDate }}</span><strong>{{ decision.actionLabel }}</strong><small>{{ decision.heldFlag ? '当前已持仓' : '当前未持仓' }} · {{ decision.horizon }}</small></div>
          <div><b>{{ decision.totalScore ?? '--' }}</b><span>/100</span><small>{{ decision.confidence || '--' }}</small></div>
        </section>
        <IntradayDecisionCard :security-id="selected?.securityId" />
        <a-alert v-if="!decision.dataSufficient" type="warning" show-icon :message="decision.dataNote" />
        <PageSection v-else title="交易参考" :description="decision.positionPlanDescription">
          <div class="two-column-detail">
            <div class="detail-item"><span>当前价格</span><strong>{{ price(decision.currentPrice) }}</strong></div><div class="detail-item"><span>参考区间</span><strong>{{ price(decision.entryLow) }} - {{ price(decision.entryHigh) }}</strong></div>
            <div class="detail-item"><span>ATR止损</span><strong class="danger-text">{{ price(decision.stopLoss) }}</strong></div><div class="detail-item"><span>第一目标</span><strong>{{ price(decision.targetPrice1) }}</strong></div>
            <div class="detail-item"><span>目标仓位</span><strong>{{ percent(decision.targetPositionPct) }}</strong></div><div class="detail-item"><span>建议金额</span><strong>{{ money(decision.recommendedTradeAmount) }}</strong></div>
            <div class="detail-item"><span>建议数量</span><strong>{{ decision.recommendedTradeQuantity || '--' }}</strong></div><div class="detail-item"><span>操作比例</span><strong>{{ percent(decision.operationRatioPct) }}</strong></div>
          </div>
        </PageSection>
        <PageSection title="因子评分" description="因子权重来自当前策略版本">
          <div class="factor-list"><div v-for="factor in decision.factors || []" :key="factor.factorCode"><div><strong>{{ factor.factorName }}</strong><span>{{ factor.status }} · {{ factor.description }}</span></div><a-progress :percent="Math.round(Number(factor.score || 0) / Math.max(1, Number(factor.maxScore || 1)) * 100)" :show-info="false" stroke-color="#b42330" /><b>{{ factor.score }}/{{ factor.maxScore }}</b></div></div>
        </PageSection>
        <PageSection title="判断依据"><ul class="reason-list"><li v-for="item in decision.reasons || []" :key="item">{{ item }}</li></ul></PageSection>
        <PageSection title="风险提醒"><ul class="reason-list risk"><li v-for="item in decision.risks || []" :key="item">{{ item }}</li></ul></PageSection>
      </template>
      <div v-else class="empty-block"><a-empty description="选择标的后生成决策" /></div>
    </template>

    <template v-else-if="tab === 'positions'">
      <a-button block @click="openPosition()"><PlusOutlined />录入现有持仓</a-button>
      <div v-if="positions.length" class="position-list"><article v-for="item in positions" :key="item.positionId"><header><div><strong>{{ item.securityName }}</strong><span>{{ item.symbol }}</span></div><div><b :class="gainClass(item.profitAmount)">{{ signedMoney(item.profitAmount) }}</b><small :class="gainClass(item.profitPct)">{{ signedPercent(item.profitPct) }}</small></div></header><div class="two-column-detail"><div class="detail-item"><span>数量 / 可用</span><strong>{{ item.quantity }} / {{ item.availableQuantity }}</strong></div><div class="detail-item"><span>成本 / 现价</span><strong>{{ price(item.costPrice) }} / {{ price(item.currentPrice) }}</strong></div><div class="detail-item"><span>当前市值</span><strong>{{ money(item.marketValue) }}</strong></div><div class="detail-item"><span>账户仓位</span><strong>{{ percent(item.positionPct) }}</strong></div></div><footer><a-button type="link" @click="selectForAnalysis(item)">分析</a-button><a-button type="link" @click="openKline(item)">K线</a-button><a-button type="link" @click="openPosition(item)">编辑</a-button><a-popconfirm title="确认删除持仓？" @confirm="deletePosition(item.positionId)"><a-button type="link" danger>删除</a-button></a-popconfirm></footer></article></div>
      <div v-else class="empty-block"><a-empty description="尚未录入现有持仓" /></div>
    </template>

    <template v-else>
      <PageSection title="模拟盘" description="独立于现有持仓，使用正式日K向前验证">
        <div class="section-body"><a-alert type="info" show-icon message="计划使用最新已收盘日K生成，下一交易日日K同步后执行撮合" /></div>
        <MetricGrid :items="paperMetrics" />
      </PageSection>
      <a-button type="primary" size="large" block @click="$router.push('/paper')">进入模拟盘操作</a-button>
    </template>
  </div>
  <SecurityPicker ref="picker" @choose="choose" />
  <SecurityPicker ref="positionPicker" @choose="choosePosition" @close="finishPositionSecurityPick" />
  <SecurityRealtimeKline v-if="klineReady" ref="kline" />
  <a-modal v-model:open="positionVisible" :title="positionForm.positionId ? '编辑持仓' : '录入持仓'" :after-close="handlePositionAfterClose" @ok="savePosition">
    <a-form layout="vertical"><a-form-item label="标的"><a-button block @click="openPositionSecurityPick">{{ positionSecurity?.securityName || '选择标的' }}</a-button></a-form-item><a-form-item label="持仓数量"><a-input-number v-model:value="positionForm.quantity" :min="0.0001" style="width:100%" /></a-form-item><a-form-item label="可用数量"><a-input-number v-model:value="positionForm.availableQuantity" :min="0" style="width:100%" /></a-form-item><a-form-item label="成本价"><a-input-number v-model:value="positionForm.costPrice" :min="0.000001" style="width:100%" /></a-form-item><a-form-item label="首次买入日期"><a-date-picker v-model:value="positionForm.firstBuyDate" style="width:100%" /></a-form-item><a-form-item label="备注"><a-textarea v-model:value="positionForm.remark" /></a-form-item></a-form>
  </a-modal>
</template>

<script setup>
import { computed, defineAsyncComponent, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue';
import dayjs from 'dayjs';
import { message } from 'ant-design-vue';
import { PlusOutlined, RightOutlined, SearchOutlined } from '@ant-design/icons-vue';
import PageSection from '@/components/PageSection.vue'; import MetricGrid from '@/components/MetricGrid.vue'; import SecurityPicker from '@/components/SecurityPicker.vue'; const loadSecurityRealtimeKline = () => import('@/components/SecurityRealtimeKline.vue'); const SecurityRealtimeKline = defineAsyncComponent(loadSecurityRealtimeKline);
import IntradayDecisionCard from '@/components/IntradayDecisionCard.vue';
import { quantApi } from '@/api'; import { gainClass, money, percent, price, signedMoney, signedPercent } from '@/utils/format';

const tabs = [{ key: 'analysis', label: '决策分析' }, { key: 'positions', label: '现有持仓' }, { key: 'paper', label: '模拟盘' }];
const tab = ref('analysis'); const picker = ref(); const positionPicker = ref(); const kline = ref(); const klineReady = ref(false); const selected = ref(); const decision = ref(); const loading = ref(false); const overview = reactive({ positions: [] }); const paper = reactive({ account: null, positions: [] });
const positions = computed(() => overview.positions || []); const positionVisible = ref(false); const positionPickerPending = ref(false); const positionSecurity = ref(); const positionForm = reactive({ positionId: undefined, securityId: undefined, quantity: 0, availableQuantity: 0, costPrice: undefined, firstBuyDate: null, remark: '' });
let positionPickerFallbackTimer;
let positionModalReopenTimer;
const paperMetrics = computed(() => [{ label: '账户权益', value: money(paper.account?.totalEquity) }, { label: '可用资金', value: money(paper.account?.availableCash) }, { label: '模拟持仓', value: `${paper.positions?.length || 0}只` }, { label: '账户状态', value: paper.account?.accountStatus || '未开户' }]);
async function load() {
  // The analysis tab only needs the account overview. Start paper data in
  // parallel, but do not hold the first screen open for that secondary panel.
  const paperRequest = quantApi.paperOverview();
  const overviewResult = await Promise.allSettled([quantApi.overview(false)]);
  if (overviewResult[0].status === 'fulfilled') Object.assign(overview, overviewResult[0].value.data || {});
  paperRequest.then((result) => {
    if (result?.data) Object.assign(paper, result.data);
  }).catch(() => {
    // The paper panel can show its empty state while the main decision view remains usable.
  });
}
function choose(item) { selected.value = item; decision.value = null; }
async function analyze() { loading.value = true; try { decision.value = (await quantApi.analyze({ securityId: selected.value.securityId, forceRefresh: true })).data; } finally { loading.value = false; } }
function selectForAnalysis(item) { selected.value = item; tab.value = 'analysis'; analyze(); }
async function openKline(item) { if (!item?.securityId) return message.warning('请选择标的'); if (!klineReady.value) { await loadSecurityRealtimeKline(); klineReady.value = true; await nextTick(); } kline.value?.open(item); }
function openPosition(item) { positionSecurity.value = item ? { securityId: item.securityId, securityName: item.securityName, symbol: item.symbol } : null; Object.assign(positionForm, item ? { ...item, firstBuyDate: item.firstBuyDate ? dayjs(item.firstBuyDate) : null } : { positionId: undefined, securityId: undefined, quantity: 0, availableQuantity: 0, costPrice: undefined, firstBuyDate: null, remark: '' }); positionVisible.value = true; }
function clearPositionPickerTimers() {
  window.clearTimeout(positionPickerFallbackTimer);
  window.clearTimeout(positionModalReopenTimer);
}
function showPositionSecurityPicker() {
  if (!positionPickerPending.value) return;
  positionPickerPending.value = false;
  window.clearTimeout(positionPickerFallbackTimer);
  positionPicker.value?.open();
}
function openPositionSecurityPick() {
  clearPositionPickerTimers();
  positionPickerPending.value = true;
  positionVisible.value = false;
  // Some mobile WebViews do not reliably fire Modal.afterClose.
  positionPickerFallbackTimer = window.setTimeout(showPositionSecurityPicker, 360);
}
function handlePositionAfterClose() { showPositionSecurityPicker(); }
function finishPositionSecurityPick() {
  positionPickerPending.value = false;
  window.clearTimeout(positionPickerFallbackTimer);
  window.clearTimeout(positionModalReopenTimer);
  positionModalReopenTimer = window.setTimeout(() => { positionVisible.value = true; }, 320);
}
function choosePosition(item) { positionSecurity.value = item; positionForm.securityId = item.securityId; }
async function savePosition() { if (!positionForm.securityId) return message.warning('请选择标的'); await quantApi.savePosition({ ...positionForm, firstBuyDate: positionForm.firstBuyDate?.format('YYYY-MM-DD') }); positionVisible.value = false; message.success('持仓已保存'); await load(); }
async function deletePosition(id) { await quantApi.deletePosition(id); await load(); }
async function restoreSelectedSecurity() {
  const storageKey = 'hengce_mobile_security';
  const saved = localStorage.getItem(storageKey);
  if (!saved) return;
  localStorage.removeItem(storageKey);
  try {
    const security = JSON.parse(saved);
    if (!security?.securityId) return;
    selected.value = security;
    tab.value = 'analysis';
    await analyze();
  } catch {
    // Ignore stale or malformed navigation state.
  }
}
onMounted(async () => { await Promise.all([load(), restoreSelectedSecurity()]); });
onBeforeUnmount(clearPositionPickerTimers);
</script>

<style scoped>
.target-picker { min-height: 58px; padding: 9px 13px; border: 1px solid #dfe3e7; border-radius: 8px; background: #fff; color: #69727c; display: grid; grid-template-columns: 24px minmax(0,1fr) 16px; align-items: center; gap: 8px; text-align: left; }.target-picker > span { display: flex; flex-direction: column; }.target-picker small { margin-top: 2px; color: #9198a1; }.decision-summary { min-height: 122px; padding: 17px; border-radius: 8px; background: #b42330; color: #fff; display: flex; justify-content: space-between; align-items: center; gap: 16px; }.decision-summary > div { display: flex; flex-direction: column; }.decision-summary strong { margin: 5px 0; font-size: 27px; }.decision-summary small,.decision-summary span { color: rgba(255,255,255,.76); font-size: 11px; }.decision-summary > div:last-child { text-align: right; }.decision-summary b { font-size: 40px; line-height: 1; }.factor-list > div { min-height: 72px; padding: 11px 14px; border-bottom: 1px solid #edf0f2; display: grid; grid-template-columns: minmax(0,1fr) 80px 42px; align-items: center; gap: 8px; }.factor-list > div:last-child { border-bottom: 0; }.factor-list > div > div { min-width: 0; display: flex; flex-direction: column; }.factor-list span { margin-top: 3px; overflow: hidden; color: #858d96; font-size: 10px; text-overflow: ellipsis; white-space: nowrap; }.factor-list b { text-align: right; }.reason-list { margin: 0; padding: 12px 18px 12px 34px; }.reason-list li { padding: 4px 0; line-height: 1.55; }.reason-list.risk li::marker { color: #c51f32; }.position-list { display: flex; flex-direction: column; gap: 10px; }.position-list article { overflow: hidden; border: 1px solid #e0e4e8; border-radius: 8px; background: #fff; }.position-list header { padding: 13px 14px; display: flex; justify-content: space-between; }.position-list header > div { display:flex; flex-direction:column; }.position-list header span,.position-list header small { margin-top:3px;color:#89919a;font-size:10px }.position-list header > div:last-child{text-align:right}.position-list footer{padding:5px 8px;border-top:1px solid #edf0f2;text-align:right}
</style>
