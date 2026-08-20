<template>
  <div class="page-stack">
    <div class="page-intro"><h1>持仓提醒</h1><p>微信接收自己的持仓交易与风险信号</p></div>
    <PageSection title="我的绑定" :description="statusText">
      <div class="status-list"><div><span>接收方式</span><strong>{{ status.owner ? '管理员本人' : status.bindingId ? 'PushPlus好友' : '未绑定' }}</strong></div><div><span>微信好友</span><strong>{{ status.friendName || '--' }}</strong></div><div><span>令牌</span><strong>{{ status.owner ? '无需填写' : status.friendTokenMasked || '--' }}</strong></div><div><span>提醒</span><strong>{{ status.enabledFlag ? '已启用' : '未启用' }}</strong></div></div>
      <a-alert v-if="status.lastTestMessage" :type="status.lastTestStatus === 'SUCCESS' ? 'success' : 'warning'" show-icon :message="status.lastTestMessage" />
      <div class="button-grid"><a-button v-if="!status.owner && !status.bindingId" type="primary" :disabled="!status.openApiAvailable" :loading="creating" @click="createInvite">生成微信二维码</a-button><a-button v-if="status.bindingId" :loading="testing" @click="test">测试并启用</a-button><a-button v-if="status.bindingId && status.verifiedFlag" @click="toggle">{{ status.enabledFlag ? '暂停提醒' : '启用提醒' }}</a-button><a-button v-if="!status.owner" @click="manualVisible = true">手工绑定</a-button><a-button v-if="status.bindingId && !status.owner" danger @click="unbind">解除绑定</a-button></div>
    </PageSection>
    <PageSection v-if="status.inviteStatus === 'PENDING' && status.qrCodeUrl" title="等待扫码" :description="'有效期至 ' + (status.inviteExpireTime || '--')"><div class="qr-wrap"><img :src="status.qrCodeUrl" alt="PushPlus好友二维码"/><a-button block @click="load">我已扫码，刷新状态</a-button><a-button block danger type="text" @click="cancelInvite">取消二维码</a-button></div></PageSection>
    <PageSection title="提醒类型开关" description="可以暂停某类PushPlus推送，止损和退出建议保持开启">
      <div v-if="preferences.length" class="preference-list"><div v-for="item in preferences" :key="item.eventType" class="preference-row" :class="{ critical: item.severity === 'CRITICAL' }"><div><strong>{{ item.label }}</strong><span>{{ item.description }}</span></div><a-switch :checked="item.enabledFlag" :loading="preferenceSaving === item.eventType" checked-children="开" un-checked-children="关" @change="checked => togglePreference(item, checked)" /></div></div>
      <a-alert class="warning-note" type="info" show-icon message="关闭某类提醒只影响PushPlus消息，不影响盘中决策和页面风险展示。" />
    </PageSection>

    <PageSection title="今天暂不提醒" :description="silences.length ? '以下标的今天不再发送PushPlus，明天自动恢复' : '可从最近通知中选择标的'">
      <div v-if="silences.length" class="compact-list"><div v-for="item in silences" :key="item.silenceId" class="compact-row"><div><strong>{{ item.securityName || '未知标的' }}</strong><span>{{ item.symbol || '--' }} · 今日结束后恢复</span></div><a-button size="small" @click="restore(item)">恢复</a-button></div></div>
      <a-empty v-else :image="simpleImage" description="今天没有静默标的" />
    </PageSection>

    <PageSection title="最近通知" description="同一动作当天只推一次；动作变化或风险升级时仍会提醒">
      <div v-if="history.length" class="notification-list"><div v-for="item in history" :key="item.notificationId" class="notification-row"><div class="notification-title"><strong>{{ item.title || item.signalLabel || '持仓提醒' }}</strong><a-tag :color="statusColor(item.status)">{{ statusLabel(item.status) }}</a-tag></div><span>{{ formatTime(item.sentTime || item.createTime) }} · 价格 {{ formatNumber(item.currentPrice) }}</span><span>{{ item.signalLabel || item.signalAction || '--' }}</span><a-button v-if="item.securityId && !isSilenced(item.securityId)" block @click="silence(item)">今天不再提醒此标的</a-button><div v-else-if="item.securityId" class="silenced-mark">今日已静默</div></div></div>
      <a-empty v-else :image="simpleImage" description="暂无持仓提醒记录" />
      <a-alert class="warning-note" type="warning" show-icon message="静默也会屏蔽止损等高风险PushPlus消息，但不会停止盘中决策计算。" />
    </PageSection>

    <a-modal v-model:open="manualVisible" title="手工绑定好友令牌" :confirm-loading="saving" @ok="saveManual"><a-form layout="vertical"><a-form-item label="好友名称"><a-input v-model:value.trim="manual.friendName" maxlength="50"/></a-form-item><a-form-item label="好友令牌"><a-input-password v-model:value.trim="manual.friendToken" maxlength="128"/></a-form-item></a-form></a-modal>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue';
import { Empty, message, Modal } from 'ant-design-vue';
import PageSection from '@/components/PageSection.vue';
import { quantApi } from '@/api';

const simpleImage = Empty.PRESENTED_IMAGE_SIMPLE;
const status = reactive({}), manual = reactive({ friendName: '', friendToken: '' });
const history = ref([]), silences = ref([]), preferences = ref([]);
const creating = ref(false), testing = ref(false), saving = ref(false), manualVisible = ref(false), preferenceSaving = ref(null);
let timer;
const statusText = computed(() => status.enabledFlag ? '已绑定并启用' : status.verifiedFlag ? '已验证，当前暂停' : status.bindingId ? '已绑定，待测试' : status.inviteStatus === 'PENDING' ? '等待扫码' : '尚未开通');
function polling() { clearInterval(timer); if (status.inviteStatus === 'PENDING') timer = setInterval(loadStatus, 3000); }
async function loadStatus() { Object.assign(status, (await quantApi.notificationSelf()).data || {}); polling(); }
async function loadDashboard() { const [historyResult, silenceResult, preferenceResult] = await Promise.all([quantApi.notificationHistory(20), quantApi.notificationTodaySilences(), quantApi.notificationPreferences()]); history.value = historyResult.data || []; silences.value = silenceResult.data || []; preferences.value = preferenceResult.data || []; }
async function load() { await Promise.all([loadStatus(), loadDashboard()]); }
async function createInvite() { creating.value = true; try { Object.assign(status, (await quantApi.notificationInvite()).data || {}); polling(); } finally { creating.value = false; } }
async function cancelInvite() { Object.assign(status, (await quantApi.notificationCancelInvite()).data || {}); polling(); }
async function saveManual() { if (!manual.friendName || !manual.friendToken) return message.warning('请完整填写'); saving.value = true; try { Object.assign(status, (await quantApi.notificationManual({ ...manual })).data || {}); manualVisible.value = false; manual.friendToken = ''; message.success('绑定已保存，请测试'); } finally { saving.value = false; } }
async function test() { testing.value = true; try { const result = (await quantApi.notificationTest()).data; result?.success ? message.success('测试成功，提醒已启用') : message.error(result?.providerMessage || '测试失败'); await loadStatus(); } finally { testing.value = false; } }
async function togglePreference(item, enabledFlag) { preferenceSaving.value = item.eventType; try { const result = (await quantApi.notificationTogglePreference({ eventType: item.eventType, enabledFlag })).data; item.enabledFlag = result?.enabledFlag ?? enabledFlag; message.success(`${item.label}已${item.enabledFlag ? '启用' : '暂停'}`); } finally { preferenceSaving.value = null; } }
async function toggle() { await quantApi.notificationToggle(!status.enabledFlag); await loadStatus(); }
function unbind() { Modal.confirm({ title: '解除持仓提醒绑定？', onOk: async () => { await quantApi.notificationUnbind(); await loadStatus(); } }); }
function silence(item) { Modal.confirm({ title: '今天不再提醒此标的？', content: '今天将不再推送该标的，包括减仓和止损等风险消息；明天自动恢复。', okText: '暂不提醒', onOk: async () => { await quantApi.notificationSilenceToday(item.notificationId); message.success('已静默至今日结束'); await loadDashboard(); } }); }
async function restore(item) { await quantApi.notificationCancelTodaySilence(item.securityId); message.success('今日提醒已恢复'); await loadDashboard(); }
function isSilenced(securityId) { return silences.value.some(item => String(item.securityId) === String(securityId)); }
function formatTime(value) { return value ? String(value).replace('T', ' ').slice(0, 16) : '--'; }
function formatNumber(value) { const number = Number(value); return Number.isFinite(number) ? number.toFixed(2) : '--'; }
function statusLabel(value) { return ({ SENT: '已发送', FAILED: '失败', PENDING: '待发送', EXPIRED: '已失效' })[value] || value || '--'; }
function statusColor(value) { return value === 'SENT' ? 'green' : value === 'FAILED' ? 'red' : value === 'PENDING' ? 'orange' : 'default'; }
onMounted(load); onBeforeUnmount(() => clearInterval(timer));
</script>

<style scoped>
.status-list{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:1px;margin-bottom:14px;background:#e8ecef;border:1px solid #e8ecef}.status-list div{min-height:68px;padding:12px;display:flex;flex-direction:column;justify-content:center;background:#fff}.status-list span{color:#7b828a;font-size:12px}.status-list strong{margin-top:3px;overflow-wrap:anywhere}.button-grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:10px;margin-top:14px}.qr-wrap{display:flex;align-items:center;flex-direction:column;gap:10px}.qr-wrap img{width:min(72vw,280px);height:min(72vw,280px);object-fit:contain;border:1px solid #e8ecef}.preference-list{display:flex;flex-direction:column;gap:10px}.preference-row{min-height:72px;padding:12px;border:1px solid #edf0f2;border-radius:8px;background:#fafbfc;display:flex;align-items:center;justify-content:space-between;gap:12px}.preference-row.critical{border-color:#f2c9c9;background:#fff7f7}.preference-row div{min-width:0;display:flex;flex-direction:column}.preference-row span{margin-top:3px;color:#737c85;font-size:12px;line-height:1.45}.compact-list,.notification-list{border-top:1px solid #edf0f2}.compact-row{min-height:68px;padding:12px 0;border-bottom:1px solid #edf0f2;display:flex;align-items:center;justify-content:space-between;gap:12px}.compact-row div{min-width:0;display:flex;flex:1;flex-direction:column}.compact-row span,.notification-row>span{margin-top:4px;color:#737c85;font-size:12px}.notification-row{padding:16px 0;border-bottom:1px solid #edf0f2;display:flex;flex-direction:column}.notification-title{display:flex;align-items:flex-start;justify-content:space-between;gap:10px}.notification-title strong{min-width:0;line-height:1.5}.notification-row .ant-btn{margin-top:12px}.silenced-mark{height:36px;margin-top:12px;border-radius:6px;background:#f1f3f5;color:#818a93;line-height:36px;text-align:center}.warning-note{margin-top:14px}
</style>
