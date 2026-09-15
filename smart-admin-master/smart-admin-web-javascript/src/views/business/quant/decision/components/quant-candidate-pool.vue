<template>
  <div class="candidate-pool">
    <div class="candidate-toolbar">
      <a-segmented v-model:value="form.mode" :options="modeOptions" />
      <a-segmented v-model:value="form.securityType" :options="typeOptions" />
      <a-tooltip title="默认50用于先确认本地数据是否完整；正式筛选可调到70或75以上。"><a-input-number v-model:value="form.minScore" :min="50" :max="95" addon-before="最低评分" /></a-tooltip>
      <a-tooltip title="20日日均成交额下限，设为0可先排查是否有日K数据。"><a-input-number v-model:value="minAverageAmountWan" :min="0" :step="1000" addon-before="日均成交额" addon-after="万" /></a-tooltip>
      <a-input-number v-model:value="form.limit" :min="5" :max="100" addon-before="显示" addon-after="只" />
      <a-tooltip title="后端已按行业分位、行业中性分位和市场分位统一排序，并执行行业软上限。">
        <a-tag color="blue">行业中性排序</a-tag>
      </a-tooltip>
      <a-button type="primary" :loading="loading" @click="scan"><ScanOutlined />{{ form.mode === 'INTRADAY' ? '盘中复评' : '扫描候选' }}</a-button>
      <a-button :disabled="!pool.candidates.length" @click="exportExcel"><DownloadOutlined />导出Excel</a-button>
      <a-button @click="openForwardValidation"><BarChartOutlined />前向验证</a-button>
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
      <span>最高推荐分 <strong>{{ highestRecommendationScore }}</strong></span>
      <span>最高旧总分 <strong>{{ pool.highestScore ?? '--' }}</strong></span>
      <span>稳定排序 <strong>{{ pool.rankingHistoryAvailable ? '历史可用' : '降级' }}</strong><small>{{ rankingMethodLabel(pool.rankingMethodVersion) }}</small></span>
      <span>多周期证据 <strong>{{ evidenceStatusLabel(pool.multiHorizonEvidenceStatus) }}</strong><small>{{ pool.multiHorizonEvidenceMethodVersion || '暂无协议版本' }}</small></span>
      <span>挑战者模型 <strong>{{ challengerPoolText }}</strong><small>{{ pool.challengerModelVersion || pool.challengerModelNote || '离线训练后人工导入' }}</small></span>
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
    <a-alert v-if="pool.generatedTime && pool.multiHorizonEvidenceStatus !== 'AVAILABLE'"
      class="diagnostic-alert" :type="pool.multiHorizonEvidenceStatus === 'ERROR' ? 'error' : 'warning'" show-icon
      :message="`多周期证据：${evidenceStatusLabel(pool.multiHorizonEvidenceStatus)}`"
      :description="pool.multiHorizonEvidenceNote || '当前没有可用的多周期验证证据，候选分保持横截面基础口径。'" />

    <section v-if="pool.generatedTime && topIndustryStats.length" class="industry-ribbon">
      <div class="industry-ribbon-head"><strong>行业机会分布</strong><span>行业中性排序，避免单一高分行业霸屏</span></div>
      <div class="industry-pill-grid">
        <div v-for="item in topIndustryStats" :key="industryNameOf(item)" class="industry-pill">
          <div><span>{{ industryNameOf(item) }}</span><strong>{{ industryCount(item) }}只</strong></div>
          <small>入选{{ item.selectedCount || 0 }} · 均分{{ metricNumber(item.averageScore) }}</small>
          <i :style="{ width: industryShare(item) + '%' }"></i>
        </div>
      </div>
    </section>

    <section v-if="pool.generatedTime && (pool.horizonEvidences || []).length" class="horizon-evidence-ribbon">
      <div class="industry-ribbon-head"><strong>多周期验证证据</strong><span>Top-10收益已扣除单组往返成本</span></div>
      <div class="horizon-evidence-grid">
        <div v-for="item in pool.horizonEvidences" :key="item.holdingDays" :class="['horizon-evidence-item', String(item.evidenceStatus || '').toLowerCase()]">
          <span>{{ item.holdingDays }}日</span>
          <strong :class="priceClass(item.topKNetReturnPct)">{{ signedPct(item.topKNetReturnPct) }}</strong>
          <small>RankIC {{ metricFour(item.rankIcMean) }} · 换手 {{ formatPct(item.topKTurnoverPct) }}</small>
        </div>
      </div>
      <div v-if="(pool.groupStabilities || []).length" class="group-stability-row">
        <a-tooltip v-for="item in pool.groupStabilities.slice(0, 8)" :key="item.dimensionType + '-' + item.groupName" :title="(item.dimensionName || item.dimensionType) + '，样本' + (item.observationCount || 0)">
          <a-tag :color="groupStabilityColor(item.stabilityStatus)">{{ item.groupName }} {{ signedPct(item.netSpreadPct) }}</a-tag>
        </a-tooltip>
      </div>
    </section>

    <a-table class="candidate-table" row-key="securityId" :loading="loading" :columns="columns" :data-source="pool.candidates" :scroll="{ x: 2720 }" :pagination="{ pageSize: 20 }">
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'rank'"><span class="rank-badge">{{ record.rank }}</span></template>
        <template v-else-if="column.dataIndex === 'security'">
          <div class="security-cell"><strong>{{ record.securityName }}</strong><span>{{ record.symbol }}</span><small>{{ industryRankText(record) }}</small></div>
        </template>
        <template v-else-if="column.dataIndex === 'candidateLevel'"><a-tag :color="levelColor(record.candidateLevel)">{{ record.candidateLevel }}</a-tag><a-tag v-if="record.intraday" color="blue">盘中临时</a-tag></template>
        <template v-else-if="column.dataIndex === 'recommendationScore'">
          <a-tooltip :title="record.rankingNote || '横截面推荐分'">
            <div class="score-cell"><strong class="score-value">{{ metricNumber(record.recommendationScore) }}</strong><small>横截面 {{ metricNumber(record.rawRecommendationScore) }}</small><small>多周期 {{ metricNumber(record.multiHorizonScore) }}</small><small v-if="record.intraday">收盘{{ record.closeScore }} · {{ signedScore(record.scoreChange) }}</small></div>
          </a-tooltip>
        </template>
        <template v-else-if="column.dataIndex === 'stability'">
          <a-tooltip :title="(record.invalidationReasons || []).join('；') || '当前未触发明显失效条件'">
            <div class="stability-cell">
              <a-tag :color="confidenceColor(record.confidenceLevel)">{{ stabilityStatusText(record.stabilityStatus) }}</a-tag>
              <span>置信 {{ metricNumber(record.recommendationConfidence) }}%</span>
              <small>观察{{ record.observationDays || 1 }}日 · {{ rankChangeText(record.rankChange) }}</small>
            </div>
          </a-tooltip>
        </template>
        <template v-else-if="column.dataIndex === 'horizonScores'">
          <div class="horizon-score-cell"><span v-for="item in record.horizonScores || []" :key="item.holdingDays">{{ item.holdingDays }}日 <b>{{ metricNumber(item.score) }}</b></span></div>
        </template>
        <template v-else-if="column.dataIndex === 'challenger'">
          <a-tooltip :title="record.challengerNote || pool.challengerModelNote || '挑战者模型尚未形成可展示预测'">
            <div v-if="record.challengerPredictionPct != null" class="challenger-cell">
              <a-tag :color="challengerColor(record.challengerDirection)">{{ challengerDirectionText(record.challengerDirection) }}</a-tag>
              <strong :class="priceClass(record.challengerPredictionPct)">{{ signedPct(record.challengerPredictionPct) }}</strong>
              <small>20日行业超额 · 置信{{ metricNumber(record.challengerConfidence) }}%</small>
            </div>
            <span v-else class="muted-text">未预测</span>
          </a-tooltip>
        </template>
        <template v-else-if="column.dataIndex === 'crossSectionPercentiles'">
          <div class="percentile-cell"><span>市场 {{ formatPercentile(record.marketPercentile) }}</span><span>行业 {{ formatPercentile(record.industryPercentile) }}</span><span>中性 {{ formatPercentile(record.industryNeutralPercentile) }}</span></div>
        </template>
        <template v-else-if="column.dataIndex === 'crossSectionStatus'">
          <a-tooltip :title="record.rankingNote || crossSectionStatusText(record.crossSectionStatus)"><a-tag :color="crossSectionStatusColor(record.crossSectionStatus)">{{ crossSectionStatusText(record.crossSectionStatus) }}</a-tag></a-tooltip>
        </template>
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
    <a-modal v-model:open="forwardVisible" width="1000px" title="正式候选前向验证" :footer="null">
      <a-spin :spinning="forwardLoading">
        <div class="forward-actions">
          <a-button size="small" :loading="forwardFillLoading" @click="fillForwardOutcomes"><ReloadOutlined />回填已成熟结果</a-button>
          <span>只处理已达到5/10/20个交易日的记录，失败记录会保留并继续下一条</span>
        </div>
        <a-alert :type="forwardAlertType" show-icon :message="forwardSummary.conclusion || '等待数据'"
          :description="forwardSummary.note || '尚无可展示的正式候选前向结果。'" />
        <div class="forward-overview">
          <div><span>正式快照日</span><strong>{{ forwardSummary.snapshotDays || 0 }}</strong><small>{{ forwardSummary.startDate || '--' }} 至 {{ forwardSummary.endDate || '--' }}</small></div>
          <div><span>入选记录</span><strong>{{ forwardSummary.selectedCount || 0 }}</strong><small>版本 {{ forwardSummary.strategyVersionId || '历史' }} · 排除旧版 {{ forwardSummary.excludedOtherVersionCount || 0 }}</small></div>
          <div><span>平均行业集中度</span><strong>{{ formatPct(forwardSummary.averageIndustryConcentrationPct) }}</strong><small>最高 {{ formatPct(forwardSummary.maximumIndustryConcentrationPct) }}</small></div>
          <div><span>挑战者样本</span><strong>{{ forwardSummary.challenger?.sampleCount || 0 }}</strong><small>{{ forwardSummary.challenger?.modelVersion || '尚无线上观察样本' }}</small></div>
        </div>
        <div class="forward-horizons">
          <div v-for="item in forwardSummary.horizons || []" :key="item.holdingDays">
            <span>{{ item.holdingDays }}个交易日</span>
            <strong :class="priceClass(item.averageExcessPct)">{{ signedPct(item.averageExcessPct) }}</strong>
            <small>平均超额 · 命中 {{ formatPct(item.hitRatePct) }} · 样本 {{ item.sampleCount || 0 }}</small>
            <small>成熟率 {{ formatPct(item.maturityPct) }} · 待成熟 {{ item.pendingCount || 0 }} · 距门槛 {{ item.remainingToMinimumCount || 0 }}</small>
          </div>
        </div>
        <section v-if="(forwardSummary.twoWeekTrial?.positions || []).length" class="two-week-trial">
          <header>
            <div><strong>跨行业两周模拟观察</strong><span>{{ forwardSummary.twoWeekTrial.snapshotDate }} 入选 · 固定持有10个交易日</span></div>
            <a-tag :color="trialStatusColor(forwardSummary.twoWeekTrial.status)">{{ trialStatusText(forwardSummary.twoWeekTrial.status) }}</a-tag>
          </header>
          <div class="trial-summary">
            <span>标的 <strong>{{ forwardSummary.twoWeekTrial.selectedCount || 0 }}</strong>只</span>
            <span>行业 <strong>{{ forwardSummary.twoWeekTrial.industryCount || 0 }}</strong>个</span>
            <span>成熟 <strong>{{ formatPct(forwardSummary.twoWeekTrial.maturityPct) }}</strong></span>
            <span>等权平均超额 <strong :class="priceClass(forwardSummary.twoWeekTrial.averageExcessPct)">{{ signedPct(forwardSummary.twoWeekTrial.averageExcessPct) }}</strong></span>
          </div>
          <div class="trial-position-grid">
            <article v-for="item in forwardSummary.twoWeekTrial.positions" :key="item.securityId">
              <header><div><strong>{{ item.securityName }}</strong><small>{{ item.symbol || `ID ${item.securityId}` }}</small></div><a-tag :color="item.status === 'MATURED' ? 'green' : 'blue'">{{ item.status === 'MATURED' ? '已满10日' : '观察中' }}</a-tag></header>
              <p>{{ item.industryName }} · 入选第{{ item.rankNo || '--' }} · 入选价 {{ formatPrice(item.entryClose) }}</p>
              <footer><span>推荐分 {{ metricNumber(item.recommendationScore) }}</span><strong :class="priceClass(item.excessPct)">{{ item.status === 'MATURED' ? signedPct(item.excessPct) : '等待结果' }}</strong></footer>
            </article>
          </div>
          <p class="trial-note">{{ forwardSummary.twoWeekTrial.note }}</p>
        </section>
        <section v-if="(forwardSummary.latestCompletedTwoWeekTrial?.positions || []).length" class="two-week-trial completed-trial">
          <header>
            <div><strong>最近完成的两周观察</strong><span>{{ forwardSummary.latestCompletedTwoWeekTrial.snapshotDate }} 入选 · 已满10个交易日</span></div>
            <a-tag color="green">已完成</a-tag>
          </header>
          <div class="trial-summary">
            <span>标的 <strong>{{ forwardSummary.latestCompletedTwoWeekTrial.selectedCount || 0 }}</strong>只</span>
            <span>命中率 <strong>{{ formatPct(forwardSummary.latestCompletedTwoWeekTrial.hitRatePct) }}</strong></span>
            <span>等权收益 <strong :class="priceClass(forwardSummary.latestCompletedTwoWeekTrial.averageReturnPct)">{{ signedPct(forwardSummary.latestCompletedTwoWeekTrial.averageReturnPct) }}</strong></span>
            <span>等权超额 <strong :class="priceClass(forwardSummary.latestCompletedTwoWeekTrial.averageExcessPct)">{{ signedPct(forwardSummary.latestCompletedTwoWeekTrial.averageExcessPct) }}</strong></span>
          </div>
          <div class="trial-position-grid">
            <article v-for="item in forwardSummary.latestCompletedTwoWeekTrial.positions" :key="item.securityId">
              <header><div><strong>{{ item.securityName }}</strong><small>{{ item.symbol || `ID ${item.securityId}` }}</small></div><a-tag color="green">已满10日</a-tag></header>
              <p>{{ item.industryName }} · 收益 {{ signedPct(item.returnPct) }} · 基准 {{ signedPct(item.benchmarkPct) }}</p>
              <footer><span>入选价 {{ formatPrice(item.entryClose) }}</span><strong :class="priceClass(item.excessPct)">{{ signedPct(item.excessPct) }}</strong></footer>
            </article>
          </div>
          <p class="trial-note">{{ forwardSummary.latestCompletedTwoWeekTrial.note }}</p>
        </section>
        <section v-if="forwardSummary.drift" :class="['drift-panel', String(forwardSummary.drift.status || '').toLowerCase()]">
          <header>
            <div><strong>推荐分布与因子漂移</strong><span>{{ driftWindowText(forwardSummary.drift) }}</span></div>
            <a-tag :color="driftStatusColor(forwardSummary.drift.status)">{{ forwardSummary.drift.statusLabel || '样本不足' }}</a-tag>
          </header>
          <div class="drift-summary">
            <div><span>基线推荐分</span><strong>{{ metricFour(forwardSummary.drift.baselineAverageScore) }}</strong><small>{{ forwardSummary.drift.baselineWindowDays || 0 }}个快照日</small></div>
            <div><span>近期推荐分</span><strong>{{ metricFour(forwardSummary.drift.recentAverageScore) }}</strong><small>变化 {{ signedScoreDecimal(forwardSummary.drift.recommendationScoreShift) }}</small></div>
            <div><span>标准化偏移</span><strong>{{ metricFour(forwardSummary.drift.scoreStandardizedShift) }}</strong><small>相对基线标准差</small></div>
            <div><span>行业分布变化</span><strong>{{ formatPct(forwardSummary.drift.industryDistributionShiftPct) }}</strong><small>总变差距离</small></div>
          </div>
          <div v-if="(forwardSummary.drift.factors || []).length" class="factor-drift-grid">
            <div v-for="item in forwardSummary.drift.factors" :key="item.factorCode" class="factor-drift-item">
              <header><strong>{{ item.factorName }}</strong><a-tag :color="driftStatusColor(item.status)">{{ driftStatusText(item.status) }}</a-tag></header>
              <span>暴露 {{ formatPct(item.baselineAverageScorePct) }} → {{ formatPct(item.recentAverageScorePct) }}</span>
              <span>5日 RankIC {{ metricFour(item.baselineOutcomeRankIc) }} → {{ metricFour(item.recentOutcomeRankIc) }}</span>
              <span>成熟样本 {{ item.baselineOutcomeSampleCount || 0 }} → {{ item.recentOutcomeSampleCount || 0 }}</span>
              <small>{{ item.note }}</small>
            </div>
          </div>
          <a-alert class="drift-note" :type="forwardSummary.drift.status === 'ALERT' ? 'warning' : 'info'" show-icon :message="forwardSummary.drift.note" />
        </section>
        <a-table class="forward-table" size="small" row-key="quoteDate" :columns="forwardColumns"
          :data-source="forwardSummary.dailyTrends || []" :pagination="{ pageSize: 10, showSizeChanger: false }" :scroll="{ x: 720 }">
          <template #bodyCell="{ column, record }">
            <template v-if="String(column.dataIndex).includes('Excess')"><span :class="priceClass(record[column.dataIndex])">{{ signedPct(record[column.dataIndex]) }}</span></template>
            <template v-else-if="String(column.dataIndex).includes('HitRate') || column.dataIndex === 'industryConcentrationPct'">{{ formatPct(record[column.dataIndex]) }}</template>
          </template>
        </a-table>
        <div class="forward-details">
          <section><strong>行业分布</strong><div><a-tag v-for="item in forwardSummary.topIndustries || []" :key="item.name">{{ item.name }} · {{ item.count }}</a-tag><span v-if="!(forwardSummary.topIndustries || []).length">暂无样本</span></div></section>
          <section><strong>失效原因</strong><div><a-tag v-for="item in forwardSummary.invalidationReasons || []" :key="item.name" color="orange">{{ item.name }} · {{ item.count }}</a-tag><span v-if="!(forwardSummary.invalidationReasons || []).length">暂无记录</span></div></section>
        </div>
        <a-alert class="challenger-note" type="info" show-icon message="挑战者旁路对照"
          :description="forwardSummary.challenger?.note || '挑战者仅用于观察，不参与正式候选排序。'" />
      </a-spin>
    </a-modal>
  </div>
</template>

<script setup>
  import { computed, reactive, ref } from 'vue';
  import { BarChartOutlined, DownloadOutlined, LineChartOutlined, ReloadOutlined, ScanOutlined } from '@ant-design/icons-vue';
  import { quantCandidateApi } from '/@/api/business/quant/quant-candidate-api';
  import { smartSentry } from '/@/lib/smart-sentry';
  import { message } from 'ant-design-vue';

  const emit = defineEmits(['analyze', 'open-kline', 'add-watchlist']);
  const loading = ref(false);
  const minAverageAmountWan = ref(0);
  const form = reactive({ mode: 'CLOSE', securityType: 'STOCK', minScore: 50, limit: 20 });
  const pool = reactive({ mode: 'CLOSE', quoteDate: '', realtimeQuoteTime: '', generatedTime: '', totalUniverseCount: 0, localDataSecurityCount: 0, coveragePct: 0, fullMarketComparable: false, scannedCount: 0, qualifiedCount: 0, closeQualifiedCount: 0, realtimeRequestedCount: 0, realtimeAvailableCount: 0, realtimeDelayedCount: 0, intradayAvailable: false, insufficientHistoryCount: 0, staleQuoteCount: 0, excludedNameCount: 0, lowLiquidityCount: 0, insufficientMetricCount: 0, belowScoreCount: 0, highestScore: undefined, fundFlowAvailable: false, scanScope: '', dataNote: '', diagnostics: [], multiHorizonEvidenceStatus: 'MISSING', multiHorizonEvidenceMethodVersion: '', multiHorizonEvidenceNote: '', buyAllowed: true, buyBlockReason: '', candidates: [] });
  const forwardVisible = ref(false);
  const forwardLoading = ref(false);
  const forwardFillLoading = ref(false);
  const forwardSummary = ref({ horizons: [], dailyTrends: [], topIndustries: [], invalidationReasons: [], challenger: {} });
  const forwardColumns = [
    { title: '评分日', dataIndex: 'quoteDate', width: 105, fixed: 'left' },
    { title: '候选', dataIndex: 'sampleCount', width: 65, align: 'right' },
    { title: '5日命中', dataIndex: 'forward5HitRatePct', width: 90, align: 'right' },
    { title: '5日超额', dataIndex: 'forward5AverageExcessPct', width: 90, align: 'right' },
    { title: '10日命中', dataIndex: 'forward10HitRatePct', width: 95, align: 'right' },
    { title: '10日超额', dataIndex: 'forward10AverageExcessPct', width: 95, align: 'right' },
    { title: '20日命中', dataIndex: 'forward20HitRatePct', width: 95, align: 'right' },
    { title: '20日超额', dataIndex: 'forward20AverageExcessPct', width: 95, align: 'right' },
    { title: '行业集中', dataIndex: 'industryConcentrationPct', width: 95, align: 'right' },
  ];
  const forwardAlertType = computed(() => forwardSummary.value.storageAvailable === false ? 'error'
    : forwardSummary.value.conclusion === '阶段表现为正' ? 'success'
      : ['阶段表现偏弱', '漂移预警'].includes(forwardSummary.value.conclusion) ? 'warning' : 'info');
  const modeOptions = [{ label: '收盘筛选', value: 'CLOSE' }, { label: '盘中判断', value: 'INTRADAY' }];
  const typeOptions = [{ label: 'A股', value: 'STOCK' }, { label: 'ETF', value: 'ETF' }, { label: '全部', value: 'ALL' }];
  const columns = [
    { title: '#', dataIndex: 'rank', width: 52, fixed: 'left' }, { title: '标的', dataIndex: 'security', width: 190, fixed: 'left' },
    { title: '候选结论', dataIndex: 'candidateLevel', width: 125 }, { title: '稳定推荐分', dataIndex: 'recommendationScore', width: 125, align: 'center' },
    { title: '稳定性', dataIndex: 'stability', width: 145 }, { title: '周期分', dataIndex: 'horizonScores', width: 145 },
    { title: '挑战者观察', dataIndex: 'challenger', width: 180, help: '离线Ridge模型预测的未来20日行业相对收益，仅旁路观察，不参与正式推荐分和排名。' },
    { title: '横截面分位', dataIndex: 'crossSectionPercentiles', width: 145 }, { title: '排序口径', dataIndex: 'crossSectionStatus', width: 120 },
    { title: '价格', dataIndex: 'closePrice', width: 95, align: 'right' }, { title: '当日', dataIndex: 'changePct', width: 85, align: 'right' },
    { title: '近20日', dataIndex: 'return20Pct', width: 90, align: 'right' }, { title: '核心因子', dataIndex: 'factorScores', width: 180 },
    { title: '参考买入区间', dataIndex: 'entryRange', width: 150, align: 'right' }, { title: '止损', dataIndex: 'stopLoss', width: 90, align: 'right' },
    { title: '目标', dataIndex: 'targetPrice', width: 90, align: 'right' }, { title: '20日日均额', dataIndex: 'averageAmount20', width: 115, align: 'right' },
    { title: '资金板块共振', dataIndex: 'capitalFlowStatus', width: 140 }, { title: '波动风险', dataIndex: 'riskLevel', width: 90 },
    { title: '买入状态', dataIndex: 'buyAllowed', width: 110 }, { title: '操作', dataIndex: 'action', width: 210, fixed: 'right' },
  ];
  const diagnosticMessage = computed(() => (pool.diagnostics || []).join('；'));
  const challengerPoolText = computed(() => {
    if (pool.challengerModelAvailable) return '观察中 · ' + (pool.challengerPredictedCount || 0) + '只';
    if (pool.challengerModelStorageAvailable === false) return '数据库未升级';
    return '未导入';
  });
  const highestRecommendationScore = computed(() => metricNumber(pool.candidates?.[0]?.recommendationScore));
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
    return `已按后端正式推荐分排序；行业分布：${top}${capText}`;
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
  function metricFour(value) { return value == null ? '--' : Number(value).toFixed(4); }
  function rankingMethodLabel(value) { return ({ MULTI_HORIZON_STABILITY_V1: '多周期稳定 V1', MULTI_HORIZON_STABILITY_V2: '多周期稳定 V2', MULTI_HORIZON_STABILITY_V3: '合格证据稳定 V3' })[value] || value || '旧排序'; }
  function evidenceStatusLabel(value) { return ({ AVAILABLE: '已通过并参与排序', UNQUALIFIED: '验证未通过', MISSING: '尚未生成', INCOMPATIBLE: '协议不兼容', INVALID: '结果无效', ERROR: '读取失败', SIMULATION: '模拟不读取' })[value] || '状态未知'; }
  function stabilityStatusText(value) { return ({ STABLE: '相对稳定', OBSERVING: '观察中', RANK_JUMP: '排名跳变', HORIZON_DIVERGED: '周期分歧', NEGATIVE_EVIDENCE: '证据偏弱', EVIDENCE_MISSING: '证据不足' })[value] || '待观察'; }
  function confidenceColor(value) { return ({ HIGH: 'green', MEDIUM: 'blue', LOW: 'orange' })[value] || 'default'; }
  function challengerColor(value) { return ({ POSITIVE: 'red', NEUTRAL: 'blue', NEGATIVE: 'green' })[value] || 'default'; }
  function challengerDirectionText(value) { return ({ POSITIVE: '相对偏强', NEUTRAL: '中性', NEGATIVE: '相对偏弱' })[value] || '观察'; }
  function groupStabilityColor(value) { return ({ POSITIVE: 'green', WEAK: 'orange', INSUFFICIENT: 'default' })[value] || 'default'; }
  function rankChangeText(value) { const n = Number(value || 0); return value == null ? '首次入池' : n > 0 ? '升' + n + '名' : n < 0 ? '降' + Math.abs(n) + '名' : '排名持平'; }
  function industryRankText(record) {
    const industry = record.industryName || '行业待补充';
    return record.industryRank ? `${industry} · 行业内第${record.industryRank}/${record.industryCandidateCount || '--'}` : industry;
  }


  async function openForwardValidation() {
    forwardVisible.value = true;
    forwardLoading.value = true;
    try {
      const response = await quantCandidateApi.forwardValidation({ securityType: form.securityType, lookbackDays: 180 });
      forwardSummary.value = response.data || {};
    } catch (error) {
      smartSentry.captureError(error);
    } finally {
      forwardLoading.value = false;
    }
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
      推荐分: item.recommendationScore,
      横截面原始分: item.rawRecommendationScore,
      多周期证据分: item.multiHorizonScore,
      推荐置信度: item.recommendationConfidence,
      挑战者20日行业超额预测: item.challengerPredictionPct,
      挑战者校准置信度: item.challengerConfidence,
      挑战者方向: challengerDirectionText(item.challengerDirection),
      挑战者模型版本: item.challengerModelVersion,
      稳定状态: stabilityStatusText(item.stabilityStatus),
      观察天数: item.observationDays,
      上次排名: item.previousRank,
      排名变化: item.rankChange,
      换手惩罚: item.turnoverPenalty,
      失效原因: (item.invalidationReasons || []).join('；'),
      旧绝对分: item.absoluteScore ?? item.totalScore,
      市场分位: formatPercentile(item.marketPercentile),
      行业分位: formatPercentile(item.industryPercentile),
      行业中性分位: formatPercentile(item.industryNeutralPercentile),
      横截面状态: crossSectionStatusText(item.crossSectionStatus),
      排序说明: item.rankingNote || '',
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
  function formatPercentile(value) { return value == null ? '--' : `P${Number(value).toFixed(1)}`; }
  function formatDateTime(value) { return value ? String(value).replace('T', ' ').slice(5, 16) : '--'; }
  function signedScore(value) { const n = Number(value || 0); return (n > 0 ? '+' : '') + n + '分'; }
  function signedScoreDecimal(value) { return value == null ? '--' : `${Number(value) > 0 ? '+' : ''}${Number(value).toFixed(2)}分`; }
  function signedPct(value) { return value == null ? '--' : `${Number(value) > 0 ? '+' : ''}${Number(value).toFixed(2)}%`; }
  function formatAmount(value) { if (value == null) return '--'; const n = Math.abs(Number(value)); return n >= 1e8 ? `${(Number(value) / 1e8).toFixed(2)}亿` : `${(Number(value) / 1e4).toFixed(2)}万`; }
  function priceClass(value) { return Number(value) > 0 ? 'price-up' : Number(value) < 0 ? 'price-down' : ''; }
  function levelColor(level) { return level === '重点关注' ? 'red' : level === '参考买入' ? 'volcano' : level === '仅观察' ? 'default' : 'orange'; }
  function riskColor(level) { return level === '较低' ? 'green' : level === '较高' ? 'red' : 'orange'; }
  function crossSectionStatusText(status) { return ({ AVAILABLE: '全市场有效', LOCAL_SAMPLE: '本地样本', SMALL_SAMPLE: '小样本回退', INDUSTRY_MISSING: '行业缺失', TYPE_FALLBACK: '同类不足' })[status] || '待计算'; }
  function crossSectionStatusColor(status) { return status === 'AVAILABLE' ? 'green' : status === 'LOCAL_SAMPLE' ? 'blue' : status === 'SMALL_SAMPLE' ? 'orange' : 'default'; }
  function driftStatusText(status) { return ({ STABLE: '稳定', WATCH: '观察', ALERT: '预警', INSUFFICIENT: '样本不足' })[status] || '待判断'; }
  function driftStatusColor(status) { return ({ STABLE: 'green', WATCH: 'orange', ALERT: 'red', INSUFFICIENT: 'default' })[status] || 'default'; }
  function trialStatusText(status) { return ({ EMPTY: '等待快照', OBSERVING: '观察中', PARTIAL: '部分成熟', COMPLETED: '已完成' })[status] || '待判断'; }
  function trialStatusColor(status) { return ({ OBSERVING: 'blue', PARTIAL: 'orange', COMPLETED: 'green' })[status] || 'default'; }
  function driftWindowText(drift) {
    if (!drift?.baselineStartDate || !drift?.recentStartDate) return '等待形成可比较的基线与近期窗口';
    return `${drift.baselineStartDate} 至 ${drift.baselineEndDate} 对比 ${drift.recentStartDate} 至 ${drift.recentEndDate}`;
  }
  async function fillForwardOutcomes() {
    if (forwardFillLoading.value) return;
    forwardFillLoading.value = true;
    try {
      const response = await quantCandidateApi.fillForwardOutcomes({ limit: 2000 });
      const messageText = response?.data?.message || '前向结果回填已完成';
      message.info(messageText);
      const refreshed = await quantCandidateApi.forwardValidation({ securityType: form.securityType, lookbackDays: 180 });
      forwardSummary.value = refreshed.data || {};
    } catch (error) {
      smartSentry.captureError(error);
      message.error('前向结果回填失败，请稍后重试');
    } finally {
      forwardFillLoading.value = false;
    }
  }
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
  .horizon-evidence-ribbon { margin: 12px 0; padding: 13px; border: 1px solid #e7edf3; border-radius: 12px; background: #fbfdff; }
  .horizon-evidence-grid { margin-top: 10px; display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px; }
  .horizon-evidence-item { padding: 10px 12px; border: 1px solid #e7edf3; border-left: 3px solid #1677ff; border-radius: 9px; background: #fff; display: grid; grid-template-columns: auto 1fr; align-items: baseline; gap: 3px 10px; }
  .horizon-evidence-item.weak { border-left-color: #d46b08; }
  .horizon-evidence-item span { color: #66717e; font-size: 12px; }
  .horizon-evidence-item strong { text-align: right; font-size: 17px; }
  .horizon-evidence-item small { grid-column: 1 / -1; color: #8a929c; }
  .group-stability-row { margin-top: 9px; display: flex; flex-wrap: wrap; gap: 5px; }
  .group-stability-row :deep(.ant-tag) { margin: 0; }
  .stability-cell { display: flex; flex-direction: column; align-items: flex-start; gap: 3px; color: #59636f; font-size: 12px; }
  .stability-cell :deep(.ant-tag) { margin: 0; }
  .stability-cell small { color: #8a929c; }
  .horizon-score-cell { display: flex; flex-direction: column; gap: 3px; color: #727b86; font-size: 11px; }
  .horizon-score-cell b { color: #263142; }
  .challenger-cell { display: grid; grid-template-columns: auto 1fr; align-items: center; gap: 3px 6px; }
  .challenger-cell strong { text-align: right; }
  .challenger-cell small { grid-column: 1 / -1; color: #64748b; white-space: nowrap; }
  .muted-text { color: #94a3b8; font-size: 12px; }
  .security-cell { display: flex; flex-direction: column; line-height: 1.45; }
  .security-cell strong { color: #202631; }
  .security-cell span { color: #7a8089; font-size: 12px; }
  .security-cell small { width: fit-content; max-width: 128px; margin-top: 3px; border-radius: 10px; padding: 1px 7px; background: #f3f6fa; color: #68717b; font-size: 11px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .score-cell, .price-cell { display: flex; flex-direction: column; align-items: center; gap: 3px; }
  .score-cell small, .price-cell small { color: #8a929c; font-size: 10px; white-space: nowrap; }
  .percentile-cell { display: flex; flex-direction: column; gap: 2px; color: #59636f; font-size: 11px; line-height: 1.35; }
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

  .forward-overview { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 10px; margin: 16px 0; }
  .forward-actions { display: flex; align-items: center; gap: 10px; margin: 12px 0; color: #7b8490; font-size: 12px; }
  .forward-overview > div { min-width: 0; padding: 11px; border-left: 3px solid #1677ff; background: #f7f9fc; }
  .forward-overview span, .forward-overview small { display: block; color: #7b8490; font-size: 12px; }
  .forward-overview strong { display: block; margin: 3px 0; color: #1f2937; font-size: 21px; }
  .forward-overview small { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .forward-horizons { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; margin-bottom: 16px; }
  .forward-horizons > div { padding: 13px; border: 1px solid #e5eaf0; border-radius: 8px; background: #fff; }
  .forward-horizons span, .forward-horizons small { display: block; color: #7b8490; font-size: 12px; }
  .forward-horizons strong { display: block; margin: 7px 0 3px; font-size: 23px; }
  .two-week-trial { margin: 0 0 16px; padding: 14px 0; border-top: 1px solid #e4e9ef; border-bottom: 1px solid #e4e9ef; }
  .completed-trial { border-top: 0; padding-top: 0; }
  .two-week-trial > header { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; }
  .two-week-trial > header > div { display: flex; flex-direction: column; gap: 3px; }
  .two-week-trial > header span, .two-week-trial small { color: #7b8490; font-size: 11px; }
  .trial-summary { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 8px; margin-top: 12px; }
  .trial-summary > span { padding: 8px 10px; background: #f7f9fc; color: #7b8490; font-size: 11px; }
  .trial-summary strong { display: block; margin-top: 3px; color: #263142; font-size: 16px; }
  .trial-position-grid { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 8px; margin-top: 10px; }
  .trial-position-grid article { min-width: 0; padding: 10px; border: 1px solid #e4e9ef; border-radius: 6px; background: #fff; }
  .trial-position-grid article > header, .trial-position-grid article > footer { display: flex; align-items: flex-start; justify-content: space-between; gap: 6px; }
  .trial-position-grid article > header > div { min-width: 0; display: flex; flex-direction: column; }
  .trial-position-grid article > header strong, .trial-position-grid article > header small { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .trial-position-grid article p { margin: 8px 0; color: #727b86; font-size: 10px; line-height: 1.5; }
  .trial-position-grid article footer { color: #7b8490; font-size: 10px; }
  .trial-note { margin: 10px 0 0; color: #7b8490; font-size: 11px; }
  .drift-panel { margin: 0 0 16px; padding: 14px; border: 1px solid #dce8e2; border-left: 3px solid #168f63; background: #f8fffb; }
  .drift-panel.watch { border-color: #f1dfc5; border-left-color: #d46b08; background: #fffbf5; }
  .drift-panel.alert { border-color: #f0d4d4; border-left-color: #cf1322; background: #fffafa; }
  .drift-panel.insufficient { border-color: #e3e8ee; border-left-color: #87909b; background: #fafbfc; }
  .drift-panel > header, .factor-drift-item > header { display: flex; align-items: flex-start; justify-content: space-between; gap: 10px; }
  .drift-panel > header > div { min-width: 0; display: flex; flex-direction: column; gap: 3px; }
  .drift-panel > header span { color: #7b8490; font-size: 11px; }
  .drift-summary { margin-top: 12px; display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 8px; }
  .drift-summary > div { min-width: 0; padding: 9px 10px; border: 1px solid rgba(220, 226, 233, .9); background: rgba(255, 255, 255, .82); display: flex; flex-direction: column; }
  .drift-summary span, .drift-summary small { color: #7b8490; font-size: 10px; }
  .drift-summary strong { margin: 3px 0; color: #263142; font-size: 17px; }
  .factor-drift-grid { margin-top: 10px; display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px; }
  .factor-drift-item { min-width: 0; padding: 9px; border: 1px solid #e4e9ef; background: #fff; display: flex; flex-direction: column; gap: 4px; }
  .factor-drift-item span, .factor-drift-item small { color: #66717e; font-size: 11px; line-height: 1.45; }
  .factor-drift-item small { color: #87909b; }
  .drift-note { margin-top: 10px; }
  .forward-table { margin-top: 6px; }
  .forward-details { display: grid; grid-template-columns: 1fr 1fr; gap: 14px; margin-top: 16px; }
  .forward-details section { padding: 12px; background: #f7f9fc; }
  .forward-details section > strong { display: block; margin-bottom: 9px; color: #263142; }
  .forward-details section > div { display: flex; flex-wrap: wrap; gap: 6px; color: #8a929c; }
  .forward-details :deep(.ant-tag) { margin: 0; white-space: normal; }
  .challenger-note { margin-top: 14px; }
  @media (max-width: 760px) {
    .drift-summary { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .factor-drift-grid { grid-template-columns: 1fr; }
    .trial-summary, .trial-position-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  }
</style>




