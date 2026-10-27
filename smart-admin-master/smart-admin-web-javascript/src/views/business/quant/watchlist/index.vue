<template>
  <div class="watchlist-layout">
    <aside class="group-panel">
      <div class="group-header">
        <span>自选分组</span>
        <a-tooltip title="新建分组"><a-button type="text" size="small" @click="openGroupModal()"><PlusOutlined /></a-button></a-tooltip>
      </div>
      <a-menu v-model:selectedKeys="selectedKeys" mode="inline" :items="groupMenuItems" @select="changeGroup" />
      <div v-if="activeGroup" class="group-actions">
        <a-button type="text" size="small" @click="openGroupModal(activeGroup)"><EditOutlined />编辑</a-button>
        <a-button v-if="!activeGroup.defaultFlag" type="text" danger size="small" @click="deleteGroup"><DeleteOutlined />删除</a-button>
      </div>
    </aside>

    <main class="quote-panel">
      <div class="quote-toolbar">
        <div>
          <h2>{{ activeGroup?.groupName || '我的自选' }}</h2>
          <span class="refresh-state">{{ refreshDescription }}</span>
        </div>
        <div class="toolbar-actions">
          <a-input-search v-model:value="securitySearch" placeholder="搜索股票或ETF加入自选" style="width: 280px" @search="searchSecurities" />
          <a-button :loading="loading" @click="loadQuotes(true)"><template #icon><ReloadOutlined /></template>刷新行情</a-button>
        </div>
      </div>

      <a-alert v-if="quoteError" class="quote-error" type="warning" show-icon closable :message="quoteError" @close="quoteError = ''" />
      <a-table size="small" bordered row-key="itemId" :loading="loading" :columns="columns" :data-source="quotes" :pagination="false" :scroll="{ x: 1340 }">
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'security'">
            <div class="security-cell"><strong>{{ record.securityName || '--' }}</strong><span>{{ record.symbol }}</span></div>
          </template>
          <template v-else-if="column.dataIndex === 'lastPrice'">
            <span :class="priceClass(record.changePct)">{{ formatPrice(record.lastPrice) }}</span>
          </template>
          <template v-else-if="column.dataIndex === 'changePct'">
            <span :class="priceClass(record.changePct)">{{ formatPercent(record.changePct) }}</span>
          </template>
          <template v-else-if="column.dataIndex === 'amount'">{{ formatAmount(record.amount) }}</template>
          <template v-else-if="column.dataIndex === 'trendStatus'">
            <a-tooltip placement="topLeft">
              <template #title>
                <div class="trend-tooltip">
                  <strong>{{ trendAdvice(record).title }}</strong>
                  <span>触发条件：{{ trendAdvice(record).condition }}</span>
                  <span>已有持仓：{{ trendAdvice(record).holdingAction }}</span>
                  <span>尚未持仓：{{ trendAdvice(record).emptyAction }}</span>
                  <span class="trend-tooltip-note">盘中行情仅作预警，以收盘正式日K确认信号。</span>
                </div>
              </template>
              <div class="trend-cell">
                <a-tag :color="trendColor(record.trendStatus)">{{ record.trendStatus || '等待计算' }}</a-tag>
                <a-tag :color="adviceColor(trendAdvice(record).action)">{{ trendAdvice(record).action }}</a-tag>
                <InfoCircleOutlined class="trend-info" />
              </div>
            </a-tooltip>
          </template>
          <template v-else-if="column.dataIndex === 'quoteTime'">
            <a-badge :status="record.delayedFlag ? 'warning' : 'processing'" :text="record.quoteTime || '暂无行情'" />
          </template>
          <template v-else-if="column.dataIndex === 'action'">
            <a-button type="link" size="small" @click="openKline(record)">K线</a-button>
            <a-button type="link" danger size="small" @click="removeItem(record)">移除</a-button>
          </template>
        </template>
        <template #emptyText>
          <a-empty description="当前分组没有自选标的" />
        </template>
      </a-table>
    </main>
  </div>

  <a-modal v-model:open="groupModalVisible" :title="groupForm.groupId ? '编辑自选分组' : '新建自选分组'" @ok="saveGroup">
    <a-form :model="groupForm" :label-col="{ span: 5 }">
      <a-form-item label="分组名称" required><a-input v-model:value="groupForm.groupName" maxlength="60" /></a-form-item>
      <a-form-item label="排序"><a-input-number v-model:value="groupForm.sort" :min="0" style="width: 100%" /></a-form-item>
      <a-form-item label="备注"><a-textarea v-model:value="groupForm.remark" :rows="3" maxlength="255" /></a-form-item>
    </a-form>
  </a-modal>

  <a-modal v-model:open="securityModalVisible" title="选择股票或ETF" :footer="null" width="760px">
    <a-table size="small" row-key="securityId" :loading="securityLoading" :columns="securityColumns" :data-source="securityResults" :pagination="false">
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'action'"><a-button type="primary" size="small" @click="addSecurity(record)">加入</a-button></template>
      </template>
    </a-table>
  </a-modal>
  <SecurityKlineDrawer ref="klineDrawer" />
</template>

<script setup>
  import { computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, reactive, ref } from 'vue';
  import { message, Modal } from 'ant-design-vue';
  import { DeleteOutlined, EditOutlined, InfoCircleOutlined, PlusOutlined, ReloadOutlined } from '@ant-design/icons-vue';
  import { quantApi } from '/@/api/business/quant/quant-api';
  import { smartSentry } from '/@/lib/smart-sentry';
  import SecurityKlineDrawer from '../components/security-kline-drawer.vue';

  const groups = ref([]);
  const selectedKeys = ref([]);
  const quotes = ref([]);
  const loading = ref(false);
  const quoteError = ref('');
  const groupModalVisible = ref(false);
  const groupForm = reactive({ groupId: undefined, groupName: '', sort: 0, remark: '' });
  const securitySearch = ref('');
  const securityModalVisible = ref(false);
  const securityLoading = ref(false);
  const securityResults = ref([]);
  const klineDrawer = ref();
  let refreshTimer;
  let pageActive = false;
  let quoteRequestVersion = 0;

  const activeGroupId = computed(() => selectedKeys.value[0]);
  const activeGroup = computed(() => groups.value.find((item) => item.groupId === activeGroupId.value));
  const groupMenuItems = computed(() => groups.value.map((item) => ({ key: item.groupId, label: `${item.groupName} (${item.itemCount})` })));
  const refreshSeconds = computed(() => {
    const count = quotes.value.length;
    if (count <= 5) return 10;
    if (count <= 10) return 15;
    if (count <= 20) return 30;
    if (count <= 50) return 60;
    return 120;
  });
  const refreshDescription = computed(() => `共${quotes.value.length}只 · 自动刷新${refreshSeconds.value}秒 · 免费额度内分批请求`);

  const columns = [
    { title: '标的', dataIndex: 'security', width: 170, fixed: 'left' },
    { title: '现价', dataIndex: 'lastPrice', width: 90, align: 'right' },
    { title: '涨跌幅', dataIndex: 'changePct', width: 90, align: 'right' },
    { title: '今开', dataIndex: 'openPrice', width: 90, align: 'right' },
    { title: '最高', dataIndex: 'highPrice', width: 90, align: 'right' },
    { title: '最低', dataIndex: 'lowPrice', width: 90, align: 'right' },
    { title: '成交额', dataIndex: 'amount', width: 110, align: 'right' },
    { title: 'MA26', dataIndex: 'ma26', width: 90, align: 'right' },
    { title: 'MA60', dataIndex: 'ma60', width: 90, align: 'right' },
    { title: '趋势 / 操作建议', dataIndex: 'trendStatus', width: 190 },
    { title: '行情时间', dataIndex: 'quoteTime', width: 190 },
    { title: '操作', dataIndex: 'action', width: 110, fixed: 'right' },
  ];
  const securityColumns = [
    { title: '代码', dataIndex: 'symbol', width: 140 },
    { title: '名称', dataIndex: 'securityName' },
    { title: '类型', dataIndex: 'securityType', width: 90 },
    { title: '市场', dataIndex: 'market', width: 80 },
    { title: '操作', dataIndex: 'action', width: 80 },
  ];

  async function loadGroups(keepSelection = true) {
    const result = await quantApi.listWatchlistGroups();
    groups.value = result.data;
    if (!keepSelection || !groups.value.some((item) => item.groupId === activeGroupId.value)) selectedKeys.value = [groups.value[0]?.groupId];
  }

  async function loadQuotes(forceRefresh = false) {
    if (!activeGroupId.value) return;
    const groupId = activeGroupId.value;
    const requestVersion = ++quoteRequestVersion;
    loading.value = true;
    quoteError.value = '';
    try {
      const result = await quantApi.getWatchlistQuotes(groupId, forceRefresh);
      if (requestVersion !== quoteRequestVersion || groupId !== activeGroupId.value) return;
      const nextQuotes = result.data || [];
      if (nextQuotes.length || !quotes.value.length) quotes.value = nextQuotes;
      scheduleRefresh();
    } catch (error) {
      if (requestVersion !== quoteRequestVersion) return;
      quoteError.value = '行情刷新失败，请检查 TickFlow API Key、套餐权限或调用额度';
      smartSentry.captureError(error);
      scheduleRefresh();
    } finally {
      if (requestVersion === quoteRequestVersion) loading.value = false;
    }
  }

  function scheduleRefresh() {
    clearTimeout(refreshTimer);
    if (!pageActive) return;
    refreshTimer = setTimeout(() => loadQuotes(true), refreshSeconds.value * 1000);
  }

  function changeGroup() { quotes.value = []; loadQuotes(false); }
  function openGroupModal(group) { Object.assign(groupForm, group ? { ...group } : { groupId: undefined, groupName: '', sort: 0, remark: '' }); groupModalVisible.value = true; }

  async function saveGroup() {
    if (!groupForm.groupName.trim()) return message.warning('请输入分组名称');
    await quantApi.saveWatchlistGroup(groupForm);
    message.success('分组已保存');
    groupModalVisible.value = false;
    await loadGroups(false);
    await loadQuotes();
  }

  function deleteGroup() {
    Modal.confirm({ title: '删除自选分组', content: `确认删除“${activeGroup.value.groupName}”及其中的自选标的吗？`, okType: 'danger', onOk: async () => {
      await quantApi.deleteWatchlistGroup(activeGroupId.value); message.success('分组已删除'); await loadGroups(false); await loadQuotes();
    }});
  }

  async function searchSecurities() {
    if (!securitySearch.value.trim()) return message.warning('请输入股票代码或名称');
    securityModalVisible.value = true;
    securityLoading.value = true;
    try {
      const result = await quantApi.querySecurities({ searchWord: securitySearch.value, pageNum: 1, pageSize: 20 });
      securityResults.value = result.data.list;
    } finally { securityLoading.value = false; }
  }

  async function addSecurity(record) {
    await quantApi.addWatchlistItem({ groupId: activeGroupId.value, securityId: record.securityId });
    message.success(`${record.securityName}已加入自选`);
    securityModalVisible.value = false;
    await loadGroups();
    await loadQuotes(true);
  }

  function removeItem(record) {
    Modal.confirm({ title: '移除自选', content: `确认移除“${record.securityName}”吗？`, okType: 'danger', onOk: async () => {
      await quantApi.deleteWatchlistItem(record.itemId); message.success('已移除'); await loadGroups(); await loadQuotes();
    }});
  }

  function openKline(record) { klineDrawer.value.show(record); }
  function formatPrice(value) { return value == null ? '--' : Number(value).toFixed(value < 10 ? 3 : 2); }
  function formatPercent(value) { return value == null ? '--' : `${value > 0 ? '+' : ''}${(Number(value) * 100).toFixed(2)}%`; }
  function formatAmount(value) { if (value == null) return '--'; const n = Number(value); return n >= 1e8 ? `${(n / 1e8).toFixed(2)}亿` : `${(n / 1e4).toFixed(2)}万`; }
  function priceClass(value) { return value > 0 ? 'price-up' : value < 0 ? 'price-down' : ''; }
  function trendColor(status) { return status === '趋势持有' ? 'green' : status === '高风险' ? 'red' : status === '减仓观察' ? 'orange' : 'default'; }
  function adviceColor(action) { return action === '卖出' ? 'red' : action === '减仓' ? 'orange' : action === '持有' ? 'green' : 'default'; }
  function trendAdvice(record) {
    if (record.trendStatus === '高风险') {
      return {
        title: '中长期趋势已经转弱',
        condition: `现价 ${formatPrice(record.lastPrice)} 低于 MA60 ${formatPrice(record.ma60)}`,
        holdingAction: '卖出或至少显著降低仓位，等待重新站上MA60。',
        emptyAction: '继续观望，不建议此时新开仓。',
        action: '卖出',
      };
    }
    if (record.trendStatus === '减仓观察') {
      return {
        title: '短中期趋势转弱',
        condition: `现价低于 MA26 ${formatPrice(record.ma26)}，但仍位于 MA60 ${formatPrice(record.ma60)} 之上`,
        holdingAction: '考虑减仓并观察MA60支撑。',
        emptyAction: '暂时观望，等待重新站上MA26。',
        action: '减仓',
      };
    }
    if (record.trendStatus === '趋势持有') {
      return {
        title: '短中期与中长期趋势保持强势',
        condition: `现价同时位于 MA26 ${formatPrice(record.ma26)} 和 MA60 ${formatPrice(record.ma60)} 之上`,
        holdingAction: '继续持有，后续关注是否跌破MA26。',
        emptyAction: '观望或等待明确买点，不能仅凭均线位置追高。',
        action: '持有',
      };
    }
    return {
      title: '暂时无法形成策略判断',
      condition: '历史日K不足60根，或者实时行情已经过期。',
      holdingAction: '保持谨慎，不根据当前结果操作。',
      emptyAction: '观望，先同步足够的前复权日K。',
      action: '观望',
    };
  }

  function stopPageRefresh() {
    pageActive = false;
    quoteRequestVersion += 1;
    loading.value = false;
    clearTimeout(refreshTimer);
    refreshTimer = undefined;
  }

  async function loadPage(keepSelection) {
    try {
      await loadGroups(keepSelection);
      if (pageActive) await loadQuotes(false);
    } catch (error) {
      if (!pageActive) return;
      quoteError.value = '自选分组加载失败，已保留当前数据，请稍后重试。';
      smartSentry.captureError(error);
    }
  }

  onMounted(() => {
    pageActive = true;
    loadPage(false);
  });
  onActivated(() => {
    if (pageActive) return;
    pageActive = true;
    loadPage(true);
  });
  onDeactivated(stopPageRefresh);
  onBeforeUnmount(stopPageRefresh);
</script>

<style scoped lang="less">
  .watchlist-layout { display: grid; grid-template-columns: 220px minmax(0, 1fr); min-height: calc(100vh - 130px); background: #fff; }
  .group-panel { border-right: 1px solid #edf0f3; padding: 12px 8px; }
  .group-header { display: flex; align-items: center; justify-content: space-between; padding: 4px 12px 12px; font-weight: 600; }
  .group-actions { display: flex; justify-content: center; gap: 4px; padding-top: 10px; border-top: 1px solid #f0f0f0; }
  .quote-panel { min-width: 0; padding: 16px; }
  .quote-error { margin-bottom: 12px; }
  .quote-toolbar { display: flex; align-items: center; justify-content: space-between; gap: 16px; margin-bottom: 14px; }
  .quote-toolbar h2 { margin: 0 0 4px; font-size: 18px; line-height: 1.4; }
  .refresh-state { color: #7a8089; font-size: 12px; }
  .toolbar-actions { display: flex; align-items: center; gap: 10px; }
  .security-cell { display: flex; flex-direction: column; line-height: 1.45; }
  .security-cell span { color: #7a8089; font-size: 12px; }
  .price-up { color: #cf1322; font-weight: 600; }
  .price-down { color: #07885a; font-weight: 600; }
  .trend-cell { display: flex; align-items: center; gap: 2px; white-space: nowrap; cursor: help; }
  .trend-info { color: #8c8c8c; margin-left: 2px; }
  .trend-tooltip { display: flex; flex-direction: column; gap: 5px; max-width: 360px; line-height: 1.5; }
  .trend-tooltip-note { color: #d9d9d9; border-top: 1px solid rgba(255, 255, 255, 0.18); margin-top: 3px; padding-top: 5px; }
  @media (max-width: 900px) {
    .watchlist-layout { grid-template-columns: 1fr; }
    .group-panel { border-right: 0; border-bottom: 1px solid #edf0f3; }
    .quote-toolbar { align-items: flex-start; flex-direction: column; }
    .toolbar-actions { width: 100%; flex-wrap: wrap; }
  }
</style>
