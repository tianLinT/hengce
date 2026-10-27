<template>
  <div class="page-stack">
    <div class="chip-scroll">
      <button v-for="group in groups" :key="group.groupId" class="chip" :class="{ active: group.groupId === activeId }" @click="selectGroup(group.groupId)">{{ group.groupName }} {{ group.itemCount || 0 }}</button>
      <button class="chip" @click="groupVisible = true"><PlusOutlined /> 分组</button>
    </div>
    <div class="watch-toolbar">
      <button class="security-search" @click="picker.open()"><SearchOutlined /><span>搜索股票或基金加入自选</span></button>
      <button class="icon-button refresh-button" :disabled="loading" @click="loadQuotes(true)"><ReloadOutlined /></button>
    </div>
    <a-alert type="info" show-icon message="盘中行情用于预警，策略信号以收盘日K确认" />
    <a-alert v-if="errorMessage && quotes.length" type="warning" show-icon :message="errorMessage" description="已保留上次成功行情，可稍后重试。" />
    <a-spin :spinning="loading">
      <div v-if="quotes.length" class="quote-list">
        <article v-for="item in quotes" :key="item.itemId" class="quote-card">
          <header><div><strong>{{ item.securityName }}</strong><span>{{ item.symbol }}</span></div><div><b :class="gainClass(item.changePct)">{{ price(item.lastPrice) }}</b><small :class="gainClass(item.changePct)">{{ quotePercent(item.changePct) }}</small></div></header>
          <div class="quote-levels"><span>今开 <b>{{ price(item.openPrice) }}</b></span><span>最高 <b>{{ price(item.highPrice) }}</b></span><span>最低 <b>{{ price(item.lowPrice) }}</b></span><span>成交额 <b>{{ amount(item.amount) }}</b></span></div>
          <footer><div><a-tag :color="trendColor(item.trendStatus)">{{ item.trendStatus || '等待计算' }}</a-tag><span>{{ trendAdvice(item.trendStatus) }}</span></div><div class="quote-actions"><a-button type="link" size="small" @click="openKline(item)">分时K线</a-button><a-popconfirm title="确认移出当前分组？" @confirm="remove(item)"><a-button type="text" danger size="small"><DeleteOutlined /></a-button></a-popconfirm></div></footer>
        </article>
      </div>
      <StateBlock v-else-if="errorMessage" type="error" title="自选行情加载失败" :description="errorMessage" action-text="重新刷新" @action="loadQuotes(true)" />
      <div v-else class="empty-block"><a-empty description="当前分组没有自选标的" /></div>
    </a-spin>
  </div>
  <SecurityPicker ref="picker" @choose="add" />
  <SecurityRealtimeKline v-if="klineReady" ref="kline" />
  <a-modal v-model:open="groupVisible" title="新建自选分组" @ok="saveGroup">
    <a-form layout="vertical"><a-form-item label="分组名称"><a-input v-model:value.trim="groupName" maxlength="60" /></a-form-item></a-form>
  </a-modal>
</template>

<script setup>
import { defineAsyncComponent, nextTick, onBeforeUnmount, onMounted, ref } from 'vue';
import { message } from 'ant-design-vue';
import { DeleteOutlined, PlusOutlined, ReloadOutlined, SearchOutlined } from '@ant-design/icons-vue';
import SecurityPicker from '@/components/SecurityPicker.vue';
const loadSecurityRealtimeKline = () => import('@/components/SecurityRealtimeKline.vue');
const SecurityRealtimeKline = defineAsyncComponent(loadSecurityRealtimeKline);
import StateBlock from '@/components/StateBlock.vue';
import { quantApi } from '@/api';
import { useSessionStore } from '@/stores/session';
import { amount, gainClass, price, quotePercent } from '@/utils/format';

const groups = ref([]); const activeId = ref(); const quotes = ref([]); const loading = ref(false); const errorMessage = ref(''); const picker = ref(); const kline = ref(); const klineReady = ref(false); const groupVisible = ref(false); const groupName = ref('');
const session = useSessionStore();
function watchlistCacheKey() {
  const userKey = session.user?.employeeId || session.user?.loginName || 'anonymous';
  return `hengce-mobile-watchlist-cache-v1:${userKey}`;
}
let timer;
async function loadGroups() { const response = await quantApi.groups(); groups.value = response.data || []; if (!groups.value.some((item) => item.groupId === activeId.value)) { activeId.value = groups.value[0]?.groupId; quotes.value = []; } persistWatchlistCache(); }
async function loadQuotes(force = false) { if (!activeId.value) return; loading.value = true; try { errorMessage.value = ''; const nextQuotes = (await quantApi.watchQuotes(activeId.value, force)).data || []; if (nextQuotes.length || !quotes.value.length) quotes.value = nextQuotes; persistWatchlistCache(); } catch (error) { errorMessage.value = error?.msg || error?.message || '行情服务暂时不可用，请稍后重试。'; } finally { loading.value = false; schedule(); } }
async function selectGroup(id) { activeId.value = id; quotes.value = []; await loadQuotes(); }
async function add(item) { if (!activeId.value) return message.warning('请先新建自选分组'); await quantApi.addWatch({ groupId: activeId.value, securityId: item.securityId }); message.success(`${item.securityName}已加入自选`); await loadGroups(); await loadQuotes(true); }
async function remove(item) { await quantApi.deleteWatch(item.itemId); await loadGroups(); await loadQuotes(); }
async function saveGroup() { if (!groupName.value) return message.warning('请输入分组名称'); await quantApi.saveGroup({ groupName: groupName.value, sort: groups.value.length + 1 }); groupVisible.value = false; groupName.value = ''; await loadGroups(); await loadQuotes(); }
async function openKline(item) { if (!klineReady.value) { await loadSecurityRealtimeKline(); klineReady.value = true; await nextTick(); } kline.value?.open(item); }
function schedule() { clearTimeout(timer); timer = setTimeout(() => loadQuotes(true), quotes.value.length <= 10 ? 30000 : 60000); }
function persistWatchlistCache() {
  try {
    sessionStorage.setItem(watchlistCacheKey(), JSON.stringify({ savedAt: Date.now(), groups: groups.value, activeId: activeId.value, quotes: quotes.value }));
  } catch (e) {
    // Storage may be unavailable in private browsing; live requests remain the source of truth.
  }
}
function restoreWatchlistCache() {
  try {
    const cached = JSON.parse(sessionStorage.getItem(watchlistCacheKey()) || 'null');
    if (!cached || Date.now() - Number(cached.savedAt || 0) > 5 * 60 * 1000) return;
    groups.value = cached.groups || [];
    activeId.value = cached.activeId;
    quotes.value = cached.quotes || [];
  } catch (e) {
    // Ignore malformed or unavailable cache and fall back to live data.
  }
}
function trendColor(status) { return status === '趋势持有' ? 'green' : status === '高风险' ? 'red' : status === '减仓观察' ? 'orange' : 'default'; }
function trendAdvice(status) { return ({ 高风险: '卖出或降低仓位', 减仓观察: '减仓并观察MA60', 趋势持有: '继续持有，关注MA26' }[status] || '数据不足，暂时观望'); }
onMounted(async () => { restoreWatchlistCache(); await loadGroups(); await loadQuotes(); }); onBeforeUnmount(() => clearTimeout(timer));
</script>

<style scoped>
.watch-toolbar { display: grid; grid-template-columns: minmax(0, 1fr) 42px; gap: 8px; }.security-search { min-height: 42px; padding: 0 12px; border: 1px solid #dfe3e7; border-radius: 6px; background: #fff; color: #858d96; display: flex; align-items: center; gap: 9px; text-align: left; }.refresh-button { border: 1px solid #dfe3e7; background: #fff; }.quote-list { display: flex; flex-direction: column; gap: 10px; }.quote-card { overflow: hidden; border: 1px solid #e0e4e8; border-radius: 8px; background: #fff; }.quote-card header { padding: 13px 14px 10px; display: flex; justify-content: space-between; gap: 12px; }.quote-card header > div { display: flex; flex-direction: column; }.quote-card header span,.quote-card header small { margin-top: 2px; color: #89919a; font-size: 10px; }.quote-card header > div:last-child { text-align: right; }.quote-card header b { font-size: 19px; }.quote-levels { padding: 10px 14px; border-top: 1px solid #f0f2f4; border-bottom: 1px solid #f0f2f4; background: #fafbfc; display: grid; grid-template-columns: repeat(2, 1fr); gap: 7px 16px; }.quote-levels span { color: #7d858e; font-size: 11px; display: flex; justify-content: space-between; }.quote-levels b { color: #333940; }.quote-card footer { min-height: 46px; padding: 7px 9px 7px 14px; display: flex; align-items: center; justify-content: space-between; gap: 8px; }.quote-card footer > div { min-width: 0; display: flex; align-items: center; }.quote-card footer > div:first-child { flex: 1; overflow: hidden; }.quote-actions { flex: none; }.quote-card footer span { overflow: hidden; color: #68717b; font-size: 11px; text-overflow: ellipsis; white-space: nowrap; }
</style>
