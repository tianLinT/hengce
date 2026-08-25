<template>
  <view class="page notification-page">
    <view class="notify-hero">
      <view>
        <text class="eyebrow">PushPlus 提醒</text>
        <text class="hero-title">持仓研究提醒</text>
        <text class="hero-note">微信接收自己的持仓观察、风险线和系统提示；页面研判不受开关影响。</text>
      </view>
      <view class="hero-badge" :class="status.enabledFlag ? 'on' : 'off'">{{ status.enabledFlag ? '已启用' : status.verifiedFlag ? '已验证' : '待绑定' }}</view>
    </view>

    <PageCard title="接收人状态" :note="statusText">
      <view class="status-rail">
        <view class="status-cell"><text>接收方式</text><strong>{{ status.owner ? '管理员本人' : status.bindingId ? 'PushPlus好友' : '未绑定' }}</strong></view>
        <view class="status-cell"><text>微信好友</text><strong>{{ status.friendName || '--' }}</strong></view>
        <view class="status-cell wide"><text>好友令牌</text><strong class="token">{{ status.owner ? '无需填写' : status.friendTokenMasked || '--' }}</strong></view>
        <view class="status-cell"><text>提醒状态</text><strong>{{ status.enabledFlag ? '已启用' : '未启用' }}</strong></view>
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

    <PageCard v-if="status.inviteStatus === 'PENDING' && status.qrCodeUrl" title="扫码成为好友" :note="'有效期至 ' + (status.inviteExpireTime || '--')">
      <view class="qr-layout">
        <image class="qr" :src="status.qrCodeUrl" mode="aspectFit" show-menu-by-longpress />
        <view class="qr-steps">
          <text>1. 使用微信扫码关注 PushPlus</text>
          <text>2. 成为管理员好友后返回本页</text>
          <text>3. 点击刷新状态并发送测试</text>
        </view>
      </view>
      <button class="secondary-button" @tap="load">我已扫码，刷新状态</button>
      <button class="link-button" @tap="cancelInvite">取消二维码</button>
    </PageCard>

    <PageCard title="提醒类型" note="建议保留风险线、退出观察等高风险提示" :flush="preferences.length > 0">
      <view v-if="preferences.length" class="preference-grid">
        <view v-for="item in preferences" :key="item.eventType" class="preference-row" :class="{ critical: item.severity === 'CRITICAL' }">
          <view class="row-main"><text class="name">{{ auditLabel(item.label) }}</text><text class="muted">{{ auditLabel(item.description) }}</text></view>
          <switch :checked="item.enabledFlag" color="#b42330" @change="togglePreference(item, $event.detail.value)" />
        </view>
      </view>
      <StateBlock v-else compact title="提醒类型加载中" />
    </PageCard>

    <PageCard title="今天暂不提醒" :note="silences.length ? '以下标的今天不再发送 PushPlus，明天自动恢复' : '可从最近通知中选择一个标的，静默到今天结束'" :flush="silences.length > 0">
      <view v-if="silences.length" class="silence-list">
        <view v-for="item in silences" :key="item.silenceId" class="row silence-row">
          <view class="row-main"><text class="name">{{ item.securityName || '未知标的' }}</text><text class="muted">{{ item.symbol || '--' }} · 今日结束后自动恢复</text></view>
          <button class="mini-button restore" @tap="restore(item)">恢复</button>
        </view>
      </view>
      <StateBlock v-else compact title="今天没有静默标的" description="如果某只标的反复提醒，可以在最近通知里设为今天暂不提醒。" />
    </PageCard>

    <PageCard title="最近通知" note="同一提示当天只推一次；提示变化或风险升级时仍会再次提醒" :flush="history.length > 0">
      <view v-if="history.length" class="history-list">
        <view v-for="item in history" :key="item.notificationId" class="notification-item">
          <view class="notification-head">
            <view class="row-main"><text class="name">{{ auditLabel(item.title || item.signalLabel || '持仓提醒') }}</text><text class="muted">{{ formatTime(item.sentTime || item.createTime) }}</text></view>
            <text class="status" :class="statusClass(item.status)">{{ statusLabel(item.status) }}</text>
          </view>
          <view class="notification-meta"><text>价格 {{ formatNumber(item.currentPrice) }}</text><text>{{ auditLabel(item.signalLabel || item.signalAction) || '--' }}</text></view>
          <button v-if="item.securityId && !isSilenced(item.securityId)" class="silence-button" @tap="silence(item)">今天不再提醒此标的</button>
          <view v-else-if="item.securityId" class="silenced-mark">今日已静默</view>
        </view>
      </view>
      <StateBlock v-else compact title="暂无持仓提醒记录" description="绑定并启用后，符合条件的持仓观察和风险提示会出现在这里。" />
    </PageCard>

    <text class="disclaimer">静默只影响 PushPlus 消息，不影响盘中研判计算和风险页面展示。风险线等高风险提示也会被静默，请谨慎使用。</text>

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
import StateBlock from '@/components/StateBlock.vue';
import { quantApi } from '@/api';
import { requireAuth } from '@/lib/session';
import { safeRun } from '@/lib/runtime-guard';

const status = reactive({});
const manual = reactive({ friendName: '', friendToken: '' });
const history = ref([]);
const silences = ref([]);
const preferences = ref([]);
const creating = ref(false);
const testing = ref(false);
const saving = ref(false);
const manualVisible = ref(false);
let timer;

const statusText = computed(() => status.enabledFlag ? '已绑定并启用' : status.verifiedFlag ? '已验证，当前暂停' : status.bindingId ? '已绑定，待测试' : status.inviteStatus === 'PENDING' ? '等待扫码' : '尚未开通');

function polling() {
  clearInterval(timer);
  if (status.inviteStatus === 'PENDING') timer = setInterval(() => safeRun(() => loadStatus(), '提醒绑定状态刷新失败'), 3000);
}

async function loadStatus() {
  Object.assign(status, (await quantApi.notificationSelf()).data || {});
  polling();
}

async function loadDashboard() {
  const [historyResult, silenceResult, preferenceResult] = await Promise.all([
    quantApi.notificationHistory(20),
    quantApi.notificationTodaySilences(),
    quantApi.notificationPreferences(),
  ]);
  history.value = historyResult.data || [];
  silences.value = silenceResult.data || [];
  preferences.value = preferenceResult.data || [];
}

async function load() {
  await Promise.all([loadStatus(), loadDashboard()]);
}

async function createInvite() {
  creating.value = true;
  try { Object.assign(status, (await quantApi.notificationInvite()).data || {}); polling(); }
  finally { creating.value = false; }
}

async function cancelInvite() { await safeRun(async () => { Object.assign(status, (await quantApi.notificationCancelInvite()).data || {}); polling(); }, '取消绑定邀请失败'); }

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

async function togglePreference(item, enabledFlag) {
  const previous = item.enabledFlag;
  item.enabledFlag = enabledFlag;
  try {
    const result = (await quantApi.notificationTogglePreference({ eventType: item.eventType, enabledFlag })).data;
    item.enabledFlag = result?.enabledFlag ?? enabledFlag;
    uni.showToast({ title: `${auditLabel(item.label)}已${item.enabledFlag ? '启用' : '暂停'}`, icon: 'none' });
  } catch (error) {
    item.enabledFlag = previous;
    await safeRun(Promise.reject(error), '提醒偏好切换失败');
  }
}
async function toggle() { await safeRun(async () => { await quantApi.notificationToggle(!status.enabledFlag); await loadStatus(); }, '提醒开关切换失败'); }

function unbind() {
  uni.showModal({ title: '解除持仓提醒绑定？', success: result => { if (result.confirm) safeRun(async () => { await quantApi.notificationUnbind(); await loadStatus(); }, '解除提醒绑定失败'); } });
}

function silence(item) {
  uni.showModal({
    title: '今天不再提醒？',
    content: '今天将不再推送该标的，包括降低风险观察和风险线等消息；明天自动恢复。',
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
function auditLabel(value) { return String(value || '').replace(/买入/g, '关注').replace(/卖出/g, '退出观察').replace(/加仓/g, '增强观察').replace(/减仓/g, '降低风险观察').replace(/止损/g, '风险线').replace(/清仓/g, '退出观察').replace(/交易/g, '研究'); }
function statusLabel(value) { return ({ SENT: '已发送', FAILED: '失败', PENDING: '待发送', EXPIRED: '已失效' })[value] || value || '--'; }
function statusClass(value) { return value === 'SENT' ? 'green' : value === 'FAILED' ? 'red' : value === 'PENDING' ? 'orange' : ''; }

onShow(() => { if (requireAuth()) safeRun(() => load(), '持仓提醒页面加载失败'); });
onHide(() => clearInterval(timer));
</script>

<style scoped>
.notification-page{padding-bottom:36rpx}.notify-hero{margin-bottom:18rpx;padding:30rpx 28rpx;border-radius:26rpx;background:linear-gradient(135deg,#1f2937 0%,#384151 58%,#b42330 100%);color:#fff;display:flex;align-items:flex-start;justify-content:space-between;gap:20rpx;box-shadow:0 16rpx 36rpx rgba(31,41,55,.16)}.eyebrow{display:block;color:rgba(255,255,255,.74);font-size:22rpx}.hero-title{display:block;margin-top:8rpx;font-size:38rpx;font-weight:800}.hero-note{display:block;margin-top:10rpx;color:rgba(255,255,255,.78);font-size:23rpx;line-height:1.55}.hero-badge{flex:none;padding:8rpx 18rpx;border-radius:999rpx;background:rgba(255,255,255,.16);font-size:22rpx}.hero-badge.on{background:#e4fff0;color:#127449}.hero-badge.off{background:#fff7e6;color:#ad6800}.status-rail{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:12rpx}.status-cell{min-height:102rpx;padding:18rpx;border-radius:16rpx;background:#f6f8fa;display:flex;flex-direction:column;justify-content:center}.status-cell.wide{grid-column:span 2}.status-cell text{color:#76818c;font-size:22rpx}.status-cell strong{margin-top:8rpx;color:#242a31;font-size:26rpx;overflow-wrap:anywhere}.notice{margin:18rpx 0 0;padding:16rpx;border-radius:14rpx;background:#fff7e8;color:#94620c;font-size:22rpx;display:block}.binding-actions{margin-top:18rpx;flex-wrap:wrap}.binding-actions button{min-width:210rpx}.token{font-size:24rpx}.qr-layout{display:flex;align-items:center;gap:22rpx}.qr{width:300rpx;height:300rpx;flex:none;border-radius:18rpx;background:#fff}.qr-steps{display:flex;flex-direction:column;gap:14rpx;color:#58616b;font-size:23rpx;line-height:1.45}.link-button{margin-top:10rpx;background:transparent;color:#777f88;font-size:24rpx}.preference-grid{padding:18rpx;display:grid;gap:14rpx;background:#fafbfc}.preference-row{min-height:112rpx;padding:20rpx;border:1rpx solid #edf0f2;border-radius:18rpx;background:#fff;display:flex;align-items:center;gap:20rpx}.preference-row.critical{border-color:#ffd0d0;background:#fff8f8}.preference-row .muted{margin-top:6rpx;line-height:1.45}.silence-row{min-height:92rpx}.mini-button{width:auto;min-width:108rpx;height:58rpx;margin:0;padding:0 20rpx;border-radius:10rpx;font-size:23rpx;line-height:58rpx}.restore{border:1rpx solid #cad1d8;background:#fff;color:#30373e}.notification-item{padding:22rpx 24rpx;border-bottom:1rpx solid #edf0f2}.notification-item:last-child{border-bottom:0}.notification-head{display:flex;align-items:flex-start;gap:14rpx}.notification-head .status{flex:none}.notification-meta{margin:15rpx 0;display:flex;justify-content:space-between;gap:18rpx;color:#626c76;font-size:22rpx}.silence-button{height:64rpx;margin:0;border:1rpx solid #d7dce1;border-radius:14rpx;background:#fff;color:#4f5963;font-size:23rpx;line-height:64rpx}.silenced-mark{height:64rpx;border-radius:14rpx;background:#f1f3f5;color:#8a929a;font-size:23rpx;line-height:64rpx;text-align:center}.disclaimer{display:block;margin:20rpx 4rpx 0;color:#8a929a;font-size:22rpx;line-height:1.55}
</style>