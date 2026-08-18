<template>
  <div class="factor-config-page">
    <header class="page-header">
      <div class="page-title"><h1>策略配置</h1><p>统一配置量价、基本面、买卖阈值和风险控制规则</p></div>
      <a-space class="header-actions" wrap>
        <a-button @click="restoreDefaults"><ReloadOutlined />恢复默认值</a-button>
        <a-button type="primary" @click="openVersionDialog"><SaveOutlined />保存为新版本</a-button>
      </a-space>
    </header>
    <a-alert type="info" show-icon message="参数调整不会直接覆盖当前启用配置；请先保存为新策略版本，完成滚动验证或人工风险确认后再启用，保证每次调参都可追溯。" />

    <section class="status-strip">
      <div class="status-item">
        <span>权重状态</span>
        <div><strong :class="{ invalid: total !== 100 }">{{ total }} / 100</strong><a-tag :color="total === 100 ? 'success' : 'error'">{{ total === 100 ? '可保存' : '需调整' }}</a-tag></div>
      </div>
      <div class="status-item">
        <span>决策分数线</span>
        <strong>{{ form.buyScore }} / {{ form.holdScore }} / {{ form.sellScore }}</strong>
        <small>买入 · 持有 · 清仓</small>
      </div>
      <div class="status-item">
        <span>当前策略版本</span>
        <strong>{{ activeVersion?.versionName || '当前启用配置' }}</strong>
        <small>{{ activeVersion?.remark || '未关联已保存版本；建议保存版本并验证后启用' }}</small>
      </div>
    </section>

    <div class="config-workspace">
      <div class="config-column">
        <div class="section-heading"><h2>因子权重</h2><span>六项合计必须等于 100</span></div>
        <section class="config-panel">
          <div v-for="item in factors" :key="item.key" class="factor-item">
            <div class="factor-icon" :style="{ color: item.color, backgroundColor: item.background }"><component :is="item.icon" /></div>
            <div class="factor-name">
              <a-tooltip :title="item.tooltip">
                <strong class="term-label">{{ item.name }}<QuestionCircleOutlined /></strong>
              </a-tooltip>
              <span>{{ item.description }}</span>
            </div>
            <div class="factor-meter"><a-progress :percent="Number(form[item.key] || 0)" :show-info="false" :stroke-color="item.color" /></div>
            <a-input-number v-model:value="form[item.key]" :min="0" :max="100" addon-after="分" />
          </div>
          <div class="total-row">
            <div><span>权重合计</span><small>{{ total === 100 ? '比例有效，可以保存' : `还需${total < 100 ? '增加' : '减少'} ${Math.abs(100 - total)} 分` }}</small></div>
            <strong :class="{ invalid: total !== 100 }">{{ total }} / 100</strong>
          </div>
        </section>
      </div>

      <div class="config-column">
        <div class="section-heading"><h2>买卖与风控规则</h2><span>悬停字段名称可查看解释</span></div>
        <section class="config-panel strategy-panel">
          <div class="strategy-grid">
            <a-form-item v-for="item in ruleFields" :key="item.key">
              <template #label>
                <a-tooltip :title="item.tooltip"><span class="term-label">{{ item.name }}<QuestionCircleOutlined /></span></a-tooltip>
              </template>
              <a-input-number v-model:value="form[item.key]" :min="item.min" :max="item.max" :step="item.step" :precision="item.precision" :addon-after="item.suffix" />
            </a-form-item>
          </div>
          <div class="rule-flow">
            <div class="rule-step buy"><span>≥ {{ form.buyScore }}</span><strong>买入 / 加仓</strong></div>
            <div class="rule-step hold"><span>{{ form.holdScore }} - {{ form.buyScore - 1 }}</span><strong>继续持有</strong></div>
            <div class="rule-step reduce"><span>{{ form.sellScore }} - {{ form.holdScore - 1 }}</span><strong>减仓 {{ form.reducePositionPct }}%</strong></div>
            <div class="rule-step sell"><span>&lt; {{ form.sellScore }}</span><strong>全部卖出</strong></div>
          </div>
        </section>
      </div>
    </div>

    <div class="section-heading version-heading">
      <div><h2>策略版本</h2><span>保留每次调参记录，便于分段验证</span></div>
      <a-input
        v-model:value="versionKeyword"
        allow-clear
        class="version-search"
        placeholder="搜索版本名称、备注、时间或参数"
      >
        <template #prefix><SearchOutlined /></template>
      </a-input>
    </div>
    <section class="version-panel">
      <a-table
        size="small"
        row-key="versionId"
        :columns="versionColumns"
        :data-source="filteredVersions"
        :pagination="versionPagination"
        :scroll="{ x: 1450 }"
        @change="handleVersionTableChange"
      >
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'versionName'">
            <div class="version-title-row"><a-tooltip :title="record.versionName"><strong>{{ record.versionName }}</strong></a-tooltip><a-tag v-if="record.activeFlag" color="green">当前启用</a-tag></div>
            <a-tooltip :title="record.remark || '--'"><div class="version-remark">{{ record.remark || '--' }}</div></a-tooltip>
          </template>
          <template v-else-if="column.dataIndex === 'validationStatus'">
            <a-tag :color="validationColor(record.validationStatus)">{{ validationLabel(record.validationStatus) }}</a-tag>
            <a-tooltip :title="record.validationNote || record.activationBlockReason"><div class="version-remark">{{ record.validationNote || record.activationBlockReason || '--' }}</div></a-tooltip>
          </template>
          <template v-else-if="column.dataIndex === 'weights'">{{ record.trendWeight }}/{{ record.momentumWeight }}/{{ record.volumeWeight }}/{{ record.riskWeight }}/{{ record.stabilityWeight }}/{{ record.fundamentalWeight }}</template>
          <template v-else-if="column.dataIndex === 'rules'">{{ record.buyScore }}/{{ record.holdScore }}/{{ record.sellScore }} · 止损{{ record.atrStopMultiplier }}ATR · 止盈{{ record.atrTakeProfitMultiplier }}ATR</template>
          <template v-else-if="column.dataIndex === 'action'">
            <a-space>
              <a-button type="link" size="small" @click="loadVersion(record)">载入参数</a-button>
              <a-tooltip v-if="!record.activeFlag" :title="record.activationBlockReason || '已具备启用条件'">
                <span><a-button type="link" size="small" :disabled="!record.activationAllowed" @click="activateVersion(record)">启用</a-button></span>
              </a-tooltip>
              <a-button type="link" size="small" @click="copyVersion(record)">复制</a-button>
              <a-popconfirm v-if="!record.activeFlag" title="确认删除该策略版本吗？" @confirm="deleteVersion(record)"><a-button type="link" danger size="small">删除</a-button></a-popconfirm>
            </a-space>
          </template>
        </template>
      </a-table>
    </section>

    <div class="section-heading layer-heading">
      <div><h2>因子分层收益验证</h2><span>用历史T日评分验证高分组是否跑赢低分组</span></div>
    </div>
    <section class="layer-panel">
      <div class="layer-form">
        <a-select v-model:value="layerForm.securityType" class="layer-control" placeholder="标的类型">
          <a-select-option value="STOCK">股票</a-select-option>
          <a-select-option value="ETF">ETF</a-select-option>
          <a-select-option value="ALL">全部</a-select-option>
        </a-select>
        <a-range-picker v-model:value="layerDateRange" class="layer-date" />
        <a-input-number v-model:value="layerForm.sampleLimit" class="layer-control" :min="20" :max="1000" addon-before="样本" />
        <a-input-number v-model:value="layerForm.holdingDays" class="layer-control" :min="1" :max="60" addon-before="持有" addon-after="日" />
        <a-input-number v-model:value="layerForm.layerCount" class="layer-control" :min="3" :max="10" addon-before="分层" />
        <a-button type="primary" :loading="layerLoading" @click="runLayerValidation">开始验证</a-button>
      </div>
      <a-alert
        v-if="layerResult"
        class="layer-alert"
        show-icon
        :type="layerResult.conclusion && layerResult.conclusion.includes('跑赢') ? 'success' : 'warning'"
        :message="layerResult.conclusion"
        :description="layerResult.note"
      />
      <div v-if="layerResult" class="layer-meta">
        <span>策略：{{ layerResult.strategyVersionName || '当前启用配置' }}</span>
        <span>样本标的：{{ layerResult.sampleSecurityCount }}</span>
        <span>观察样本：{{ layerResult.totalObservationCount }}</span>
        <span>收益周期：T+{{ layerResult.holdingDays }}交易日</span>
      </div>
      <div v-if="layerResult" class="factor-layer-list">
        <article v-for="item in layerResult.factors" :key="item.factorCode" class="factor-layer-card">
          <header>
            <div><strong>{{ item.factorName }}</strong><small>{{ item.factorCode }} · {{ item.observationCount }}条</small></div>
            <a-tag :color="Number(item.spreadPct || 0) > 0 ? 'green' : 'orange'">高低差 {{ item.spreadPct ?? '--' }}%</a-tag>
          </header>
          <p>{{ item.conclusion }}</p>
          <div class="layer-buckets">
            <div v-for="bucket in item.layers" :key="bucket.layerNo" class="layer-bucket">
              <span>{{ bucket.layerName }}</span>
              <strong>{{ bucket.avgForwardReturnPct ?? '--' }}%</strong>
              <small>均分 {{ bucket.avgScore ?? '--' }} · {{ bucket.sampleCount }}条</small>
            </div>
          </div>
        </article>
      </div>
      <div v-if="layerResult?.correlations?.length" class="correlation-block">
        <h3>因子相关性</h3>
        <p>相关性越高，说明两个因子越可能在重复表达同一种市场特征；高度相关时应谨慎同时加大权重。</p>
        <div class="correlation-list">
          <div v-for="item in layerResult.correlations" :key="`${item.factorA}-${item.factorB}`" class="correlation-item">
            <span>{{ item.factorAName }} / {{ item.factorBName }}</span>
            <strong>{{ item.coefficient }}</strong>
            <small>{{ item.conclusion }} · {{ item.observationCount }}条</small>
          </div>
        </div>
      </div>    </section>
    <a-modal v-model:open="versionVisible" title="保存为新策略版本" :confirm-loading="versionSaving" ok-text="保存版本" cancel-text="取消" @ok="saveVersion">
      <a-form :label-col="{ span: 5 }">
        <a-form-item label="版本名称" required><a-input v-model:value="versionForm.versionName" maxlength="50" placeholder="例如：趋势增强V1" /></a-form-item>
        <a-form-item label="变更原因" required><a-textarea v-model:value="versionForm.remark" :rows="3" maxlength="255" placeholder="必填：说明本次调参目标、适用范围和后续验证方式，例如：降低追涨权重，准备做组合滚动验证" /></a-form-item>
      </a-form>
    </a-modal>
  </div>
</template>

<script setup>
  import { computed, onActivated, onMounted, reactive, ref, watch } from 'vue';
  import { Modal, message } from 'ant-design-vue';
  import dayjs from 'dayjs';
  import { LineChartOutlined, ThunderboltOutlined, BarChartOutlined, SafetyOutlined, FundOutlined, AuditOutlined, ReloadOutlined, SaveOutlined, QuestionCircleOutlined, SearchOutlined } from '@ant-design/icons-vue';
  import { quantDecisionApi } from '/@/api/business/quant/quant-decision-api';

  const versionVisible = ref(false);
  const versionSaving = ref(false);
  const versionForm = reactive({ versionName: '', remark: '' });
  const versions = ref([]);
  const versionKeyword = ref('');
  const layerLoading = ref(false);
  const layerResult = ref(null);
  const layerDateRange = ref([dayjs().subtract(6, 'month'), dayjs().subtract(7, 'day')]);
  const layerForm = reactive({ securityType: 'STOCK', sampleLimit: 200, holdingDays: 5, layerCount: 5, adjustType: 'forward' });
  const versionPage = ref(1);
  const versionPageSize = ref(5);
  const pageMounted = ref(false);
  const defaults = { trendWeight: 24, momentumWeight: 16, volumeWeight: 12, riskWeight: 16, stabilityWeight: 12, fundamentalWeight: 20, buyScore: 75, holdScore: 60, sellScore: 45, reducePositionPct: 50, atrStopMultiplier: 2, atrTakeProfitMultiplier: 4, maxHoldingDays: 20, cooldownDays: 3 };
  const form = reactive({ ...defaults });
  const factors = [
    { key: 'trendWeight', name: '趋势', description: '现价、MA20 与 MA60 的多周期排列', tooltip: '衡量价格方向是否明确。短期均线位于长期均线上方且价格保持在均线上方时，趋势得分更高。', icon: LineChartOutlined, color: '#1677ff', background: '#eaf3ff' },
    { key: 'momentumWeight', name: '动量', description: 'RSI14 与近 20 日涨跌幅', tooltip: '衡量价格上涨或下跌的速度与力度。动量高表示近期买方力量较强，但过高也可能意味着短期过热。', icon: ThunderboltOutlined, color: '#d46b08', background: '#fff4e8' },
    { key: 'volumeWeight', name: '量价', description: '近 5 日与 20 日平均成交量之比', tooltip: '观察成交量是否配合价格变化。上涨放量通常比无量上涨更可信，异常放量也可能意味着波动风险。', icon: BarChartOutlined, color: '#08979c', background: '#e8f8f8' },
    { key: 'riskWeight', name: '波动风险', description: 'ATR14 与近 20 日回撤', tooltip: '综合衡量价格波动和近期回撤。该权重越高，策略越偏向回避波动大、回撤深的标的。', icon: SafetyOutlined, color: '#cf1322', background: '#fff0f0' },
    { key: 'stabilityWeight', name: '走势稳定性', description: '近 20 日上涨天数与价格连续性', tooltip: '衡量上涨过程是否平稳连续。稳定性高的标的通常不是依靠少数单日大涨来贡献全部收益。', icon: FundOutlined, color: '#389e0d', background: '#edf8e8' },
    { key: 'fundamentalWeight', name: '基本面', description: '盈利、成长、现金质量与偿债能力', tooltip: '只使用评分日期之前已经披露的财报。普通公司综合ROE、成长、现金流、负债率和利润率；金融行业使用简化模型；ETF和缺失财报不会被按零分处罚。', icon: AuditOutlined, color: '#531dab', background: '#f3efff' },
  ];
  const ruleFields = [
    { key: 'buyScore', name: '买入/加仓分数', min: 1, max: 100, step: 1, suffix: '分', tooltip: '综合评分达到该数值时触发买入；已有持仓时则触发加仓建议。分数越高，入场条件越严格。' },
    { key: 'holdScore', name: '继续持有分数', min: 1, max: 100, step: 1, suffix: '分', tooltip: '评分低于买入线但仍达到该数值时，保持当前仓位，不新增也不减少。' },
    { key: 'sellScore', name: '清仓分数线', min: 1, max: 100, step: 1, suffix: '分', tooltip: '评分低于该数值时触发全部卖出建议，用于退出已经明显转弱的持仓。' },
    { key: 'reducePositionPct', name: '减仓比例', min: 1, max: 100, step: 1, suffix: '%', tooltip: '评分处于清仓线与持有线之间时，建议卖出当前持仓的比例，而不是直接清仓。' },
    { key: 'atrStopMultiplier', name: 'ATR 止损倍数', min: 0.1, max: 10, step: 0.1, precision: 1, suffix: 'ATR', tooltip: 'ATR 是平均真实波幅。止损价通常按买入价减去 ATR 乘以该倍数计算；倍数越小，止损越紧。' },
    { key: 'atrTakeProfitMultiplier', name: 'ATR 止盈倍数', min: 0.1, max: 20, step: 0.1, precision: 1, suffix: 'ATR', tooltip: '止盈价通常按买入价加上 ATR 乘以该倍数计算；倍数越大，目标收益更高，但触发概率更低。' },
    { key: 'maxHoldingDays', name: '最大持有天数', min: 1, max: 500, step: 1, suffix: '交易日', tooltip: '从买入开始计算的最长持仓时间。到期后即使没有触发评分卖出，也会给出退出建议。' },
    { key: 'cooldownDays', name: '卖出冷静期', min: 0, max: 60, step: 1, suffix: '交易日', tooltip: '卖出后暂不重新买入同一标的的交易日数量，用于减少短期内反复买卖。' },
  ];
  const total = computed(() => factors.reduce((sum, item) => sum + Number(form[item.key] || 0), 0));
  const activeVersion = computed(() => versions.value.find((item) => item.activeFlag));
  const filteredVersions = computed(() => {
    const keyword = versionKeyword.value.trim().toLowerCase();
    if (!keyword) return versions.value;
    return versions.value.filter((item) => [
      item.versionName,
      item.remark,
      item.createTime,
      item.activeFlag ? '当前启用' : '',
      `${item.trendWeight}/${item.momentumWeight}/${item.volumeWeight}/${item.riskWeight}/${item.stabilityWeight}/${item.fundamentalWeight}`,
      `${item.buyScore}/${item.holdScore}/${item.sellScore}`,
      `止损${item.atrStopMultiplier}ATR`,
      `止盈${item.atrTakeProfitMultiplier}ATR`,
    ].some((value) => String(value ?? '').toLowerCase().includes(keyword)));
  });
  const versionPagination = computed(() => ({
    current: versionPage.value,
    pageSize: versionPageSize.value,
    total: filteredVersions.value.length,
    showSizeChanger: true,
    pageSizeOptions: ['5', '10', '20', '50'],
    showTotal: (totalCount) => `共 ${totalCount} 个版本`,
  }));
  const versionColumns = [
    { title: '版本', dataIndex: 'versionName', width: 320 }, { title: '验证状态', dataIndex: 'validationStatus', width: 220 },
    { title: '六项权重', dataIndex: 'weights', width: 210 },
    { title: '核心规则', dataIndex: 'rules', width: 280 }, { title: '创建时间', dataIndex: 'createTime', width: 170 },
    { title: '操作', dataIndex: 'action', width: 230, fixed: 'right' },
  ];

  function validationLabel(value) { return ({ UNVALIDATED: '未验证', FAILED: '滚动验证失败（可风险启用）', READY_FOR_PAPER: '可进入模拟盘', PAPER_VALIDATED: '模拟验证通过', LEGACY_ACTIVE: '历史启用版本' })[value] || '未验证'; }
  function validationColor(value) { return ({ UNVALIDATED: 'default', FAILED: 'error', READY_FOR_PAPER: 'processing', PAPER_VALIDATED: 'success', LEGACY_ACTIVE: 'warning' })[value] || 'default'; }

  function restoreDefaults() {
    Object.assign(form, defaults);
    message.info('已恢复默认值；需要保存为新版本并启用后才会生效');
  }

  async function load() { Object.assign(form, (await quantDecisionApi.getFactorConfig()).data); await loadVersions(); }
  async function loadVersions() {
    versions.value = (await quantDecisionApi.listStrategyVersions()).data || [];
    const maxPage = Math.max(1, Math.ceil(filteredVersions.value.length / versionPageSize.value));
    versionPage.value = Math.min(versionPage.value, maxPage);
  }
  function handleVersionTableChange(pagination) {
    versionPage.value = pagination.current || 1;
    versionPageSize.value = pagination.pageSize || 5;
  }
  function buildDefaultVersionName() {
    const now = new Date();
    const pad = (value) => String(value).padStart(2, '0');
    return `策略版本-${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}-${pad(now.getHours())}${pad(now.getMinutes())}`;
  }
  function validateConfigBeforeVersion() {
    if (total.value !== 100) {
      message.warning('六项因子权重总和必须为100');
      return false;
    }
    if (!(Number(form.buyScore) > Number(form.holdScore) && Number(form.holdScore) > Number(form.sellScore))) {
      message.warning('买入分数必须大于持有分数，持有分数必须大于清仓分数');
      return false;
    }
    return true;
  }
  function openVersionDialog() {
    if (!validateConfigBeforeVersion()) return;
    if (!versionForm.versionName.trim()) versionForm.versionName = buildDefaultVersionName();
    versionVisible.value = true;
  }
  function loadVersion(record) { Object.assign(form, record); message.info(`已载入“${record.versionName}”参数，尚未修改当前启用配置`); }
  async function saveVersion() {
    if (!validateConfigBeforeVersion()) return;
    if (!versionForm.versionName.trim()) return message.warning('请填写版本名称');
    if (!versionForm.remark.trim()) return message.warning('请填写本次参数调整原因');
    versionSaving.value = true;
    try { await quantDecisionApi.saveStrategyVersion({ ...form, ...versionForm }); message.success('策略版本已保存'); versionVisible.value = false; Object.assign(versionForm, { versionName: '', remark: '' }); await loadVersions(); }
    finally { versionSaving.value = false; }
  }
  async function runLayerValidation() {
    if (!validateConfigBeforeVersion()) return;
    layerLoading.value = true;
    try {
      const [startDate, endDate] = layerDateRange.value || [];
      const strategyVersionId = form.versionId || activeVersion.value?.versionId || null;
      const response = await quantDecisionApi.validateFactorLayer({
        ...layerForm,
        strategyVersionId,
        startDate: startDate ? startDate.format('YYYY-MM-DD') : undefined,
        endDate: endDate ? endDate.format('YYYY-MM-DD') : undefined,
      });
      layerResult.value = response.data;
      message.success('因子分层验证完成');
    } finally {
      layerLoading.value = false;
    }
  }
  async function activateVersion(record) {
    if (!record.activationAllowed) return message.warning(record.activationBlockReason || '该版本尚未通过滚动验证');
    if (record.validationStatus === 'FAILED') {
      return Modal.confirm({
        title: '启用滚动验证失败版本？',
        content: `“${record.versionName}”最近一次滚动验证未通过。启用后会立即影响候选池、个股决策和后续计划，仅建议用于研究或模拟观察。`,
        okText: '确认风险并启用',
        okType: 'danger',
        cancelText: '取消',
        onOk: () => doActivateVersion(record),
      });
    }
    await doActivateVersion(record);
  }
  async function doActivateVersion(record) {
    await quantDecisionApi.activateStrategyVersion(record.versionId);
    message.success(`已启用“${record.versionName}”`);
    await load();
  }
  async function copyVersion(record) { await quantDecisionApi.copyStrategyVersion(record.versionId); message.success('版本副本已创建'); await loadVersions(); }
  async function deleteVersion(record) { await quantDecisionApi.deleteStrategyVersion(record.versionId); message.success('策略版本已删除'); await loadVersions(); }
  watch(versionKeyword, () => { versionPage.value = 1; });
  onMounted(async () => {
    await load();
    pageMounted.value = true;
  });
  onActivated(() => {
    if (pageMounted.value) loadVersions();
  });
</script>

<style scoped lang="less">
  .factor-config-page { min-height: 100%; padding: 20px 24px 36px; background: #f5f7f9; color: #20242a; }
  .page-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 24px; margin-bottom: 16px; }
  .page-title h1 { margin: 0; font-size: 22px; letter-spacing: 0; }
  .page-title p { margin: 4px 0 0; color: #707780; }
  .header-actions { flex-shrink: 0; }
  .status-strip { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); width: 100%; margin: 16px auto 0; border: 1px solid #e0e5eb; border-radius: 6px; background: #fff; overflow: hidden; }
  .status-item { min-width: 0; min-height: 88px; padding: 15px 18px; border-right: 1px solid #edf0f3; display: flex; flex-direction: column; justify-content: center; }
  .status-item:last-child { border-right: 0; }
  .status-item > span { color: #707780; font-size: 12px; }
  .status-item > div { display: flex; align-items: center; gap: 8px; margin-top: 5px; }
  .status-item strong { display: block; margin-top: 5px; font-size: 18px; line-height: 1.35; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .status-item > div strong { margin-top: 0; }
  .status-item strong.invalid { color: #cf1322; }
  .status-item small { margin-top: 2px; color: #8b9199; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .config-workspace { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); align-items: stretch; gap: 18px; width: 100%; margin: 0 auto; }
  .config-column { min-width: 0; display: flex; flex-direction: column; }
  .section-heading { width: 100%; margin: 22px auto 9px; display: flex; align-items: baseline; justify-content: space-between; gap: 16px; }
  .section-heading h2 { margin: 0; font-size: 16px; letter-spacing: 0; }
  .section-heading span { color: #8b9199; font-size: 12px; }
  .version-heading > div { display: flex; align-items: baseline; gap: 12px; }
  .version-search { width: min(360px, 42vw); }
  .config-panel { width: 100%; border: 1px solid #e0e5eb; border-radius: 6px; background: #fff; overflow: hidden; }
  .config-column .config-panel { flex: 1; }
  .factor-item { min-height: 82px; padding: 14px 16px; border-bottom: 1px solid #edf0f3; display: grid; grid-template-columns: 40px minmax(0, 1fr) minmax(70px, 150px) 112px; align-items: center; gap: 12px; transition: background-color 0.2s ease; }
  .factor-item:hover { background: #fafbfd; }
  .factor-icon { width: 40px; height: 40px; border-radius: 6px; display: grid; place-items: center; font-size: 20px; }
  .factor-name { min-width: 0; display: flex; flex-direction: column; align-items: flex-start; }
  .factor-name > span { margin-top: 4px; color: #7a8089; font-size: 12px; }
  .term-label { display: inline-flex; align-items: center; gap: 6px; cursor: help; }
  .term-label > span { color: #9aa1aa; font-size: 13px; }
  .factor-meter :deep(.ant-progress-inner) { background: #edf0f3; }
  .factor-item :deep(.ant-input-number-group-wrapper) { width: 112px; }
  .total-row { min-height: 68px; padding: 12px 18px; background: #fafbfc; display: flex; align-items: center; justify-content: space-between; gap: 20px; }
  .total-row > div { display: flex; flex-direction: column; }
  .total-row small { margin-top: 2px; color: #8b9199; }
  .total-row strong { color: #168f63; font-size: 18px; }
  .total-row strong.invalid { color: #cf1322; }
  .strategy-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 2px 32px; padding: 22px 20px 4px; }
  .config-workspace .strategy-panel { display: flex; flex-direction: column; }
  .config-workspace .strategy-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 0 28px; padding: 22px 24px 8px; }
  .strategy-grid :deep(.ant-form-item) { min-width: 0; margin-bottom: 16px; display: grid; grid-template-columns: minmax(130px, 150px) minmax(110px, 1fr); align-items: center; }
  .strategy-grid :deep(.ant-form-item-label) { min-width: 0; text-align: left; overflow: visible; }
  .strategy-grid :deep(.ant-form-item-label > label) { width: 100%; color: #30343a; }
  .strategy-grid :deep(.ant-input-number-group-wrapper) { width: 100%; }
  .rule-flow { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); border-top: 1px solid #edf0f3; background: #fafbfc; }
  .rule-step { min-height: 66px; padding: 12px 16px; border-right: 1px solid #edf0f3; display: flex; flex-direction: column; justify-content: center; }
  .rule-step:last-child { border-right: 0; }
  .rule-step span { color: #7a8089; font-size: 12px; }
  .rule-step strong { margin-top: 3px; font-size: 14px; }
  .rule-step.buy strong { color: #cf1322; }
  .rule-step.hold strong { color: #168f63; }
  .rule-step.reduce strong { color: #d46b08; }
  .rule-step.sell strong { color: #722ed1; }
  .layer-panel { width: 100%; margin: 0 auto; padding: 16px; border: 1px solid #e4e8ed; border-radius: 6px; background: #fff; }
  .layer-form { display: flex; flex-wrap: wrap; gap: 10px; align-items: center; }
  .layer-control { width: 150px; }
  .layer-date { width: 260px; }
  .layer-alert { margin-top: 14px; }
  .layer-meta { margin-top: 12px; display: flex; flex-wrap: wrap; gap: 8px 18px; color: #68717d; font-size: 12px; }
  .factor-layer-list { margin-top: 14px; display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; }
  .factor-layer-card { min-width: 0; padding: 14px; border: 1px solid #edf0f3; border-radius: 6px; background: #fafbfc; }
  .factor-layer-card header { display: flex; align-items: flex-start; justify-content: space-between; gap: 10px; }
  .factor-layer-card strong { display: block; font-size: 15px; }
  .factor-layer-card small { color: #87909b; }
  .factor-layer-card p { margin: 8px 0 10px; color: #59636f; font-size: 12px; }
  .layer-buckets { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 6px; }
  .layer-bucket { min-width: 0; padding: 8px; border-radius: 5px; background: #fff; border: 1px solid #edf0f3; display: flex; flex-direction: column; gap: 2px; }
  .layer-bucket span { color: #7a8089; font-size: 12px; }
  .layer-bucket strong { font-size: 14px; }  .correlation-block { margin-top: 16px; padding-top: 14px; border-top: 1px solid #edf0f3; }
  .correlation-block h3 { margin: 0; font-size: 15px; }
  .correlation-block p { margin: 6px 0 10px; color: #68717d; font-size: 12px; }
  .correlation-list { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px; }
  .correlation-item { min-width: 0; padding: 10px; border: 1px solid #edf0f3; border-radius: 6px; background: #fff; display: grid; gap: 3px; }
  .correlation-item span { color: #30343a; font-weight: 600; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .correlation-item strong { color: #b42330; font-size: 16px; }
  .correlation-item small { color: #87909b; }  .version-panel { width: 100%; margin: 0 auto; border: 1px solid #e4e8ed; border-radius: 6px; background: #fff; overflow: hidden; }
  .version-title-row { min-width: 0; display: flex; align-items: center; gap: 8px; }
  .version-title-row strong { display: block; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .version-title-row :deep(.ant-tag) { flex-shrink: 0; }
  .version-remark { display: -webkit-box; margin-top: 5px; overflow: hidden; color: #7a8089; font-size: 12px; line-height: 1.55; -webkit-box-orient: vertical; -webkit-line-clamp: 2; }
  @media (max-width: 1100px) {
    .config-workspace { grid-template-columns: 1fr; gap: 0; }
    .config-workspace .strategy-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 2px 28px; }
  }
  @media (max-width: 900px) {
    .factor-item { grid-template-columns: 44px minmax(180px, 1fr) 128px; }
    .factor-meter { display: none; }
    .config-workspace .strategy-grid { grid-template-columns: 1fr; }
  }
  @media (max-width: 640px) {
    .factor-config-page { padding: 12px; }
    .page-header { align-items: stretch; gap: 12px; flex-direction: column; }
    .header-actions :deep(.ant-space-item) { flex: 1; }
    .header-actions :deep(.ant-btn) { width: 100%; }
    .status-strip { grid-template-columns: 1fr; }
    .status-item { min-height: 72px; border-right: 0; border-bottom: 1px solid #edf0f3; }
    .status-item:last-child { border-bottom: 0; }
    .section-heading span { display: none; }
    .version-heading { align-items: stretch; flex-direction: column; }
    .version-search { width: 100%; }
    .factor-item { grid-template-columns: 40px minmax(0, 1fr) 112px; gap: 10px; padding: 13px 12px; }
    .factor-icon { width: 36px; height: 36px; }
    .factor-item :deep(.ant-input-number-group-wrapper) { width: 112px; }
    .strategy-grid { padding: 16px 12px 2px; }
    .strategy-grid :deep(.ant-form-item) { grid-template-columns: 1fr; gap: 7px; }
    .rule-flow { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .layer-form { display: grid; grid-template-columns: 1fr; }
    .layer-control, .layer-date { width: 100%; }
    .factor-layer-list { grid-template-columns: 1fr; }
    .layer-buckets { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .correlation-list { grid-template-columns: 1fr; }
    .rule-step:nth-child(2) { border-right: 0; }
    .rule-step:nth-child(-n+2) { border-bottom: 1px solid #edf0f3; }
  }
</style>
