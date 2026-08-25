<template>
  <view class="page stack">
    <view class="section-intro insight-intro">
      <view class="intro-heading">
        <text class="title">{{ meta.title }}</text>
        <view class="market-state"><view class="state-dot"></view><text>公开行情</text></view>
      </view>
      <text class="note">{{ meta.note }}</text>
    </view>

    <scroll-view scroll-x class="view-tabs">
      <text v-for="item in viewTabs" :key="item.value" class="view-tab" :class="{ active: view === item.value }" @tap="switchView(item.value)">{{ item.label }}</text>
    </scroll-view>

    <PageCard title="看盘筛选" note="选择范围后刷新最新公开市场数据">
      <view class="filter-stack">
        <view class="filter-row">
          <picker v-if="options.length" class="filter-control" :range="options" range-key="label" @change="changeScope">
            <view class="picker-field compact-field"><text class="field-label">范围</text><text>{{ currentScopeLabel }}</text></view>
          </picker>
          <picker v-if="view === 'heat' || view === 'limit'" class="filter-control" mode="date" :value="tradeDate" @change="changeDate">
            <view class="picker-field compact-field"><text class="field-label">日期</text><text>{{ tradeDate }}</text></view>
          </picker>
        </view>
        <input v-if="view === 'changes' && scope === 'stock'" v-model="changeType" class="input" placeholder="异动类型，例如大单活跃" />
        <button class="primary-button filter-button" :loading="loading" @tap="load(true)">刷新行情</button>
      </view>
    </PageCard>

    <view class="source-strip">
      <view class="source-dot"></view>
      <text>AKShare · {{ result.tradeDate || tradeDate }} · {{ result.dataNote || '公开市场数据' }}</text>
    </view>
    <view v-if="(result.warnings || []).length" class="warning-box">{{ result.warnings.join('；') }}</view>

    <PageCard v-for="section in result.sections || []" :key="section.key" :title="section.title" :note="section.key === 'market-activity' ? '全市场核心指标' : `共 ${section.total || 0} 条`" flush>
      <view v-if="section.key === 'market-activity'" class="activity-grid">
        <view v-for="(row, index) in section.rows || []" :key="index" class="activity-item" :class="activityTone(row)">
          <view class="activity-label"><view class="activity-mark"></view><text>{{ activityName(row) }}</text></view>
          <text class="activity-value">{{ activityValue(row) }}</text>
        </view>
      </view>
      <InsightList v-else :section="section" />
    </PageCard>
    <view v-if="!loading && !(result.sections || []).length" class="empty empty-panel">当前没有可用数据</view>
    <text class="disclaimer">看盘数据仅用于研究观察，不构成投资建议，需结合量化评分、风险门禁和个人持仓情况判断。</text>
  </view>
</template>

<script setup>
import { computed, ref } from 'vue';
import { onLoad } from '@dcloudio/uni-app';
import PageCard from '@/components/PageCard.vue';
import InsightList from '@/components/InsightList.vue';
import { quantApi } from '@/api';
import { requireAuth } from '@/lib/session';

const metas = {
  heat: { title: '市场热度', note: '人气、热搜和市场活跃度' },
  flow: { title: '资金流向', note: '个股、行业与概念资金动向' },
  changes: { title: '盘中异动', note: '个股与板块实时异动' },
  limit: { title: '涨停复盘', note: '涨停、强势、炸板与跌停股池' },
};
const viewTabs = [
  { label: '市场热度', value: 'heat' },
  { label: '资金流向', value: 'flow' },
  { label: '盘中异动', value: 'changes' },
  { label: '涨停复盘', value: 'limit' },
];
const scopeMap = {
  flow: [
    { label: '行业资金流', value: 'industry' },
    { label: '概念资金流', value: 'concept' },
    { label: '个股资金流', value: 'stock' },
    { label: '大单追踪', value: 'big-deal' },
    { label: '全市场资金流', value: 'market' },
  ],
  changes: [
    { label: '个股异动', value: 'stock' },
    { label: '板块异动', value: 'sector' },
  ],
  limit: [
    { label: '涨停股池', value: 'pool' },
    { label: '强势股池', value: 'strong' },
    { label: '炸板股池', value: 'broken' },
    { label: '跌停股池', value: 'limit-down' },
    { label: '昨日涨停', value: 'previous' },
  ],
};

const view = ref('heat');
const scope = ref('');
const tradeDate = ref(new Date().toISOString().slice(0, 10));
const changeType = ref('大笔流入');
const loading = ref(false);
const result = ref({ sections: [], warnings: [] });
const meta = computed(() => metas[view.value]);
const options = computed(() => scopeMap[view.value] || []);
const currentScopeLabel = computed(() => options.value.find((item) => item.value === scope.value)?.label || '全部');

function activityName(row) {
  return String(row?.item ?? row?.指标 ?? row?.名称 ?? '市场指标');
}

function activityValue(row) {
  const value = row?.value ?? row?.数值;
  if (value == null || value === '') return '--';
  if (typeof value === 'number') return value.toLocaleString('zh-CN', { maximumFractionDigits: 2 });
  return String(value);
}

function activityTone(row) {
  const label = activityName(row);
  if (/下跌|跌停|亏钱/.test(label)) return 'down';
  if (/上涨|涨停|赚钱|真实涨停/.test(label)) return 'up';
  return 'neutral';
}

function changeScope(event) {
  scope.value = options.value[Number(event.detail.value)]?.value || '';
  load();
}

function changeDate(event) {
  tradeDate.value = event.detail.value;
  load();
}

function switchView(nextView) {
  if (nextView === view.value) return;
  view.value = nextView;
  scope.value = (scopeMap[nextView] || [])[0]?.value || '';
  result.value = { sections: [], warnings: [] };
  uni.setNavigationBarTitle({ title: meta.value.title });
  load();
}

async function load(forceRefresh = false) {
  loading.value = true;
  try {
    result.value = (await quantApi.marketInsight(view.value, {
      scope: scope.value,
      tradeDate: tradeDate.value,
      changeType: changeType.value,
      limit: 100,
      forceRefresh,
    })).data || { sections: [], warnings: [] };
  } finally {
    loading.value = false;
  }
}

onLoad((query) => {
  if (!requireAuth()) return;
  view.value = metas[query.view] ? query.view : 'heat';
  scope.value = options.value[0]?.value || '';
  uni.setNavigationBarTitle({ title: meta.value.title });
  load();
});
</script>

<style scoped>
.insight-intro { position: relative; overflow: hidden; }
.intro-heading { display: flex; align-items: center; justify-content: space-between; gap: 20rpx; }
.market-state { flex: none; display: flex; align-items: center; gap: 8rpx; padding: 8rpx 14rpx; border: 1rpx solid rgba(255,255,255,.22); border-radius: 18rpx; color: #dfe6ea; font-size: 20rpx; }
.state-dot { width: 10rpx; height: 10rpx; border-radius: 50%; background: #39b979; box-shadow: 0 0 0 5rpx rgba(57,185,121,.16); }
.view-tabs { box-sizing: border-box; width: 100%; padding: 2rpx 0; white-space: nowrap; }
.view-tab { display: inline-flex; box-sizing: border-box; min-width: 154rpx; height: 62rpx; margin-right: 12rpx; align-items: center; justify-content: center; border: 1rpx solid #dfe3e7; border-radius: 31rpx; background: #fff; color: #59636d; font-size: 23rpx; }
.view-tab.active { border-color: #bd2937; background: #fff1f2; color: #b42330; font-weight: 700; }
.view-tab:last-child { margin-right: 0; }
.filter-stack { display: flex; flex-direction: column; gap: 14rpx; }
.filter-row { display: flex; gap: 12rpx; }
.filter-control { flex: 1; min-width: 0; }
.compact-field { box-sizing: border-box; min-height: 76rpx; padding: 10rpx 18rpx; display: flex; flex-direction: column; justify-content: center; gap: 2rpx; line-height: 1.3; }
.field-label { color: #929aa2; font-size: 19rpx; }
.filter-button { width: 100%; margin: 2rpx 0 0; }
.activity-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 1rpx; background: #edf0f2; }
.activity-item { box-sizing: border-box; min-height: 128rpx; padding: 22rpx 20rpx; background: #fff; display: flex; flex-direction: column; justify-content: space-between; gap: 12rpx; text-align: left; }
.activity-label { min-width: 0; display: flex; align-items: center; gap: 10rpx; color: #66717b; font-size: 22rpx; }
.activity-mark { flex: none; width: 7rpx; height: 24rpx; border-radius: 4rpx; background: #9aa3ab; }
.activity-value { color: #20272e; font-size: 34rpx; font-weight: 700; line-height: 1.15; }
.activity-item.up .activity-mark { background: #c82b3a; }
.activity-item.up .activity-value { color: #c22635; }
.activity-item.down .activity-mark { background: #16865b; }
.activity-item.down .activity-value { color: #147a54; }
.source-strip, .warning-box { padding: 18rpx 20rpx; border-radius: 12rpx; font-size: 22rpx; line-height: 1.5; text-align: left; }
.source-strip { border: 1rpx solid #b9d9e9; background: #eef8fd; color: #356f8c; display: flex; align-items: flex-start; gap: 12rpx; }
.source-dot { flex: none; width: 12rpx; height: 12rpx; margin-top: 10rpx; border-radius: 6rpx; background: #2d8bad; }
.warning-box { border: 1rpx solid #ecd095; background: #fff8e9; color: #8c5d13; }
.empty-panel { border: 1rpx dashed #d8dde2; border-radius: 16rpx; background: #fff; }
</style>
