<template>
  <a-modal :open="visible" title="设置员工密码" ok-text="保存" cancel-text="取消" :confirm-loading="saving" @ok="save" @cancel="close">
    <a-form ref="formRef" :model="form" :rules="rules" :label-col="{ span: 6 }">
      <a-form-item label="登录账号"><span>{{ loginName }}</span></a-form-item>
      <a-form-item label="新密码" name="newPassword">
        <a-input-password v-model:value.trim="form.newPassword" placeholder="请输入新密码" autocomplete="new-password" />
      </a-form-item>
      <a-form-item label="确认密码" name="confirmPassword">
        <a-input-password v-model:value.trim="form.confirmPassword" placeholder="请再次输入新密码" autocomplete="new-password" />
      </a-form-item>
    </a-form>
  </a-modal>
</template>

<script setup>
  import { reactive, ref } from 'vue';
  import { message } from 'ant-design-vue';
  import { employeeApi } from '/@/api/system/employee-api';
  import { smartSentry } from '/@/lib/smart-sentry';

  const visible = ref(false);
  const saving = ref(false);
  const formRef = ref();
  const loginName = ref('');
  const form = reactive({ employeeId: undefined, newPassword: '', confirmPassword: '' });
  const validateConfirmPassword = async (_rule, value) => {
    if (!value) throw new Error('请再次输入新密码');
    if (value !== form.newPassword) throw new Error('两次输入的密码不一致');
  };
  const rules = {
    newPassword: [{ required: true, message: '请输入新密码' }, { min: 6, message: '密码不能少于 6 位' }],
    confirmPassword: [{ validator: validateConfirmPassword, trigger: 'change' }],
  };

  function showModal(employeeId, account) {
    Object.assign(form, { employeeId, newPassword: '', confirmPassword: '' });
    loginName.value = account;
    visible.value = true;
  }
  function close() {
    visible.value = false;
    formRef.value?.clearValidate();
  }
  async function save() {
    try {
      await formRef.value.validate();
      saving.value = true;
      await employeeApi.setPassword({ employeeId: form.employeeId, newPassword: form.newPassword });
      message.success('密码保存成功');
      close();
    } catch (error) {
      if (!error?.errorFields) smartSentry.captureError(error);
    } finally {
      saving.value = false;
    }
  }
  defineExpose({ showModal });
</script>
