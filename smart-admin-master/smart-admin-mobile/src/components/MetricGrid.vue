<template>
  <div class="metric-grid">
    <article v-for="item in items" :key="item.label" class="metric-cell">
      <span>{{ item.label }}</span>
      <strong :class="item.valueClass">{{ item.value }}</strong>
      <small v-if="item.note">{{ item.note }}</small>
    </article>
  </div>
</template>

<script setup>
defineProps({ items: { type: Array, default: () => [] } });
</script>
