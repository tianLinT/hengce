<template>
  <view class="page-shell register-page">
    <view v-if="submitted" class="result-card">
      <text class="result-mark">✓</text><text class="result-title">申请已提交</text>
      <text class="muted">管理员审核通过后，微信快捷登录将自动生效。</text>
      <view class="application-no"><text>申请编号</text><text selectable>{{ submitted.applicationNo }}</text></view>
      <text class="status pending">待审核</text>
      <button class="primary-button" @tap="backLogin">返回登录</button>
    </view>
    <view v-else class="form-card">
      <text class="page-title">申请注册</text><text class="page-note">提交资料后由管理员人工审核</text>
      <view class="form-item"><text class="form-label">登录账号</text><input v-model.trim="form.loginName" class="input" placeholder="3-30个字符" /></view>
      <view class="form-item"><text class="form-label">姓名</text><input v-model.trim="form.actualName" class="input" placeholder="请输入姓名" /></view>
      <view class="form-item"><text class="form-label">手机号</text><input v-model.trim="form.phone" class="input" :disabled="!!resubmitApplicationNo" type="number" maxlength="11" placeholder="用于审核和状态查询" /></view>
      <view class="form-item"><text class="form-label">邮箱（可选）</text><input v-model.trim="form.email" class="input" placeholder="用于后续找回账号" /></view>
      <view class="form-item"><text class="form-label">登录密码</text><input v-model="form.password" class="input" password placeholder="请设置登录密码" /></view>
      <view class="form-item"><text class="form-label">确认密码</text><input v-model="form.confirmPassword" class="input" password placeholder="再次输入密码" /></view>
      <view class="bind-note"><text>微信身份</text><text>{{ bindTicket ? '已获取，审核通过后自动绑定' : '正在获取...' }}</text></view>
      <button class="primary-button" :loading="loading" :disabled="!bindTicket" @tap="submit">提交注册申请</button>
    </view>
    <text class="disclaimer">OpenID 仅用于小程序快捷登录，不会用于投资交易。</text>
  </view>
</template>

<script setup>
import { reactive, ref } from 'vue';
import { onLoad } from '@dcloudio/uni-app';
import { authApi } from '@/api';
import { encryptData } from '@/lib/crypto';
import { setLogin } from '@/lib/session';
import { go, relaunch, HOME_URL, LOGIN_URL } from '@/lib/navigation';

const loading = ref(false); const bindTicket = ref(''); const submitted = ref(null); const resubmitApplicationNo = ref('');
const form = reactive({ loginName: '', actualName: '', phone: '', email: '', password: '', confirmPassword: '', sourceType: 'WEIXIN_MP' });
async function acquireTicket() {
  try {
    const login = await new Promise((resolve, reject) => uni.login({ provider: 'weixin', success: resolve, fail: reject }));
    const result = (await authApi.weixinSession({ code: login.code })).data || {};
    if (result.loginFlag) { setLogin(result.loginResult || {}); return go(HOME_URL); }
    bindTicket.value = result.bindTicket || '';
  } catch { uni.showToast({ title: '微信身份获取失败，请返回重试', icon: 'none' }); }
}
async function submit() {
  if (!form.loginName || !form.actualName || !/^1\d{10}$/.test(form.phone) || !form.password) return uni.showToast({ title: '请完整填写必填信息', icon: 'none' });
  if (form.password !== form.confirmPassword) return uni.showToast({ title: '两次密码输入不一致', icon: 'none' });
  if (!bindTicket.value) return acquireTicket();
  loading.value = true;
  try {
    const payload = { ...form, password: encryptData(form.password), confirmPassword: undefined, bindTicket: bindTicket.value };
    const result = resubmitApplicationNo.value
      ? await authApi.registerResubmit({ ...payload, applicationNo: resubmitApplicationNo.value })
      : await authApi.registerApply(payload);
    submitted.value = result.data; uni.setStorageSync('hengce_registration', result.data);
  } finally { loading.value = false; }
}
function backLogin() { relaunch(LOGIN_URL); }
async function restoreApplication() {
  const saved = uni.getStorageSync('hengce_registration');
  if (!saved?.applicationNo || !saved?.phone) return;
  try {
    const latest = (await authApi.registerStatus({ applicationNo: saved.applicationNo, phone: saved.phone })).data;
    uni.setStorageSync('hengce_registration', latest);
    if (latest.status === 'PENDING') submitted.value = latest;
    if (latest.status === 'REJECTED') {
      resubmitApplicationNo.value = latest.applicationNo;
      Object.assign(form, { loginName: latest.loginName, actualName: latest.actualName, phone: latest.phone, email: latest.email || '' });
      uni.showToast({ title: `上次申请被驳回：${latest.reviewReason || '请修改后重试'}`, icon: 'none', duration: 3000 });
    }
  } catch { /* 可继续提交新申请 */ }
}
onLoad(async (options) => {
  bindTicket.value = options.bindTicket || '';
  await restoreApplication();
  if (!submitted.value && !bindTicket.value) acquireTicket();
});
</script>

<style scoped>
.register-page { min-height: 100vh; padding: 36rpx 28rpx; box-sizing: border-box; }.form-card,.result-card { padding: 36rpx 30rpx; border-top: 8rpx solid #b42330; border-radius: 14rpx; background: #fff; box-shadow: 0 18rpx 48rpx rgba(35,42,50,.08); }.page-title,.result-title { display: block; font-size: 38rpx; font-weight: 800; }.page-note { display: block; margin: 8rpx 0 30rpx; color: #828a93; font-size: 24rpx; }.bind-note { margin: 16rpx 0 24rpx; padding: 20rpx; background: #f4f6f8; display: flex; justify-content: space-between; color: #68717a; font-size: 24rpx; }.result-card { margin-top: 160rpx; text-align: center; }.result-mark { width: 96rpx; height: 96rpx; margin: auto; border-radius: 50%; background: #389e0d; color: #fff; font-size: 64rpx; line-height: 96rpx; display: block; }.result-title { margin-top: 24rpx; }.muted { margin-top: 12rpx; color: #7c858e; font-size: 24rpx; display: block; }.application-no { margin: 32rpx 0 20rpx; padding: 24rpx; background: #f5f6f7; display: flex; flex-direction: column; gap: 8rpx; }.application-no text:first-child { color: #848c95; font-size: 22rpx; }.application-no text:last-child { font-weight: 700; }.status { display: inline-block; padding: 8rpx 18rpx; border-radius: 6rpx; }.pending { color: #ad6800; background: #fff7e6; }.result-card .primary-button { margin-top: 36rpx; }.disclaimer { margin: 28rpx auto 0; color: #8a929a; text-align: center; font-size: 21rpx; display: block; }
</style>
