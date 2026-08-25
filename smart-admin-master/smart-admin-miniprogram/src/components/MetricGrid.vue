<template>
  <view class="metric-grid">
    <view v-for="item in items" :key="item.label" class="metric" :class="[item.tone ? `tone-${item.tone}` : '', item.statusClass]">
      <text class="metric-label">{{ item.label }}</text>
      <text class="metric-value" :class="item.valueClass">{{ item.value ?? '--' }}</text>
      <text v-if="item.note" class="metric-note">{{ item.note }}</text>
    </view>
  </view>
</template>

<script setup>
defineProps({ items: { type: Array, default: () => [] } });
</script>
