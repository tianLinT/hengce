<template>
  <view v-if="visible" class="overlay" @tap.self="close">
    <view class="sheet">
      <view class="sheet-head"><text>选择股票或基金</text><button class="text-button" @tap="close">关闭</button></view>
      <view class="toolbar">
        <input v-model="keyword" class="input" placeholder="输入代码或名称" confirm-type="search" @confirm="search" />
        <button class="primary-small" :loading="loading" @tap="search">搜索</button>
      </view>
      <scroll-view scroll-y class="sheet-scroll">
        <view v-if="results.length" class="card picker-list">
          <view v-for="item in results" :key="item.securityId" class="row" @tap="choose(item)">
            <view class="row-main"><text class="name">{{ item.securityName }}</text><text class="muted">{{ item.symbol }}</text></view>
            <text class="status">{{ typeName(item.securityType) }}</text>
          </view>
        </view>
        <view v-else class="empty">输入代码或名称搜索标的</view>
      </scroll-view>
    </view>
  </view>
</template>

<script setup>
import { ref } from 'vue';
import { quantApi } from '@/api';

const emit = defineEmits(['choose', 'close']);
const visible = ref(false);
const keyword = ref('');
const loading = ref(false);
const results = ref([]);

function open(initial = '') {
  keyword.value = initial;
  visible.value = true;
  if (initial) search();
}
function close() { visible.value = false; emit('close'); }
async function search() {
  if (!keyword.value.trim()) return;
  loading.value = true;
  try {
    const response = await quantApi.securities({ searchWord: keyword.value.trim(), pageNum: 1, pageSize: 30 });
    results.value = response.data?.list || [];
  } finally { loading.value = false; }
}
function choose(item) { emit('choose', item); visible.value = false; emit('close'); }
function typeName(type) { return ({ STOCK: '股票', ETF: 'ETF', FUND: '基金', CBOND: '可转债' }[type] || type); }
defineExpose({ open, close });
</script>

<style scoped>
.text-button { margin: 0; padding: 0 12rpx; background: transparent; color: #69727b; font-size: 24rpx; line-height: 56rpx; }
.primary-small { width: 126rpx; height: 76rpx; margin: 0; background: #b42330; color: #fff; font-size: 25rpx; line-height: 76rpx; }
.picker-list { margin-top: 18rpx; }
</style>
