<template>
  <a-tooltip v-if="helpText" :title="helpText" placement="topLeft" :overlay-style="{ maxWidth: '380px' }">
    <span class="quant-term-label">
      {{ label }}
      <QuestionCircleOutlined />
    </span>
  </a-tooltip>
  <span v-else>{{ label }}</span>
</template>

<script setup>
  import { computed } from 'vue';
  import { QuestionCircleOutlined } from '@ant-design/icons-vue';
  import { quantTermHelp } from '/@/constants/business/quant/quant-term-glossary';

  const props = defineProps({
    label: { type: String, default: '' },
    term: { type: String, default: '' },
    help: { type: String, default: '' },
  });

  const helpText = computed(() => props.help || quantTermHelp(props.term, ''));
</script>

<style scoped lang="less">
  .quant-term-label {
    display: inline-flex;
    align-items: center;
    gap: 4px;
    cursor: help;
  }

  .quant-term-label :deep(.anticon) {
    color: #9aa1aa;
    font-size: 12px;
  }
</style>
