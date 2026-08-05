<template>
  <view class="card">
    <view v-if="title" class="card-title">
      <view><text>{{ title }}</text><view v-if="note" class="card-note">{{ note }}</view></view>
      <slot name="action" />
    </view>
    <view :class="flush ? '' : 'card-body'"><slot /></view>
  </view>
</template>

<script setup>
defineProps({ title: String, note: String, flush: Boolean });
</script>
