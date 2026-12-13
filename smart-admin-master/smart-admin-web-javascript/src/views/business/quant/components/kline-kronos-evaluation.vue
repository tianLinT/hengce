<template>
  <section class="evaluation-panel" aria-label="所选预测的到期评价">
    <header>
      <div><strong>到期评价 · 所选历史预测</strong><small>仅本地读取报告，不回写行情、推荐或成熟计数</small></div>
      <div class="evaluation-controls">
        <input ref="fileInput" type="file" accept=".json,application/json" hidden @change="chooseFile" />
        <a-select v-if="reports.length" :value="evaluation?.id" class="evaluation-select" aria-label="选择历史评价报告" :options="options" @change="$emit('select', $event)" />
        <a-button size="small" :loading="importing" @click="fileInput?.click()">导入评价报告</a-button>
        <a-button v-if="evaluation" size="small" @click="$emit('remove', evaluation.id)">移除此评价</a-button>
      </div>
    </header>
    <a-alert v-if="error" type="warning" show-icon :message="error" class="evaluation-alert" />
    <div v-if="!evaluation" class="evaluation-empty" role="status">尚未导入此预测的评价报告。请先用本地登记工具生成v2报告；没有报告时不推断T+20已满足。</div>
    <template v-else>
      <div class="evaluation-meta">
        <span>评价截至 {{ evaluation.asOf }}</span><span>实际行情截至 {{ evaluation.completedThrough }}</span>
        <span>本地接收 {{ evaluation.receivedAt }}</span>
        <a-tag color="orange">{{ evaluation.receiptTiming === 'POSTHOC_LOCAL_RECEIPT' ? '事后接收 · 非真实前向' : '本机提前接收 · 未认证' }}</a-tag>
      </div>
      <p v-if="evaluation.historicalReport" class="historical-notice">这是截至 {{ evaluation.asOf }} 的历史报告，未自动更新至今日；“未成熟”仅指报告当时。请生成最新报告检查当前进度，原标签日期不重置。</p>
      <div class="evaluation-table-wrap">
        <table>
          <caption>原定预测日期保持不变；误差单位为百分点，较小仅描述本次价格预测误差。</caption>
          <thead><tr><th>周期 / 原定日期</th><th>截至报告日的状态</th><th>已取得 / 预期K线</th><th>行情变化</th><th>模型中位误差</th><th>持平基准误差</th><th>方向对照</th><th>P05～P95覆盖</th></tr></thead>
          <tbody><tr v-for="row in evaluation.rows" :key="row.horizon">
            <td><strong>T+{{ row.horizon }}</strong><small>{{ row.label_date }}</small></td>
            <td><a-tag :color="row.meta.color">{{ row.meta.label }}</a-tag></td>
            <td>{{ row.observed_bars }} / {{ row.expected_bars }}</td>
            <td :class="row.actual_return_pct > 0 ? 'positive' : row.actual_return_pct < 0 ? 'negative' : ''">{{ pct(row.actual_return_pct) }}</td>
            <td>{{ errorValue(row.median_error_pp) }}</td><td>{{ errorValue(row.flat_baseline_error_pp) }}</td>
            <td>{{ row.status !== 'MATURE_DESCRIPTIVE_ONLY' ? '--' : row.direction_match == null ? '平局 · 不计命中' : row.direction_match ? '方向相同' : '方向不同' }}</td>
            <td>{{ row.p05_p95_contains_actual == null ? '--' : row.p05_p95_contains_actual ? '位于带内' : '位于带外' }}</td>
          </tr></tbody>
        </table>
      </div>
      <div class="evaluation-actions" aria-label="评价状态下一步">
        <div v-for="row in evaluation.rows" :key="row.horizon">
          <strong>T+{{ row.horizon }}</strong><span>{{ row.meta.action }}</span>
          <details v-if="row.unavailable_mature_dates.length"><summary>查看已到日期但缺行情的 {{ row.unavailable_mature_dates.length }} 日</summary><p>{{ row.unavailable_mature_dates.join('、') }}</p></details>
        </div>
      </div>
      <details class="evaluation-source"><summary>查看报告来源与边界</summary>
        <p>行情来源（未认证）：{{ evaluation.sourceReference }}</p><p>报告指纹：{{ evaluation.id }}</p>
        <p>已核对文件、单份回执及原始行情重算，未认证来源、接收链整体或本机时钟；不代表可信的事前预测登记。</p>
      </details>
      <p class="evaluation-note">仅所选预测的描述统计，未扣交易成本、不代表整体命中率或选股收益提升。方向平局不记成功，分位覆盖不等于校准胜率；所有报告保持研究用途。</p>
    </template>
  </section>
</template>

<script setup>
  import { computed, ref } from 'vue';
  const props = defineProps({ evaluation: Object, reports: { type: Array, default: () => [] }, importing: Boolean, error: String });
  const emit = defineEmits(['import-file', 'select', 'remove']);
  const fileInput = ref();
  const options = computed(() => props.reports.map((item) => ({ value: item.id, label: `评价 ${item.asOf} / 行情 ${item.completedThrough} · ${item.id.slice(0, 8)}` })));
  const pct = (value) => value == null ? '--' : `${value > 0 ? '+' : ''}${value.toFixed(2)}%`;
  const errorValue = (value) => value == null ? '--' : `${value.toFixed(2)} pp`;
  function chooseFile(event) { const file = event.target.files?.[0]; event.target.value = ''; if (file) emit('import-file', file); }
</script>

<style scoped>
  .evaluation-panel { margin: 0 12px 12px; padding: 14px; border: 1px solid #3d485d; border-radius: 10px; color: #dce3ee; background: #1a202b; }
  header, .evaluation-controls, .evaluation-meta { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; }
  header { justify-content: space-between; margin-bottom: 12px; } header strong { font-size: 13px; }
  header small, td small { display: block; margin-top: 4px; color: #a7b3c6; font-size: 11px; }
  .evaluation-select { min-width: 260px; max-width: 380px; } .evaluation-alert { margin-bottom: 10px; }
  .evaluation-empty { padding: 20px; border: 1px dashed #485264; border-radius: 8px; color: #b0bdd1; font-size: 12px; text-align: center; }
  .evaluation-meta { margin: 8px 0; color: #b1bed2; font-size: 11px; }
  .historical-notice { padding: 8px 10px; border-left: 2px solid #e6b36c; color: #e3c394; background: #352f27; font-size: 11px; line-height: 1.7; }
  .evaluation-table-wrap { overflow-x: auto; } table { width: 100%; min-width: 930px; border-collapse: collapse; text-align: left; font-size: 12px; }
  caption { caption-side: bottom; padding: 8px 0; color: #a8b5c9; text-align: left; font-size: 11px; }
  th { padding: 10px; color: #a8b8cf; font-weight: 500; background: #222c3b; }
  td { padding: 12px 10px; border-bottom: 1px solid #333f52; white-space: nowrap; }
  .positive { color: #ff656b; } .negative { color: #41d69b; }
  .evaluation-actions { display: grid; gap: 7px; margin: 10px 0; font-size: 11px; color: #b9c5d8; }
  .evaluation-actions > div { display: flex; flex-wrap: wrap; align-items: baseline; gap: 10px; }
  .evaluation-actions strong { color: #d7dfee; }
  details { color: #a9c1df; font-size: 11px; overflow-wrap: anywhere; } summary { cursor: pointer; } details p { margin: 7px 0; }
  .evaluation-source { border-top: 1px solid #354156; padding-top: 10px; }
  .evaluation-note { margin: 10px 0 0; color: #c0b5d7; font-size: 11px; line-height: 1.7; }
</style>
