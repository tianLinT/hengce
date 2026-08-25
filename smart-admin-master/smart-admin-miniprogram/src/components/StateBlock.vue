<template>
  <view class="state-block" :class="[`is-${type}`, compact ? 'is-compact' : '']">
    <view class="state-illustration" aria-hidden="true">
      <view class="state-orbit"></view>
      <view class="state-card-line line-1"></view>
      <view class="state-card-line line-2"></view>
      <view class="state-card-line line-3"></view>
    </view>
    <text class="state-title">{{ title || defaultTitle }}</text>
    <text v-if="description" class="state-desc">{{ description }}</text>
    <button v-if="actionText" class="state-action" :class="{ primary: type === 'error' }" @tap="$emit('action')">{{ actionText }}</button>
  </view>
</template>

<script setup>
import { computed } from 'vue';
const props = defineProps({ type: { type: String, default: 'empty' }, title: { type: String, default: '' }, description: { type: String, default: '' }, actionText: { type: String, default: '' }, compact: { type: Boolean, default: false } });
defineEmits(['action']);
const defaultTitle = computed(() => ({ loading: '正在加载数据…', empty: '暂无可用数据', error: '数据加载失败' })[props.type] || '暂无可用数据');
</script>

<style scoped>
.state-block{min-height:260rpx;padding:38rpx 26rpx;border:1rpx dashed var(--quant-border,#d9e0e8);border-radius:22rpx;background:linear-gradient(180deg,#fff 0%,var(--quant-surface-soft,#fbfcfd) 100%);display:flex;flex-direction:column;align-items:center;justify-content:center;text-align:center}.state-block.is-compact{min-height:158rpx;padding:24rpx 18rpx}.state-illustration{position:relative;width:110rpx;height:92rpx;border-radius:24rpx;background:#f2f5f8;box-shadow:inset 0 0 0 1rpx #e3e8ee;overflow:hidden}.state-orbit{position:absolute;right:-22rpx;top:-20rpx;width:72rpx;height:72rpx;border-radius:50%;background:#dfe8f6}.state-card-line{position:absolute;left:24rpx;height:8rpx;border-radius:999rpx;background:#bfc8d4}.line-1{top:27rpx;width:58rpx}.line-2{top:45rpx;width:42rpx}.line-3{top:63rpx;width:68rpx}.state-block.is-error .state-illustration{background:#fff1f0;box-shadow:inset 0 0 0 1rpx #ffd6d2}.state-block.is-error .state-orbit{background:#ffd8d4}.state-block.is-error .state-card-line{background:#cf1322}.state-block.is-loading .state-illustration{background:#e6f4ff;box-shadow:inset 0 0 0 1rpx #badcff}.state-block.is-loading .state-orbit{background:#bfe3ff}.state-block.is-loading .state-card-line{background:#1677ff}.state-title{margin-top:16rpx;color:var(--quant-text,#303843);font-size:26rpx;font-weight:700}.state-desc{margin-top:8rpx;color:var(--quant-text-muted,#7a8490);font-size:22rpx;line-height:1.55}.state-action{margin-top:18rpx;height:58rpx;padding:0 28rpx;border-radius:999rpx;border:1rpx solid var(--quant-border,#d9dde2);background:var(--quant-surface,#fff);color:#44505c;font-size:22rpx;line-height:58rpx}.state-action.primary{border-color:var(--quant-brand,#b42330);background:var(--quant-brand,#b42330);color:#fff}
</style>