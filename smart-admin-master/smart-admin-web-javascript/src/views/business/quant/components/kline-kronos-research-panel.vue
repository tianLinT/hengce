<template>
  <section class="kronos-panel" aria-label="Kronos走势推演研究面板">
    <header>
      <div class="panel-heading"><span class="model-mark">K</span><div><strong>Kronos走势推演</strong><small>未来20个交易日 · 独立研究视角</small></div><a-tag color="purple">研究版</a-tag></div>
      <a-button type="text" class="close-button" aria-label="关闭Kronos面板" @click="$emit('close')"><CloseOutlined /></a-button>
    </header>
    <div class="offline-controls">
      <div><strong>离线结果</strong><span>仅本地读取文件，不上传、不启动模型</span></div>
      <input ref="fileInput" type="file" accept=".json,application/json" hidden @change="chooseFile" />
      <a-select v-if="snapshots.length" :value="snapshot?.id" aria-label="选择已导入研究快照" class="snapshot-select" :options="snapshotOptions" @change="$emit('select-snapshot', $event)" />
      <a-button size="small" :loading="importing" @click="fileInput?.click()">导入离线结果</a-button>
      <a-button v-if="snapshot" size="small" @click="$emit('remove-snapshot', snapshot.id)">移除此结果</a-button>
    </div>
    <a-alert v-if="importError" type="warning" show-icon :message="importError" class="offline-alert" />
    <a-alert v-if="snapshot" :type="binding.matched ? 'info' : 'warning'" show-icon :message="binding.reason" description="导入来源待核验；文件hash校验只证明内容绑定，不能认证模型运行、生成时点或实际效果。" class="offline-alert" />
    <div class="research-grid">
      <div class="input-card">
        <div class="card-title">当前输入预览 <a-tag :color="binding.matched ? 'purple' : preview.color">{{ binding.matched ? '离线输入一致' : preview.label }}</a-tag></div>
        <dl>
          <div><dt>标的</dt><dd>{{ security?.securityName || '--' }} · {{ security?.symbol || '--' }}</dd></div>
          <div><dt>页面行情截止</dt><dd>{{ preview.cutoff }}</dd></div>
          <div><dt>已加载 / 拟用日线</dt><dd>{{ preview.totalCount }} / {{ preview.windowCount }} 根</dd></div>
          <div><dt>模型与微调版本</dt><dd>{{ snapshot ? snapshot.request.model_name + ' · 预训练声明' : '未接入 · 未运行微调模型' }}</dd></div>
          <div><dt>推演生成 / 效果验证</dt><dd>{{ snapshot ? '已导入 · 来源待核验 / 未验证' : '未生成 / 未验证' }}</dd></div>
        </dl>
        <p v-if="preview.cached" class="cache-note">页面包含缓存行情，接入推理前仍须核对数据新鲜度。</p>
        <p class="audit-note">页面字段检查不代表单位、复权、日历连续性或已收盘状态通过审核。</p>
      </div>
      <div class="output-card" role="status" aria-live="polite">
        <div class="empty-mark"><LineChartOutlined /></div>
        <strong>{{ snapshot ? binding.matched ? '已载入离线研究走势' : '当前不展示历史预测曲线' : '尚未生成走势推演' }}</strong>
        <p>{{ snapshot ? binding.reason : preview.description }}</p>
        <small>{{ snapshot && binding.matched ? '显示原始采样及逐日分位带，模型服务尚未接入。' : '仅在原始结果与当前输入一致时展示，不补造预测曲线。' }}</small>
        <a-button v-if="preview.code === 'UNSUPPORTED_PERIOD' || preview.code === 'UNSUPPORTED_ADJUSTMENT'" size="small" @click="$emit('use-daily')">切换前复权日线</a-button>
      </div>
      <div class="comparison-card">
        <div class="card-title">与智能形态研判对照</div>
        <strong>{{ comparison.label }}</strong>
        <p>{{ comparison.description }}</p>
        <a-button size="small" :disabled="!patternSupported" @click="$emit('show-pattern')">查看智能形态研判</a-button>
        <small>形态看结构与确认条件，Kronos看模型路径分布；方向一致不等于独立证据。</small>
      </div>
    </div>
    <div v-if="snapshot" class="source-detail">
      <span>结果行情截止 {{ snapshot.request.data_cutoff }} · 外部声明生成时间 {{ snapshot.body.generated_at }}</span>
      <span>来源引用（未认证） {{ snapshot.body.source_reference }}</span>
      <span>模型revision {{ snapshot.request.revision }} · 快照 {{ snapshot.id }}</span>
      <span>权重 {{ snapshot.request.weights_sha256 }} · Tokenizer {{ snapshot.request.tokenizer_sha256 }}</span>
      <small>本页最多暂存5份文件；关闭面板可再打开，切换标的或刷新页面会清空内存记录。长期留痕以导出的原始快照文件为准。</small>
    </div>
    <KlineKronosProjection v-if="snapshot && binding.matched" :snapshot="snapshot" />
    <KlineKronosEvaluation v-if="snapshot" :evaluation="evaluation" :reports="evaluations" :importing="evaluationImporting" :error="evaluationError"
      @import-file="$emit('import-evaluation', $event)" @select="$emit('select-evaluation', $event)" @remove="$emit('remove-evaluation', $event)" />
    <footer><InfoCircleOutlined /><span>模型采样分布未经校准不代表真实发生概率；本功能不改变推荐评分、买入门禁或现有T+20/T+60观察。</span></footer>
  </section>
</template>

<script setup>
  import { computed, ref } from 'vue';
  import { CloseOutlined, InfoCircleOutlined, LineChartOutlined } from '@ant-design/icons-vue';
  import KlineKronosProjection from './kline-kronos-projection.vue';
  import KlineKronosEvaluation from './kline-kronos-evaluation.vue';
  const props = defineProps({ security: Object, preview: { type: Object, required: true }, comparison: { type: Object, required: true }, patternSupported: Boolean,
    snapshot: Object, snapshots: { type: Array, default: () => [] }, binding: { type: Object, required: true }, importing: Boolean, importError: String,
    evaluation: Object, evaluations: { type: Array, default: () => [] }, evaluationImporting: Boolean, evaluationError: String });
  const emit = defineEmits(['close', 'show-pattern', 'use-daily', 'import-file', 'select-snapshot', 'remove-snapshot', 'import-evaluation', 'select-evaluation', 'remove-evaluation']);
  const fileInput = ref();
  const snapshotOptions = computed(() => props.snapshots.map((item) => ({ value: item.id, label: `${item.request.data_cutoff} · ${item.body.generated_at} · ${item.id.slice(0, 8)}` })));
  function chooseFile(event) {
    const file = event.target.files?.[0];
    event.target.value = '';
    if (file) emit('import-file', file);
  }
</script>

<style scoped lang="less">
  .kronos-panel { margin: 10px 12px; overflow: hidden; border: 1px solid #454266; border-radius: 12px; color: #dce2ed; background: linear-gradient(125deg, #252236, #1b2029 65%); }
  header { display: flex; justify-content: space-between; align-items: center; padding: 12px 16px; border-bottom: 1px solid #37364b; }
  .panel-heading { display: flex; gap: 10px; align-items: center; }
  .panel-heading strong { font-size: 14px; }
  .panel-heading small { display: block; margin-top: 3px; color: #a1acc0; font-size: 11px; }
  .model-mark { display: grid; place-items: center; width: 32px; height: 32px; border: 1px solid #7462ac; border-radius: 9px; color: #d9ceff; background: #3b3255; font-weight: 700; }
  .close-button { color: #b6bfd0; }
  .offline-controls { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; padding: 10px 12px; border-bottom: 1px solid #37364b; }
  .offline-controls > div:first-child { margin-right: auto; font-size: 12px; }
  .offline-controls span { margin-left: 8px; color: #a6b1c4; font-size: 11px; }
  .snapshot-select { min-width: 270px; max-width: 420px; }
  .offline-alert { margin: 10px 12px; }
  .source-detail { display: grid; gap: 5px; margin: 0 12px 12px; padding: 12px; border: 1px solid #3a3a51; border-radius: 8px; color: #b2bed2; font-size: 11px; overflow-wrap: anywhere; }
  .research-grid { display: grid; grid-template-columns: 1fr 1.1fr .9fr; gap: 12px; padding: 12px; }
  .input-card, .output-card, .comparison-card { min-width: 0; padding: 14px; border: 1px solid #373d4c; border-radius: 9px; background: rgba(15,19,27,.45); }
  .card-title { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 5px; margin-bottom: 10px; color: #c0c9db; font-size: 12px; }
  dl { margin: 0; font-size: 11px; }
  dl > div { display: flex; justify-content: space-between; gap: 12px; margin-top: 8px; }
  dt { flex-shrink: 0; color: #9da8bb; }
  dd { margin: 0; overflow-wrap: anywhere; text-align: right; }
  p { margin: 10px 0; color: #b9c3d4; font-size: 12px; line-height: 1.7; }
  small, .audit-note { color: #9da8bb; font-size: 11px; line-height: 1.7; }
  .cache-note { color: #edbd65; font-size: 11px; }
  .output-card { display: flex; flex-direction: column; align-items: center; justify-content: center; text-align: center; border-style: dashed; }
  .empty-mark { margin-bottom: 8px; color: #b5a5e5; font-size: 24px; }
  .output-card strong, .comparison-card > strong { color: #e1e5f0; font-size: 13px; }
  .output-card :deep(.ant-btn) { margin-top: 10px; }
  .comparison-card > small { display: block; margin-top: 12px; }
  footer { display: flex; align-items: flex-start; gap: 7px; padding: 10px 16px; border-top: 1px solid #37364b; color: #c0b8da; background: rgba(111,83,170,.08); font-size: 11px; line-height: 1.7; }
  footer .anticon { margin-top: 4px; }
  @media (max-width: 1200px) { .research-grid { grid-template-columns: 1fr 1fr; } .comparison-card { grid-column: 1 / -1; } }
</style>
