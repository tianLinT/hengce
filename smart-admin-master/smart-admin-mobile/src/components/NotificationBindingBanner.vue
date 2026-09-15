<template>
  <div v-if="visible" class="notification-binding-banner" role="status">
    <BellOutlined />
    <div>
      <strong>{{ title }}</strong>
      <span>{{ description }}</span>
    </div>
    <a-button size="small" @click="router.push('/notifications')">{{ actionText }}</a-button>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue';
import { useRouter } from 'vue-router';
import { BellOutlined } from '@ant-design/icons-vue';
import { quantApi } from '@/api';

const router = useRouter();
const status = reactive({});
const loaded = ref(false);
const visible = computed(() => loaded.value && !status.enabledFlag);
const title = computed(() => status.bindingId || status.verifiedFlag ? '微信提醒尚未启用' : '微信提醒尚未绑定');
const description = computed(() => status.bindingId || status.verifiedFlag
  ? '盘中风险仍会在页面显示，开启后可同步收到微信提示。'
  : '绑定后可在离开页面时收到持仓风险和系统异常提示。');
const actionText = computed(() => status.bindingId || status.verifiedFlag ? '去开启' : '去绑定');

onMounted(async () => {
  try {
    Object.assign(status, (await quantApi.notificationSelf()).data || {});
    loaded.value = true;
  } catch {
    // 提醒状态失败时不干扰核心页面。
  }
});
</script>

<style scoped>
.notification-binding-banner{min-height:58px;margin-bottom:12px;padding:10px 11px;border:1px solid #edcf9b;border-left:4px solid #d48806;border-radius:8px;background:#fff9ed;color:#81520b;display:grid;grid-template-columns:22px minmax(0,1fr) auto;align-items:center;gap:9px}.notification-binding-banner>svg{font-size:18px}.notification-binding-banner>div{min-width:0;display:flex;flex-direction:column}.notification-binding-banner strong{font-size:13px;line-height:1.4}.notification-binding-banner span{margin-top:2px;color:#936f36;font-size:10px;line-height:1.45}.notification-binding-banner .ant-btn{min-height:30px;padding-inline:9px}
</style>
