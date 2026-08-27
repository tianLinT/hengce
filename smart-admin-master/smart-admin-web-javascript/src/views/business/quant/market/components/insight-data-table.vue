<template>
  <a-table
    size="small"
    :columns="columns"
    :data-source="rows"
    row-key="__rowKey"
    :pagination="{ pageSize: 20, showSizeChanger: true, pageSizeOptions: ['20', '50', '100'], showTotal: (total) => `共 ${total} 条` }"
    :scroll="{ x: tableWidth, y: 560 }"
  >
    <template #bodyCell="{ column, record }">
      <template v-if="isLinkColumn(column.dataIndex) && record[column.dataIndex]">
        <a :href="record[column.dataIndex]" target="_blank" rel="noopener noreferrer">查看原文 <ExportOutlined /></a>
      </template>
      <template v-else>
        <span :class="valueClass(column.dataIndex, record[column.dataIndex])">{{ displayValue(column.dataIndex, record[column.dataIndex]) }}</span>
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
  ellipsis: true,
  width: columnWidth(name),
})));
const rows = computed(() => (props.section.rows || []).map((item, index) => ({ ...item, __rowKey: `${props.section.key}-${index}` })));
const tableWidth = computed(() => Math.max(760, columns.value.reduce((total, item) => total + item.width, 0)));

function columnWidth(name) {
  if (/标题|内容|公告|报告名称|相关信息|公司概况/.test(name)) return 300;
  if (/名称|行业|板块|指标|机构/.test(name)) return 160;
  if (/时间|日期/.test(name)) return 150;
  return 125;
}
function isLinkColumn(name) { return /链接|PDF/.test(name); }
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
</script>

