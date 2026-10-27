<template>
  <div class="page-stack">
    <PageSection flush>
      <div class="toolbar">
        <a-input-search v-model:value="form.searchWord" placeholder="代码或名称" enter-button="查询" @search="reset" />
        <a-select v-model:value="form.securityType" allow-clear placeholder="全部类型" :options="typeOptions" @change="reset" />
      </div>
    </PageSection>
    <div v-if="coverage.totalCount" class="coverage-strip">
      <div><span>主数据覆盖</span><strong>{{ coverage.coveragePct || 0 }}%</strong></div>
      <p>总 {{ coverage.totalCount }} · 已覆盖 {{ coverage.availableCount }} · 部分 {{ coverage.partialCount }} · 待补齐 {{ coverage.pendingCount }}</p>
      <div v-if="coverageTypes.length" class="coverage-type-list">
        <span v-for="item in coverageTypes" :key="item.securityType" :class="coverageTypeClass(item)">
          {{ item.securityTypeLabel }} {{ item.coveragePct || 0 }}% · {{ item.totalCount || 0 }}
        </span>
      </div>
    </div>
    <div class="quality-actions">
      <a-button :loading="qualityLoading" @click="checkQuality"><SafetyCertificateOutlined />检查数据质量</a-button>
      <span>盘中正式日K检查到上一交易日</span>
    </div>
    <div class="status-history-coverage">
      <div><strong>历史状态完整连续覆盖 {{ statusCoverage.coveragePct || 0 }}%</strong><span>{{ statusCoverage.startDate || '--' }} 至 {{ statusCoverage.endDate || '--' }}</span><a-tag v-if="statusCoverage.partialResult" color="orange">部分结果</a-tag><a-button type="text" size="small" :loading="statusCoverageRefreshing" @click="loadStatusCoverage">刷新</a-button></div>
      <a-range-picker v-model:value="statusCoverageRange" :disabled-date="disableIndustryDate" size="small" style="width:100%;margin-top:7px" @change="loadStatusCoverage" />
      <p>完整 {{ statusCoverage.coveredStockCount || 0 }} · 部分 {{ statusCoverage.partialCoveredStockCount || 0 }} · 缺失 {{ statusCoverage.missingStockCount || 0 }} · 需验证 {{ statusCoverage.requiredStockCount || 0 }}</p>
      <p v-if="statusCoverage.earliestReliableDate || statusCoverage.unqueriedStockCount">最早可靠记录 {{ statusCoverage.earliestReliableDate || '--' }}<template v-if="statusCoverage.unqueriedStockCount"> · 未查询 {{ statusCoverage.unqueriedStockCount }}</template></p>
      <small>{{ statusCoverage.message || '历史ST/退市状态覆盖诊断' }}<template v-if="statusCoverage.totalBatchCount">（已查询 {{ statusCoverage.queriedBatchCount || 0 }}/{{ statusCoverage.totalBatchCount }} 批）</template></small>
    </div>
    <div class="financial-backfill">
      <div class="financial-head"><strong>基本面覆盖 {{ financialStatus.coveragePct || 0 }}%</strong><span>{{ financialStatus.message || '可从这里启动缺失财务指标补齐' }}</span></div>
      <a-progress :percent="Number(financialStatus.progressPct || 0)" :show-info="false" size="small" status="active" />
      <div class="financial-progress"><span>进度 {{ financialStatus.processedCount || 0 }}/{{ financialStatus.totalCount || 0 }}（{{ financialStatus.progressPct || 0 }}%）</span><span>成功 {{ financialStatus.successCount || 0 }} · 失败 {{ financialStatus.failedCount || 0 }}</span><span>剩余 {{ financialStatus.remainingCount || 0 }}</span><span v-if="financialStatus.estimatedRemainingSeconds">预计 {{ formatDuration(financialStatus.estimatedRemainingSeconds) }}</span><span v-if="financialStatus.currentSymbol">当前 {{ financialStatus.currentSymbol }}</span></div>
      <div class="financial-phase"><span :class="'phase-' + String(financialStatus.phase || 'NOT_STARTED').toLowerCase()">{{ financialPhaseName(financialStatus.phase) }}</span><strong v-if="financialStatus.targetReached">已达到70%门槛，可安排验证</strong><small v-else>达到70%后才允许恢复基本面权重搜索</small></div>
      <div class="financial-actions">
        <a-button size="small" type="primary" :loading="financialLoading" :disabled="financialStatus.running || financialStatus.targetReached" @click="startFinancialBackfill">开始补齐</a-button>
        <a-button size="small" danger :disabled="!financialStatus.running" @click="stopFinancialBackfill">暂停任务</a-button>
        <a-button size="small" type="text" :loading="financialRefreshing" @click="loadFinancialStatus">刷新</a-button>
      </div>
    </div>
    <div class="industry-backfill">
      <div class="financial-head"><strong>历史ST状态回填</strong><span>{{ statusBackfill.message || 'BaoStock优先，沪深交易所官方证据回退' }}</span></div>
      <a-range-picker v-model:value="statusBackfillRange" :disabled="statusBackfill.running" :disabled-date="disableIndustryDate" style="width:100%;margin-top:8px" />
      <a-progress :percent="Number(statusBackfill.progressPct || 0)" :show-info="false" size="small" :status="statusBackfill.running ? 'active' : Number(statusBackfill.coveragePct || 0) >= 90 ? 'success' : 'normal'" />
      <div class="financial-progress"><span>连续覆盖 {{ statusBackfill.coveragePct || 0 }}%</span><span>进度 {{ statusBackfill.processedCount || 0 }}/{{ statusBackfill.totalCount || 0 }}</span><span>成功 {{ statusBackfill.successCount || 0 }} · 失败 {{ statusBackfill.failedCount || 0 }}</span><span>BaoStock {{ statusBackfill.baostockSuccessCount || 0 }} · 深交所 {{ statusBackfill.szseSuccessCount || 0 }} · 上交所 {{ statusBackfill.sseSuccessCount || 0 }}</span><span>官方退市边界 {{ statusBackfill.officialExitCount || 0 }}</span><span>北交所暂不覆盖 {{ statusBackfill.fallbackUnsupportedMarketCount || 0 }}</span><span>已覆盖跳过 {{ statusBackfill.skippedCoveredCount || 0 }}</span></div>
      <div class="financial-actions">
        <a-button size="small" type="primary" :loading="statusBackfillLoading" :disabled="statusBackfill.running" @click="startStatusBackfill(false)">{{ statusBackfill.canResume ? '继续' : '开始' }}</a-button>
        <a-button size="small" :disabled="statusBackfill.running || !statusBackfill.canRetry" @click="startStatusBackfill(true)">重试失败</a-button>
        <a-button size="small" danger :disabled="!statusBackfill.running" @click="pauseStatusBackfill">暂停</a-button>
        <a-button size="small" type="text" :loading="statusBackfillRefreshing" @click="loadStatusBackfill">刷新</a-button>
      </div>
      <small v-if="statusBackfill.lastError" class="industry-error">最近失败：{{ statusBackfill.lastError }}</small>
    </div>
    <div class="industry-backfill">
      <div class="financial-head"><strong>历史行业回填</strong><span>{{ industryStatus.message || '按月末观察日补齐历史行业，供回放使用' }}</span></div>
      <a-range-picker v-model:value="industryRange" :disabled-date="disableIndustryDate" style="width:100%;margin-top:8px" />
      <div class="industry-controls">
        <span>步长（月）</span><a-input-number v-model:value="industryStepMonths" :min="1" :max="12" />
        <a-button size="small" type="primary" :loading="industryLoading" :disabled="industryStatus.running" @click="startIndustryBackfill">开始</a-button>
        <a-button size="small" danger :disabled="!industryStatus.running" @click="stopIndustryBackfill">暂停</a-button>
        <a-button size="small" type="text" :loading="industryRefreshing" @click="loadIndustryStatus">刷新</a-button>
      </div>
      <div class="financial-progress"><span>进度 {{ industryStatus.processedSnapshots || 0 }}/{{ industryStatus.totalSnapshots || 0 }}（{{ industryStatus.progressPct || 0 }}%）</span><span>成功 {{ industryStatus.successSnapshots || 0 }} · 失败 {{ industryStatus.failedSnapshots || 0 }}</span><span v-if="industryStatus.currentSnapshotDate">当前 {{ industryStatus.currentSnapshotDate }}</span></div>
      <small v-if="industryStatus.lastError" class="industry-error">最近失败：{{ industryStatus.lastError }}</small>
    </div>
    <a-spin :spinning="loading">
      <div v-if="rows.length" class="security-list">
        <article v-for="item in rows" :key="item.securityId">
          <header>
            <div>
              <strong>{{ item.securityName }}</strong>
              <span>{{ item.symbol }} · {{ typeName(item.securityType) }} · {{ item.market }}</span>
            </div>
            <a-tag :color="qualityColor(item.qualityStatus)">{{ qualityName(item.qualityStatus) }}</a-tag>
          </header>
          <div class="two-column-detail">
            <div class="detail-item">
              <span class="term-label" @click.stop="showTerm('actualExpectedKline', '实际 / 应有K线')">实际 / 应有K线</span>
              <strong>{{ item.actualKlineCount ?? item.actualCount ?? '--' }} / {{ item.expectedKlineCount ?? item.expectedCount ?? '--' }}</strong>
            </div>
            <div class="detail-item">
              <span class="term-label" @click.stop="showTerm('latestExpectedDate', '最后 / 应有最新日')">最后 / 应有最新日</span>
              <strong>{{ item.latestKlineDate || item.latestTradeDate || item.latestDate || '--' }} / {{ item.expectedLatestKlineDate || '--' }}</strong>
            </div>
          </div>
          <div class="master-row"><span class="term-label" @click.stop="showTerm('masterDataStatus', '主数据')">主数据</span><strong>{{ masterName(item.masterDataStatus) }}</strong><em>{{ item.masterDataMessage || '基础主数据覆盖状态' }}</em></div>
          <div v-if="item.securityType === 'CONVERTIBLE_BOND'" class="bond-row">
            <span>正股 {{ item.underlyingName || '-' }} {{ item.underlyingCode || '' }} · 转股价 {{ item.conversionPrice || '-' }} · 到期 {{ item.maturityDate || '-' }}</span>
            <div>
              <a-tag :color="redemptionColor(item.redemptionDataStatus)" :title="item.redemptionStatus || '强赎状态未覆盖'">{{ item.redemptionStatusLabel || '未覆盖' }}</a-tag>
              <small>{{ redemptionTime(item.redemptionStatusUpdateTime) }}</small>
            </div>
          </div>
          <div class="quality-grid">
            <span v-for="metric in qualityMetrics(item)" :key="metric.label" :class="metric.className">{{ metric.label }} {{ metric.value }}</span>
          </div>
          <p>{{ item.qualityProblemReason || item.problemReason || '尚未检查数据质量' }}</p>
          <footer>
            <a-button type="link" size="small" :loading="syncingId===item.securityId" @click="sync(item)">同步日K</a-button>
            <a-button type="link" size="small" @click="openKline(item)">分时K线</a-button>
            <a-button type="link" size="small" @click="selectDecision(item)">个股分析</a-button>
          </footer>
        </article>
      </div>
      <StateBlock v-else-if="errorMessage" type="error" title="标的列表加载失败" :description="errorMessage" action-text="重新查询" @action="reset" />
      <StateBlock v-else type="empty" title="没有匹配的标的" description="可以换一个代码、名称或标的类型再查。" />
    </a-spin>
    <a-button v-if="rows.length < total" block :loading="loadingMore" @click="loadMore">加载更多（{{ rows.length }}/{{ total }}）</a-button>
    <SecurityRealtimeKline v-if="klineReady" ref="kline" />
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, defineAsyncComponent } from 'vue';
import dayjs from 'dayjs';
import { useRouter } from 'vue-router';
import { Modal, message } from 'ant-design-vue';
import { SafetyCertificateOutlined } from '@ant-design/icons-vue';
import PageSection from '@/components/PageSection.vue';
const loadSecurityRealtimeKline = () => import('@/components/SecurityRealtimeKline.vue');
const SecurityRealtimeKline = defineAsyncComponent(loadSecurityRealtimeKline);
import StateBlock from '@/components/StateBlock.vue';
import { quantApi } from '@/api';
import { qualityColor, qualityName } from '@/utils/format';
import { termText } from '@/utils/term-glossary';

const router = useRouter();
const rows = ref([]);
const errorMessage = ref('');
const total = ref(0);
const loading = ref(false);
const loadingMore = ref(false);
const qualityLoading = ref(false);
const financialLoading = ref(false);
const financialRefreshing = ref(false);
const syncingId = ref();
const kline = ref();
const klineReady = ref(false);
const form = reactive({ searchWord: '', securityType: undefined, pageNum: 1, pageSize: 20 });
const coverage = reactive({ totalCount: 0, availableCount: 0, partialCount: 0, pendingCount: 0, noCoverageCount: 0, coveragePct: 0, typeCoverages: [] });
const typeOptions = [{ label: 'A股', value: 'STOCK' }, { label: 'ETF', value: 'ETF' }, { label: '可转债', value: 'CONVERTIBLE_BOND' }, { label: '指数', value: 'INDEX' }, { label: '基金', value: 'FUND' }];
const coverageTypes = computed(() => (coverage.typeCoverages || []).filter((item) => Number(item.totalCount || 0) > 0));
const financialStatus = reactive({ running: false, coveragePct: 0, progressPct: 0, remainingCount: 0, estimatedRemainingSeconds: null, targetReached: false, phase: 'NOT_STARTED', processedCount: 0, totalCount: 0, successCount: 0, failedCount: 0, message: '' });
const statusCoverage = reactive({ coveragePct: 0, listedStockCount: 0, requiredStockCount: 0, coveredStockCount: 0, partialCoveredStockCount: 0, missingStockCount: 0, unqueriedStockCount: 0, reliableRecordCount: 0, inferredRecordCount: 0, earliestReliableDate: '', partialResult: false, queriedBatchCount: 0, totalBatchCount: 0, message: '' });
const statusCoverageRange = ref([dayjs().subtract(4, 'year'), dayjs().subtract(1, 'day')]);
const statusCoverageRefreshing = ref(false);
const statusBackfillEnd = dayjs().subtract(21, 'day');
const statusBackfillRange = ref([statusBackfillEnd.subtract(4, 'year'), statusBackfillEnd]);
const statusBackfill = reactive({ running: false, paused: false, canResume: false, canRetry: false, coveragePct: 0, progressPct: 0, totalCount: 0, processedCount: 0, successCount: 0, failedCount: 0, baostockSuccessCount: 0, szseSuccessCount: 0, sseSuccessCount: 0, officialExitCount: 0, fallbackUnsupportedMarketCount: 0, skippedCoveredCount: 0, lastError: '', message: '' });
const statusBackfillLoading = ref(false);
const statusBackfillRefreshing = ref(false);
const industryStatus = reactive({ running: false, rangeStart: '', rangeEnd: '', stepMonths: 3, totalSnapshots: 0, processedSnapshots: 0, successSnapshots: 0, failedSnapshots: 0, currentSnapshotDate: '', lastError: '', message: '' });
const industryRange = ref([dayjs().subtract(4, 'year'), dayjs().subtract(1, 'day')]);
const industryStepMonths = ref(3);
const industryLoading = ref(false);
const industryRefreshing = ref(false);
let financialTimer;
function scheduleStatusPolling() {
  if (financialTimer) window.clearTimeout(financialTimer);
  if (!(financialStatus.running || statusBackfill.running || industryStatus.running)) return;
  financialTimer = window.setTimeout(async () => {
    await Promise.allSettled([loadStatusBackfill(), loadFinancialStatus(), loadIndustryStatus()]);
    scheduleStatusPolling();
  }, 15000);
}

async function loadCoverage() { try { Object.assign(coverage, (await quantApi.securityCoverage()).data || {}); } catch (e) {} }
async function loadStatusCoverage() {
  statusCoverageRefreshing.value = true;
  try {
    const range = statusCoverageRange.value;
    const params = range?.length === 2 ? { startDate: range[0].format('YYYY-MM-DD'), endDate: range[1].format('YYYY-MM-DD') } : undefined;
    Object.assign(statusCoverage, (await quantApi.securityStatusHistoryCoverage(params)).data || {});
  } catch (e) {} finally { statusCoverageRefreshing.value = false; }
}
async function query(append = false) {
  append ? loadingMore.value = true : loading.value = true;
  try {
    errorMessage.value = '';
    // Coverage is supplementary data; fetch it with the first page so it does
    // not add a second network round trip before the list can render.
    const [listResult, coverageResult] = await Promise.allSettled([
      quantApi.securities(form),
      append ? Promise.resolve(null) : quantApi.securityCoverage(),
    ]);
    if (listResult.status === 'rejected') throw listResult.reason;
    const d = listResult.value?.data || {};
    rows.value = append ? [...rows.value, ...(d.list || [])] : d.list || [];
    total.value = d.total || rows.value.length;
    if (!append && coverageResult.status === 'fulfilled') Object.assign(coverage, coverageResult.value?.data || {});
  } catch (error) {
    errorMessage.value = error?.msg || error?.message || '行情服务暂时不可用，请稍后重试。';
  } finally {
    loading.value = false;
    loadingMore.value = false;
  }
}
function reset() { form.pageNum = 1; query(); }
function loadMore() { form.pageNum += 1; query(true); }
async function checkQuality() { qualityLoading.value = true; try { await quantApi.checkQuality(); message.success('质量检查完成'); await reset(); } finally { qualityLoading.value = false; } }
async function loadFinancialStatus() {
  financialRefreshing.value = true;
  try { Object.assign(financialStatus, (await quantApi.financialCoverageBackfillStatus()).data || {}); } catch (e) {} finally { financialRefreshing.value = false; }
}
async function loadIndustryStatus() {
  industryRefreshing.value = true;
  try { Object.assign(industryStatus, (await quantApi.industryHistoryBackfillStatus()).data || {}); }
  catch (e) {} finally { industryRefreshing.value = false; }
}
async function loadStatusBackfill() {
  statusBackfillRefreshing.value = true;
  try { Object.assign(statusBackfill, (await quantApi.securityStatusHistoryBackfillStatus()).data || {}); }
  catch (e) {} finally { statusBackfillRefreshing.value = false; }
}
async function startStatusBackfill(retryFailedOnly) {
  if (!statusBackfillRange.value || statusBackfillRange.value.length !== 2) { message.warning('请选择历史ST状态回填区间'); return; }
  statusBackfillLoading.value = true;
  try {
    const [startDate, endDate] = statusBackfillRange.value;
    const result = await quantApi.securityStatusHistoryBackfillStart({ startDate: startDate.format('YYYY-MM-DD'), endDate: endDate.format('YYYY-MM-DD'), retryFailedOnly });
    message.success(result?.msg || '历史ST状态回填已启动'); await loadStatusBackfill(); scheduleStatusPolling();
  } catch (e) {} finally { statusBackfillLoading.value = false; }
}
async function pauseStatusBackfill() {
  try { const result = await quantApi.securityStatusHistoryBackfillPause(); message.info(result?.msg || '暂停请求已提交'); await loadStatusBackfill(); scheduleStatusPolling(); } catch (e) {}
}
function disableIndustryDate(value) { return value && value.isAfter(dayjs().subtract(1, 'day'), 'day'); }
async function startIndustryBackfill() {
  if (!industryRange.value || industryRange.value.length !== 2) { message.warning('请选择历史行业回填日期区间'); return; }
  industryLoading.value = true;
  try {
    const [startDate, endDate] = industryRange.value;
    const result = await quantApi.industryHistoryBackfillStart({ startDate: startDate.format('YYYY-MM-DD'), endDate: endDate.format('YYYY-MM-DD'), stepMonths: industryStepMonths.value });
    message.success(result?.msg || '历史行业回填已启动'); await loadIndustryStatus(); scheduleStatusPolling();
  } catch (e) {} finally { industryLoading.value = false; }
}
async function stopIndustryBackfill() {
  try { const result = await quantApi.industryHistoryBackfillStop(); message.info(result?.msg || '停止请求已提交'); await loadIndustryStatus(); scheduleStatusPolling(); } catch (e) {}
}
async function startFinancialBackfill() {
  financialLoading.value = true;
  try { const result = await quantApi.financialCoverageBackfillStart(); message.success(result?.msg || '财务覆盖补齐已启动'); await loadFinancialStatus(); scheduleStatusPolling(); }
  finally { financialLoading.value = false; }
}
async function stopFinancialBackfill() {
  try { const result = await quantApi.financialCoverageBackfillStop(); message.info(result?.msg || '停止请求已提交'); await loadFinancialStatus(); scheduleStatusPolling(); } catch (e) {}
}
async function sync(item) { syncingId.value = item.securityId; try { const result = await quantApi.syncKline({ securityId: item.securityId, adjustType: 'forward', count: 1500 }); message.success(result?.msg || `${item.securityName}日K已更新`); await reset(); } finally { syncingId.value = undefined; } }
async function openKline(item) {
  if (!klineReady.value) {
    await loadSecurityRealtimeKline();
    klineReady.value = true;
    await nextTick();
  }
  kline.value?.open(item);
}
function selectDecision(item) { localStorage.setItem('hengce_mobile_security', JSON.stringify(item)); router.push('/decision'); }
function typeName(v) { return ({ STOCK: '股票', ETF: 'ETF', FUND: '基金', CBOND: '可转债', CONVERTIBLE_BOND: '可转债', INDEX: '指数' }[v] || v); }
function masterName(v) { return ({ AVAILABLE: '已覆盖', PARTIAL: '部分覆盖', NO_COVERAGE: '未覆盖', PENDING: '待补齐' }[v] || '待补齐'); }
function redemptionColor(v) { return ({ NORMAL: 'green', TRIGGERED: 'red', EXPIRING: 'orange', STALE: 'gold', NO_COVERAGE: 'default' }[v] || 'default'); }
function redemptionTime(value) { return value ? `更新 ${String(value).replace('T', ' ').slice(5, 16)}` : '暂无有效更新时间'; }
function coverageTypeClass(item) { const pct = Number(item?.coveragePct || 0); return pct >= 95 ? 'ok' : pct >= 70 ? 'warn' : 'bad'; }
function financialPhaseName(value) { return ({ NOT_STARTED: '未开始', RUNNING: '补齐中', TARGET_REACHED: '已达门槛', COMPLETED: '扫描完成', COMPLETED_WITH_FAILURES: '完成但有失败', STOPPED: '已停止', NO_DATA: '无可用股票' }[value] || '待执行'); }
function formatDuration(seconds) { const value = Number(seconds); if (!Number.isFinite(value) || value <= 0) return '--'; const minutes = Math.floor(value / 60); const remainder = Math.round(value % 60); return minutes ? minutes + '分' + String(remainder).padStart(2, '0') + '秒' : remainder + '秒'; }
function showTerm(key, title) { Modal.info({ title, content: termText(key), okText: '知道了' }); }
function qualityMetrics(item) {
  const metrics = [
    ['缺K', item.missingCount, 'warn'],
    ['重复', item.duplicateCount, 'bad'],
    ['价异', item.abnormalPriceCount, 'bad'],
    ['量异', item.abnormalVolumeCount, 'bad'],
    ['连续缺口', item.maxContinuousGap, 'warn'],
  ].filter(([, value]) => Number(value) > 0);
  if (!metrics.length && item.qualityStatus === 'COMPLETE') return [{ label: '无异常', value: '', className: 'ok' }];
  return metrics.length ? metrics.map(([label, value, className]) => ({ label, value, className })) : [{ label: '未检查明细', value: '', className: 'muted' }];
}
onMounted(async () => {
  await Promise.allSettled([query(), loadStatusCoverage(), loadStatusBackfill(), loadFinancialStatus(), loadIndustryStatus()]);
  scheduleStatusPolling();
});
onBeforeUnmount(() => { if (financialTimer) window.clearTimeout(financialTimer); });
</script>

<style scoped>
.coverage-strip{padding:12px 14px;border:1px solid #e6edf5;border-radius:10px;background:#f8fbff}.coverage-strip div{display:flex;align-items:baseline;gap:8px}.coverage-strip span,.coverage-strip p{color:#7a8089;font-size:11px}.coverage-strip strong{color:#172b3a;font-size:22px}.coverage-strip p{margin:4px 0 0}.coverage-type-list{display:flex!important;align-items:center!important;flex-wrap:wrap;gap:6px;margin-top:9px}.coverage-type-list span{border-radius:999px;padding:3px 8px;background:#eef2f7;color:#59636e;font-size:10px}.coverage-type-list .ok{background:#eaf8f1;color:#16794c}.coverage-type-list .warn{background:#fff7e6;color:#ad6800}.coverage-type-list .bad{background:#fff1f0;color:#cf1322}.master-row{display:flex;align-items:center;gap:8px;padding:0 14px 8px;color:#747c85;font-size:11px}.master-row strong{color:#ad6800}.master-row em{overflow:hidden;text-overflow:ellipsis;white-space:nowrap;font-style:normal}.bond-row{display:flex;flex-direction:column;gap:5px;padding:0 14px 8px;color:#8a6d1d;font-size:11px}.bond-row>div{display:flex;align-items:center;gap:6px}.bond-row :deep(.ant-tag){margin:0}.bond-row small{color:#98a2b3;font-size:10px}.quality-actions{display:flex;align-items:center;gap:10px}.quality-actions span{color:#838b94;font-size:10px}.security-list{display:flex;flex-direction:column;gap:10px}.security-list article{overflow:hidden;border:1px solid #e0e4e8;border-radius:8px;background:#fff}.security-list header{padding:12px 14px;display:flex;align-items:flex-start;justify-content:space-between;gap:8px}.security-list header>div{min-width:0;display:flex;flex-direction:column}.security-list header span{margin-top:3px;color:#8a929b;font-size:10px}.quality-grid{display:flex;flex-wrap:wrap;gap:6px;padding:0 14px 8px}.quality-grid span{border-radius:999px;padding:2px 8px;background:#f5f7fa;color:#6b7280;font-size:10px}.quality-grid .ok{background:#edf9f2;color:#14804a}.quality-grid .warn{background:#fff7e6;color:#ad6800}.quality-grid .bad{background:#fff1f0;color:#cf1322}.term-label{border-bottom:1px dashed #aeb6c2;cursor:pointer}.security-list p{margin:0;padding:8px 14px 10px;color:#747c85;font-size:11px;line-height:1.5}.security-list footer{padding:4px 7px;border-top:1px solid #edf0f2;text-align:right}
.financial-backfill{margin:0 0 10px;padding:11px 14px;border:1px solid #e6edf5;border-radius:8px;background:#fff}.financial-head{display:flex;align-items:flex-start;justify-content:space-between;gap:8px}.financial-head strong{color:#172b3a;font-size:13px}.financial-head span{color:#7d8690;font-size:10px;text-align:right;line-height:1.4}.financial-backfill :deep(.ant-progress){margin-top:8px}.financial-progress{display:flex;flex-wrap:wrap;gap:6px 14px;margin-top:7px;color:#7d8690;font-size:10px}.financial-phase{display:flex;align-items:center;gap:8px;margin-top:8px;font-size:10px}.financial-phase span{padding:2px 7px;border-radius:999px;background:#f1f3f5;color:#667085}.financial-phase .phase-running{background:#eaf3ff;color:#1677ff}.financial-phase .phase-target_reached{background:#eaf8f1;color:#16794c}.financial-phase .phase-completed_with_failures{background:#fff1f0;color:#cf1322}.financial-phase strong{color:#16794c}.financial-phase small{color:#98a2b3}.financial-actions{display:flex;justify-content:flex-end;gap:7px;margin-top:9px}
.status-history-coverage{margin:0 0 10px;padding:10px 14px;border:1px solid #edf0f2;border-radius:8px;background:#fbfcfd}.status-history-coverage>div{display:flex;align-items:baseline;justify-content:space-between;gap:8px}.status-history-coverage strong{color:#172b3a;font-size:12px}.status-history-coverage span,.status-history-coverage p,.status-history-coverage small{color:#7d8690;font-size:10px}.status-history-coverage p{margin:5px 0 2px}.status-history-coverage small{display:block;line-height:1.4}.status-history-coverage :deep(.ant-picker){max-width:100%}
.industry-backfill{margin:0 0 10px;padding:11px 14px;border:1px solid #e6edf5;border-radius:8px;background:#fff}.industry-controls{display:flex;align-items:center;flex-wrap:wrap;gap:7px;margin-top:8px;color:#7d8690;font-size:10px}.industry-controls .ant-input-number{width:68px}.industry-error{display:block;margin-top:6px;color:#cf1322;font-size:10px;line-height:1.4}
</style>


