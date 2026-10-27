<template>
  <main class="self-notification-page">
    <header class="page-head">
      <div>
        <h1>我的持仓提醒</h1>
        <p>增强观察、降低风险观察、退出观察和风险提示将发送到绑定微信。</p>
      </div>
      <a-tooltip title="刷新状态"><a-button :loading="loading" @click="load"><ReloadOutlined /></a-button></a-tooltip>
    </header>

    <section class="notify-console">
      <div class="console-copy">
        <span>PushPlus 通道</span>
        <h2>{{ bindingStatusText }}</h2>
        <p>用于接收持仓研究提醒、风险线和系统消息；关闭提醒只影响消息触达，不影响页面研判。</p>
      </div>
      <div class="console-status" :class="status.enabledFlag ? 'enabled' : 'disabled'">
        <strong>{{ status.enabledFlag ? 'ON' : 'OFF' }}</strong>
        <span>{{ status.enabledFlag ? '提醒已启用' : status.verifiedFlag ? '已验证未启用' : '等待绑定' }}</span>
      </div>
    </section>

    <section class="binding-panel panel-card">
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

    <section v-if="status.inviteStatus === 'PENDING' && status.qrCodeUrl" class="qr-panel panel-card">
      <div class="qr-copy"><span>待扫码</span><h2>使用微信扫描二维码</h2><p>有效期至 {{ status.inviteExpireTime }}</p><ol><li>扫码关注 PushPlus</li><li>成为管理员好友</li><li>返回本页刷新并测试</li></ol></div>
      <img :src="status.qrCodeUrl" alt="PushPlus好友二维码" />
      <a-space><a-button @click="load">我已扫码，刷新状态</a-button><a-button danger type="text" @click="cancelInvite">取消二维码</a-button></a-space>
    </section>

    <section class="notification-preference panel-card">
      <div class="panel-head"><div><h2>提醒类型</h2><p>可以暂停某类提醒；风险线和退出观察建议保持开启。</p></div><a-tag color="blue">默认全开</a-tag></div>
      <div v-if="preferences.length" class="preference-grid">
        <div v-for="item in preferences" :key="item.eventType" class="preference-row" :class="{ critical: item.severity === 'CRITICAL' }">
          <div><strong>{{ auditLabel(item.label) }}</strong><span>{{ auditLabel(item.description) }}</span></div>
          <a-switch :checked="item.enabledFlag" :loading="preferenceSaving === item.eventType" checked-children="开" un-checked-children="关" @change="checked => togglePreference(item, checked)" />
        </div>
      </div>
      <QuantState v-else compact title="提醒类型加载中" />
      <a-alert class="preference-note" type="info" show-icon message="关闭某类提醒只影响 PushPlus 推送，不影响盘中研判、页面风险展示和历史记录。" />
    </section>

    <section v-if="status.owner" class="ops-panel panel-card">
      <div class="panel-head">
        <div><h2>管理员运营概览</h2><p>最近 {{ opsOverview.windowHours || 24 }} 小时 PushPlus 发送质量、用户绑定和失败原因。</p></div>
        <a-button :loading="opsLoading" @click="loadOpsOverview"><ReloadOutlined />刷新运营数据</a-button>
      </div>
      <div class="ops-grid">
        <div class="ops-card"><span>发送成功率</span><strong>{{ formatPct(opsOverview.successRatePct) }}</strong><em>{{ opsOverview.sentCount || 0 }} 成功 / {{ opsOverview.failedCount || 0 }} 失败</em></div>
        <div class="ops-card"><span>待重试</span><strong>{{ opsOverview.pendingRetryCount || 0 }}</strong><em>临时失败会进入重试队列</em></div>
        <div class="ops-card"><span>接收人</span><strong>{{ opsOverview.enabledBindingCount || 0 }}/{{ opsOverview.bindingCount || 0 }}</strong><em>{{ opsOverview.verifiedBindingCount || 0 }} 个已验证</em></div>
        <div class="ops-card"><span>总通知</span><strong>{{ opsOverview.totalCount || 0 }}</strong><em>{{ opsOverview.pendingCount || 0 }} 待发送 / {{ opsOverview.expiredCount || 0 }} 失效</em></div>
      </div>
      <div class="ops-tables">
        <div class="ops-table-card">
          <h3>用户绑定列表</h3>
          <a-table size="small" :columns="bindingColumns" :data-source="opsOverview.bindings || []" :pagination="{ pageSize: 6, showSizeChanger: false }" row-key="bindingId">
            <template #bodyCell="{ column, record }">
              <template v-if="column.key === 'recipientType'"><a-tag :color="record.recipientType === 'OWNER' ? 'purple' : 'blue'">{{ recipientTypeLabel(record.recipientType) }}</a-tag></template>
              <template v-else-if="column.key === 'enabledFlag'"><a-tag :color="record.enabledFlag ? 'green' : 'default'">{{ record.enabledFlag ? '启用' : '停用' }}</a-tag></template>
              <template v-else-if="column.key === 'verifiedFlag'"><a-tag :color="record.verifiedFlag ? 'green' : 'orange'">{{ record.verifiedFlag ? '已验证' : '待测试' }}</a-tag></template>
              <template v-else-if="column.key === 'lastTestTime'">{{ formatTime(record.lastTestTime) }}</template>
            </template>
          </a-table>
        </div>
        <div class="ops-table-card">
          <h3>失败原因 Top</h3>
          <a-table v-if="(opsOverview.failureReasons || []).length" size="small" :columns="failureColumns" :data-source="opsOverview.failureReasons || []" :pagination="false" row-key="reason">
            <template #bodyCell="{ column, record }">
              <template v-if="column.key === 'providerMessage'"><a-tooltip :title="record.providerMessage"><span class="ellipsis-text">{{ record.providerMessage || '--' }}</span></a-tooltip></template>
              <template v-else-if="column.key === 'latestTime'">{{ formatTime(record.latestTime) }}</template>
            </template>
          </a-table>
          <QuantState v-else compact title="最近没有失败原因" />
        </div>
      </div>
    </section>

    <section class="notification-grid">
      <div class="notification-workspace panel-card">
        <div class="panel-head"><div><h2>今天暂不提醒</h2><p>仅停止 PushPlus 消息，次日自动恢复。</p></div><a-tag color="default">{{ silences.length }} 个标的</a-tag></div>
        <div v-if="silences.length" class="silence-list">
          <div v-for="item in silences" :key="item.silenceId" class="silence-row">
            <div><strong>{{ item.securityName || '未知标的' }}</strong><span>{{ item.symbol || '--' }} · 今日结束后恢复</span></div>
            <a-button size="small" @click="restore(item)">恢复</a-button>
          </div>
        </div>
        <QuantState v-else compact title="今天没有静默标的" description="如果某只标的反复提醒，可以从最近通知设为今天暂不提醒。" />
      </div>

      <div class="notification-history panel-card">
        <div class="panel-head"><div><h2>最近通知</h2><p>同一提示当天只推一次；提示变化或风险升级时仍会提醒。</p></div><a-button :loading="dashboardLoading" @click="loadDashboard"><ReloadOutlined />刷新</a-button></div>
        <div v-if="history.length" class="history-list">
          <div v-for="item in pagedHistory" :key="item.notificationId" class="history-row">
            <div class="history-main"><div class="history-title"><strong>{{ auditLabel(item.title || item.signalLabel || '持仓提醒') }}</strong><a-tag :color="statusColor(item.status)">{{ statusLabel(item.status) }}</a-tag></div><span>{{ formatTime(item.sentTime || item.createTime) }} · 价格 {{ formatNumber(item.currentPrice) }} · {{ auditLabel(item.signalLabel || item.signalAction) || '--' }}</span></div>
            <a-button v-if="item.securityId && !isSilenced(item.securityId)" @click="silence(item)">今天不再提醒</a-button>
            <a-tag v-else-if="item.securityId">今日已静默</a-tag>
          </div>
        </div>
        <div v-if="history.length > historyPageSize" class="history-pagination"><a-pagination v-model:current="historyPage" size="small" :page-size="historyPageSize" :total="history.length" show-less-items /></div>
        <QuantState v-else-if="!history.length" compact title="暂无持仓提醒记录" description="绑定并启用后，符合条件的持仓观察和风险提示会出现在这里。" />
        <a-alert class="silence-warning" type="warning" show-icon message="静默也会屏蔽风险线等高风险 PushPlus 消息，但不会停止盘中研判计算和风险页面展示。" />
      </div>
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
import { computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, reactive, ref } from 'vue';
import { Modal, message } from 'ant-design-vue';
import { KeyOutlined, QrcodeOutlined, ReloadOutlined, SendOutlined } from '@ant-design/icons-vue';
import QuantState from '/@/views/business/quant/components/QuantState.vue';
import { quantNotificationApi } from '/@/api/business/quant/quant-notification-api';

const loading = ref(false), dashboardLoading = ref(false), opsLoading = ref(false), creating = ref(false), testing = ref(false), saving = ref(false), manualVisible = ref(false), preferenceSaving = ref(null);
const status = reactive({ owner: false, openApiAvailable: false });
const manual = reactive({ friendName: '', friendToken: '' });
const history = ref([]), silences = ref([]), preferences = ref([]);
const historyPage = ref(1);
const historyPageSize = 6;
const pagedHistory = computed(() => history.value.slice((historyPage.value - 1) * historyPageSize, historyPage.value * historyPageSize));
const opsOverview = reactive({ bindings: [], failureReasons: [], windowHours: 24 });
let pollTimer;
let pageActive = false;
const bindingStatusText = computed(() => status.owner ? '管理员通道' : status.enabledFlag ? '已绑定并启用' : status.verifiedFlag ? '已验证，当前暂停' : status.bindingId ? '已绑定，待测试' : status.inviteStatus === 'PENDING' ? '等待扫码' : '未开通');
const bindingColumns = [
  { title: '用户', dataIndex: 'actualName', width: 110 },
  { title: '登录名', dataIndex: 'loginName', width: 120 },
  { title: '接收方式', key: 'recipientType', width: 110 },
  { title: '好友名称', dataIndex: 'friendName', width: 130 },
  { title: '启用', key: 'enabledFlag', width: 80 },
  { title: '验证', key: 'verifiedFlag', width: 90 },
  { title: '最近测试', key: 'lastTestTime', width: 150 },
];
const failureColumns = [
  { title: '失败原因', dataIndex: 'reason', width: 170 },
  { title: '次数', dataIndex: 'count', width: 70 },
  { title: '最近时间', key: 'latestTime', width: 140 },
  { title: '返回信息', key: 'providerMessage' },
];

function stopPoll() { clearTimeout(pollTimer); pollTimer = undefined; }
function schedulePoll() {
  stopPoll();
  if (pageActive && status.inviteStatus === 'PENDING') {
    pollTimer = setTimeout(() => { loadStatus(true).catch(() => {}); }, 3000);
  }
}
async function loadStatus(silent = false) { if (!silent) loading.value = true; try { Object.assign(status, (await quantNotificationApi.selfStatus()).data || {}); } finally { schedulePoll(); if (!silent) loading.value = false; } }
async function loadDashboard() { dashboardLoading.value = true; try { const [historyResult, silenceResult, preferenceResult] = await Promise.all([quantNotificationApi.selfHistory(30), quantNotificationApi.todaySilences(), quantNotificationApi.selfPreferences()]); history.value = historyResult.data || []; historyPage.value = 1; silences.value = silenceResult.data || []; preferences.value = preferenceResult.data || []; } finally { dashboardLoading.value = false; } }
async function load() { await Promise.all([loadStatus(), loadDashboard()]); if (status.owner) await loadOpsOverview(); }
async function loadOpsOverview() { if (!status.owner) return; opsLoading.value = true; try { Object.assign(opsOverview, (await quantNotificationApi.opsOverview(24)).data || {}); } finally { opsLoading.value = false; } }
async function createInvite() { creating.value = true; try { Object.assign(status, (await quantNotificationApi.createSelfInvite()).data || {}); schedulePoll(); } finally { creating.value = false; } }
async function cancelInvite() { Object.assign(status, (await quantNotificationApi.cancelSelfInvite()).data || {}); schedulePoll(); }
async function saveManual() { if (!manual.friendName || !manual.friendToken) return message.warning('请完整填写好友名称和好友令牌'); saving.value = true; try { Object.assign(status, (await quantNotificationApi.saveSelfManual({ ...manual })).data || {}); manualVisible.value = false; manual.friendToken = ''; message.success('绑定已保存，请发送测试消息'); } finally { saving.value = false; } }
async function testBinding() { testing.value = true; try { const result = (await quantNotificationApi.testSelf()).data; result?.success ? message.success('测试成功，提醒已启用') : message.error(result?.providerMessage || '测试失败'); await loadStatus(true); } finally { testing.value = false; } }
async function togglePreference(item, enabledFlag) { preferenceSaving.value = item.eventType; try { const result = (await quantNotificationApi.toggleSelfPreference({ eventType: item.eventType, enabledFlag })).data; item.enabledFlag = result?.enabledFlag ?? enabledFlag; message.success(`${auditLabel(item.label)}已${item.enabledFlag ? '启用' : '暂停'}`); } finally { preferenceSaving.value = null; } }
async function toggle() { await quantNotificationApi.toggleSelf(!status.enabledFlag); message.success(status.enabledFlag ? '提醒已暂停' : '提醒已启用'); await loadStatus(true); }
async function unbind() { await quantNotificationApi.unbindSelf(); message.success('绑定已解除'); await loadStatus(true); }
function silence(item) { Modal.confirm({ title: '今天不再提醒此标的？', content: '今天将不再推送该标的，包括降低风险观察和风险线等消息；明天自动恢复。', okText: '暂不提醒', cancelText: '取消', onOk: async () => { await quantNotificationApi.silenceToday(item.notificationId); message.success('已静默至今日结束'); await loadDashboard(); } }); }
async function restore(item) { await quantNotificationApi.cancelTodaySilence(item.securityId); message.success('今日提醒已恢复'); await loadDashboard(); }
function isSilenced(securityId) { return silences.value.some(item => String(item.securityId) === String(securityId)); }
function formatTime(value) { return value ? String(value).replace('T', ' ').slice(0, 16) : '--'; }
function formatNumber(value) { const number = Number(value); return Number.isFinite(number) ? number.toFixed(2) : '--'; }
function formatPct(value) { const number = Number(value); return Number.isFinite(number) ? `${number.toFixed(2)}%` : '0.00%'; }
function auditLabel(value) { return String(value || '').replace(/买入/g, '关注').replace(/卖出/g, '退出观察').replace(/加仓/g, '增强观察').replace(/减仓/g, '降低风险观察').replace(/止损/g, '风险线').replace(/清仓/g, '退出观察').replace(/交易/g, '研究'); }
function recipientTypeLabel(value) { return value === 'OWNER' ? '管理员本人' : value === 'FRIEND' ? 'PushPlus好友' : value || '--'; }
function statusLabel(value) { return ({ SENT: '已发送', FAILED: '失败', PENDING: '待发送', EXPIRED: '已失效' })[value] || value || '--'; }
function statusColor(value) { return value === 'SENT' ? 'green' : value === 'FAILED' ? 'red' : value === 'PENDING' ? 'orange' : 'default'; }
onMounted(() => { pageActive = true; load(); });
onActivated(() => {
  if (pageActive) return;
  pageActive = true;
  load();
});
onDeactivated(() => { pageActive = false; stopPoll(); });
onBeforeUnmount(() => { pageActive = false; stopPoll(); });
</script>

<style scoped lang="less">
.self-notification-page{min-height:100%;padding:20px 24px 36px;background:#f5f7f9;color:#20242a}.page-head{display:flex;align-items:flex-start;justify-content:space-between;margin-bottom:16px}.page-head h1{margin:0;font-size:22px}.page-head p{margin:4px 0 0;color:#707780}.notify-console{margin-bottom:16px;padding:24px;border-radius:18px;background:linear-gradient(135deg,#1f2937 0%,#384151 56%,#b42330 100%);color:#fff;display:flex;align-items:center;justify-content:space-between;gap:24px;box-shadow:0 16px 34px rgba(31,41,55,.14)}.console-copy span{color:rgba(255,255,255,.72);font-size:13px}.console-copy h2{margin:5px 0;font-size:26px;color:#fff}.console-copy p{max-width:680px;margin:0;color:rgba(255,255,255,.76)}.console-status{width:132px;height:92px;border-radius:18px;background:rgba(255,255,255,.12);display:flex;flex-direction:column;align-items:center;justify-content:center}.console-status.enabled{background:#e4fff0;color:#127449}.console-status.disabled{background:#fff7e6;color:#ad6800}.console-status strong{font-size:25px}.console-status span{font-size:12px}.panel-card{padding:20px;border:1px solid #dfe5ea;border-radius:14px;background:#fff;box-shadow:0 8px 24px rgba(31,41,55,.04)}.status-head,.panel-head{display:flex;align-items:center;justify-content:space-between;gap:16px}.status-head div{display:flex;flex-direction:column}.status-head span,.status-grid span{color:#707780;font-size:12px}.status-head strong{font-size:20px}.status-grid{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:12px;margin:18px 0}.status-grid div{display:flex;min-height:74px;padding:13px 15px;border-radius:12px;flex-direction:column;justify-content:center;background:#f6f8fa}.status-grid strong{margin-top:4px;overflow-wrap:anywhere}.actions{margin-top:18px}.config-alert{margin-top:16px}.qr-panel{display:flex;align-items:center;gap:28px;margin-top:16px}.qr-panel img{width:220px;height:220px;object-fit:contain;border:1px solid #edf0f3;border-radius:12px}.qr-copy{flex:1}.qr-copy span{color:#b42330;font-weight:600}.qr-copy h2{margin:5px 0;font-size:18px}.qr-copy p,.qr-copy li{color:#707780}.notification-preference,.ops-panel,.notification-grid{margin-top:16px}.preference-grid{margin-top:16px;display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:12px}.preference-row{min-height:78px;padding:14px 16px;border:1px solid #edf0f3;border-radius:12px;background:#fafbfc;display:flex;align-items:center;justify-content:space-between;gap:16px}.preference-row.critical{border-color:#f6caca;background:#fff7f7}.preference-row div{min-width:0;display:flex;flex-direction:column}.preference-row span{margin-top:4px;color:#707780;font-size:12px;line-height:1.45}.preference-note{margin-top:14px}.panel-head h2{margin:0;font-size:17px}.panel-head p{margin:4px 0 0;color:#707780}.ops-grid{margin-top:16px;display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:12px}.ops-card{min-height:96px;padding:16px;border:1px solid #edf0f3;border-radius:12px;background:linear-gradient(180deg,#fbfdff 0%,#fff 100%);display:flex;flex-direction:column;justify-content:center}.ops-card span{color:#707780;font-size:12px}.ops-card strong{margin-top:4px;font-size:24px;line-height:1.2}.ops-card em{margin-top:6px;color:#8a929b;font-size:12px;font-style:normal}.ops-tables{margin-top:16px;display:grid;grid-template-columns:minmax(0,1.25fr) minmax(0,1fr);gap:14px}.ops-table-card{min-width:0;padding:14px;border:1px solid #edf0f3;border-radius:12px;background:#fafbfc}.ops-table-card h3{margin:0 0 12px;font-size:15px}.ellipsis-text{display:inline-block;max-width:280px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;vertical-align:bottom}.notification-grid{display:grid;grid-template-columns:minmax(340px,.8fr) minmax(0,1.2fr);gap:16px}.silence-list,.history-list{margin-top:16px;border-top:1px solid #edf0f3}.silence-row,.history-row{min-height:68px;padding:12px 0;border-bottom:1px solid #edf0f3;display:flex;align-items:center;justify-content:space-between;gap:18px}.silence-row div,.history-main{min-width:0;display:flex;flex:1;flex-direction:column}.silence-row span,.history-main>span{margin-top:4px;color:#707780;font-size:12px}.history-title{display:flex;align-items:center;gap:10px}.history-title strong{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.history-pagination{display:flex;justify-content:flex-end;padding:14px 0 2px}.silence-warning{margin-top:16px}@media(max-width:1100px){.status-grid,.preference-grid,.ops-grid,.ops-tables,.notification-grid{grid-template-columns:repeat(2,minmax(0,1fr))}.ops-tables,.notification-grid{grid-template-columns:1fr}.notify-console{align-items:flex-start;flex-direction:column}.qr-panel{align-items:flex-start;flex-direction:column}}@media(max-width:720px){.status-grid,.preference-grid,.ops-grid{grid-template-columns:1fr}.self-notification-page{padding:12px}}
</style>
