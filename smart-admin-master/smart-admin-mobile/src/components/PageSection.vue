<template>
  <section class="page-section" :class="{ 'page-section--flush': flush }">
    <header v-if="title || $slots.action" class="section-heading">
      <div><h2>{{ title }}</h2><p v-if="description">{{ description }}</p></div>
      <slot name="action" />
    </header>
    <slot />
  </section>
</template>

<script setup>
defineProps({ title: String, description: String, flush: Boolean });
</script>
