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
            <a-button type="link" size="small" @click="kline.open(item)">分时K线</a-button>
            <a-button type="link" size="small" @click="selectDecision(item)">个股分析</a-button>
          </footer>
        </article>
      </div>
      <StateBlock v-else-if="errorMessage" type="error" title="标的列表加载失败" :description="errorMessage" action-text="重新查询" @action="reset" />
      <StateBlock v-else type="empty" title="没有匹配的标的" description="可以换一个代码、名称或标的类型再查。" />
    </a-spin>
    <a-button v-if="rows.length < total" block :loading="loadingMore" @click="loadMore">加载更多（{{ rows.length }}/{{ total }}）</a-button>
    <SecurityRealtimeKline ref="kline" />
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue';
import { useRouter } from 'vue-router';
import { Modal, message } from 'ant-design-vue';
import { SafetyCertificateOutlined } from '@ant-design/icons-vue';
import PageSection from '@/components/PageSection.vue';
import SecurityRealtimeKline from '@/components/SecurityRealtimeKline.vue';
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
const syncingId = ref();
const kline = ref();
const form = reactive({ searchWord: '', securityType: undefined, pageNum: 1, pageSize: 20 });
const coverage = reactive({ totalCount: 0, availableCount: 0, partialCount: 0, pendingCount: 0, noCoverageCount: 0, coveragePct: 0, typeCoverages: [] });
const typeOptions = [{ label: 'A股', value: 'STOCK' }, { label: 'ETF', value: 'ETF' }, { label: '可转债', value: 'CONVERTIBLE_BOND' }, { label: '指数', value: 'INDEX' }, { label: '基金', value: 'FUND' }];
const coverageTypes = computed(() => (coverage.typeCoverages || []).filter((item) => Number(item.totalCount || 0) > 0));

async function loadCoverage() { try { Object.assign(coverage, (await quantApi.securityCoverage()).data || {}); } catch (e) {} }async function query(append = false) {
  append ? loadingMore.value = true : loading.value = true;
  try {
    errorMessage.value = '';
    const r = await quantApi.securities(form), d = r.data || {};
    rows.value = append ? [...rows.value, ...(d.list || [])] : d.list || [];
    total.value = d.total || rows.value.length; await loadCoverage();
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
async function sync(item) { syncingId.value = item.securityId; try { const result = await quantApi.syncKline({ securityId: item.securityId, adjustType: 'forward', count: 1500 }); message.success(result?.msg || `${item.securityName}日K已更新`); await reset(); } finally { syncingId.value = undefined; } }
function selectDecision(item) { localStorage.setItem('hengce_mobile_security', JSON.stringify(item)); router.push('/decision'); }
function typeName(v) { return ({ STOCK: '股票', ETF: 'ETF', FUND: '基金', CBOND: '可转债', CONVERTIBLE_BOND: '可转债', INDEX: '指数' }[v] || v); }
function masterName(v) { return ({ AVAILABLE: '已覆盖', PARTIAL: '部分覆盖', NO_COVERAGE: '未覆盖', PENDING: '待补齐' }[v] || '待补齐'); }
function redemptionColor(v) { return ({ NORMAL: 'green', TRIGGERED: 'red', EXPIRING: 'orange', STALE: 'gold', NO_COVERAGE: 'default' }[v] || 'default'); }
function redemptionTime(value) { return value ? `更新 ${String(value).replace('T', ' ').slice(5, 16)}` : '暂无有效更新时间'; }
function coverageTypeClass(item) { const pct = Number(item?.coveragePct || 0); return pct >= 95 ? 'ok' : pct >= 70 ? 'warn' : 'bad'; }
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
onMounted(query);
</script>

<style scoped>
.coverage-strip{padding:12px 14px;border:1px solid #e6edf5;border-radius:10px;background:#f8fbff}.coverage-strip div{display:flex;align-items:baseline;gap:8px}.coverage-strip span,.coverage-strip p{color:#7a8089;font-size:11px}.coverage-strip strong{color:#172b3a;font-size:22px}.coverage-strip p{margin:4px 0 0}.coverage-type-list{display:flex!important;align-items:center!important;flex-wrap:wrap;gap:6px;margin-top:9px}.coverage-type-list span{border-radius:999px;padding:3px 8px;background:#eef2f7;color:#59636e;font-size:10px}.coverage-type-list .ok{background:#eaf8f1;color:#16794c}.coverage-type-list .warn{background:#fff7e6;color:#ad6800}.coverage-type-list .bad{background:#fff1f0;color:#cf1322}.master-row{display:flex;align-items:center;gap:8px;padding:0 14px 8px;color:#747c85;font-size:11px}.master-row strong{color:#ad6800}.master-row em{overflow:hidden;text-overflow:ellipsis;white-space:nowrap;font-style:normal}.bond-row{display:flex;flex-direction:column;gap:5px;padding:0 14px 8px;color:#8a6d1d;font-size:11px}.bond-row>div{display:flex;align-items:center;gap:6px}.bond-row :deep(.ant-tag){margin:0}.bond-row small{color:#98a2b3;font-size:10px}.quality-actions{display:flex;align-items:center;gap:10px}.quality-actions span{color:#838b94;font-size:10px}.security-list{display:flex;flex-direction:column;gap:10px}.security-list article{overflow:hidden;border:1px solid #e0e4e8;border-radius:8px;background:#fff}.security-list header{padding:12px 14px;display:flex;align-items:flex-start;justify-content:space-between;gap:8px}.security-list header>div{min-width:0;display:flex;flex-direction:column}.security-list header span{margin-top:3px;color:#8a929b;font-size:10px}.quality-grid{display:flex;flex-wrap:wrap;gap:6px;padding:0 14px 8px}.quality-grid span{border-radius:999px;padding:2px 8px;background:#f5f7fa;color:#6b7280;font-size:10px}.quality-grid .ok{background:#edf9f2;color:#14804a}.quality-grid .warn{background:#fff7e6;color:#ad6800}.quality-grid .bad{background:#fff1f0;color:#cf1322}.term-label{border-bottom:1px dashed #aeb6c2;cursor:pointer}.security-list p{margin:0;padding:8px 14px 10px;color:#747c85;font-size:11px;line-height:1.5}.security-list footer{padding:4px 7px;border-top:1px solid #edf0f2;text-align:right}
</style>


