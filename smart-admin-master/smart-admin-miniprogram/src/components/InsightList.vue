<template>
  <view v-if="rows.length" class="insight-list">
    <view v-for="(row, index) in rows" :key="index" class="row insight-row" @tap="open(row)">
      <text class="row-index" :class="{ top: index < 3 }">{{ index + 1 }}</text>
      <view class="row-main insight-main">
        <text class="name">{{ headline(row) }}</text>
        <view v-for="column in previewColumns(row)" :key="column" class="preview-line">
          <text class="preview-label">{{ columnLabel(column) }}</text>
          <text class="preview-value" :class="valueClass(column, row[column])">{{ display(row[column], column) }}</text>
        </view>
      </view>
      <text class="row-arrow">›</text>
    </view>
  </view>
  <view v-else class="empty">暂无记录</view>

  <view v-if="selected" class="overlay" @tap.self="selected = null">
    <scroll-view scroll-y class="sheet detail-sheet">
      <view class="sheet-head">
        <text>{{ section.title }}</text>
        <text class="close-action" @tap="selected = null">关闭</text>
      </view>
      <view class="card detail-card">
        <view v-for="column in visibleColumns" :key="column" class="detail-row">
          <text class="detail-label">{{ columnLabel(column) }}</text>
          <text class="detail-value" :class="valueClass(column, selected[column])" @tap="copyLink(column, selected[column])">{{ display(selected[column], column) }}</text>
        </view>
      </view>
    </scroll-view>
  </view>
</template>

<script setup>
import { computed, ref } from 'vue';

const props = defineProps({ section: { type: Object, required: true } });
const selected = ref(null);
const rows = computed(() => props.section.rows || []);
const visibleColumns = computed(() => (props.section.columns || []).filter((column) => !hiddenColumn(column)));
const candidates = ['名称', '股票简称', '板块名称', '行业', '报告名称', '新闻标题', '标题', '指标', 'item', '代码', '股票代码'];

function hiddenColumn(column) {
  return column === '相关信息' || String(column).startsWith('_');
}

function columnLabel(column) {
  if (column === 'item') return '指标';
  if (column === 'value') return '数值';
  return column;
}

function headline(row) {
  const key = candidates.find((item) => row[item] != null && row[item] !== '');
  return key ? String(row[key]) : '查看数据详情';
}

function previewColumns(row) {
  const headlineKey = candidates.find((item) => row[item] != null && row[item] !== '');
  return (props.section.columns || [])
    .filter((item) => item !== headlineKey && !hiddenColumn(item) && !/链接|PDF/.test(item) && row[item] != null && row[item] !== '')
    .slice(0, 3);
}

function display(value, column) {
  if (value == null || value === '') return '--';
  if (typeof value === 'number') {
    const text = value.toLocaleString('zh-CN', { maximumFractionDigits: 4 });
    return /涨跌幅|涨幅|换手率/.test(column) ? `${text}%` : text;
  }
  return String(value);
}

function numeric(value) {
  const number = Number(String(value || '').replace(/[%亿万,]/g, ''));
  return Number.isFinite(number) ? number : null;
}

function valueClass(column, value) {
  if (!/涨跌幅|涨幅|净额|净流入/.test(column)) return '';
  const number = numeric(value);
  return number > 0 ? 'up' : number < 0 ? 'down' : '';
}

function open(row) {
  selected.value = row;
}

function copyLink(column, value) {
  if (/链接|PDF/.test(column) && /^https?:\/\//.test(String(value || ''))) {
    uni.setClipboardData({ data: String(value) });
  }
}
</script>

<style scoped>
.insight-list { text-align: left; }
.insight-row { min-height: 124rpx; align-items: flex-start; padding-top: 22rpx; padding-bottom: 22rpx; }
.row-index { flex: none; width: 46rpx; height: 46rpx; border-radius: 23rpx; background: #f0f2f4; color: #747d87; font-size: 21rpx; line-height: 46rpx; text-align: center; }
.row-index.top { background: #fff0f1; color: #b42330; font-weight: 700; }
.insight-main { gap: 0; }
.preview-line { margin-top: 9rpx; display: grid; grid-template-columns: 132rpx minmax(0, 1fr); gap: 12rpx; text-align: left; }
.preview-label { color: #8a929b; font-size: 21rpx; text-align: left; }
.preview-value { min-width: 0; color: #4d5660; font-size: 22rpx; line-height: 1.45; text-align: left; word-break: break-all; }
.row-arrow { flex: none; margin-top: 4rpx; color: #a7aeb5; font-size: 34rpx; line-height: 42rpx; }
.detail-sheet { text-align: left; }
.close-action { color: #b42330; font-size: 25rpx !important; }
.detail-card { box-shadow: none; }
.detail-row { padding: 20rpx; border-bottom: 1rpx solid #edf0f2; display: grid; grid-template-columns: 180rpx minmax(0, 1fr); gap: 18rpx; text-align: left; }
.detail-row:last-child { border-bottom: 0; }
.detail-label { color: #727c86; font-size: 23rpx; text-align: left; }
.detail-value { color: #2d343b; font-size: 24rpx; line-height: 1.5; text-align: left; word-break: break-all; }
</style>
