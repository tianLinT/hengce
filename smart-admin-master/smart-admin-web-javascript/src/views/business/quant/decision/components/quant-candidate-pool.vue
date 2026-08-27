<template>
  <div class="candidate-pool">
    <div class="candidate-toolbar">
      <a-segmented v-model:value="form.mode" :options="modeOptions" />
      <a-segmented v-model:value="form.securityType" :options="typeOptions" />
      <a-tooltip title="默认50用于先确认本地数据是否完整；正式筛选可调到70或75以上。"><a-input-number v-model:value="form.minScore" :min="50" :max="95" addon-before="最低评分" /></a-tooltip>
      <a-tooltip title="20日日均成交额下限，设为0可先排查是否有日K数据。"><a-input-number v-model:value="minAverageAmountWan" :min="0" :step="1000" addon-before="日均成交额" addon-after="万" /></a-tooltip>
      <a-input-number v-model:value="form.limit" :min="5" :max="100" addon-before="显示" addon-after="只" />
      <a-tooltip title="开启后同一行业超出配额的标的会后移，避免银行、证券等行业霸屏；不改变原始评分和导出数据。">
        <a-switch v-model:checked="industryDiversified" checked-children="行业分散" un-checked-children="原始排序" />
      </a-tooltip>
      <a-button type="primary" :loading="loading" @click="scan"><ScanOutlined />{{ form.mode === 'INTRADAY' ? '盘中复评' : '扫描候选' }}</a-button>
      <a-button :disabled="!pool.candidates.length" @click="exportExcel"><DownloadOutlined />导出Excel</a-button>
    </div>

    <a-alert :type="pool.generatedTime && pool.fullMarketComparable === false ? 'warning' : 'info'" show-icon :message="pool.dataNote || '收盘筛选使用正式日K；盘中判断只对收盘预选结果进行实时临时复评。'" />
    <div v-if="pool.generatedTime" class="candidate-summary">
      <span>扫描模式 <strong>{{ pool.mode === 'INTRADAY' ? (pool.intradayAvailable ? '盘中复评' : '盘中回退') : '收盘筛选' }}</strong></span>
      <span>收盘基准日 <strong>{{ pool.quoteDate || '--' }}</strong></span>
      <span>数据覆盖 <strong>{{ formatPct(pool.coveragePct) }}</strong><small>{{ pool.localDataSecurityCount || 0 }}/{{ pool.totalUniverseCount || 0 }}只</small></span>
      <span v-if="pool.mode === 'INTRADAY'">实时行情 <strong>{{ pool.realtimeAvailableCount || 0 }}/{{ pool.realtimeRequestedCount || 0 }}只</strong><small>{{ formatDateTime(pool.realtimeQuoteTime) }}</small></span>
      <span>本地 <strong>{{ pool.localDataSecurityCount || 0 }}</strong> 只</span>
      <span>扫描 <strong>{{ pool.scannedCount }}</strong> 只</span>
      <span>达标 <strong>{{ pool.qualifiedCount }}</strong> 只</span>
      <span>最高分 <strong>{{ pool.highestScore ?? '--' }}</strong></span>
      <span>资金共振 <strong>{{ pool.fundFlowAvailable ? '已启用' : '暂不可用' }}</strong></span>
      <span>买入门禁 <strong :class="pool.buyAllowed === false ? 'price-down' : ''">{{ pool.buyAllowed === false ? '仅观察' : '允许' }}</strong><small v-if="pool.buyBlockReason">{{ pool.buyBlockReason }}</small></span>
      <span>{{ pool.scanScope }}</span>
    </div>

    <div v-if="pool.generatedTime" class="candidate-diagnostics">
      <a-tag>日K不足 {{ pool.insufficientHistoryCount || 0 }}</a-tag>
      <a-tag>日期不一致 {{ pool.staleQuoteCount || 0 }}</a-tag>
      <a-tag>ST/退市 {{ pool.excludedNameCount || 0 }}</a-tag>
      <a-tag>成交额过滤 {{ pool.lowLiquidityCount || 0 }}</a-tag>
      <a-tag>指标不足 {{ pool.insufficientMetricCount || 0 }}</a-tag>
      <a-tag>评分不足 {{ pool.belowScoreCount || 0 }}</a-tag>
    </div>
    <a-alert v-if="pool.generatedTime && diagnosticMessage" class="diagnostic-alert" type="warning" show-icon :message="diagnosticMessage" />
    <a-alert v-if="pool.generatedTime && industryDistributionMessage" class="diagnostic-alert" type="info" show-icon :message="industryDistributionMessage" />

    <section v-if="pool.generatedTime && topIndustryStats.length" class="industry-ribbon">
      <div class="industry-ribbon-head"><strong>行业机会分布</strong><span>{{ industryDiversified ? '分散展示，避免单一行业霸屏' : '原始评分排序，观察行业集中度' }}</span></div>
      <div class="industry-pill-grid">
        <div v-for="item in topIndustryStats" :key="industryNameOf(item)" class="industry-pill">
          <div><span>{{ industryNameOf(item) }}</span><strong>{{ industryCount(item) }}只</strong></div>
          <small>入选{{ item.selectedCount || 0 }} · 均分{{ metricNumber(item.averageScore) }}</small>
          <i :style="{ width: industryShare(item) + '%' }"></i>
        </div>
      </div>
    </section>

    <a-table class="candidate-table" row-key="securityId" :loading="loading" :columns="columns" :data-source="displayCandidates" :scroll="{ x: 1840 }" :pagination="{ pageSize: 20 }">
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'rank'"><span class="rank-badge">{{ record.rank }}</span></template>
        <template v-else-if="column.dataIndex === 'security'">
          <div class="security-cell"><strong>{{ record.securityName }}</strong><span>{{ record.symbol }}</span><small>{{ industryRankText(record) }}</small></div>
        </template>
        <template v-else-if="column.dataIndex === 'candidateLevel'"><a-tag :color="levelColor(record.candidateLevel)">{{ record.candidateLevel }}</a-tag><a-tag v-if="record.intraday" color="blue">盘中临时</a-tag></template>
        <template v-else-if="column.dataIndex === 'totalScore'"><div class="score-cell"><strong class="score-value">{{ record.totalScore }}</strong><small v-if="record.intraday">收盘{{ record.closeScore }} · {{ signedScore(record.scoreChange) }}</small></div></template>
        <template v-else-if="column.dataIndex === 'closePrice'"><div class="price-cell"><span>{{ formatPrice(record.intraday ? record.currentPrice : record.closePrice) }}</span><small>{{ record.intraday ? '实时现价' : '收盘价' }}</small></div></template>
        <template v-else-if="['changePct', 'return20Pct'].includes(column.dataIndex)"><span :class="priceClass(record[column.dataIndex])">{{ signedPct(record[column.dataIndex]) }}</span></template>
        <template v-else-if="column.dataIndex === 'factorScores'"><span class="factor-text">趋{{ record.trendScore }} · 动{{ record.momentumScore }} · 量{{ record.volumeScore }} · 风{{ record.riskScore }} · 财{{ record.fundamentalAvailable ? record.fundamentalScore : '--' }}</span></template>
        <template v-else-if="column.dataIndex === 'entryRange'">{{ formatPrice(record.entryLow) }} - {{ formatPrice(record.entryHigh) }}</template>
        <template v-else-if="column.dataIndex === 'stopLoss'"><span class="price-down">{{ formatPrice(record.stopLoss) }}</span></template>
        <template v-else-if="column.dataIndex === 'targetPrice'"><span class="price-up">{{ formatPrice(record.targetPrice) }}</span></template>
        <template v-else-if="column.dataIndex === 'averageAmount20'">{{ formatAmount(record.averageAmount20) }}</template>
        <template v-else-if="column.dataIndex === 'capitalFlowStatus'">
          <a-tooltip :title="record.strongFlowSector ? `${record.strongFlowSector} 主力净流入 ${formatAmount(record.sectorMainNetInflow)}` : '未进入当前强势资金板块前列'">
            <a-tag :color="record.strongFlowSector ? 'red' : 'default'">{{ record.strongFlowSector || '未共振' }}</a-tag>
          </a-tooltip>
        </template>
        <template v-else-if="column.dataIndex === 'riskLevel'"><a-tag :color="riskColor(record.riskLevel)">{{ record.riskLevel }}</a-tag></template>
        <template v-else-if="column.dataIndex === 'buyAllowed'">
          <a-tooltip :title="record.buyAllowed === false ? record.buyBlockReason : '新增买入门禁通过，可继续进入详细分析'">
            <a-tag :color="record.buyAllowed === false ? 'orange' : 'green'">{{ record.buyAllowed === false ? '仅观察' : '可分析' }}</a-tag>
          </a-tooltip>
        </template>
        <template v-else-if="column.dataIndex === 'action'">
          <a-space size="small">
            <a-button type="link" size="small" @click="emit('analyze', record)"><LineChartOutlined />详细分析</a-button>
            <a-button type="link" size="small" @click="emit('open-kline', record)">K线</a-button>
            <a-button type="link" size="small" @click="emit('add-watchlist', record)">加自选</a-button>
          </a-space>
        </template>
      </template>
      <template #emptyText><a-empty :description="emptyDescription" /></template>
    </a-table>
  </div>
</template>

<script setup>
  import { computed, reactive, ref } from 'vue';
  import { DownloadOutlined, LineChartOutlined, ScanOutlined } from '@ant-design/icons-vue';
  import { quantCandidateApi } from '/@/api/business/quant/quant-candidate-api';
  import { smartSentry } from '/@/lib/smart-sentry';
  import { message } from 'ant-design-vue';

  const emit = defineEmits(['analyze', 'open-kline', 'add-watchlist']);
  const loading = ref(false);
  const minAverageAmountWan = ref(0);
  const industryDiversified = ref(true);
  const form = reactive({ mode: 'CLOSE', securityType: 'STOCK', minScore: 50, limit: 20 });
  const pool = reactive({ mode: 'CLOSE', quoteDate: '', realtimeQuoteTime: '', generatedTime: '', totalUniverseCount: 0, localDataSecurityCount: 0, coveragePct: 0, fullMarketComparable: false, scannedCount: 0, qualifiedCount: 0, closeQualifiedCount: 0, realtimeRequestedCount: 0, realtimeAvailableCount: 0, realtimeDelayedCount: 0, intradayAvailable: false, insufficientHistoryCount: 0, staleQuoteCount: 0, excludedNameCount: 0, lowLiquidityCount: 0, insufficientMetricCount: 0, belowScoreCount: 0, highestScore: undefined, fundFlowAvailable: false, scanScope: '', dataNote: '', diagnostics: [], buyAllowed: true, buyBlockReason: '', candidates: [] });
  const modeOptions = [{ label: '收盘筛选', value: 'CLOSE' }, { label: '盘中判断', value: 'INTRADAY' }];
  const typeOptions = [{ label: 'A股', value: 'STOCK' }, { label: 'ETF', value: 'ETF' }, { label: '全部', value: 'ALL' }];
  const columns = [
    { title: '#', dataIndex: 'rank', width: 52, fixed: 'left' }, { title: '标的', dataIndex: 'security', width: 190, fixed: 'left' },
    { title: '候选结论', dataIndex: 'candidateLevel', width: 125 }, { title: '评分', dataIndex: 'totalScore', width: 105, align: 'center' },
    { title: '价格', dataIndex: 'closePrice', width: 95, align: 'right' }, { title: '当日', dataIndex: 'changePct', width: 85, align: 'right' },
    { title: '近20日', dataIndex: 'return20Pct', width: 90, align: 'right' }, { title: '核心因子', dataIndex: 'factorScores', width: 180 },
    { title: '参考买入区间', dataIndex: 'entryRange', width: 150, align: 'right' }, { title: '止损', dataIndex: 'stopLoss', width: 90, align: 'right' },
    { title: '目标', dataIndex: 'targetPrice', width: 90, align: 'right' }, { title: '20日日均额', dataIndex: 'averageAmount20', width: 115, align: 'right' },
    { title: '资金板块共振', dataIndex: 'capitalFlowStatus', width: 140 }, { title: '波动风险', dataIndex: 'riskLevel', width: 90 },
    { title: '买入状态', dataIndex: 'buyAllowed', width: 110 }, { title: '操作', dataIndex: 'action', width: 210, fixed: 'right' },
  ];
  const diagnosticMessage = computed(() => (pool.diagnostics || []).join('；'));
  const industryStats = computed(() => {
    if ((pool.industryStats || []).length) return pool.industryStats;
    const map = new Map();
    (pool.candidates || []).forEach((item) => {
      const industry = item.industryName || '行业待补充';
      map.set(industry, (map.get(industry) || 0) + 1);
    });
    return [...map.entries()].sort((left, right) => right[1] - left[1])
      .map(([industryName, count]) => ({ industryName, qualifiedCount: count, selectedCount: count }));
  });
  const topIndustryStats = computed(() => industryStats.value.slice(0, 6));
  const industryDistributionMessage = computed(() => {
    if (!industryStats.value.length) return '';
    const top = industryStats.value.slice(0, 5).map((item) => `${industryNameOf(item)}${industryCount(item)}只`).join('、');
    const capText = pool.industryDiversified ? `；同一行业优先上限${pool.industryDiversifyCap || '--'}只` : '';
    return `${industryDiversified.value ? '已按行业分散展示' : '当前按最终评分列表展示'}；行业分布：${top}${capText}`;
  });
  const displayCandidates = computed(() => {
    const rows = pool.candidates || [];
    if (!industryDiversified.value || rows.length <= 8) return rows;
    const maxPerIndustry = rows.length <= 20 ? 2 : 3;
    const counter = new Map();
    const preferred = [];
    const overflow = [];
    rows.forEach((item) => {
      const industry = item.industryName || '行业待补充';
      const count = counter.get(industry) || 0;
      if (count < maxPerIndustry) {
        counter.set(industry, count + 1);
        preferred.push(item);
      } else {
        overflow.push(item);
      }
    });
    return [...preferred, ...overflow];
  });
  const emptyDescription = computed(() => {
    if (!pool.generatedTime) return '调整条件后扫描本地日K候选池';
    return pool.diagnostics?.[0] || '当前条件没有候选';
  });

  async function scan() {
    loading.value = true;
    try { Object.assign(pool, (await quantCandidateApi.scan({ ...form, minAverageAmount: Number(minAverageAmountWan.value || 0) * 10000 })).data || {}); }
    catch (error) { smartSentry.captureError(error); }
    finally { loading.value = false; }
  }
  function industryNameOf(item) { return item?.industryName || item?.[0] || '行业待补充'; }
  function industryCount(item) { return Number(item?.qualifiedCount ?? item?.count ?? item?.[1] ?? 0); }
  function industryShare(item) {
    if (item?.concentrationPct != null) return Math.max(6, Math.round(Number(item.concentrationPct || 0)));
    const total = (pool.candidates || []).length;
    return total ? Math.max(6, Math.round(industryCount(item) / total * 100)) : 0;
  }
  function metricNumber(value) { return value == null ? '--' : Number(value).toFixed(1); }
  function industryRankText(record) {
    const industry = record.industryName || '行业待补充';
    return record.industryRank ? `${industry} · 行业内第${record.industryRank}/${record.industryCandidateCount || '--'}` : industry;
  }

  function exportExcel() {
    if (!pool.candidates.length) return message.warning('请先扫描出候选股票');
    const rows = pool.candidates.map((item) => ({
      排名: item.rank,
      股票名称: item.securityName,
      代码: item.symbol,
      行业: item.industryName || '行业待补充',
      候选结论: item.candidateLevel,
      买入状态: item.buyAllowed === false ? '仅观察' : '可进入分析',
      风控原因: item.buyBlockReason || '',
      评分: item.totalScore,
      扫描模式: item.intraday ? '盘中临时' : '收盘确认',
      当前价格: formatPrice(item.intraday ? item.currentPrice : item.closePrice),
      收盘价: formatPrice(item.closePrice),
      收盘评分: item.closeScore,
      盘中评分变化: signedScore(item.scoreChange),
      当日涨跌幅: signedPct(item.changePct),
      近20日涨跌幅: signedPct(item.return20Pct),
      趋势因子: item.trendScore,
      动量因子: item.momentumScore,
      量价因子: item.volumeScore,
      风险因子: item.riskScore,
      基本面因子: item.fundamentalScore ?? 0,
      参考买入区间: `${formatPrice(item.entryLow)} - ${formatPrice(item.entryHigh)}`,
      止损价: formatPrice(item.stopLoss),
      目标价: formatPrice(item.targetPrice),
      日均成交额20日: formatAmount(item.averageAmount20),
      资金共振板块: item.strongFlowSector || '未共振',
      板块主力净流入: formatAmount(item.sectorMainNetInflow),
      波动风险: item.riskLevel,
      行情日期: pool.quoteDate || '',
      扫描时间: pool.generatedTime || '',
    }));
    const headers = Object.keys(rows[0]);
    const table = `<table><thead><tr>${headers.map((header) => `<th>${escapeExcelCell(header)}</th>`).join('')}</tr></thead><tbody>${rows
      .map((row) => `<tr>${headers.map((header) => `<td>${escapeExcelCell(row[header])}</td>`).join('')}</tr>`)
      .join('')}</tbody></table>`;
    const worksheet = `<!doctype html><html><head><meta charset="UTF-8" /></head><body>${table}</body></html>`;
    const blob = new Blob(['\ufeff', worksheet], { type: 'application/vnd.ms-excel;charset=utf-8;' });
    const link = document.createElement('a');
    link.href = URL.createObjectURL(blob);
    link.download = `量化候选池_${pool.quoteDate || new Date().toISOString().slice(0, 10)}.xls`;
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
    URL.revokeObjectURL(link.href);
    message.success(`已导出 ${rows.length} 条候选记录`);
  }

  function escapeExcelCell(value) {
    return `${value ?? ''}`.replace(/[&<>"]/g, (char) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[char]));
  }
  function formatPrice(value) { return value == null ? '--' : Number(value).toFixed(Number(value) < 10 ? 3 : 2); }
  function formatPct(value) { return value == null ? '--' : Number(value).toFixed(2) + '%'; }
  function formatDateTime(value) { return value ? String(value).replace('T', ' ').slice(5, 16) : '--'; }
  function signedScore(value) { const n = Number(value || 0); return (n > 0 ? '+' : '') + n + '分'; }
  function signedPct(value) { return value == null ? '--' : `${Number(value) > 0 ? '+' : ''}${Number(value).toFixed(2)}%`; }
  function formatAmount(value) { if (value == null) return '--'; const n = Math.abs(Number(value)); return n >= 1e8 ? `${(Number(value) / 1e8).toFixed(2)}亿` : `${(Number(value) / 1e4).toFixed(2)}万`; }
  function priceClass(value) { return Number(value) > 0 ? 'price-up' : Number(value) < 0 ? 'price-down' : ''; }
  function levelColor(level) { return level === '重点关注' ? 'red' : level === '参考买入' ? 'volcano' : level === '仅观察' ? 'default' : 'orange'; }
  function riskColor(level) { return level === '较低' ? 'green' : level === '较高' ? 'red' : 'orange'; }
</script>

<style scoped lang="less">
  .candidate-pool { min-width: 0; border: 1px solid #e4eaf1; border-radius: 14px; padding: 14px; background: linear-gradient(180deg, #ffffff, #fbfcfe); box-shadow: 0 10px 24px rgba(21, 35, 52, 0.06); }
  .candidate-toolbar { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; border: 1px solid #edf2f7; border-radius: 12px; margin-bottom: 12px; padding: 12px; background: #fbfdff; }
  .candidate-summary { display: grid; grid-template-columns: repeat(auto-fit, minmax(126px, 1fr)); gap: 10px; min-height: 46px; margin: 12px 0; color: #707780; font-size: 12px; }
  .candidate-summary span { border: 1px solid #e7edf3; border-radius: 12px; padding: 10px 12px; background: linear-gradient(180deg, #fff, #fbfcfe); box-shadow: 0 6px 14px rgba(21,35,52,.035); }
  .candidate-summary strong { display: block; margin-top: 4px; color: #1f2329; font-size: 17px; font-weight: 650; }
  .candidate-summary small { display: block; margin-top: 2px; color: #8a929c; }
  .industry-ribbon { margin: 12px 0 0; padding: 13px 14px; border: 1px solid #e7edf5; border-radius: 14px; background: linear-gradient(135deg, #fff8f8, #fbfdff 58%, #fff); }
  .industry-ribbon-head { display: flex; align-items: baseline; justify-content: space-between; gap: 12px; margin-bottom: 10px; }
  .industry-ribbon-head strong { color: #202631; font-size: 15px; }
  .industry-ribbon-head span { color: #8a929c; font-size: 12px; }
  .industry-pill-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; }
  .industry-pill { position: relative; overflow: hidden; min-height: 52px; padding: 10px 12px; border: 1px solid #ecf0f5; border-radius: 12px; background: #fff; }
  .industry-pill > div { position: relative; z-index: 1; display: flex; align-items: center; justify-content: space-between; gap: 10px; }
  .industry-pill span { overflow: hidden; color: #57606d; font-size: 13px; text-overflow: ellipsis; white-space: nowrap; }
  .industry-pill strong { color: #cf1322; font-size: 16px; }
  .industry-pill i { position: absolute; left: 0; bottom: 0; height: 4px; border-radius: 0 4px 4px 0; background: linear-gradient(90deg, #cf1322, #f0b849); }
  .candidate-diagnostics { display: flex; flex-wrap: wrap; gap: 8px; border: 1px dashed #dfe6ee; border-radius: 12px; margin: 12px 0 0; padding: 10px; background: #fbfcfe; }
  .diagnostic-alert { margin-top: 10px; }
  .candidate-table { margin-top: 12px; }
  .candidate-table :deep(.ant-table) { border-radius: 12px; overflow: hidden; }
  .candidate-table :deep(.ant-table-thead > tr > th) { background: #f6f8fb; color: #526070; font-weight: 650; }
  .candidate-table :deep(.ant-table-tbody > tr > td) { transition: background .18s, box-shadow .18s; }
  .candidate-table :deep(.ant-table-tbody > tr:hover > td) { background: #fff8f8; }
  .rank-badge { display: inline-flex; align-items: center; justify-content: center; width: 28px; height: 28px; border-radius: 50%; background: #f1f5f9; color: #526070; font-weight: 700; font-family: DINAlternate, DIN, Arial, sans-serif; }
  .candidate-table :deep(.ant-table-row:nth-child(-n+3)) .rank-badge { color: #fff; background: linear-gradient(135deg, #cf1322, #f59e0b); }
  .security-cell { display: flex; flex-direction: column; line-height: 1.45; }
  .security-cell strong { color: #202631; }
  .security-cell span { color: #7a8089; font-size: 12px; }
  .security-cell small { width: fit-content; max-width: 128px; margin-top: 3px; border-radius: 10px; padding: 1px 7px; background: #f3f6fa; color: #68717b; font-size: 11px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .score-cell, .price-cell { display: flex; flex-direction: column; align-items: center; gap: 3px; }
  .score-cell small, .price-cell small { color: #8a929c; font-size: 10px; white-space: nowrap; }
  .score-value { display: inline-flex; align-items: center; justify-content: center; min-width: 44px; height: 30px; border-radius: 15px; background: #fff1f0; color: #cf1322; font-size: 18px; font-family: DINAlternate, DIN, Arial, sans-serif; }
  .factor-text { display: inline-block; border-radius: 999px; padding: 4px 9px; background: #f5f7fa; color: #505761; white-space: nowrap; }
  .candidate-actions :deep(.ant-btn-link) { padding: 0 3px; }
  .price-up { color: #cf1322; font-weight: 600; }
  .price-down { color: #07885a; font-weight: 600; }
  @media (max-width: 1100px) {
    .industry-pill-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  }
  @media (max-width: 760px) {
    .candidate-pool { padding: 10px; }
    .candidate-toolbar { align-items: stretch; flex-direction: column; }
    .candidate-toolbar :deep(.ant-input-number-group-wrapper), .candidate-toolbar :deep(.ant-segmented), .candidate-toolbar :deep(.ant-btn) { width: 100%; }
    .industry-pill-grid { grid-template-columns: 1fr; }
  }
</style>




