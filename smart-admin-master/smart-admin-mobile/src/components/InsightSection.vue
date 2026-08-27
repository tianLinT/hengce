<template>
  <div class="insight-list">
    <button v-for="(row, index) in rows" :key="index" class="insight-card" @click="openRow(row)">
      <span class="row-rank" :class="{ 'is-top': index < 3 }">{{ index + 1 }}</span>
      <span class="row-main">
        <span class="title-line">
          <strong>{{ headline(row) }}</strong>
          <em v-if="secondaryTitle(row)">{{ secondaryTitle(row) }}</em>
        </span>
        <span class="metric-chips">
          <small v-for="column in previewColumns(row)" :key="column" :class="valueClass(column, row[column])">
            <b>{{ columnLabel(column) }}</b>{{ displayValue(column, row[column]) }}
          </small>
        </span>
      </span>
      <RightOutlined class="row-arrow" />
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
const secondaryCandidates = ['代码', '股票代码', '市场', '日期', '时间', '发布时间', '所属行业', '板块'];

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
function secondaryTitle(row) {
  const headlineKey = headlineCandidates.find((item) => row[item] != null && row[item] !== '');
  const key = secondaryCandidates.find((item) => item !== headlineKey && row[item] != null && row[item] !== '');
  return key ? String(row[key]) : '';
}
function previewColumns(row) {
  const headlineKey = headlineCandidates.find((item) => row[item] != null && row[item] !== '');
  return (props.section.columns || [])
    .filter((item) => item !== headlineKey && !secondaryCandidates.includes(item) && !hiddenColumn(item) && !/链接|PDF/.test(item) && row[item] != null && row[item] !== '')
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
.insight-list { padding: 10px; display: flex; flex-direction: column; gap: 10px; background: #f6f8fb; }
.insight-card { position: relative; width: 100%; min-height: 86px; padding: 12px 34px 12px 12px; border: 1px solid #e4e9ef; border-radius: 15px; background: linear-gradient(180deg, #fff, #fbfcfe); box-shadow: 0 8px 18px rgba(21, 35, 52, .055); display: grid; grid-template-columns: 30px minmax(0, 1fr); align-items: center; gap: 10px; text-align: left; }
.row-rank { width: 28px; height: 28px; border-radius: 11px; background: #eef2f6; color: #75808c; font-size: 12px; font-weight: 700; display: inline-flex; align-items: center; justify-content: center; }
.row-rank.is-top { background: linear-gradient(135deg, #b42330, #f59e0b); color: #fff; box-shadow: 0 6px 14px rgba(180, 35, 48, .18); }
.row-main { min-width: 0; display: flex; flex-direction: column; gap: 9px; }
.title-line { min-width: 0; display: flex; align-items: baseline; gap: 7px; }
.title-line strong { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: #202631; font-size: 15px; }
.title-line em { flex: none; max-width: 38%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: #8b949f; font-size: 10px; font-style: normal; }
.metric-chips { display: flex; gap: 6px; overflow: hidden; }
.metric-chips small { min-width: 0; max-width: 34%; padding: 5px 7px; border-radius: 10px; background: #f3f6fa; color: #68727d; font-size: 10px; line-height: 1.2; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.metric-chips small b { margin-right: 4px; color: #9aa3ad; font-weight: 500; }
.row-arrow { position: absolute; right: 12px; top: 50%; transform: translateY(-50%); color: #a4abb3; font-size: 12px; }
.row-detail { display: flex; flex-direction: column; }
.row-detail > div { padding: 11px 2px; border-bottom: 1px solid #edf0f2; display: grid; grid-template-columns: 105px minmax(0, 1fr); gap: 12px; }
.row-detail span { color: #7c858e; font-size: 12px; }
.row-detail strong { font-weight: 500; word-break: break-all; }
.price-up { color: #c51f32 !important; }
.price-down { color: #16845b !important; }
</style>
