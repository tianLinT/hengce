<template>
  <a-table
    class="insight-table"
    size="small"
    :columns="columns"
    :data-source="rows"
    row-key="__rowKey"
    :pagination="{ pageSize: 20, showSizeChanger: true, pageSizeOptions: ['20', '50', '100'], showTotal: (total) => `共 ${total} 条` }"
    :scroll="{ x: tableWidth, y: 560 }"
    :row-class-name="tableRowClassName"
  >
    <template #bodyCell="{ column, record }">
      <template v-if="isLinkColumn(column.dataIndex) && record[column.dataIndex]">
        <a class="origin-link" :href="record[column.dataIndex]" target="_blank" rel="noopener noreferrer">查看原文 <ExportOutlined /></a>
      </template>
      <template v-else-if="isTitleColumn(column.dataIndex)">
        <a-tooltip :title="displayValue(column.dataIndex, record[column.dataIndex])">
          <span class="insight-title-cell" :class="valueClass(column.dataIndex, record[column.dataIndex])">{{ displayValue(column.dataIndex, record[column.dataIndex]) }}</span>
        </a-tooltip>
      </template>
      <template v-else-if="isPrimaryColumn(column.dataIndex)">
        <span class="primary-cell" :class="valueClass(column.dataIndex, record[column.dataIndex])">{{ displayValue(column.dataIndex, record[column.dataIndex]) }}</span>
      </template>
      <template v-else>
        <span class="plain-cell" :class="valueClass(column.dataIndex, record[column.dataIndex])">{{ displayValue(column.dataIndex, record[column.dataIndex]) }}</span>
      </template>
    </template>
    <template #emptyText><a-empty description="当前筛选没有返回记录" /></template>
  </a-table>
</template>

<script setup>
import { computed } from 'vue';
import { ExportOutlined } from '@ant-design/icons-vue';

const props = defineProps({
  section: { type: Object, required: true },
});

const columns = computed(() => (props.section.columns || []).map((name) => ({
  title: name,
  dataIndex: name,
  key: name,
  ellipsis: !isTitleColumn(name),
  width: columnWidth(name),
  fixed: isLinkColumn(name) ? 'right' : undefined,
  align: isLinkColumn(name) ? 'center' : isNumericColumn(name) ? 'right' : undefined,
})));
const rows = computed(() => (props.section.rows || []).map((item, index) => ({ ...item, __rowKey: `${props.section.key}-${index}` })));
const tableWidth = computed(() => Math.max(980, columns.value.reduce((total, item) => total + item.width, 0)));

function columnWidth(name) {
  if (isLinkColumn(name)) return 126;
  if (/报告名称/.test(name)) return 480;
  if (/标题|公告|内容|相关信息|公司概况/.test(name)) return 420;
  if (/名称|行业|板块|指标|机构|股票/.test(name)) return 176;
  if (/代码|序号|排名|连板/.test(name)) return 96;
  if (/时间|日期/.test(name)) return 150;
  if (isNumericColumn(name)) return 132;
  return 125;
}
function isTitleColumn(name) { return /标题|内容|公告|报告名称|相关信息|公司概况/.test(name); }
function isLinkColumn(name) { return /链接|PDF/.test(name); }
function isNumericColumn(name) { return /价|幅|额|量|比|率|手|家数|净额|净流入|成交|封单|换手|市值|金额|排名|序号|连板/.test(name); }
function isPrimaryColumn(name) { return /名称|股票|行业|板块|概念|机构/.test(name) && !isTitleColumn(name); }
function numericValue(value) {
  if (typeof value === 'number') return value;
  if (typeof value !== 'string') return null;
  const parsed = Number(value.replace(/[%亿万,]/g, ''));
  return Number.isFinite(parsed) ? parsed : null;
}
function valueClass(name, value) {
  if (!/涨跌幅|净额|净流入|涨幅/.test(name)) return '';
  const numeric = numericValue(value);
  return numeric > 0 ? 'price-up' : numeric < 0 ? 'price-down' : '';
}
function displayValue(name, value) {
  if (value == null || value === '') return '--';
  if (typeof value === 'number') {
    const formatted = value.toLocaleString('zh-CN', { maximumFractionDigits: 4 });
    return /涨跌幅|涨幅|换手率/.test(name) ? `${formatted}%` : formatted;
  }
  return String(value);
}
function tableRowClassName(_record, index) {
  return index < 3 ? `top-rank-row top-rank-${index + 1}` : '';
}
</script>

<style scoped>
.insight-table {
  --table-border: #eef1f5;
}
.insight-title-cell {
  display: -webkit-box;
  max-width: 100%;
  overflow: hidden;
  color: #20242a;
  line-height: 1.45;
  white-space: normal;
  word-break: break-all;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}
.primary-cell {
  color: #1f2733;
  font-weight: 600;
}
.plain-cell {
  color: #4f5863;
}
.origin-link {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
  min-width: 86px;
  padding: 3px 8px;
  border: 1px solid #d6e4ff;
  border-radius: 999px;
  background: #f0f5ff;
  color: #1677ff;
  font-size: 12px;
  white-space: nowrap;
}
.origin-link:hover {
  border-color: #91caff;
  background: #e6f4ff;
}
:deep(.ant-table) {
  color: #3f4854;
}
:deep(.ant-table-thead > tr > th) {
  border-bottom: 1px solid var(--table-border);
  background: #f7f9fc;
  color: #4d5966;
  font-size: 12px;
  font-weight: 600;
}
:deep(.ant-table-tbody > tr > td) {
  border-bottom: 1px solid #f0f2f5;
  transition: background .18s ease;
}
:deep(.ant-table-tbody > tr:hover > td) {
  background: #fff7f0 !important;
}
:deep(.top-rank-row > td:first-child) {
  position: relative;
}
:deep(.top-rank-row > td:first-child::before) {
  content: '';
  position: absolute;
  left: 0;
  top: 10px;
  bottom: 10px;
  width: 3px;
  border-radius: 999px;
  background: #d4380d;
}
:deep(.top-rank-1 > td) { background: #fffafa; }
:deep(.top-rank-2 > td) { background: #fffdf7; }
:deep(.top-rank-3 > td) { background: #fbfdff; }
:deep(.ant-pagination) {
  margin-right: 12px;
}
</style>