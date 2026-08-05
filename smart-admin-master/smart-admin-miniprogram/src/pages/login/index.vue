<template>
  <view class="login-page">
    <view v-if="bootstrapping" class="startup-panel">
      <view class="startup-status"><view class="startup-spinner" /><text>正在进入系统</text></view>
    </view>
    <template v-else>
      <view class="login-card">
        <text class="login-title">安全登录</text><text class="login-note">绑定一次后，可通过微信身份直接进入系统</text>

        <button class="wechat-button" :loading="quickLoading" @tap="wechatLogin(false)">微信快捷登录</button>
      <view class="divider"><text>或使用账号</text></view>

      <view class="form-item"><text class="form-label">登录账号</text><input v-model.trim="form.loginName" class="input" placeholder="请输入登录账号" /></view>
      <view class="form-item"><text class="form-label">登录密码</text><input v-model="form.password" class="input" password placeholder="请输入登录密码" /></view>
      <view v-if="captchaEnabled && !bindTicket" class="form-item"><text class="form-label">图形验证码</text><view class="captcha-row"><input v-model.trim="form.captchaCode" class="input" placeholder="验证码" /><image v-if="captchaImage" :src="captchaImage" mode="aspectFill" @tap="loadCaptcha" /><button v-else class="secondary-button" @tap="loadCaptcha">刷新</button></view></view>
      <view v-if="bindTicket" class="bind-tip"><text>当前微信尚未绑定</text><text>输入一次现有账号密码即可完成绑定</text></view>
      <button class="account-button" :loading="loading" @tap="submit">{{ bindTicket ? '绑定已有账号并登录' : '账号密码登录' }}</button>
      <button class="register-link" @tap="goRegister">没有账号？申请注册</button>
      </view>
      <text class="disclaimer">仅用于个人研究与策略验证，不构成投资建议</text>
    </template>
  </view>
</template>

<script setup>
import { reactive, ref } from 'vue';
import { onLoad } from '@dcloudio/uni-app';
import { authApi } from '@/api';
import { encryptData } from '@/lib/crypto';
import { setLogin, token } from '@/lib/session';

const loading = ref(false); const quickLoading = ref(false); const bootstrapping = ref(true); const bindTicket = ref('');
const captchaEnabled = String(import.meta.env.VITE_LOGIN_CAPTCHA_ENABLED || 'false').toLowerCase() !== 'false';
const captchaImage = ref('');
const form = reactive({ loginName: '', password: '', captchaCode: captchaEnabled ? '' : 'LOCAL_DEV', captchaUuid: captchaEnabled ? '' : 'LOCAL_DEV', loginDevice: 5 });

function enter(loginResult, silent = false) {
  setLogin(loginResult || {});
  if (silent) return uni.switchTab({ url: '/pages/home/index' });
  uni.showToast({ title: '登录成功', icon: 'success' });
  setTimeout(() => uni.switchTab({ url: '/pages/home/index' }), 250);
}
async function loadCaptcha() {
  if (!captchaEnabled) return;
  try { const response = await authApi.captcha(); captchaImage.value = response.data?.captchaBase64Image || ''; form.captchaUuid = response.data?.captchaUuid || ''; }
  catch { captchaImage.value = ''; }
}
async function wechatLogin(silent = false) {
  quickLoading.value = true;
  try {
    const wxResult = await new Promise((resolve, reject) => uni.login({ provider: 'weixin', success: resolve, fail: reject }));
    const session = (await authApi.weixinSession({ code: wxResult.code })).data || {};
    if (session.loginFlag && session.loginResult) return enter(session.loginResult, silent);
    bindTicket.value = session.bindTicket || '';
    uni.showToast({ title: '首次使用，请绑定账号或申请注册', icon: 'none', duration: 2600 });
  } catch {
    if (captchaEnabled) await loadCaptcha();
  } finally {
    quickLoading.value = false;
    bootstrapping.value = false;
  }
}
async function submit() {
  if (!form.loginName || !form.password) return uni.showToast({ title: '请输入登录账号和密码', icon: 'none' });
  if (!bindTicket.value && captchaEnabled && !form.captchaCode) return uni.showToast({ title: '请输入图形验证码', icon: 'none' });
  loading.value = true;
  try {
    if (bindTicket.value) {
      const result = await authApi.weixinBindPassword({ bindTicket: bindTicket.value, loginName: form.loginName, password: encryptData(form.password) });
      return enter(result.data);
    }
    const result = await authApi.login({ ...form, password: encryptData(form.password) }); enter(result.data);
  } catch {
    if (!bindTicket.value && captchaEnabled) { form.captchaCode = ''; await loadCaptcha(); }
  } finally { loading.value = false; }
}
function goRegister() {
  const query = bindTicket.value ? `?bindTicket=${encodeURIComponent(bindTicket.value)}` : '';
  uni.navigateTo({ url: `/pages/register/index${query}` });
}
onLoad(() => {
  if (token()) return uni.switchTab({ url: '/pages/home/index' });
  wechatLogin(true);
});
</script>

<style scoped>
.login-page { min-height: 100vh; box-sizing: border-box; padding: 120rpx 36rpx 44rpx; display: flex; flex-direction: column; justify-content: center; gap: 32rpx; }
.startup-panel { display: flex; flex-direction: column; align-items: center; justify-content: center; }

.startup-status { margin-top: 28rpx; display: flex; align-items: center; gap: 14rpx; color: #7b838c; font-size: 24rpx; }
.startup-spinner { width: 26rpx; height: 26rpx; border: 4rpx solid #d9dde1; border-top-color: #b42330; border-radius: 50%; animation: startup-spin .8s linear infinite; }
@keyframes startup-spin { to { transform: rotate(360deg); } }
.login-card { padding: 38rpx 30rpx 30rpx; border-top: 8rpx solid #b42330; border-radius: 14rpx; background: #fff; box-shadow: 0 20rpx 60rpx rgba(35,42,50,.1); }.login-title { display: block; font-size: 34rpx; font-weight: 700; }.login-note { margin: 8rpx 0 28rpx; color: #8b939c; font-size: 22rpx; display: block; }
.wechat-button,.account-button { height: 84rpx; border-radius: 8rpx; font-size: 28rpx; line-height: 84rpx; }.wechat-button { color: #fff; background: #167b45; }.wechat-button::before { content: '微信'; margin-right: 12rpx; font-weight: 700; }.account-button { color: #b42330; border: 2rpx solid #b42330; background: #fff; }
.divider { height: 62rpx; display: flex; align-items: center; color: #9aa1a9; font-size: 21rpx; }.divider::before,.divider::after { content: ''; height: 1rpx; flex: 1; background: #e5e8eb; }.divider text { margin: 0 18rpx; }
.captcha-row { display: grid; grid-template-columns: minmax(0,1fr) 210rpx; gap: 12rpx; }.captcha-row image,.captcha-row button { width: 210rpx; height: 76rpx; margin: 0; }.bind-tip { margin: 0 0 22rpx; padding: 18rpx; border-left: 6rpx solid #167b45; background: #f0f8f3; display: flex; flex-direction: column; gap: 6rpx; }.bind-tip text:first-child { font-weight: 700; }.bind-tip text:last-child { color: #637168; font-size: 22rpx; }
.register-link { margin: 20rpx auto 0; padding: 0; color: #b42330; background: transparent; font-size: 25rpx; line-height: 48rpx; }.register-link::after { border: 0; }.disclaimer { color: #8b929b; font-size: 21rpx; text-align: center; }
</style>
