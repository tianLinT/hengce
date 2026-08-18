<template>
  <view class="page stack">
    <view class="toolbar">
      <input v-model="form.searchWord" class="input" placeholder="代码或名称" confirm-type="search" @confirm="reset" />
      <picker :range="types" range-key="label" @change="changeType"><view class="type-field">{{ typeLabel }}</view></picker>
    </view>
    <view class="button-row">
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
          <view class="metric"><text class="metric-label">实际 / 应有K线</text><text class="metric-value">{{ item.actualKlineCount??item.actualCount??'--' }} / {{ item.expectedKlineCount??item.expectedCount??'--' }}</text></view>
          <view class="metric"><text class="metric-label">最后 / 应有最新日</text><text class="metric-value">{{ item.latestKlineDate||item.latestTradeDate||item.latestDate||'--' }} / {{ item.expectedLatestKlineDate||'--' }}</text></view>
        </view>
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
    <view v-else-if="!loading" class="empty">没有匹配的标的</view>
    <button v-if="rows.length<total" class="secondary-button" :loading="loadingMore" @tap="loadMore">加载更多（{{ rows.length }}/{{ total }}）</button>
  </view>
  <KlinePanel ref="kline" />
</template>
<script setup>
import { computed, reactive, ref } from 'vue';
import { onLoad } from '@dcloudio/uni-app';
import KlinePanel from '@/components/KlinePanel.vue';
import { quantApi } from '@/api';
import { requireAuth, SELECTED_SECURITY_KEY } from '@/lib/session';
import { qualityName } from '@/utils/format';

const types = [{ label: '全部', value: '' }, { label: 'A股', value: 'STOCK' }, { label: 'ETF', value: 'ETF' }, { label: '基金', value: 'FUND' }];
const form = reactive({ searchWord: '', securityType: '', pageNum: 1, pageSize: 20 });
const rows = ref([]), total = ref(0), loading = ref(false), loadingMore = ref(false), qualityLoading = ref(false), syncingId = ref(), kline = ref();
const typeLabel = computed(() => types.find(i => i.value === form.securityType)?.label || '全部');
function changeType(e) { form.securityType = types[Number(e.detail.value)]?.value || ''; reset(); }
async function query(append = false) { append ? loadingMore.value = true : loading.value = true; try { const d = (await quantApi.securities(form)).data || {}; rows.value = append ? [...rows.value, ...(d.list || [])] : d.list || []; total.value = d.total || rows.value.length; } finally { loading.value = false; loadingMore.value = false; } }
function reset() { form.pageNum = 1; query(); }
function loadMore() { form.pageNum += 1; query(true); }
async function checkQuality() { qualityLoading.value = true; try { await quantApi.checkQuality(); uni.showToast({ title: '质量检查完成', icon: 'success' }); await reset(); } finally { qualityLoading.value = false; } }
async function sync(item) { if (syncingId.value) return; syncingId.value = item.securityId; try { await quantApi.syncKline({ securityId: item.securityId, adjustType: 'forward', limit: 1500 }); uni.showToast({ title: '日K已更新', icon: 'success' }); await reset(); } finally { syncingId.value = undefined; } }
function decision(item) { uni.setStorageSync(SELECTED_SECURITY_KEY, item); uni.switchTab({ url: '/pages/decision/index' }); }
function typeName(v) { return ({ STOCK: '股票', ETF: 'ETF', FUND: '基金', CBOND: '可转债' }[v] || v); }
function qualityClass(v) { return v === 'COMPLETE' ? 'green' : v === 'SYNC_FAILED' || v === 'PRICE_ANOMALY' || v === 'VOLUME_ANOMALY' || v === 'DUPLICATE_KLINE' || v === 'ADJUST_ANOMALY' ? 'red' : 'orange'; }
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
onLoad(() => { if (requireAuth()) query(); });
</script>
<style scoped>
.type-field{width:150rpx;height:76rpx;border:1rpx solid #d9dde2;border-radius:8rpx;background:#fff;line-height:76rpx;text-align:center}.quality-grid{display:flex;flex-wrap:wrap;gap:10rpx;padding:0 22rpx 12rpx}.quality-grid text{border-radius:999rpx;padding:5rpx 14rpx;background:#f5f7fa;color:#6b7280;font-size:20rpx}.quality-grid .ok{background:#edf9f2;color:#14804a}.quality-grid .warn{background:#fff7e6;color:#ad6800}.quality-grid .bad{background:#fff1f0;color:#cf1322}.problem{padding:12rpx 22rpx 18rpx;color:#747c85;font-size:21rpx;line-height:1.5;display:block}.actions{padding:15rpx;border-top:1rpx solid #edf0f2;text-align:right}.actions text{padding:14rpx;color:#b42330;font-size:23rpx}
</style>