<template>
  <view class="page stack">
    <view class="toolbar">
      <input v-model="form.searchWord" class="input" placeholder="代码或名称" confirm-type="search" @confirm="reset" />
      <picker :range="types" range-key="label" @change="changeType"><view class="type-field">{{ typeLabel }}</view></picker>
    </view>
    <view v-if="coverage.totalCount" class="coverage-strip">
      <view><text>主数据覆盖</text><text class="coverage-pct">{{ coverage.coveragePct || 0 }}%</text></view>
      <text class="coverage-desc">总 {{ coverage.totalCount }} · 已覆盖 {{ coverage.availableCount }} · 部分 {{ coverage.partialCount }} · 待补齐 {{ coverage.pendingCount }}</text>
    </view>    <view class="button-row">
      <button class="secondary-button" :loading="qualityLoading" @tap="checkQuality">检查数据质量</button>
      <button class="primary-button" @tap="reset">查询标的</button>
    </view>
    <text class="disclaimer">盘中正式日K检查到上一交易日</text>
    <view v-if="rows.length" class="stack">
      <view v-for="item in rows" :key="item.securityId" class="card">
        <view class="row">
          <view class="row-main">
            <text class="name">{{ item.securityName }}</text>
            <text class="muted">{{ item.symbol }} · {{ typeName(item.securityType) }} · {{ item.market }}</text>
          </view>
          <text class="status" :class="qualityClass(item.qualityStatus)">{{ qualityName(item.qualityStatus) }}</text>
        </view>
        <view class="metric-grid">
          <view class="metric"><text class="metric-label term-label" @tap.stop="showTerm('actualExpectedKline', '实际 / 应有K线')">实际 / 应有K线</text><text class="metric-value">{{ item.actualKlineCount??item.actualCount??'--' }} / {{ item.expectedKlineCount??item.expectedCount??'--' }}</text></view>
          <view class="metric"><text class="metric-label term-label" @tap.stop="showTerm('latestExpectedDate', '最后 / 应有最新日')">最后 / 应有最新日</text><text class="metric-value">{{ item.latestKlineDate||item.latestTradeDate||item.latestDate||'--' }} / {{ item.expectedLatestKlineDate||'--' }}</text></view>
        </view>
        <view class="master-row"><text class="term-label" @tap.stop="showTerm('masterDataStatus', '主数据')">主数据</text><text class="master-status">{{ masterName(item.masterDataStatus) }}</text><text class="master-msg">{{ item.masterDataMessage||'基础主数据覆盖状态' }}</text></view>
        <view v-if="item.securityType === 'CONVERTIBLE_BOND'" class="bond-row">正股 {{ item.underlyingName||'-' }} {{ item.underlyingCode||'' }} · 转股价 {{ item.conversionPrice||'-' }} · 到期 {{ item.maturityDate||'-' }}</view>
        <view class="quality-grid">
          <text v-for="metric in qualityMetrics(item)" :key="metric.label" :class="metric.className">{{ metric.label }} {{ metric.value }}</text>
        </view>
        <text class="problem">{{ item.qualityProblemReason||item.problemReason||'尚未检查数据质量' }}</text>
        <view class="actions">
          <text @tap="sync(item)">{{ syncingId===item.securityId?'同步中':'同步日K' }}</text>
          <text @tap="kline?.open(item)">分时K线</text>
          <text @tap="decision(item)">个股分析</text>
        </view>
      </view>
    </view>
    <StateBlock v-else-if="!loading && errorMessage" type="error" title="标的列表加载失败" :description="errorMessage" action-text="重新查询" @action="reset" /><StateBlock v-else-if="!loading" type="empty" title="没有匹配的标的" description="可以换一个代码、名称或标的类型再查。" />
    <button v-if="rows.length<total" class="secondary-button" :loading="loadingMore" @tap="loadMore">加载更多（{{ rows.length }}/{{ total }}）</button>
  </view>
  <KlinePanel ref="kline" />
</template>
<script setup>
import { computed, nextTick, reactive, ref } from 'vue';
import { onLoad, onShow } from '@dcloudio/uni-app';
import KlinePanel from '@/components/KlinePanel.vue';
import StateBlock from '@/components/StateBlock.vue';
import { quantApi } from '@/api';
import { requireAuth, SELECTED_SECURITY_KEY } from '@/lib/session';import { safeRun } from '@/lib/runtime-guard';import { go } from '@/lib/navigation';
import { qualityName,qualityClassName } from '@/utils/format';
import { termText } from '@/utils/term-glossary';

const types = [{ label: '全部', value: '' }, { label: 'A股', value: 'STOCK' }, { label: 'ETF', value: 'ETF' }, { label: '可转债', value: 'CONVERTIBLE_BOND' }, { label: '基金', value: 'FUND' }];
const form = reactive({ searchWord: '', securityType: '', pageNum: 1, pageSize: 20 });
const coverage = reactive({ totalCount: 0, availableCount: 0, partialCount: 0, pendingCount: 0, coveragePct: 0 });
const rows = ref([]), total = ref(0), loading = ref(false), loadingMore = ref(false), qualityLoading = ref(false), syncingId = ref(), kline = ref(), errorMessage = ref('');
const typeLabel = computed(() => types.find(i => i.value === form.securityType)?.label || '全部');
function changeType(e) { form.securityType = types[Number(e.detail.value)]?.value || ''; reset(); }
async function loadCoverage() { try { Object.assign(coverage, (await quantApi.securityCoverage()).data || {}); } catch (e) {} }async function query(append = false) { await safeRun(async()=>{ append ? loadingMore.value = true : loading.value = true; try { errorMessage.value = ''; const d = (await quantApi.securities(form)).data || {}; rows.value = append ? [...rows.value, ...(d.list || [])] : d.list || []; total.value = d.total || rows.value.length; await loadCoverage(); } catch (error) { errorMessage.value = error?.msg || error?.message || '网络或数据源暂时不可用，请稍后重试。'; } finally { loading.value = false; loadingMore.value = false; } },'标的列表加载失败'); }
function reset() { form.pageNum = 1; query(); }
function loadMore() { form.pageNum += 1; query(true); }
async function checkQuality() { await safeRun(async()=>{ qualityLoading.value = true; try { await quantApi.checkQuality(); uni.showToast({ title: '质量检查完成', icon: 'success' }); await reset(); } finally { qualityLoading.value = false; } },'质量检查失败'); }
async function sync(item) { await safeRun(async()=>{ if (syncingId.value) return; syncingId.value = item.securityId; try { await quantApi.syncKline({ securityId: item.securityId, adjustType: 'forward', limit: 1500 }); uni.showToast({ title: '日K已更新', icon: 'success' }); await reset(); } finally { syncingId.value = undefined; } },'同步日K失败'); }
function decision(item) { uni.setStorageSync(SELECTED_SECURITY_KEY, item); go('/pages/decision/index'); }
function typeName(v) { return ({ STOCK: '股票', ETF: 'ETF', FUND: '基金', CBOND: '可转债', CONVERTIBLE_BOND: '可转债' }[v] || v); }
function masterName(v) { return ({ AVAILABLE: '已覆盖', PARTIAL: '部分覆盖', NO_COVERAGE: '未覆盖', PENDING: '待补齐' }[v] || '待补齐'); }
function qualityClass(v) { return qualityClassName(v); }
function showTerm(key, title) { uni.showModal({ title, content: termText(key), showCancel: false, confirmText: '知道了' }); }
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
onLoad(() => { if (requireAuth()) safeRun(()=>query(),'标的中心加载失败'); });
onShow(() => safeRun(async () => { if (!requireAuth()) return; await nextTick(); kline.value?.restoreLast?.(); },'标的中心恢复失败'));
</script>
<style scoped>
.coverage-strip{padding:22rpx;border:1rpx solid #e6edf5;border-radius:16rpx;background:#f8fbff}.coverage-strip view{display:flex;align-items:baseline;gap:12rpx}.coverage-strip text{color:#7a8089;font-size:22rpx}.coverage-strip .coverage-pct{color:#172b3a;font-size:40rpx;font-weight:700}.coverage-desc{display:block;margin-top:6rpx}.master-row{display:flex;align-items:center;gap:12rpx;padding:0 22rpx 12rpx;color:#747c85;font-size:21rpx}.master-status{color:#ad6800;font-weight:600}.master-msg{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.bond-row{padding:0 22rpx 12rpx;color:#8a6d1d;font-size:21rpx}.type-field{width:150rpx;height:76rpx;border:1rpx solid #d9dde2;border-radius:8rpx;background:#fff;line-height:76rpx;text-align:center}.quality-grid{display:flex;flex-wrap:wrap;gap:10rpx;padding:0 22rpx 12rpx}.quality-grid text{border-radius:999rpx;padding:5rpx 14rpx;background:#f5f7fa;color:#6b7280;font-size:20rpx}.quality-grid .ok{background:#edf9f2;color:#14804a}.quality-grid .warn{background:#fff7e6;color:#ad6800}.quality-grid .bad{background:#fff1f0;color:#cf1322}.problem{padding:12rpx 22rpx 18rpx;color:#747c85;font-size:21rpx;line-height:1.5;display:block}.term-label{border-bottom:1rpx dashed #aeb6c2}.actions{padding:15rpx;border-top:1rpx solid #edf0f2;text-align:right}.actions text{padding:14rpx;color:#b42330;font-size:23rpx}
</style>