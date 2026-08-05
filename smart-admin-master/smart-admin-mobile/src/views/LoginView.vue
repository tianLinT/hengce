<template>
  <main class="login-page">
    <section class="login-brand">
      <img src="/logo.svg" alt="衡策量化" />
      <div><h1>衡策量化</h1><p>A股与基金量化决策移动工作台</p></div>
    </section>
    <section class="login-panel">
      <header><span>账户登录</span><small>连接你的私有量化后台</small></header>
      <a-form ref="formRef" :model="form" :rules="rules" layout="vertical" @finish="submit">
        <a-form-item label="登录账号" name="loginName"><a-input v-model:value.trim="form.loginName" size="large" autocomplete="username" placeholder="请输入登录账号"><template #prefix><UserOutlined /></template></a-input></a-form-item>
        <a-form-item label="登录密码" name="password"><a-input-password v-model:value="form.password" size="large" autocomplete="current-password" placeholder="请输入登录密码"><template #prefix><LockOutlined /></template></a-input-password></a-form-item>
        <a-form-item label="图形验证码" name="captchaCode">
          <div class="captcha-row"><a-input v-model:value.trim="form.captchaCode" size="large" inputmode="text" placeholder="验证码" /><button type="button" @click="loadCaptcha"><img v-if="captchaImage" :src="captchaImage" alt="点击刷新验证码" /><ReloadOutlined v-else /></button></div>
        </a-form-item>
        <a-button type="primary" html-type="submit" size="large" block :loading="loading">登录移动工作台</a-button>
        <div class="register-entry"><span>还没有系统账号？</span><a-button type="link" @click="router.push('/register')">申请注册</a-button></div>
      </a-form>
    </section>
    <p class="login-foot">仅用于个人研究与策略验证，不构成投资建议</p>
  </main>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue';
import { useRouter } from 'vue-router';
import { LockOutlined, ReloadOutlined, UserOutlined } from '@ant-design/icons-vue';
import { message } from 'ant-design-vue';
import { authApi } from '@/api';
import { encryptData } from '@/lib/crypto';
import { useSessionStore } from '@/stores/session';

const router = useRouter();
const session = useSessionStore();
const formRef = ref();
const loading = ref(false);
const captchaImage = ref('');
const form = reactive({ loginName: '', password: '', captchaCode: '', captchaUuid: '', loginDevice: 3 });
const rules = {
  loginName: [{ required: true, message: '请输入登录账号' }],
  password: [{ required: true, message: '请输入登录密码' }],
  captchaCode: [{ required: true, message: '请输入图形验证码' }],
};

async function loadCaptcha() {
  try {
    const response = await authApi.captcha();
    captchaImage.value = response.data?.captchaBase64Image || '';
    form.captchaUuid = response.data?.captchaUuid || '';
  } catch { captchaImage.value = ''; }
}
async function submit() {
  loading.value = true;
  try {
    const response = await authApi.login({ ...form, password: encryptData(form.password) });
    session.setLogin(response.data || {});
    message.success('登录成功');
    router.replace('/home');
  } catch {
    form.captchaCode = '';
    await loadCaptcha();
  } finally { loading.value = false; }
}
onMounted(loadCaptcha);
</script>

<style scoped>
.login-page { min-height: 100vh; padding: calc(42px + env(safe-area-inset-top)) 20px 28px; background: #f4f6f8; display: flex; flex-direction: column; justify-content: center; }
.login-brand { margin: 0 auto 28px; width: min(100%, 420px); display: flex; align-items: center; gap: 15px; }
.login-brand img { width: 64px; height: 64px; object-fit: contain; }
.login-brand h1 { margin: 0; color: #20242a; font-size: 29px; line-height: 1.2; letter-spacing: 0; }
.login-brand p { margin: 6px 0 0; color: #747c85; font-size: 13px; }
.login-panel { width: min(100%, 420px); margin: 0 auto; padding: 22px 18px 20px; border-top: 4px solid #b42330; border-radius: 8px; background: #fff; box-shadow: 0 12px 34px rgba(35, 42, 50, .1); }
.login-panel > header { margin-bottom: 20px; display: flex; flex-direction: column; }
.login-panel > header span { font-size: 19px; font-weight: 700; }
.login-panel > header small { margin-top: 4px; color: #8a929c; }
.captcha-row { display: grid; grid-template-columns: minmax(0, 1fr) 118px; gap: 8px; }
.captcha-row button { height: 40px; padding: 0; overflow: hidden; border: 1px solid #d9d9d9; border-radius: 6px; background: #f7f8f9; display: grid; place-items: center; }
.captcha-row img { width: 100%; height: 100%; object-fit: cover; }
.register-entry { margin-top: 12px; display: flex; justify-content: center; align-items: center; color: #7b838c; font-size: 13px; }
.register-entry .ant-btn { padding: 0 5px; }
.login-foot { margin: 22px auto 0; color: #8b929b; font-size: 11px; text-align: center; }
</style>
