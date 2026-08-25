<template>
  <a-modal
    v-model:open="visible"
    width="min(1240px, calc(100vw - 32px))"
    title="K线形态参数版本"
    :footer="null"
    :body-style="{ maxHeight: 'calc(100vh - 150px)', overflowY: 'auto' }"
    destroy-on-close
  >
    <a-alert
      type="info"
      show-icon
      message="参数只允许在草稿中修改；发布前必须使用该草稿完成严格时点样本外验证，发布和回滚都保留审计记录。"
    />

    <template v-if="view === 'list'">
      <div class="active-strip">
        <div>
          <a-tooltip title="当前被形态研判和普通形态回测实际使用的参数版本。">
            <span class="term-label">当前生效<QuestionCircleOutlined /></span>
          </a-tooltip>
          <strong>{{ activeVersion?.versionName || '系统稳健默认参数' }}</strong>
        </div>
        <div>
          <a-tooltip title="参数内容的唯一版本标识，用于追踪一次研判采用了哪套配置。">
            <span class="term-label">参数版本<QuestionCircleOutlined /></span>
          </a-tooltip>
          <strong>{{ activeVersion?.configVersion || '--' }}</strong>
        </div>
        <div>
          <a-tooltip title="该版本通过样本外验证并正式启用的时间；默认配置尚未发布时显示“默认配置”。">
            <span class="term-label">发布时间<QuestionCircleOutlined /></span>
          </a-tooltip>
          <strong>{{ activeVersion?.publishTime || '默认配置' }}</strong>
        </div>
        <a-button type="primary" @click="newDraft"><PlusOutlined />新建草稿</a-button>
      </div>

      <a-table
        size="small"
        row-key="versionId"
        :columns="columns"
        :data-source="versions"
        :loading="loading"
        :pagination="{ pageSize: 6, showSizeChanger: true }"
        :scroll="{ x: 1080 }"
      >
        <template #headerCell="{ column }">
          <a-tooltip v-if="column.help" :title="column.help">
            <span class="table-header-help">{{ column.title }}<QuestionCircleOutlined /></span>
          </a-tooltip>
        </template>
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'versionName'">
            <strong>{{ record.versionName }}</strong>
            <div class="muted">{{ record.configVersion }}</div>
          </template>
          <template v-else-if="column.dataIndex === 'status'">
            <a-tag :color="statusMeta(record.status).color">{{ statusMeta(record.status).label }}</a-tag>
            <a-tag v-if="record.activeFlag" color="success">当前生效</a-tag>
          </template>
          <template v-else-if="column.dataIndex === 'validationStatus'">
            <a-tag :color="validationMeta(record.validationStatus).color">{{ validationMeta(record.validationStatus).label }}</a-tag>
            <a-tooltip :title="record.validationNote || record.publishBlockReason">
              <div class="validation-note">{{ record.validationNote || record.publishBlockReason || '--' }}</div>
            </a-tooltip>
            <div v-if="record.validationRunId" class="validation-run">运行 #{{ record.validationRunId }}</div>
          </template>
          <template v-else-if="column.dataIndex === 'changeReason'">
            <a-tooltip :title="record.changeReason"><div class="reason">{{ record.changeReason }}</div></a-tooltip>
          </template>
          <template v-else-if="column.dataIndex === 'action'">
            <a-space class="action-space" size="small" wrap>
              <a-button v-if="record.status === 'DRAFT'" type="link" size="small" @click="editDraft(record)">编辑</a-button>
              <a-button v-if="record.status === 'DRAFT'" type="link" size="small" @click="validateDraft(record)">验证</a-button>
              <a-tooltip v-if="record.status === 'DRAFT'" :title="record.publishBlockReason || '验证门禁已通过'">
                <span><a-button type="link" size="small" :disabled="!record.publishAllowed" @click="publish(record)">发布</a-button></span>
              </a-tooltip>
              <a-button type="link" size="small" @click="copyVersion(record)">复制</a-button>
              <a-button v-if="record.status === 'ARCHIVED'" type="link" size="small" @click="openRollback(record)">回滚</a-button>
              <a-popconfirm v-if="record.status === 'DRAFT'" title="确认删除这个未发布草稿吗？" @confirm="deleteDraft(record)">
                <a-button type="link" size="small" danger>删除</a-button>
              </a-popconfirm>
            </a-space>
          </template>
        </template>
      </a-table>
    </template>

    <template v-else>
      <div class="editor-header">
        <a-button type="text" @click="backToList"><ArrowLeftOutlined /></a-button>
        <div><strong>{{ editor.versionId ? '编辑草稿' : '新建形态参数草稿' }}</strong><span>保存后旧验证证据会失效</span></div>
        <a-button type="primary" :loading="saving" @click="saveDraft"><SaveOutlined />保存草稿</a-button>
      </div>
      <a-form layout="vertical" class="version-base-form">
        <a-form-item label="版本名称" required><a-input v-model:value="editor.versionName" maxlength="100" /></a-form-item>
        <a-form-item label="变更原因" required><a-textarea v-model:value="editor.changeReason" :rows="2" maxlength="500" /></a-form-item>
      </a-form>
      <a-tabs v-model:activeKey="editorTab">
        <a-tab-pane key="parameters" tab="参数配置">
          <div class="swing-visual-guide">
            <div class="guide-heading">
              <div>
                <strong>摆动高低点参数解读</strong>
                <span>窗口越小越灵敏，振幅/ATR过滤越大越稳健；这里用于理解参数方向，不代表真实胜率。</span>
              </div>
              <a-tag color="blue">普通用户建议只读</a-tag>
            </div>
            <div class="guide-card-grid">
              <div v-for="card in swingGuideCards" :key="card.period" class="guide-card">
                <div class="guide-card-title"><strong>{{ card.label }}</strong><a-tag :color="card.color">{{ card.sensitivity }}</a-tag></div>
                <div class="guide-bars">
                  <div><span>摆动窗口</span><i><b :style="{ width: card.windowWidth }"></b></i><em>{{ card.window }} 根</em></div>
                  <div><span>最低振幅</span><i><b :style="{ width: card.swingWidth }"></b></i><em>{{ card.minSwingText }}</em></div>
                  <div><span>ATR过滤</span><i><b :style="{ width: card.atrWidth }"></b></i><em>{{ card.atrText }}</em></div>
                </div>
                <p>{{ card.explain }}</p>
              </div>
            </div>
          </div>
          <div v-for="group in parameterGroups" :key="group.key" class="parameter-group">
            <div class="group-heading"><strong>{{ group.label }}</strong><span>{{ group.description }}</span></div>
            <div class="parameter-grid">
              <a-form-item v-for="field in group.fields" :key="field.key">
                <template #label>
                  <a-tooltip :title="fieldHelp(field, group)" placement="topLeft">
                    <span class="term-label parameter-label">{{ field.label }}<QuestionCircleOutlined /></span>
                  </a-tooltip>
                </template>
                <a-switch
                  v-if="field.type === 'boolean'"
                  v-model:checked="editor.parameters[field.key]"
                  checked-children="启用"
                  un-checked-children="关闭"
                />
                <a-input-number
                  v-else
                  v-model:value="editor.parameters[field.key]"
                  :min="field.min"
                  :max="field.max"
                  :step="field.step"
                  :precision="field.precision"
                  :addon-after="field.suffix"
                  style="width: 100%"
                />
              </a-form-item>
            </div>
          </div>
        </a-tab-pane>
        <a-tab-pane key="diff" :tab="'差异预览 (' + differences.length + ')'">
          <a-alert
            v-if="!differences.length"
            type="info"
            show-icon
            message="当前草稿与生效版本没有参数差异"
          />
          <a-table
            v-else
            size="small"
            row-key="key"
            :columns="diffColumns"
            :data-source="differences"
            :pagination="false"
          />
        </a-tab-pane>
      </a-tabs>
    </template>

    <a-modal v-model:open="rollbackVisible" title="回滚为新发布版本" :confirm-loading="rollbackLoading" @ok="rollback">
      <a-alert type="warning" show-icon :message="'目标版本：' + (rollbackTarget?.versionName || '--')" />
      <a-form layout="vertical" class="rollback-form">
        <a-form-item label="回滚原因" required>
          <a-textarea v-model:value="rollbackReason" :rows="3" maxlength="500" placeholder="说明本次回滚原因和观察到的问题" />
        </a-form-item>
      </a-form>
    </a-modal>
  </a-modal>
</template>

<script setup>
  import { computed, reactive, ref } from 'vue';
  import { Modal, message } from 'ant-design-vue';
  import { ArrowLeftOutlined, PlusOutlined, QuestionCircleOutlined, SaveOutlined } from '@ant-design/icons-vue';
  import { quantApi } from '/@/api/business/quant/quant-api';
  import { smartSentry } from '/@/lib/smart-sentry';

  const emit = defineEmits(['validate']);
  const visible = ref(false);
  const loading = ref(false);
  const saving = ref(false);
  const view = ref('list');
  const editorTab = ref('parameters');
  const activeVersion = ref();
  const versions = ref([]);
  const rollbackVisible = ref(false);
  const rollbackLoading = ref(false);
  const rollbackTarget = ref();
  const rollbackReason = ref('');
  const editor = reactive({ versionId: undefined, baseVersionId: undefined, versionName: '', changeReason: '', parameters: {} });

  const n = (key, label, min, max, step = 1, suffix, precision) => ({ key, label, min, max, step, suffix, precision });
  const b = (key, label) => ({ key, label, type: 'boolean' });
  const parameterGroups = [
    {
      key: 'swing', label: '摆动点与周期分层', description: '不同周期使用独立窗口和振幅，避免一套参数套用全部周期',
      fields: [
        n('swingWindowDay', '日线摆动窗口', 1, 20, 1, '根'), n('swingWindowWeek', '周线摆动窗口', 1, 20, 1, '根'), n('swingWindowMonth', '月线摆动窗口', 1, 20, 1, '根'),
        n('minSwingPctDay', '日线最小振幅', 0.001, 0.3, 0.001, '比例', 3), n('minSwingPctWeek', '周线最小振幅', 0.001, 0.3, 0.001, '比例', 3), n('minSwingPctMonth', '月线最小振幅', 0.001, 0.3, 0.001, '比例', 3),
        n('minSwingAtrMultiplier', '最小振幅ATR倍数', 0, 10, 0.05, 'ATR', 2),
      ],
    },
    {
      key: 'trend', label: '前置趋势', description: '反转形态必须核对形成前的趋势方向',
      fields: [
        n('preTrendLookback', '前置趋势回看', 5, 250, 1, '根'), n('preTrendMinSlopePct', '最低归一化斜率', 0, 0.5, 0.005, '比例', 3), n('preTrendPenalty', '方向不匹配扣分', 0, 50, 1, '分'),
      ],
    },
    {
      key: 'breakout', label: '突破确认与波动率分层', description: '高波动环境自动提高突破缓冲和连续确认要求',
      fields: [
        n('confirmationBarsDay', '日线确认根数', 1, 10, 1, '根'), n('confirmationBarsWeek', '周线确认根数', 1, 10, 1, '根'), n('confirmationBarsMonth', '月线确认根数', 1, 10, 1, '根'),
        n('breakoutAtrMultiplierDay', '日线突破缓冲', 0, 5, 0.05, 'ATR', 2), n('breakoutAtrMultiplierWeek', '周线突破缓冲', 0, 5, 0.05, 'ATR', 2), n('breakoutAtrMultiplierMonth', '月线突破缓冲', 0, 5, 0.05, 'ATR', 2),
        n('breakoutMinPct', '最低价格缓冲', 0, 0.2, 0.001, '比例', 3), n('softFailureAtrMultiplier', '软失效缓冲', 0, 5, 0.05, 'ATR', 2),
        n('highVolatilityAtrPct', '高波动ATR阈值', 0.5, 30, 0.1, '%', 1), n('highVolatilityExtraConfirmationBars', '高波动额外确认', 0, 5, 1, '根'),
        n('highVolatilityBreakoutAtrExtra', '高波动额外缓冲', 0, 3, 0.05, 'ATR', 2), n('rangeExtraConfirmationBars', '震荡额外确认', 0, 5, 1, '根'),
      ],
    },
    {
      key: 'volume', label: '量价、缺口与结构', description: '控制突破放量、缩量结构、缺口证据和重叠形态裁决',
      fields: [
        n('upVolumeRatioMin', '向上突破量比下限', 0.1, 20, 0.1, '倍', 1), n('upVolumeRatioMax', '向上突破量比上限', 0.1, 20, 0.1, '倍', 1),
        n('structureVolumeRatioMax', '结构缩量上限', 0, 2, 0.05, '倍', 2), n('volumeEvidenceBonus', '量价匹配加分', 0, 30, 1, '分'), n('volumeRiskPenalty', '量价风险扣分', 0, 30, 1, '分'),
        n('gapBreakoutBonus', '突破缺口加分', 0, 30, 1, '分'), n('gapExhaustionPenalty', '衰竭缺口扣分', 0, 30, 1, '分'),
        n('overlapThreshold', '重叠裁决比例', 0.3, 1, 0.01, '比例', 2), n('minStructureTimeSymmetry', '最低时间对称度', 0, 1, 0.01, '比例', 2), n('maxStructureLegRatio', '腿段最大周期比', 1, 20, 0.1, '倍', 1),
      ],
    },
    {
      key: 'target', label: '目标位与生命周期', description: '保守目标、理论目标、过期及情景路径边界',
      fields: [
        n('targetLevelLookback', '关键价位回看', 20, 1000, 1, '根'), n('targetLevelMinTouches', '关键价位最少触碰', 2, 20, 1, '次'),
        n('targetLevelTolerancePct', '价位聚合偏差', 0, 0.2, 0.001, '比例', 3), n('targetLevelToleranceAtr', '价位ATR偏差', 0, 5, 0.05, 'ATR', 2),
        n('targetOvershootAtrMultiplier', '目标超越缓冲', 0, 10, 0.1, 'ATR', 1), n('maxScenarioFirstStepAtr', '情景首节点上限', 1, 30, 0.5, 'ATR', 1),
        n('targetExhaustionBarsDay', '日线目标耗尽', 1, 250, 1, '根'), n('targetExhaustionBarsWeek', '周线目标耗尽', 1, 100, 1, '根'), n('targetExhaustionBarsMonth', '月线目标耗尽', 1, 60, 1, '根'),
        n('staleBarsDay', '日线信号过期', 1, 500, 1, '根'), n('staleBarsWeek', '周线信号过期', 1, 250, 1, '根'), n('staleBarsMonth', '月线信号过期', 1, 120, 1, '根'),
      ],
    },
    {
      key: 'market', label: '市场环境与大周期', description: '环境和大周期只调整参考强度，不把分数表达为真实胜率',
      fields: [
        b('marketRegimeFilterEnabled', '启用市场环境过滤'), n('marketRegimeLookback', '市场环境回看', 10, 500, 1, '根'), n('marketTrendSlopePct', '趋势环境斜率', 0, 0.5, 0.005, '比例', 3),
        n('minAverageAmountDay', '日线最低平均成交额', 0, 100000000000, 1000000, '元'), n('minAverageAmountWeek', '周线最低平均成交额', 0, 500000000000, 1000000, '元'), n('minAverageAmountMonth', '月线最低平均成交额', 0, 1000000000000, 1000000, '元'),
        n('marketAlignmentBonus', '环境同向加分', 0, 30, 1, '分'), n('marketConflictPenalty', '环境冲突扣分', 0, 50, 1, '分'), n('highVolatilityPenalty', '高波动扣分', 0, 50, 1, '分'), n('lowLiquidityPenalty', '低流动性扣分', 0, 50, 1, '分'),
        b('higherPeriodFilterEnabled', '启用大周期过滤'), n('higherPeriodLookback', '大周期回看', 5, 250, 1, '根'), n('higherPeriodTrendSlopePct', '大周期趋势斜率', 0, 0.5, 0.005, '比例', 3),
        n('higherPeriodAlignmentBonus', '大周期同向加分', 0, 30, 1, '分'), n('higherPeriodConflictPenalty', '大周期冲突扣分', 0, 50, 1, '分'),
      ],
    },
    {
      key: 'backtest', label: '样本外发布门槛', description: '这些门槛决定草稿是否可进入人工发布评审',
      fields: [
        n('backtestMinWindowSamples', '单窗口最低样本', 1, 1000, 1, '个'), n('backtestMinHitRatePct', '最低目标命中率', 0, 100, 1, '%'),
        n('backtestMinAverageReturnPct', '最低平均方向收益', -100, 100, 0.1, '%', 1), n('backtestMaxDrawdownPct', '最大事件序列回撤', 0, 100, 1, '%'), n('backtestMaxFalseBreakoutPct', '最大硬失效率', 0, 100, 1, '%'),
      ],
    },
  ];

  const parameterTermHelp = {
    swingWindowDay: '日线局部高低点左右各比较的K线根数。数值越小越敏感，识别更多但噪声也更多。',
    swingWindowWeek: '周线局部高低点左右各比较的K线根数，用于过滤周线级别的小波动。',
    swingWindowMonth: '月线局部高低点左右各比较的K线根数，用于识别更长期的主要转折。',
    minSwingPctDay: '相邻日线摆动点至少需要达到的价格振幅，低于该比例的波动会被当作噪声。',
    minSwingPctWeek: '相邻周线摆动点的最低价格振幅门槛。',
    minSwingPctMonth: '相邻月线摆动点的最低价格振幅门槛。',
    minSwingAtrMultiplier: '用ATR衡量的最小摆动幅度。ATR代表平均真实波幅，数值越大，过滤越严格。',
    preTrendLookback: '识别形态前向前检查趋势的K线数量，用来确认头肩顶、双底等形态出现的位置是否合理。',
    preTrendMinSlopePct: '前置趋势必须达到的最低归一化斜率；低于门槛时视为趋势不明确。',
    preTrendPenalty: '形态方向与前置趋势不匹配时，从可信评分中扣除的分数。',
    confirmationBarsDay: '日线收盘突破后至少连续站稳的K线根数，用于过滤单根K线假突破。',
    confirmationBarsWeek: '周线收盘突破后至少连续站稳的K线根数。',
    confirmationBarsMonth: '月线收盘突破后至少连续站稳的K线根数。',
    breakoutAtrMultiplierDay: '日线收盘价越过颈线或边界时必须额外超过的ATR倍数，避免把影线刺破当成有效突破。',
    breakoutAtrMultiplierWeek: '周线有效突破需要超过边界的ATR缓冲倍数。',
    breakoutAtrMultiplierMonth: '月线有效突破需要超过边界的ATR缓冲倍数。',
    breakoutMinPct: '即使ATR很小，突破价格仍必须超过边界的最低比例。',
    softFailureAtrMultiplier: '价格短暂退回形态内部但尚未完全失效时允许的ATR缓冲范围。',
    highVolatilityAtrPct: 'ATR占价格比例达到该值时，行情被划分为高波动环境。',
    highVolatilityExtraConfirmationBars: '高波动环境下额外增加的站稳确认K线根数。',
    highVolatilityBreakoutAtrExtra: '高波动环境下额外提高的突破ATR缓冲。',
    rangeExtraConfirmationBars: '震荡环境中额外要求的确认根数，用于减少来回假突破。',
    upVolumeRatioMin: '向上突破时，当前成交量相对基准均量至少需要达到的倍数。',
    upVolumeRatioMax: '向上突破量比的合理上限；超过上限可能是脉冲放量或诱多，会降低可信度。',
    structureVolumeRatioMax: '形态整理或第二个底部相对前段成交量的最大倍数，用来验证缩量结构。',
    volumeEvidenceBonus: '突破放量、结构缩量等量价关系符合预期时增加的可信分。',
    volumeRiskPenalty: '量价关系异常或疑似巨量诱多时扣除的可信分。',
    gapBreakoutBonus: '突破边界同时出现有效突破缺口时增加的可信分。',
    gapExhaustionPenalty: '出现衰竭缺口、行情可能接近尾声时扣除的可信分。',
    overlapThreshold: '两个形态覆盖区间达到该比例时视为重叠，只保留优先级和可信度更高的信号。',
    minStructureTimeSymmetry: '形态左右两侧在时间跨度上的最低相似程度，过低通常代表结构畸形。',
    maxStructureLegRatio: '形态内部最长腿段与最短腿段允许的最大周期比。',
    targetLevelLookback: '计算理论目标前，向历史回看的K线数量，用于寻找前方支撑或压力。',
    targetLevelMinTouches: '一个价格区域至少被触碰多少次，才被认定为有效支撑或压力。',
    targetLevelTolerancePct: '相近历史价位聚合为同一支撑或压力区域时允许的价格偏差。',
    targetLevelToleranceAtr: '使用ATR聚合相近支撑或压力位时允许的波动偏差。',
    targetOvershootAtrMultiplier: '目标区间允许超过历史支撑或压力的ATR缓冲，避免目标被截断得过近。',
    maxScenarioFirstStepAtr: '预测路径第一个节点相对现价允许移动的最大ATR倍数，防止路径出现不现实跳变。',
    targetExhaustionBarsDay: '日线信号达到目标后，继续保留为“目标已兑现”的最长K线根数。',
    targetExhaustionBarsWeek: '周线信号达到目标后的最长保留根数。',
    targetExhaustionBarsMonth: '月线信号达到目标后的最长保留根数。',
    staleBarsDay: '日线形态产生后未触发或未兑现时，超过该根数即标记过期。',
    staleBarsWeek: '周线形态信号的最长有效K线根数。',
    staleBarsMonth: '月线形态信号的最长有效K线根数。',
    marketRegimeFilterEnabled: '开启后会识别趋势、震荡及高波动环境，并据此调整形态可信度。',
    marketRegimeLookback: '判断当前市场环境时使用的历史K线根数。',
    marketTrendSlopePct: '市场趋势达到该归一化斜率后，才被视为明确上涨或下跌环境。',
    minAverageAmountDay: '日线级别允许参与研判的最低平均成交额，用于过滤流动性不足的标的。',
    minAverageAmountWeek: '周线级别的最低平均成交额门槛。',
    minAverageAmountMonth: '月线级别的最低平均成交额门槛。',
    marketAlignmentBonus: '形态方向与市场环境一致时增加的可信分。',
    marketConflictPenalty: '形态方向与市场环境冲突时扣除的可信分。',
    highVolatilityPenalty: '高波动导致形态稳定性下降时扣除的可信分。',
    lowLiquidityPenalty: '成交额低于流动性门槛时扣除的可信分。',
    higherPeriodFilterEnabled: '开启后用更大周期趋势校验当前周期信号，例如用周线过滤日线形态。',
    higherPeriodLookback: '判断大周期趋势时使用的K线根数。',
    higherPeriodTrendSlopePct: '大周期趋势被认定为明确方向所需的最低归一化斜率。',
    higherPeriodAlignmentBonus: '当前形态与大周期趋势同向时增加的可信分。',
    higherPeriodConflictPenalty: '当前形态与大周期趋势冲突时扣除的可信分。',
    backtestMinWindowSamples: '每个滚动样本外验证窗口至少需要包含的独立形态事件数量。',
    backtestMinHitRatePct: '样本外事件到达保守目标的最低比例；它是历史统计门槛，不代表未来胜率。',
    backtestMinAverageReturnPct: '样本外事件按形态方向计算的最低平均收益门槛。',
    backtestMaxDrawdownPct: '按事件顺序累计收益允许出现的最大历史回撤。',
    backtestMaxFalseBreakoutPct: '突破后触发硬失效的事件占比上限，用于限制假突破风险。',
  };

  function fieldHelp(field, group) {
    if (parameterTermHelp[field.key]) return parameterTermHelp[field.key];
    if (field.type === 'boolean') return group.description;
    const range = field.min != null && field.max != null ? ` 可配置范围：${field.min} - ${field.max}${field.suffix || ''}。` : '';
    return `${group.description}。${range}`;
  }

  const swingGuideCards = computed(() => [
    buildSwingGuide('day', '日线', editor.parameters.swingWindowDay, editor.parameters.minSwingPctDay),
    buildSwingGuide('week', '周线', editor.parameters.swingWindowWeek, editor.parameters.minSwingPctWeek),
    buildSwingGuide('month', '月线', editor.parameters.swingWindowMonth, editor.parameters.minSwingPctMonth),
  ]);

  function buildSwingGuide(period, label, windowValue, minSwingPct) {
    const window = Number(windowValue || 0);
    const swingPct = Number(minSwingPct || 0);
    const atr = Number(editor.parameters.minSwingAtrMultiplier || 0);
    const sensitivityScore = Math.max(0, Math.min(100, 100 - window * 4 - swingPct * 180 - atr * 5));
    const sensitivity = sensitivityScore >= 68 ? '较灵敏' : sensitivityScore >= 42 ? '均衡' : '较稳健';
    const color = sensitivityScore >= 68 ? 'orange' : sensitivityScore >= 42 ? 'blue' : 'green';
    const explain = sensitivityScore >= 68
      ? `${label}会识别更多局部高低点，适合观察早期结构，但小波动误识别也会增加。`
      : sensitivityScore >= 42
        ? `${label}在识别数量和噪声过滤之间较均衡，适合作为默认观察口径。`
        : `${label}会过滤更多短期毛刺，形态数量更少但结构通常更稳定。`;
    return {
      period,
      label,
      window,
      sensitivity,
      color,
      windowWidth: percentWidth(window, 20),
      swingWidth: percentWidth(swingPct, 0.3),
      atrWidth: percentWidth(atr, 10),
      minSwingText: formatRatioPercent(swingPct),
      atrText: `${Number.isFinite(atr) ? atr.toFixed(2) : '--'} ATR`,
      explain,
    };
  }

  function percentWidth(value, max) {
    const number = Number(value);
    if (!Number.isFinite(number) || max <= 0) return '0%';
    return `${Math.max(4, Math.min(100, number / max * 100))}%`;
  }

  function formatRatioPercent(value) {
    const number = Number(value);
    if (!Number.isFinite(number)) return '--';
    return `${(number * 100).toFixed(number < 0.01 ? 2 : 1)}%`;
  }

  const fieldMap = computed(() => {
    const result = {};
    parameterGroups.forEach((group) => group.fields.forEach((field) => { result[field.key] = field.label; }));
    return result;
  });
  const differences = computed(() => {
    const active = activeVersion.value?.parameters || {};
    return Object.keys(editor.parameters || {})
      .filter((key) => key !== 'version' && JSON.stringify(active[key]) !== JSON.stringify(editor.parameters[key]))
      .map((key) => ({ key, label: fieldMap.value[key] || key, activeValue: displayValue(active[key]), draftValue: displayValue(editor.parameters[key]) }));
  });

  const columns = [
    { title: '版本', dataIndex: 'versionName', width: 180, help: '版本名称及配置版本号。配置版本号用于研判、回测和审计记录的精确追溯。' },
    { title: '状态', dataIndex: 'status', width: 130, help: '草稿可编辑；已发布为当前或历史正式版本；已归档版本可复制或回滚。' },
    { title: '验证', dataIndex: 'validationStatus', width: 220, help: '严格按历史时点和样本外窗口验证参数，避免使用未来数据。运行编号显示在验证说明下方。' },
    { title: '变更原因', dataIndex: 'changeReason', width: 215, help: '记录为什么修改参数，便于后续比较效果、定位问题和审计。' },
    { title: '更新时间', dataIndex: 'updateTime', width: 150, help: '该版本最近一次保存、验证、发布或归档的时间。' },
    { title: '操作', dataIndex: 'action', width: 250, fixed: 'right', help: '草稿可编辑、验证、发布和删除；任意版本可复制；归档版本可发起回滚。' },
  ];
  const diffColumns = [
    { title: '参数', dataIndex: 'label' },
    { title: '当前生效值', dataIndex: 'activeValue' },
    { title: '草稿值', dataIndex: 'draftValue' },
  ];

  function deepClone(value) { return JSON.parse(JSON.stringify(value || {})); }
  function displayValue(value) {
    if (value === true) return '启用';
    if (value === false) return '关闭';
    return value == null ? '--' : String(value);
  }
  function statusMeta(value) {
    return ({ DRAFT: { label: '草稿', color: 'default' }, PUBLISHED: { label: '已发布', color: 'success' }, ARCHIVED: { label: '已归档', color: 'blue' } })[value]
      || { label: value || '--', color: 'default' };
  }
  function validationMeta(value) {
    return ({ UNVALIDATED: { label: '未验证', color: 'default' }, FAILED: { label: '未通过', color: 'error' }, READY_FOR_CONFIG_REVIEW: { label: '可进入发布评审', color: 'success' } })[value]
      || { label: value || '未验证', color: 'default' };
  }

  async function load() {
    loading.value = true;
    try {
      const [activeResponse, versionResponse] = await Promise.all([
        quantApi.getActivePatternConfig(),
        quantApi.listPatternConfigVersions(),
      ]);
      activeVersion.value = activeResponse.data;
      versions.value = versionResponse.data || [];
    } catch (error) {
      smartSentry.captureError(error);
    } finally {
      loading.value = false;
    }
  }

  function open() {
    visible.value = true;
    view.value = 'list';
    load();
  }
  function close() { visible.value = false; }
  function refresh() { return load(); }
  function backToList() { view.value = 'list'; load(); }
  function assignEditor(record) {
    Object.assign(editor, {
      versionId: record?.versionId,
      baseVersionId: record?.baseVersionId,
      versionName: record?.versionName || '',
      changeReason: record?.changeReason || '',
      parameters: deepClone(record?.parameters || activeVersion.value?.parameters),
    });
    editorTab.value = 'parameters';
    view.value = 'edit';
  }
  function newDraft() {
    assignEditor({
      baseVersionId: activeVersion.value?.versionId,
      versionName: '形态参数草稿-' + new Date().toISOString().slice(0, 10),
      changeReason: '',
      parameters: activeVersion.value?.parameters,
    });
  }
  function editDraft(record) { assignEditor(record); }

  async function saveDraft() {
    if (!editor.versionName.trim()) return message.warning('请填写版本名称');
    if (!editor.changeReason.trim()) return message.warning('请填写具体变更原因');
    saving.value = true;
    try {
      await quantApi.savePatternConfigDraft({
        versionId: editor.versionId,
        baseVersionId: editor.baseVersionId,
        versionName: editor.versionName.trim(),
        changeReason: editor.changeReason.trim(),
        parameters: editor.parameters,
      });
      message.success('形态参数草稿已保存，发布前需要重新验证');
      backToList();
    } catch (error) {
      smartSentry.captureError(error);
    } finally {
      saving.value = false;
    }
  }

  async function copyVersion(record) {
    await quantApi.copyPatternConfigVersion(record.versionId);
    message.success('已复制为新的未验证草稿');
    await load();
  }
  function validateDraft(record) {
    visible.value = false;
    emit('validate', record);
  }
  function publish(record) {
    Modal.confirm({
      title: '发布形态参数版本',
      content: '发布后所有新形态研判和普通形态回测都会使用“' + record.versionName + '”。确认继续吗？',
      okText: '确认发布',
      async onOk() {
        await quantApi.publishPatternConfigVersion(record.versionId);
        message.success('形态参数版本已发布');
        await load();
      },
    });
  }
  function openRollback(record) {
    rollbackTarget.value = record;
    rollbackReason.value = '';
    rollbackVisible.value = true;
  }
  async function rollback() {
    if (!rollbackReason.value.trim()) return message.warning('请填写回滚原因');
    rollbackLoading.value = true;
    try {
      await quantApi.rollbackPatternConfigVersion(rollbackTarget.value.versionId, { changeReason: rollbackReason.value.trim() });
      message.success('已创建并发布回滚版本');
      rollbackVisible.value = false;
      await load();
    } finally {
      rollbackLoading.value = false;
    }
  }
  async function deleteDraft(record) {
    await quantApi.deletePatternConfigDraft(record.versionId);
    message.success('未发布草稿已删除');
    await load();
  }

  defineExpose({ open, close, refresh });
</script>

<style scoped lang="less">
  .active-strip {
    display: grid;
    grid-template-columns: repeat(3, minmax(150px, 1fr)) 116px;
    align-items: center;
    gap: 16px;
    margin: 14px 0;
    padding: 12px 16px;
    border: 1px solid #e1e6ec;
    border-radius: 6px;
    background: #f8fafb;
  }
  .active-strip > div { min-width: 0; }
  .active-strip > .ant-btn {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    gap: 6px;
    min-width: 116px;
    white-space: nowrap;
  }
  .active-strip > div .term-label, .editor-header span, .group-heading span, .muted { color: #7d8692; font-size: 12px; }
  .active-strip .term-label, .term-label, .table-header-help {
    display: inline-flex;
    align-items: center;
    gap: 5px;
    width: fit-content;
    cursor: help;
  }
  .term-label :deep(svg), .table-header-help :deep(svg) { color: #8b96a3; font-size: 12px; }
  .active-strip strong { display: block; margin-top: 4px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .validation-note, .reason { max-width: 210px; overflow: hidden; color: #6f7782; font-size: 12px; text-overflow: ellipsis; white-space: nowrap; }
  .validation-run { margin-top: 3px; color: #9aa2ad; font-size: 11px; }
  .action-space { row-gap: 0 !important; }
  .action-space :deep(.ant-btn-link) { padding-inline: 4px; }
  .editor-header { display: grid; grid-template-columns: 36px minmax(0, 1fr) auto; align-items: center; gap: 10px; margin: 14px 0 8px; }
  .editor-header strong { font-size: 16px; }
  .version-base-form { display: grid; grid-template-columns: minmax(240px, 0.7fr) minmax(360px, 1.3fr); gap: 14px; }
  .parameter-group { margin-bottom: 18px; border-top: 1px solid #e5e9ee; }
  .group-heading { display: flex; align-items: baseline; gap: 12px; padding: 12px 0 8px; }
  .swing-visual-guide { margin: 12px 0 18px; padding: 14px; border: 1px solid #d9e6f5; border-radius: 10px; background: linear-gradient(135deg, #f7fbff, #f9fbfd); }
  .guide-heading { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; margin-bottom: 12px; }
  .guide-heading strong { display: block; color: #1f2d3d; font-size: 15px; }
  .guide-heading span { display: block; margin-top: 4px; color: #748094; font-size: 12px; }
  .guide-card-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 12px; }
  .guide-card { min-width: 0; padding: 12px; border: 1px solid #e1e8f0; border-radius: 10px; background: #fff; box-shadow: 0 4px 14px rgba(24, 39, 75, .04); }
  .guide-card-title { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin-bottom: 10px; }
  .guide-card-title strong { color: #2f3b4a; }
  .guide-card-title :deep(.ant-tag) { margin-inline-end: 0; }
  .guide-bars { display: grid; gap: 8px; }
  .guide-bars > div { display: grid; grid-template-columns: 58px minmax(0, 1fr) 58px; align-items: center; gap: 8px; color: #697586; font-size: 12px; }
  .guide-bars i { height: 7px; overflow: hidden; border-radius: 999px; background: #edf2f7; }
  .guide-bars b { display: block; height: 100%; min-width: 4px; border-radius: inherit; background: linear-gradient(90deg, #2f80ed, #56ccf2); }
  .guide-bars em { color: #344054; font-style: normal; text-align: right; white-space: nowrap; }
  .guide-card p { min-height: 40px; margin: 10px 0 0; color: #667085; font-size: 12px; line-height: 1.65; }
  .parameter-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 0 12px; }
  .parameter-grid :deep(.ant-form-item) { margin-bottom: 12px; }
  .parameter-label { max-width: 100%; color: #424b57; }
  .rollback-form { margin-top: 14px; }
  @media (max-width: 980px) {
    .active-strip { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .active-strip > .ant-btn { width: 116px; }
    .guide-card-grid { grid-template-columns: 1fr; }
    .parameter-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  }
</style>