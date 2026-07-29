<template>
  <a-config-provider :theme="theme" :locale="zhCN">
    <router-view />
  </a-config-provider>
</template>

<script setup>
import zhCN from 'ant-design-vue/es/locale/zh_CN';

const theme = {
  token: {
    colorPrimary: '#b42330',
    colorInfo: '#1769aa',
    colorSuccess: '#16845b',
    colorWarning: '#b76a00',
    colorError: '#c51f32',
    borderRadius: 6,
    fontSize: 14,
  },
};
</script>
