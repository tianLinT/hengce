<template>
  <a-drawer v-model:open="visible" title="选择股票或基金" placement="bottom" height="82vh" :destroy-on-close="true" :z-index="1100" @close="notifyClose">
    <div class="drawer-search">
      <a-input-search v-model:value="keyword" size="large" placeholder="代码或名称" enter-button="搜索" @search="search" />
    </div>
    <a-spin :spinning="loading">
      <div v-if="results.length" class="mobile-list">
        <button v-for="item in results" :key="item.securityId" class="security-choice" @click="choose(item)">
          <span><strong>{{ item.securityName }}</strong><small>{{ item.symbol }}</small></span>
          <a-tag>{{ typeName(item.securityType) }}</a-tag>
          <RightOutlined />
        </button>
      </div>
      <a-empty v-else description="输入代码或名称搜索标的" />
    </a-spin>
  </a-drawer>
</template>

<script setup>
import { ref } from 'vue';
import { RightOutlined } from '@ant-design/icons-vue';
import { quantApi } from '@/api';

const emit = defineEmits(['choose', 'close']);
const visible = ref(false);
const keyword = ref('');
const loading = ref(false);
const results = ref([]);
const closeNotified = ref(false);

function open(initial = '') {
  closeNotified.value = false;
  keyword.value = initial;
  visible.value = true;
  if (initial) search();
}
async function search() {
  if (!keyword.value.trim()) return;
  loading.value = true;
  try {
    const response = await quantApi.securities({ searchWord: keyword.value.trim(), pageNum: 1, pageSize: 30 });
    results.value = response.data?.list || [];
  } finally { loading.value = false; }
}
function notifyClose() {
  if (closeNotified.value) return;
  closeNotified.value = true;
  emit('close');
}
function choose(item) {
  emit('choose', item);
  visible.value = false;
  notifyClose();
}
function typeName(type) { return ({ STOCK: '股票', ETF: 'ETF', FUND: '基金' }[type] || type); }
defineExpose({ open });
</script>
