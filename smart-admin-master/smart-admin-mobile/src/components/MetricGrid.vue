<template>
  <div class="metric-grid">
    <article v-for="item in items" :key="item.label" class="metric-cell" :class="[item.tone ? `tone-${item.tone}` : '', item.statusClass]">
      <span>{{ item.label }}</span>
      <strong :class="item.valueClass">{{ item.value }}</strong>
      <small v-if="item.note">{{ item.note }}</small>
    </article>
  </div>
</template>

<script setup>
defineProps({ items: { type: Array, default: () => [] } });
</script>
