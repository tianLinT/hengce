<template>
  <view class="page stack">
    <view class="section-intro insight-intro">
      <text class="title">{{ meta.title }}</text>
      <text class="note">{{ meta.note }}</text>
    </view>

    <scroll-view scroll-x class="view-tabs">
      <text v-for="item in viewTabs" :key="item.value" class="chip" :class="{ active: view === item.value }" @tap="switchView(item.value)">{{ item.label }}</text>
    </scroll-view>

    <PageCard title="看盘筛选" note="选择范围后刷新最新公开市场数据">
      <view class="filter-stack">
        <picker v-if="options.length" :range="options" range-key="label" @change="changeScope">
          <view class="picker-field">{{ currentScopeLabel }}</view>
        </picker>
        <picker v-if="view === 'heat' || view === 'limit'" mode="date" :value="tradeDate" @change="changeDate">
          <view class="picker-field">{{ tradeDate }}</view>
        </picker>
        <input v-if="view === 'changes' && scope === 'stock'" v-model="changeType" class="input" placeholder="异动类型，例如大笔买入" />
        <button class="primary-button filter-button" :loading="loading" @tap="load(true)">刷新数据</button>
      </view>
    </PageCard>

    <view class="source-strip">
      <view class="source-dot"></view>
      <text>AKShare · {{ result.tradeDate || tradeDate }} · {{ result.dataNote || '公开市场数据' }}</text>
    </view>
    <view v-if="(result.warnings || []).length" class="warning-box">{{ result.warnings.join('；') }}</view>

    <PageCard v-for="section in result.sections || []" :key="section.key" :title="section.title" :note="`共 ${section.total || 0} 条`" flush>
      <InsightList :section="section" />
    </PageCard>
    <view v-if="!loading && !(result.sections || []).length" class="empty empty-panel">当前没有可用数据</view>
    <text class="disclaimer">看盘数据不等于买入信号，需结合量化评分、风险门禁和持仓情况判断。</text>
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
const changeType = ref('大笔买入');
const loading = ref(false);
const result = ref({ sections: [], warnings: [] });
const meta = computed(() => metas[view.value]);
const options = computed(() => scopeMap[view.value] || []);
const currentScopeLabel = computed(() => options.value.find((item) => item.value === scope.value)?.label || '全部');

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
.view-tabs { box-sizing: border-box; width: 100%; padding: 2rpx 0; white-space: nowrap; }
.view-tabs .chip:last-child { margin-right: 0; }
.filter-stack { display: flex; flex-direction: column; gap: 14rpx; }
.filter-button { width: 100%; margin: 2rpx 0 0; }
.source-strip, .warning-box { padding: 18rpx 20rpx; border-radius: 12rpx; font-size: 22rpx; line-height: 1.5; text-align: left; }
.source-strip { border: 1rpx solid #b9d9e9; background: #eef8fd; color: #356f8c; display: flex; align-items: flex-start; gap: 12rpx; }
.source-dot { flex: none; width: 12rpx; height: 12rpx; margin-top: 10rpx; border-radius: 6rpx; background: #2d8bad; }
.warning-box { border: 1rpx solid #ecd095; background: #fff8e9; color: #8c5d13; }
.empty-panel { border: 1rpx dashed #d8dde2; border-radius: 16rpx; background: #fff; }
</style>
