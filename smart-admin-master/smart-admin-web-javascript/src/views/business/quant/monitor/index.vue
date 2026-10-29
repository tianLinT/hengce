<template>
  <main class="monitor-page">
    <header class="page-head">
      <div>
        <h1>运行监控</h1>
        <p>每 30 秒自动刷新 · 最后评估 {{ formatTime(overview.riskGate?.evaluatedTime) }}</p>
      </div>
      <div class="head-actions">
        <a-tooltip title="重新评估"><a-button :loading="loading" @click="loadOverview"><ReloadOutlined /></a-button></a-tooltip>
        <a-button v-privilege="'quant:monitor:update'" :loading="healthChecking" @click="checkDataHealth"><DatabaseOutlined />数据巡检</a-button>
        <a-button v-privilege="'quant:monitor:update'" @click="openPolicy"><SettingOutlined />监控参数</a-button>
        <a-dropdown v-privilege="'quant:monitor:update'">
          <a-button><FileTextOutlined />生成报告<DownOutlined /></a-button>
          <template #overlay>
            <a-menu @click="generateReport"><a-menu-item key="WEEKLY">生成本周周报</a-menu-item><a-menu-item key="MONTHLY">生成本月月报</a-menu-item></a-menu>
          </template>
        </a-dropdown>
      </div>
    </header>

    <a-alert v-if="loadError" class="load-error" type="warning" show-icon closable :message="loadError" @close="loadError = ''">
      <template #action><a-button size="small" @click="loadOverview">重新加载</a-button></template>
    </a-alert>

    <section class="duty-console">
      <div class="duty-copy">
        <span>上线值班台</span>
        <h2>{{ dutyMainTitle }}</h2>
        <p>{{ dutyMainDesc }}</p>
      </div>
      <div class="duty-card-grid">
        <div v-for="item in dutyCards" :key="item.label" class="duty-card" :class="'tone-' + item.tone">
          <span>{{ item.label }}</span>
          <strong>{{ item.value }}</strong>
          <small>{{ item.note }}</small>
        </div>
      </div>
      <div class="duty-actions">
        <div class="duty-actions-head"><strong>值班建议</strong><span>{{ dutyActions.length }} 条</span></div>
        <div v-for="item in dutyActions" :key="item" class="duty-action-item">{{ item }}</div>
      </div>
    </section>
    <section class="gate-band" :class="overview.riskGate?.buyAllowed ? 'gate-open' : 'gate-blocked'">
      <div class="gate-icon"><CheckCircleOutlined v-if="overview.riskGate?.buyAllowed" /><StopOutlined v-else /></div>
      <div>
        <span>统一买入门禁</span>
        <strong>{{ overview.riskGate?.buyAllowed ? '允许新增买入' : '暂停新增买入' }}</strong>
        <small>卖出、减仓和清仓始终允许</small>
      </div>
      <a-tag :color="overview.riskGate?.buyAllowed ? 'success' : 'error'">{{ overview.riskGate?.gateStatus || '--' }}</a-tag>
    </section>

    <a-alert v-for="reason in overview.riskGate?.reasons || []" :key="reason.code" class="gate-reason"
      :type="reason.severity === 'CRITICAL' ? 'error' : 'warning'" show-icon :message="reason.message">
      <template #description>{{ typeName(reason.type) }} · {{ reason.code }}</template>
    </a-alert>

    <section class="health-grid">
      <a-card size="small" class="health-item">
        <template #title><DatabaseOutlined />数据</template>
        <strong>{{ formatPct(overview.dataHealth.completeRatioPct) }}</strong>
        <span>完整 {{ overview.dataHealth.completeCount }}/{{ overview.dataHealth.qualityTotalCount }}</span>
        <small>最新 {{ overview.dataHealth.latestQuoteDate || '--' }} · 预期 {{ overview.dataHealth.expectedTradeDate || '--' }}</small>
      </a-card>
      <a-card size="small" class="health-item source-health" :class="sourceStatusClass(primaryDataSource?.status)">
        <template #title><ApiOutlined />数据源</template>
        <strong>{{ sourceStatusName(primaryDataSource?.status) }}</strong>
        <span>{{ primaryDataSource?.sourceName || 'AKShare本地服务' }} · {{ formatLatency(primaryDataSource?.lastLatencyMillis) }}</span>
        <small>{{ sourceHealthText }}</small>
      </a-card>
      <a-card size="small" class="health-item">
        <template #title><SyncOutlined />任务</template>
        <strong>{{ taskStatusName(overview.taskHealth.latestTaskStatus) }}</strong>
        <span>连续失败 {{ overview.taskHealth.consecutiveFailures || 0 }} 次</span>
        <small>{{ overview.taskHealth.latestTaskMessage || '暂无同步任务记录' }}</small>
      </a-card>
      <a-card size="small" class="health-item">
        <template #title><WalletOutlined />模拟账户</template>
        <strong>{{ overview.accountHealth.accountPresent ? formatMoney(overview.accountHealth.totalEquity) : '未开户' }}</strong>
        <span>日收益 {{ signedPct(overview.accountHealth.dailyReturnPct) }} · 回撤 {{ formatPct(overview.accountHealth.maxDrawdownPct) }}</span>
        <small>连续亏损 {{ overview.accountHealth.consecutiveLosses || 0 }} 笔 · 总仓位 {{ formatPct(overview.accountHealth.totalPositionPct) }}</small>
      </a-card>
      <a-card size="small" class="health-item">
        <template #title><DeploymentUnitOutlined />策略</template>
        <strong>{{ activeStrategyCount }} / {{ overview.strategies.length }}</strong>
        <span>运行中 / 已纳管</span>
        <small>{{ overview.industryConcentrationStatus }}</small>
      </a-card>
    </section>
    <section class="data-health-band">
      <div class="section-head">
        <h2>数据健康巡检</h2>
        <span>股票 / ETF / 可转债 / 指数 · 当前分布与最近 7 天趋势</span>
      </div>
      <div class="data-health-types">
        <div v-for="item in dataHealthTypes" :key="item.securityType" class="data-health-type-card" :class="healthTone(item.completeRatioPct)">
          <span>{{ item.securityTypeLabel || item.securityType }}</span>
          <strong>{{ formatPct(item.completeRatioPct) }}</strong>
          <small>完整 {{ item.completeCount || 0 }}/{{ item.totalCount || 0 }} · 未检 {{ item.uncheckedCount || 0 }}</small>
          <em>缺最新 {{ item.missingLatestCount || 0 }} · 异常 {{ item.anomalyCount || 0 }} · 中间缺口 {{ item.middleGapCount || 0 }}</em>
          <p v-if="item.sampleProblemSymbols">样例：{{ item.sampleProblemSymbols }}</p>
        </div>
      </div>
      <a-table size="small" row-key="rowKey" class="data-health-trend-table" :columns="dataHealthTrendColumns" :data-source="dataHealthTrendRows" :pagination="false" :scroll="{ x: 1080 }">
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'completeRatioPct'">
            <a-tag :color="trendAvailabilityColor(record.completeRatioPct)">{{ formatPct(record.completeRatioPct) }}</a-tag>
          </template>
          <template v-else-if="column.dataIndex === 'completeTotal'">
            {{ record.completeCount || 0 }} / {{ record.totalCount || 0 }}
          </template>
          <template v-else-if="column.dataIndex === 'dateRange'">
            {{ record.latestQuoteDate || '--' }} / {{ record.expectedTradeDate || '--' }}
          </template>
        </template>
        <template #emptyText><a-empty description="暂无7天巡检快照，点击右上角“数据巡检”生成今日快照" /></template>
      </a-table>
    </section>

    <section class="ops-band">
      <div class="section-head">
        <h2>应用健康总览</h2>
        <span>服务 / 服务器资源 / JVM / 最近同步</span>
      </div>
      <div class="ops-summary" :class="'ops-' + String(opsHealth.overallStatus || 'UNKNOWN').toLowerCase()">
        <div>
          <span>整体状态</span>
          <strong>{{ opsStatusName(opsHealth.overallStatus) }}</strong>
          <small>检查时间 {{ formatTime(opsHealth.checkedTime) }}</small>
        </div>
        <div :class="{ 'resource-missing': !systemCpuAvailable }">
          <span>服务器 CPU</span>
          <strong>{{ systemCpuText }}</strong>
          <small>{{ systemCpuSubText }}</small>
        </div>
        <div :class="{ 'resource-missing': !systemMemoryAvailable }">
          <span>服务器内存</span>
          <strong>{{ systemMemoryText }}</strong>
          <small>{{ systemMemorySubText }}</small>
        </div>
        <div>
          <span>JVM 内存</span>
          <strong>{{ formatPct(runtimeHealth.usedMemoryPct) }}</strong>
          <small>已用 {{ runtimeHealth.usedMemoryMb || 0 }}MB / 最大 {{ runtimeHealth.maxMemoryMb || 0 }}MB</small>
        </div>
        <div>
          <span>最近同步</span>
          <strong>{{ syncStatusName(syncSummary.syncStatus) }}</strong>
          <small>{{ syncSummary.syncType || '暂无记录' }} · 成功 {{ syncSummary.successCount || 0 }} / 失败 {{ syncSummary.failCount || 0 }} · {{ formatDuration(syncSummary.durationMillis) }}</small>
        </div>
      </div>
      <div class="candidate-observation" :class="'observation-' + String(candidateObservation.status || 'STORAGE_UNAVAILABLE').toLowerCase()">
        <header>
          <div><strong>真实候选观察准备</strong><span>{{ candidateObservation.message || '正在读取观察状态' }}</span></div>
          <a-tag :color="observationStatusColor(candidateObservation.status)">{{ observationStatusName(candidateObservation.status) }}</a-tag>
        </header>
        <div>
          <span>收盘任务<strong>{{ candidateObservation.jobEnabled ? '已启用' : candidateObservation.jobRegistered ? '未启用' : '未注册' }}</strong><small>{{ candidateObservation.triggerValue || '暂无调度' }}</small></span>
          <span>最近执行<strong>{{ candidateObservation.jobRunning ? candidateObservation.runTimedOut ? '执行超时' : '执行中' : candidateObservation.lastRunSuccess == null ? '未执行' : candidateObservation.lastRunSuccess ? '成功' : '失败' }}</strong><small :title="candidateObservation.lastRunResult || ''">{{ candidateObservation.lastRunTime || candidateObservation.lastExecuteTime || '--' }} · {{ candidateObservation.jobRunning ? '已运行 ' + (candidateObservation.runningDurationMinutes || 0) + ' 分钟' : candidateObservation.lastRunResult || '暂无执行记录' }}</small></span>
          <span>最近快照<strong>{{ candidateObservation.latestSnapshotDate || '--' }}</strong><small>{{ candidateObservation.snapshotDayCount || 0 }} 个快照日</small></span>
          <span>快照滞后<strong>{{ candidateObservation.snapshotLagTradingDays || 0 }} 个交易日</strong><small>最新日K {{ candidateObservation.latestTradeDate || '--' }}</small></span>
          <span>股票记录<strong>{{ candidateObservation.stockSnapshotCount || 0 }}</strong><small>最近快照 {{ candidateObservation.latestStockSnapshotCount || 0 }} 条</small></span>
          <span>ETF记录<strong>{{ candidateObservation.etfSnapshotCount || 0 }}</strong><small>最近快照 {{ candidateObservation.latestEtfSnapshotCount || 0 }} 条</small></span>
          <span>两周成熟<strong>{{ candidateObservation.matured10Count || 0 }}</strong><small>完整10日结果</small></span>
          <span>到期未回填<strong>{{ (candidateObservation.pending5Count || 0) + (candidateObservation.pending10Count || 0) + (candidateObservation.pending20Count || 0) }}</strong><small>T+5 {{ candidateObservation.pending5Count || 0 }} · T+10 {{ candidateObservation.pending10Count || 0 }} · T+20 {{ candidateObservation.pending20Count || 0 }}</small></span>
        </div>
      </div>
      <div class="research-forward-health" :class="'research-forward-' + String(researchForwardHealth.status || 'STORAGE_UNAVAILABLE').toLowerCase()">
        <header>
          <div><strong>冻结冠军前向检查</strong><span>{{ researchForwardHealth.message || '正在读取前向检查状态' }}</span></div>
          <a-tag :color="researchForwardStatusColor(researchForwardHealth.status)">{{ researchForwardStatusName(researchForwardHealth.status) }}</a-tag>
        </header>
        <div>
          <span>检查批次<strong>#{{ researchForwardHealth.forwardRunId || '--' }}</strong><small>基线 #{{ researchForwardHealth.baselineValidationRunId || '--' }}</small></span>
          <span>基线结束<strong>{{ researchForwardHealth.baselineEndDate || '--' }}</strong><small>冻结后只看新增样本</small></span>
          <span>观察截止<strong>{{ researchForwardHealth.observationEndDate || '--' }}</strong><small>{{ researchForwardHealth.availableDateCount || 0 }} 个可用日期</small></span>
          <span>检查滞后<strong>{{ researchForwardHealth.lagTradingDays || 0 }} 个交易日</strong><small>最新日K {{ researchForwardHealth.latestTradeDate || '--' }}</small></span>
          <span>当前检查点<strong>{{ researchForwardHealth.checkpointStatus || '--' }}</strong><small>{{ researchForwardHealth.updateTime || '--' }}</small></span>
        </div>
      </div>
      <div class="ops-service-grid">
        <a-card v-for="item in opsServices" :key="item.serviceCode" size="small" class="ops-service" :class="'service-' + String(item.status || 'UNKNOWN').toLowerCase()">
          <template #title>{{ item.serviceName }}</template>
          <a-tag :color="opsStatusColor(item.status)">{{ opsStatusName(item.status) }}</a-tag>
          <span>{{ formatLatency(item.latencyMillis) }}</span>
          <small>{{ item.message || '--' }}</small>
        </a-card>
      </div>
      <a-alert v-for="suggestion in opsHealth.suggestions || []" :key="suggestion" class="ops-suggestion" type="info" show-icon :message="suggestion" />
      <div class="source-trend-head">
        <h3>数据源最近24小时趋势</h3>
        <span>落库统计 · 请求可用率 / 耗时 / 缓存 / 降级</span>
      </div>
      <a-table size="small" row-key="sourceCode" class="source-trend-table" :columns="sourceTrendColumns" :data-source="sourceTrendRows" :pagination="false" :scroll="{ x: 980 }">
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'sourceName'">
            <strong>{{ record.sourceName || record.sourceCode }}</strong>
            <small>{{ record.sourceCode }}</small>
          </template>
          <template v-else-if="column.dataIndex === 'availabilityPct'">
            <a-tag :color="trendAvailabilityColor(record.availabilityPct)">{{ formatPct(record.availabilityPct) }}</a-tag>
          </template>
          <template v-else-if="column.dataIndex === 'requestCount'">
            {{ record.requestCount || 0 }} 次
          </template>
          <template v-else-if="column.dataIndex === 'failure'">
            失败 {{ record.failureCount || 0 }} / 超时 {{ record.timeoutCount || 0 }} / 降级 {{ record.fallbackCount || 0 }}
          </template>
          <template v-else-if="column.dataIndex === 'cache'">
            命中 {{ record.cacheHitCount || 0 }} / 未命中 {{ record.cacheMissCount || 0 }}
          </template>
          <template v-else-if="column.dataIndex === 'latency'">
            平均 {{ formatLatency(record.avgLatencyMillis) }} / 最大 {{ formatLatency(record.maxLatencyMillis) }}
          </template>
          <template v-else-if="column.dataIndex === 'latestStatus'">
            <a-tag :color="opsStatusColor(record.latestStatus)">{{ opsStatusName(record.latestStatus) }}</a-tag>
            <small>{{ formatTime(record.latestBucketTime) }}</small>
          </template>
        </template>
        <template #emptyText><a-empty description="暂无落库趋势数据，请先执行增量 SQL 并等待数据源请求产生" /></template>
      </a-table>

      <div class="diagnostic-head">
        <div>
          <h3>数据源 7/30 天趋势诊断</h3>
          <span>长期可用率用于识别偶发故障与持续性问题，统计生成于 {{ formatTime(dataSourceDiagnostics.generatedTime) }}</span>
        </div>
        <a-segmented v-model:value="diagnosticWindow" :options="diagnosticWindowOptions" />
      </div>
      <div v-if="diagnosticTrendRows.length" class="diagnostic-summary-grid">
        <div v-for="item in diagnosticTrendRows" :key="`${diagnosticWindow}-${item.sourceCode}`" class="diagnostic-summary-item">
          <span>{{ item.sourceName || item.sourceCode }}</span>
          <strong :class="healthTone(item.availabilityPct)">{{ formatPct(item.availabilityPct) }}</strong>
          <small>请求 {{ item.requestCount || 0 }} · 失败 {{ item.failureCount || 0 }} · 超时 {{ item.timeoutCount || 0 }}</small>
          <em>平均 {{ formatLatency(item.avgLatencyMillis) }} · 最大 {{ formatLatency(item.maxLatencyMillis) }} · 降级 {{ item.fallbackCount || 0 }}</em>
        </div>
      </div>
      <a-empty v-else class="diagnostic-empty" description="当前窗口暂无数据源趋势记录" />

      <div class="diagnostic-top-grid">
        <div class="diagnostic-panel">
          <div class="diagnostic-panel-head"><h3>失败原因 Top</h3><span>最近 30 天 · 按稳定类别合并</span></div>
          <a-table size="small" row-key="category" :columns="failureReasonColumns" :data-source="failureReasonRows" :pagination="false" :scroll="{ x: 720 }">
            <template #bodyCell="{ column, record }">
              <template v-if="column.dataIndex === 'categoryLabel'"><a-tag :color="failureCategoryColor(record.category)">{{ record.categoryLabel || record.category }}</a-tag></template>
              <template v-else-if="column.dataIndex === 'failureCount'">{{ record.failureCount || 0 }} 次</template>
              <template v-else-if="column.dataIndex === 'latestTime'">{{ formatTime(record.latestTime) }}</template>
            </template>
            <template #emptyText><a-empty description="最近 30 天暂无失败记录" /></template>
          </a-table>
        </div>
        <div class="diagnostic-panel">
          <div class="diagnostic-panel-head"><h3>最慢操作 Top</h3><span>最近 30 天 · 按平均耗时排序</span></div>
          <a-table size="small" row-key="rowKey" :columns="slowOperationColumns" :data-source="slowOperationRows" :pagination="false" :scroll="{ x: 760 }">
            <template #bodyCell="{ column, record }">
              <template v-if="column.dataIndex === 'sourceName'"><strong>{{ record.sourceName || record.sourceCode }}</strong><small>{{ record.sourceCode }}</small></template>
              <template v-else-if="column.dataIndex === 'operation'">{{ operationName(record.operation) }}</template>
              <template v-else-if="column.dataIndex === 'latency'">平均 {{ formatLatency(record.avgLatencyMillis) }}<small>最大 {{ formatLatency(record.maxLatencyMillis) }}</small></template>
              <template v-else-if="column.dataIndex === 'request'">{{ record.requestCount || 0 }} 次<small>失败 {{ record.failureCount || 0 }} · 超时 {{ record.timeoutCount || 0 }}</small></template>
              <template v-else-if="column.dataIndex === 'latestTime'">{{ formatTime(record.latestTime) }}</template>
            </template>
            <template #emptyText><a-empty description="最近 30 天暂无操作耗时记录" /></template>
          </a-table>
        </div>
      </div>
    </section>
    <section class="sync-dashboard-band">
      <div class="section-head">
        <h2>数据同步任务看板</h2>
        <span>通用、日K、主数据、概念成分与智能研判样本 · 最近任务与异常任务</span>
      </div>
      <div class="sync-dashboard-summary">
        <div>
          <span>最近状态</span>
          <strong>{{ syncStatusName(syncDashboard.latestStatus) }}</strong>
          <small>{{ syncDashboard.latestMessage || '暂无同步任务记录' }}</small>
        </div>
        <div>
          <span>任务结果</span>
          <strong>{{ syncDashboard.successCount || 0 }} / {{ syncDashboard.totalCount || 0 }}</strong>
          <small>成功 / 总数 · 运行 {{ syncDashboard.runningCount || 0 }} · 等待 {{ syncDashboard.waitingCount || 0 }} · 暂停 {{ syncDashboard.pausedCount || 0 }} · 超时 {{ syncDashboard.timeoutCount || 0 }} · 失败 {{ syncDashboard.failedCount || 0 }} · 部分成功 {{ syncDashboard.partialCount || 0 }}</small>
        </div>
        <div>
          <span>标的/请求</span>
          <strong>{{ syncDashboard.totalSuccessCount || 0 }} / {{ syncDashboard.totalRequestCount || 0 }}</strong>
          <small>成功 / 请求 · 失败 {{ syncDashboard.totalFailCount || 0 }} · 平均耗时 {{ formatDuration(syncDashboard.avgDurationMillis) }}</small>
        </div>
        <div>
          <span>最近完成</span>
          <strong>{{ formatTime(syncDashboard.latestFinishTime) }}</strong>
          <small>最长耗时 {{ formatDuration(syncDashboard.maxDurationMillis) }} · 最近开始 {{ formatTime(syncDashboard.latestStartTime) }}</small>
        </div>
      </div>
      <a-table size="small" row-key="rowKey" class="sync-dashboard-table" :columns="syncTaskColumns" :data-source="recentSyncTasks" :pagination="syncTaskPagination" :scroll="{ x: 1260 }">
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'sourceTable'">{{ syncSourceName(record.sourceTable) }}</template>
          <template v-else-if="column.dataIndex === 'taskType'">{{ syncTaskTypeName(record.taskType) }}</template>
          <template v-else-if="column.dataIndex === 'status'"><a-tag :color="syncStatusColor(record.status)" :title="record.rawStatus && record.rawStatus !== record.status ? `原始状态：${record.rawStatus}` : ''">{{ syncStatusName(record.status) }}</a-tag></template>
          <template v-else-if="column.dataIndex === 'progress'">{{ record.successCount || 0 }} 成功 / {{ record.failCount || 0 }} 失败 / {{ record.skippedCount || 0 }} 跳过</template>
          <template v-else-if="column.dataIndex === 'durationMillis'">{{ formatDuration(record.durationMillis) }}</template>
          <template v-else-if="column.dataIndex === 'startTime'">{{ formatTime(record.startTime) }}</template>
          <template v-else-if="column.dataIndex === 'heartbeatTime'">{{ formatTime(record.heartbeatTime) }}</template>
          <template v-else-if="column.dataIndex === 'finishTime'">{{ formatTime(record.finishTime) }}</template>
        </template>
        <template #emptyText><a-empty description="暂无同步任务记录" /></template>
      </a-table>
      <a-alert v-if="failedSyncTasks.length" class="sync-failed-tip" type="warning" show-icon message="存在失败、超时或部分成功的任务，请优先查看当前处理对象与任务说明。" />
      <a-table v-if="failedSyncTasks.length" size="small" row-key="rowKey" class="sync-dashboard-table" :columns="failedSyncTaskColumns" :data-source="failedSyncTasks" :pagination="failedSyncTaskPagination" :scroll="{ x: 1080 }">
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'sourceTable'">{{ syncSourceName(record.sourceTable) }}</template>
          <template v-else-if="column.dataIndex === 'taskType'">{{ syncTaskTypeName(record.taskType) }}</template>
          <template v-else-if="column.dataIndex === 'status'"><a-tag :color="syncStatusColor(record.status)" :title="record.rawStatus && record.rawStatus !== record.status ? `原始状态：${record.rawStatus}` : ''">{{ syncStatusName(record.status) }}</a-tag></template>
          <template v-else-if="column.dataIndex === 'progress'">{{ record.successCount || 0 }} 成功 / {{ record.failCount || 0 }} 失败 / {{ record.skippedCount || 0 }} 跳过</template>
          <template v-else-if="column.dataIndex === 'durationMillis'">{{ formatDuration(record.durationMillis) }}</template>
          <template v-else-if="column.dataIndex === 'startTime'">{{ formatTime(record.startTime) }}</template>
          <template v-else-if="column.dataIndex === 'heartbeatTime'">{{ formatTime(record.heartbeatTime) }}</template>
        </template>
      </a-table>
    </section>
    <section class="drift-band">
      <div class="section-head"><h2>策略漂移</h2><span>模拟盘最近 20 / 60 个交易日</span></div>
      <a-table size="small" row-key="windowTradingDays" :columns="driftColumns" :data-source="driftRows" :pagination="false" :scroll="{ x: 880 }">
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'windowTradingDays'">近 {{ record.windowTradingDays }} 日</template>
          <template v-else-if="column.dataIndex === 'period'">{{ record.startDate || '--' }} 至 {{ record.endDate || '--' }}</template>
          <template v-else-if="['fillRatePct', 'sellWinRatePct', 'returnPct', 'maxDrawdownPct'].includes(column.dataIndex)">{{ formatPct(record[column.dataIndex]) }}</template>
          <template v-else-if="column.dataIndex === 'profitLossRatio'">{{ record.profitLossRatio == null ? '--' : Number(record.profitLossRatio).toFixed(2) }}</template>
        </template>
      </a-table>
    </section>

    <a-tabs v-model:activeKey="activeTab" class="monitor-tabs">
      <a-tab-pane key="alerts" :tab="`告警 ${openAlertCount}`">
        <a-table size="small" row-key="alertId" :loading="loading" :columns="alertColumns" :data-source="overview.alerts" :pagination="{ pageSize: 10 }" :scroll="{ x: 1050 }">
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'severity'"><a-tag :color="severityColor(record.severity)">{{ severityName(record.severity) }}</a-tag></template>
            <template v-else-if="column.dataIndex === 'alertStatus'"><a-badge :status="alertStatusColor(record.alertStatus)" :text="alertStatusName(record.alertStatus)" /></template>
            <template v-else-if="column.dataIndex === 'action'">
              <a-button v-if="record.alertStatus === 'OPEN'" type="link" size="small" v-privilege="'quant:monitor:update'" @click="openAcknowledge(record)">确认</a-button>
              <span v-else>--</span>
            </template>
          </template>
          <template #emptyText><a-empty description="暂无告警" /></template>
        </a-table>
      </a-tab-pane>

      <a-tab-pane key="strategies" tab="策略生命周期">
        <a-table size="small" row-key="lifecycleId" :columns="strategyColumns" :data-source="overview.strategies" :pagination="false" :scroll="{ x: 920 }">
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'strategyScope'">{{ record.strategyScope === 'CUSTOM' ? '自定义策略' : '因子版本' }}</template>
            <template v-else-if="column.dataIndex === 'strategyState'"><a-tag :color="stateColor(record.strategyState)">{{ stateName(record.strategyState) }}</a-tag></template>
            <template v-else-if="column.dataIndex === 'action'">
              <a-button type="link" size="small" :disabled="record.strategyState === 'RETIRED'" v-privilege="'quant:monitor:strategy'" @click="openState(record)">变更状态</a-button>
            </template>
          </template>
        </a-table>
      </a-tab-pane>

      <a-tab-pane key="reports" tab="周报与月报">
        <a-table size="small" row-key="reportId" :columns="reportColumns" :data-source="overview.reports" :pagination="{ pageSize: 10 }">
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'reportType'">{{ record.reportType === 'WEEKLY' ? '周报' : '月报' }}</template>
            <template v-else-if="column.dataIndex === 'overallStatus'"><a-tag :color="record.overallStatus === 'OPEN' ? 'success' : 'error'">{{ record.overallStatus }}</a-tag></template>
          </template>
        </a-table>
      </a-tab-pane>

      <a-tab-pane key="audits" tab="审计记录">
        <a-table size="small" row-key="auditId" :columns="auditColumns" :data-source="overview.audits" :pagination="{ pageSize: 10 }" :scroll="{ x: 900 }" />
      </a-tab-pane>

      <a-tab-pane key="sql-upgrades" tab="SQL 升级记录">
        <a-alert v-if="!sqlUpgradeLedger.storageAvailable" type="warning" show-icon :message="sqlUpgradeLedger.message || 'SQL 升级台账暂不可用'" />
        <a-empty v-else-if="!sqlUpgradeLedger.records.length" description="暂无 SQL 升级执行记录" />
        <a-table v-else size="small" row-key="recordId" :columns="sqlUpgradeColumns" :data-source="sqlUpgradeLedger.records" :pagination="{ pageSize: 10, showSizeChanger: true }" :scroll="{ x: 1180 }">
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'executeStatus'">
              <a-tag :color="sqlUpgradeStatusColor(record.executeStatus)">{{ sqlUpgradeStatusName(record.executeStatus) }}</a-tag>
            </template>
            <template v-else-if="column.dataIndex === 'scriptChecksum'">
              <a-tooltip :title="record.scriptChecksum || '--'"><span class="checksum-text">{{ checksumShort(record.scriptChecksum) }}</span></a-tooltip>
            </template>
            <template v-else-if="column.dataIndex === 'startTime' || column.dataIndex === 'finishTime'">{{ formatTime(record[column.dataIndex]) }}</template>
            <template v-else-if="column.dataIndex === 'durationMillis'">{{ formatDuration(record.durationMillis) }}</template>
          </template>
        </a-table>
      </a-tab-pane>
    </a-tabs>

    <a-drawer :open="policyVisible" width="520" title="监控参数" @close="policyVisible = false">
      <a-form :model="policyForm" :label-col="{ span: 10 }">
        <a-form-item label="数据最多落后交易日"><a-input-number v-model:value="policyForm.maxStaleTradingDays" :min="0" :max="20" /></a-form-item>
        <a-form-item label="最低数据完整率"><a-input-number v-model:value="policyForm.minCompleteRatioPct" :min="0" :max="100" addon-after="%" /></a-form-item>
        <a-form-item label="连续任务失败阈值"><a-input-number v-model:value="policyForm.taskFailureThreshold" :min="1" :max="20" addon-after="次" /></a-form-item>
        <a-form-item label="单日亏损上限"><a-input-number v-model:value="policyForm.maxDailyLossPct" :min="0.01" :max="100" addon-after="%" /></a-form-item>
        <a-form-item label="最大回撤上限"><a-input-number v-model:value="policyForm.maxDrawdownPct" :min="0.01" :max="100" addon-after="%" /></a-form-item>
        <a-form-item label="连续亏损阈值"><a-input-number v-model:value="policyForm.maxConsecutiveLosses" :min="1" :max="100" addon-after="笔" /></a-form-item>
        <a-form-item label="启用统一阈值"><a-switch v-model:checked="policyForm.enabledFlag" /></a-form-item>
        <a-form-item label="修改原因" required><a-textarea v-model:value="policyForm.operationReason" :rows="3" maxlength="500" /></a-form-item>
      </a-form>
      <div class="drawer-footer"><a-button @click="policyVisible = false">取消</a-button><a-button type="primary" :loading="saving" @click="savePolicy">保存</a-button></div>
    </a-drawer>

    <a-modal v-model:open="stateVisible" title="变更策略状态" :confirm-loading="saving" @ok="saveState">
      <a-form :model="stateForm" :label-col="{ span: 6 }">
        <a-form-item label="策略"><strong>{{ stateForm.strategyName }}</strong></a-form-item>
        <a-form-item label="目标状态" required><a-select v-model:value="stateForm.strategyState" :options="stateOptions" /></a-form-item>
        <a-form-item label="变更原因" required><a-textarea v-model:value="stateForm.reason" :rows="3" maxlength="500" /></a-form-item>
      </a-form>
    </a-modal>

    <a-modal v-model:open="ackVisible" title="确认告警" :confirm-loading="saving" @ok="acknowledge">
      <p class="modal-alert-title">{{ ackForm.title }}</p>
      <a-textarea v-model:value="ackForm.note" :rows="3" maxlength="500" placeholder="填写确认说明" />
    </a-modal>
  </main>
</template>

<script setup>
  import { computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, reactive, ref } from 'vue';
  import { message } from 'ant-design-vue';
  import {
    ApiOutlined, CheckCircleOutlined, DatabaseOutlined, DeploymentUnitOutlined, DownOutlined, FileTextOutlined,
    ReloadOutlined, SettingOutlined, StopOutlined, SyncOutlined, WalletOutlined,
  } from '@ant-design/icons-vue';
  import { quantMonitorApi } from '/@/api/business/quant/quant-monitor-api';
  import { smartSentry } from '/@/lib/smart-sentry';

  const emptyOverview = () => ({
    riskGate: { buyAllowed: true, gateStatus: 'OPEN', reasons: [] }, policy: {},
    dataHealth: { staleTradingDays: 0, qualityTotalCount: 0, completeCount: 0, completeRatioPct: 0, typeHealth: [], trend7Days: [] },
    taskHealth: { consecutiveFailures: 0 },
    accountHealth: { accountPresent: false, totalEquity: 0, dailyReturnPct: 0, maxDrawdownPct: 0, consecutiveLosses: 0, totalPositionPct: 0 },
    drift20: { windowTradingDays: 20, orderCount: 0, filledOrderCount: 0, fillRatePct: 0, completedSellCount: 0, sellWinRatePct: 0, returnPct: 0, maxDrawdownPct: 0 },
    drift60: { windowTradingDays: 60, orderCount: 0, filledOrderCount: 0, fillRatePct: 0, completedSellCount: 0, sellWinRatePct: 0, returnPct: 0, maxDrawdownPct: 0 },
    strategies: [], alerts: [], reports: [], audits: [], dataSources: [], industryConcentrationStatus: '',
    dataSourceDiagnostics: { generatedTime: '', trend7Days: [], trend30Days: [], failureReasonTop: [], slowOperationTop: [] },
    opsHealth: { checkedTime: '', overallStatus: 'UNKNOWN', services: [], runtime: {}, latestSync: {}, candidateObservation: {}, researchForward: {}, suggestions: [] },
    syncDashboard: { totalCount: 0, runningCount: 0, successCount: 0, failedCount: 0, partialCount: 0, totalRequestCount: 0, totalSuccessCount: 0, totalFailCount: 0, recentTasks: [], failedTasks: [] },
    sqlUpgradeLedger: { storageAvailable: true, message: '', records: [] },
  });
  const overview = reactive(emptyOverview());
  const loading = ref(false);
  const loadError = ref('');
  const saving = ref(false);
  const healthChecking = ref(false);
  const diagnosticWindow = ref('7d');
  const diagnosticWindowOptions = [{ label: '最近 7 天', value: '7d' }, { label: '最近 30 天', value: '30d' }];
  const activeTab = ref('alerts');
  const policyVisible = ref(false);
  const stateVisible = ref(false);
  const ackVisible = ref(false);
  let pageActive = false;
  let loadRequestVersion = 0;
  let refreshTimer = null;
  const policyForm = reactive({});
  const stateForm = reactive({});
  const ackForm = reactive({});
  const activeStrategyCount = computed(() => overview.strategies.filter((item) => ['PAPER', 'ACTIVE'].includes(item.strategyState)).length);
  const openAlertCount = computed(() => overview.alerts.filter((item) => item.alertStatus !== 'RESOLVED').length);
  const driftRows = computed(() => [overview.drift20, overview.drift60]);
  const primaryDataSource = computed(() => (overview.dataSources || []).find((item) => item.sourceCode === 'AKSHARE') || (overview.dataSources || [])[0]);
  const opsHealth = computed(() => overview.opsHealth || {});
  const opsServices = computed(() => opsHealth.value.services || []);
  const runtimeHealth = computed(() => opsHealth.value.runtime || {});
  const syncSummary = computed(() => opsHealth.value.latestSync || {});
  const candidateObservation = computed(() => opsHealth.value.candidateObservation || {});
  const researchForwardHealth = computed(() => opsHealth.value.researchForward || {});
  const syncDashboard = computed(() => overview.syncDashboard || {});
  const sqlUpgradeLedger = computed(() => overview.sqlUpgradeLedger || { storageAvailable: false, message: 'SQL 升级台账暂无数据', records: [] });
  const recentSyncTasks = computed(() => (syncDashboard.value.recentTasks || []).map((item, index) => ({ ...item, rowKey: `${item.sourceTable || 'SYNC'}-${item.id || index}` })));
  const failedSyncTasks = computed(() => (syncDashboard.value.failedTasks || []).map((item, index) => ({ ...item, rowKey: `${item.sourceTable || 'FAIL'}-${item.id || index}` })));
  const systemMemoryAvailable = computed(() => Number(runtimeHealth.value.systemTotalMemoryMb || 0) > 0);
  const systemCpuAvailable = computed(() => systemMemoryAvailable.value && runtimeHealth.value.systemCpuLoadPct != null && Number.isFinite(Number(runtimeHealth.value.systemCpuLoadPct)));
  const systemMetricSourceText = computed(() => metricSourceName(runtimeHealth.value.systemMetricSource));
  const systemCpuText = computed(() => (systemCpuAvailable.value ? formatPct(runtimeHealth.value.systemCpuLoadPct) : '未采集'));
  const systemCpuSubText = computed(() => (systemCpuAvailable.value
    ? `后端进程 ${formatNullablePct(runtimeHealth.value.processCpuLoadPct)} · ${runtimeHealth.value.availableProcessors || '--'} 核 · ${systemMetricSourceText.value}`
    : `宿主机指标未返回 · JVM ${runtimeHealth.value.availableProcessors || '--'} 核`));
  const systemMemoryText = computed(() => (systemMemoryAvailable.value ? formatPct(runtimeHealth.value.systemUsedMemoryPct) : '未采集'));
  const systemMemorySubText = computed(() => (systemMemoryAvailable.value
    ? `已用 ${runtimeHealth.value.systemUsedMemoryMb || 0}MB / 总计 ${runtimeHealth.value.systemTotalMemoryMb || 0}MB · ${systemMetricSourceText.value}`
    : '当前运行环境未返回宿主机物理内存'));
  const syncTaskPagination = { pageSize: 10, showSizeChanger: true, pageSizeOptions: ['10', '20', '50'], showTotal: (total) => `共 ${total} 条` };
  const failedSyncTaskPagination = { pageSize: 6, showSizeChanger: true, pageSizeOptions: ['6', '10', '20'], showTotal: (total) => `共 ${total} 条` };
  const sourceTrendRows = computed(() => (overview.dataSources || []).map((item) => item.recentTrend).filter(Boolean));
  const dataSourceDiagnostics = computed(() => overview.dataSourceDiagnostics || {});
  const diagnosticTrendRows = computed(() => diagnosticWindow.value === '30d'
    ? (dataSourceDiagnostics.value.trend30Days || []) : (dataSourceDiagnostics.value.trend7Days || []));
  const failureReasonRows = computed(() => dataSourceDiagnostics.value.failureReasonTop || []);
  const slowOperationRows = computed(() => (dataSourceDiagnostics.value.slowOperationTop || [])
    .map((item, index) => ({ ...item, rowKey: `${item.sourceCode || 'SOURCE'}-${item.operation || index}` })));
  const dataHealthTypes = computed(() => overview.dataHealth?.typeHealth || []);
  const dataHealthTrendRows = computed(() => (overview.dataHealth?.trend7Days || []).map((item, index) => ({ ...item, rowKey: `${item.snapshotDate || index}-${item.securityType || 'ALL'}` })));
  const dutyMainTitle = computed(() => overview.riskGate?.buyAllowed && openAlertCount.value === 0 ? '系统可值守' : '需要人工关注');
  const dutyMainDesc = computed(() => overview.riskGate?.buyAllowed ? '新增观察门禁开放，继续关注数据源、同步任务和 PushPlus 触达状态。' : '新增观察已暂停，优先处理门禁原因和数据源健康。');
  const dutyCards = computed(() => [
    { label: '值班状态', value: opsStatusName(opsHealth.value.overallStatus), note: `检查 ${formatTime(opsHealth.value.checkedTime)}`, tone: statusTone(opsHealth.value.overallStatus) },
    { label: '风险门禁', value: overview.riskGate?.buyAllowed ? '新增观察开放' : '新增观察暂停', note: overview.riskGate?.gateStatus || '--', tone: overview.riskGate?.buyAllowed ? 'good' : 'bad' },
    { label: '开放告警', value: `${openAlertCount.value} 条`, note: openAlertCount.value ? '需要确认或跟进' : '暂无待处理告警', tone: openAlertCount.value ? 'warn' : 'good' },
    { label: '数据源', value: sourceStatusName(primaryDataSource.value?.status), note: `${primaryDataSource.value?.sourceName || 'AKShare'} · ${formatLatency(primaryDataSource.value?.lastLatencyMillis)}`, tone: statusTone(primaryDataSource.value?.status) },
    { label: '同步任务', value: syncStatusName(syncDashboard.value.latestStatus), note: syncDashboard.value.latestMessage || '暂无任务异常', tone: syncTone(syncDashboard.value.latestStatus) },
  ]);
  const dutyActions = computed(() => {
    const items = [];
    if (!overview.riskGate?.buyAllowed) {
      (overview.riskGate?.reasons || []).slice(0, 2).forEach((reason) => items.push(`先处理门禁：${reason.message || reason.code}`));
    }
    if (openAlertCount.value) items.push(`处理 ${openAlertCount.value} 条未恢复告警，严重告警优先确认。`);
    if (failedSyncTasks.value.length) items.push(`复查 ${failedSyncTasks.value.length} 个失败、超时或部分成功任务，确认数据源后再决定继续或重跑。`);
    const source = primaryDataSource.value || {};
    if (source.status && source.status !== 'UP') items.push(`数据源 ${source.sourceName || source.sourceCode || 'AKShare'} 当前${sourceStatusName(source.status)}，检查服务或限流。`);
    (opsHealth.value.suggestions || []).slice(0, 2).forEach((suggestion) => items.push(suggestion));
    if (!items.length) items.push('当前无阻断项，保持例行巡检：数据源、同步任务、资源告警、PushPlus。');
    return items.slice(0, 5);
  });
  const sourceHealthText = computed(() => {
    const item = primaryDataSource.value || {};
    const metrics = sourceMetricText(item);
    if (item.lastError) return `${item.lastOperation || '请求'}失败${item.consecutiveFailures ? ' ' + item.consecutiveFailures + '次' : ''}：${item.lastError}${metrics ? ' · ' + metrics : ''}`;
    if (item.lastSuccessTime) return `最近成功 ${formatTime(item.lastSuccessTime)} · ${item.note || '状态正常'}${metrics ? ' · ' + metrics : ''}`;
    return `${item.note || '尚未发起数据源健康检查'}${metrics ? ' · ' + metrics : ''}`;
  });
  const stateOptions = ['TESTING', 'PAPER', 'ACTIVE', 'PAUSED', 'RETIRED'].map((value) => ({ label: stateName(value), value }));

  const alertColumns = [
    { title: '级别', dataIndex: 'severity', width: 90 }, { title: '类型', dataIndex: 'alertType', width: 90, customRender: ({ text }) => typeName(text) },
    { title: '告警内容', dataIndex: 'content', width: 390 }, { title: '状态', dataIndex: 'alertStatus', width: 110 },
    { title: '次数', dataIndex: 'occurrenceCount', width: 70 }, { title: '最近发生', dataIndex: 'lastOccurrenceTime', width: 170 },
    { title: '操作', dataIndex: 'action', width: 80, fixed: 'right' },
  ];
  const strategyColumns = [
    { title: '策略', dataIndex: 'strategyName', width: 220 }, { title: '类型', dataIndex: 'strategyScope', width: 110 },
    { title: '状态', dataIndex: 'strategyState', width: 100 }, { title: '状态原因', dataIndex: 'stateReason' },
    { title: '变更时间', dataIndex: 'stateChangedTime', width: 170 }, { title: '操作', dataIndex: 'action', width: 100, fixed: 'right' },
  ];
  const reportColumns = [
    { title: '类型', dataIndex: 'reportType', width: 80 }, { title: '期间', width: 220, customRender: ({ record }) => `${record.periodStart} 至 ${record.periodEnd}` },
    { title: '门禁状态', dataIndex: 'overallStatus', width: 110 }, { title: '生成时摘要', dataIndex: 'summary' }, { title: '生成时间', dataIndex: 'createTime', width: 170 },
  ];
  const auditColumns = [
    { title: '操作', dataIndex: 'operationType', width: 190 }, { title: '对象', dataIndex: 'targetType', width: 150 },
    { title: '原因', dataIndex: 'operationReason' }, { title: '操作人', dataIndex: 'operatorId', width: 100 }, { title: '时间', dataIndex: 'createTime', width: 170 },
  ];
  const sqlUpgradeColumns = [
    { title: '脚本', dataIndex: 'scriptName', width: 230, ellipsis: true },
    { title: '版本', dataIndex: 'upgradeVersion', width: 120, ellipsis: true },
    { title: '校验值', dataIndex: 'scriptChecksum', width: 135 },
    { title: '状态', dataIndex: 'executeStatus', width: 100 },
    { title: '执行人', dataIndex: 'operatorName', width: 120, ellipsis: true },
    { title: '服务器', dataIndex: 'hostName', width: 140, ellipsis: true },
    { title: '开始', dataIndex: 'startTime', width: 170 },
    { title: '结束', dataIndex: 'finishTime', width: 170 },
    { title: '耗时', dataIndex: 'durationMillis', width: 90 },
    { title: '说明', dataIndex: 'message', ellipsis: true },
  ];
  const syncTaskColumns = [
    { title: '来源', dataIndex: 'sourceTable', width: 125 }, { title: '类型', dataIndex: 'taskType', width: 150 },
    { title: '状态', dataIndex: 'status', width: 110 }, { title: '请求/标的', dataIndex: 'requestCount', width: 95, align: 'right' },
    { title: '已完成', dataIndex: 'completedCount', width: 85, align: 'right' }, { title: '结果', dataIndex: 'progress', width: 190 },
    { title: '当前/失败标的', dataIndex: 'currentSecurity', width: 160 }, { title: '耗时', dataIndex: 'durationMillis', width: 100 },
    { title: '开始', dataIndex: 'startTime', width: 170 }, { title: '最近心跳', dataIndex: 'heartbeatTime', width: 170 }, { title: '完成', dataIndex: 'finishTime', width: 170 },
    { title: '说明', dataIndex: 'message', ellipsis: true },
  ];
  const failedSyncTaskColumns = [
    { title: '来源', dataIndex: 'sourceTable', width: 125 }, { title: '类型', dataIndex: 'taskType', width: 150 },
    { title: '状态', dataIndex: 'status', width: 110 }, { title: '当前/失败标的', dataIndex: 'currentSecurity', width: 170 },
    { title: '结果', dataIndex: 'progress', width: 190 }, { title: '耗时', dataIndex: 'durationMillis', width: 100 },
    { title: '开始', dataIndex: 'startTime', width: 170 }, { title: '最近心跳', dataIndex: 'heartbeatTime', width: 170 }, { title: '说明', dataIndex: 'message', ellipsis: true },
  ];
  const sourceTrendColumns = [
    { title: '数据源', dataIndex: 'sourceName', width: 160 }, { title: '可用率', dataIndex: 'availabilityPct', width: 100, align: 'right' },
    { title: '请求数', dataIndex: 'requestCount', width: 100, align: 'right' }, { title: '失败/超时/降级', dataIndex: 'failure', width: 220 },
    { title: '缓存', dataIndex: 'cache', width: 170 }, { title: '耗时', dataIndex: 'latency', width: 220 },
    { title: '最近状态', dataIndex: 'latestStatus', width: 170 }, { title: '最近错误', dataIndex: 'lastError', ellipsis: true },
  ];
  const failureReasonColumns = [
    { title: '类别', dataIndex: 'categoryLabel', width: 105 }, { title: '次数', dataIndex: 'failureCount', width: 80, align: 'right' },
    { title: '数据源', dataIndex: 'sourceCodes', width: 135 }, { title: '最近发生', dataIndex: 'latestTime', width: 165 },
    { title: '原因样例', dataIndex: 'reasonSample', ellipsis: true },
  ];
  const slowOperationColumns = [
    { title: '数据源', dataIndex: 'sourceName', width: 135 }, { title: '操作', dataIndex: 'operation', width: 145 },
    { title: '耗时', dataIndex: 'latency', width: 165 }, { title: '请求/失败', dataIndex: 'request', width: 150 },
    { title: '最近请求', dataIndex: 'latestTime', width: 165 },
  ];
  const dataHealthTrendColumns = [
    { title: '日期', dataIndex: 'snapshotDate', width: 120 }, { title: '类型', dataIndex: 'securityTypeLabel', width: 110 },
    { title: '完整率', dataIndex: 'completeRatioPct', width: 100, align: 'right' }, { title: '完整/总数', dataIndex: 'completeTotal', width: 120 },
    { title: '缺最新', dataIndex: 'missingLatestCount', width: 90, align: 'right' }, { title: '异常', dataIndex: 'anomalyCount', width: 90, align: 'right' },
    { title: '未检查', dataIndex: 'uncheckedCount', width: 90, align: 'right' }, { title: '最新/预期', dataIndex: 'dateRange', width: 190 },
    { title: '问题样例', dataIndex: 'sampleProblemSymbols', ellipsis: true },
  ];
  const driftColumns = [
    { title: '窗口', dataIndex: 'windowTradingDays', width: 90 }, { title: '期间', dataIndex: 'period', width: 220 },
    { title: '订单', dataIndex: 'orderCount', width: 80, align: 'right' }, { title: '已成交', dataIndex: 'filledOrderCount', width: 80, align: 'right' },
    { title: '成交率', dataIndex: 'fillRatePct', width: 90, align: 'right' }, { title: '完成卖出', dataIndex: 'completedSellCount', width: 90, align: 'right' },
    { title: '卖出胜率', dataIndex: 'sellWinRatePct', width: 95, align: 'right' }, { title: '盈亏比', dataIndex: 'profitLossRatio', width: 85, align: 'right' },
    { title: '窗口收益', dataIndex: 'returnPct', width: 95, align: 'right' }, { title: '最大回撤', dataIndex: 'maxDrawdownPct', width: 95, align: 'right' },
  ];

  async function loadOverview() {
    const requestVersion = ++loadRequestVersion;
    loading.value = true;
    loadError.value = '';
    try {
      const data = (await quantMonitorApi.overview()).data;
      if (requestVersion !== loadRequestVersion) return;
      applyOverview(data);
    } catch (error) {
      if (requestVersion !== loadRequestVersion) return;
      loadError.value = '运行监控加载失败，已保留上次成功的健康状态。';
      smartSentry.captureError(error);
    } finally {
      if (requestVersion === loadRequestVersion) loading.value = false;
    }
  }
  function scheduleAutoRefresh() {
    stopAutoRefresh();
    if (!pageActive) return;
    refreshTimer = window.setTimeout(async () => {
      if (!pageActive) return;
      await loadOverview();
      scheduleAutoRefresh();
    }, 30000);
  }
  function stopAutoRefresh() {
    if (refreshTimer) window.clearTimeout(refreshTimer);
    refreshTimer = null;
  }
  function applyOverview(data) { Object.assign(overview, emptyOverview(), data || {}); }
  function openPolicy() { Object.assign(policyForm, overview.policy, { operationReason: '' }); policyVisible.value = true; }
  async function savePolicy() {
    if (!policyForm.operationReason?.trim()) return message.warning('请填写修改原因');
    saving.value = true;
    try { applyOverview((await quantMonitorApi.savePolicy({ ...policyForm, operationReason: policyForm.operationReason.trim() })).data); policyVisible.value = false; message.success('监控参数已保存并重新评估'); }
    finally { saving.value = false; }
  }
  function openState(record) { Object.assign(stateForm, { strategyScope: record.strategyScope, strategyRefId: record.strategyRefId, strategyName: record.strategyName, strategyState: record.strategyState, reason: '' }); stateVisible.value = true; }
  async function saveState() {
    if (!stateForm.reason?.trim()) return message.warning('请填写状态变更原因');
    saving.value = true;
    try { applyOverview((await quantMonitorApi.changeStrategyState({ ...stateForm, reason: stateForm.reason.trim() })).data); stateVisible.value = false; message.success('策略状态已变更'); }
    finally { saving.value = false; }
  }
  function openAcknowledge(record) { Object.assign(ackForm, { alertId: record.alertId, title: record.content, note: '' }); ackVisible.value = true; }
  async function acknowledge() {
    if (!ackForm.note?.trim()) return message.warning('请填写确认说明');
    saving.value = true;
    try { applyOverview((await quantMonitorApi.acknowledgeAlert({ alertId: ackForm.alertId, note: ackForm.note.trim() })).data); ackVisible.value = false; message.success('告警已确认'); }
    finally { saving.value = false; }
  }
  async function generateReport({ key }) { applyOverview((await quantMonitorApi.generateReport({ reportType: key })).data); activeTab.value = 'reports'; message.success(key === 'WEEKLY' ? '周报快照已生成' : '月报快照已生成'); }
  async function checkDataHealth() {
    healthChecking.value = true;
    try { const result = await quantMonitorApi.checkDataHealth(); message.success(result?.msg || result?.data || '数据健康巡检完成'); await loadOverview(); }
    finally { healthChecking.value = false; }
  }

  function statusTone(value) {
    return ({ UP: 'good', SUCCESS: 'good', DOWN: 'bad', CIRCUIT_OPEN: 'bad', FAILED: 'bad', DEGRADED: 'warn', HALF_OPEN: 'info', RUNNING: 'info', DISABLED: 'muted', UNKNOWN: 'muted' })[value] || 'muted';
  }
  function syncTone(value) {
    return ({ SUCCESS: 'good', RUNNING: 'info', WAITING: 'muted', PAUSED: 'warn', PARTIAL_SUCCESS: 'warn', TIMEOUT: 'bad', FAILED: 'bad', UNKNOWN: 'muted' })[value] || 'muted';
  }
  function sourceMetricText(item = {}) {
    const request = Number(item.requestCount || 0);
    if (!request) return '';
    const trend = item.recentTrend;
    const trendText = trend ? ` · 24小时可用 ${formatPct(trend.availabilityPct)} · 请求 ${trend.requestCount || 0} 次` : '';
    return `请求 ${request} 次 · 平均 ${formatLatency(item.avgLatencyMillis)} · 最长 ${formatLatency(item.maxLatencyMillis)} · 缓存命中 ${formatPct(item.cacheHitRatioPct)} · 超时 ${item.timeoutCount || 0} · 降级 ${item.fallbackCount || 0}${trendText}`;
  }
  function formatTime(value) { return value ? String(value).replace('T', ' ') : '--'; }
  function formatPct(value) { return `${Number(value || 0).toFixed(2)}%`; }
  function formatNullablePct(value) { return value == null ? '--' : formatPct(value); }
  function metricSourceName(value) {
    return ({ LINUX_PROC: '来源 Linux /proc', JVM_OS_MXBEAN: '来源 JVM', JVM_FALLBACK: '来源 JVM 兜底' })[value] || '来源自动识别';
  }
  function signedPct(value) { const number = Number(value || 0); return `${number > 0 ? '+' : ''}${number.toFixed(2)}%`; }
  function formatMoney(value) { return `¥${Number(value || 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`; }
  function typeName(value) { return ({ DATA: '数据', TASK: '任务', ACCOUNT: '账户', STRATEGY: '策略' })[value] || value || '--'; }
  function severityName(value) { return ({ INFO: '提示', WARNING: '警告', CRITICAL: '严重' })[value] || value; }
  function severityColor(value) { return ({ INFO: 'blue', WARNING: 'orange', CRITICAL: 'red' })[value] || 'default'; }
  function alertStatusName(value) { return ({ OPEN: '待确认', ACKNOWLEDGED: '已确认', RESOLVED: '已恢复' })[value] || value; }
  function alertStatusColor(value) { return ({ OPEN: 'error', ACKNOWLEDGED: 'warning', RESOLVED: 'success' })[value] || 'default'; }
  function stateName(value) { return ({ TESTING: '测试中', PAPER: '模拟验证', ACTIVE: '运行中', PAUSED: '已暂停', RETIRED: '已停用' })[value] || value; }
  function stateColor(value) { return ({ TESTING: 'blue', PAPER: 'cyan', ACTIVE: 'green', PAUSED: 'orange', RETIRED: 'default' })[value] || 'default'; }
  function taskStatusName(value) { return ({ WAITING: '等待中', RUNNING: '执行中', SUCCESS: '成功', PARTIAL_SUCCESS: '部分成功', PAUSED: '已暂停', FAILED: '失败', TIMEOUT: '已超时', UNKNOWN: '未知' })[value] || '暂无任务'; }
  function sourceStatusName(value) { return ({ UP: '正常', DOWN: '异常', CIRCUIT_OPEN: '熔断中', HALF_OPEN: '恢复探测', DISABLED: '未启用', UNKNOWN: '未知' })[value] || value || '未知'; }
  function sourceStatusClass(value) { return ({ UP: 'source-up', DOWN: 'source-down', CIRCUIT_OPEN: 'source-circuit', HALF_OPEN: 'source-half-open', DISABLED: 'source-disabled' })[value] || 'source-unknown'; }
  function formatLatency(value) { return value == null ? '--ms' : `${Number(value).toFixed(0)}ms`; }
  function operationName(value) { return ({ HEALTH: '健康探测', SNAPSHOT: '实时快照', KLINE: 'K线同步', INSIGHT: '看盘研究', SECURITY_LIST: '标的主数据', INDEX: '指数数据', CONFIG: '配置检查', UNKNOWN: '未分类操作' })[value] || value || '未分类操作'; }
  function failureCategoryColor(value) { return ({ RATE_LIMIT: 'orange', TIMEOUT: 'gold', EMPTY_DATA: 'blue', SCHEMA_CHANGED: 'purple', NO_COVERAGE: 'default', UNAVAILABLE: 'red', DISABLED: 'default', CIRCUIT_OPEN: 'volcano', UNKNOWN: 'default' })[value] || 'default'; }
  function opsStatusName(value) { return ({ UP: '正常', DOWN: '异常', CIRCUIT_OPEN: '熔断中', HALF_OPEN: '恢复探测', DEGRADED: '需关注', DISABLED: '未启用', UNKNOWN: '未知' })[value] || value || '未知'; }
  function opsStatusColor(value) { return ({ UP: 'success', DOWN: 'error', CIRCUIT_OPEN: 'error', HALF_OPEN: 'processing', DEGRADED: 'warning', DISABLED: 'default', UNKNOWN: 'default' })[value] || 'default'; }
  function observationStatusName(value) { return ({ READY: '观察已启动', WAITING_SNAPSHOT: '等待首个快照', JOB_RUNNING: '任务执行中', JOB_TIMEOUT: '任务执行超时', JOB_FAILED: '最近执行失败', SNAPSHOT_STALE: '快照已滞后', CANDIDATE_COUNT_ABNORMAL: '候选数量异常', OUTCOME_BACKLOG: '结果待回填', JOB_DISABLED: '任务未启用', JOB_MISSING: '任务未注册', STORAGE_UNAVAILABLE: '状态不可用' })[value] || '状态未知'; }
  function observationStatusColor(value) { return ({ READY: 'success', WAITING_SNAPSHOT: 'processing', JOB_RUNNING: 'processing', JOB_TIMEOUT: 'error', JOB_FAILED: 'error', SNAPSHOT_STALE: 'error', CANDIDATE_COUNT_ABNORMAL: 'warning', OUTCOME_BACKLOG: 'warning', JOB_DISABLED: 'warning', JOB_MISSING: 'error', STORAGE_UNAVAILABLE: 'error' })[value] || 'default'; }
  function researchForwardStatusName(value) { return ({ CURRENT: '检查已同步', STALE: '检查已滞后', NOT_STARTED: '尚未检查', STORAGE_UNAVAILABLE: '状态不可用' })[value] || '状态未知'; }
  function researchForwardStatusColor(value) { return ({ CURRENT: 'success', STALE: 'error', NOT_STARTED: 'warning', STORAGE_UNAVAILABLE: 'error' })[value] || 'default'; }
  function trendAvailabilityColor(value) { const number = Number(value || 0); if (number >= 99) return 'success'; if (number >= 95) return 'warning'; return 'error'; }
  function healthTone(value) { const number = Number(value || 0); if (number >= 95) return 'health-ok'; if (number >= 80) return 'health-warn'; return 'health-bad'; }
  function syncStatusName(value) { return ({ WAITING: '等待中', RUNNING: '执行中', SUCCESS: '成功', PARTIAL_SUCCESS: '部分成功', PAUSED: '已暂停', FAILED: '失败', TIMEOUT: '已超时', UNKNOWN: '未知' })[value] || value || '暂无记录'; }
  function syncStatusColor(value) { return ({ WAITING: 'default', RUNNING: 'processing', SUCCESS: 'success', PARTIAL_SUCCESS: 'warning', PAUSED: 'warning', FAILED: 'error', TIMEOUT: 'error', UNKNOWN: 'default' })[value] || 'default'; }
  function sqlUpgradeStatusName(value) { return ({ RUNNING: '执行中', SUCCESS: '成功', FAILED: '失败', SKIPPED: '已跳过' })[value] || value || '未知'; }
  function sqlUpgradeStatusColor(value) { return ({ RUNNING: 'processing', SUCCESS: 'success', FAILED: 'error', SKIPPED: 'default' })[value] || 'default'; }
  function checksumShort(value) { const text = String(value || ''); return text.length > 16 ? `${text.slice(0, 8)}...${text.slice(-6)}` : (text || '--'); }
  function syncSourceName(value) { return ({ SYNC_RECORD: '通用同步', KLINE_TASK: '日K同步', SECURITY_TASK: '标的主数据', CONCEPT_TASK: '概念成分', PATTERN_SAMPLE_TASK: '研判样本' })[value] || value || '--'; }
  function syncTaskTypeName(value) { return ({ CLOSE_CONFIRMATION: '收盘确认', CANDIDATE_FORWARD_FILL: '候选前向回填' })[value] || value || '--'; }
  function formatDuration(value) { if (value == null) return '--'; const seconds = Math.round(Number(value) / 1000); if (seconds < 60) return seconds + '秒'; return Math.floor(seconds / 60) + '分' + String(seconds % 60).padStart(2, '0') + '秒'; }
  function deactivatePage() { pageActive = false; loadRequestVersion += 1; loading.value = false; stopAutoRefresh(); }
  onMounted(() => { pageActive = true; loadOverview().finally(scheduleAutoRefresh); });
  onActivated(() => { if (!pageActive) { pageActive = true; loadOverview().finally(scheduleAutoRefresh); } });
  onDeactivated(deactivatePage);
  onBeforeUnmount(deactivatePage);
</script>

<style scoped lang="less">
  .monitor-page { min-height: 100%; padding: 18px 20px 28px; background: #f5f7f9; color: #1f2329; }
  .page-head { display: flex; align-items: center; justify-content: space-between; gap: 16px; margin-bottom: 14px; }
  .load-error { margin-bottom: 14px; }
  .page-head h1 { margin: 0; font-size: 24px; line-height: 1.35; letter-spacing: 0; }
  .page-head p { margin: 3px 0 0; color: #707780; font-size: 13px; }
  .head-actions { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
  .duty-console { display: grid; grid-template-columns: minmax(260px, 0.9fr) minmax(420px, 1.45fr) minmax(260px, 0.9fr); gap: 14px; margin-bottom: 14px; }
  .duty-copy { min-height: 148px; padding: 22px; border-radius: 16px; background: linear-gradient(135deg, #1f2937 0%, #394150 58%, #b42330 100%); color: #fff; box-shadow: 0 14px 34px rgba(31, 41, 55, .14); }
  .duty-copy span { color: rgba(255,255,255,.72); font-size: 13px; }
  .duty-copy h2 { margin: 8px 0 6px; color: #fff; font-size: 25px; }
  .duty-copy p { margin: 0; color: rgba(255,255,255,.76); line-height: 1.65; }
  .duty-card-grid { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 10px; }
  .duty-card { min-height: 148px; padding: 16px 14px; border: 1px solid #e5eaf0; border-radius: 14px; background: #fff; display: flex; flex-direction: column; justify-content: center; gap: 7px; box-shadow: 0 8px 22px rgba(31,41,55,.04); }
  .duty-card span, .duty-card small { color: #707780; }
  .duty-card strong { font-size: 18px; line-height: 1.25; }
  .tone-good { border-top: 4px solid #168f63; }
  .tone-warn { border-top: 4px solid #faad14; }
  .tone-bad { border-top: 4px solid #cf1322; }
  .tone-info { border-top: 4px solid #1677ff; }
  .tone-muted { border-top: 4px solid #b8c0ca; }
  .duty-actions { min-height: 148px; padding: 16px; border: 1px solid #e5eaf0; border-radius: 14px; background: #fff; box-shadow: 0 8px 22px rgba(31,41,55,.04); }
  .duty-actions-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 10px; }
  .duty-actions-head span { color: #8a929b; font-size: 12px; }
  .duty-action-item { padding: 9px 10px; border-radius: 10px; background: #f7f9fb; color: #424852; font-size: 12px; line-height: 1.45; }
  .duty-action-item + .duty-action-item { margin-top: 8px; }  .gate-band { min-height: 96px; display: flex; align-items: center; gap: 16px; padding: 18px 22px; border: 1px solid; background: #fff; }
  .gate-open { border-color: #a7d8c2; box-shadow: inset 4px 0 #168f63; }
  .gate-blocked { border-color: #efb1b5; box-shadow: inset 4px 0 #cf1322; }
  .gate-icon { width: 44px; height: 44px; display: grid; place-items: center; font-size: 29px; color: #168f63; }
  .gate-blocked .gate-icon { color: #cf1322; }
  .gate-band > div:nth-child(2) { min-width: 0; display: flex; flex: 1; flex-direction: column; }
  .gate-band span, .gate-band small { color: #707780; }
  .gate-band strong { margin: 2px 0; font-size: 21px; letter-spacing: 0; }
  .gate-reason { margin-top: 10px; }
  .health-grid { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 12px; margin: 14px 0; }
  .health-item { min-width: 0; border-radius: 6px; }
  .health-item :deep(.ant-card-head-title) { display: flex; align-items: center; gap: 7px; font-size: 14px; }
  .health-item :deep(.ant-card-body) { min-height: 118px; display: flex; flex-direction: column; gap: 5px; }
  .health-item strong { font-size: 20px; letter-spacing: 0; }
  .health-item span { color: #424852; }
  .health-item small { margin-top: auto; color: #707780; line-height: 1.45; overflow-wrap: anywhere; }
  .source-health { border-top: 3px solid #8c8c8c; }
  .source-up { border-top-color: #168f63; }
  .source-down { border-top-color: #cf1322; }
  .source-disabled { border-top-color: #8c8c8c; }
  .source-circuit { border-top-color: #fa541c; }
  .source-half-open { border-top-color: #1677ff; }
  .data-health-band { margin-bottom: 14px; padding: 14px 16px 16px; border: 1px solid #e4e7eb; background: #fff; }
  .data-health-types { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 12px; margin-bottom: 12px; }
  .data-health-type-card { min-height: 136px; padding: 14px 16px; border: 1px solid #edf0f5; border-top: 4px solid #b8c0ca; border-radius: 12px; background: #f8fafc; display: flex; flex-direction: column; gap: 5px; }
  .data-health-type-card span { color: #707780; }
  .data-health-type-card strong { font-size: 24px; line-height: 1.2; }
  .data-health-type-card small, .data-health-type-card em, .data-health-type-card p { color: #707780; font-size: 12px; line-height: 1.45; font-style: normal; }
  .data-health-type-card p { margin: 2px 0 0; overflow-wrap: anywhere; }
  .data-health-type-card.health-ok { border-top-color: #168f63; background: #f6ffed; }
  .data-health-type-card.health-warn { border-top-color: #faad14; background: #fffbe6; }
  .data-health-type-card.health-bad { border-top-color: #cf1322; background: #fff2f0; }
  .data-health-trend-table { margin-top: 8px; }  .ops-band { margin-bottom: 14px; padding: 14px 16px 16px; border: 1px solid #e4e7eb; background: #fff; }
  .ops-summary { display: grid; grid-template-columns: 1.05fr repeat(4, minmax(0, 1fr)); gap: 12px; margin-bottom: 12px; }
  .ops-summary > div { min-height: 92px; padding: 14px 16px; border: 1px solid #edf0f5; background: #f8fafc; display: flex; flex-direction: column; gap: 4px; }
  .ops-summary span, .ops-summary small { color: #707780; }
  .ops-summary strong { font-size: 22px; line-height: 1.25; }
  .ops-summary .resource-missing { border-color: #e5e7eb; background: #f6f8fa; }
  .ops-summary .resource-missing strong { color: #8a929b; }
  .ops-up > div:first-child { border-color: #b7ebc6; background: #f6ffed; }
  .ops-degraded > div:first-child { border-color: #ffe58f; background: #fffbe6; }
  .ops-down > div:first-child { border-color: #ffccc7; background: #fff2f0; }
  .ops-service-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; }
  .candidate-observation { margin-bottom: 12px; padding: 13px 14px; border: 1px solid #e5eaf0; border-left: 4px solid #8b95a3; background: #fafbfc; }
  .candidate-observation > header { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; }
  .candidate-observation > header > div { min-width: 0; display: flex; flex-direction: column; gap: 3px; }
  .candidate-observation > header span, .candidate-observation small { color: #707780; font-size: 12px; }
  .candidate-observation > div { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 8px; margin-top: 10px; }
  .candidate-observation > div > span { min-width: 0; padding: 9px 10px; background: #fff; color: #707780; font-size: 11px; }
  .candidate-observation > div strong, .candidate-observation > div small { display: block; margin-top: 3px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .candidate-observation > div strong { color: #263142; font-size: 16px; }
  .observation-ready { border-left-color: #168f63; background: #f8fffb; }
  .observation-waiting_snapshot { border-left-color: #1677ff; background: #f7fbff; }
  .observation-job_disabled, .observation-job_missing, .observation-storage_unavailable { border-left-color: #d46b08; background: #fffbf5; }
  .observation-job_failed { border-left-color: #cf1322; background: #fff2f0; }
  .observation-job_running { border-left-color: #1677ff; background: #f7fbff; }
  .observation-job_timeout { border-left-color: #cf1322; background: #fff2f0; }
  .observation-snapshot_stale { border-left-color: #cf1322; background: #fff2f0; }
  .observation-candidate_count_abnormal { border-left-color: #d46b08; background: #fffbe6; }
  .observation-outcome_backlog { border-left-color: #d46b08; background: #fffbe6; }
  .research-forward-health { margin-bottom: 12px; padding: 13px 14px; border: 1px solid #e5eaf0; border-left: 4px solid #8b95a3; background: #fafbfc; }
  .research-forward-health > header { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; }
  .research-forward-health > header > div { min-width: 0; display: flex; flex-direction: column; gap: 3px; }
  .research-forward-health > header span, .research-forward-health small { color: #707780; font-size: 12px; }
  .research-forward-health > div { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 8px; margin-top: 10px; }
  .research-forward-health > div > span { min-width: 0; padding: 9px 10px; background: #fff; color: #707780; font-size: 11px; }
  .research-forward-health > div strong, .research-forward-health > div small { display: block; margin-top: 3px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .research-forward-health > div strong { color: #263142; font-size: 16px; }
  .research-forward-current { border-left-color: #168f63; background: #f8fffb; }
  .research-forward-stale, .research-forward-storage_unavailable { border-left-color: #cf1322; background: #fff2f0; }
  .research-forward-not_started { border-left-color: #d46b08; background: #fffbe6; }
  .ops-service { border-top: 3px solid #d9d9d9; }
  .ops-service :deep(.ant-card-head-title) { font-size: 14px; }
  .ops-service :deep(.ant-card-body) { min-height: 92px; display: flex; flex-direction: column; gap: 6px; }
  .ops-service small { color: #707780; line-height: 1.45; overflow-wrap: anywhere; }
  .service-up { border-top-color: #52c41a; }
  .service-down { border-top-color: #ff4d4f; }
  .service-degraded { border-top-color: #faad14; }
  .ops-suggestion { margin-top: 10px; }
  .source-trend-head { display: flex; align-items: baseline; justify-content: space-between; gap: 12px; margin: 14px 0 8px; }
  .source-trend-head h3 { margin: 0; font-size: 15px; }
  .source-trend-head span { color: #707780; font-size: 12px; }
  .source-trend-table :deep(td small) { display: block; margin-top: 3px; color: #707780; }
  .diagnostic-head { display: flex; align-items: center; justify-content: space-between; gap: 14px; margin: 18px 0 10px; padding-top: 16px; border-top: 1px solid #edf0f3; }
  .diagnostic-head h3, .diagnostic-panel-head h3 { margin: 0; font-size: 15px; }
  .diagnostic-head span, .diagnostic-panel-head span { color: #707780; font-size: 12px; }
  .diagnostic-summary-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 10px; }
  .diagnostic-summary-item { min-width: 0; min-height: 112px; padding: 13px 14px; border: 1px solid #e7ebef; border-left: 4px solid #8b95a3; border-radius: 6px; background: #fafbfc; display: flex; flex-direction: column; gap: 5px; }
  .diagnostic-summary-item > span, .diagnostic-summary-item small, .diagnostic-summary-item em { overflow: hidden; color: #707780; font-size: 12px; font-style: normal; text-overflow: ellipsis; white-space: nowrap; }
  .diagnostic-summary-item strong { font-size: 22px; line-height: 1.2; }
  .diagnostic-summary-item strong.health-ok { color: #168f63; }
  .diagnostic-summary-item strong.health-warn { color: #ad6800; }
  .diagnostic-summary-item strong.health-bad { color: #cf1322; }
  .diagnostic-empty { padding: 18px 0 6px; }
  .diagnostic-top-grid { display: grid; grid-template-columns: minmax(0, .9fr) minmax(0, 1.1fr); gap: 12px; margin-top: 12px; }
  .diagnostic-panel { min-width: 0; padding: 12px; border: 1px solid #e7ebef; border-radius: 6px; background: #fafbfc; }
  .diagnostic-panel-head { display: flex; align-items: baseline; justify-content: space-between; gap: 10px; margin-bottom: 8px; }
  .diagnostic-panel :deep(td small) { display: block; margin-top: 2px; color: #707780; }
  .sync-dashboard-band { margin-bottom: 14px; padding: 14px 16px 16px; border: 1px solid #e4e7eb; background: #fff; }
  .sync-dashboard-summary { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; margin-bottom: 12px; }
  .sync-dashboard-summary > div { min-height: 92px; padding: 14px 16px; border: 1px solid #edf0f5; background: #f8fafc; display: flex; flex-direction: column; gap: 4px; }
  .sync-dashboard-summary span, .sync-dashboard-summary small { color: #707780; }
  .sync-dashboard-summary strong { font-size: 20px; line-height: 1.3; overflow-wrap: anywhere; }
  .sync-dashboard-table { margin-top: 10px; }
  .sync-failed-tip { margin: 12px 0 0; }
  .monitor-tabs { padding: 0 16px 16px; border: 1px solid #e4e7eb; background: #fff; }
  .drift-band { margin-bottom: 14px; padding: 14px 16px 16px; border: 1px solid #e4e7eb; background: #fff; }
  .section-head { display: flex; align-items: baseline; justify-content: space-between; gap: 12px; margin-bottom: 10px; }
  .section-head h2 { margin: 0; font-size: 16px; letter-spacing: 0; }
  .section-head span { color: #707780; font-size: 12px; }
  .drawer-footer { position: absolute; right: 0; bottom: 0; width: 100%; display: flex; justify-content: flex-end; gap: 8px; padding: 10px 16px; border-top: 1px solid #e9e9e9; background: #fff; }
  .modal-alert-title { padding: 10px 12px; border-left: 3px solid #d46b08; background: #fff7e6; overflow-wrap: anywhere; }
  @media (max-width: 1500px) { .duty-console { grid-template-columns: 1fr; } .duty-card-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); } }
  @media (max-width: 1300px) { .health-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); } .diagnostic-summary-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } .data-health-types { grid-template-columns: repeat(3, minmax(0, 1fr)); } .ops-summary { grid-template-columns: repeat(2, minmax(0, 1fr)); } .ops-service-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } .candidate-observation > div, .research-forward-health > div { grid-template-columns: repeat(3, minmax(0, 1fr)); } .sync-dashboard-summary { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
  @media (max-width: 1100px) { .health-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } .diagnostic-top-grid { grid-template-columns: 1fr; } .data-health-types { grid-template-columns: repeat(2, minmax(0, 1fr)); } .ops-summary { grid-template-columns: 1fr; } }
  @media (max-width: 720px) {
    .duty-card-grid { grid-template-columns: 1fr; }
    .monitor-page { padding: 12px; }
    .page-head { align-items: flex-start; flex-direction: column; }
    .head-actions { width: 100%; }
    .gate-band { align-items: flex-start; padding: 16px; }
    .health-grid { grid-template-columns: 1fr; }
    .data-health-types { grid-template-columns: 1fr; }
    .diagnostic-head { align-items: flex-start; flex-direction: column; }
    .diagnostic-summary-grid { grid-template-columns: 1fr; }
    .ops-service-grid { grid-template-columns: 1fr; }
    .candidate-observation > div, .research-forward-health > div { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .sync-dashboard-summary { grid-template-columns: 1fr; }
    .monitor-tabs { padding: 0 10px 10px; }
  }
</style>
