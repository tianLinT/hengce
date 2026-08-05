<template>
  <div class="registration-page">
    <a-row :gutter="12" class="summary-row">
      <a-col v-for="item in summaryItems" :key="item.key" :xs="12" :sm="12" :lg="6">
        <div class="summary-item" :class="`summary-${item.key}`">
          <span>{{ item.label }}</span><strong>{{ statistics[item.key] || 0 }}</strong>
        </div>
      </a-col>
    </a-row>

    <a-form class="smart-query-form">
      <a-row class="smart-query-form-row" :gutter="12">
        <a-form-item label="关键字" class="smart-query-form-item">
          <a-input v-model:value.trim="queryForm.keywords" allow-clear placeholder="申请编号、账号、姓名或手机号" style="width: 260px" @pressEnter="queryData" />
        </a-form-item>
        <a-form-item label="来源" class="smart-query-form-item">
          <a-select v-model:value="queryForm.sourceType" allow-clear placeholder="全部来源" style="width: 130px">
            <a-select-option value="H5">移动端 H5</a-select-option>
            <a-select-option value="WEIXIN_MP">微信小程序</a-select-option>
          </a-select>
        </a-form-item>
        <a-form-item label="状态" class="smart-query-form-item">
          <a-select v-model:value="queryForm.status" allow-clear placeholder="全部状态" style="width: 130px">
            <a-select-option v-for="item in statusOptions" :key="item.value" :value="item.value">{{ item.label }}</a-select-option>
          </a-select>
        </a-form-item>
        <a-form-item class="smart-query-form-item">
          <a-button type="primary" @click="queryData"><template #icon><SearchOutlined /></template>查询</a-button>
          <a-button class="smart-margin-left10" @click="resetQuery"><template #icon><ReloadOutlined /></template>重置</a-button>
        </a-form-item>
      </a-row>
    </a-form>

    <a-card size="small" :bordered="false">
      <a-table size="small" bordered row-key="registrationId" :loading="loading" :data-source="tableData" :columns="columns" :pagination="false" :scroll="{ x: 1160 }">
        <template #bodyCell="{ record, column }">
          <template v-if="column.dataIndex === 'sourceType'">
            <a-tag :color="record.sourceType === 'WEIXIN_MP' ? 'green' : 'blue'">{{ sourceText(record.sourceType) }}</a-tag>
          </template>
          <template v-else-if="column.dataIndex === 'status'">
            <a-tag :color="statusMeta(record.status).color">{{ statusMeta(record.status).label }}</a-tag>
          </template>
          <template v-else-if="column.dataIndex === 'weixinBoundFlag'">{{ record.weixinBoundFlag ? '已关联' : '-' }}</template>
          <template v-else-if="column.dataIndex === 'action'">
            <a-space>
              <a-button type="link" size="small" @click="showDetail(record)">详情</a-button>
              <template v-if="record.status === 'PENDING'">
                <a-button type="link" size="small" @click="openReview(record, 'approve')">通过</a-button>
                <a-button type="link" danger size="small" @click="openReview(record, 'reject')">驳回</a-button>
              </template>
            </a-space>
          </template>
        </template>
      </a-table>
      <div class="smart-query-table-page">
        <a-pagination show-size-changer show-quick-jumper :page-size-options="PAGE_SIZE_OPTIONS" v-model:current="queryForm.pageNum" v-model:pageSize="queryForm.pageSize" :total="total" @change="queryData" @showSizeChange="queryData" :show-total="(value) => `共${value}条`" />
      </div>
    </a-card>

    <a-drawer v-model:open="detailVisible" title="注册申请详情" width="560">
      <a-descriptions v-if="detail" bordered size="small" :column="1">
        <a-descriptions-item label="申请编号">{{ detail.applicationNo }}</a-descriptions-item>
        <a-descriptions-item label="账号 / 姓名">{{ detail.loginName }} / {{ detail.actualName }}</a-descriptions-item>
        <a-descriptions-item label="手机号">{{ detail.phone }}</a-descriptions-item>
        <a-descriptions-item label="邮箱">{{ detail.email || '-' }}</a-descriptions-item>
        <a-descriptions-item label="来源">{{ sourceText(detail.sourceType) }}</a-descriptions-item>
        <a-descriptions-item label="微信身份">{{ detail.weixinBoundFlag ? '已关联，审核通过后自动绑定' : '未关联' }}</a-descriptions-item>
        <a-descriptions-item label="状态"><a-tag :color="statusMeta(detail.status).color">{{ statusMeta(detail.status).label }}</a-tag></a-descriptions-item>
        <a-descriptions-item label="审核说明">{{ detail.reviewReason || '-' }}</a-descriptions-item>
      </a-descriptions>
      <a-divider orientation="left">审核轨迹</a-divider>
      <a-timeline>
        <a-timeline-item v-for="audit in detail?.auditList || []" :key="audit.auditId">
          <strong>{{ operationText(audit.operationType) }}</strong>
          <p>{{ audit.operationReason || '-' }}</p><small>{{ audit.createTime }}</small>
        </a-timeline-item>
      </a-timeline>
    </a-drawer>

    <a-modal v-model:open="reviewVisible" :title="reviewMode === 'approve' ? '通过注册申请' : '驳回注册申请'" :confirm-loading="reviewLoading" @ok="submitReview">
      <a-alert v-if="reviewMode === 'approve'" type="info" show-icon message="通过后将创建正式账号，并分配 YAML 配置的默认普通用户部门与角色。" />
      <a-form layout="vertical" class="review-form">
        <a-form-item label="申请人"><a-input :value="`${reviewRecord?.actualName || ''}（${reviewRecord?.loginName || ''}）`" disabled /></a-form-item>
        <a-form-item :label="reviewMode === 'approve' ? '审核备注' : '驳回原因'" :required="reviewMode === 'reject'">
          <a-textarea v-model:value.trim="reviewReason" :rows="4" :maxlength="500" show-count :placeholder="reviewMode === 'approve' ? '可填写账号开通说明' : '请明确说明驳回原因'" />
        </a-form-item>
      </a-form>
    </a-modal>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue';
import { message } from 'ant-design-vue';
import { registrationApi } from '/@/api/system/registration-api';
import { PAGE_SIZE_OPTIONS } from '/@/constants/common-const';
import { smartSentry } from '/@/lib/smart-sentry';

const statusOptions = [
  { value: 'PENDING', label: '待审核', color: 'orange' }, { value: 'APPROVED', label: '已通过', color: 'green' },
  { value: 'REJECTED', label: '已驳回', color: 'red' }, { value: 'CANCELLED', label: '已取消', color: 'default' },
];
const summaryItems = [
  { key: 'pending', label: '待审核' }, { key: 'today', label: '今日申请' },
  { key: 'approved', label: '累计通过' }, { key: 'rejected', label: '累计驳回' },
];
const columns = [
  { title: '申请编号', dataIndex: 'applicationNo', width: 185 }, { title: '账号', dataIndex: 'loginName', width: 120 },
  { title: '姓名', dataIndex: 'actualName', width: 100 }, { title: '手机号', dataIndex: 'phone', width: 125 },
  { title: '来源', dataIndex: 'sourceType', width: 120 }, { title: '微信身份', dataIndex: 'weixinBoundFlag', width: 90 },
  { title: '状态', dataIndex: 'status', width: 90 }, { title: '提交时间', dataIndex: 'createTime', width: 165 },
  { title: '审核时间', dataIndex: 'reviewTime', width: 165 }, { title: '操作', dataIndex: 'action', fixed: 'right', width: 170 },
];
const initialQuery = { pageNum: 1, pageSize: 10, keywords: undefined, sourceType: undefined, status: undefined };
const queryForm = reactive({ ...initialQuery });
const tableData = ref([]); const total = ref(0); const loading = ref(false);
const statistics = reactive({ pending: 0, today: 0, approved: 0, rejected: 0 });
const detailVisible = ref(false); const detail = ref(null);
const reviewVisible = ref(false); const reviewLoading = ref(false); const reviewMode = ref('approve');
const reviewRecord = ref(null); const reviewReason = ref('');

function sourceText(value) { return value === 'WEIXIN_MP' ? '微信小程序' : '移动端 H5'; }
function statusMeta(value) { return statusOptions.find((item) => item.value === value) || { label: value || '-', color: 'default' }; }
function operationText(value) { return ({ SUBMIT: '提交申请', RESUBMIT: '重新提交', APPROVE: '审核通过', REJECT: '审核驳回' })[value] || value; }
async function queryData() {
  loading.value = true;
  try { const response = await registrationApi.query({ ...queryForm }); tableData.value = response.data.list || []; total.value = response.data.total || 0; }
  catch (error) { smartSentry.captureError(error); } finally { loading.value = false; }
}
async function loadStatistics() { try { Object.assign(statistics, (await registrationApi.statistics()).data || {}); } catch (error) { smartSentry.captureError(error); } }
function resetQuery() { const pageSize = queryForm.pageSize; Object.assign(queryForm, initialQuery, { pageSize }); queryData(); }
async function showDetail(record) { detailVisible.value = true; detail.value = (await registrationApi.detail(record.registrationId)).data; }
function openReview(record, mode) { reviewRecord.value = record; reviewMode.value = mode; reviewReason.value = ''; reviewVisible.value = true; }
async function submitReview() {
  if (reviewMode.value === 'reject' && !reviewReason.value) return message.warning('请填写驳回原因');
  reviewLoading.value = true;
  try {
    const payload = { registrationId: reviewRecord.value.registrationId, reason: reviewReason.value };
    await (reviewMode.value === 'approve' ? registrationApi.approve(payload) : registrationApi.reject(payload));
    message.success(reviewMode.value === 'approve' ? '账号已审核开通' : '申请已驳回');
    reviewVisible.value = false; await Promise.all([queryData(), loadStatistics()]);
  } finally { reviewLoading.value = false; }
}
onMounted(() => Promise.all([queryData(), loadStatistics()]));
</script>

<style scoped>
.registration-page { padding: 4px; }.summary-row { margin-bottom: 12px; }
.summary-item { min-height: 88px; padding: 16px 18px; border-left: 4px solid #8c8c8c; background: #fff; box-shadow: 0 2px 8px rgba(0,0,0,.04); display: flex; align-items: center; justify-content: space-between; }
.summary-item span { color: #6f7781; }.summary-item strong { font-size: 28px; color: #20242a; }.summary-pending { border-color: #d89614; }.summary-today { border-color: #1677ff; }.summary-approved { border-color: #389e0d; }.summary-rejected { border-color: #cf1322; }
.review-form { margin-top: 18px; }.ant-timeline p { margin: 4px 0; color: #5f6670; }.ant-timeline small { color: #9098a2; }
</style>
