<template>
  <div class="insight-list">
    <button v-for="(row, index) in rows" :key="index" @click="openRow(row)">
      <span class="row-index">{{ index + 1 }}</span>
      <span class="row-main">
        <strong>{{ headline(row) }}</strong>
        <small v-for="column in previewColumns(row)" :key="column">{{ columnLabel(column) }}：{{ displayValue(column, row[column]) }}</small>
      </span>
      <RightOutlined />
    </button>
    <a-empty v-if="!rows.length" description="暂无记录" />

    <a-drawer v-model:open="visible" placement="bottom" height="78vh" :title="section.title">
      <div v-if="selected" class="row-detail">
        <div v-for="column in visibleColumns" :key="column">
          <span>{{ columnLabel(column) }}</span>
          <a v-if="isLink(column, selected[column])" :href="selected[column]" target="_blank" rel="noopener noreferrer">打开原文 <ExportOutlined /></a>
          <strong v-else :class="valueClass(column, selected[column])">{{ displayValue(column, selected[column]) }}</strong>
        </div>
      </div>
    </a-drawer>
  </div>
</template>

<script setup>
import { computed, ref } from 'vue';
import { ExportOutlined, RightOutlined } from '@ant-design/icons-vue';

const props = defineProps({ section: { type: Object, required: true } });
const visible = ref(false);
const selected = ref(null);
const rows = computed(() => props.section.rows || []);
const visibleColumns = computed(() => (props.section.columns || []).filter((column) => !hiddenColumn(column)));
const headlineCandidates = ['名称', '股票简称', '板块名称', '行业', '报告名称', '新闻标题', '标题', '指标', 'item', '代码', '股票代码'];

function hiddenColumn(column) {
  return column === '相关信息' || String(column).startsWith('_');
}
function columnLabel(column) {
  if (column === 'item') return '指标';
  if (column === 'value') return '数值';
  return column;
}
function headline(row) {
  const key = headlineCandidates.find((item) => row[item] != null && row[item] !== '');
  return key ? String(row[key]) : '查看数据详情';
}
function previewColumns(row) {
  const headlineKey = headlineCandidates.find((item) => row[item] != null && row[item] !== '');
  return (props.section.columns || [])
    .filter((item) => item !== headlineKey && !hiddenColumn(item) && !/链接|PDF/.test(item) && row[item] != null && row[item] !== '')
    .slice(0, 3);
}
function openRow(row) { selected.value = row; visible.value = true; }
function isLink(column, value) { const text = String(value || ''); return /链接|PDF/.test(column) && (text.startsWith('http://') || text.startsWith('https://')); }
function numeric(value) {
  if (typeof value === 'number') return value;
  const parsed = Number(String(value || '').replace(/[%亿万,]/g, ''));
  return Number.isFinite(parsed) ? parsed : null;
}
function valueClass(column, value) {
  if (!/涨跌幅|涨幅|净额|净流入/.test(column)) return '';
  const result = numeric(value);
  return result > 0 ? 'price-up' : result < 0 ? 'price-down' : '';
}
function displayValue(column, value) {
  if (value == null || value === '') return '--';
  if (typeof value === 'number') {
    const text = value.toLocaleString('zh-CN', { maximumFractionDigits: 4 });
    return /涨跌幅|涨幅|换手率/.test(column) ? text + '%' : text;
  }
  return String(value);
}
</script>

<style scoped>
.insight-list>button{width:100%;min-height:76px;padding:11px 13px;border:0;border-bottom:1px solid #edf0f2;background:#fff;display:grid;grid-template-columns:24px minmax(0,1fr) 14px;align-items:center;gap:9px;text-align:left}.insight-list>button:last-of-type{border-bottom:0}.row-index{color:#a0a6ad;font-size:11px}.row-main{min-width:0;display:flex;flex-direction:column}.row-main strong{overflow:hidden;text-overflow:ellipsis;white-space:nowrap;font-size:14px}.row-main small{margin-top:3px;color:#78818a;font-size:10px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.row-detail{display:flex;flex-direction:column}.row-detail>div{padding:11px 2px;border-bottom:1px solid #edf0f2;display:grid;grid-template-columns:105px minmax(0,1fr);gap:12px}.row-detail span{color:#7c858e;font-size:12px}.row-detail strong{font-weight:500;word-break:break-all}.price-up{color:#c51f32!important}.price-down{color:#16845b!important}
</style>
