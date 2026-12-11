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
      <a-segmented v-model:value="actionFilter" :options="actionFilterOptions" />
      <a-button :disabled="!pool.candidates.length" @click="exportExcel"><DownloadOutlined />导出Excel</a-button>
      <a-button @click="openForwardValidation"><BarChartOutlined />前向验证</a-button>
    </div>

    <section class="recommendation-readiness" :class="`readiness-${String(recommendationReadiness.status || 'BLOCKED').toLowerCase()}`">
      <div class="readiness-main">
        <a-tag :color="recommendationReadinessColor">{{ recommendationReadiness.statusLabel || '推荐状态不可用' }}</a-tag>
        <div>
          <strong>{{ recommendationFormalAllowed ? '当前策略可生成正式候选' : '当前结果仅作研究观察' }}</strong>
          <span>数据日 {{ recommendationReadiness.dataDate || '--' }} · 策略 {{ recommendationReadiness.strategyVersionName || '--' }} #{{ recommendationReadiness.strategyVersionId || '--' }}</span>
        </div>
      </div>
      <div class="readiness-reasons">
        <span v-for="reason in topReadinessReasons" :key="reason">{{ reason }}</span>
        <span v-if="!topReadinessReasons.length">{{ recommendationFormalAllowed
          ? '完整行情、同版本验证证据和模拟登记均已通过；仍需人工核对可成交性与组合风险。'
          : '尚无可核验的正式推荐通过证据；当前保持研究观察，请等待门禁状态或查看完整扫描审计。' }}</span>
      </div>
      <div v-if="!recommendationFormalAllowed" class="readiness-next-step">下一步：{{ readinessNextStep }}</div>
    </section>

    <a-alert v-if="pool.generatedTime && recommendationFormalAllowed && !poolFormalAllowed" class="diagnostic-alert" type="warning" show-icon
      :message="`现有列表为 ${pool.quoteDate || '未知数据日'} · 策略 #${pool.strategyVersionId || '--'} 的扫描结果，与当前正式就绪的数据日 ${recommendationReadiness.dataDate || '--'} · 策略 #${recommendationReadiness.strategyVersionId || '--'} 不一致。旧结果仅供研究观察，请重新扫描。`" />

    <section class="candidate-first-view" aria-label="候选池当前状态">
      <div><small>就绪状态</small><strong>{{ recommendationReadiness.statusLabel || '待检查' }}</strong></div>
      <div><small>当前候选</small><strong>{{ pool.generatedTime ? filteredCandidates.length : '--' }} <em v-if="pool.generatedTime">/ {{ pool.candidates.length }} 只</em></strong></div>
      <div><small>数据覆盖</small><strong>{{ pool.generatedTime ? formatPct(pool.coveragePct) : '--' }}</strong></div>
      <div><small>当前动作</small><strong>{{ poolBuyGate.label }}</strong></div>
    </section>

    <a-alert :type="pool.generatedTime && pool.fullMarketComparable === false ? 'warning' : 'info'" show-icon :message="pool.dataNote || '收盘筛选使用正式日K；盘中判断只对收盘预选结果进行实时临时复评。'" />
    <a-alert v-if="requestError" class="diagnostic-alert" type="error" show-icon :message="requestError">
      <template #action><a-button size="small" @click="scan">重新扫描</a-button></template>
    </a-alert>
    <a-alert v-if="emptyState && !loading" class="diagnostic-alert" :type="emptyState.type" show-icon :message="emptyState.title" :description="emptyState.description">
      <template #action>
        <a-button v-if="emptyState.action === 'RESET_FILTER'" size="small" @click="actionFilter = 'ALL'">查看全部</a-button>
        <a-button v-else-if="emptyState.action === 'RELAX'" size="small" @click="resetFiltersAndScan">放宽条件并扫描</a-button>
        <a-button v-else-if="emptyState.action === 'SCAN'" size="small" @click="scan">扫描候选</a-button>
      </template>
    </a-alert>
    <details v-if="pool.generatedTime" class="candidate-audit-details">
      <summary>完整扫描与排序审计 · {{ pool.scannedCount || 0 }} 只已扫描</summary>
      <div class="candidate-summary">
      <span>扫描模式 <strong>{{ pool.mode === 'INTRADAY' ? (pool.intradayAvailable ? '盘中复评' : '盘中回退') : '收盘筛选' }}</strong></span>
      <span>收盘基准日 <strong>{{ pool.quoteDate || '--' }}</strong></span>
      <span>数据覆盖 <strong>{{ formatPct(pool.coveragePct) }}</strong><small>{{ pool.localDataSecurityCount || 0 }}/{{ pool.totalUniverseCount || 0 }}只</small></span>
      <span v-if="pool.mode === 'INTRADAY'">实时行情 <strong>{{ pool.realtimeAvailableCount || 0 }}/{{ pool.realtimeRequestedCount || 0 }}只</strong><small>{{ formatDateTime(pool.realtimeQuoteTime) }}</small></span>
      <span>本地 <strong>{{ pool.localDataSecurityCount || 0 }}</strong> 只</span>
      <span>扫描 <strong>{{ pool.scannedCount }}</strong> 只</span>
      <span>达标 <strong>{{ pool.qualifiedCount }}</strong> 只</span>
      <span>可跟进 <strong>{{ pool.actionableCount ?? actionableCandidateCount }}</strong> 只<small>重点{{ pool.researchReadyCount ?? actionCount('RESEARCH_READY') }} · 观察{{ pool.watchWaitCount ?? actionCount('WATCH_WAIT') }}</small></span>
      <span>阻断 <strong>{{ blockedCandidateCount }}</strong> 只<small>证据{{ pool.evidenceBlockedCount ?? actionCount('EVIDENCE_BLOCKED') }} · 风险{{ pool.riskBlockedCount ?? actionCount('RISK_BLOCKED') }} · 数据{{ pool.dataBlockedCount ?? actionCount('DATA_BLOCKED') }}</small></span>
      <span>最高推荐分 <strong>{{ highestRecommendationScore }}</strong></span>
      <span>最高旧总分 <strong>{{ pool.highestScore ?? '--' }}</strong></span>
      <span>稳定排序 <strong>{{ pool.rankingHistoryAvailable ? '历史可用' : '降级' }}</strong><small>{{ rankingMethodLabel(pool.rankingMethodVersion) }}</small></span>
      <span>观察存储 <strong>{{ snapshotStorageLabel(pool.snapshotStorageType) }}</strong><small>{{ pool.snapshotStored ? '本次已记录' : (pool.snapshotStorageAvailable ? '本次无新增' : '存储不可用') }}</small></span>
      <span>多周期证据 <strong>{{ evidenceStatusLabel(pool.multiHorizonEvidenceStatus) }}</strong><small>{{ pool.multiHorizonEvidenceMethodVersion || '暂无协议版本' }}</small></span>
      <span>挑战者模型 <strong>{{ challengerPoolText }}</strong><small>{{ pool.challengerModelVersion || pool.challengerModelNote || '离线训练后人工导入' }}</small></span>
      <span>资金共振 <strong>{{ pool.fundFlowAvailable ? '已启用' : '暂不可用' }}</strong></span>
      <span>买入门禁 <strong :class="poolBuyGate.color === 'orange' ? 'price-down' : ''">{{ poolBuyGate.label }}</strong><small>{{ poolBuyGate.label === '待检查' ? poolBuyGate.tip : (pool.buyBlockReason || poolBuyGate.tip) }}</small></span>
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
    </details>
    <a-alert v-if="pool.generatedTime && diagnosticMessage" class="diagnostic-alert" type="warning" show-icon :message="diagnosticMessage" />
    <a-alert v-if="pool.generatedTime && industryDistributionMessage" class="diagnostic-alert" type="info" show-icon :message="industryDistributionMessage" />
    <section v-if="pool.generatedTime && (pool.recommendationActionNote || (pool.topWatchPoints || []).length)" class="recommendation-action-ribbon">
      <div>
        <strong>{{ pool.recommendationActionNote || '推荐行动分层已生成' }}</strong>
        <span>当前筛选显示 {{ filteredCandidates.length }} / {{ pool.candidates.length || 0 }} 只</span>
      </div>
      <div class="watch-point-tags">
        <a-tag v-for="item in pool.topWatchPoints || []" :key="item" color="blue">{{ item }}</a-tag>
      </div>
    </section>
    <section v-if="pool.generatedTime" class="review-workbench">
      <div class="review-workbench-head">
        <div>
          <strong>今日复核队列</strong>
          <span>按人工复核就绪度排序，只做人工复核进度记录，不改变推荐分和排序</span>
          <small :class="reviewStorageAvailable === false ? 'review-storage-warning' : ''">{{ reviewStorageNote }}</small>
        </div>
        <div class="review-progress">
          <a-tag color="blue">待复核 {{ reviewProgress.pending }}</a-tag>
          <a-tag color="green">已复核 {{ reviewProgress.reviewed }}</a-tag>
          <a-tag color="orange">继续观察 {{ reviewProgress.watch }}</a-tag>
          <a-tag>暂不考虑 {{ reviewProgress.skip }}</a-tag>
        </div>
      </div>
      <div v-if="reviewQueue.length" class="review-card-grid">
        <article v-for="item in reviewQueue" :key="item.securityId" class="review-card">
          <header>
            <div>
              <strong>{{ item.securityName }}</strong>
              <span>{{ item.symbol }} · {{ item.industryName || '行业待补充' }}</span>
            </div>
            <a-tag :color="reviewStatusColor(reviewStatus(item))">{{ reviewStatusText(reviewStatus(item)) }}</a-tag>
          </header>
          <div class="review-score-row">
            <span>复核就绪度 <b>{{ item.manualReviewReadinessScore ?? '--' }}</b></span>
            <span>{{ item.manualReviewReadinessLabel || '待复核' }}</span>
            <a-tag :color="actionStatusColor(item.recommendationActionStatus)">{{ item.recommendationActionLabel || actionStatusText(item.recommendationActionStatus) }}</a-tag>
          </div>
          <div v-if="reviewDetail(item).reviewOutcome" class="review-attribution-summary">
            <a-tag :color="reviewOutcomeColor(reviewDetail(item).reviewOutcome)">{{ reviewOutcomeText(reviewDetail(item).reviewOutcome) }}</a-tag>
            <span v-if="reviewDetail(item).errorReasonLabels?.length">{{ reviewDetail(item).errorReasonLabels.join('、') }}</span>
          </div>
          <p>{{ item.recommendationSummary || item.primaryWatchPoint || '等待更多前向表现确认' }}</p>
          <ul v-if="(item.recommendationNextSteps || []).length">
            <li v-for="step in (item.recommendationNextSteps || []).slice(0, 2)" :key="step">{{ step }}</li>
          </ul>
          <footer>
            <a-space wrap size="small">
              <a-button size="small" type="link" @click="emit('analyze', item)">分析</a-button>
              <a-button size="small" type="link" @click="emit('open-kline', item)">K线</a-button>
              <a-button size="small" type="link" @click="emit('add-watchlist', item)">自选</a-button>
              <a-tooltip :title="canReviewAttribution(item) ? '绑定当前正式候选快照和策略版本' : '研究观察只可记录复核进度；复盘归因仅对正式候选快照开放'">
                <a-button size="small" type="link" :disabled="!canReviewAttribution(item)" @click="openReviewAttribution(item)">复盘归因</a-button>
              </a-tooltip>
              <a-button size="small" @click="markReviewStatus(item, 'REVIEWED')">已复核</a-button>
              <a-button size="small" @click="markReviewStatus(item, 'WATCH')">继续观察</a-button>
              <a-button size="small" danger @click="markReviewStatus(item, 'SKIP')">暂不考虑</a-button>
            </a-space>
          </footer>
        </article>
      </div>
      <a-empty v-else class="review-empty" description="当前没有可跟进复核候选；可先查看阻断原因或等待数据/前向证据成熟" />
    </section>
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
      <div class="industry-ribbon-head"><strong>多周期验证证据</strong><span>证据区间 {{ horizonEvidenceRange }} · Top-10收益已扣除单组往返成本</span></div>
      <div class="horizon-evidence-grid">
        <div v-for="item in pool.horizonEvidences" :key="item.holdingDays" :class="['horizon-evidence-item', String(item.evidenceStatus || '').toLowerCase()]">
          <span>{{ item.holdingDays }}日</span>
          <strong :class="priceClass(item.topKNetReturnPct)">{{ signedPct(item.topKNetReturnPct) }}</strong>
          <small>RankIC {{ metricFour(item.rankIcMean) }} · 换手 {{ formatPct(item.topKTurnoverPct) }}</small>
          <small>截止 {{ item.dataCutoffDate || '--' }} · 样本日 {{ item.validDateCount || 0 }}</small>
        </div>
      </div>
      <div v-if="(pool.groupStabilities || []).length" class="group-stability-row">
        <a-tooltip v-for="item in pool.groupStabilities.slice(0, 8)" :key="item.dimensionType + '-' + item.groupName" :title="(item.dimensionName || item.dimensionType) + '，样本' + (item.observationCount || 0)">
          <a-tag :color="groupStabilityColor(item.stabilityStatus)">{{ item.groupName }} {{ signedPct(item.netSpreadPct) }}</a-tag>
        </a-tooltip>
      </div>
      <p class="evidence-disclaimer">{{ pool.horizonEvidences[0]?.disclaimer || '历史验证只说明过去样本表现，不代表未来收益。' }}</p>
    </section>

    <a-table class="candidate-table" row-key="securityId" :loading="loading" :columns="columns" :data-source="filteredCandidates" :scroll="{ x: 3160 }" :pagination="{ pageSize: 20 }">
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'rank'"><span class="rank-badge">{{ record.rank }}</span></template>
        <template v-else-if="column.dataIndex === 'security'">
          <div class="security-cell"><strong>{{ record.securityName }}</strong><span>{{ record.symbol }}</span><small>{{ industryRankText(record) }}</small></div>
        </template>
        <template v-else-if="column.dataIndex === 'candidateLevel'"><a-tag :color="levelColor(record.candidateLevel)">{{ record.candidateLevel }}</a-tag><a-tag v-if="record.intraday" color="blue">盘中临时</a-tag></template>
        <template v-else-if="column.dataIndex === 'recommendationActionStatus'">
          <a-tooltip :title="record.recommendationSummary || record.primaryWatchPoint || '等待系统生成推荐分层'">
            <div class="action-status-cell">
              <a-tag :color="actionStatusColor(record.recommendationActionStatus)">{{ record.recommendationActionLabel || actionStatusText(record.recommendationActionStatus) }}</a-tag>
              <small>{{ record.primaryPositiveSignal || '综合评分入池' }}</small>
              <small v-if="record.buyBlockCode">下一步：{{ buyBlockNextStep(record.buyBlockCode) }}</small>
              <small>{{ record.manualReviewReadinessLabel || '待复核' }} {{ record.manualReviewReadinessScore ?? '--' }}</small>
            </div>
          </a-tooltip>
        </template>
        <template v-else-if="column.dataIndex === 'recommendationSummary'">
          <div class="recommendation-summary-cell">
            <strong>{{ record.primaryPositiveSignal || '综合评分入池' }}</strong>
            <small>{{ record.primaryWatchPoint || record.recommendationSummary || '等待更多前向表现确认' }}</small>
            <ul v-if="(record.recommendationNextSteps || []).length" class="next-step-list">
              <li v-for="step in (record.recommendationNextSteps || []).slice(0, 3)" :key="step">{{ step }}</li>
            </ul>
          </div>
        </template>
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
              <small>连续{{ record.observationDays || 1 }}/{{ record.minimumStableObservationDays || 3 }}日 · {{ rankChangeText(record.rankChange) }}</small>
              <small v-if="record.selectionBoundaryStatus !== 'NO_COMPETITIVE_CUTOFF'">边界 {{ signedScore(record.selectionBoundaryDistance) }} · {{ boundaryStatusText(record.selectionBoundaryStatus) }}</small>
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
        <template v-else-if="column.dataIndex === 'factorScores'">
          <a-tooltip :title="fundamentalEvidenceText(record)"><span class="factor-text">趋{{ record.trendScore }} · 动{{ record.momentumScore }} · 量{{ record.volumeScore }} · 风{{ record.riskScore }} · 财{{ record.fundamentalAvailable ? record.fundamentalScore : '--' }}</span></a-tooltip>
        </template>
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
        <template v-else-if="column.dataIndex === 'tradabilityStatus'">
          <a-tooltip :title="(record.tradabilityReasons || []).join('；') || '等待可交易性证据'">
            <a-tag :color="tradabilityColor(record.tradabilityStatus)">{{ tradabilityText(record.tradabilityStatus) }}</a-tag>
          </a-tooltip>
        </template>
        <template v-else-if="column.dataIndex === 'buyAllowed'">
          <a-tooltip :title="candidateBuyGate(record).label === '待检查' ? candidateBuyGate(record).tip : (record.buyBlockReason || candidateBuyGate(record).tip)">
            <a-tag :color="candidateBuyGate(record).color">{{ candidateBuyGate(record).label }}</a-tag>
          </a-tooltip>
        </template>
        <template v-else-if="column.dataIndex === 'action'">
          <a-space size="small">
            <a-button type="link" size="small" @click="openCandidateEvidence(record)">证据</a-button>
            <a-button type="link" size="small" @click="emit('analyze', record)"><LineChartOutlined />详细分析</a-button>
            <a-button type="link" size="small" @click="emit('open-kline', record)">K线</a-button>
            <a-button type="link" size="small" @click="emit('add-watchlist', record)">加自选</a-button>
          </a-space>
        </template>
      </template>
      <template #emptyText><a-empty :description="emptyDescription" /></template>
    </a-table>
    <a-modal v-model:open="candidateEvidenceVisible" width="820px" title="推荐证据分层" :footer="null"
      :body-style="{ maxHeight: '72vh', overflowY: 'auto' }">
      <template v-if="selectedCandidate">
        <div class="evidence-modal-title">
          <div><strong>{{ selectedCandidate.securityName }}</strong><span>{{ selectedCandidate.symbol }} · {{ selectedCandidate.industryName || '行业待补充' }} · {{ selectedCandidate.quoteDate }}</span></div>
          <a-tag :color="actionStatusColor(selectedCandidate.recommendationActionStatus)">{{ selectedCandidate.recommendationActionLabel || actionStatusText(selectedCandidate.recommendationActionStatus) }}</a-tag>
        </div>
        <section class="layered-evidence">
          <div><b>市场</b><p>{{ selectedCandidate.marketLayerConclusion || '等待市场层证据生成' }}</p></div>
          <div><b>行业</b><p>{{ selectedCandidate.industryLayerConclusion || '等待行业排名和资金证据生成' }}</p></div>
          <div><b>个股</b><p>{{ selectedCandidate.securityLayerConclusion || selectedCandidate.recommendationSummary || '等待个股证据生成' }}</p></div>
        </section>
        <section class="champion-comparison">
          <header>
            <div><strong>正式冠军与挑战者同期对照</strong><span>挑战者只旁路观察，不覆盖正式规则</span></div>
            <a-tag :color="relationColor(selectedCandidate.championChallengerRelation)">{{ selectedCandidate.championChallengerRelationLabel || '挑战者不可用' }}</a-tag>
          </header>
          <p>{{ selectedCandidate.championChallengerComparison || selectedCandidate.challengerNote || '当前没有可用的挑战者预测。' }}</p>
          <div class="comparison-metrics">
            <span>{{ recommendationScoreLabel }} <b>{{ metricNumber(selectedCandidate.recommendationScore) }}</b></span>
            <span>正式状态 <b>{{ selectedCandidate.recommendationActionLabel || actionStatusText(selectedCandidate.recommendationActionStatus) }}</b></span>
            <span>挑战者20日超额 <b :class="priceClass(selectedCandidate.challengerPredictionPct)">{{ signedPct(selectedCandidate.challengerPredictionPct) }}</b></span>
            <span>挑战者置信 <b>{{ metricNumber(selectedCandidate.challengerConfidence) }}%</b></span>
          </div>
        </section>
        <section v-if="(pool.horizonEvidences || []).length" class="audit-section candidate-history-evidence">
          <header><strong>历史多周期证据</strong><span>{{ horizonEvidenceRange }}</span></header>
          <div class="audit-detail-grid">
            <span v-for="item in pool.horizonEvidences" :key="item.holdingDays">T+{{ item.holdingDays }}<b :class="priceClass(item.topKNetReturnPct)">{{ signedPct(item.topKNetReturnPct) }}</b><small>样本日{{ item.validDateCount || 0 }} · 截止{{ item.dataCutoffDate || '--' }}</small></span>
          </div>
          <p>{{ pool.horizonEvidences[0]?.disclaimer || '历史验证只说明过去样本表现，不代表未来收益或确定性价格预测。' }}</p>
        </section>
        <section class="evidence-followups">
          <strong>人工复核重点</strong>
          <p>{{ selectedCandidate.primaryPositiveSignal || '暂无明确正向信号' }}</p>
          <p>{{ selectedCandidate.primaryWatchPoint || '暂无额外观察项' }}</p>
          <ol v-if="(selectedCandidate.recommendationNextSteps || []).length">
            <li v-for="item in selectedCandidate.recommendationNextSteps" :key="item">{{ item }}</li>
          </ol>
        </section>
        <section class="audit-section">
          <header><strong>可交易性与有效期</strong><a-tag :color="tradabilityColor(selectedCandidate.tradabilityStatus)">{{ tradabilityText(selectedCandidate.tradabilityStatus) }}</a-tag></header>
          <div class="audit-detail-grid">
            <span>有效状态 <b>{{ validityText(selectedCandidate.recommendationValidityStatus) }}</b></span>
            <span>评分基准日 <b>{{ selectedCandidate.recommendationValidFrom || selectedCandidate.quoteDate || '--' }}</b></span>
            <span>有效至 <b>{{ selectedCandidate.recommendationValidThrough || '--' }}</b></span>
            <span>公司行为 <b>{{ corporateActionText(selectedCandidate.corporateActionRiskStatus) }}</b></span>
          </div>
          <p>{{ selectedCandidate.recommendationValidityRule || '出现新行情或风险状态变化后需重新计算。' }}</p>
          <ul v-if="(selectedCandidate.tradabilityReasons || []).length">
            <li v-for="item in selectedCandidate.tradabilityReasons" :key="item">{{ item }}</li>
          </ul>
        </section>
        <a-divider orientation="left">推荐计算审计</a-divider>
        <a-spin :spinning="candidateAuditLoading">
          <a-alert v-if="candidateAuditNote" :type="candidateAudit ? (candidateAudit.auditComplete ? 'success' : 'warning') : 'info'"
            show-icon :message="candidateAudit ? (candidateAudit.auditComplete ? '审计证据完整' : '审计证据存在缺口') : '尚无同日审计快照'"
            :description="candidateAuditNote">
            <template #action>
              <a-space>
                <a-button size="small" @click="loadCandidateAudit(selectedCandidate)">重新读取</a-button>
                <a-button v-if="candidateAudit" size="small" type="primary" @click="exportCandidateAudit"><DownloadOutlined />导出证据</a-button>
              </a-space>
            </template>
          </a-alert>
          <template v-if="candidateAudit">
            <div class="audit-meta-grid">
              <span>快照 <b>#{{ candidateAudit.snapshotId }}</b></span>
              <span>评分日 <b>{{ candidateAudit.scoreDate || '--' }}</b></span>
              <span>数据截止 <b>{{ candidateAudit.dataCutoffDate || '--' }}</b></span>
              <span>有效期 <b>{{ candidateAudit.recommendationValidThrough || '--' }}</b></span>
              <span>当前效力 <b>{{ validityText(candidateAudit.recommendationValidityStatus) }}</b></span>
              <span>最新完整日 <b>{{ candidateAudit.latestCompletedTradingDate || '--' }}</b></span>
              <span>策略版本 <b>{{ candidateAudit.strategyVersionName || candidateAudit.strategyVersionId || '--' }}</b></span>
              <span>复权方式 <b>{{ candidateAudit.adjustType || '--' }}</b></span>
            </div>
            <a-alert v-if="candidateAudit.recommendationValidityReason" class="audit-validity-alert"
              :type="candidateAudit.recommendationValidityStatus === 'EXPIRED_NEW_CLOSE' ? 'warning' : candidateAudit.recommendationValidityStatus === 'VALID' ? 'success' : 'info'"
              show-icon :message="candidateAudit.recommendationValidityReason" />
            <section class="audit-section">
              <header><strong>六因子贡献</strong><span>实际得分 / 实际满分 · 有效权重</span></header>
              <div class="audit-factor-grid">
                <div v-for="item in candidateAudit.factorContributions || []" :key="item.factorCode">
                  <header><b>{{ item.factorName }}</b><a-tag :color="item.evidenceAvailable ? 'blue' : 'default'">{{ item.evidenceAvailable ? '有证据' : '不可用' }}</a-tag></header>
                  <strong>{{ item.score ?? 0 }} / {{ item.actualMaxScore ?? 0 }}</strong>
                  <small>权重 {{ formatPct(item.effectiveWeightPct) }} · 市场分位 {{ formatPercentile(item.standardizedValue) }}</small>
                  <p>{{ item.description || '暂无说明' }}</p>
                </div>
              </div>
            </section>
            <section class="audit-section" v-if="candidateAudit.rankingAudit">
              <header><strong>排名与行业分散审计</strong><a-tag :color="auditFlagColor(candidateAudit.rankingAudit.evidenceAvailable)">{{ auditFlagText(candidateAudit.rankingAudit.evidenceAvailable) }}</a-tag></header>
              <div class="audit-detail-grid">
                <span>全市场排名 <b>{{ auditRank(candidateAudit.rankingAudit.marketRank, candidateAudit.rankingAudit.qualifiedCandidateCount) }}</b></span>
                <span>行业排名 <b>{{ auditRank(candidateAudit.rankingAudit.industryRank, candidateAudit.rankingAudit.industryCandidateCount) }}</b></span>
                <span>行业中性分位 <b>{{ formatPercentile(candidateAudit.rankingAudit.industryNeutralPercentile) }}</b></span>
                <span>行业分散后入选 <b>{{ yesNo(candidateAudit.rankingAudit.selectedAfterDiversification) }}</b></span>
                <span>展示排名 <b>{{ candidateAudit.rankingAudit.diversifiedDisplayRank || '--' }}</b></span>
                <span>行业软上限 <b>{{ candidateAudit.rankingAudit.industryDiversifyCap || '未限制' }}</b></span>
                <span>连续观察 <b>{{ candidateAudit.rankingAudit.observationDays || '--' }}/{{ candidateAudit.rankingAudit.minimumStableObservationDays || 3 }}日</b></span>
                <span>连续性口径 <b>{{ candidateAudit.rankingAudit.continuityEvidenceStatus === 'CALENDAR_VERIFIED' ? '交易日历校验' : '历史降级估算' }}</b></span>
                <span>入选边界分 <b>{{ metricNumber(candidateAudit.rankingAudit.selectionBoundaryScore) }}</b></span>
                <span>距边界 <b>{{ signedScore(candidateAudit.rankingAudit.selectionBoundaryDistance) }}</b></span>
                <span>边界状态 <b>{{ boundaryStatusText(candidateAudit.rankingAudit.selectionBoundaryStatus) }}</b></span>
              </div>
              <p>{{ candidateAudit.rankingAudit.rankingNote || candidateAudit.rankingAudit.diversificationNote || '暂无补充说明' }}</p>
            </section>
            <section class="audit-section" v-if="candidateAudit.admissionAudit">
              <header><strong>候选准入审计</strong><a-tag :color="auditFlagColor(candidateAudit.admissionAudit.newBuyEligible)">{{ candidateAudit.admissionAudit.newBuyEligible ? '准入通过' : '仅观察/未通过' }}</a-tag></header>
              <div class="audit-check-list">
                <a-tag :color="auditFlagColor(candidateAudit.admissionAudit.listingAgePassed)">上市时长 {{ auditFlagText(candidateAudit.admissionAudit.listingAgePassed) }}</a-tag>
                <a-tag :color="auditFlagColor(candidateAudit.admissionAudit.stDelistingNamePassed)">ST/退市过滤 {{ auditFlagText(candidateAudit.admissionAudit.stDelistingNamePassed) }}</a-tag>
                <a-tag :color="auditFlagColor(candidateAudit.admissionAudit.latestQuotePassed)">行情新鲜度 {{ auditFlagText(candidateAudit.admissionAudit.latestQuotePassed) }}</a-tag>
                <a-tag :color="auditFlagColor(candidateAudit.admissionAudit.historyLengthPassed)">历史长度 {{ auditFlagText(candidateAudit.admissionAudit.historyLengthPassed) }}</a-tag>
                <a-tag :color="auditFlagColor(candidateAudit.admissionAudit.liquidityPassed)">流动性 {{ auditFlagText(candidateAudit.admissionAudit.liquidityPassed) }}</a-tag>
                <a-tag :color="auditFlagColor(candidateAudit.admissionAudit.dataQualityPassed)">数据质量 {{ auditFlagText(candidateAudit.admissionAudit.dataQualityPassed) }}</a-tag>
              </div>
              <p>{{ candidateAudit.admissionAudit.admissionNote || '暂无补充说明' }}</p>
              <small v-if="(candidateAudit.admissionAudit.bypassReasons || []).length">持仓绕过：{{ candidateAudit.admissionAudit.bypassReasons.join('；') }}</small>
            </section>
            <section class="audit-section" v-if="candidateAudit.dispositionAudit">
              <header><strong>推荐处置链</strong><a-tag :color="auditFlagColor(candidateAudit.dispositionAudit.evidenceAvailable)">{{ auditFlagText(candidateAudit.dispositionAudit.evidenceAvailable) }}</a-tag></header>
              <div class="disposition-flow">
                <span>模型原始动作<b>{{ candidateAudit.dispositionAudit.modelAction || '--' }}</b></span>
                <i>→</i>
                <span>风险门禁<b>{{ candidateAudit.dispositionAudit.riskGateStatus || '--' }}</b></span>
                <i>→</i>
                <span>最终动作<b>{{ candidateAudit.dispositionAudit.finalAction || '--' }}</b></span>
              </div>
              <div class="audit-reasons">
                <span v-for="item in auditDispositionReasons(candidateAudit.dispositionAudit)" :key="item">{{ item }}</span>
                <span v-if="!auditDispositionReasons(candidateAudit.dispositionAudit).length">未记录额外阻断或降级原因</span>
              </div>
              <p>{{ candidateAudit.dispositionAudit.validityRule || '推荐只在记录的有效期内成立。' }}</p>
            </section>
            <section class="audit-section" v-if="candidateAudit.scoringConsistencyAudit">
              <header><strong>正式候选与个股评分一致性</strong><a-tag :color="candidateAudit.scoringConsistencyAudit.consistent ? 'green' : 'red'">{{ candidateAudit.scoringConsistencyAudit.consistent ? '口径一致' : '存在差异' }}</a-tag></header>
              <div class="audit-check-list">
                <a-tag :color="auditFlagColor(candidateAudit.scoringConsistencyAudit.scoreDateMatched)">评分日</a-tag>
                <a-tag :color="auditFlagColor(candidateAudit.scoringConsistencyAudit.strategyVersionMatched)">策略版本</a-tag>
                <a-tag :color="auditFlagColor(candidateAudit.scoringConsistencyAudit.factorConfigMatched)">配置指纹</a-tag>
                <a-tag :color="auditFlagColor(candidateAudit.scoringConsistencyAudit.totalScoreMatched)">总分</a-tag>
                <a-tag :color="auditFlagColor(candidateAudit.scoringConsistencyAudit.factorScoresMatched)">六因子</a-tag>
              </div>
              <p v-if="(candidateAudit.scoringConsistencyAudit.mismatchReasons || []).length">{{ candidateAudit.scoringConsistencyAudit.mismatchReasons.join('；') }}</p>
            </section>
            <a-alert v-if="(candidateAudit.auditWarnings || []).length" type="warning" show-icon message="审计警告"
              :description="candidateAudit.auditWarnings.join('；')" />
          </template>
        </a-spin>
      </template>
    </a-modal>
    <a-modal v-model:open="reviewAttributionVisible" width="620px" title="推荐结果复盘归因"
      :confirm-loading="reviewAttributionSaving" ok-text="保存复盘" cancel-text="取消" @ok="saveReviewAttribution">
      <div v-if="reviewAttributionItem" class="review-attribution-modal">
        <div class="review-attribution-target">
          <div><strong>{{ reviewAttributionItem.securityName }}</strong><span>{{ reviewAttributionItem.symbol }} · {{ reviewAttributionItem.industryName || '行业待补充' }}</span></div>
          <a-tag :color="reviewStatusColor(reviewStatus(reviewAttributionItem))">{{ reviewStatusText(reviewStatus(reviewAttributionItem)) }}</a-tag>
        </div>
        <a-alert type="info" show-icon message="归因绑定正式快照，但只用于研究复盘"
          :description="`本次将绑定评分日 ${reviewAttributionQuoteDate || '--'}、策略版本 ${reviewAttributionStrategyVersionId || '--'} 的正式候选快照；不会修改正式推荐分、候选排序、因子权重或风险门禁。`" />
        <section>
          <label>复盘结论</label>
          <a-radio-group v-model:value="reviewAttributionForm.reviewOutcome" button-style="solid">
            <a-radio-button v-for="item in reviewOutcomeOptions" :key="item.value" :value="item.value">{{ item.label }}</a-radio-button>
          </a-radio-group>
        </section>
        <section v-if="reviewAttributionNeedsReason">
          <label>主要原因（可多选）</label>
          <a-checkbox-group v-model:value="reviewAttributionForm.errorReasonCodes" class="review-reason-grid">
            <a-checkbox v-for="item in reviewReasonOptions" :key="item.value" :value="item.value">{{ item.label }}</a-checkbox>
          </a-checkbox-group>
          <small>错误推荐或漏选至少选择一项，便于后续统计数据、趋势、量价、行业、事件和门禁问题。</small>
        </section>
        <section>
          <label>复盘备注</label>
          <a-textarea v-model:value="reviewAttributionForm.reviewNote" :maxlength="500" :rows="4"
            show-count placeholder="记录判断依据、当时遗漏的信息或后续改进方向" />
        </section>
      </div>
    </a-modal>
    <a-modal v-model:open="forwardVisible" width="1000px" title="正式候选前向验证" :footer="null">
      <a-spin :spinning="forwardLoading">
        <a-alert v-if="forwardError" class="diagnostic-alert" type="error" show-icon :message="forwardError">
          <template #action><a-button size="small" @click="loadForwardValidation">重新加载</a-button></template>
        </a-alert>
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
        <section v-if="forwardSummary.manualReviewOutcome" class="manual-review-outcome">
          <header>
            <div>
              <strong>人工复核效果对照</strong>
              <span>{{ forwardSummary.manualReviewOutcome.note || '按人工复核状态统计成熟前向表现' }}</span>
            </div>
            <div class="manual-review-outcome-tags">
              <a-tag :color="forwardSummary.manualReviewOutcome.storageAvailable === false ? 'orange' : manualReviewOutcomeColor(forwardSummary.manualReviewOutcome.outcomeStatus)">
                {{ forwardSummary.manualReviewOutcome.storageAvailable === false ? '台账不可用' : (forwardSummary.manualReviewOutcome.outcomeStatusLabel || '样本不足') }}
              </a-tag>
              <a-tag>已匹配{{ forwardSummary.manualReviewOutcome.reviewedCount || 0 }}条</a-tag>
              <a-tag v-if="forwardSummary.manualReviewOutcome.evaluationHorizonDays">T+{{ forwardSummary.manualReviewOutcome.evaluationHorizonDays }}</a-tag>
              <a-tag v-if="forwardSummary.manualReviewOutcome.reviewedVsSkippedExcessDiffPct != null" :color="priceClass(forwardSummary.manualReviewOutcome.reviewedVsSkippedExcessDiffPct) === 'price-up' ? 'red' : 'green'">
                较暂不考虑 {{ signedPct(forwardSummary.manualReviewOutcome.reviewedVsSkippedExcessDiffPct) }}
              </a-tag>
            </div>
          </header>
          <div v-if="(forwardSummary.manualReviewOutcome.statuses || []).length" class="manual-review-grid">
            <article v-for="item in forwardSummary.manualReviewOutcome.statuses" :key="item.reviewStatus">
              <header>
                <strong>{{ item.reviewStatusLabel || reviewStatusText(item.reviewStatus) }}</strong>
                <span>{{ item.reviewedCount || 0 }}条复核</span>
              </header>
              <div>
                <span>5日 <b :class="priceClass(item.forward5AverageExcessPct)">{{ signedPct(item.forward5AverageExcessPct) }}</b><small>命中{{ formatPct(item.forward5HitRatePct) }} · 样本{{ item.forward5SampleCount || 0 }}</small></span>
                <span>10日 <b :class="priceClass(item.forward10AverageExcessPct)">{{ signedPct(item.forward10AverageExcessPct) }}</b><small>命中{{ formatPct(item.forward10HitRatePct) }} · 样本{{ item.forward10SampleCount || 0 }}</small></span>
                <span>20日 <b :class="priceClass(item.forward20AverageExcessPct)">{{ signedPct(item.forward20AverageExcessPct) }}</b><small>命中{{ formatPct(item.forward20HitRatePct) }} · 样本{{ item.forward20SampleCount || 0 }}</small></span>
              </div>
            </article>
          </div>
          <div v-if="(forwardSummary.manualReviewOutcome.exceptions || []).length" class="manual-review-exceptions">
            <header class="manual-review-exception-title">
              <strong>复盘样本</strong>
              <a-button size="small" type="link" @click="exportManualReviewExceptions"><DownloadOutlined />导出复盘样本</a-button>
            </header>
            <div>
              <article v-for="item in forwardSummary.manualReviewOutcome.exceptions" :key="item.quoteDate + '-' + item.securityId + '-' + item.exceptionType">
                <header>
                  <div><b>{{ item.securityName }}</b><small>{{ item.symbol || `ID ${item.securityId}` }} · {{ item.industryName || '行业待补充' }}</small></div>
                  <a-tag :color="item.exceptionType === 'MISSED_STRONG' ? 'red' : 'orange'">{{ item.exceptionType === 'MISSED_STRONG' ? '漏选强势' : '复核弱势' }}</a-tag>
                </header>
                <p>{{ item.reviewStatusLabel || reviewStatusText(item.reviewStatus) }} · T+{{ item.horizonDays }}超额 <span :class="priceClass(item.excessPct)">{{ signedPct(item.excessPct) }}</span> · 入选第{{ item.rankNo || '--' }}</p>
                <small>{{ item.note }}</small>
                <footer>
                  <a-button size="small" type="link" @click="emit('analyze', reviewExceptionRecord(item))">详细分析</a-button>
                  <a-button size="small" type="link" @click="emit('open-kline', reviewExceptionRecord(item))">K线</a-button>
                  <a-button size="small" type="link" @click="emit('add-watchlist', reviewExceptionRecord(item))">加自选</a-button>
                  <a-button size="small" type="link" @click="openReviewAttribution(reviewExceptionRecord(item))">复盘归因</a-button>
                </footer>
              </article>
            </div>
          </div>
          <a-empty v-if="!(forwardSummary.manualReviewOutcome.statuses || []).length" class="review-outcome-empty" description="暂无可匹配的人工复核前向样本" />
        </section>
        <section v-if="forwardSummary.attribution" class="attribution-panel">
          <header>
            <div>
              <strong>推荐结果自动归因</strong>
              <span>{{ forwardSummary.attribution.note || '按周或按月复盘有效推荐、弱势推荐和人工漏选' }}</span>
            </div>
            <a-segmented v-model:value="attributionPeriod" size="small" :options="attributionPeriodOptions" />
          </header>
          <a-table size="small" row-key="periodKey" :columns="attributionColumns" :data-source="attributionRows"
            :pagination="{ pageSize: 6, showSizeChanger: false }" :scroll="{ x: 980 }">
            <template #bodyCell="{ column, record }">
              <template v-if="column.dataIndex === 'periodLabel'">
                <strong>{{ record.periodLabel }}</strong>
                <small class="period-date">{{ record.startDate }} 至 {{ record.endDate }}</small>
              </template>
              <template v-else-if="column.dataIndex === 'evaluationHorizonDays'">
                <a-tag v-if="record.evaluationHorizonDays" color="blue">T+{{ record.evaluationHorizonDays }}</a-tag>
                <span v-else>待成熟</span>
              </template>
              <template v-else-if="column.dataIndex === 'maturedCount'">
                <span>{{ record.maturedCount || 0 }}/{{ record.selectedCount || 0 }}</span>
                <small class="period-date">{{ formatPct(record.maturityPct) }}</small>
              </template>
              <template v-else-if="column.dataIndex === 'averageExcessPct'">
                <span :class="priceClass(record.averageExcessPct)">{{ signedPct(record.averageExcessPct) }}</span>
                <small class="period-date">命中 {{ formatPct(record.hitRatePct) }}</small>
              </template>
              <template v-else-if="column.dataIndex === 'resultCounts'">
                <div class="attribution-counts">
                  <a-tag color="green">有效 {{ record.effectiveCount || 0 }}</a-tag>
                  <a-tag color="orange">弱势 {{ record.weakSelectedCount || 0 }}</a-tag>
                  <a-tag :color="record.missedStrongCount ? 'red' : 'default'">人工漏选 {{ record.missedStrongCount || 0 }}</a-tag>
                  <a-tag color="blue">正式归因 {{ record.formalReviewCount || 0 }}</a-tag>
                  <a-tag v-if="record.excludedUnboundReviewCount" color="default">排除旧记录 {{ record.excludedUnboundReviewCount }}</a-tag>
                </div>
              </template>
              <template v-else-if="column.dataIndex === 'drivers'">
                <div class="attribution-drivers">
                  <span v-if="(record.effectiveIndustries || []).length">有效：{{ attributionNames(record.effectiveIndustries) }}</span>
                  <span v-if="(record.weakIndustries || []).length">弱势：{{ attributionNames(record.weakIndustries) }}</span>
                  <span v-if="(record.weakReasons || []).length">原因：{{ attributionNames(record.weakReasons) }}</span>
                  <span v-if="!(record.effectiveIndustries || []).length && !(record.weakIndustries || []).length">等待成熟样本</span>
                </div>
              </template>
            </template>
            <template #expandedRowRender="{ record }">
              <div v-if="(record.reviewDimensions || []).length" class="review-dimension-grid">
                <article v-for="item in record.reviewDimensions"
                  :key="`${item.dimensionType}-${item.dimensionValue}`">
                  <header>
                    <a-tag>{{ attributionDimensionText(item.dimensionType) }}</a-tag>
                    <strong>{{ item.dimensionLabel }}</strong>
                  </header>
                  <div>
                    <span>归因 <b>{{ item.reviewCount || 0 }}</b></span>
                    <span>成熟 <b>{{ item.maturedCount || 0 }}</b></span>
                    <span>命中 <b>{{ formatPct(item.hitRatePct) }}</b></span>
                    <span>平均超额 <b :class="priceClass(item.averageExcessPct)">{{ signedPct(item.averageExcessPct) }}</b></span>
                  </div>
                  <footer>
                    <span>正确 {{ item.correctCount || 0 }}</span>
                    <span>错误 {{ item.incorrectCount || 0 }}</span>
                    <span>漏选 {{ item.missedCount || 0 }}</span>
                    <span>待判断 {{ item.undeterminedCount || 0 }}</span>
                  </footer>
                </article>
              </div>
              <a-empty v-else :image="null" description="本周期暂无已绑定正式快照的人工归因" />
            </template>
          </a-table>
        </section>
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
  import { computed, onActivated, onDeactivated, onMounted, onUnmounted, reactive, ref } from 'vue';
  import { BarChartOutlined, DownloadOutlined, LineChartOutlined, ReloadOutlined, ScanOutlined } from '@ant-design/icons-vue';
  import { quantCandidateApi } from '/@/api/business/quant/quant-candidate-api';
  import { quantDecisionApi } from '/@/api/business/quant/quant-decision-api';
  import { smartSentry } from '/@/lib/smart-sentry';
  import { message } from 'ant-design-vue';
  import {
    actionStatusColor, actionStatusText, buyBlockNextStep, crossSectionStatusColor, crossSectionStatusText,
    driftStatusColor, driftStatusText, formalCandidateAllowed, formalCandidateSnapshotAllowed, buyGateDisplay, runPreservingRequest, validateReviewAttribution,
  } from '/@/views/business/quant/shared/quant-status';

  const emit = defineEmits(['analyze', 'open-kline', 'add-watchlist']);
  const loading = ref(false);
  const requestError = ref('');
  const minAverageAmountWan = ref(0);
  const actionFilter = ref('ALL');
  const recommendationReadiness = reactive({
    status: 'BLOCKED', statusLabel: '正在检查推荐状态', displayMode: 'RESEARCH_OBSERVATION',
    formalRecommendationAllowed: false, dataDate: '', strategyVersionId: undefined,
    strategyVersionName: '', strategyValidationStatus: '', blockingReasons: [], nextActions: [],
  });
  let readinessRequestVersion = 0;
  let readinessRefreshTimer;
  let lastReadinessCheckAt = 0;
  const reviewMarks = reactive({});
  const reviewDetails = reactive({});
  const reviewStorageAvailable = ref(undefined);
  const reviewStorageNote = ref('复核状态将保存到后端台账；未升级数据库时自动本地暂存');
  const reviewAttributionVisible = ref(false);
  const reviewAttributionSaving = ref(false);
  const reviewAttributionItem = ref(null);
  const reviewAttributionForm = reactive({ reviewOutcome: 'UNDETERMINED', errorReasonCodes: [], reviewNote: '' });
  const reviewOutcomeOptions = [
    { value: 'CORRECT', label: '正确推荐' },
    { value: 'INCORRECT', label: '错误推荐' },
    { value: 'MISSED', label: '漏选' },
    { value: 'UNDETERMINED', label: '不可判断' },
  ];
  const reviewReasonOptions = [
    { value: 'DATA_QUALITY', label: '数据问题' },
    { value: 'TREND_MISJUDGMENT', label: '趋势误判' },
    { value: 'PRICE_VOLUME_MISJUDGMENT', label: '量价误判' },
    { value: 'INDUSTRY_CONCENTRATION', label: '行业集中' },
    { value: 'EVENT_SHOCK', label: '事件冲击' },
    { value: 'GATE_INSUFFICIENT', label: '门禁不足' },
  ];
  const reviewAttributionNeedsReason = computed(() => ['INCORRECT', 'MISSED'].includes(reviewAttributionForm.reviewOutcome));
  const reviewAttributionQuoteDate = computed(() => reviewAttributionItem.value?.formalQuoteDate
    || reviewAttributionItem.value?.quoteDate || pool.quoteDate);
  const reviewAttributionStrategyVersionId = computed(() => reviewAttributionItem.value?.formalStrategyVersionId
    || (reviewAttributionItem.value?.formalSnapshotCandidate ? forwardSummary.value.strategyVersionId : pool.strategyVersionId));
  const form = reactive({ mode: 'CLOSE', securityType: 'STOCK', minScore: 50, limit: 20 });
  const pool = reactive({ mode: 'CLOSE', quoteDate: '', strategyVersionId: null, realtimeQuoteTime: '', generatedTime: '', totalUniverseCount: 0, localDataSecurityCount: 0, coveragePct: 0, fullMarketComparable: false, scannedCount: 0, qualifiedCount: 0, closeQualifiedCount: 0, realtimeRequestedCount: 0, realtimeAvailableCount: 0, realtimeDelayedCount: 0, intradayAvailable: false, insufficientHistoryCount: 0, staleQuoteCount: 0, excludedNameCount: 0, lowLiquidityCount: 0, insufficientMetricCount: 0, belowScoreCount: 0, highestScore: undefined, fundFlowAvailable: false, scanScope: '', dataNote: '', diagnostics: [], rankingHistoryAvailable: false, snapshotStorageType: 'NONE', snapshotStored: false, snapshotStorageAvailable: false, multiHorizonEvidenceStatus: 'MISSING', multiHorizonEvidenceMethodVersion: '', multiHorizonEvidenceNote: '', buyAllowed: null, buyBlockReason: '', researchReadyCount: undefined, watchWaitCount: undefined, evidenceBlockedCount: undefined, riskBlockedCount: undefined, dataBlockedCount: undefined, actionableCount: undefined, recommendationActionNote: '', topWatchPoints: [], candidates: [] });
  const forwardVisible = ref(false);
  const candidateEvidenceVisible = ref(false);
  const selectedCandidate = ref(null);
  const candidateAuditLoading = ref(false);
  const candidateAudit = ref(null);
  const candidateAuditNote = ref('');
  const forwardLoading = ref(false);
  const forwardFillLoading = ref(false);
  const forwardError = ref('');
  const forwardSummary = ref({ horizons: [], dailyTrends: [], topIndustries: [], invalidationReasons: [], challenger: {} });
  const attributionPeriod = ref('WEEK');
  const attributionPeriodOptions = [{ label: '周度', value: 'WEEK' }, { label: '月度', value: 'MONTH' }];
  let scanRequestVersion = 0;
  let forwardRequestVersion = 0;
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
  const attributionRows = computed(() => attributionPeriod.value === 'MONTH'
    ? (forwardSummary.value.attribution?.monthly || [])
    : (forwardSummary.value.attribution?.weekly || []));
  const attributionColumns = [
    { title: '周期', dataIndex: 'periodLabel', width: 160, fixed: 'left' },
    { title: '口径', dataIndex: 'evaluationHorizonDays', width: 85, align: 'center' },
    { title: '成熟', dataIndex: 'maturedCount', width: 90, align: 'right' },
    { title: '平均超额', dataIndex: 'averageExcessPct', width: 105, align: 'right' },
    { title: '结果分类', dataIndex: 'resultCounts', width: 235 },
    { title: '主要归因', dataIndex: 'drivers', width: 300 },
    { title: '结论', dataIndex: 'conclusion', width: 120 },
  ];
  const modeOptions = [{ label: '收盘筛选', value: 'CLOSE' }, { label: '盘中判断', value: 'INTRADAY' }];
  const typeOptions = [{ label: 'A股', value: 'STOCK' }, { label: 'ETF', value: 'ETF' }, { label: '全部', value: 'ALL' }];
  const columns = [
    { title: '#', dataIndex: 'rank', width: 52, fixed: 'left' }, { title: '标的', dataIndex: 'security', width: 190, fixed: 'left' },
    { title: '候选结论', dataIndex: 'candidateLevel', width: 125 }, { title: '行动分层', dataIndex: 'recommendationActionStatus', width: 165 },
    { title: '推荐解释', dataIndex: 'recommendationSummary', width: 235 },
    { title: '稳定推荐分', dataIndex: 'recommendationScore', width: 125, align: 'center' },
    { title: '稳定性', dataIndex: 'stability', width: 145 }, { title: '周期分', dataIndex: 'horizonScores', width: 145 },
    { title: '挑战者观察', dataIndex: 'challenger', width: 180, help: '离线Ridge模型预测的未来20日行业相对收益，仅旁路观察，不参与正式推荐分和排名。' },
    { title: '横截面分位', dataIndex: 'crossSectionPercentiles', width: 145 }, { title: '排序口径', dataIndex: 'crossSectionStatus', width: 120 },
    { title: '价格', dataIndex: 'closePrice', width: 95, align: 'right' }, { title: '当日', dataIndex: 'changePct', width: 85, align: 'right' },
    { title: '近20日', dataIndex: 'return20Pct', width: 90, align: 'right' }, { title: '核心因子', dataIndex: 'factorScores', width: 180 },
    { title: '参考买入区间', dataIndex: 'entryRange', width: 150, align: 'right' }, { title: '止损', dataIndex: 'stopLoss', width: 90, align: 'right' },
    { title: '目标', dataIndex: 'targetPrice', width: 90, align: 'right' }, { title: '20日日均额', dataIndex: 'averageAmount20', width: 115, align: 'right' },
    { title: '资金板块共振', dataIndex: 'capitalFlowStatus', width: 140 }, { title: '波动风险', dataIndex: 'riskLevel', width: 90 },
    { title: '可交易性', dataIndex: 'tradabilityStatus', width: 110 },
    { title: '买入状态', dataIndex: 'buyAllowed', width: 110 }, { title: '操作', dataIndex: 'action', width: 260, fixed: 'right' },
  ];
  const diagnosticMessage = computed(() => (pool.diagnostics || []).join('；'));
  const challengerPoolText = computed(() => {
    if (pool.challengerModelAvailable) return '观察中 · ' + (pool.challengerPredictedCount || 0) + '只';
    if (pool.challengerModelStorageAvailable === false) return '数据库未升级';
    return '未导入';
  });
  const highestRecommendationScore = computed(() => metricNumber(pool.candidates?.[0]?.recommendationScore));
  const recommendationFormalAllowed = computed(() => formalCandidateAllowed(recommendationReadiness));
  const poolFormalAllowed = computed(() => formalCandidateSnapshotAllowed(recommendationReadiness, pool));
  const poolBuyGate = computed(() => buyGateDisplay(pool.buyAllowed, { hasResult: Boolean(pool.generatedTime), loading: loading.value, failed: Boolean(requestError.value), formalAllowed: poolFormalAllowed.value }));
  function candidateBuyGate(item) { return buyGateDisplay(item?.buyAllowed, { hasResult: Boolean(pool.generatedTime), loading: loading.value, failed: Boolean(requestError.value), formalAllowed: poolFormalAllowed.value, parentAllowed: pool.buyAllowed }); }
  const recommendationScoreLabel = computed(() => poolFormalAllowed.value ? '正式推荐分' : '研究观察分');
  const recommendationReadinessColor = computed(() => ({
    FORMAL_READY: 'green', PAPER_ONLY: 'blue', WAITING_DATA: 'orange',
    WAITING_VALIDATION: 'orange', RESEARCH_ONLY: 'purple', BLOCKED: 'red',
  })[recommendationReadiness.status] || 'default');
  const topReadinessReasons = computed(() => (recommendationReadiness.blockingReasons || []).slice(0, 3));
  const readinessNextStep = computed(() => ({
    WAITING_DATA: '先检查正式日K覆盖与数据质量，再重新扫描。',
    WAITING_VALIDATION: '查看同版本因子验证及前向证据，不满足时继续观察。',
    PAPER_ONLY: '核对模拟登记与人工审核状态。',
    RESEARCH_ONLY: '当前配置仅供研究观察，查看正式策略版本状态。',
    BLOCKED: '展开下方审计并核对具体阻断项；门禁未通过前不生成正式候选。',
  })[recommendationReadiness.status] || '等待后端返回可核验的正式推荐状态。');
  const actionableCandidateCount = computed(() => actionCount('RESEARCH_READY') + actionCount('WATCH_WAIT'));
  const blockedCandidateCount = computed(() => (pool.evidenceBlockedCount ?? actionCount('EVIDENCE_BLOCKED'))
    + (pool.riskBlockedCount ?? actionCount('RISK_BLOCKED')) + (pool.dataBlockedCount ?? actionCount('DATA_BLOCKED')));
  const filteredCandidates = computed(() => {
    const list = pool.candidates || [];
    if (actionFilter.value === 'ALL') return list;
    if (actionFilter.value === 'ACTIONABLE') {
      return list.filter((item) => ['RESEARCH_READY', 'WATCH_WAIT'].includes(item.recommendationActionStatus));
    }
    if (actionFilter.value === 'BLOCKED') {
      return list.filter((item) => ['RISK_BLOCKED', 'EVIDENCE_BLOCKED', 'DATA_BLOCKED'].includes(item.recommendationActionStatus));
    }
    return list.filter((item) => item.recommendationActionStatus === actionFilter.value);
  });
  const reviewQueue = computed(() => (pool.candidates || [])
    .filter((item) => ['RESEARCH_READY', 'WATCH_WAIT'].includes(item.recommendationActionStatus)
      || Number(item.manualReviewReadinessScore || 0) >= 50)
    .slice()
    .sort((left, right) => Number(right.manualReviewReadinessScore || 0) - Number(left.manualReviewReadinessScore || 0)
      || Number(left.rank || 9999) - Number(right.rank || 9999))
    .slice(0, 8));
  const reviewProgress = computed(() => {
    const result = { pending: 0, reviewed: 0, watch: 0, skip: 0 };
    reviewQueue.value.forEach((item) => {
      const status = reviewStatus(item);
      if (status === 'REVIEWED') result.reviewed += 1;
      else if (status === 'WATCH') result.watch += 1;
      else if (status === 'SKIP') result.skip += 1;
      else result.pending += 1;
    });
    return result;
  });
  const actionFilterOptions = computed(() => {
    const list = pool.candidates || [];
    return [
      { label: `全部${list.length ? ` ${list.length}` : ''}`, value: 'ALL' },
      { label: `可跟进${actionableCandidateCount.value ? ` ${actionableCandidateCount.value}` : ''}`, value: 'ACTIONABLE' },
      { label: `重点${actionCount('RESEARCH_READY') ? ` ${actionCount('RESEARCH_READY')}` : ''}`, value: 'RESEARCH_READY' },
      { label: `观察${actionCount('WATCH_WAIT') ? ` ${actionCount('WATCH_WAIT')}` : ''}`, value: 'WATCH_WAIT' },
      { label: `阻断${blockedCandidateCount.value ? ` ${blockedCandidateCount.value}` : ''}`, value: 'BLOCKED' },
    ];
  });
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
  const horizonEvidenceRange = computed(() => {
    const rows = pool.horizonEvidences || [];
    const starts = rows.map((item) => item.evidenceStartDate).filter(Boolean).sort();
    const ends = rows.map((item) => item.evidenceEndDate || item.dataCutoffDate).filter(Boolean).sort();
    return starts.length && ends.length ? `${starts[0]} 至 ${ends[ends.length - 1]}` : '日期待补充';
  });
  const industryDistributionMessage = computed(() => {
    if (!industryStats.value.length) return '';
    const top = industryStats.value.slice(0, 5).map((item) => `${industryNameOf(item)}${industryCount(item)}只`).join('、');
    const capText = pool.industryDiversified ? `；同一行业优先上限${pool.industryDiversifyCap || '--'}只` : '';
    return `已按后端${poolFormalAllowed.value ? '正式推荐分' : '研究观察分'}排序；行业分布：${top}${capText}`;
  });
  const emptyState = computed(() => {
    if (requestError.value || loading.value || filteredCandidates.value.length) return null;
    if (!pool.generatedTime) return { type: 'info', title: '尚未扫描候选', description: '使用当前条件扫描已完成的本地日K，再查看候选与阻断原因。', action: 'SCAN' };
    if (pool.candidates.length && actionFilter.value !== 'ALL') return { type: 'info', title: '当前分层筛选无结果', description: '本次扫描有候选，但所选行动分层为空；可先查看全部候选。', action: 'RESET_FILTER' };
    if (Number(pool.coveragePct || 0) < 90 || Number(pool.localDataSecurityCount || 0) === 0) return { type: 'warning', title: '行情数据覆盖不足', description: `本次覆盖${formatPct(pool.coveragePct)}；请先检查正式日K与数据质量，再重新扫描。`, action: null };
    if (Number(pool.qualifiedCount || 0) === 0 && (Number(form.minScore || 0) > 50 || Number(minAverageAmountWan.value || 0) > 0)) return { type: 'info', title: '筛选条件可能过严', description: '没有标的同时达到当前评分与成交额条件；可先用最低评分50、成交额0排查。', action: 'RELAX' };
    if (Number(pool.evidenceBlockedCount || 0) > 0 || recommendationReadiness.status === 'WAITING_VALIDATION') return { type: 'warning', title: '验证证据尚未通过', description: topReadinessReasons.value.join('；') || '查看因子配置和前向验证状态；现有结果仅作研究观察。', action: null };
    if (Number(pool.riskBlockedCount || 0) > 0 || Number(pool.dataBlockedCount || 0) > 0) return { type: 'warning', title: '候选被风险或数据门禁阻断', description: '请展开完整扫描审计核对风险与数据阻断数量。', action: null };
    return { type: 'info', title: '本次确无符合条件的候选', description: '扫描已完成，当前条件下没有可展示标的；可查看完整审计和稍后更新的正式日K。', action: null };
  });
  const emptyDescription = computed(() => emptyState.value?.title || '当前没有候选');
  function resetFiltersAndScan() {
    form.minScore = 50;
    minAverageAmountWan.value = 0;
    actionFilter.value = 'ALL';
    scan();
  }

  async function scan() {
    if (loading.value) return;
    const currentRequestVersion = ++scanRequestVersion;
    loading.value = true;
    requestError.value = '';
    const result = await runPreservingRequest(
      () => quantCandidateApi.scan({ ...form, minAverageAmount: Number(minAverageAmountWan.value || 0) * 10000 }),
      pool,
      '候选扫描失败，已保留上一次结果，请稍后重试。',
    );
    try {
      if (currentRequestVersion === scanRequestVersion && result.ok) {
        Object.assign(pool, { buyAllowed: null, buyBlockReason: '', strategyVersionId: null, quoteDate: '' }, result.data || {});
        await loadRecommendationReadiness();
        await loadReviewMarks();
      }
      if (currentRequestVersion === scanRequestVersion && !result.ok) {
        smartSentry.captureError(result.cause);
        requestError.value = candidateScanFailureMessage(result.cause, result.message);
      }
    } finally {
      if (currentRequestVersion === scanRequestVersion) loading.value = false;
    }
  }
  function candidateScanFailureMessage(cause, fallback) {
    const raw = String(cause?.data?.msg || cause?.response?.data?.msg || cause?.message || '').trim();
    if (/timeout|ECONNABORTED/i.test(raw) || cause?.code === 'ECONNABORTED') {
      return '全市场候选扫描超过180秒，请确认后端未同时执行数据同步后再重试；上一次结果已保留。';
    }
    if (/Network Error|网络连接|Failed to fetch/i.test(raw)) {
      return '候选扫描无法连接后端服务，请确认后端已启动并加载最新代码；上一次结果已保留。';
    }
    // 只展示后端明确返回的业务提示，异常类名、SQL和堆栈仍保留在开发日志中。
    if (raw && raw.length <= 160 && !/(Exception|\bSQL\b|\borg\.|\bjava\.|\bat\s+\S+\()/i.test(raw)) {
      return `候选扫描失败：${raw}`;
    }
    return fallback;
  }
  async function loadRecommendationReadiness() {
    const currentRequestVersion = ++readinessRequestVersion;
    lastReadinessCheckAt = Date.now();
    Object.assign(recommendationReadiness, {
      status: 'BLOCKED', statusLabel: '正在检查推荐状态', displayMode: 'RESEARCH_OBSERVATION',
      formalRecommendationAllowed: false,
      dataDate: '', strategyVersionId: undefined, strategyVersionName: '', strategyValidationStatus: '',
      blockingReasons: [], nextActions: [],
    });
    try {
      const result = await quantCandidateApi.readiness();
      if (currentRequestVersion !== readinessRequestVersion) return;
      const data = result?.data;
      if (!data || typeof data.status !== 'string' || typeof data.formalRecommendationAllowed !== 'boolean') {
        throw new Error('推荐就绪接口缺少必要状态字段');
      }
      Object.assign(recommendationReadiness, {
        dataDate: '', strategyVersionId: undefined, strategyVersionName: '', strategyValidationStatus: '',
        blockingReasons: [], nextActions: [],
      }, data);
    } catch (error) {
      if (currentRequestVersion !== readinessRequestVersion) return;
      Object.assign(recommendationReadiness, {
        status: 'BLOCKED', statusLabel: '推荐状态不可用', displayMode: 'RESEARCH_OBSERVATION',
        formalRecommendationAllowed: false,
        dataDate: '', strategyVersionId: undefined, strategyVersionName: '', strategyValidationStatus: '',
        blockingReasons: ['无法读取正式推荐门禁，候选分只能按研究观察展示'],
        nextActions: [],
      });
      smartSentry.captureError(error);
    }
  }
  function refreshReadinessIfVisible() {
    if (document.visibilityState === 'visible' && Date.now() - lastReadinessCheckAt >= 30000) loadRecommendationReadiness();
  }
  function startReadinessRefresh() {
    if (readinessRefreshTimer) return;
    readinessRefreshTimer = window.setInterval(refreshReadinessIfVisible, 5 * 60 * 1000);
    window.addEventListener('focus', refreshReadinessIfVisible);
    document.addEventListener('visibilitychange', refreshReadinessIfVisible);
    refreshReadinessIfVisible();
  }
  function stopReadinessRefresh() {
    if (!readinessRefreshTimer) return;
    window.clearInterval(readinessRefreshTimer);
    readinessRefreshTimer = undefined;
    window.removeEventListener('focus', refreshReadinessIfVisible);
    document.removeEventListener('visibilitychange', refreshReadinessIfVisible);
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
  function rankingMethodLabel(value) { return ({ MULTI_HORIZON_STABILITY_V1: '多周期稳定 V1', MULTI_HORIZON_STABILITY_V2: '多周期稳定 V2', MULTI_HORIZON_STABILITY_V3: '合格证据稳定 V3', MULTI_HORIZON_STABILITY_V4: '连续边界稳定 V4' })[value] || value || '旧排序'; }
  function snapshotStorageLabel(value) { return ({ FORMAL_CANDIDATE: '正式候选快照', RESEARCH_OBSERVATION: '研究观察快照', NONE: '不保存' })[value] || '状态未知'; }
  function evidenceStatusLabel(value) { return ({ AVAILABLE: '已通过并参与排序', UNQUALIFIED: '验证未通过', MISSING: '尚未生成', INCOMPATIBLE: '协议不兼容', INVALID: '结果无效', ERROR: '读取失败', SIMULATION: '模拟不读取' })[value] || '状态未知'; }
  function stabilityStatusText(value) { return ({ STABLE: '相对稳定', OBSERVING: '观察中', BOUNDARY_NEAR: '边界观察', RANK_JUMP: '排名跳变', HORIZON_DIVERGED: '周期分歧', NEGATIVE_EVIDENCE: '证据偏弱', EVIDENCE_MISSING: '证据不足' })[value] || '待观察'; }
  function boundaryStatusText(value) { return ({ CLEAR_ABOVE: '明显高于边界', NEAR_BOUNDARY: '接近入选边界', DIVERSIFIED_BELOW_BOUNDARY: '行业分散补位', BELOW_BOUNDARY: '低于入选边界', NO_COMPETITIVE_CUTOFF: '全部达标' })[value] || '待计算'; }
  function fundamentalStatusText(value) {
    return ({ AVAILABLE: '完整可用', PARTIAL_AVAILABLE: '部分可用', MISSING_REPORT: '缺少已披露财报', INSUFFICIENT_FINANCIAL_METRICS: '金融口径指标不足', INSUFFICIENT_ORDINARY_METRICS: '普通企业指标不足', NOT_APPLICABLE_SECURITY: '非股票不适用', CONFIG_DISABLED: '策略未启用' })[value] || '基本面状态未知';
  }
  function fundamentalEvidenceText(record) {
    const coverage = record.fundamentalCoveragePct == null ? '--' : `${Number(record.fundamentalCoveragePct).toFixed(2)}%`;
    const weights = `${record.effectiveFundamentalWeight ?? 0}/${record.configuredFundamentalWeight ?? 0}`;
    const reason = record.fundamentalUnavailableReason ? `；${record.fundamentalUnavailableReason}` : '';
    return `基本面：${fundamentalStatusText(record.fundamentalDataStatus)}；指标覆盖 ${coverage}；有效/配置权重 ${weights}${reason}`;
  }
  function confidenceColor(value) { return ({ HIGH: 'green', MEDIUM: 'blue', LOW: 'orange' })[value] || 'default'; }
  function challengerColor(value) { return ({ POSITIVE: 'red', NEUTRAL: 'blue', NEGATIVE: 'green' })[value] || 'default'; }
  function challengerDirectionText(value) { return ({ POSITIVE: '相对偏强', NEUTRAL: '中性', NEGATIVE: '相对偏弱' })[value] || '观察'; }
  function groupStabilityColor(value) { return ({ POSITIVE: 'green', WEAK: 'orange', INSUFFICIENT: 'default' })[value] || 'default'; }
  function rankChangeText(value) { const n = Number(value || 0); return value == null ? '首次入池' : n > 0 ? '升' + n + '名' : n < 0 ? '降' + Math.abs(n) + '名' : '排名持平'; }
  function industryRankText(record) {
    const industry = record.industryName || '行业待补充';
    return record.industryRank ? `${industry} · 行业内第${record.industryRank}/${record.industryCandidateCount || '--'}` : industry;
  }
  function reviewStorageKey() { return `hengce:candidate-review:${pool.quoteDate || 'unknown'}:${form.securityType || 'ALL'}`; }
  function reviewDetailStorageKey() { return `${reviewStorageKey()}:attribution`; }
  function reviewMarkKey(item) {
    const securityKey = String(item?.securityId || item?.symbol || 'unknown');
    const itemDate = item?.formalQuoteDate || item?.quoteDate;
    return itemDate && itemDate !== pool.quoteDate ? `${itemDate}:${securityKey}` : securityKey;
  }
  function loadLocalReviewMarks() {
    Object.keys(reviewMarks).forEach((key) => delete reviewMarks[key]);
    Object.keys(reviewDetails).forEach((key) => delete reviewDetails[key]);
    try {
      const saved = JSON.parse(localStorage.getItem(reviewStorageKey()) || '{}');
      Object.assign(reviewMarks, saved || {});
      const savedDetails = JSON.parse(localStorage.getItem(reviewDetailStorageKey()) || '{}');
      Object.assign(reviewDetails, savedDetails || {});
    } catch (error) {
      smartSentry.captureError(error);
    }
  }
  async function loadReviewMarks() {
    Object.keys(reviewMarks).forEach((key) => delete reviewMarks[key]);
    Object.keys(reviewDetails).forEach((key) => delete reviewDetails[key]);
    if (!pool.quoteDate) {
      reviewStorageAvailable.value = false;
      reviewStorageNote.value = '当前候选池缺少评分日，复核状态暂用本地缓存';
      loadLocalReviewMarks();
      return;
    }
    try {
      const response = await quantCandidateApi.listManualReviews({ securityType: form.securityType, quoteDate: pool.quoteDate });
      const data = response.data || {};
      reviewStorageAvailable.value = data.storageAvailable !== false;
      reviewStorageNote.value = data.note || (reviewStorageAvailable.value ? '已接入后端复核台账' : '后端台账不可用，暂用本地缓存');
      if (data.storageAvailable === false) {
        loadLocalReviewMarks();
        return;
      }
      (data.reviews || []).forEach((item) => {
        if (!item.securityId) return;
        const key = String(item.securityId);
        reviewMarks[key] = item.reviewStatus || 'UNREVIEWED';
        reviewDetails[key] = {
          reviewOutcome: item.reviewOutcome || '',
          reviewOutcomeLabel: item.reviewOutcomeLabel || '',
          errorReasonCodes: item.errorReasonCodes || [],
          errorReasonLabels: item.errorReasonLabels || [],
          reviewNote: item.reviewNote || '',
          formalSnapshotBound: item.formalSnapshotBound === true,
          formalSnapshotId: item.formalSnapshotId,
          formalStrategyVersionId: item.formalStrategyVersionId,
          formalSelectedFlag: item.formalSelectedFlag,
          attributionScope: item.attributionScope || 'RESEARCH_PROGRESS',
          bindingNote: item.bindingNote || '',
        };
      });
    } catch (error) {
      smartSentry.captureError(error);
      reviewStorageAvailable.value = false;
      reviewStorageNote.value = '后端复核台账读取失败，当前使用浏览器本地缓存';
      loadLocalReviewMarks();
    }
  }
  function saveReviewMarks() {
    try {
      localStorage.setItem(reviewStorageKey(), JSON.stringify(reviewMarks));
      localStorage.setItem(reviewDetailStorageKey(), JSON.stringify(reviewDetails));
    } catch (error) {
      smartSentry.captureError(error);
    }
  }
  function reviewStatus(item) { return reviewMarks[reviewMarkKey(item)] || 'UNREVIEWED'; }
  function reviewDetail(item) { return reviewDetails[reviewMarkKey(item)] || {}; }
  function manualReviewPayload(item, status, detail = reviewDetail(item), includeAttribution = true) {
    return {
      quoteDate: item.formalQuoteDate || item.quoteDate || pool.quoteDate,
      securityType: item.securityType || form.securityType,
      securityId: item.securityId,
      strategyVersionId: item.formalStrategyVersionId
        || (item.formalSnapshotCandidate ? forwardSummary.value.strategyVersionId : pool.strategyVersionId),
      symbol: item.symbol,
      securityName: item.securityName,
      industryName: item.industryName,
      reviewStatus: status,
      reviewNote: detail.reviewNote,
      reviewOutcome: includeAttribution ? detail.reviewOutcome : undefined,
      errorReasonCodes: includeAttribution ? (detail.errorReasonCodes || []) : undefined,
      recommendationActionStatus: item.recommendationActionStatus,
      manualReviewReadinessScore: item.manualReviewReadinessScore,
      rank: item.rank,
      recommendationScore: item.recommendationScore,
      recommendationConfidence: item.recommendationConfidence,
      confidenceLevel: item.confidenceLevel,
      stabilityStatus: item.stabilityStatus,
      recommendationSummary: item.recommendationSummary,
    };
  }
  async function markReviewStatus(item, status) {
    reviewMarks[reviewMarkKey(item)] = status;
    saveReviewMarks();
    if (!pool.quoteDate || reviewStorageAvailable.value === false) {
      message.success(`${item.securityName || item.symbol} 已本地暂存：${reviewStatusText(status)}`);
      return;
    }
    try {
      await quantCandidateApi.saveManualReview(manualReviewPayload(item, status, {}, false));
      reviewStorageAvailable.value = true;
      reviewStorageNote.value = '已保存到后端复核台账，可跨设备继续复核';
      message.success(`${item.securityName || item.symbol} 已保存：${reviewStatusText(status)}`);
    } catch (error) {
      smartSentry.captureError(error);
      reviewStorageAvailable.value = false;
      reviewStorageNote.value = '后端复核台账保存失败，本次已本地暂存；请确认V40 SQL是否执行';
      message.warning(`${item.securityName || item.symbol} 后端保存失败，已本地暂存`);
    }
  }
  function reviewStatusText(status) { return ({ REVIEWED: '已复核', WATCH: '继续观察', SKIP: '暂不考虑', UNREVIEWED: '待复核' })[status] || '待复核'; }
  function reviewStatusColor(status) { return ({ REVIEWED: 'green', WATCH: 'orange', SKIP: 'default', UNREVIEWED: 'blue' })[status] || 'blue'; }
  function reviewOutcomeText(outcome) { return ({ CORRECT: '正确推荐', INCORRECT: '错误推荐', MISSED: '漏选', UNDETERMINED: '不可判断' })[outcome] || '未归因'; }
  function reviewOutcomeColor(outcome) { return ({ CORRECT: 'green', INCORRECT: 'red', MISSED: 'orange', UNDETERMINED: 'default' })[outcome] || 'default'; }
  function canReviewAttribution(item) {
    return item?.formalSnapshotCandidate === true
      || (pool.snapshotStorageType === 'FORMAL_CANDIDATE' && pool.snapshotStored === true);
  }
  function openReviewAttribution(item) {
    if (!canReviewAttribution(item)) {
      message.warning('当前记录是研究观察，不是正式候选快照；只能记录复核进度，不能计入正式复盘归因');
      return;
    }
    const strategyVersionId = item?.formalStrategyVersionId
      || (item?.formalSnapshotCandidate ? forwardSummary.value.strategyVersionId : pool.strategyVersionId);
    if (!strategyVersionId) {
      message.warning('当前正式候选缺少策略版本，无法安全绑定复盘归因');
      return;
    }
    const detail = reviewDetail(item);
    reviewAttributionItem.value = item;
    reviewAttributionForm.reviewOutcome = detail.reviewOutcome || 'UNDETERMINED';
    reviewAttributionForm.errorReasonCodes = [...(detail.errorReasonCodes || [])];
    reviewAttributionForm.reviewNote = detail.reviewNote || '';
    reviewAttributionVisible.value = true;
  }
  async function saveReviewAttribution() {
    const item = reviewAttributionItem.value;
    if (!item) return;
    const validationMessage = validateReviewAttribution(reviewAttributionForm.reviewOutcome, reviewAttributionForm.errorReasonCodes);
    if (validationMessage) return message.warning(validationMessage);
    const reasonCodes = reviewAttributionNeedsReason.value ? [...reviewAttributionForm.errorReasonCodes] : [];
    const reasonLabelMap = Object.fromEntries(reviewReasonOptions.map((option) => [option.value, option.label]));
    const detail = {
      reviewOutcome: reviewAttributionForm.reviewOutcome,
      reviewOutcomeLabel: reviewOutcomeText(reviewAttributionForm.reviewOutcome),
      errorReasonCodes: reasonCodes,
      errorReasonLabels: reasonCodes.map((code) => reasonLabelMap[code]).filter(Boolean),
      reviewNote: reviewAttributionForm.reviewNote?.trim() || '',
    };
    const key = reviewMarkKey(item);
    const currentStatus = item.reviewStatus || reviewStatus(item);
    const status = currentStatus === 'UNREVIEWED' ? 'REVIEWED' : currentStatus;
    reviewAttributionSaving.value = true;
    try {
      const response = await quantCandidateApi.saveManualReview(manualReviewPayload(item, status, detail));
      const saved = response?.data || {};
      reviewDetails[key] = {
        ...detail,
        formalSnapshotBound: saved.formalSnapshotBound === true,
        formalSnapshotId: saved.formalSnapshotId,
        formalStrategyVersionId: saved.formalStrategyVersionId,
        formalSelectedFlag: saved.formalSelectedFlag,
        attributionScope: saved.attributionScope,
        bindingNote: saved.bindingNote,
      };
      reviewMarks[key] = status;
      if ((item.formalQuoteDate || item.quoteDate || pool.quoteDate) === pool.quoteDate) saveReviewMarks();
      reviewStorageAvailable.value = true;
      reviewStorageNote.value = '正式快照归因已保存到后端台账，仅作为研究证据';
      reviewAttributionVisible.value = false;
      message.success(`${item.securityName || item.symbol} 的复盘归因已绑定正式快照`);
    } catch (error) {
      smartSentry.captureError(error);
      const errorMessage = String(error?.data?.msg || error?.response?.data?.msg || error?.message || '').trim();
      message.error(errorMessage || `${item.securityName || item.symbol} 未能绑定正式快照，本次归因未保存`);
    } finally {
      reviewAttributionSaving.value = false;
    }
  }
  function attributionNames(items) { return (items || []).map((item) => `${item.name}(${item.count})`).join('、'); }
  function attributionDimensionText(type) {
    return ({ MARKET_ENV: '市场环境', INDUSTRY: '行业', MARKET_CAP: '评分日市值', STRATEGY_VERSION: '策略版本', ERROR_REASON: '错误原因' })[type] || type;
  }
  function openCandidateEvidence(record) {
    selectedCandidate.value = record;
    candidateEvidenceVisible.value = true;
    candidateAudit.value = null;
    candidateAuditNote.value = '';
    loadCandidateAudit(record);
  }
  function relationColor(relation) { return ({ CONSENSUS_POSITIVE: 'green', CONSENSUS_CAUTION: 'orange', DIVERGED: 'red', NEUTRAL: 'blue' })[relation] || 'default'; }
  async function loadCandidateAudit(record) {
    if (!record?.securityId || candidateAuditLoading.value) return;
    candidateAuditLoading.value = true;
    candidateAudit.value = null;
    candidateAuditNote.value = '';
    try {
      const snapshotsResponse = await quantDecisionApi.getFactorSnapshots(record.securityId, 20);
      const snapshots = snapshotsResponse.data || [];
      const snapshot = snapshots.find((item) => String(item.scoreDate || '') === String(record.quoteDate || ''));
      if (!snapshot?.snapshotId) {
        candidateAuditNote.value = `${record.quoteDate || '当前评分日'}没有同日个股审计快照。请先点击“详细分析”生成快照，再返回读取；系统不会用旧日期证据替代。`;
        return;
      }
      const auditResponse = await quantDecisionApi.getRecommendationAudit(snapshot.snapshotId);
      candidateAudit.value = auditResponse.data || null;
      candidateAuditNote.value = candidateAudit.value?.auditComplete
        ? '评分日期、数据截止日、策略版本、排名、准入、处置链和评分一致性证据均已读取。'
        : `已读取同日快照，但仍有 ${(candidateAudit.value?.auditWarnings || []).length} 项证据缺口；导出后可用于人工复盘。`;
    } catch (error) {
      smartSentry.captureError(error);
      candidateAuditNote.value = '审计证据读取失败，请确认登录状态、查询权限及后端服务。';
    } finally {
      candidateAuditLoading.value = false;
    }
  }
  function auditFlagColor(value) { return value === true ? 'green' : value === false ? 'red' : 'default'; }
  function auditFlagText(value) { return value === true ? '通过' : value === false ? '未通过' : '未知'; }
  function yesNo(value) { return value === true ? '是' : value === false ? '否' : '--'; }
  function auditRank(rank, count) { return rank == null ? '--' : `${rank}/${count || '--'}`; }
  function auditDispositionReasons(audit) {
    return [...(audit?.riskGateReasons || []), ...(audit?.exclusionReasons || []), ...(audit?.degradationReasons || [])];
  }
  function exportCandidateAudit() {
    if (!candidateAudit.value) return message.warning('当前没有可导出的审计证据');
    const json = JSON.stringify(candidateAudit.value, null, 2);
    const blob = new Blob(['\ufeff', json], { type: 'application/json;charset=utf-8;' });
    const link = document.createElement('a');
    link.href = URL.createObjectURL(blob);
    link.download = `推荐审计_${selectedCandidate.value?.symbol || selectedCandidate.value?.securityId}_${candidateAudit.value.scoreDate || 'unknown'}.json`;
    link.click();
    URL.revokeObjectURL(link.href);
  }


  async function openForwardValidation() {
    forwardVisible.value = true;
    await loadForwardValidation();
  }
  function actionCount(status) { return (pool.candidates || []).filter((item) => item.recommendationActionStatus === status).length; }
  async function loadForwardValidation() {
    if (forwardLoading.value) return;
    const currentRequestVersion = ++forwardRequestVersion;
    forwardLoading.value = true;
    forwardError.value = '';
    const result = await runPreservingRequest(
      () => quantCandidateApi.forwardValidation({ securityType: form.securityType, lookbackDays: 180 }),
      forwardSummary.value,
      '前向验证数据加载失败，已保留上一次结果。',
    );
    try {
      if (currentRequestVersion === forwardRequestVersion && result.ok) forwardSummary.value = result.data || {};
      if (currentRequestVersion === forwardRequestVersion && !result.ok) {
        smartSentry.captureError(result.cause);
        forwardError.value = result.message;
      }
    } finally {
      if (currentRequestVersion === forwardRequestVersion) forwardLoading.value = false;
    }
  }
  function exportExcel() {
    if (!filteredCandidates.value.length) return message.warning('当前筛选下没有可导出的候选股票');
    const rows = filteredCandidates.value.map((item) => ({
      排名: item.rank,
      股票名称: item.securityName,
      代码: item.symbol,
      行业: item.industryName || '行业待补充',
      候选结论: item.candidateLevel,
      推荐行动: item.recommendationActionLabel || actionStatusText(item.recommendationActionStatus),
      推荐摘要: item.recommendationSummary || '',
      正向信号: item.primaryPositiveSignal || '',
      观察重点: item.primaryWatchPoint || '',
      后续处理清单: (item.recommendationNextSteps || []).join('；'),
      人工复核就绪度: item.manualReviewReadinessScore ?? '',
      人工复核标签: item.manualReviewReadinessLabel || '',
      本地复核状态: reviewStatusText(reviewStatus(item)),
      买入状态: candidateBuyGate(item).label,
      风控原因: item.buyBlockReason || '',
      可交易状态: tradabilityText(item.tradabilityStatus),
      可交易证据: (item.tradabilityReasons || []).join('；'),
      推荐有效状态: validityText(item.recommendationValidityStatus),
      推荐有效起始: item.recommendationValidFrom || '',
      推荐有效截止: item.recommendationValidThrough || '',
      推荐失效规则: item.recommendationValidityRule || '',
      公司行为风险: corporateActionText(item.corporateActionRiskStatus),
      最近公司行为日期: item.upcomingCorporateActionDate || '',
      最近公司行为类型: item.upcomingCorporateActionType || '',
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
      最低稳定观察日: item.minimumStableObservationDays,
      连续性证据: item.continuityEvidenceStatus === 'CALENDAR_VERIFIED' ? '交易日历校验' : '历史降级估算',
      上次排名: item.previousRank,
      排名变化: item.rankChange,
      换手惩罚: item.turnoverPenalty,
      入选边界分: item.selectionBoundaryScore,
      距入选边界: item.selectionBoundaryDistance,
      入选边界状态: boundaryStatusText(item.selectionBoundaryStatus),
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
      基本面因子: item.fundamentalAvailable ? item.fundamentalScore : '--',
      基本面数据状态: fundamentalStatusText(item.fundamentalDataStatus),
      基本面不可用原因: item.fundamentalUnavailableReason || '',
      基本面指标覆盖率: item.fundamentalCoveragePct == null ? '--' : `${Number(item.fundamentalCoveragePct).toFixed(2)}%`,
      基本面有效权重: item.effectiveFundamentalWeight ?? 0,
      基本面配置权重: item.configuredFundamentalWeight ?? 0,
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

  function exportManualReviewExceptions() {
    const exceptions = forwardSummary.value.manualReviewOutcome?.exceptions || [];
    if (!exceptions.length) return message.warning('暂无可导出的复盘样本');
    const rows = exceptions.map((item) => ({
      评分日: item.quoteDate || '',
      复盘类型: item.exceptionType === 'MISSED_STRONG' ? '漏选强势' : '复核弱势',
      股票名称: item.securityName,
      代码: item.symbol || '',
      标的类型: item.securityType || form.securityType || '',
      行业: item.industryName || '行业待补充',
      人工复核状态: item.reviewStatusLabel || reviewStatusText(item.reviewStatus),
      验证周期: `T+${item.horizonDays}`,
      超额收益: signedPct(item.excessPct),
      入选排名: item.rankNo || '',
      推荐分: item.recommendationScore ?? '',
      复盘提示: item.note || '',
      导出时间: new Date().toLocaleString(),
    }));
    const headers = Object.keys(rows[0]);
    const table = `<table><thead><tr>${headers.map((header) => `<th>${escapeExcelCell(header)}</th>`).join('')}</tr></thead><tbody>${rows
      .map((row) => `<tr>${headers.map((header) => `<td>${escapeExcelCell(row[header])}</td>`).join('')}</tr>`)
      .join('')}</tbody></table>`;
    const worksheet = `<!doctype html><html><head><meta charset="UTF-8" /></head><body>${table}</body></html>`;
    const blob = new Blob(['\ufeff', worksheet], { type: 'application/vnd.ms-excel;charset=utf-8;' });
    const link = document.createElement('a');
    link.href = URL.createObjectURL(blob);
    link.download = `人工复核复盘样本_${forwardSummary.value.endDate || pool.quoteDate || new Date().toISOString().slice(0, 10)}.xls`;
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
    URL.revokeObjectURL(link.href);
    message.success(`已导出 ${rows.length} 条复盘样本`);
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
  function tradabilityText(status) {
    return ({ TRADABLE: '可交易', NO_TRADE: '无成交', LIMIT_UP_CLOSED: '涨停封板', LIMIT_DOWN_CLOSED: '跌停封板', PRICE_DEVIATED: '价格已偏离', CORPORATE_ACTION_RISK: '公司行为风险' })[status] || '待核验';
  }
  function tradabilityColor(status) {
    return status === 'TRADABLE' ? 'green' : status ? 'red' : 'default';
  }
  function validityText(status) {
    return ({ VALID: '当前仍有效', EXPIRED_NEW_CLOSE: '新收盘后已失效', UNKNOWN: '无法确认', VALID_UNTIL_NEXT_CLOSE: '下个收盘前有效', INTRADAY_ONLY: '仅当前盘中快照', INVALIDATED: '已失效' })[status] || '待核验';
  }
  function corporateActionText(status) {
    return ({ CLEAR: '未来5日无已披露事件', WARNING: '有事件需关注', BLOCKED: '重大事件阻断', UNAVAILABLE: '证据不可用' })[status] || '待核验';
  }
  function manualReviewOutcomeColor(status) { return ({ POSITIVE: 'green', WATCH: 'orange', NEGATIVE: 'red', INSUFFICIENT: 'default' })[status] || 'default'; }
  function reviewExceptionRecord(item) {
    return {
      securityId: item.securityId,
      symbol: item.symbol,
      securityName: item.securityName,
      securityType: item.securityType || form.securityType,
      industryName: item.industryName,
      rank: item.rankNo,
      recommendationScore: item.recommendationScore,
      reviewStatus: item.reviewStatus,
      quoteDate: item.quoteDate,
      formalQuoteDate: item.quoteDate,
      formalSnapshotCandidate: true,
      formalStrategyVersionId: forwardSummary.value.strategyVersionId,
    };
  }
  function trialStatusText(status) { return ({ EMPTY: '等待快照', OBSERVING: '观察中', PARTIAL: '部分成熟', COMPLETED: '已完成' })[status] || '待判断'; }
  function trialStatusColor(status) { return ({ OBSERVING: 'blue', PARTIAL: 'orange', COMPLETED: 'green' })[status] || 'default'; }
  function driftWindowText(drift) {
    if (!drift?.baselineStartDate || !drift?.recentStartDate) return '等待形成可比较的基线与近期窗口';
    return `${drift.baselineStartDate} 至 ${drift.baselineEndDate} 对比 ${drift.recentStartDate} 至 ${drift.recentEndDate}`;
  }
  async function fillForwardOutcomes() {
    if (forwardFillLoading.value) return;
    forwardFillLoading.value = true;
    forwardError.value = '';
    try {
      const response = await quantCandidateApi.fillForwardOutcomes({ limit: 2000 });
      const messageText = response?.data?.message || '前向结果回填已完成';
      message.info(messageText);
      await loadForwardValidation();
    } catch (error) {
      smartSentry.captureError(error);
      forwardError.value = '前向结果回填失败，已有验证结果未受影响。';
      message.error('前向结果回填失败，请稍后重试');
    } finally {
      forwardFillLoading.value = false;
    }
  }
  onMounted(startReadinessRefresh);
  onActivated(startReadinessRefresh);
  onDeactivated(stopReadinessRefresh);
  onUnmounted(stopReadinessRefresh);
</script>

<style scoped lang="less">
  .candidate-pool { min-width: 0; border: 1px solid #e4eaf1; border-radius: 14px; padding: 14px; background: linear-gradient(180deg, #ffffff, #fbfcfe); box-shadow: 0 10px 24px rgba(21, 35, 52, 0.06); }
  .candidate-toolbar { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; border: 1px solid #edf2f7; border-radius: 12px; margin-bottom: 12px; padding: 12px; background: #fbfdff; }
  .candidate-first-view { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 10px; margin: 0 0 12px; }
  .candidate-first-view > div { min-width: 0; padding: 12px 14px; border: 1px solid #e5edf5; border-radius: 10px; background: #f8fbff; }
  .candidate-first-view small { display: block; color: #718096; }
  .candidate-first-view strong { display: block; margin-top: 3px; color: #183153; font-size: 16px; overflow-wrap: anywhere; }
  .candidate-first-view em { color: #78889b; font-size: 12px; font-style: normal; font-weight: 400; }
  .candidate-audit-details { margin: 10px 0; border: 1px solid #e5edf5; border-radius: 10px; background: #fff; }
  .candidate-audit-details > summary { padding: 10px 14px; color: #31527a; cursor: pointer; font-weight: 600; }
  .candidate-audit-details > .candidate-summary, .candidate-audit-details > .candidate-diagnostics { margin: 0 12px 12px; }
  .readiness-next-step { margin-top: 8px; color: #536985; font-size: 12px; }
  @media (max-width: 900px) { .candidate-first-view { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
  .recommendation-readiness { margin-bottom: 12px; padding: 12px 14px; border: 1px solid #e6ebf1; border-left: 4px solid #8b95a3; border-radius: 10px; background: #fafbfc; }
  .readiness-formal_ready { border-left-color: #168f63; background: #f6fffb; }
  .readiness-research_only { border-left-color: #722ed1; background: #fbf7ff; }
  .readiness-waiting_data, .readiness-waiting_validation { border-left-color: #d48806; background: #fffaf0; }
  .readiness-paper_only { border-left-color: #1677ff; background: #f5faff; }
  .readiness-blocked { border-left-color: #cf1322; background: #fff7f7; }
  .readiness-main { display: flex; align-items: center; gap: 12px; }
  .readiness-main > div { display: flex; min-width: 0; flex-direction: column; gap: 3px; }
  .readiness-main strong { color: #263142; font-size: 15px; }
  .readiness-main span { color: #707780; font-size: 12px; }
  .readiness-reasons { display: flex; gap: 8px; flex-wrap: wrap; margin-top: 9px; }
  .readiness-reasons span { padding: 4px 8px; border-radius: 6px; color: #5f6670; background: rgba(255,255,255,.85); font-size: 12px; }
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
  .recommendation-action-ribbon { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin-top: 10px; padding: 11px 13px; border: 1px solid #dbeafe; border-radius: 12px; background: linear-gradient(135deg, #f8fbff, #fff); }
  .recommendation-action-ribbon > div:first-child { min-width: 0; display: flex; flex-direction: column; gap: 3px; }
  .recommendation-action-ribbon strong { overflow: hidden; color: #1f2a44; font-size: 13px; text-overflow: ellipsis; white-space: nowrap; }
  .recommendation-action-ribbon span { color: #7b8794; font-size: 11px; }
  .watch-point-tags { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: 6px; }
  .watch-point-tags :deep(.ant-tag) { margin: 0; }
  .review-workbench { margin-top: 12px; padding: 14px; border: 1px solid #e2e8f0; border-radius: 14px; background: linear-gradient(135deg, #f8fafc, #fff); }
  .review-workbench-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 14px; margin-bottom: 12px; }
  .review-workbench-head > div:first-child { min-width: 0; display: flex; flex-direction: column; gap: 4px; }
  .review-workbench-head strong { color: #1f2a44; font-size: 15px; }
  .review-workbench-head span { color: #7b8794; font-size: 12px; }
  .review-workbench-head small { color: #94a3b8; font-size: 11px; }
  .review-storage-warning { color: #d46b08 !important; }
  .review-progress { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: 6px; }
  .review-progress :deep(.ant-tag) { margin: 0; }
  .review-card-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 10px; }
  .review-card { min-width: 0; padding: 11px; border: 1px solid #e7edf3; border-radius: 12px; background: #fff; box-shadow: 0 8px 18px rgba(21, 35, 52, .04); }
  .review-card header { display: flex; align-items: flex-start; justify-content: space-between; gap: 8px; }
  .review-card header > div { min-width: 0; display: flex; flex-direction: column; gap: 2px; }
  .review-card header strong { overflow: hidden; color: #202631; font-size: 13px; text-overflow: ellipsis; white-space: nowrap; }
  .review-card header span { overflow: hidden; color: #7b8794; font-size: 11px; text-overflow: ellipsis; white-space: nowrap; }
  .review-score-row { margin-top: 9px; display: flex; align-items: center; flex-wrap: wrap; gap: 6px; color: #64748b; font-size: 11px; }
  .review-score-row b { color: #cf1322; font-size: 16px; font-family: DINAlternate, DIN, Arial, sans-serif; }
  .review-score-row :deep(.ant-tag) { margin: 0; }
  .review-attribution-summary { display: flex; align-items: center; gap: 6px; margin-top: 7px; color: #7b8794; font-size: 11px; }
  .review-attribution-summary :deep(.ant-tag) { flex: 0 0 auto; margin: 0; }
  .review-attribution-summary span { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .review-card p { display: -webkit-box; overflow: hidden; min-height: 34px; margin: 8px 0 0; color: #475569; font-size: 12px; line-height: 1.45; -webkit-line-clamp: 2; -webkit-box-orient: vertical; }
  .review-card ul { min-height: 34px; margin: 7px 0 0; padding-left: 15px; color: #718096; font-size: 11px; line-height: 1.45; }
  .review-card li { display: -webkit-box; overflow: hidden; -webkit-line-clamp: 1; -webkit-box-orient: vertical; }
  .review-card footer { margin-top: 9px; padding-top: 9px; border-top: 1px dashed #e2e8f0; }
  .review-empty { padding: 8px 0 0; }
  .review-attribution-modal { display: grid; gap: 16px; }
  .review-attribution-target { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; }
  .review-attribution-target > div { min-width: 0; display: flex; flex-direction: column; gap: 3px; }
  .review-attribution-target strong { color: #202631; font-size: 16px; }
  .review-attribution-target span { color: #7b8794; font-size: 12px; }
  .review-attribution-modal section { display: grid; gap: 8px; }
  .review-attribution-modal section > label { color: #263142; font-weight: 600; }
  .review-attribution-modal section > small { color: #8a929c; line-height: 1.5; }
  .review-reason-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px; }
  .review-reason-grid :deep(.ant-checkbox-wrapper) { margin-inline-start: 0; }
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
  .evidence-disclaimer { margin: 9px 0 0; color: #7b8490; font-size: 11px; line-height: 1.55; }
  .group-stability-row { margin-top: 9px; display: flex; flex-wrap: wrap; gap: 5px; }
  .group-stability-row :deep(.ant-tag) { margin: 0; }
  .stability-cell { display: flex; flex-direction: column; align-items: flex-start; gap: 3px; color: #59636f; font-size: 12px; }
  .stability-cell :deep(.ant-tag) { margin: 0; }
  .stability-cell small { color: #8a929c; }
  .action-status-cell { display: flex; flex-direction: column; align-items: flex-start; gap: 4px; max-width: 142px; color: #64748b; font-size: 11px; line-height: 1.35; }
  .action-status-cell :deep(.ant-tag) { margin: 0; }
  .action-status-cell small { width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .recommendation-summary-cell { display: flex; flex-direction: column; gap: 4px; max-width: 210px; line-height: 1.4; }
  .recommendation-summary-cell strong { overflow: hidden; color: #253044; font-size: 12px; font-weight: 650; text-overflow: ellipsis; white-space: nowrap; }
  .recommendation-summary-cell small { display: -webkit-box; overflow: hidden; color: #718096; font-size: 11px; -webkit-line-clamp: 2; -webkit-box-orient: vertical; }
  .next-step-list { margin: 2px 0 0; padding-left: 14px; color: #475569; font-size: 11px; line-height: 1.45; }
  .next-step-list li { display: -webkit-box; overflow: hidden; margin: 0; -webkit-line-clamp: 1; -webkit-box-orient: vertical; }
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
    .review-card-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  }
  @media (max-width: 760px) {
    .candidate-pool { padding: 10px; }
    .candidate-toolbar { align-items: stretch; flex-direction: column; }
    .candidate-toolbar :deep(.ant-input-number-group-wrapper), .candidate-toolbar :deep(.ant-segmented), .candidate-toolbar :deep(.ant-btn) { width: 100%; }
    .recommendation-action-ribbon { align-items: stretch; flex-direction: column; }
    .review-workbench-head { flex-direction: column; }
    .review-progress { justify-content: flex-start; }
    .review-card-grid { grid-template-columns: 1fr; }
    .review-reason-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .watch-point-tags { justify-content: flex-start; }
    .industry-pill-grid { grid-template-columns: 1fr; }
  }

  .forward-overview { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 10px; margin: 16px 0; }
  .evidence-modal-title { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; padding-bottom: 12px; border-bottom: 1px solid #e4e9ef; }
  .evidence-modal-title > div { display: flex; flex-direction: column; gap: 3px; }
  .evidence-modal-title strong { color: #1f2937; font-size: 18px; }
  .evidence-modal-title span, .champion-comparison header span { color: #7b8490; font-size: 11px; }
  .layered-evidence { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); margin: 14px 0; border-top: 1px solid #e4e9ef; border-bottom: 1px solid #e4e9ef; }
  .layered-evidence > div { min-width: 0; padding: 13px; border-right: 1px solid #e4e9ef; }
  .layered-evidence > div:last-child { border-right: 0; }
  .layered-evidence b { color: #1677ff; }
  .layered-evidence p, .champion-comparison p, .evidence-followups p { margin: 7px 0 0; color: #566171; font-size: 12px; line-height: 1.65; }
  .champion-comparison { padding: 14px; border-left: 3px solid #722ed1; background: #fcfaff; }
  .champion-comparison header { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; }
  .champion-comparison header > div { display: flex; flex-direction: column; gap: 3px; }
  .comparison-metrics { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 8px; margin-top: 11px; }
  .comparison-metrics span { padding: 8px; background: #fff; color: #7b8490; font-size: 11px; }
  .comparison-metrics b { display: block; margin-top: 3px; color: #263142; font-size: 14px; }
  .evidence-followups { margin-top: 14px; padding-top: 12px; border-top: 1px dashed #d9e2ec; }
  .evidence-followups p::before { content: '·'; margin-right: 6px; color: #1677ff; }
  .evidence-followups ol { margin: 8px 0 0; padding-left: 20px; color: #66717e; font-size: 12px; line-height: 1.8; }
  .audit-meta-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px; margin: 12px 0; }
  .audit-meta-grid span { padding: 8px 10px; background: #f7f9fc; color: #7b8490; font-size: 11px; }
  .audit-meta-grid b { display: block; margin-top: 3px; color: #263142; font-size: 13px; overflow-wrap: anywhere; }
  .audit-section { margin-top: 12px; padding: 12px; border: 1px solid #e4e9ef; background: #fff; }
  .audit-section > header { display: flex; align-items: flex-start; justify-content: space-between; gap: 10px; margin-bottom: 9px; }
  .audit-section > header span, .audit-section > p, .audit-section > small { color: #66717e; font-size: 11px; line-height: 1.55; }
  .audit-section > p { margin: 9px 0 0; }
  .audit-factor-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 7px; }
  .audit-factor-grid > div { min-width: 0; padding: 9px; background: #f7f9fc; }
  .audit-factor-grid header { display: flex; align-items: center; justify-content: space-between; gap: 6px; }
  .audit-factor-grid > div > strong { display: block; margin: 5px 0 2px; font-size: 16px; }
  .audit-factor-grid small, .audit-factor-grid p { color: #7b8490; font-size: 10px; line-height: 1.45; }
  .audit-factor-grid p { margin: 5px 0 0; }
  .audit-detail-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 7px; }
  .audit-detail-grid span { padding: 8px; background: #f7f9fc; color: #7b8490; font-size: 10px; }
  .audit-detail-grid b { display: block; margin-top: 3px; color: #263142; font-size: 13px; }
  .audit-detail-grid small { display: block; margin-top: 2px; color: #7b8490; font-size: 10px; }
  .candidate-history-evidence { background: #fbfdff; }
  .audit-check-list { display: flex; flex-wrap: wrap; gap: 5px; }
  .audit-check-list :deep(.ant-tag) { margin: 0; }
  .disposition-flow { display: grid; grid-template-columns: 1fr auto 1fr auto 1fr; align-items: center; gap: 7px; }
  .disposition-flow span { padding: 8px; background: #f7f9fc; color: #7b8490; font-size: 10px; text-align: center; }
  .disposition-flow b { display: block; margin-top: 3px; color: #263142; font-size: 13px; }
  .disposition-flow i { color: #1677ff; font-style: normal; }
  .audit-reasons { display: flex; flex-wrap: wrap; gap: 5px; margin-top: 8px; }
  .audit-reasons span { padding: 3px 7px; background: #fff7e6; color: #ad6800; font-size: 10px; }
  .forward-actions { display: flex; align-items: center; gap: 10px; margin: 12px 0; color: #7b8490; font-size: 12px; }
  .forward-overview > div { min-width: 0; padding: 11px; border-left: 3px solid #1677ff; background: #f7f9fc; }
  .forward-overview span, .forward-overview small { display: block; color: #7b8490; font-size: 12px; }
  .forward-overview strong { display: block; margin: 3px 0; color: #1f2937; font-size: 21px; }
  .forward-overview small { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .forward-horizons { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; margin-bottom: 16px; }
  .forward-horizons > div { padding: 13px; border: 1px solid #e5eaf0; border-radius: 8px; background: #fff; }
  .forward-horizons span, .forward-horizons small { display: block; color: #7b8490; font-size: 12px; }
  .forward-horizons strong { display: block; margin: 7px 0 3px; font-size: 23px; }
  .manual-review-outcome { margin: 0 0 16px; padding: 14px; border: 1px solid #e4e9ef; border-left: 3px solid #1677ff; background: #fbfdff; }
  .manual-review-outcome > header { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; }
  .manual-review-outcome > header > div { display: flex; flex-direction: column; gap: 3px; }
  .manual-review-outcome > header span { color: #7b8490; font-size: 11px; line-height: 1.5; }
  .manual-review-outcome-tags { display: flex !important; flex-flow: row wrap !important; justify-content: flex-end; gap: 5px; min-width: 180px; }
  .manual-review-outcome-tags :deep(.ant-tag) { margin: 0; }
  .manual-review-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; margin-top: 12px; }
  .manual-review-grid article { min-width: 0; padding: 11px; border: 1px solid #e4e9ef; border-radius: 8px; background: #fff; }
  .manual-review-grid article > header { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin-bottom: 8px; }
  .manual-review-grid article > header span { color: #8a929c; font-size: 11px; }
  .manual-review-grid article > div { display: grid; gap: 6px; }
  .manual-review-grid article > div span { display: grid; grid-template-columns: 42px 1fr; align-items: baseline; gap: 6px; color: #7b8490; font-size: 11px; }
  .manual-review-grid b { text-align: right; font-size: 16px; }
  .manual-review-grid small { grid-column: 1 / -1; color: #94a3b8; }
  .manual-review-exceptions { margin-top: 12px; padding-top: 12px; border-top: 1px dashed #d9e2ec; }
  .manual-review-exception-title { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin-bottom: 8px; }
  .manual-review-exception-title strong { color: #263142; }
  .manual-review-exception-title :deep(.ant-btn-link) { height: 22px; padding: 0 2px; font-size: 11px; }
  .manual-review-exceptions > div { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px; }
  .manual-review-exceptions article { min-width: 0; padding: 10px; border: 1px solid #e4e9ef; border-radius: 8px; background: #fff; }
  .manual-review-exceptions header { display: flex; align-items: flex-start; justify-content: space-between; gap: 8px; }
  .manual-review-exceptions header > div { min-width: 0; display: flex; flex-direction: column; }
  .manual-review-exceptions b, .manual-review-exceptions header small { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .manual-review-exceptions header small, .manual-review-exceptions > div > article > small { color: #8a929c; font-size: 11px; line-height: 1.5; }
  .manual-review-exceptions p { margin: 7px 0 4px; color: #66717e; font-size: 11px; }
  .manual-review-exceptions footer { display: flex; justify-content: flex-end; gap: 4px; margin-top: 6px; }
  .manual-review-exceptions footer :deep(.ant-btn-link) { height: 22px; padding: 0 2px; font-size: 11px; }
  .review-outcome-empty { margin: 6px 0 0; }
  .attribution-panel { margin: 0 0 16px; padding: 14px; border: 1px solid #e4e9ef; border-left: 3px solid #168f63; background: #fbfefc; }
  .attribution-panel > header { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; margin-bottom: 12px; }
  .attribution-panel > header > div { display: flex; flex-direction: column; gap: 3px; }
  .attribution-panel > header span, .period-date { display: block; color: #7b8490; font-size: 11px; line-height: 1.45; }
  .attribution-counts { display: flex; flex-wrap: wrap; gap: 3px; }
  .attribution-counts :deep(.ant-tag) { margin: 0; }
  .attribution-drivers { display: flex; flex-direction: column; gap: 2px; color: #66717e; font-size: 11px; line-height: 1.45; }
  .review-dimension-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(220px, 1fr)); gap: 8px; padding: 8px 0; }
  .review-dimension-grid article { min-width: 0; padding: 10px; border: 1px solid #e2e8f0; border-radius: 8px; background: #fff; }
  .review-dimension-grid header { display: flex; align-items: center; gap: 6px; min-width: 0; }
  .review-dimension-grid header strong { overflow: hidden; color: #334155; font-size: 12px; text-overflow: ellipsis; white-space: nowrap; }
  .review-dimension-grid article > div { display: grid; grid-template-columns: repeat(2, 1fr); gap: 5px 10px; margin-top: 8px; color: #7b8490; font-size: 11px; }
  .review-dimension-grid article > div span { display: flex; justify-content: space-between; gap: 6px; }
  .review-dimension-grid footer { display: flex; flex-wrap: wrap; gap: 4px 10px; margin-top: 8px; color: #94a3b8; font-size: 10px; }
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
    .layered-evidence, .comparison-metrics { grid-template-columns: 1fr; }
    .audit-meta-grid, .audit-factor-grid, .audit-detail-grid { grid-template-columns: 1fr; }
    .disposition-flow { grid-template-columns: 1fr; }
    .disposition-flow i { text-align: center; transform: rotate(90deg); }
    .layered-evidence > div { border-right: 0; border-bottom: 1px solid #e4e9ef; }
    .factor-drift-grid { grid-template-columns: 1fr; }
    .manual-review-grid { grid-template-columns: 1fr; }
    .manual-review-exceptions > div { grid-template-columns: 1fr; }
    .attribution-panel > header { flex-direction: column; }
    .trial-summary, .trial-position-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  }
</style>




