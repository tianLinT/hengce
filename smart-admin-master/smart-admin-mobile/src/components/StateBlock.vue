<template>
  <div class="state-block" :class="[`is-${type}`, compact ? 'is-compact' : '']">
    <a-spin v-if="type === 'loading'" :tip="title || '正在加载数据…'" />
    <template v-else>
      <div class="state-illustration" aria-hidden="true">
        <i class="state-orbit"></i>
        <i class="state-card-line line-1"></i>
        <i class="state-card-line line-2"></i>
        <i class="state-card-line line-3"></i>
      </div>
      <strong>{{ title || defaultTitle }}</strong>
      <p v-if="description">{{ description }}</p>
      <a-button v-if="actionText" size="small" :type="type === 'error' ? 'primary' : 'default'" @click="$emit('action')">{{ actionText }}</a-button>
    </template>
  </div>
</template>

<script setup>
import { computed } from 'vue';
const props = defineProps({ type: { type: String, default: 'empty' }, title: { type: String, default: '' }, description: { type: String, default: '' }, actionText: { type: String, default: '' }, compact: { type: Boolean, default: false } });
defineEmits(['action']);
const defaultTitle = computed(() => ({ loading: '正在加载数据…', empty: '暂无可用数据', error: '数据加载失败' })[props.type] || '暂无可用数据');
</script>

<style scoped>
.state-block{min-height:150px;padding:24px 16px;border:1px dashed var(--quant-border,#d9e0e8);border-radius:14px;background:linear-gradient(180deg,#fff 0%,var(--quant-surface-soft,#fbfcfd) 100%);display:flex;flex-direction:column;align-items:center;justify-content:center;text-align:center}.state-block.is-compact{min-height:96px;padding:14px 10px}.state-illustration{position:relative;width:58px;height:50px;border-radius:14px;background:#f2f5f8;box-shadow:inset 0 0 0 1px #e3e8ee;overflow:hidden}.state-orbit{position:absolute;right:-12px;top:-11px;width:38px;height:38px;border-radius:50%;background:#dfe8f6}.state-card-line{position:absolute;left:13px;height:4px;border-radius:999px;background:#bfc8d4}.line-1{top:15px;width:31px}.line-2{top:25px;width:23px}.line-3{top:35px;width:36px}.state-block.is-error .state-illustration{background:#fff1f0;box-shadow:inset 0 0 0 1px #ffd6d2}.state-block.is-error .state-orbit{background:#ffd8d4}.state-block.is-error .state-card-line{background:#cf1322}.state-block strong{margin-top:10px;color:var(--quant-text,#303843);font-size:14px}.state-block p{margin:5px 0 12px;color:var(--quant-text-muted,#7a8490);font-size:11px;line-height:1.55}
</style>