<template>
  <main class="notification-page">
    <header class="page-head">
      <div>
        <h1>消息提醒</h1>
        <p>按系统用户隔离现有持仓，通过管理员的 PushPlus 账号定向发送。</p>
      </div>
      <a-space wrap>
        <a-tooltip title="刷新"><a-button :loading="loading" @click="loadAll"><ReloadOutlined /></a-button></a-tooltip>
        <a-button v-privilege="'quant:decision:analyze'" :loading="scanning" @click="scanCurrent"><RadarChartOutlined />扫描我的持仓</a-button>
        <a-button type="primary" v-privilege="'quant:notification:manage'" @click="openCreate"><UserAddOutlined />绑定用户</a-button>
      </a-space>
    </header>

    <a-alert
      type="info"
      show-icon
      message="管理员本人不需要好友令牌；普通用户需先在 PushPlus 成为管理员好友，再录入该用户对应的好友令牌。测试成功且启用后才会进入定时扫描。"
    />
    <a-alert v-if="loadError" class="load-error" type="warning" show-icon closable :message="loadError" @close="loadError = ''">
      <template #action><a-button size="small" @click="loadAll">重新加载</a-button></template>
    </a-alert>

    <section class="summary-strip">
      <div><span>接收人</span><strong>{{ bindings.length }}</strong><small>系统用户一对一绑定</small></div>
      <div><span>已启用</span><strong>{{ enabledCount }}</strong><small>停用后立即停止新推送和重试</small></div>
      <div><span>已验证</span><strong>{{ verifiedCount }}</strong><small>好友令牌测试成功</small></div>
      <div><span>管理员今日推送</span><strong>{{ status.currentUserSentToday || 0 }}</strong><small>{{ channelText }}</small></div>
    </section>

    <section class="content-band">
      <div class="section-head">
        <div><h2>用户接收关系</h2><p>好友令牌仅显示脱敏值，修改时留空会保留原令牌。</p></div>
      </div>
      <a-table size="small" row-key="bindingId" :loading="loading" :columns="columns" :data-source="bindings" :pagination="false" :scroll="{ x: 1220 }">
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'user'">
            <div class="user-cell"><strong>{{ record.actualName || record.loginName }}</strong><span>{{ record.loginName }} · ID {{ record.employeeId }}</span></div>
          </template>
          <template v-else-if="column.dataIndex === 'recipientType'">
            <a-tag :color="record.recipientType === 'OWNER' ? 'blue' : 'cyan'">{{ record.recipientType === 'OWNER' ? '管理员本人' : 'PushPlus好友' }}</a-tag>
          </template>
          <template v-else-if="column.dataIndex === 'friendTokenMasked'">{{ record.recipientType === 'OWNER' ? '无需填写' : record.friendTokenMasked }}</template>
          <template v-else-if="column.dataIndex === 'verifiedFlag'">
            <a-badge :status="record.verifiedFlag ? 'success' : 'warning'" :text="record.verifiedFlag ? '已验证' : '待测试'" />
          </template>
          <template v-else-if="column.dataIndex === 'enabledFlag'">
            <a-switch
              :checked="record.enabledFlag"
              :disabled="record.recipientType === 'OWNER' || !record.verifiedFlag"
              v-privilege="'quant:notification:manage'"
              @change="(checked) => toggle(record, checked)"
            />
          </template>
          <template v-else-if="column.dataIndex === 'lastTest'">
            <div class="test-cell">
              <span>{{ record.lastTestTime || '尚未测试' }}</span>
              <small v-if="record.lastTestMessage" :title="record.lastTestMessage">{{ record.lastTestMessage }}</small>
            </div>
          </template>
          <template v-else-if="column.dataIndex === 'action'">
            <a-space size="small">
              <a-button type="link" size="small" v-privilege="'quant:notification:manage'" :loading="testingId === record.bindingId" @click="test(record)">测试</a-button>
              <a-button type="link" size="small" v-privilege="'quant:notification:manage'" @click="openEdit(record)">编辑</a-button>
              <a-popconfirm v-if="record.recipientType !== 'OWNER'" title="删除后该用户将不再收到提醒，确认删除？" @confirm="remove(record)">
                <a-button type="link" danger size="small" v-privilege="'quant:notification:manage'">删除</a-button>
              </a-popconfirm>
            </a-space>
          </template>
        </template>
      </a-table>
    </section>

    <section class="content-band">
      <div class="section-head"><div><h2>我的最近推送</h2><p>这里只展示当前管理员自己的通知审计，不会显示其他用户的持仓内容。</p></div></div>
      <a-table size="small" row-key="notificationId" :loading="loading" :columns="historyColumns" :data-source="history" :pagination="{ pageSize: 10, hideOnSinglePage: true }" :scroll="{ x: 960 }">
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'status'"><a-tag :color="statusColor(record.status)">{{ statusName(record.status) }}</a-tag></template>
          <template v-else-if="column.dataIndex === 'signalAction'"><a-tag :color="actionColor(record.signalAction)">{{ record.signalLabel || record.signalAction }}</a-tag></template>
          <template v-else-if="column.dataIndex === 'currentPrice'">{{ number(record.currentPrice) }}</template>
        </template>
      </a-table>
    </section>

    <a-modal v-model:open="editorVisible" :title="form.bindingId ? '编辑接收关系' : '绑定系统用户'" width="600px" :confirm-loading="saving" @ok="save">
      <a-form :model="form" :label-col="{ span: 7 }">
        <a-form-item label="系统用户" required>
          <a-select
            v-model:value="form.employeeId"
            show-search
            option-filter-prop="label"
            :disabled="Boolean(form.bindingId)"
            :options="availableEmployeeOptions"
            placeholder="选择需要接收自己持仓提醒的用户"
          />
        </a-form-item>
        <a-form-item label="接收方式">
          <a-input :value="isOwnerForm ? '管理员本人（直接发送，不传好友令牌）' : 'PushPlus好友（通过好友令牌定向）'" disabled />
        </a-form-item>
        <template v-if="!isOwnerForm">
          <a-form-item label="好友备注名" required><a-input v-model:value="form.friendName" maxlength="50" placeholder="例如：张三" /></a-form-item>
          <a-form-item label="好友令牌" :required="!form.bindingId">
            <a-input-password v-model:value="form.friendToken" maxlength="128" :placeholder="form.bindingId ? '留空保留原令牌' : '从PushPlus好友列表复制好友令牌'" autocomplete="new-password" />
          </a-form-item>
        </template>
        <a-form-item label="启用提醒"><a-switch v-model:checked="form.enabledFlag" /><span class="form-tip"> 新好友仍需测试成功才会扫描</span></a-form-item>
        <a-form-item label="备注"><a-textarea v-model:value="form.remark" :rows="3" maxlength="500" /></a-form-item>
      </a-form>
    </a-modal>
  </main>
</template>

<script setup>
  import { computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, reactive, ref } from 'vue';
  import { message } from 'ant-design-vue';
  import { RadarChartOutlined, ReloadOutlined, UserAddOutlined } from '@ant-design/icons-vue';
  import { quantNotificationApi } from '/@/api/business/quant/quant-notification-api';
  import { smartSentry } from '/@/lib/smart-sentry';

  const loading = ref(false); const saving = ref(false); const scanning = ref(false); const testingId = ref(null);
  const loadError = ref('');
  const editorVisible = ref(false); const bindings = ref([]); const employees = ref([]); const history = ref([]);
  const status = reactive({ memberConfigured: false, freeConfigured: false, currentUserSentToday: 0 });
  const defaults = () => ({ bindingId: null, employeeId: null, friendName: '', friendToken: '', enabledFlag: true, remark: '' });
  const form = reactive(defaults());
  let pageActive = false;
  let loadRequestVersion = 0;
  const enabledCount = computed(() => bindings.value.filter((item) => item.enabledFlag).length);
  const verifiedCount = computed(() => bindings.value.filter((item) => item.verifiedFlag).length);
  const selectedEmployee = computed(() => employees.value.find((item) => item.employeeId === form.employeeId));
  const isOwnerForm = computed(() => selectedEmployee.value?.administratorFlag && form.employeeId === bindings.value.find((item) => item.recipientType === 'OWNER')?.employeeId);
  const availableEmployeeOptions = computed(() => employees.value
    .filter((item) => !item.bound || item.employeeId === form.employeeId)
    .map((item) => ({ value: item.employeeId, label: `${item.actualName || item.loginName} (${item.loginName})${item.administratorFlag ? ' · 管理员' : ''}` })));
  const channelText = computed(() => status.memberConfigured ? '管理员会员通道已配置' : status.freeConfigured ? '仅免费备用通道' : '发送Token未配置');
  const columns = [
    { title: '系统用户', dataIndex: 'user', width: 180 }, { title: '接收方式', dataIndex: 'recipientType', width: 125 },
    { title: '好友名称', dataIndex: 'friendName', width: 130 }, { title: '好友令牌', dataIndex: 'friendTokenMasked', width: 175 },
    { title: '验证', dataIndex: 'verifiedFlag', width: 95 }, { title: '启用', dataIndex: 'enabledFlag', width: 75 },
    { title: '最近测试', dataIndex: 'lastTest', width: 240 }, { title: '备注', dataIndex: 'remark', width: 180, ellipsis: true },
    { title: '操作', dataIndex: 'action', width: 175, fixed: 'right' },
  ];
  const historyColumns = [
    { title: '时间', dataIndex: 'createTime', width: 170 }, { title: '接收人', dataIndex: 'recipientMask', width: 150 },
    { title: '信号', dataIndex: 'signalAction', width: 120 }, { title: '价格', dataIndex: 'currentPrice', width: 90 },
    { title: '标题', dataIndex: 'title', width: 300, ellipsis: true }, { title: '通道', dataIndex: 'channelProfile', width: 90 },
    { title: '状态', dataIndex: 'status', width: 90 }, { title: '返回说明', dataIndex: 'providerMessage', width: 220, ellipsis: true },
  ];

  async function loadAll() {
    const requestVersion = ++loadRequestVersion;
    loading.value = true;
    loadError.value = '';
    try {
      const [bindingResult, employeeResult, statusResult, historyResult] = await Promise.all([
        quantNotificationApi.listBindings(), quantNotificationApi.employeeOptions(), quantNotificationApi.status(), quantNotificationApi.history(),
      ]);
      if (requestVersion !== loadRequestVersion) return;
      bindings.value = bindingResult.data || []; employees.value = employeeResult.data || []; history.value = historyResult.data || [];
      Object.assign(status, statusResult.data || {});
    } catch (error) {
      if (requestVersion !== loadRequestVersion) return;
      loadError.value = '消息提醒数据加载失败，已保留当前绑定和通知记录。';
      smartSentry.captureError(error);
    } finally {
      if (requestVersion === loadRequestVersion) loading.value = false;
    }
  }
  function openCreate() { Object.assign(form, defaults()); editorVisible.value = true; }
  function openEdit(record) { Object.assign(form, { bindingId: record.bindingId, employeeId: record.employeeId, friendName: record.friendName || '', friendToken: '', enabledFlag: record.enabledFlag, remark: record.remark || '' }); editorVisible.value = true; }
  async function save() {
    if (!form.employeeId) return message.warning('请选择系统用户');
    if (!isOwnerForm.value && !form.friendName.trim()) return message.warning('请填写好友备注名');
    if (!isOwnerForm.value && !form.bindingId && !form.friendToken.trim()) return message.warning('请填写PushPlus好友令牌');
    saving.value = true;
    try { await quantNotificationApi.saveBinding({ ...form }); editorVisible.value = false; message.success('接收关系已保存，请执行测试'); await loadAll(); }
    finally { saving.value = false; }
  }
  async function test(record) {
    testingId.value = record.bindingId;
    try { const result = (await quantNotificationApi.testBinding(record.bindingId)).data; result?.success ? message.success('测试消息发送成功') : message.error(result?.providerMessage || '测试失败'); await loadAll(); }
    finally { testingId.value = null; }
  }
  async function toggle(record, checked) { await quantNotificationApi.toggleBinding({ bindingId: record.bindingId, enabledFlag: checked }); message.success(checked ? '提醒已启用' : '提醒已停用'); await loadAll(); }
  async function remove(record) { await quantNotificationApi.removeBinding(record.bindingId); message.success('好友绑定已删除'); await loadAll(); }
  async function scanCurrent() { scanning.value = true; try { const result = (await quantNotificationApi.scanCurrent()).data; message.info(result?.message || '扫描完成'); await loadAll(); } finally { scanning.value = false; } }
  function statusName(value) { return ({ PENDING: '待发送', SENT: '已发送', FAILED: '失败', EXPIRED: '已失效' })[value] || value; }
  function statusColor(value) { return ({ PENDING: 'processing', SENT: 'success', FAILED: 'error', EXPIRED: 'default' })[value] || 'default'; }
  function actionColor(value) { return ['ADD', 'BUY'].includes(value) ? 'red' : ['REDUCE', 'SELL', 'EXIT'].includes(value) ? 'green' : 'orange'; }
  function number(value) { return value == null ? '--' : Number(value).toFixed(3); }
  function deactivatePage() { pageActive = false; loadRequestVersion += 1; loading.value = false; }
  onMounted(() => { pageActive = true; loadAll(); });
  onActivated(() => { if (!pageActive) { pageActive = true; loadAll(); } });
  onDeactivated(deactivatePage);
  onBeforeUnmount(deactivatePage);
</script>

<style scoped lang="less">
  .notification-page { min-height: 100%; padding: 20px 24px 36px; background: #f5f7f9; color: #20242a; }
  .page-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 20px; margin-bottom: 16px; }
  .page-head h1, .section-head h2 { margin: 0; letter-spacing: 0; } .page-head h1 { font-size: 22px; } .section-head h2 { font-size: 17px; }
  .page-head p, .section-head p { margin: 4px 0 0; color: #707780; }
  .summary-strip { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); margin-top: 16px; border: 1px solid #dfe5ea; background: #fff; }
  .load-error { margin-top: 10px; }
  .summary-strip > div { min-height: 92px; padding: 15px 18px; display: flex; flex-direction: column; justify-content: center; border-right: 1px solid #edf0f3; }
  .summary-strip > div:last-child { border-right: 0; } .summary-strip span { color: #707780; font-size: 12px; } .summary-strip strong { margin: 3px 0; font-size: 20px; } .summary-strip small { color: #8b9199; }
  .content-band { margin-top: 16px; padding: 18px; border: 1px solid #dfe5ea; background: #fff; } .section-head { margin-bottom: 14px; }
  .user-cell, .test-cell { display: flex; flex-direction: column; min-width: 0; } .user-cell span, .test-cell small { color: #8b9199; font-size: 12px; }
  .test-cell small { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; } .form-tip { margin-left: 8px; color: #8b9199; font-size: 12px; }
  @media (max-width: 900px) { .page-head { flex-direction: column; } .summary-strip { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
</style>
