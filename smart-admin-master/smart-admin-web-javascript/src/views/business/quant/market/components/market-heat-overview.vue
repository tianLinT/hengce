<template>
  <section class="heat-overview">
    <header class="heat-heading">
      <div>
        <span>市场宽度</span>
        <h2>全市场涨跌分布</h2>
        <p>{{ statTime }} · 共 {{ activeStockCount.toLocaleString('zh-CN') }} 只交易标的</p>
      </div>
      <a-tag :color="moodColor">{{ marketMood }}</a-tag>
    </header>

    <div class="heat-metric-grid">
      <div v-for="metric in metrics" :key="metric.label" class="heat-metric" :class="`is-${metric.tone}`">
        <span>{{ metric.label }}</span>
        <strong>{{ metric.value }}</strong>
        <small>{{ metric.note }}</small>
      </div>
    </div>

    <div class="breadth-panel">
      <div class="breadth-title">
        <strong>涨跌家数占比</strong>
        <span>上涨 {{ upShare }}% · 平盘 {{ flatShare }}% · 下跌 {{ downShare }}%</span>
      </div>
      <div class="breadth-bar" aria-label="市场涨跌家数占比">
        <span class="breadth-up" :style="{ width: `${upShare}%` }" />
        <span class="breadth-flat" :style="{ width: `${flatShare}%` }" />
        <span class="breadth-down" :style="{ width: `${downShare}%` }" />
      </div>
      <div class="breadth-insights">
        <div><span>上涨/下跌比</span><strong>{{ advanceDeclineRatio }}</strong><small>{{ advanceDeclineNote }}</small></div>
        <div><span>涨跌停差</span><strong :class="limitBalance >= 0 ? 'price-up' : 'price-down'">{{ signed(limitBalance) }}</strong><small>涨停数减去跌停数</small></div>
        <div><span>市场活跃度</span><strong>{{ activityRate }}</strong><small>{{ activityNote }}</small></div>
      </div>
    </div>
  </section>
</template>

<script setup>
import { computed } from 'vue';

const props = defineProps({
  section: { type: Object, required: true },
  dataTime: { type: String, default: '' },
});

const values = computed(() => Object.fromEntries((props.section.rows || []).map((row) => [String(row.item || '').toLowerCase(), row.value])));
const numberValue = (name) => Number(values.value[String(name).toLowerCase()] || 0);
const upCount = computed(() => numberValue('上涨'));
const downCount = computed(() => numberValue('下跌'));
const flatCount = computed(() => numberValue('平盘'));
const limitUpCount = computed(() => numberValue('涨停'));
const limitDownCount = computed(() => numberValue('跌停'));
const haltedCount = computed(() => numberValue('停牌'));
const activeStockCount = computed(() => upCount.value + downCount.value + flatCount.value);
const percent = (value) => activeStockCount.value ? (value / activeStockCount.value * 100).toFixed(1) : '0.0';
const upShare = computed(() => percent(upCount.value));
const downShare = computed(() => percent(downCount.value));
const flatShare = computed(() => percent(flatCount.value));
const activityRate = computed(() => String(values.value['活跃度'] || '--'));
const activityNumber = computed(() => Number.parseFloat(activityRate.value) || 0);
const limitBalance = computed(() => limitUpCount.value - limitDownCount.value);
const advanceDeclineRatio = computed(() => downCount.value ? (upCount.value / downCount.value).toFixed(2) : '--');
const marketMood = computed(() => Number(upShare.value) >= 55 ? '偏强' : Number(upShare.value) >= 45 ? '均衡' : Number(upShare.value) >= 35 ? '偏弱' : '弱势');
const moodColor = computed(() => marketMood.value === '偏强' ? 'red' : marketMood.value === '均衡' ? 'blue' : 'green');
const advanceDeclineNote = computed(() => upCount.value >= downCount.value ? '上涨家数占优' : '下跌家数占优');
const activityNote = computed(() => activityNumber.value >= 60 ? '交投与赚钱效应较高' : activityNumber.value >= 40 ? '市场活跃度一般' : '交投与赚钱效应偏低');
const statTime = computed(() => values.value['统计日期'] || props.dataTime?.replace('T', ' ') || '--');
const metrics = computed(() => [
  { label: '上涨家数', value: upCount.value.toLocaleString('zh-CN'), note: `占比 ${upShare.value}%`, tone: 'up' },
  { label: '下跌家数', value: downCount.value.toLocaleString('zh-CN'), note: `占比 ${downShare.value}%`, tone: 'down' },
  { label: '涨停家数', value: limitUpCount.value.toLocaleString('zh-CN'), note: `真实涨停 ${numberValue('真实涨停')}`, tone: 'up' },
  { label: '跌停家数', value: limitDownCount.value.toLocaleString('zh-CN'), note: `真实跌停 ${numberValue('真实跌停')}`, tone: 'down' },
  { label: '平盘家数', value: flatCount.value.toLocaleString('zh-CN'), note: `占比 ${flatShare.value}%`, tone: 'flat' },
  { label: '停牌家数', value: haltedCount.value.toLocaleString('zh-CN'), note: '不计入涨跌占比', tone: 'flat' },
]);

function signed(value) { return value > 0 ? `+${value}` : String(value); }
</script>

<style scoped lang="less">
.heat-overview { margin-bottom: 14px; padding: 18px 20px; border: 1px solid #e0e3e7; background: #fff; }
.heat-heading { display: flex; align-items: center; justify-content: space-between; gap: 16px; }
.heat-heading span { color: #8a929b; font-size: 12px; }
.heat-heading h2 { margin: 3px 0 4px; font-size: 19px; letter-spacing: 0; }
.heat-heading p { margin: 0; color: #7d858e; font-size: 12px; }
.heat-metric-grid { margin-top: 18px; display: grid; grid-template-columns: repeat(6, minmax(0, 1fr)); border: 1px solid #e5e7ea; }
.heat-metric { min-width: 0; padding: 15px 16px; border-right: 1px solid #e5e7ea; display: flex; flex-direction: column; }
.heat-metric:last-child { border-right: 0; }
.heat-metric span { color: #6f7780; font-size: 12px; }
.heat-metric strong { margin: 6px 0 3px; font-size: 24px; line-height: 1; }
.heat-metric small { color: #9299a1; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.heat-metric.is-up strong, .price-up { color: #c51f32; }
.heat-metric.is-down strong, .price-down { color: #16845b; }
.heat-metric.is-flat strong { color: #4d5966; }
.breadth-panel { margin-top: 18px; padding-top: 16px; border-top: 1px solid #eceef0; }
.breadth-title { display: flex; justify-content: space-between; gap: 16px; font-size: 12px; }
.breadth-title span { color: #7d858e; }
.breadth-bar { height: 12px; margin-top: 9px; display: flex; overflow: hidden; border-radius: 3px; background: #eceff2; }
.breadth-bar span { display: block; min-width: 2px; }
.breadth-up { background: #c93445; }.breadth-flat { background: #aab1b8; }.breadth-down { background: #26906a; }
.breadth-insights { margin-top: 16px; display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); }
.breadth-insights > div { padding: 2px 18px; border-right: 1px solid #eceef0; display: grid; grid-template-columns: 1fr auto; align-items: baseline; gap: 4px 12px; }
.breadth-insights > div:first-child { padding-left: 0; }.breadth-insights > div:last-child { padding-right: 0; border-right: 0; }
.breadth-insights span { color: #6f7780; }.breadth-insights strong { font-size: 20px; }.breadth-insights small { grid-column: 1 / -1; color: #9299a1; }
@media (max-width: 1180px) {
  .heat-metric-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); }
  .heat-metric:nth-child(3) { border-right: 0; }.heat-metric:nth-child(-n+3) { border-bottom: 1px solid #e5e7ea; }
}
</style>
