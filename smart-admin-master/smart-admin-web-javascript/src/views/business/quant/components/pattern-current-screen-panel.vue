<template>
  <section class="screen-panel">
    <header class="screen-head">
      <div>
        <span class="kicker">CURRENT PATTERN SCREEN</span>
        <h2>当前标的形态筛选</h2>
        <p>固定同一个已完成日 K 和形态参数，逐只识别股票的主形态。三重顶、双顶用于风险排查；双底等偏多形态仅供观察。识别到形态不等于可以买入。</p>
      </div>
      <a-space>
        <a-button :loading="starting" :disabled="screen.status === 'RUNNING'" type="primary" @click="start(false)">启动扫描</a-button>
        <a-button :loading="starting" :disabled="screen.status === 'RUNNING'" @click="start(true)">重新扫描</a-button>
        <a-button :loading="cancelling" :disabled="screen.status !== 'RUNNING'" danger @click="cancelScan">取消扫描</a-button>
        <a-button :loading="loading" @click="load">刷新结果</a-button>
      </a-space>
    </header>

    <a-alert v-if="error" type="error" show-icon :message="error" />
    <a-alert v-if="screen.status === 'FAILED'" type="error" show-icon :message="screen.message || '本轮扫描失败，未发布新快照'" />
    <a-alert v-if="screen.status === 'CANCELLED'" type="info" show-icon :message="screen.message || '扫描已取消，未发布新快照'" />
    <a-alert v-if="screen.snapshotAvailable && !screen.snapshotCurrent" type="warning" show-icon
      :message="loading ? '正在重新核验形态快照的日期、参数和质量检查状态；详情暂不可用。'
        : `当前列表来自 ${screen.snapshotDate || '未知日期'} 的上一轮快照；本轮扫描尚未完成或已失败。旧结果仅供查看，完成新扫描后才能打开实时研判复核。`" />
    <a-alert v-else-if="screen.status === 'COMPLETED_PARTIAL'" type="warning" show-icon :message="`本轮结果为部分覆盖：失败 ${screen.failedSecurityCount || 0}、日K过期 ${screen.staleSecurityCount || 0}、日K不足 ${screen.insufficientSecurityCount || 0} 只。`" />
    <a-alert v-if="!screen.snapshotAvailable && !['FAILED', 'CANCELLED'].includes(screen.status)" type="info" show-icon :message="screen.message || '尚未扫描当前标的'" />

    <div class="screen-meta">
      <span>任务 <b>{{ statusLabel(screen.status) }}</b></span>
      <span>本轮数据截止 <b>{{ screen.dataCutoffDate || '--' }}</b></span>
      <span>列表快照截止 <b>{{ screen.snapshotDate || '--' }}</b></span>
      <span>参数 <b>{{ screen.configVersion || '--' }}</b></span>
      <span>快照生成 <b>{{ screen.snapshotCompletedTime || '--' }}</b></span>
      <span>质量检查 <b>{{ screen.snapshotQualityCheckTime || '--' }}</b></span>
      <span>进度 <b>{{ screen.processedSecurityCount || 0 }}/{{ screen.totalSecurityCount || 0 }}</b></span>
      <span>本轮识别主形态 <b>{{ screen.matchedSecurityCount || 0 }} 只</b></span>
      <span>仅趋势/区间观察 <b>{{ screen.noPatternSecurityCount || 0 }} 只</b></span>
      <span>质量合格覆盖 <b>{{ screen.qualityEligiblePct == null ? '--' : `${screen.qualityEligiblePct}%` }}</b></span>
      <span>已检查可用覆盖 <b>{{ screen.usableCoveragePct == null ? '--' : `${screen.usableCoveragePct}%` }}</b></span>
    </div>
    <a-progress v-if="screen.status === 'RUNNING' && screen.totalSecurityCount" :percent="Math.round((screen.processedSecurityCount || 0) / screen.totalSecurityCount * 100)" size="small" />
    <p v-if="screen.recentFailures?.length" class="failures">最近失败：{{ screen.recentFailures.join('；') }}</p>

    <div class="screen-filters">
      <label>形态 <a-select v-model:value="filters.patternType" :options="patternOptions" style="width: 180px" @change="refreshFilters" /></label>
      <label>方向 <a-select v-model:value="filters.direction" :options="directionOptions" style="width: 130px" @change="refreshFilters" /></label>
      <label>状态 <a-select v-model:value="filters.phase" :options="phaseOptions" style="width: 170px" @change="refreshFilters" /></label>
      <label>板块 <a-select v-model:value="filters.styleTag" :options="styleOptions" style="width: 150px" @change="refreshFilters" /></label>
      <label>确认日期 <a-range-picker v-model:value="confirmationRange" style="width: 245px" @change="refreshFilters" /></label>
      <label>数据质量 <a-select value="COMPLETE" :options="qualityOptions" style="width: 125px" disabled /></label>
      <span>默认仅看仍有效的已确认形态；形成中和失效结果需要主动切换。</span>
    </div>

    <a-table row-key="securityId" size="small" :loading="loading" :data-source="screen.rows || []" :columns="columns"
      :pagination="{ current: page, pageSize: 20, total: screen.totalRows || 0, showSizeChanger: false }" :scroll="{ x: 1300 }" @change="onTableChange">
      <template #bodyCell="{ column, record }">
        <template v-if="column.key === 'security'"><strong>{{ record.securityName }}</strong><br /><small>{{ record.symbol }} · {{ record.industryName || '行业待补充' }}</small></template>
        <template v-else-if="column.key === 'pattern'"><a-tag :color="record.direction === 'BEARISH' ? 'red' : 'blue'">{{ record.patternName || record.patternType }}</a-tag></template>
        <template v-else-if="column.key === 'phase'"><a-tooltip :title="record.invalidationReason || record.summary || '无额外失效说明'"><a-tag :color="record.phase === 'CONFIRMED' ? 'green' : 'default'">{{ phaseLabel(record.phase) }}</a-tag></a-tooltip></template>
        <template v-else-if="column.key === 'prices'">支撑 {{ price(record.supportPrice) }} · 压力 {{ price(record.resistancePrice) }}<br />确认 {{ price(record.confirmationPrice) }}<br />软失效 {{ price(record.softInvalidationPrice) }} · 硬失效 {{ price(record.hardInvalidationPrice) }}</template>
        <template v-else-if="column.key === 'confidence'">{{ record.confidence ?? '--' }}<small> / 100，非胜率</small></template>
        <template v-else-if="column.key === 'action'"><a-tooltip :title="screen.snapshotCurrent ? '先核对该标的日K是否与快照一致，再打开实时研判' : '旧快照不能与实时研判直接对照，请先完成新扫描'"><a-button type="link" size="small" :loading="reviewingId === record.securityId" :disabled="!screen.snapshotCurrent" @click="openDetails(record)">K线与研判详情</a-button></a-tooltip></template>
      </template>
      <template #emptyText><a-empty :description="emptyDescription" /></template>
    </a-table>
    <p class="screen-note">{{ screen.note }} 数据来自本地前复权日K；质量检查时间变化会使旧快照失效。若直接改写日K而未重新检查质量，请手动重新扫描。质量不完整的标的不输出形态；支撑/压力只展示引擎已有锚点。进程重启后需手动重建快照。</p>
  </section>
</template>

<script setup>
  import { computed, onActivated, onDeactivated, onMounted, onUnmounted, reactive, ref } from 'vue';
  import { quantApi } from '/@/api/business/quant/quant-api';

  const emit = defineEmits(['open-kline']);
  const screen = ref({ status: 'IDLE', rows: [], patternOptions: [] });
  const filters = reactive({ patternType: 'ALL', direction: 'ALL', phase: 'CONFIRMED', styleTag: 'ALL' });
  const confirmationRange = ref([]);
  const page = ref(1);
  const loading = ref(false);
  const starting = ref(false);
  const cancelling = ref(false);
  const reviewingId = ref(null);
  const error = ref('');
  let timer;
  let heartbeat;
  let active = false;
  let reloadQueued = false;

  const patternOptions = computed(() => [{ value: 'ALL', label: '全部形态' }, ...(screen.value.patternOptions || [])]);
  const directionOptions = [{ value: 'ALL', label: '全部方向' }, { value: 'BULLISH', label: '偏多' }, { value: 'BEARISH', label: '偏空' }, { value: 'NEUTRAL', label: '中性' }];
  const phaseOptions = [{ value: 'CONFIRMED', label: '已确认·仍有效' }, { value: 'FORMING_OR_PENDING', label: '形成中/待确认' }, { value: 'TARGET_COMPLETED', label: '目标已完成/超越' }, { value: 'INVALID_OR_EXPIRED', label: '已失效/过期' }, { value: 'ALL', label: '全部状态' }];
  const styleOptions = computed(() => [{ value: 'ALL', label: '全部板块' }, ...(screen.value.styleOptions || [])]);
  const qualityOptions = [{ value: 'COMPLETE', label: '仅完整日K' }];
  const emptyDescription = computed(() => {
    if (!screen.value.snapshotAvailable) return '先启动扫描，再按形态筛选';
    if (!screen.value.snapshotCurrent) return '当前仅有旧快照可查看，请重新扫描后复核';
    if (!screen.value.matchedSecurityCount && screen.value.noPatternSecurityCount)
      return `本轮已检查${screen.value.noPatternSecurityCount}只标的，仅识别到趋势/区间观察，未形成经典主形态`;
    return '本次快照没有符合所选形态和状态的标的';
  });
  const columns = [
    { title: '标的', key: 'security', width: 180 },
    { title: '主形态', key: 'pattern', width: 140 },
    { title: '方向', dataIndex: 'direction', width: 95, customRender: ({ text }) => ({ BULLISH: '偏多', BEARISH: '偏空', NEUTRAL: '中性' })[text] || '--' },
    { title: '状态', key: 'phase', width: 130 },
    { title: '确认日', dataIndex: 'confirmationDate', width: 110 },
    { title: '日K截止', dataIndex: 'latestTradeDate', width: 110 },
    { title: '当前价', dataIndex: 'latestPrice', width: 100 },
    { title: '关键价位', key: 'prices', width: 245 },
    { title: '形态强度', key: 'confidence', width: 130 },
    { title: '数据质量', dataIndex: 'dataQualityStatus', width: 100 },
    { title: '复核', key: 'action', width: 145 },
  ];

  function statusLabel(value) { return ({ IDLE: '未启动', RUNNING: '扫描中', COMPLETED: '已完成', COMPLETED_PARTIAL: '部分完成', FAILED: '失败', CANCELLED: '已取消' })[value] || value || '--'; }
  function phaseLabel(value) { return ({ CONFIRMED: '已确认', FORMING: '形成中', BREAKOUT_PENDING: '待确认', INVALIDATED: '已失效', FALSE_BREAKOUT: '假突破', STALE: '已过期', EXHAUSTED: '目标已完成', TARGET_REACHED: '目标已到达', TARGET_OVERSHOT: '超越目标' })[value] || value || '--'; }
  function price(value) { return value == null ? '--' : Number(value).toFixed(2); }

  async function load() {
    if (loading.value) { reloadQueued = true; return; }
    loading.value = true;
    if (screen.value.snapshotCurrent) screen.value = { ...screen.value, snapshotCurrent: false };
    try {
      const response = await quantApi.getCurrentPatternScreen({ ...filters,
        confirmationFrom: confirmationRange.value?.[0]?.format('YYYY-MM-DD'),
        confirmationTo: confirmationRange.value?.[1]?.format('YYYY-MM-DD'),
        page: page.value, pageSize: 20 });
      if (!reloadQueued) {
        screen.value = response.data || { status: 'IDLE', rows: [], patternOptions: [] };
        page.value = screen.value.page || 1;
        error.value = '';
      }
    } catch (cause) {
      screen.value = { ...screen.value, snapshotCurrent: false };
      error.value = cause?.msg || '读取形态筛选结果失败，请稍后重试';
    }
    finally {
      loading.value = false;
      clearTimeout(timer);
      if (active) {
        if (reloadQueued) {
          reloadQueued = false;
          timer = setTimeout(load, 0);
        } else if (screen.value.status === 'RUNNING') timer = setTimeout(load, 2500);
      }
    }
  }
  async function start(force) {
    if (starting.value) return;
    starting.value = true;
    try { await quantApi.startCurrentPatternScreen(force); await load(); }
    catch (cause) { error.value = cause?.msg || '启动形态扫描失败'; }
    finally { starting.value = false; }
  }
  async function cancelScan() {
    if (cancelling.value || screen.value.status !== 'RUNNING') return;
    cancelling.value = true;
    try {
      const response = await quantApi.cancelCurrentPatternScreen();
      screen.value = response.data || screen.value;
      error.value = '';
      await load();
    } catch (cause) { error.value = cause?.msg || '取消形态扫描失败，请刷新状态'; }
    finally { cancelling.value = false; }
  }
  async function openDetails(record) {
    if (!screen.value.snapshotCurrent || reviewingId.value != null) return;
    const snapshotDate = screen.value.snapshotDate;
    const snapshotCompletedTime = screen.value.snapshotCompletedTime;
    reviewingId.value = record.securityId;
    try {
      await quantApi.verifyCurrentPatternScreenRow(record.securityId);
      if (!screen.value.snapshotCurrent || screen.value.snapshotDate !== snapshotDate
          || screen.value.snapshotCompletedTime !== snapshotCompletedTime) {
        error.value = '形态快照正在复核或已变化，请刷新结果后重试';
        return;
      }
      error.value = '';
      emit('open-kline', record);
    } catch (cause) { error.value = cause?.data?.msg || cause?.msg || '无法核对当前标的日K，请重新扫描后复核'; }
    finally { reviewingId.value = null; }
  }
  function refreshFilters() { page.value = 1; load(); }
  function onTableChange(pagination) { page.value = pagination.current || 1; load(); }
  function refreshIfVisible() { if (active && document.visibilityState === 'visible') load(); }
  function activate() {
    if (active) return;
    active = true;
    heartbeat = window.setInterval(refreshIfVisible, 5 * 60 * 1000);
    window.addEventListener('focus', refreshIfVisible);
    document.addEventListener('visibilitychange', refreshIfVisible);
    load();
  }
  function deactivate() {
    active = false;
    reloadQueued = false;
    clearTimeout(timer);
    window.clearInterval(heartbeat);
    heartbeat = undefined;
    window.removeEventListener('focus', refreshIfVisible);
    document.removeEventListener('visibilitychange', refreshIfVisible);
  }
  onMounted(activate);
  onActivated(activate);
  onDeactivated(deactivate);
  onUnmounted(deactivate);
</script>

<style scoped lang="less">
  .screen-panel { margin: 16px 0; padding: 20px; border: 1px solid #dce6f2; border-radius: 12px; background: #fff; }
  .screen-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 20px; }
  .screen-head h2 { margin: 4px 0 6px; color: #172e50; font-size: 20px; }
  .screen-head p, .screen-note { color: #60718a; line-height: 1.7; }
  .kicker { color: #3178c6; font-size: 11px; font-weight: 700; letter-spacing: .08em; }
  .screen-meta { display: grid; grid-template-columns: repeat(6, minmax(0, 1fr)); gap: 8px; margin: 14px 0; }
  .screen-meta span { padding: 10px 12px; border: 1px solid #e6eef6; border-radius: 8px; background: #f8fbff; color: #71819a; font-size: 12px; }
  .screen-meta b { display: block; margin-top: 3px; color: #163252; font-size: 15px; }
  .screen-filters { display: flex; align-items: center; flex-wrap: wrap; gap: 12px; margin: 14px 0; }
  .screen-filters label { display: flex; align-items: center; gap: 6px; color: #536780; }
  .screen-filters > span, .screen-note, .failures { color: #78879a; font-size: 12px; }
  .failures { color: #ad4e00; }
  @media (max-width: 1100px) { .screen-meta { grid-template-columns: repeat(3, minmax(0, 1fr)); } .screen-head { flex-wrap: wrap; } }
</style>
