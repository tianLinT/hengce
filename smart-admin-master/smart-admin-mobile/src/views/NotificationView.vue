<template>
  <div class="page-stack notification-page">
    <div class="notify-hero">
      <div>
        <span class="eyebrow">PushPlus 提醒</span>
        <h1>持仓研究提醒</h1>
        <p>微信接收自己的持仓观察、风险线和系统提示；页面研判不受开关影响。</p>
      </div>
      <span class="hero-badge" :class="status.enabledFlag ? 'on' : 'off'">{{ status.enabledFlag ? '已启用' : status.verifiedFlag ? '已验证' : '待绑定' }}</span>
    </div>

    <PageSection title="接收人状态" :description="statusText">
      <div class="status-rail">
        <div><span>接收方式</span><strong>{{ status.owner ? '管理员本人' : status.bindingId ? 'PushPlus好友' : '未绑定' }}</strong></div>
        <div><span>微信好友</span><strong>{{ status.friendName || '--' }}</strong></div>
        <div class="wide"><span>令牌</span><strong>{{ status.owner ? '无需填写' : status.friendTokenMasked || '--' }}</strong></div>
        <div><span>提醒</span><strong>{{ status.enabledFlag ? '已启用' : '未启用' }}</strong></div>
      </div>
      <a-alert v-if="status.lastTestMessage" :type="status.lastTestStatus === 'SUCCESS' ? 'success' : 'warning'" show-icon :message="status.lastTestMessage" />
      <div class="button-grid"><a-button v-if="!status.owner && !status.bindingId" type="primary" :disabled="!status.openApiAvailable" :loading="creating" @click="createInvite">生成微信二维码</a-button><a-button v-if="status.bindingId" :loading="testing" @click="test">测试并启用</a-button><a-button v-if="status.bindingId && status.verifiedFlag" @click="toggle">{{ status.enabledFlag ? '暂停提醒' : '启用提醒' }}</a-button><a-button v-if="!status.owner" @click="manualVisible = true">手工绑定</a-button><a-button v-if="status.bindingId && !status.owner" danger @click="unbind">解除绑定</a-button></div>
    </PageSection>

    <PageSection v-if="status.inviteStatus === 'PENDING' && status.qrCodeUrl" title="扫码成为好友" :description="'有效期至 ' + (status.inviteExpireTime || '--')">
      <div class="qr-wrap"><img :src="status.qrCodeUrl" alt="PushPlus好友二维码"/><div class="qr-steps"><span>1. 使用微信扫码关注 PushPlus</span><span>2. 成为管理员好友后返回本页</span><span>3. 刷新状态并发送测试</span></div></div>
      <div class="qr-actions"><a-button block @click="load">我已扫码，刷新状态</a-button><a-button block danger type="text" @click="cancelInvite">取消二维码</a-button></div>
    </PageSection>

    <PageSection title="提醒类型" description="可以暂停某类 PushPlus 推送；风险线和退出观察建议保持开启。">
      <div v-if="preferences.length" class="preference-list"><div v-for="item in preferences" :key="item.eventType" class="preference-row" :class="{ critical: item.severity === 'CRITICAL' }"><div><strong>{{ auditLabel(item.label) }}</strong><span>{{ auditLabel(item.description) }}</span></div><a-switch :checked="item.enabledFlag" :loading="preferenceSaving === item.eventType" checked-children="开" un-checked-children="关" @change="checked => togglePreference(item, checked)" /></div></div>
      <StateBlock v-else compact title="提醒类型加载中" />
      <a-alert class="warning-note" type="info" show-icon message="关闭某类提醒只影响 PushPlus 消息，不影响盘中研判和页面风险展示。" />
    </PageSection>

    <PageSection title="今天暂不提醒" :description="silences.length ? '以下标的今天不再发送 PushPlus，明天自动恢复' : '可从最近通知中选择标的'">
      <div v-if="silences.length" class="compact-list"><div v-for="item in silences" :key="item.silenceId" class="compact-row"><div><strong>{{ item.securityName || '未知标的' }}</strong><span>{{ item.symbol || '--' }} · 今日结束后恢复</span></div><a-button size="small" @click="restore(item)">恢复</a-button></div></div>
      <StateBlock v-else compact title="今天没有静默标的" description="如果某只标的反复提醒，可以从最近通知设为今天暂不提醒。" />
    </PageSection>

    <PageSection title="最近通知" :description="`默认显示最新 ${historyLimit} 条，避免通知太多挤满页面。`">
      <template #action><span class="history-count">已显示 {{ history.length }} 条</span></template>
      <div v-if="history.length" class="notification-list"><div v-for="item in history" :key="item.notificationId" class="notification-row"><div class="notification-title"><strong>{{ auditLabel(item.title || item.signalLabel || '持仓提醒') }}</strong><a-tag :color="statusColor(item.status)">{{ statusLabel(item.status) }}</a-tag></div><span>{{ formatTime(item.sentTime || item.createTime) }} · 价格 {{ formatNumber(item.currentPrice) }}</span><span>{{ auditLabel(item.signalLabel || item.signalAction) || '--' }}</span><a-button v-if="item.securityId && !isSilenced(item.securityId)" block @click="silence(item)">今天不再提醒此标的</a-button><div v-else-if="item.securityId" class="silenced-mark">今日已静默</div></div></div>
      <StateBlock v-else compact title="暂无持仓提醒记录" description="绑定并启用后，符合条件的持仓观察和风险提示会出现在这里。" />
      <a-button v-if="history.length >= historyLimit" class="load-more" block :loading="historyLoading" @click="loadMoreHistory">加载更多最近通知</a-button>
      <a-alert class="warning-note" type="warning" show-icon message="静默也会屏蔽风险线等高风险 PushPlus 消息，但不会停止盘中研判计算。" />
    </PageSection>

    <a-modal v-model:open="manualVisible" title="手工绑定好友令牌" :confirm-loading="saving" @ok="saveManual"><a-form layout="vertical"><a-form-item label="好友名称"><a-input v-model:value.trim="manual.friendName" maxlength="50"/></a-form-item><a-form-item label="好友令牌"><a-input-password v-model:value.trim="manual.friendToken" maxlength="128"/></a-form-item></a-form></a-modal>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue';
import { message, Modal } from 'ant-design-vue';
import PageSection from '@/components/PageSection.vue';
import StateBlock from '@/components/StateBlock.vue';
import { quantApi } from '@/api';

const status = reactive({}), manual = reactive({ friendName: '', friendToken: '' });
const history = ref([]), silences = ref([]), preferences = ref([]);
const historyLimit = ref(6);
const creating = ref(false), testing = ref(false), saving = ref(false), manualVisible = ref(false), preferenceSaving = ref(null), historyLoading = ref(false);
let timer;
const statusText = computed(() => status.enabledFlag ? '已绑定并启用' : status.verifiedFlag ? '已验证，当前暂停' : status.bindingId ? '已绑定，待测试' : status.inviteStatus === 'PENDING' ? '等待扫码' : '尚未开通');
function polling() { clearInterval(timer); if (status.inviteStatus === 'PENDING') timer = setInterval(loadStatus, 3000); }
async function loadStatus() { Object.assign(status, (await quantApi.notificationSelf()).data || {}); polling(); }
async function loadDashboard() { const [historyResult, silenceResult, preferenceResult] = await Promise.all([quantApi.notificationHistory(historyLimit.value), quantApi.notificationTodaySilences(), quantApi.notificationPreferences()]); history.value = historyResult.data || []; silences.value = silenceResult.data || []; preferences.value = preferenceResult.data || []; }
async function load() { await Promise.all([loadStatus(), loadDashboard()]); }
async function loadMoreHistory() {
  historyLoading.value = true;
  try {
    historyLimit.value = Math.min(60, historyLimit.value + 6);
    history.value = (await quantApi.notificationHistory(historyLimit.value)).data || [];
  } finally {
    historyLoading.value = false;
  }
}
async function createInvite() { creating.value = true; try { Object.assign(status, (await quantApi.notificationInvite()).data || {}); polling(); } finally { creating.value = false; } }
async function cancelInvite() { Object.assign(status, (await quantApi.notificationCancelInvite()).data || {}); polling(); }
async function saveManual() { if (!manual.friendName || !manual.friendToken) return message.warning('请完整填写'); saving.value = true; try { Object.assign(status, (await quantApi.notificationManual({ ...manual })).data || {}); manualVisible.value = false; manual.friendToken = ''; message.success('绑定已保存，请测试'); } finally { saving.value = false; } }
async function test() { testing.value = true; try { const result = (await quantApi.notificationTest()).data; result?.success ? message.success('测试成功，提醒已启用') : message.error(result?.providerMessage || '测试失败'); await loadStatus(); } finally { testing.value = false; } }
async function togglePreference(item, enabledFlag) { preferenceSaving.value = item.eventType; try { const result = (await quantApi.notificationTogglePreference({ eventType: item.eventType, enabledFlag })).data; item.enabledFlag = result?.enabledFlag ?? enabledFlag; message.success(`${auditLabel(item.label)}已${item.enabledFlag ? '启用' : '暂停'}`); } finally { preferenceSaving.value = null; } }
async function toggle() { await quantApi.notificationToggle(!status.enabledFlag); await loadStatus(); }
function unbind() { Modal.confirm({ title: '解除持仓提醒绑定？', onOk: async () => { await quantApi.notificationUnbind(); await loadStatus(); } }); }
function silence(item) { Modal.confirm({ title: '今天不再提醒此标的？', content: '今天将不再推送该标的，包括降低风险观察和风险线等消息；明天自动恢复。', okText: '暂不提醒', onOk: async () => { await quantApi.notificationSilenceToday(item.notificationId); message.success('已静默至今日结束'); await loadDashboard(); } }); }
async function restore(item) { await quantApi.notificationCancelTodaySilence(item.securityId); message.success('今日提醒已恢复'); await loadDashboard(); }
function isSilenced(securityId) { return silences.value.some(item => String(item.securityId) === String(securityId)); }
function formatTime(value) { return value ? String(value).replace('T', ' ').slice(0, 16) : '--'; }
function formatNumber(value) { const number = Number(value); return Number.isFinite(number) ? number.toFixed(2) : '--'; }
function auditLabel(value) { return String(value || '').replace(/买入/g, '关注').replace(/卖出/g, '退出观察').replace(/加仓/g, '增强观察').replace(/减仓/g, '降低风险观察').replace(/止损/g, '风险线').replace(/清仓/g, '退出观察').replace(/交易/g, '研究'); }
function statusLabel(value) { return ({ SENT: '已发送', FAILED: '失败', PENDING: '待发送', EXPIRED: '已失效' })[value] || value || '--'; }
function statusColor(value) { return value === 'SENT' ? 'green' : value === 'FAILED' ? 'red' : value === 'PENDING' ? 'orange' : 'default'; }
onMounted(load); onBeforeUnmount(() => clearInterval(timer));
</script>

<style scoped>
.notification-page{padding-bottom:18px}.notify-hero{padding:20px;border-radius:18px;background:linear-gradient(135deg,#1f2937 0%,#384151 58%,#b42330 100%);color:#fff;display:flex;align-items:flex-start;justify-content:space-between;gap:16px;box-shadow:0 14px 32px rgba(31,41,55,.16)}.eyebrow{color:rgba(255,255,255,.72);font-size:12px}.notify-hero h1{margin:5px 0 0;font-size:25px}.notify-hero p{margin:7px 0 0;color:rgba(255,255,255,.78);font-size:13px;line-height:1.55}.hero-badge{flex:none;padding:5px 11px;border-radius:999px;background:rgba(255,255,255,.16);font-size:12px}.hero-badge.on{background:#e4fff0;color:#127449}.hero-badge.off{background:#fff7e6;color:#ad6800}.status-rail{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:10px;margin-bottom:14px}.status-rail div{min-height:66px;padding:12px;border-radius:12px;display:flex;flex-direction:column;justify-content:center;background:#f6f8fa}.status-rail .wide{grid-column:span 2}.status-rail span{color:#7b828a;font-size:12px}.status-rail strong{margin-top:3px;overflow-wrap:anywhere}.button-grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:10px;margin-top:14px}.qr-wrap{display:flex;align-items:center;gap:16px}.qr-wrap img{width:min(42vw,220px);height:min(42vw,220px);object-fit:contain;border:1px solid #e8ecef;border-radius:12px}.qr-steps{display:flex;flex-direction:column;gap:9px;color:#58616b;font-size:13px}.qr-actions{margin-top:12px;display:grid;gap:8px}.preference-list{display:flex;flex-direction:column;gap:10px}.preference-row{min-height:72px;padding:12px;border:1px solid #edf0f2;border-radius:12px;background:#fafbfc;display:flex;align-items:center;justify-content:space-between;gap:12px}.preference-row.critical{border-color:#f2c9c9;background:#fff7f7}.preference-row div{min-width:0;display:flex;flex-direction:column}.preference-row span{margin-top:3px;color:#737c85;font-size:12px;line-height:1.45}.compact-list,.notification-list{border-top:1px solid #edf0f2}.compact-row{min-height:68px;padding:12px 0;border-bottom:1px solid #edf0f2;display:flex;align-items:center;justify-content:space-between;gap:12px}.compact-row div{min-width:0;display:flex;flex:1;flex-direction:column}.compact-row span,.notification-row>span{margin-top:4px;color:#737c85;font-size:12px}.notification-row{padding:16px 0;border-bottom:1px solid #edf0f2;display:flex;flex-direction:column}.notification-title{display:flex;align-items:flex-start;justify-content:space-between;gap:10px}.notification-title strong{min-width:0;line-height:1.5}.notification-row .ant-btn{margin-top:12px}.load-more{margin-top:12px}.silenced-mark{height:36px;margin-top:12px;border-radius:8px;background:#f1f3f5;color:#818a93;line-height:36px;text-align:center}.history-count{color:#8a929b;font-size:12px}.warning-note{margin-top:14px}@media(max-width:420px){.qr-wrap{align-items:flex-start;flex-direction:column}.button-grid{grid-template-columns:1fr}}
</style>