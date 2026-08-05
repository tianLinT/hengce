<template>
  <main class="self-notification-page">
    <header class="page-head">
      <div><h1>我的持仓提醒</h1><p>加仓、减仓、卖出和风险信号将发送到绑定微信。</p></div>
      <a-tooltip title="刷新状态"><a-button :loading="loading" @click="load"><ReloadOutlined /></a-button></a-tooltip>
    </header>

    <section class="binding-panel">
      <div class="status-head">
        <div><span>当前状态</span><strong>{{ bindingStatusText }}</strong></div>
        <a-badge :status="status.enabledFlag ? 'success' : status.verifiedFlag ? 'processing' : 'default'" :text="status.enabledFlag ? '提醒已启用' : '提醒未启用'" />
      </div>
      <div class="status-grid">
        <div><span>接收方式</span><strong>{{ status.owner ? '管理员本人' : status.bindingId ? 'PushPlus好友' : '尚未绑定' }}</strong></div>
        <div><span>微信好友</span><strong>{{ status.friendName || '--' }}</strong></div>
        <div><span>好友令牌</span><strong>{{ status.owner ? '无需填写' : status.friendTokenMasked || '--' }}</strong></div>
        <div><span>最近测试</span><strong>{{ status.lastTestTime || '尚未测试' }}</strong></div>
      </div>
      <a-alert v-if="status.lastTestMessage" :type="status.lastTestStatus === 'SUCCESS' ? 'success' : 'warning'" show-icon :message="status.lastTestMessage" />
      <a-space class="actions" wrap>
        <a-button v-if="!status.owner && !status.bindingId" type="primary" :loading="creating" :disabled="!status.openApiAvailable" @click="createInvite"><QrcodeOutlined />生成微信二维码</a-button>
        <a-button v-if="status.bindingId" :loading="testing" @click="testBinding"><SendOutlined />发送测试并启用</a-button>
        <a-button v-if="status.bindingId && status.verifiedFlag" @click="toggle">{{ status.enabledFlag ? '暂停提醒' : '启用提醒' }}</a-button>
        <a-popconfirm v-if="status.bindingId && !status.owner" title="解除后将停止持仓提醒，确认继续？" @confirm="unbind"><a-button danger>解除绑定</a-button></a-popconfirm>
        <a-button v-if="!status.owner" @click="manualVisible = true"><KeyOutlined />手工绑定</a-button>
      </a-space>
      <a-alert v-if="!status.owner && !status.openApiAvailable" class="config-alert" type="warning" show-icon message="扫码绑定暂未配置，可先使用手工好友令牌绑定。" />
    </section>

    <section v-if="status.inviteStatus === 'PENDING' && status.qrCodeUrl" class="qr-panel">
      <div class="qr-copy"><span>待扫码</span><h2>使用微信扫描二维码</h2><p>有效期至 {{ status.inviteExpireTime }}</p></div>
      <img :src="status.qrCodeUrl" alt="PushPlus好友二维码" />
      <a-space><a-button @click="load">我已扫码，刷新状态</a-button><a-button danger type="text" @click="cancelInvite">取消二维码</a-button></a-space>
    </section>

    <section class="notification-workspace">
      <div class="panel-head"><div><h2>今天暂不提醒</h2><p>仅停止PushPlus消息，次日自动恢复。</p></div><a-tag color="default">{{ silences.length }} 个标的</a-tag></div>
      <div v-if="silences.length" class="silence-list">
        <div v-for="item in silences" :key="item.silenceId" class="silence-row">
          <div><strong>{{ item.securityName || '未知标的' }}</strong><span>{{ item.symbol || '--' }} · 今日结束后恢复</span></div>
          <a-button size="small" @click="restore(item)">恢复</a-button>
        </div>
      </div>
      <a-empty v-else :image="simpleImage" description="今天没有静默标的" />
    </section>

    <section class="notification-history">
      <div class="panel-head"><div><h2>最近通知</h2><p>同一动作当天只推一次；动作变化或风险升级时仍会提醒。</p></div><a-button :loading="dashboardLoading" @click="loadDashboard"><ReloadOutlined />刷新</a-button></div>
      <div v-if="history.length" class="history-list">
        <div v-for="item in history" :key="item.notificationId" class="history-row">
          <div class="history-main"><div class="history-title"><strong>{{ item.title || item.signalLabel || '持仓提醒' }}</strong><a-tag :color="statusColor(item.status)">{{ statusLabel(item.status) }}</a-tag></div><span>{{ formatTime(item.sentTime || item.createTime) }} · 价格 {{ formatNumber(item.currentPrice) }} · {{ item.signalLabel || item.signalAction || '--' }}</span></div>
          <a-button v-if="item.securityId && !isSilenced(item.securityId)" @click="silence(item)">今天不再提醒</a-button>
          <a-tag v-else-if="item.securityId">今日已静默</a-tag>
        </div>
      </div>
      <a-empty v-else :image="simpleImage" description="暂无持仓提醒记录" />
      <a-alert class="silence-warning" type="warning" show-icon message="静默也会屏蔽止损等高风险PushPlus消息，但不会停止盘中决策计算和风险页面展示。" />
    </section>

    <a-modal v-model:open="manualVisible" title="手工绑定好友令牌" :confirm-loading="saving" @ok="saveManual">
      <a-form layout="vertical">
        <a-form-item label="好友名称" required><a-input v-model:value.trim="manual.friendName" maxlength="50" /></a-form-item>
        <a-form-item label="好友令牌" required><a-input-password v-model:value.trim="manual.friendToken" maxlength="128" autocomplete="new-password" /></a-form-item>
      </a-form>
    </a-modal>
  </main>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue';
import { Empty, Modal, message } from 'ant-design-vue';
import { KeyOutlined, QrcodeOutlined, ReloadOutlined, SendOutlined } from '@ant-design/icons-vue';
import { quantNotificationApi } from '/@/api/business/quant/quant-notification-api';

const simpleImage = Empty.PRESENTED_IMAGE_SIMPLE;
const loading = ref(false), dashboardLoading = ref(false), creating = ref(false), testing = ref(false), saving = ref(false), manualVisible = ref(false);
const status = reactive({ owner: false, openApiAvailable: false });
const manual = reactive({ friendName: '', friendToken: '' });
const history = ref([]), silences = ref([]);
let pollTimer;
const bindingStatusText = computed(() => status.owner ? '管理员通道' : status.enabledFlag ? '已绑定并启用' : status.verifiedFlag ? '已验证，当前暂停' : status.bindingId ? '已绑定，待测试' : status.inviteStatus === 'PENDING' ? '等待扫码' : '未开通');

function schedulePoll() { clearInterval(pollTimer); if (status.inviteStatus === 'PENDING') pollTimer = setInterval(() => loadStatus(true), 3000); }
async function loadStatus(silent = false) { if (!silent) loading.value = true; try { Object.assign(status, (await quantNotificationApi.selfStatus()).data || {}); schedulePoll(); } finally { if (!silent) loading.value = false; } }
async function loadDashboard() { dashboardLoading.value = true; try { const [historyResult, silenceResult] = await Promise.all([quantNotificationApi.selfHistory(30), quantNotificationApi.todaySilences()]); history.value = historyResult.data || []; silences.value = silenceResult.data || []; } finally { dashboardLoading.value = false; } }
async function load() { await Promise.all([loadStatus(), loadDashboard()]); }
async function createInvite() { creating.value = true; try { Object.assign(status, (await quantNotificationApi.createSelfInvite()).data || {}); schedulePoll(); } finally { creating.value = false; } }
async function cancelInvite() { Object.assign(status, (await quantNotificationApi.cancelSelfInvite()).data || {}); schedulePoll(); }
async function saveManual() { if (!manual.friendName || !manual.friendToken) return message.warning('请完整填写好友名称和好友令牌'); saving.value = true; try { Object.assign(status, (await quantNotificationApi.saveSelfManual({ ...manual })).data || {}); manualVisible.value = false; manual.friendToken = ''; message.success('绑定已保存，请发送测试消息'); } finally { saving.value = false; } }
async function testBinding() { testing.value = true; try { const result = (await quantNotificationApi.testSelf()).data; result?.success ? message.success('测试成功，提醒已启用') : message.error(result?.providerMessage || '测试失败'); await loadStatus(true); } finally { testing.value = false; } }
async function toggle() { await quantNotificationApi.toggleSelf(!status.enabledFlag); message.success(status.enabledFlag ? '提醒已暂停' : '提醒已启用'); await loadStatus(true); }
async function unbind() { await quantNotificationApi.unbindSelf(); message.success('绑定已解除'); await loadStatus(true); }
function silence(item) { Modal.confirm({ title: '今天不再提醒此标的？', content: '今天将不再推送该标的，包括减仓和止损等风险消息；明天自动恢复。', okText: '暂不提醒', cancelText: '取消', onOk: async () => { await quantNotificationApi.silenceToday(item.notificationId); message.success('已静默至今日结束'); await loadDashboard(); } }); }
async function restore(item) { await quantNotificationApi.cancelTodaySilence(item.securityId); message.success('今日提醒已恢复'); await loadDashboard(); }
function isSilenced(securityId) { return silences.value.some(item => String(item.securityId) === String(securityId)); }
function formatTime(value) { return value ? String(value).replace('T', ' ').slice(0, 16) : '--'; }
function formatNumber(value) { const number = Number(value); return Number.isFinite(number) ? number.toFixed(2) : '--'; }
function statusLabel(value) { return ({ SENT: '已发送', FAILED: '失败', PENDING: '待发送', EXPIRED: '已失效' })[value] || value || '--'; }
function statusColor(value) { return value === 'SENT' ? 'green' : value === 'FAILED' ? 'red' : value === 'PENDING' ? 'orange' : 'default'; }
onMounted(load); onBeforeUnmount(() => clearInterval(pollTimer));
</script>

<style scoped lang="less">
.self-notification-page { min-height: 100%; padding: 20px 24px 36px; background: #f5f7f9; color: #20242a; }
.page-head { display: flex; align-items: flex-start; justify-content: space-between; margin-bottom: 16px; }.page-head h1 { margin: 0; font-size: 22px; letter-spacing: 0; }.page-head p { margin: 4px 0 0; color: #707780; }
.binding-panel,.qr-panel,.notification-workspace,.notification-history { padding: 20px; border: 1px solid #dfe5ea; background: #fff; }
.status-head,.panel-head { display:flex; align-items:center; justify-content:space-between; gap:16px; }.status-head div { display:flex; flex-direction:column; }.status-head span,.status-grid span { color:#707780; font-size:12px; }.status-head strong { font-size:20px; }
.status-grid { display:grid; grid-template-columns:repeat(4,minmax(0,1fr)); gap:1px; margin:18px 0; background:#edf0f3; border:1px solid #edf0f3; }.status-grid div { display:flex; min-height:74px; padding:13px 15px; flex-direction:column; justify-content:center; background:#fff; }.status-grid strong { margin-top:4px; overflow-wrap:anywhere; }
.actions { margin-top:18px; }.config-alert { margin-top:16px; }.qr-panel { display:flex; align-items:center; gap:28px; margin-top:16px; }.qr-panel img { width:220px; height:220px; object-fit:contain; border:1px solid #edf0f3; }.qr-copy { flex:1; }.qr-copy span { color:#b42330; font-weight:600; }.qr-copy h2 { margin:5px 0; font-size:18px; }.qr-copy p { color:#707780; }
.notification-workspace,.notification-history { margin-top:16px; }.panel-head h2 { margin:0; font-size:17px; }.panel-head p { margin:4px 0 0; color:#707780; }.silence-list,.history-list { margin-top:16px; border-top:1px solid #edf0f3; }
.silence-row,.history-row { min-height:68px; padding:12px 0; border-bottom:1px solid #edf0f3; display:flex; align-items:center; justify-content:space-between; gap:18px; }.silence-row div,.history-main { min-width:0; display:flex; flex:1; flex-direction:column; }.silence-row span,.history-main > span { margin-top:4px; color:#707780; font-size:12px; }.history-title { display:flex; align-items:center; gap:10px; }.history-title strong { overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }.silence-warning { margin-top:16px; }
@media(max-width:900px){.status-grid{grid-template-columns:repeat(2,minmax(0,1fr))}.qr-panel{align-items:flex-start;flex-direction:column}.history-row{align-items:flex-start;flex-direction:column}.history-title{align-items:flex-start;flex-direction:column}}
</style>
