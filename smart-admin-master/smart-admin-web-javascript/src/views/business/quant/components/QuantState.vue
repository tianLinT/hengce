<template>
  <div class="quant-state" :class="[`is-${type}`, compact ? 'is-compact' : '']">
    <a-spin v-if="type === 'loading'" :tip="title || '正在加载数据…'" />
    <template v-else>
      <a-empty :description="title || defaultTitle">
        <template #image>
          <div class="state-illustration" aria-hidden="true">
            <i class="state-orbit"></i>
            <i class="state-card-line line-1"></i>
            <i class="state-card-line line-2"></i>
            <i class="state-card-line line-3"></i>
          </div>
        </template>
        <p v-if="description" class="state-description">{{ description }}</p>
        <a-space v-if="showAction">
          <a-button v-if="actionText" :type="type === 'error' ? 'primary' : 'default'" size="small" @click="$emit('action')">{{ actionText }}</a-button>
          <slot name="action" />
        </a-space>
      </a-empty>
    </template>
  </div>
</template>

<script setup>
  import { computed } from 'vue';

  const props = defineProps({
    type: { type: String, default: 'empty' },
    title: { type: String, default: '' },
    description: { type: String, default: '' },
    actionText: { type: String, default: '' },
    compact: { type: Boolean, default: false },
  });

  defineEmits(['action']);

  const defaultTitle = computed(() => ({ loading: '正在加载数据…', empty: '暂无可用数据', error: '数据加载失败' })[props.type] || '暂无可用数据');
  const showAction = computed(() => Boolean(props.actionText));
</script>

<style scoped lang="less">
  .quant-state { display: flex; align-items: center; justify-content: center; min-height: 180px; padding: 30px 16px; border: 1px dashed var(--quant-border, #d9e0e8); border-radius: var(--quant-radius-lg, 12px); background: linear-gradient(180deg, #fff 0%, var(--quant-surface-soft, #fbfcfd) 100%); }
  .quant-state.is-compact { min-height: 112px; padding: 18px 12px; }
  .state-illustration { position: relative; width: 68px; height: 58px; margin: 0 auto; border-radius: 16px; background: #f2f5f8; box-shadow: inset 0 0 0 1px #e3e8ee; overflow: hidden; }
  .state-orbit { position: absolute; right: -14px; top: -13px; width: 44px; height: 44px; border-radius: 50%; background: #dfe8f6; }
  .state-card-line { position: absolute; left: 15px; height: 5px; border-radius: 999px; background: #bfc8d4; }
  .line-1 { top: 17px; width: 36px; }
  .line-2 { top: 29px; width: 26px; }
  .line-3 { top: 41px; width: 42px; }
  .quant-state.is-error .state-illustration { background: #fff1f0; box-shadow: inset 0 0 0 1px #ffd6d2; }
  .quant-state.is-error .state-orbit { background: #ffd8d4; }
  .quant-state.is-error .state-card-line { background: #cf1322; }
  .state-description { max-width: 520px; margin: 6px auto 12px; color: var(--quant-text-muted, #7a8490); font-size: 12px; line-height: 1.6; }
  .quant-state :deep(.ant-empty-description) { color: var(--quant-text, #313842); font-weight: 600; }
</style>