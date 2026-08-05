<template>
  <view class="page stack">
    <view class="section-intro">
      <text class="title">持仓提醒</text>
      <text class="note">微信接收自己的持仓交易与风险信号</text>
    </view>

    <PageCard title="我的绑定" :note="statusText">
      <view class="metric-grid">
        <view class="metric"><text class="metric-label">接收方式</text><text class="metric-value">{{ status.owner ? '管理员本人' : status.bindingId ? 'PushPlus好友' : '未绑定' }}</text></view>
        <view class="metric"><text class="metric-label">微信好友</text><text class="metric-value">{{ status.friendName || '--' }}</text></view>
        <view class="metric"><text class="metric-label">好友令牌</text><text class="metric-value token">{{ status.owner ? '无需填写' : status.friendTokenMasked || '--' }}</text></view>
        <view class="metric"><text class="metric-label">提醒状态</text><text class="metric-value">{{ status.enabledFlag ? '已启用' : '未启用' }}</text></view>
      </view>
      <text v-if="status.lastTestMessage" class="notice">{{ status.lastTestMessage }}</text>
      <view class="button-row binding-actions">
        <button v-if="!status.owner && !status.bindingId" class="primary-button" :disabled="!status.openApiAvailable" :loading="creating" @tap="createInvite">生成二维码</button>
        <button v-if="status.bindingId" class="primary-button" :loading="testing" @tap="test">测试并启用</button>
        <button v-if="status.bindingId && status.verifiedFlag" class="secondary-button" @tap="toggle">{{ status.enabledFlag ? '暂停提醒' : '启用提醒' }}</button>
        <button v-if="!status.owner" class="secondary-button" @tap="manualVisible = true">手工绑定</button>
      </view>
      <button v-if="status.bindingId && !status.owner" class="danger-button" @tap="unbind">解除绑定</button>
    </PageCard>

    <PageCard v-if="status.inviteStatus === 'PENDING' && status.qrCodeUrl" title="等待扫码" :note="'有效期至 ' + (status.inviteExpireTime || '--')">
      <image class="qr" :src="status.qrCodeUrl" mode="aspectFit" show-menu-by-longpress />
      <button class="secondary-button" @tap="load">我已扫码，刷新状态</button>
      <button class="link-button" @tap="cancelInvite">取消二维码</button>
    </PageCard>

    <PageCard title="今天暂不提醒" :note="silences.length ? '以下标的今天不再发送PushPlus，明天自动恢复' : '可从最近通知中选择一个标的，静默至今天结束'" :flush="silences.length > 0">
      <view v-if="silences.length" class="silence-list">
        <view v-for="item in silences" :key="item.silenceId" class="row silence-row">
          <view class="row-main"><text class="name">{{ item.securityName || '未知标的' }}</text><text class="muted">{{ item.symbol || '--' }} · 今日结束后自动恢复</text></view>
          <button class="mini-button restore" @tap="restore(item)">恢复</button>
        </view>
      </view>
      <view v-else class="empty compact-empty">今天没有静默标的</view>
    </PageCard>

    <PageCard title="最近通知" note="同一动作当天只推一次；动作变化或风险升级时仍会再次提醒" :flush="history.length > 0">
      <view v-if="history.length" class="history-list">
        <view v-for="item in history" :key="item.notificationId" class="notification-item">
          <view class="notification-head">
            <view class="row-main"><text class="name">{{ item.title || item.signalLabel || '持仓提醒' }}</text><text class="muted">{{ formatTime(item.sentTime || item.createTime) }}</text></view>
            <text class="status" :class="statusClass(item.status)">{{ statusLabel(item.status) }}</text>
          </view>
          <view class="notification-meta"><text>价格 {{ formatNumber(item.currentPrice) }}</text><text>{{ item.signalLabel || item.signalAction || '--' }}</text></view>
          <button v-if="item.securityId && !isSilenced(item.securityId)" class="silence-button" @tap="silence(item)">今天不再提醒此标的</button>
          <view v-else-if="item.securityId" class="silenced-mark">今日已静默</view>
        </view>
      </view>
      <view v-else class="empty compact-empty">暂无持仓提醒记录</view>
    </PageCard>

    <text class="disclaimer">静默只影响PushPlus消息，不影响盘中决策计算和风险页面展示。止损等高风险信号也会被静默，请谨慎使用。</text>

    <view v-if="manualVisible" class="overlay" @tap.self="manualVisible = false">
      <view class="sheet">
        <view class="sheet-head"><text>手工绑定好友令牌</text><text @tap="manualVisible = false">关闭</text></view>
        <view class="form-item"><text class="form-label">好友名称</text><input v-model.trim="manual.friendName" class="input" maxlength="50" /></view>
        <view class="form-item"><text class="form-label">好友令牌</text><input v-model.trim="manual.friendToken" class="input" password maxlength="128" /></view>
        <button class="primary-button" :loading="saving" @tap="saveManual">保存绑定</button>
      </view>
    </view>
  </view>
</template>

<script setup>
import { computed, reactive, ref } from 'vue';
import { onHide, onShow } from '@dcloudio/uni-app';
import PageCard from '@/components/PageCard.vue';
import { quantApi } from '@/api';
import { requireAuth } from '@/lib/session';

const status = reactive({});
const manual = reactive({ friendName: '', friendToken: '' });
const history = ref([]);
const silences = ref([]);
const creating = ref(false);
const testing = ref(false);
const saving = ref(false);
const manualVisible = ref(false);
let timer;

const statusText = computed(() => status.enabledFlag ? '已绑定并启用' : status.verifiedFlag ? '已验证，当前暂停' : status.bindingId ? '已绑定，待测试' : status.inviteStatus === 'PENDING' ? '等待扫码' : '尚未开通');

function polling() {
  clearInterval(timer);
  if (status.inviteStatus === 'PENDING') timer = setInterval(loadStatus, 3000);
}

async function loadStatus() {
  Object.assign(status, (await quantApi.notificationSelf()).data || {});
  polling();
}

async function loadDashboard() {
  const [historyResult, silenceResult] = await Promise.all([
    quantApi.notificationHistory(20),
    quantApi.notificationTodaySilences(),
  ]);
  history.value = historyResult.data || [];
  silences.value = silenceResult.data || [];
}

async function load() {
  await Promise.all([loadStatus(), loadDashboard()]);
}

async function createInvite() {
  creating.value = true;
  try { Object.assign(status, (await quantApi.notificationInvite()).data || {}); polling(); }
  finally { creating.value = false; }
}

async function cancelInvite() { Object.assign(status, (await quantApi.notificationCancelInvite()).data || {}); polling(); }

async function saveManual() {
  if (!manual.friendName || !manual.friendToken) return uni.showToast({ title: '请完整填写', icon: 'none' });
  saving.value = true;
  try {
    Object.assign(status, (await quantApi.notificationManual({ ...manual })).data || {});
    manualVisible.value = false;
    manual.friendToken = '';
    uni.showToast({ title: '请发送测试', icon: 'none' });
  } finally { saving.value = false; }
}

async function test() {
  testing.value = true;
  try {
    const result = (await quantApi.notificationTest()).data;
    uni.showToast({ title: result?.success ? '测试成功，已启用' : result?.providerMessage || '测试失败', icon: result?.success ? 'success' : 'none' });
    await loadStatus();
  } finally { testing.value = false; }
}

async function toggle() { await quantApi.notificationToggle(!status.enabledFlag); await loadStatus(); }

function unbind() {
  uni.showModal({ title: '解除持仓提醒绑定？', success: async result => { if (result.confirm) { await quantApi.notificationUnbind(); await loadStatus(); } } });
}

function silence(item) {
  uni.showModal({
    title: '今天不再提醒？',
    content: '今天将不再推送该标的，包括减仓和止损等风险消息；明天自动恢复。',
    confirmText: '暂不提醒',
    success: async result => {
      if (!result.confirm) return;
      await quantApi.notificationSilenceToday(item.notificationId);
      uni.showToast({ title: '已静默至今日结束', icon: 'none' });
      await loadDashboard();
    },
  });
}

async function restore(item) {
  await quantApi.notificationCancelTodaySilence(item.securityId);
  uni.showToast({ title: '今日提醒已恢复', icon: 'success' });
  await loadDashboard();
}

function isSilenced(securityId) { return silences.value.some(item => String(item.securityId) === String(securityId)); }
function formatTime(value) { return value ? String(value).replace('T', ' ').slice(0, 16) : '--'; }
function formatNumber(value) { const number = Number(value); return Number.isFinite(number) ? number.toFixed(2) : '--'; }
function statusLabel(value) { return ({ SENT: '已发送', FAILED: '失败', PENDING: '待发送', EXPIRED: '已失效' })[value] || value || '--'; }
function statusClass(value) { return value === 'SENT' ? 'green' : value === 'FAILED' ? 'red' : value === 'PENDING' ? 'orange' : ''; }

onShow(() => { if (requireAuth()) load(); });
onHide(() => clearInterval(timer));
</script>

<style scoped>
.notice { margin: 18rpx 0; padding: 16rpx; border-radius: 10rpx; background: #fff7e8; color: #94620c; font-size: 22rpx; display: block; }
.binding-actions { margin-top: 18rpx; flex-wrap: wrap; }
.binding-actions button { min-width: 210rpx; }
.token { font-size: 24rpx; overflow-wrap: anywhere; }
.qr { width: 360rpx; height: 360rpx; margin: 0 auto 20rpx; display: block; }
.link-button { margin-top: 10rpx; background: transparent; color: #777f88; font-size: 24rpx; }
.compact-empty { padding: 40rpx 20rpx; }
.silence-row { min-height: 92rpx; }
.mini-button { width: auto; min-width: 108rpx; height: 58rpx; margin: 0; padding: 0 20rpx; border-radius: 10rpx; font-size: 23rpx; line-height: 58rpx; }
.restore { border: 1rpx solid #cad1d8; background: #fff; color: #30373e; }
.notification-item { padding: 22rpx 24rpx; border-bottom: 1rpx solid #edf0f2; }
.notification-item:last-child { border-bottom: 0; }
.notification-head { display: flex; align-items: flex-start; gap: 14rpx; }
.notification-head .status { flex: none; }
.notification-meta { margin: 15rpx 0; display: flex; justify-content: space-between; gap: 18rpx; color: #626c76; font-size: 22rpx; }
.silence-button { height: 64rpx; margin: 0; border: 1rpx solid #d7dce1; border-radius: 10rpx; background: #fff; color: #4f5963; font-size: 23rpx; line-height: 64rpx; }
.silenced-mark { height: 64rpx; border-radius: 10rpx; background: #f1f3f5; color: #8a929a; font-size: 23rpx; line-height: 64rpx; text-align: center; }
</style>
