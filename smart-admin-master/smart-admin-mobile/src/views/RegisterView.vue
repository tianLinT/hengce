<template>
  <main class="register-page">
    <header class="page-head">
      <button type="button" @click="router.back()"><ArrowLeftOutlined /></button>
      <div><h1>申请注册</h1><p>管理员审核通过后才能登录量化系统</p></div>
    </header>

    <section v-if="submitted" class="result-panel">
      <CheckCircleOutlined class="result-icon" />
      <h2>申请已提交</h2><p>请保存申请编号，用于查询审核进度。</p>
      <div class="application-no"><span>申请编号</span><strong>{{ submitted.applicationNo }}</strong></div>
      <a-tag :color="statusMeta(submitted.status).color">{{ statusMeta(submitted.status).label }}</a-tag>
      <a-button type="primary" block size="large" @click="router.replace('/login')">返回登录</a-button>
    </section>

    <section v-else class="form-panel">
      <a-tabs v-model:activeKey="activeTab">
        <a-tab-pane key="apply" tab="提交申请">
          <a-form :model="form" :rules="rules" layout="vertical" @finish="submit">
            <a-form-item label="登录账号" name="loginName"><a-input v-model:value.trim="form.loginName" placeholder="3-30个字符" /></a-form-item>
            <a-form-item label="姓名" name="actualName"><a-input v-model:value.trim="form.actualName" placeholder="请输入姓名" /></a-form-item>
            <a-form-item label="手机号" name="phone"><a-input v-model:value.trim="form.phone" :disabled="!!resubmitApplicationNo" inputmode="tel" placeholder="用于审核和状态查询" /></a-form-item>
            <a-form-item label="邮箱（可选）" name="email"><a-input v-model:value.trim="form.email" inputmode="email" placeholder="用于后续找回账号" /></a-form-item>
            <a-form-item label="登录密码" name="password"><a-input-password v-model:value="form.password" placeholder="请设置登录密码" /></a-form-item>
            <a-form-item label="确认密码" name="confirmPassword"><a-input-password v-model:value="form.confirmPassword" placeholder="再次输入密码" /></a-form-item>
            <a-button type="primary" html-type="submit" block size="large" :loading="loading">提交注册申请</a-button>
          </a-form>
        </a-tab-pane>
        <a-tab-pane key="status" tab="查询进度">
          <a-form :model="statusForm" layout="vertical" @finish="queryStatus">
            <a-form-item label="申请编号" required><a-input v-model:value.trim="statusForm.applicationNo" placeholder="REG开头的申请编号" /></a-form-item>
            <a-form-item label="申请手机号" required><a-input v-model:value.trim="statusForm.phone" inputmode="tel" /></a-form-item>
            <a-button type="primary" html-type="submit" block size="large" :loading="statusLoading">查询审核进度</a-button>
          </a-form>
          <div v-if="statusResult" class="status-result">
            <a-tag :color="statusMeta(statusResult.status).color">{{ statusMeta(statusResult.status).label }}</a-tag>
            <h3>{{ statusResult.actualName }} · {{ statusResult.loginName }}</h3>
            <p v-if="statusResult.status === 'APPROVED'">账号已开通，可以返回登录。</p>
            <p v-else-if="statusResult.status === 'REJECTED'">驳回原因：{{ statusResult.reviewReason || '请联系管理员' }}</p>
            <a-button v-if="statusResult.status === 'REJECTED'" type="link" @click="startResubmit">修改资料并重新提交</a-button>
            <p v-else>申请正在等待管理员审核。</p>
          </div>
        </a-tab-pane>
      </a-tabs>
    </section>
    <p class="notice">注册只用于创建个人量化系统账号，不代表任何投资资格或收益承诺。</p>
  </main>
</template>

<script setup>
import { reactive, ref } from 'vue';
import { useRouter } from 'vue-router';
import { ArrowLeftOutlined, CheckCircleOutlined } from '@ant-design/icons-vue';
import { message } from 'ant-design-vue';
import { authApi } from '@/api';
import { encryptData } from '@/lib/crypto';

const router = useRouter(); const activeTab = ref('apply'); const loading = ref(false); const statusLoading = ref(false);
const submitted = ref(null); const statusResult = ref(null); const resubmitApplicationNo = ref('');
const form = reactive({ loginName: '', actualName: '', phone: '', email: '', password: '', confirmPassword: '', sourceType: 'H5' });
const statusForm = reactive({ applicationNo: '', phone: '' });
const rules = {
  loginName: [{ required: true, message: '请输入登录账号' }, { min: 3, max: 30, message: '账号需为3-30个字符' }],
  actualName: [{ required: true, message: '请输入姓名' }], phone: [{ required: true, pattern: /^1\d{10}$/, message: '请输入正确手机号' }],
  password: [{ required: true, message: '请设置登录密码' }],
  confirmPassword: [{ validator: (_rule, value) => value === form.password ? Promise.resolve() : Promise.reject('两次密码输入不一致') }],
};
const statusMap = { PENDING: { label: '待审核', color: 'orange' }, APPROVED: { label: '已通过', color: 'green' }, REJECTED: { label: '已驳回', color: 'red' }, CANCELLED: { label: '已取消', color: 'default' } };
const statusMeta = (status) => statusMap[status] || { label: status || '-', color: 'default' };
async function submit() {
  loading.value = true;
  try {
    const payload = { ...form, password: encryptData(form.password), confirmPassword: undefined };
    const response = resubmitApplicationNo.value
      ? await authApi.registerResubmit({ ...payload, applicationNo: resubmitApplicationNo.value })
      : await authApi.registerApply(payload);
    submitted.value = response.data; localStorage.setItem('hengce_registration', JSON.stringify(response.data)); message.success('注册申请已提交');
  } finally { loading.value = false; }
}
function startResubmit() {
  const item = statusResult.value;
  resubmitApplicationNo.value = item.applicationNo;
  Object.assign(form, { loginName: item.loginName, actualName: item.actualName, phone: item.phone, email: item.email || '', password: '', confirmPassword: '' });
  activeTab.value = 'apply';
  message.info('请修改资料并重新设置密码后提交');
}
async function queryStatus() {
  if (!statusForm.applicationNo || !statusForm.phone) return message.warning('请填写申请编号和手机号');
  statusLoading.value = true;
  try { statusResult.value = (await authApi.registerStatus({ ...statusForm })).data; } finally { statusLoading.value = false; }
}
</script>

<style scoped>
.register-page { min-height: 100vh; padding: calc(24px + env(safe-area-inset-top)) 18px 30px; background: #f3f5f7; }
.page-head { width: min(100%, 460px); margin: 0 auto 18px; display: flex; gap: 12px; align-items: center; }.page-head button { width: 40px; height: 40px; border: 0; border-radius: 6px; background: #fff; }.page-head h1 { margin: 0; font-size: 24px; }.page-head p { margin: 3px 0 0; color: #7c848d; font-size: 12px; }
.form-panel,.result-panel { width: min(100%, 460px); margin: auto; padding: 20px 18px; border-top: 4px solid #b42330; border-radius: 8px; background: #fff; box-shadow: 0 10px 28px rgba(35,42,50,.08); }
.result-panel { text-align: center; }.result-icon { font-size: 48px; color: #389e0d; }.result-panel h2 { margin: 14px 0 4px; }.result-panel > p { color: #777f89; }.application-no { margin: 22px 0 14px; padding: 14px; background: #f5f6f7; display: flex; flex-direction: column; gap: 5px; }.application-no span { color: #818992; font-size: 12px; }.application-no strong { font-size: 17px; word-break: break-all; }.result-panel .ant-btn { margin-top: 24px; }
.status-result { margin-top: 18px; padding: 16px; border-left: 3px solid #b42330; background: #f7f8f9; }.status-result h3 { margin: 10px 0 4px; }.status-result p { margin: 0; color: #666f78; }.notice { width: min(100%, 460px); margin: 18px auto 0; color: #8a929b; font-size: 11px; text-align: center; }
</style>

