<template>
  <section class="sample-panel">
    <div class="section-head">
      <div>
        <h2>行业均衡形态验证</h2>
        <span>自动样本与人工留痕分开统计，成熟后自动沿用 T+5 / T+10 / T+20 回填链路</span>
      </div>
      <div class="sample-actions">
        <a-button size="small" :loading="loading" @click="preview">预览行业分布</a-button>
        <a-button size="small" type="primary" :loading="starting" :disabled="status.running" @click="start">开始样本任务</a-button>
        <a-button size="small" :disabled="!status.running" @click="pause">暂停</a-button>
        <a-button size="small" :disabled="!status.canResume" @click="resume">继续</a-button>
        <a-button size="small" :disabled="!status.canRetry" @click="retry">重试失败</a-button>
        <a-button size="small" :loading="backfilling" @click="backfill">回填成熟表现</a-button>
      </div>
    </div>
    <div class="sample-config">
      <label>样本日期 <a-input v-model:value="form.sampleDate" type="date" size="small" /></label>
      <label>目标数量 <a-input-number v-model:value="form.targetCount" size="small" :min="5" :max="200" /></label>
      <label>规则版本 <a-input v-model:value="form.ruleVersion" size="small" /></label>
      <a-button size="small" @click="refresh">刷新状态</a-button>
    </div>
    <a-alert v-if="error" type="warning" show-icon :message="error" class="sample-alert" />
    <div class="sample-status">
      <div><span>任务状态</span><strong>{{ statusName(status.taskStatus) }}</strong></div>
      <div><span>进度</span><strong>{{ status.processedCount || 0 }} / {{ status.totalCount || 0 }}</strong></div>
      <div><span>成功</span><strong class="success">{{ status.successCount || 0 }}</strong></div>
      <div><span>失败</span><strong class="failure">{{ status.failedCount || 0 }}</strong></div>
      <div><span>当前标的</span><strong>{{ status.currentSymbol || '--' }}</strong></div>
    </div>
    <p class="sample-message">{{ status.message || '尚未执行行业均衡样本任务' }}</p>
    <a-table v-if="previewData" size="small" row-key="industryName" :columns="industryColumns" :data-source="previewData.industries || []" :pagination="{ pageSize: 8 }" :scroll="{ x: 560 }">
      <template #title>预览：候选 {{ previewData.candidateCount || 0 }} 只 / 行业 {{ previewData.industryCount || 0 }} 个 / 本次抽取 {{ previewData.targetCount || 0 }} 只</template>
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'selectedCount'"><a-tag color="blue">{{ record.selectedCount || 0 }}</a-tag></template>
      </template>
    </a-table>
    <a-table v-if="members.length" size="small" row-key="memberId" :columns="memberColumns" :data-source="members" :pagination="{ pageSize: 8 }" :scroll="{ x: 760 }">
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'memberStatus'"><a-tag :color="memberColor(record.memberStatus)">{{ memberName(record.memberStatus) }}</a-tag></template>
      </template>
    </a-table>
  </section>
</template>

<script setup>
  import { onBeforeUnmount, onMounted, reactive, ref } from 'vue';
  import { message } from 'ant-design-vue';
  import { quantApi } from '/@/api/business/quant/quant-api';

  const loading = ref(false);
  const starting = ref(false);
  const backfilling = ref(false);
  const error = ref('');
  const previewData = ref(null);
  const members = ref([]);
  const status = reactive({ taskStatus: 'IDLE', running: false, paused: false, canResume: false, canRetry: false, totalCount: 0, processedCount: 0, successCount: 0, failedCount: 0, skippedCount: 0, message: '', currentSymbol: '' });
  const form = reactive({ sampleDate: new Date().toISOString().slice(0, 10), targetCount: 30, ruleVersion: 'INDUSTRY_BALANCE_V1' });
  const industryColumns = [{ title: '行业', dataIndex: 'industryName' }, { title: '候选', dataIndex: 'candidateCount', width: 90 }, { title: '抽取', dataIndex: 'selectedCount', width: 90 }];
  const memberColumns = [{ title: '标的', dataIndex: 'symbol', width: 120 }, { title: '名称', dataIndex: 'securityName', width: 120 }, { title: '行业', dataIndex: 'industryName', width: 130 }, { title: '状态', dataIndex: 'memberStatus', width: 100 }, { title: '失败原因', dataIndex: 'failureReason' }, { title: '更新时间', dataIndex: 'updateTime', width: 170 }];
  let pollTimer;
  let disposed = false;

  function applyStatus(data) { Object.assign(status, data || {}); }
  async function preview() { loading.value = true; error.value = ''; try { previewData.value = (await quantApi.previewPatternSample(form)).data || null; } catch (e) { error.value = e?.msg || '预览行业分布失败'; } finally { loading.value = false; } }
  async function refresh() { try { const response = await quantApi.getPatternSampleStatus(); applyStatus(response.data); if (status.taskId) members.value = (await quantApi.getPatternSampleMembers(status.taskId)).data || []; } catch (e) { error.value = e?.msg || '读取样本任务状态失败'; } }
  async function start() { starting.value = true; error.value = ''; try { const response = await quantApi.startPatternSample(form); message.success(response?.msg || response?.data || '样本任务已启动'); await refresh(); schedulePoll(); } catch (e) { error.value = e?.msg || '启动样本任务失败'; } finally { starting.value = false; } }
  async function pause() { try { const response = await quantApi.pausePatternSample(); message.success(response?.msg || response?.data || '已请求暂停'); await refresh(); schedulePoll(); } catch (e) { error.value = e?.msg || '暂停样本任务失败'; } }
  async function resume() { try { const response = await quantApi.resumePatternSample(); message.success(response?.msg || response?.data || '任务已继续'); await refresh(); schedulePoll(); } catch (e) { error.value = e?.msg || '继续样本任务失败'; } }
  async function retry() { try { const response = await quantApi.retryPatternSample(); message.success(response?.msg || response?.data || '失败样本已重试'); await refresh(); schedulePoll(); } catch (e) { error.value = e?.msg || '重试失败样本失败'; } }
  async function backfill() { backfilling.value = true; try { const response = await quantApi.backfillKlinePatternManualReview(500); message.success(response?.data?.message || response?.msg || '前向表现回填完成'); await refresh(); } catch (e) { error.value = e?.msg || '回填成熟表现失败'; } finally { backfilling.value = false; } }
  function statusName(value) { return ({ IDLE: '未启动', CREATED: '已创建', RUNNING: '执行中', PAUSED: '已暂停', SUCCESS: '已完成', PARTIAL_SUCCESS: '部分完成', RETRYING: '重试中' })[value] || value || '--'; }
  function memberName(value) { return ({ PENDING: '待处理', SUCCESS: '成功', FAILED: '失败' })[value] || value || '--'; }
  function memberColor(value) { return ({ PENDING: 'blue', SUCCESS: 'green', FAILED: 'red' })[value] || 'default'; }
  function schedulePoll() {
    if (pollTimer) window.clearTimeout(pollTimer);
    if (disposed || !status.running) return;
    pollTimer = window.setTimeout(async () => {
      await refresh();
      schedulePoll();
    }, 3000);
  }
  onMounted(async () => { await refresh(); schedulePoll(); });
  onBeforeUnmount(() => { disposed = true; if (pollTimer) window.clearTimeout(pollTimer); });
</script>

<style scoped lang="less">
  .sample-panel { margin-bottom: 14px; padding: 14px 16px 16px; border: 1px solid #e4e7eb; background: #fff; }
  .sample-actions { display: flex; flex-wrap: wrap; gap: 8px; }
  .sample-config { display: flex; align-items: center; gap: 14px; flex-wrap: wrap; margin: 12px 0; }
  .sample-config label { display: inline-flex; align-items: center; gap: 6px; color: #707780; font-size: 12px; }
  .sample-config :deep(.ant-input) { width: 150px; }
  .sample-config :deep(.ant-input-number) { width: 90px; }
  .sample-alert { margin-bottom: 10px; }
  .sample-status { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 10px; margin-bottom: 8px; }
  .sample-status > div { min-height: 62px; padding: 10px 12px; border: 1px solid #edf0f5; background: #f8fafc; }
  .sample-status span { display: block; color: #707780; font-size: 12px; }
  .sample-status strong { display: block; margin-top: 5px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .sample-status .success { color: #168f63; } .sample-status .failure { color: #cf1322; }
  .sample-message { margin: 0 0 10px; color: #707780; font-size: 12px; }
  @media (max-width: 900px) { .sample-status { grid-template-columns: repeat(3, minmax(0, 1fr)); } }
  @media (max-width: 600px) { .sample-status { grid-template-columns: repeat(2, minmax(0, 1fr)); } .sample-actions { width: 100%; } }
</style>
