<template>
  <a-form class="smart-query-form security-query-panel quant-card">
    <a-row class="smart-query-form-row">
      <a-form-item label="标的" class="smart-query-form-item">
        <a-input v-model:value="queryForm.searchWord" allow-clear placeholder="代码或名称" style="width: 220px" @pressEnter="search" />
      </a-form-item>
      <a-form-item label="类型" class="smart-query-form-item">
        <a-select v-model:value="queryForm.securityType" allow-clear :options="SECURITY_FILTER_OPTIONS" style="width: 120px" />
      </a-form-item>
      <a-form-item label="市场" class="smart-query-form-item">
        <a-select v-model:value="queryForm.market" allow-clear :options="MARKET_OPTIONS" style="width: 120px" />
      </a-form-item>
      <a-form-item label="行业" class="smart-query-form-item">
        <a-input v-model:value="queryForm.industryName" allow-clear placeholder="如：化工/银行" style="width: 140px" @pressEnter="search" />
      </a-form-item>
      <a-form-item label="概念筛选" class="smart-query-form-item">
        <a-input v-model:value="queryForm.conceptKeyword" allow-clear placeholder="PCB/存储芯片" style="width: 165px" @pressEnter="search" />
      </a-form-item>
      <a-form-item label="风格" class="smart-query-form-item">
        <a-select v-model:value="queryForm.styleTag" allow-clear :options="STYLE_TAG_OPTIONS" style="width: 140px" />
      </a-form-item>
      <a-form-item label="数据质量" class="smart-query-form-item">
        <a-select v-model:value="queryForm.qualityStatus" allow-clear :options="QUALITY_STATUS_OPTIONS" style="width: 150px" />
      </a-form-item>
      <a-form-item label="历史标的" class="smart-query-form-item inactive-filter-item">
        <a-switch v-model:checked="queryForm.includeInactive" checked-children="显示" un-checked-children="隐藏" @change="search" />
        <span>停牌/退市</span>
      </a-form-item>
      <a-form-item class="smart-query-form-item">
        <a-button type="primary" @click="search"><template #icon><SearchOutlined /></template>查询</a-button>
        <a-button class="ml8" @click="selectMainBoardStocks">主板股票</a-button>
        <a-button class="ml8" @click="reset"><template #icon><ReloadOutlined /></template>重置</a-button>
      </a-form-item>
    </a-row>
  </a-form>

  <a-card class="security-center-card quant-card" size="small" :bordered="false">
    <div v-if="coverage.totalCount" class="coverage-panel">
      <div class="coverage-main">
        <span>主数据完整覆盖率</span>
        <strong>{{ coverage.coveragePct || 0 }}%</strong>
        <em>完整 {{ coverage.availableCount }}，部分 {{ coverage.partialCount }}，待补齐 {{ coverage.pendingCount }}；有效行业 {{ coverage.industryCoveredCount || 0 }}/{{ coverage.stockCount || 0 }}；概念 {{ coverage.conceptCoveredCount || 0 }}/{{ coverage.stockCount || 0 }}</em>
      </div>
      <div class="coverage-kpis">
        <article v-for="item in coverageCards" :key="item.label" :class="item.tone">
          <span>{{ item.label }}</span>
          <strong>{{ item.value }}</strong>
          <small>{{ item.note }}</small>
        </article>
      </div>
      <div class="coverage-types">
        <a-tooltip v-for="item in coverage.typeCoverages" :key="item.securityType" :title="item.note || '基础主数据覆盖情况'">
          <a-tag :color="masterStatusColor(item.partialCount ? 'PARTIAL' : 'AVAILABLE')">
            {{ item.securityTypeLabel }} {{ item.coveragePct }}%（{{ item.totalCount }}）
          </a-tag>
        </a-tooltip>
      </div>
      <span class="coverage-time">最近同步 {{ coverage.latestMasterDataUpdateTime || '-' }}</span>
    </div>
    <div class="status-history-panel">
      <div class="status-history-summary">
        <span>历史状态完整连续覆盖</span>
        <strong>{{ statusHistoryCoverage.coveragePct || 0 }}%</strong>
        <a-tag v-if="statusHistoryCoverage.partialResult" color="orange">部分结果</a-tag>
      </div>
      <div class="status-history-counts">
        <span>完整 <strong>{{ statusHistoryCoverage.coveredStockCount || 0 }}</strong></span>
        <span>部分 <strong>{{ statusHistoryCoverage.partialCoveredStockCount || 0 }}</strong></span>
        <span>缺失 <strong>{{ statusHistoryCoverage.missingStockCount || 0 }}</strong></span>
        <span v-if="statusHistoryCoverage.unqueriedStockCount">未查询 <strong>{{ statusHistoryCoverage.unqueriedStockCount }}</strong></span>
        <span>需验证 {{ statusHistoryCoverage.requiredStockCount || 0 }} 只</span>
      </div>
      <div class="status-history-actions">
        <a-range-picker v-model:value="statusHistoryRange" :allow-clear="false" :disabled-date="disableFutureCoverageDate" size="small" @change="loadStatusHistoryCoverage" />
        <a-button size="small" :loading="statusHistoryLoading" @click="loadStatusHistoryCoverage"><template #icon><ReloadOutlined /></template>刷新</a-button>
      </div>
      <small class="status-history-note">
        {{ statusHistoryCoverage.message || '历史ST和退市状态连续覆盖诊断' }}
        <template v-if="statusHistoryCoverage.earliestReliableDate">；最早可靠记录 {{ statusHistoryCoverage.earliestReliableDate }}</template>
      </small>
    </div>
    <div class="security-toolbar">
      <div class="security-toolbar-actions">
        <a-tooltip title="增量更新标的清单，并自动补齐已有行业/风格和同步当前行业">
          <a-button type="primary" :loading="syncing" v-privilege="'quant:security:sync'" @click="syncSecurities">
            <template #icon><CloudSyncOutlined /></template>更新标的与行业
          </a-button>
        </a-tooltip>
        <a-dropdown v-model:open="masterDataMenuOpen" :trigger="['click']" placement="bottomLeft" v-privilege="'quant:security:sync'">
          <a-button><template #icon><DatabaseOutlined /></template>资料维护<DownOutlined class="dropdown-arrow" /></a-button>
          <template #overlay>
            <a-menu class="security-action-menu" @click="handleMasterDataAction">
              <a-menu-item key="refreshMasterData" :disabled="masterDataRefreshing"><FundProjectionScreenOutlined /><span>从已有数据补齐行业/风格</span></a-menu-item>
              <a-menu-item key="syncCurrentIndustry" :disabled="currentIndustrySyncStatus.running"><SyncOutlined /><span>重新同步当前行业</span></a-menu-item>
              <a-menu-item key="officialEnrichment"><SafetyCertificateOutlined /><span>官方资料补全</span></a-menu-item>
              <a-menu-item key="financialBackfill"><FundProjectionScreenOutlined /><span>财务指标补齐至70%</span></a-menu-item>
              <a-menu-item key="conceptSync"><ClusterOutlined /><span>同步概念板块成分</span></a-menu-item>
              <a-menu-item key="statusHistoryBackfill" :disabled="statusHistoryBackfillStatus.running"><SafetyCertificateOutlined /><span>历史ST状态回填</span></a-menu-item>
              <a-menu-item key="industryBackfill" :disabled="industryBackfillStatus.running"><HistoryOutlined /><span>历史行业回填</span></a-menu-item>
              <a-menu-divider />
              <a-menu-item key="syncStockList" :disabled="syncingZhitu"><StockOutlined /><span>同步外部A股清单</span></a-menu-item>
              <a-menu-item key="refreshCompanyProfile" :disabled="zhituBatchStatus.running || !zhituBatchStatus.configured || zhituBatchStatus.remainingToday <= 0"><BankOutlined /><span>补全公司资料</span></a-menu-item>
            </a-menu>
          </template>
        </a-dropdown>
        <span class="toolbar-divider" aria-hidden="true"></span>
        <a-button :loading="batchSyncStatus.running" v-privilege="'quant:security:sync'" @click="startBatchKlineSync">
          <template #icon><CloudDownloadOutlined /></template>增量同步日K
        </a-button>
        <a-dropdown v-model:open="klineMenuOpen" :trigger="['click']" placement="bottomLeft" v-privilege="'quant:security:sync'">
          <a-button :disabled="batchSyncStatus.running"><template #icon><LineChartOutlined /></template>日K维护<DownOutlined class="dropdown-arrow" /></a-button>
          <template #overlay>
            <a-menu class="security-action-menu" @click="handleKlineAction">
              <a-menu-item key="fullSync"><DatabaseOutlined /><span>完整同步最近1500根日K</span></a-menu-item>
              <a-menu-item key="retryIncomplete"><SyncOutlined /><span>重试异常标的</span></a-menu-item>
            </a-menu>
          </template>
        </a-dropdown>
        <a-button :loading="qualityChecking || qualityCheckStatus.running" :disabled="batchSyncStatus.running" v-privilege="'quant:security:sync'" @click="checkDataQuality">
          <template #icon><CheckCircleOutlined /></template>检查数据质量
        </a-button>
      </div>
      <div class="security-toolbar-meta">
        <span class="toolbar-note">{{ batchSyncNote }}</span>
        <a-button
          v-if="batchSyncStatus.running"
          type="link"
          danger
          size="small"
          :loading="batchSyncPauseLoading"
          v-privilege="'quant:security:sync'"
          @click="pauseBatchKlineSync"
        >暂停同步</a-button>
        <a-button @click="openTaskHistory"><template #icon><HistoryOutlined /></template>同步记录</a-button>
      </div>
    </div>
    <div v-if="zhituBatchStatus.running || zhituBatchStatus.finishTime" class="zhitu-batch-note">
      <SyncOutlined v-if="zhituBatchStatus.running" spin />
      <CheckCircleOutlined v-else />
      <span>{{ zhituBatchNote }}</span>
    </div>
    <div v-if="qualityCheckStatus.running" class="industry-backfill-note">
      <SyncOutlined spin />
      <span>{{ qualityCheckStatus.message || '日K数据质量正在后台检查' }} · {{ qualityCheckStatus.progressPct || 0 }}%</span>
      <strong>{{ qualityCheckStatus.completedCount || 0 }}/{{ qualityCheckStatus.totalCount || 0 }}</strong>
    </div>
    <div v-if="industryBackfillStatus.running" class="industry-backfill-note">
      <SyncOutlined spin />
      <span>{{ industryBackfillStatus.message || '历史行业回填正在后台执行' }}</span>
      <strong>{{ industryBackfillStatus.processedSnapshots || 0 }}/{{ industryBackfillStatus.totalSnapshots || 0 }}</strong>
      <a-button type="link" size="small" @click="openIndustryBackfill">查看进度</a-button>
    </div>
    <div v-if="statusHistoryBackfillStatus.running || statusHistoryBackfillStatus.paused" class="industry-backfill-note security-enrichment-note">
      <SyncOutlined v-if="statusHistoryBackfillStatus.running" spin />
      <SafetyCertificateOutlined v-else />
      <span>{{ statusHistoryBackfillStatus.message || '历史ST状态回填等待继续' }}</span>
      <strong>{{ statusHistoryBackfillStatus.processedCount || 0 }}/{{ statusHistoryBackfillStatus.totalCount || 0 }}</strong>
      <a-button type="link" size="small" @click="openStatusHistoryBackfill">查看进度</a-button>
    </div>
    <div v-if="financialBackfillStatus.running" class="industry-backfill-note security-enrichment-note">
      <SyncOutlined spin />
      <span>{{ financialBackfillStatus.message || '基本面覆盖正在后台补齐' }} · {{ metricNumber(financialBackfillStatus.coveragePct) }}%</span>
    </div>
    <div v-if="currentIndustrySyncStatus.running" class="industry-backfill-note">
      <SyncOutlined spin />
      <span>{{ currentIndustrySyncStatus.message || '当前行业正在后台同步' }}</span>
    </div>
    <div v-if="securityEnrichmentStatus.running || securityEnrichmentStatus.paused" class="industry-backfill-note security-enrichment-note">
      <SyncOutlined v-if="securityEnrichmentStatus.running" spin />
      <DatabaseOutlined v-else />
      <span>{{ securityEnrichmentStatus.message || '官方资料补全任务等待继续' }}</span>
      <strong>{{ securityEnrichmentStatus.processedCount || 0 }}/{{ securityEnrichmentStatus.totalCount || 0 }}</strong>
      <a-button type="link" size="small" @click="openSecurityEnrichment">查看进度</a-button>
    </div>
    <div v-if="conceptSyncStatus.running || conceptSyncStatus.paused || conceptSyncStatus.finishTime" class="industry-backfill-note security-enrichment-note">
      <SyncOutlined v-if="conceptSyncStatus.running" spin />
      <ClusterOutlined v-else />
      <span>{{ conceptSyncStatus.message || '概念板块成分同步状态' }} · {{ conceptSyncStatus.processedConceptCount || 0 }}/{{ conceptSyncStatus.totalConceptCount || 0 }}</span>
      <a-button type="link" size="small" @click="openConceptSync">查看进度</a-button>
    </div>
    <a-alert v-if="loadError" class="security-load-alert" type="error" show-icon :message="loadError">
      <template #action>
        <a-button size="small" :loading="loading" @click="loadData">重新加载</a-button>
      </template>
    </a-alert>
    <a-table class="security-table quant-table" size="small" bordered row-key="securityId" :loading="loading" :columns="columns" :data-source="tableData" :pagination="false" :scroll="{ x: 2050 }" :row-class-name="securityRowClassName">
      <template #headerCell="{ column }">
        <QuantTermLabel :label="column.title" :term="column.dataIndex || column.key" :help="column.help" />
      </template>
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'security'">
          <div class="security-cell is-clickable" role="button" tabindex="0" @click="openKline(record)" @keydown.enter="openKline(record)">
            <strong>{{ record.securityName || '-' }}</strong>
            <span>{{ record.symbol || '-' }} · {{ record.market || '-' }}</span>
            <small>{{ record.industryName || '行业待补充' }}</small>
          </div>
        </template>
        <template v-else-if="column.dataIndex === 'securityType'">
          <a-tag :color="typeColor(record.securityType)">{{ typeLabel(record.securityType) }}</a-tag>
        </template>
        <template v-else-if="column.dataIndex === 'industryName'">
          <span>{{ record.industryName || '待补充' }}</span>
        </template>
        <template v-else-if="column.dataIndex === 'conceptNames'">
          <a-tooltip :title="record.conceptNames ? `概念：${record.conceptNames}` : '概念资料尚未覆盖'">
            <span :class="{ muted: !record.conceptNames }">{{ record.conceptNames || '未覆盖' }}</span>
          </a-tooltip>
        </template>
        <template v-else-if="column.dataIndex === 'masterDataStatus'">
          <a-tooltip :title="record.masterDataMessage || '主数据覆盖状态'">
            <a-tag :color="masterStatusColor(record.masterDataStatus)">{{ record.masterDataStatusLabel || masterStatusLabel(record.masterDataStatus) }}</a-tag>
          </a-tooltip>
        </template>
        <template v-else-if="column.dataIndex === 'styleTag'">
          <a-tag :color="styleColor(record.styleTag)">{{ styleLabel(record.styleTag) }}</a-tag>
        </template>
        <template v-else-if="column.dataIndex === 'industrySource'">
          <a-tag v-if="record.industrySource" color="geekblue">{{ sourceLabel(record.industrySource) }}</a-tag>
          <span v-else class="muted">-</span>
        </template>
        <template v-else-if="column.dataIndex === 'listedFlag'">
          <a-badge :status="record.listedFlag ? 'success' : 'default'" :text="record.listedFlag ? '上市' : '停牌/退市'" />
        </template>
        <template v-else-if="column.dataIndex === 'qualityStatus'">
          <a-tooltip :title="record.qualityProblemReason || '尚未执行质量检查'">
            <a-tag :color="qualityColor(record.qualityStatus)">{{ record.qualityStatusLabel || qualityLabel(record.qualityStatus) }}</a-tag>
          </a-tooltip>
        </template>
                <template v-else-if="column.dataIndex === 'klineCount'">
          {{ record.actualKlineCount ?? '-' }} / {{ record.expectedKlineCount ?? '-' }}
        </template>
        <template v-else-if="column.dataIndex === 'qualityDiagnostics'">
          <div class="quality-detail-tags">
            <a-tag v-for="item in qualityDiagnostics(record)" :key="item.label" :color="item.color">{{ item.label }} {{ item.value }}</a-tag>
          </div>
        </template>
        <template v-else-if="column.dataIndex === 'action'">
          <div class="row-action-group">
            <a-button type="primary" size="small" ghost @click="openKline(record)"><LineChartOutlined />K线</a-button>
            <a-button type="link" size="small" :loading="syncingSecurityId === record.securityId" v-privilege="'quant:security:sync'" @click="syncDailyKline(record)">
              <CloudDownloadOutlined />同步日K
            </a-button>
            <a-button type="link" size="small" v-privilege="'quant:watchlist:update'" @click="openAdd(record)">加自选</a-button>
            <a-button v-if="record.securityType === 'STOCK'" type="link" size="small" @click="openZhituData(record)">公司资料</a-button>
          </div>
        </template>
      </template>
    </a-table>
    <div class="smart-query-table-page">
      <a-pagination v-model:current="queryForm.pageNum" v-model:pageSize="queryForm.pageSize" show-size-changer show-quick-jumper :total="total" @change="loadData" />
    </div>
  </a-card>

  <a-modal v-model:open="addVisible" title="加入自选" @ok="addToWatchlist">
    <a-form :label-col="{ span: 5 }">
      <a-form-item label="标的"><strong>{{ selectedSecurity?.securityName }} {{ selectedSecurity?.symbol }}</strong></a-form-item>
      <a-form-item label="自选分组" required>
        <a-select v-model:value="selectedGroupId" :options="groupOptions" placeholder="请选择自选分组" />
      </a-form-item>
    </a-form>
  </a-modal>

  <a-modal v-model:open="securityEnrichmentVisible" title="官方上市资料补全" width="720px">
    <template #footer>
      <a-button @click="securityEnrichmentVisible = false">关闭</a-button>
      <a-button
        v-if="securityEnrichmentStatus.canRetry"
        :loading="securityEnrichmentAction === 'retry'"
        @click="retrySecurityEnrichment"
      >重试失败项</a-button>
      <a-button
        v-if="securityEnrichmentStatus.running"
        :loading="securityEnrichmentAction === 'pause'"
        @click="pauseSecurityEnrichment"
      >暂停</a-button>
      <a-button
        v-else-if="securityEnrichmentStatus.canResume"
        type="primary"
        :loading="securityEnrichmentAction === 'resume'"
        @click="resumeSecurityEnrichment"
      >继续补全</a-button>
      <a-button
        v-else
        type="primary"
        :loading="securityEnrichmentAction === 'start'"
        @click="startSecurityEnrichment"
      >开始补全</a-button>
    </template>
    <a-alert
      type="info"
      show-icon
      message="先同步主数据，再补齐官方上市资料"
      description="系统按缺失项扫描上市股票，补充上市日期、巨潮统一行业和行业变更历史。任务在后台串行执行，可随时暂停并从当前位置继续；人工和知兔行业不会被覆盖。"
      class="industry-backfill-alert"
    />
    <section class="industry-backfill-status security-enrichment-status">
      <div class="industry-backfill-status-head">
        <strong>{{ securityEnrichmentStatus.running ? '正在执行' : securityEnrichmentStatus.paused ? '已暂停' : '最近一次任务' }}</strong>
        <a-tag :color="securityEnrichmentStatus.running ? 'processing' : securityEnrichmentStatus.paused ? 'warning' : securityEnrichmentStatus.finishTime ? (securityEnrichmentStatus.failedCount ? 'warning' : 'success') : 'default'">
          {{ securityEnrichmentStatus.running ? '运行中' : securityEnrichmentStatus.paused ? '已暂停' : securityEnrichmentStatus.finishTime ? '已结束' : '未启动' }}
        </a-tag>
      </div>
      <a-progress
        :percent="securityEnrichmentProgress"
        :status="securityEnrichmentStatus.running ? 'active' : securityEnrichmentStatus.failedCount || securityEnrichmentStatus.lastError ? 'exception' : securityEnrichmentStatus.finishTime ? 'success' : 'normal'"
      />
      <div class="security-enrichment-metrics">
        <span>已处理<strong>{{ securityEnrichmentStatus.processedCount || 0 }}/{{ securityEnrichmentStatus.totalCount || 0 }}</strong></span>
        <span>成功<strong>{{ securityEnrichmentStatus.successCount || 0 }}</strong></span>
        <span>失败<strong>{{ securityEnrichmentStatus.failedCount || 0 }}</strong></span>
        <span>更新主数据<strong>{{ securityEnrichmentStatus.updatedCount || 0 }}</strong></span>
        <span>行业历史<strong>{{ securityEnrichmentStatus.historyRowCount || 0 }}</strong></span>
      </div>
      <p>{{ securityEnrichmentStatus.message || '尚未执行官方资料补全' }}</p>
      <p v-if="securityEnrichmentStatus.currentSymbol">当前标的：{{ securityEnrichmentStatus.currentSymbol }}</p>
      <p v-if="securityEnrichmentStatus.startTime">开始时间：{{ securityEnrichmentStatus.startTime }}<template v-if="securityEnrichmentStatus.finishTime"> · 结束时间：{{ securityEnrichmentStatus.finishTime }}</template></p>
      <a-alert v-if="securityEnrichmentStatus.lastError" type="warning" show-icon :message="securityEnrichmentStatus.lastError" />
    </section>
  </a-modal>

  <a-modal v-model:open="financialBackfillVisible" title="财务指标覆盖补齐" width="720px" :z-index="2000" get-container="body" :destroy-on-close="false" :force-render="true">
    <template #footer>
      <a-button @click="financialBackfillVisible = false">关闭</a-button>
      <a-button
        v-if="financialBackfillStatus.running"
        danger
        :loading="financialBackfillAction === 'stop'"
        @click="stopFinancialBackfill"
      >暂停任务</a-button>
      <a-button
        v-else
        :loading="financialBackfillAction === 'report-period'"
        @click="startFinancialReportPeriodBackfill"
      >按报告期增量补齐</a-button>
      <a-button
        v-if="!financialBackfillStatus.running"
        type="primary"
        :disabled="financialBackfillStatus.targetReached"
        :loading="financialBackfillAction === 'start'"
        @click="startFinancialBackfill"
      >补齐至 70%</a-button>
    </template>
    <a-alert
      type="info"
      show-icon
      message="只补齐缺少有效财务指标的在市A股"
      description="任务在后台单线程限速执行，每只股票失败后自动重试一次；有效覆盖达到70%会自动完成。连续失败只会短暂降速并跳过当前标的，不会阻断后续股票；数据库连接中断时才会立即暂停并保留进度。"
      class="industry-backfill-alert"
    />
    <div class="financial-report-period-row">
      <span>目标报告期</span>
      <a-date-picker v-model:value="financialReportDate" value-format="YYYY-MM-DD" format="YYYY-MM-DD" :allow-clear="false" />
      <span class="financial-report-period-note">增量入口仅处理已有巨潮正式披露日、但该期标准指标不足的股票；不会扫描四年历史。</span>
    </div>
    <section class="industry-backfill-status security-enrichment-status">
      <div class="industry-backfill-status-head">
        <strong>{{ financialBackfillStatus.running ? '正在执行' : '基本面覆盖状态' }}</strong>
        <a-tag :color="financialBackfillStatus.running ? 'processing' : Number(financialBackfillStatus.coveragePct || 0) >= 70 ? 'success' : financialBackfillStatus.phase === 'DATABASE_UNAVAILABLE' ? 'error' : financialBackfillStatus.finishTime ? 'warning' : 'default'">
          {{ financialBackfillStatus.running ? '运行中' : Number(financialBackfillStatus.coveragePct || 0) >= 70 ? '已达门槛' : financialBackfillStatus.phase === 'DATABASE_UNAVAILABLE' ? '数据库中断' : financialBackfillStatus.finishTime ? '未达门槛' : '未启动' }}
        </a-tag>
      </div>
      <a-progress
        :percent="financialBackfillProgress"
        :status="financialBackfillStatus.running ? 'active' : Number(financialBackfillStatus.coveragePct || 0) >= 70 ? 'success' : financialBackfillStatus.lastError ? 'exception' : 'normal'"
      />
      <div class="security-enrichment-metrics">
        <span>当前覆盖<strong>{{ metricNumber(financialBackfillStatus.coveragePct) }}%</strong></span>
        <span>覆盖标的<strong>{{ financialBackfillStatus.coveredStockCount || 0 }}/{{ financialBackfillStatus.listedStockCount || 0 }}</strong></span>
        <span>目标数量<strong>{{ financialBackfillStatus.targetCoveredStockCount || 0 }}</strong></span>
        <span>本轮处理<strong>{{ financialBackfillStatus.processedCount || 0 }}/{{ financialBackfillStatus.totalCount || 0 }}</strong></span>
        <span>成功 / 失败<strong>{{ financialBackfillStatus.successCount || 0 }} / {{ financialBackfillStatus.failedCount || 0 }}</strong></span>
        <span v-if="financialBackfillStatus.failedCount">空数据<strong>{{ financialBackfillStatus.emptyDataCount || 0 }}</strong></span>
        <span v-if="financialBackfillStatus.failedCount">指标不足<strong>{{ financialBackfillStatus.insufficientMetricCount || 0 }}</strong></span>
        <span v-if="financialBackfillStatus.failedCount">保存 / 请求失败<strong>{{ financialBackfillStatus.storageFailureCount || 0 }} / {{ financialBackfillStatus.requestFailureCount || 0 }}</strong></span>
        <span v-if="financialBackfillStatus.reportPeriodMode">目标报告期<strong>{{ financialBackfillStatus.targetReportDate || financialReportDate }}</strong></span>
        <span v-if="financialBackfillStatus.reportPeriodMode">本期剩余<strong>{{ financialBackfillStatus.remainingCount || 0 }}</strong></span>
        <span v-else>距 70% 还需<strong>{{ financialBackfillStatus.remainingCount || 0 }}</strong></span>
        <span v-if="financialBackfillStatus.estimatedRemainingSeconds">预计剩余<strong>{{ formatDuration(financialBackfillStatus.estimatedRemainingSeconds) }}</strong></span>
      </div>
      <p>{{ financialBackfillStatus.message || '尚未执行基本面覆盖补齐' }}</p>
      <p v-if="financialBackfillStatus.currentSymbol">当前标的：{{ financialBackfillStatus.currentSecurityName || '--' }} {{ financialBackfillStatus.currentSymbol }}</p>
      <p v-if="financialBackfillStatus.startTime">开始时间：{{ financialBackfillStatus.startTime }}<template v-if="financialBackfillStatus.finishTime"> · 结束时间：{{ financialBackfillStatus.finishTime }}</template></p>
      <a-alert v-if="financialBackfillStatus.lastError" type="warning" show-icon :message="financialBackfillStatus.lastError" />
    </section>
  </a-modal>

  <a-modal v-model:open="conceptSyncVisible" title="概念板块成分同步" width="720px" :z-index="2000" get-container="body">
    <template #footer>
      <a-button @click="conceptSyncVisible = false">关闭</a-button>
      <a-button v-if="conceptSyncStatus.canRetry" :loading="conceptSyncAction === 'retry'" @click="runConceptSyncAction('retry', quantApi.retryConceptSync, '失败概念重试已启动')">重试失败概念</a-button>
      <a-button v-if="conceptSyncStatus.running" danger :loading="conceptSyncAction === 'pause'" @click="runConceptSyncAction('pause', quantApi.pauseConceptSync, '任务将在当前概念完成后暂停')">暂停</a-button>
      <a-button v-else-if="conceptSyncStatus.canResume" type="primary" :loading="conceptSyncAction === 'resume'" @click="runConceptSyncAction('resume', quantApi.resumeConceptSync, '概念同步已继续')">继续同步</a-button>
      <a-button v-else type="primary" :loading="conceptSyncAction === 'start'" @click="runConceptSyncAction('start', quantApi.startConceptSync, '概念板块成分同步已启动')">开始同步</a-button>
    </template>
    <a-alert type="info" show-icon message="按东方财富概念板块保存每日成分快照" description="PCB、存储芯片等概念不会硬编码。任务逐个概念执行，单个接口失败不会阻断后续；完成后会聚合回写标的中心概念列。概念标签只作上下文，不直接改变推荐分数。" class="industry-backfill-alert" />
    <section class="industry-backfill-status security-enrichment-status">
      <div class="industry-backfill-status-head">
        <strong>{{ conceptSyncStatus.running ? '正在执行' : conceptSyncStatus.paused ? '已暂停' : '最近一次任务' }}</strong>
        <a-tag :color="conceptSyncStatus.running ? 'processing' : conceptSyncStatus.paused ? 'warning' : conceptSyncStatus.failedConceptCount ? 'warning' : conceptSyncStatus.finishTime ? 'success' : 'default'">
          {{ conceptSyncStatus.running ? '运行中' : conceptSyncStatus.paused ? '已暂停' : conceptSyncStatus.finishTime ? '已结束' : '未启动' }}
        </a-tag>
      </div>
      <a-progress :percent="conceptSyncProgress" :status="conceptSyncStatus.running ? 'active' : conceptSyncStatus.failedConceptCount ? 'exception' : 'normal'" />
      <div class="security-enrichment-metrics">
        <span>已处理<strong>{{ conceptSyncStatus.processedConceptCount || 0 }}/{{ conceptSyncStatus.totalConceptCount || 0 }}</strong></span>
        <span>成功<strong>{{ conceptSyncStatus.successConceptCount || 0 }}</strong></span>
        <span>失败<strong>{{ conceptSyncStatus.failedConceptCount || 0 }}</strong></span>
        <span>写入成分<strong>{{ conceptSyncStatus.constituentCount || 0 }}</strong></span>
        <span>快照日<strong>{{ conceptSyncStatus.snapshotDate || '--' }}</strong></span>
      </div>
      <p>{{ conceptSyncStatus.message || '尚未执行概念板块成分同步' }}</p>
      <p v-if="conceptSyncStatus.currentConcept">当前概念：{{ conceptSyncStatus.currentConcept }}</p>
      <a-alert v-if="conceptSyncStatus.lastError" type="warning" show-icon :message="conceptSyncStatus.lastError" />
    </section>
  </a-modal>

  <a-modal v-model:open="statusHistoryBackfillVisible" title="历史ST状态回填" width="720px">
    <template #footer>
      <a-button @click="statusHistoryBackfillVisible = false">关闭</a-button>
      <a-button
        v-if="statusHistoryBackfillStatus.running"
        danger
        :loading="statusHistoryBackfillAction === 'pause'"
        @click="pauseStatusHistoryBackfill"
      >暂停任务</a-button>
      <template v-else>
        <a-button
          v-if="statusHistoryBackfillStatus.canRetry"
          :loading="statusHistoryBackfillAction === 'retry'"
          @click="startStatusHistoryBackfill(true)"
        >只重试失败项</a-button>
        <a-button
          type="primary"
          :loading="statusHistoryBackfillAction === 'start'"
          @click="startStatusHistoryBackfill(false)"
        >{{ statusHistoryBackfillStatus.canResume ? '继续回填' : '开始回填' }}</a-button>
      </template>
    </template>
    <a-alert
      type="info"
      show-icon
      message="BaoStock 优先，沪深交易所官方历史状态证据回退"
      description="系统按20只一批读取可靠状态；BaoStock不可用时，深市使用官方简称变更历史，沪市使用风险警示公告与历史交易日简称确认实际生效边界，北交所保持缺失。已连续覆盖股票自动跳过，单只失败不影响后续，退市后的未知区间不倒灌当前状态。"
      class="industry-backfill-alert"
    />
    <a-form layout="vertical" class="industry-backfill-form">
      <a-form-item label="回填日期范围" required>
        <a-range-picker
          v-model:value="statusHistoryBackfillRange"
          value-format="YYYY-MM-DD"
          :disabled="statusHistoryBackfillStatus.running"
          :disabled-date="disableIndustryBackfillDate"
          style="width: 100%"
        />
      </a-form-item>
    </a-form>
    <section class="industry-backfill-status security-enrichment-status">
      <div class="industry-backfill-status-head">
        <strong>{{ statusHistoryBackfillStatus.running ? '正在执行' : statusHistoryBackfillStatus.paused ? '已暂停' : '最近一次任务' }}</strong>
        <a-tag :color="statusHistoryBackfillStatus.running ? 'processing' : statusHistoryBackfillStatus.paused ? 'warning' : Number(statusHistoryBackfillStatus.coveragePct || 0) >= 90 ? 'success' : statusHistoryBackfillStatus.finishTime ? 'default' : 'default'">
          {{ statusHistoryBackfillStatus.running ? '运行中' : statusHistoryBackfillStatus.paused ? '可继续' : Number(statusHistoryBackfillStatus.coveragePct || 0) >= 90 ? '已达门槛' : statusHistoryBackfillStatus.finishTime ? '已结束' : '未启动' }}
        </a-tag>
      </div>
      <a-progress
        :percent="statusHistoryBackfillProgress"
        :status="statusHistoryBackfillStatus.running ? 'active' : Number(statusHistoryBackfillStatus.coveragePct || 0) >= 90 ? 'success' : statusHistoryBackfillStatus.lastError ? 'exception' : 'normal'"
      />
      <div class="security-enrichment-metrics">
        <span>连续覆盖<strong>{{ metricNumber(statusHistoryBackfillStatus.coveragePct) }}%</strong></span>
        <span>本轮处理<strong>{{ statusHistoryBackfillStatus.processedCount || 0 }}/{{ statusHistoryBackfillStatus.totalCount || 0 }}</strong></span>
        <span>成功 / 失败<strong>{{ statusHistoryBackfillStatus.successCount || 0 }} / {{ statusHistoryBackfillStatus.failedCount || 0 }}</strong></span>
        <span>BaoStock / 深交所 / 上交所成功<strong>{{ statusHistoryBackfillStatus.baostockSuccessCount || 0 }} / {{ statusHistoryBackfillStatus.szseSuccessCount || 0 }} / {{ statusHistoryBackfillStatus.sseSuccessCount || 0 }}</strong></span>
        <span>官方退市边界<strong>{{ statusHistoryBackfillStatus.officialExitCount || 0 }}</strong></span>
        <span>北交所暂不覆盖<strong>{{ statusHistoryBackfillStatus.fallbackUnsupportedMarketCount || 0 }}</strong></span>
        <span>已覆盖跳过<strong>{{ statusHistoryBackfillStatus.skippedCoveredCount || 0 }}</strong></span>
        <span>写入状态段<strong>{{ statusHistoryBackfillStatus.writtenRows || 0 }}</strong></span>
      </div>
      <p>{{ statusHistoryBackfillStatus.message || '尚未执行历史ST状态回填' }}</p>
      <p v-if="statusHistoryBackfillStatus.currentSymbol">当前批次：{{ statusHistoryBackfillStatus.currentSymbol }}</p>
      <p v-if="statusHistoryBackfillStatus.startTime">开始时间：{{ statusHistoryBackfillStatus.startTime }}<template v-if="statusHistoryBackfillStatus.finishTime"> · 结束时间：{{ statusHistoryBackfillStatus.finishTime }}</template></p>
      <a-alert v-if="statusHistoryBackfillStatus.lastError" type="warning" show-icon :message="statusHistoryBackfillStatus.lastError" />
    </section>
  </a-modal>

  <a-modal
    v-model:open="industryBackfillVisible"
    title="历史行业回填"
    width="680px"
  >
    <template #footer>
      <a-button @click="industryBackfillVisible = false">关闭</a-button>
      <a-button
        v-if="industryBackfillStatus.running"
        danger
        :loading="industryBackfillStarting"
        @click="pauseIndustryBackfill"
      >暂停任务</a-button>
      <a-button
        v-else
        type="primary"
        :loading="industryBackfillStarting"
        @click="startIndustryBackfill"
      >开始回填</a-button>
    </template>
    <a-alert
      type="info"
      show-icon
      message="先同步当前主数据，再执行一次历史回填"
      description="系统按月末观察日从 BaoStock 回填当时的行业分类，供历史回测防止未来数据泄漏。任务在后台串行执行，最多 120 个观察日，连续失败 3 期会自动停止。"
      class="industry-backfill-alert"
    />
    <a-form layout="vertical" class="industry-backfill-form">
      <a-form-item label="回填日期范围" required>
        <a-range-picker
          v-model:value="industryBackfillRange"
          value-format="YYYY-MM-DD"
          :disabled="industryBackfillStatus.running"
          :disabled-date="disableIndustryBackfillDate"
          style="width: 100%"
        />
      </a-form-item>
      <a-form-item label="观察日间隔" required>
        <a-select v-model:value="industryBackfillStepMonths" :disabled="industryBackfillStatus.running">
          <a-select-option :value="1">每 1 个月（精细，耗时较长）</a-select-option>
          <a-select-option :value="3">每 3 个月（推荐）</a-select-option>
          <a-select-option :value="6">每 6 个月</a-select-option>
          <a-select-option :value="12">每 12 个月</a-select-option>
        </a-select>
      </a-form-item>
    </a-form>
    <section v-if="industryBackfillStatus.startTime || industryBackfillStatus.message" class="industry-backfill-status">
      <div class="industry-backfill-status-head">
        <strong>{{ industryBackfillStatus.running ? '正在执行' : '最近一次任务' }}</strong>
        <a-tag :color="industryBackfillStatus.running ? 'processing' : industryBackfillStatus.failedSnapshots ? 'warning' : industryBackfillStatus.finishTime ? 'success' : 'default'">
          {{ industryBackfillStatus.running ? '运行中' : industryBackfillStatus.finishTime ? '已结束' : '未启动' }}
        </a-tag>
      </div>
      <a-progress
        :percent="industryBackfillProgress"
        :status="industryBackfillStatus.running ? 'active' : industryBackfillStatus.lastError ? 'exception' : industryBackfillStatus.finishTime ? 'success' : 'normal'"
      />
      <div class="industry-backfill-metrics">
        <span>已处理 <strong>{{ industryBackfillStatus.processedSnapshots || 0 }}/{{ industryBackfillStatus.totalSnapshots || 0 }}</strong></span>
        <span>成功 <strong>{{ industryBackfillStatus.successSnapshots || 0 }}</strong> 期</span>
        <span>失败 <strong>{{ industryBackfillStatus.failedSnapshots || 0 }}</strong> 期</span>
        <span>写入 <strong>{{ industryBackfillStatus.writtenRows || 0 }}</strong> 行</span>
      </div>
      <p>{{ industryBackfillStatus.message || '等待任务状态' }}</p>
      <p v-if="industryBackfillStatus.currentSnapshotDate">当前观察日：{{ industryBackfillStatus.currentSnapshotDate }}</p>
      <a-alert v-if="industryBackfillStatus.lastError" type="warning" show-icon :message="industryBackfillStatus.lastError" />
    </section>
  </a-modal>

  <a-modal v-model:open="taskHistoryVisible" title="同步记录" width="1180px" :footer="null">
    <a-tabs v-model:activeKey="taskHistoryTab">
      <a-tab-pane key="kline" tab="日K同步">
        <a-table size="small" row-key="taskId" :loading="taskHistoryLoading" :columns="taskColumns" :data-source="taskHistory" :pagination="false" :scroll="{ x: 980 }">
          <template #headerCell="{ column }">
            <QuantTermLabel :label="column.title" :term="column.dataIndex || column.key" :help="column.help" />
          </template>
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'taskStatus'">
              <a-tag :color="taskStatusColor(record.taskStatus)">{{ taskStatusLabel(record.taskStatus) }}</a-tag>
            </template>
            <template v-else-if="column.dataIndex === 'action'">
              <a-button type="link" size="small" @click="loadTaskDetails(record)">查看明细</a-button>
            </template>
          </template>
        </a-table>
        <a-divider v-if="selectedTask">任务 {{ selectedTask.taskId }} 明细</a-divider>
        <a-table v-if="selectedTask" size="small" row-key="detailId" :loading="taskDetailLoading" :columns="detailColumns" :data-source="taskDetails" :pagination="{ pageSize: 10 }" :scroll="{ x: 850 }">
          <template #headerCell="{ column }">
            <QuantTermLabel :label="column.title" :term="column.dataIndex || column.key" :help="column.help" />
          </template>
        </a-table>
      </a-tab-pane>
      <a-tab-pane key="security" tab="主数据同步">
        <a-alert class="mb12" type="info" show-icon message="主数据同步只写入新增或变更标的，未变化会跳过；失败原因会保留在明细里。" />
        <a-table size="small" row-key="taskId" :loading="securityTaskHistoryLoading" :columns="securityTaskColumns" :data-source="securityTaskHistory" :pagination="false" :scroll="{ x: 1060 }">
          <template #headerCell="{ column }">
            <QuantTermLabel :label="column.title" :term="column.dataIndex || column.key" :help="column.help" />
          </template>
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'taskStatus'">
              <a-tag :color="taskStatusColor(record.taskStatus)">{{ taskStatusLabel(record.taskStatus) }}</a-tag>
            </template>
            <template v-else-if="column.dataIndex === 'action'">
              <a-button type="link" size="small" @click="loadSecurityTaskDetails(record)">查看明细</a-button>
            </template>
          </template>
        </a-table>
        <a-divider v-if="selectedSecurityTask">主数据任务 {{ selectedSecurityTask.taskId }} 明细</a-divider>
        <a-table v-if="selectedSecurityTask" size="small" row-key="detailId" :loading="securityTaskDetailLoading" :columns="securityDetailColumns" :data-source="securityTaskDetails" :pagination="{ pageSize: 10 }" :scroll="{ x: 1020 }">
          <template #headerCell="{ column }">
            <QuantTermLabel :label="column.title" :term="column.dataIndex || column.key" :help="column.help" />
          </template>
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'syncAction'">
              <a-tag :color="syncActionColor(record.syncAction)">{{ syncActionLabel(record.syncAction) }}</a-tag>
            </template>
          </template>
        </a-table>
      </a-tab-pane>
    </a-tabs>
  </a-modal>
  <a-drawer v-model:open="zhituVisible" width="min(960px, 100vw)" class="zhitu-drawer">
    <template #title>
      <div class="zhitu-title">
        <strong>{{ selectedZhituSecurity?.securityName || '股票资料' }}</strong>
        <span>{{ selectedZhituSecurity?.symbol || '--' }} · 第三方补充资料</span>
      </div>
    </template>
    <template #extra>
      <a-popconfirm title="将刷新实时行情、盘中日K、公司详情、财务指标和历史涨跌停，最多使用5次今日免费额度。确认刷新吗？" ok-text="刷新" cancel-text="取消" @confirm="refreshZhituData">
        <a-button type="primary" :loading="zhituRefreshing" v-privilege="'quant:security:sync'">
          <template #icon><ReloadOutlined /></template>
          更新数据
        </a-button>
      </a-popconfirm>
    </template>
    <a-spin :spinning="zhituLoading">
      <div class="zhitu-status">
        <div class="status-copy">
          <div class="status-tags">
            <a-tag :color="zhituData.configured ? 'green' : 'orange'">{{ zhituData.configured ? '服务已连接' : '服务未配置' }}</a-tag>
            <a-tag v-if="zhituData.hasData" color="blue">已有缓存</a-tag>
          </div>
          <span>最近更新 {{ zhituLatestTime || '尚未更新' }}</span>
        </div>
        <div v-if="zhituData.configured" class="quota-panel">
          <div class="quota-header"><span>今日免费额度</span><strong>{{ zhituData.remainingToday ?? 0 }} 次可用</strong></div>
          <a-progress class="quota-progress" :percent="zhituQuotaPercent" :show-info="false" size="small" :stroke-color="zhituQuotaPercent >= 90 ? '#d4380d' : '#0f766e'" />
          <div class="quota-foot"><span>已用 {{ zhituData.usedToday || 0 }} 次</span><span>总额度 {{ zhituData.dailyLimit || 200 }} 次</span></div>
        </div>
      </div>

      <a-alert v-if="!zhituData.configured" class="zhitu-notice" type="warning" show-icon message="外部公司资料服务尚未启用或未配置后端证书" />
      <a-alert
        v-if="zhituData.warnings?.length"
        class="zhitu-notice"
        type="warning"
        show-icon
        :message="`${zhituData.warnings.length} 项数据提示`"
        :description="zhituData.warnings.join('；')"
      />

      <a-tabs v-if="zhituData.hasData" v-model:activeKey="zhituTab" class="zhitu-tabs">
        <a-tab-pane key="quote" tab="行情">
          <template v-if="zhituData.realtimeQuote || zhituData.intradayDailyK">
            <section v-if="zhituData.realtimeQuote" class="zhitu-section">
              <div class="drawer-section-title"><div><LineChartOutlined />实时行情校验</div><span>{{ zhituData.quoteFetchedAt || '--' }}</span></div>
              <div class="quote-grid">
                <div class="quote-metric"><span>最新价</span><strong :class="priceValueClass(zhituData.realtimeQuote.changePct)">{{ formatNumber(zhituData.realtimeQuote.lastPrice) }}</strong></div>
                <div class="quote-metric"><span>涨跌幅</span><strong :class="priceValueClass(zhituData.realtimeQuote.changePct)">{{ formatPercent(zhituData.realtimeQuote.changePct) }}</strong></div>
                <div class="quote-metric"><span>换手率</span><strong>{{ formatPercent(zhituData.realtimeQuote.turnoverRate) }}</strong></div>
                <div class="quote-metric"><span>成交额</span><strong>{{ formatAmount(zhituData.realtimeQuote.amount) }}</strong></div>
              </div>
              <div class="quote-details">
                <div><span>开盘</span><strong>{{ formatNumber(zhituData.realtimeQuote.openPrice) }}</strong></div>
                <div><span>最高</span><strong>{{ formatNumber(zhituData.realtimeQuote.highPrice) }}</strong></div>
                <div><span>最低</span><strong>{{ formatNumber(zhituData.realtimeQuote.lowPrice) }}</strong></div>
                <div><span>量比</span><strong>{{ formatNumber(zhituData.realtimeQuote.volumeRatio) }}</strong></div>
                <div><span>市盈率</span><strong>{{ formatNumber(zhituData.realtimeQuote.peRatio) }}</strong></div>
                <div><span>市净率</span><strong>{{ formatNumber(zhituData.realtimeQuote.pbRatio) }}</strong></div>
                <div><span>总市值</span><strong>{{ formatAmount(zhituData.realtimeQuote.totalMarketValue) }}</strong></div>
                <div><span>流通市值</span><strong>{{ formatAmount(zhituData.realtimeQuote.floatMarketValue) }}</strong></div>
                <div><span>60日涨跌</span><strong :class="priceValueClass(zhituData.realtimeQuote.change60Pct)">{{ formatPercent(zhituData.realtimeQuote.change60Pct) }}</strong></div>
                <div><span>年初至今</span><strong :class="priceValueClass(zhituData.realtimeQuote.changeYearPct)">{{ formatPercent(zhituData.realtimeQuote.changeYearPct) }}</strong></div>
              </div>
            </section>
            <section v-if="zhituData.intradayDailyK" class="zhitu-section">
              <div class="drawer-section-title"><div><StockOutlined />盘中实时日K</div><span>{{ zhituData.intradayDailyKFetchedAt || '--' }}</span></div>
              <div class="intraday-band">
                <div><a-tag color="orange">盘中未收盘</a-tag><span>{{ zhituData.intradayDailyK.tradeDate }}，仅叠加到图表，不写入正式历史日K</span></div>
                <div class="intraday-prices">
                  <span>开 <strong>{{ formatNumber(zhituData.intradayDailyK.openPrice) }}</strong></span>
                  <span>高 <strong>{{ formatNumber(zhituData.intradayDailyK.highPrice) }}</strong></span>
                  <span>低 <strong>{{ formatNumber(zhituData.intradayDailyK.lowPrice) }}</strong></span>
                  <span>最新 <strong>{{ formatNumber(zhituData.intradayDailyK.closePrice) }}</strong></span>
                </div>
              </div>
            </section>
          </template>
          <a-empty v-else description="暂无实时行情和盘中日K数据" />
        </a-tab-pane>

        <a-tab-pane key="company" tab="公司">
          <section v-if="zhituData.companyProfile" class="zhitu-section">
            <div class="drawer-section-title"><div><BankOutlined />上市公司详情</div><span>{{ zhituData.profileFetchedAt || '--' }}</span></div>
            <dl class="profile-grid">
              <div><dt>公司全称</dt><dd>{{ zhituData.companyProfile.companyName || '-' }}</dd></div>
              <div><dt>上市日期</dt><dd>{{ zhituData.companyProfile.listingDate || '-' }}</dd></div>
              <div><dt>所属行业</dt><dd>{{ zhituData.companyProfile.industry || '-' }}</dd></div>
              <div><dt>企业性质</dt><dd>{{ zhituData.companyProfile.enterpriseType || '-' }}</dd></div>
              <div class="wide"><dt>注册地址</dt><dd>{{ zhituData.companyProfile.registeredAddress || '-' }}</dd></div>
              <div class="wide"><dt>网站</dt><dd><a v-if="zhituData.companyProfile.website" :href="zhituData.companyProfile.website" target="_blank" rel="noopener noreferrer">{{ zhituData.companyProfile.website }} <ExportOutlined /></a><span v-else>-</span></dd></div>
            </dl>
            <div class="profile-block"><span>相关概念</span><div v-if="zhituConcepts.length" class="concept-tags"><a-tag v-for="item in zhituConcepts" :key="item">{{ item }}</a-tag></div><strong v-else>-</strong></div>
            <div v-if="zhituData.companyProfile.businessScope" class="profile-block"><span>经营范围</span><p>{{ zhituData.companyProfile.businessScope }}</p></div>
            <div v-if="zhituData.companyProfile.description" class="profile-block"><span>公司简介</span><p>{{ zhituData.companyProfile.description }}</p></div>
          </section>
          <a-empty v-else description="暂无上市公司详情" />
        </a-tab-pane>

        <a-tab-pane key="financial" :tab="`财务（${zhituData.financialMetrics?.length || 0}）`">
          <section v-if="zhituData.financialMetrics?.length" class="zhitu-section">
            <div class="drawer-section-title"><div><FundProjectionScreenOutlined />财务指标</div><span>按披露日可见 · {{ zhituData.financialFetchedAt || '--' }}</span></div>
            <a-alert class="table-note" type="info" show-icon message="回测仅使用当时已披露的数据，避免引用未来财务信息。" />
            <a-table size="small" row-key="reportDate" :columns="financialColumns" :data-source="zhituData.financialMetrics" :pagination="{ pageSize: 8, hideOnSinglePage: true }" :scroll="{ x: 900, y: 420 }">
              <template #headerCell="{ column }">
                <QuantTermLabel :label="column.title" :term="column.dataIndex || column.key" :help="column.help" />
              </template>
              <template #bodyCell="{ column, record }">
                <template v-if="column.dataIndex.endsWith('Pct')">{{ formatPercent(record[column.dataIndex]) }}</template>
                <template v-else-if="column.dataIndex === 'operatingCashRevenueRatio'">{{ formatNumber(record.operatingCashRevenueRatio) }}</template>
              </template>
            </a-table>
          </section>
          <a-empty v-else description="暂无财务指标" />
        </a-tab-pane>

        <a-tab-pane key="limit" :tab="`涨跌停（${zhituData.limitPriceCount || 0}）`">
          <section v-if="zhituData.recentLimitPrices?.length" class="zhitu-section">
            <div class="drawer-section-title"><div><VerticalAlignMiddleOutlined />历史涨跌停价格</div><span>{{ zhituData.limitPriceFetchedAt || '--' }}</span></div>
            <div class="limit-toolbar">
              <a-range-picker
                v-model:value="limitDateRange"
                value-format="YYYY-MM-DD"
                :placeholder="['开始日期', '结束日期']"
                @change="resetLimitPage"
              />
              <span>显示 {{ filteredLimitPrices.length }} / {{ zhituData.recentLimitPrices.length }} 条</span>
              <a-button v-if="limitDateRange?.length" size="small" @click="clearLimitDateRange">清除时间筛选</a-button>
            </div>
            <a-table
              size="small"
              row-key="tradeDate"
              :columns="limitPriceColumns"
              :data-source="filteredLimitPrices"
              :pagination="limitPricePagination"
              @change="changeLimitTable"
            >
              <template #headerCell="{ column }">
                <QuantTermLabel :label="column.title" :term="column.dataIndex || column.key" :help="column.help" />
              </template>
            </a-table>
          </section>
          <a-empty v-else description="暂无历史涨跌停价格" />
        </a-tab-pane>
      </a-tabs>
      <a-empty v-else-if="zhituData.configured && !zhituLoading" class="zhitu-empty" description="尚未缓存该股票的公司资料，请点击右上角更新" />
    </a-spin>
  </a-drawer>
  <SecurityKlineDrawer ref="klineDrawer" />
</template>

<script setup>
  import { computed, nextTick, onActivated, onBeforeUnmount, onDeactivated, onMounted, reactive, ref } from 'vue';
  import { onBeforeRouteLeave } from 'vue-router';
  import { message, Modal } from 'ant-design-vue';
  import dayjs from 'dayjs';
  import {
    BankOutlined, CheckCircleOutlined, CloudDownloadOutlined, CloudSyncOutlined, ClusterOutlined, DatabaseOutlined, DownOutlined, ExportOutlined,
    FundProjectionScreenOutlined, HistoryOutlined, LineChartOutlined, ReloadOutlined, SafetyCertificateOutlined,
    SearchOutlined, StockOutlined, SyncOutlined, VerticalAlignMiddleOutlined,
  } from '@ant-design/icons-vue';
  import { quantApi } from '/@/api/business/quant/quant-api';
  import { MARKET_OPTIONS, SECURITY_TYPE_OPTIONS } from '/@/constants/business/quant/quant-const';
  import { withQuantColumnHelp } from '/@/constants/business/quant/quant-term-glossary';
  import QuantTermLabel from '/@/views/business/quant/components/QuantTermLabel.vue';
  import { smartSentry } from '/@/lib/smart-sentry';
  import SecurityKlineDrawer from '../components/security-kline-drawer.vue';

  const STYLE_TAG_OPTIONS = [
    { label: '主板', value: 'MAIN_BOARD' },
    { label: '创业板', value: 'CHINEXT' },
    { label: '科创板', value: 'STAR' },
    { label: '北交所', value: 'BSE' },
    { label: 'ETF', value: 'ETF' },
    { label: '指数', value: 'INDEX' },
    { label: '概念板块', value: 'CONCEPT' },
    { label: '其他', value: 'OTHER' },
  ];

  const SECURITY_FILTER_OPTIONS = SECURITY_TYPE_OPTIONS.filter((item) => item.value !== 'CONVERTIBLE_BOND');

  const QUALITY_STATUS_OPTIONS = [
    { label: '完整', value: 'COMPLETE' },
    { label: '历史不足', value: 'INSUFFICIENT_HISTORY' },
    { label: '缺少最新数据', value: 'MISSING_LATEST' },
    { label: '中间缺口', value: 'MIDDLE_GAP' },
        { label: '价格异常', value: 'PRICE_ANOMALY' },
    { label: '成交量异常', value: 'VOLUME_ANOMALY' },
    { label: '重复K线', value: 'DUPLICATE_KLINE' },
    { label: '复权异常', value: 'ADJUST_ANOMALY' },
    { label: '交易日历缺失', value: 'NO_TRADING_CALENDAR' },
    { label: '同步失败', value: 'SYNC_FAILED' },
    { label: '未检查', value: 'UNCHECKED' },
  ];
  const queryForm = reactive({ searchWord: '', securityType: undefined, market: undefined, industryName: '', conceptKeyword: '', styleTag: undefined, qualityStatus: undefined, includeInactive: false, pageNum: 1, pageSize: 20 });
  const loading = ref(false);
  const loadError = ref('');
  const masterDataMenuOpen = ref(false);
  const klineMenuOpen = ref(false);
  const syncing = ref(false);
  const syncingZhitu = ref(false);
  const masterDataRefreshing = ref(false);
  const securityEnrichmentVisible = ref(false);
  const securityEnrichmentAction = ref('');
  const securityEnrichmentStatus = reactive({
    running: false, paused: false, canResume: false, canRetry: false,
    totalCount: 0, processedCount: 0, successCount: 0, failedCount: 0,
    updatedCount: 0, historyRowCount: 0, currentSymbol: '', message: '', lastError: '',
  });
  let securityEnrichmentStatusTimer;
  const financialBackfillVisible = ref(false);
  const financialBackfillAction = ref('');
  const financialReportDate = ref(dayjs().subtract(1, 'quarter').endOf('quarter').format('YYYY-MM-DD'));
  const financialBackfillStatus = reactive({
    running: false, historicalMode: false, reportPeriodMode: false, targetReportDate: '', stopRequested: false,
    listedStockCount: 0, initialCoveredStockCount: 0,
    coveredStockCount: 0, targetCoveredStockCount: 0, coveragePct: 0, targetCoveragePct: 70,
    totalCount: 0, processedCount: 0, successCount: 0, failedCount: 0, consecutiveFailureCount: 0,
    emptyDataCount: 0, insufficientMetricCount: 0, storageFailureCount: 0, requestFailureCount: 0,
    progressPct: 0, remainingCount: 0, estimatedRemainingSeconds: null, phase: 'NOT_STARTED', targetReached: false,
    currentSymbol: '', currentSecurityName: '', message: '', lastError: '', startTime: undefined, finishTime: undefined,
  });
  let financialBackfillStatusTimer;
  const conceptSyncVisible = ref(false);
  const conceptSyncAction = ref('');
  const conceptSyncStatus = reactive({
    taskId: undefined, taskStatus: '', snapshotDate: '', totalConceptCount: 0, processedConceptCount: 0,
    successConceptCount: 0, failedConceptCount: 0, constituentCount: 0, currentConcept: '', lastError: '',
    message: '', startTime: undefined, finishTime: undefined, running: false, paused: false, canResume: false, canRetry: false,
  });
  let conceptSyncStatusTimer;
  const statusHistoryBackfillVisible = ref(false);
  const statusHistoryBackfillAction = ref('');
  const statusHistoryBackfillEnd = dayjs().subtract(21, 'day');
  const statusHistoryBackfillRange = ref([
    statusHistoryBackfillEnd.subtract(4, 'year').format('YYYY-MM-DD'),
    statusHistoryBackfillEnd.format('YYYY-MM-DD'),
  ]);
  const statusHistoryBackfillStatus = reactive({
    running: false, pauseRequested: false, paused: false, canResume: false, canRetry: false,
    totalCount: 0, processedCount: 0, successCount: 0, failedCount: 0,
    baostockSuccessCount: 0, szseSuccessCount: 0, sseSuccessCount: 0, fallbackUnsupportedMarketCount: 0, officialExitCount: 0,
    skippedCoveredCount: 0, writtenRows: 0, progressPct: 0, coveragePct: 0,
    currentSymbol: '', message: '', lastError: '', startTime: undefined, finishTime: undefined,
  });
  let statusHistoryBackfillStatusTimer;
  const currentIndustrySyncStatus = reactive({ running: false, success: false, message: '', startTime: undefined, finishTime: undefined });
  let currentIndustrySyncStatusTimer;
  let statusPollingActive = true;
  let activatedOnce = false;
  let backgroundLoadTimer;
  const industryBackfillVisible = ref(false);
  const industryBackfillStarting = ref(false);
  const industryBackfillRange = ref([dayjs('2022-01-04').format('YYYY-MM-DD'), dayjs().subtract(1, 'day').format('YYYY-MM-DD')]);
  const industryBackfillStepMonths = ref(3);
  const industryBackfillStatus = reactive({ running: false, totalSnapshots: 0, processedSnapshots: 0, successSnapshots: 0, failedSnapshots: 0, writtenRows: 0, message: '' });
  let industryBackfillStatusTimer;
  const qualityChecking = ref(false);
  const qualityCheckStatus = reactive({
    running: false, totalCount: 0, completedCount: 0, completeCount: 0,
    missingLatestCount: 0, middleGapCount: 0, insufficientHistoryCount: 0,
    anomalyCount: 0, noCalendarCount: 0, failedCount: 0, progressPct: 0,
    currentSecurity: '', message: '', lastError: '', startTime: undefined, finishTime: undefined,
  });
  let qualityCheckStatusTimer;
  const syncingSecurityId = ref();
  const batchSyncStatus = reactive({ running: false, total: 0, processed: 0, success: 0, failed: 0, skipped: 0, pending: 0, currentSecurity: '', message: '' });
  const batchSyncPauseLoading = ref(false);
  let batchStatusTimer;
  let securitySyncStatusTimer;
  const zhituBatchStatus = reactive({ configured: false, running: false, dailyLimit: 200, usedToday: 0, remainingToday: 0, total: 0, processed: 0, success: 0, failed: 0, staleTotal: 0, skippedFresh: 0, message: '' });
  let zhituBatchStatusTimer;
  const tableData = ref([]);
  const coverage = reactive({ totalCount: 0, availableCount: 0, partialCount: 0, pendingCount: 0, noCoverageCount: 0, coveragePct: 0, stockCount: 0, industryCoveredCount: 0, industryMissingCount: 0, industryCount: 0, industryCoveragePct: 0, latestMasterDataUpdateTime: '', typeCoverages: [] });
  const statusHistoryCoverage = reactive({
    coveragePct: 0, listedStockCount: 0, requiredStockCount: 0, coveredStockCount: 0,
    partialCoveredStockCount: 0, missingStockCount: 0, unqueriedStockCount: 0,
    reliableRecordCount: 0, inferredRecordCount: 0, earliestReliableDate: '',
    partialResult: false, queriedBatchCount: 0, totalBatchCount: 0, message: '',
  });
  const statusHistoryRange = ref([dayjs().subtract(4, 'year'), dayjs().subtract(1, 'day')]);
  const statusHistoryLoading = ref(false);
  const total = ref(0);
  const groups = ref([]);
  const addVisible = ref(false);
  const selectedSecurity = ref();
  const selectedGroupId = ref();
  const klineDrawer = ref();
  const taskHistoryVisible = ref(false);
  const taskHistoryLoading = ref(false);
  const taskDetailLoading = ref(false);
  const taskHistory = ref([]);
  const taskDetails = ref([]);
  const selectedTask = ref();
  const taskHistoryTab = ref('kline');
  const securityTaskHistoryLoading = ref(false);
  const securityTaskDetailLoading = ref(false);
  const securityTaskHistory = ref([]);
  const securityTaskDetails = ref([]);
  const selectedSecurityTask = ref();
  const zhituVisible = ref(false);
  const zhituLoading = ref(false);
  const zhituRefreshing = ref(false);
  const zhituTab = ref('quote');
  const limitDateRange = ref([]);
  const limitPage = ref(1);
  const limitPageSize = ref(20);
  const selectedZhituSecurity = ref();
  const blankZhituData = () => ({ configured: false, hasData: false, usedToday: 0, dailyLimit: 200, remainingToday: 0, warnings: [], intradayDailyK: null, financialMetrics: [], recentLimitPrices: [] });
  const zhituData = reactive(blankZhituData());

  const groupOptions = computed(() => groups.value.map((item) => ({ label: `${item.groupName} (${item.itemCount})`, value: item.groupId })));
  const zhituQuotaPercent = computed(() => {
    const limit = Number(zhituData.dailyLimit) || 0;
    if (!limit) return 0;
    return Math.min(100, Math.round((Number(zhituData.usedToday) || 0) / limit * 100));
  });
  const zhituLatestTime = computed(() => [
    zhituData.quoteFetchedAt, zhituData.intradayDailyKFetchedAt, zhituData.profileFetchedAt,
    zhituData.financialFetchedAt, zhituData.limitPriceFetchedAt,
  ].filter(Boolean).sort().slice(-1)[0]);
  const zhituConcepts = computed(() => (zhituData.companyProfile?.concepts || '')
    .split(/[,，、;；/]/)
    .map((item) => item.trim())
    .filter(Boolean));
  const filteredLimitPrices = computed(() => {
    const [start, end] = limitDateRange.value || [];
    return (zhituData.recentLimitPrices || []).filter((item) => (!start || item.tradeDate >= start) && (!end || item.tradeDate <= end));
  });
  const limitPricePagination = computed(() => ({
    current: limitPage.value,
    pageSize: limitPageSize.value,
    total: filteredLimitPrices.value.length,
    showSizeChanger: true,
    pageSizeOptions: ['20', '50', '100'],
    showTotal: (total) => `共 ${total} 条`,
  }));
  const batchSyncNote = computed(() => batchSyncStatus.running
    ? `${batchSyncStatus.message} ${batchSyncStatus.processed}/${batchSyncStatus.total}，成功 ${batchSyncStatus.success}，失败 ${batchSyncStatus.failed}，待处理 ${batchSyncStatus.pending}${batchSyncStatus.estimatedRemainingSeconds ? `，预计剩余 ${formatDuration(batchSyncStatus.estimatedRemainingSeconds)}` : ''}${batchSyncStatus.currentSecurity ? ` · ${batchSyncStatus.currentSecurity}` : ''}`
    : (batchSyncStatus.message || '批量同步默认补充每只标的最近5根前复权日K'));
  const zhituBatchNote = computed(() => zhituBatchStatus.running
    ? `${zhituBatchStatus.message} ${zhituBatchStatus.processed}/${zhituBatchStatus.total}，成功 ${zhituBatchStatus.success}，失败 ${zhituBatchStatus.failed}，今日剩余 ${zhituBatchStatus.remainingToday} 次${zhituBatchStatus.currentSecurity ? ` · ${zhituBatchStatus.currentSecurity} / ${zhituBatchStatus.currentDataType}` : ''}`
    : `${zhituBatchStatus.message || '公司资料补全未执行'}；今日已用 ${zhituBatchStatus.usedToday}/${zhituBatchStatus.dailyLimit} 次`);
  const industryBackfillProgress = computed(() => {
    const total = Number(industryBackfillStatus.totalSnapshots || 0);
    if (!total) return 0;
    return Math.min(100, Math.round(Number(industryBackfillStatus.processedSnapshots || 0) * 100 / total));
  });
  const securityEnrichmentProgress = computed(() => {
    const total = Number(securityEnrichmentStatus.totalCount || 0);
    if (!total) return 0;
    return Math.min(100, Math.round(Number(securityEnrichmentStatus.processedCount || 0) * 100 / total));
  });

  const financialBackfillProgress = computed(() => {
    if (financialBackfillStatus.reportPeriodMode) return Number(financialBackfillStatus.progressPct || 0);
    const target = Number(financialBackfillStatus.targetCoveragePct || 70);
    if (!target) return 0;
    return Math.min(100, Math.round(Number(financialBackfillStatus.coveragePct || 0) * 100 / target));
  });
  const conceptSyncProgress = computed(() => {
    const total = Number(conceptSyncStatus.totalConceptCount || 0);
    return total ? Math.min(100, Math.round(Number(conceptSyncStatus.processedConceptCount || 0) * 100 / total)) : 0;
  });
  const statusHistoryBackfillProgress = computed(() => {
    const total = Number(statusHistoryBackfillStatus.totalCount || 0);
    if (!total) return Number(statusHistoryBackfillStatus.coveragePct || 0) >= 90 ? 100 : 0;
    return Math.min(100, Math.round(Number(statusHistoryBackfillStatus.processedCount || 0) * 100 / total));
  });

  const latestKlineDate = computed(() => tableData.value.map((item) => item.latestKlineDate).filter(Boolean).sort().slice(-1)[0] || '-');
  const coverageCards = computed(() => [
    { label: '总标的', value: coverage.totalCount || total.value || 0, note: `当前查询 ${total.value || 0} 条`, tone: 'brand' },
    { label: 'A股/ETF', value: `${coverageTypeCount('STOCK')}/${coverageTypeCount('ETF')}`, note: '股票 / ETF 主研究池', tone: 'info' },
    { label: '有效行业覆盖', value: `${coverage.industryCoveragePct || 0}%`, note: `${coverage.industryCoveredCount || 0}/${coverage.stockCount || 0}，${coverage.industryCount || 0} 类`, tone: Number(coverage.industryCoveragePct || 0) >= 90 && Number(coverage.industryCount || 0) >= 20 ? 'ok' : 'warn' },
    { label: '概念覆盖', value: `${coverage.conceptCoveragePct || 0}%`, note: `${coverage.conceptCoveredCount || 0}/${coverage.stockCount || 0}，未覆盖不参与板块判断`, tone: Number(coverage.conceptCoveragePct || 0) >= 90 ? 'ok' : 'warn' },
    { label: '最近日K', value: latestKlineDate.value, note: '本地最新交易日', tone: 'ok' },
  ]);

  const columns = withQuantColumnHelp([
    { title: '名称/代码', dataIndex: 'security', width: 210, fixed: 'left', help: '标的名称、代码、市场和行业摘要；点击可直接打开K线。默认排序优先展示主板股票。' },
    { title: '品种', dataIndex: 'securityType', width: 78, fixed: 'left', help: '股票、ETF、指数等标的类型。' },
    { title: '行业', dataIndex: 'industryName', width: 125, help: '行业用于候选池分散和相对强弱分析。' },
    { title: '概念', dataIndex: 'conceptNames', width: 190, ellipsis: true, help: '公司资料或外部概念源回写的概念标签；未覆盖时不会被当作“无概念”。' },
    { title: '板块', dataIndex: 'styleTag', width: 88, help: '主板、创业板、科创板、北交所、ETF、指数等归类。' },
    { title: '资料状态', dataIndex: 'industrySource', width: 92, help: '行业、概念或主数据的补齐方式。普通使用只需关注是否已覆盖，不需要关心底层来源。' },
    { title: '上市日', dataIndex: 'listingDate', width: 100, help: '上市日期；新股历史样本不足时会影响回测和质量判断。' },
    { title: '交易状态', dataIndex: 'listedFlag', width: 92, help: '是否仍处于上市/可跟踪状态。' },
    { title: '主数据', dataIndex: 'masterDataStatus', width: 98, help: '行业、风格和概念等基础资料覆盖情况。' },
    { title: '最新日K', dataIndex: 'latestKlineDate', width: 104, align: 'center', help: '本地已同步的最近一根前复权日K日期。' },
    { title: '应到日期', dataIndex: 'expectedLatestKlineDate', width: 104, align: 'center', help: '按交易日历推算当前应有的最新日K日期。' },
    { title: '日K覆盖', dataIndex: 'klineCount', width: 112, align: 'right', help: '实际日K根数 / 应有日K根数，用于判断历史数据覆盖。' },
    { title: '质量', dataIndex: 'qualityStatus', width: 108, help: '日K质量检查结果，如完整、缺少最新数据、历史不足或价格异常。' },
    { title: '异常摘要', dataIndex: 'qualityDiagnostics', width: 218, help: '缺K、重复、价格异常、量异常和连续缺口等统计。' },
    { title: '质量说明', dataIndex: 'qualityProblemReason', ellipsis: true, width: 230, help: '最近一次质量检查给出的详细原因或处理建议。' },
    { title: '操作', dataIndex: 'action', fixed: 'right', width: 286, help: '查看K线、同步单标的日K、加入自选或查看公司资料。' },
  ]);
  const financialColumns = withQuantColumnHelp([
    { title: '报告期', dataIndex: 'reportDate', width: 110 },
    { title: '披露日', dataIndex: 'disclosureDate', width: 110 },
    { title: 'ROE', dataIndex: 'roePct', width: 90 },
    { title: '营收增长', dataIndex: 'revenueGrowthPct', width: 105 },
    { title: '净利增长', dataIndex: 'netProfitGrowthPct', width: 105 },
    { title: '毛利率', dataIndex: 'grossMarginPct', width: 90 },
    { title: '净利率', dataIndex: 'netMarginPct', width: 90 },
    { title: '负债率', dataIndex: 'debtRatioPct', width: 90 },
    { title: '经营现金/营收', dataIndex: 'operatingCashRevenueRatio', width: 130 },
  ]);
  const limitPriceColumns = withQuantColumnHelp([
    { title: '交易日', dataIndex: 'tradeDate' },
    { title: '涨停价', dataIndex: 'upperLimitPrice', customRender: ({ text }) => formatNumber(text) },
    { title: '跌停价', dataIndex: 'lowerLimitPrice', customRender: ({ text }) => formatNumber(text) },
  ]);
  const taskColumns = withQuantColumnHelp([
    { title: '任务', dataIndex: 'taskId', width: 65 },
    { title: '类型', dataIndex: 'taskType', width: 135 },
    { title: '状态', dataIndex: 'taskStatus', width: 105 },
    { title: '进度', customRender: ({ record }) => `${record.completedCount}/${record.totalCount}`, width: 90 },
    { title: '成功', dataIndex: 'successCount', width: 65 },
    { title: '失败', dataIndex: 'failedCount', width: 65 },
    { title: '跳过', dataIndex: 'skippedCount', width: 65 },
    { title: '开始时间', dataIndex: 'startTime', width: 165 },
    { title: '说明', dataIndex: 'message', ellipsis: true, width: 250 },
    { title: '操作', dataIndex: 'action', width: 85 },
  ]);
  const detailColumns = withQuantColumnHelp([
    { title: '代码', dataIndex: 'symbol', width: 120 },
    { title: '请求', dataIndex: 'requestCount', width: 65 },
    { title: '返回', dataIndex: 'returnCount', width: 65 },
    { title: '写入', dataIndex: 'writeCount', width: 65 },
    { title: '结果', dataIndex: 'syncResult', width: 85 },
    { title: '错误原因', dataIndex: 'errorMessage', ellipsis: true, width: 280 },
    { title: '处理建议', dataIndex: 'retrySuggestion', ellipsis: true, width: 300 },
    { title: '完成时间', dataIndex: 'finishTime', width: 165 },
  ]);

  const securityTaskColumns = withQuantColumnHelp([
    { title: '任务', dataIndex: 'taskId', width: 70 },
    { title: '类型', dataIndex: 'taskType', width: 110 },
    { title: '状态', dataIndex: 'taskStatus', width: 105 },
    { title: '进度', customRender: ({ record }) => `${record.completedCount}/${record.totalCount}`, width: 90 },
    { title: '新增', dataIndex: 'insertedCount', width: 65 },
    { title: '更新', dataIndex: 'updatedCount', width: 65 },
    { title: '跳过', dataIndex: 'skippedCount', width: 65 },
    { title: '失败', dataIndex: 'failedCount', width: 65 },
    { title: '数据源', dataIndex: 'sourceSummary', ellipsis: true, width: 210 },
    { title: '开始时间', dataIndex: 'startTime', width: 165 },
    { title: '说明', dataIndex: 'message', ellipsis: true, width: 260 },
    { title: '操作', dataIndex: 'action', width: 85 },
  ]);
  const securityDetailColumns = withQuantColumnHelp([
    { title: '代码', dataIndex: 'symbol', width: 125 },
    { title: '名称', dataIndex: 'securityName', width: 150 },
    { title: '类型', dataIndex: 'securityType', width: 110 },
    { title: '市场', dataIndex: 'market', width: 70 },
    { title: '动作', dataIndex: 'syncAction', width: 90 },
    { title: '变更字段', dataIndex: 'changeFields', ellipsis: true, width: 240 },
    { title: '说明/失败原因', dataIndex: 'errorMessage', ellipsis: true, width: 300 },
    { title: '完成时间', dataIndex: 'finishTime', width: 165 },
  ]);
  function typeLabel(type) { return SECURITY_FILTER_OPTIONS.find((item) => item.value === type)?.label || type; }
  function coverageTypeCount(type) { return coverage.typeCoverages?.find((item) => item.securityType === type)?.totalCount || 0; }
  function typeColor(type) { return { ETF: 'cyan', INDEX: 'purple', CONCEPT: 'gold', STOCK: 'blue' }[type] || 'blue'; }
  function qualityLabel(status) { return QUALITY_STATUS_OPTIONS.find((item) => item.value === status)?.label || '未检查'; }
  function styleLabel(tag) { return STYLE_TAG_OPTIONS.find((item) => item.value === tag)?.label || tag || '待补充'; }
  function styleColor(tag) { return { MAIN_BOARD: 'blue', CHINEXT: 'purple', STAR: 'magenta', BSE: 'orange', ETF: 'cyan', INDEX: 'purple', CONCEPT: 'gold', OTHER: 'default' }[tag] || 'default'; }
  function masterStatusLabel(status) { return { AVAILABLE: '已覆盖', PARTIAL: '部分覆盖', NO_COVERAGE: '未覆盖', PENDING: '待补齐' }[status] || status || '待补齐'; }
  function masterStatusColor(status) { return { AVAILABLE: 'green', PARTIAL: 'gold', NO_COVERAGE: 'red', PENDING: 'default' }[status] || 'default'; }
  function sourceLabel(source) { return { CNINFO: '官方资料', EXCHANGE: '官方资料', BAOSTOCK: '行业资料', SINA: '行业补充', ZHITU: '外部资料', AKSHARE: '行情补充', EASTMONEY: '行情补充', FINANCIAL: '财务补齐', MANUAL: '人工维护', RULE: '规则识别' }[source] || source; }
  function qualityColor(status) {
    return { COMPLETE: 'green', INSUFFICIENT_HISTORY: 'orange', MISSING_LATEST: 'gold', MIDDLE_GAP: 'volcano', PRICE_ANOMALY: 'red', VOLUME_ANOMALY: 'red', DUPLICATE_KLINE: 'red', ADJUST_ANOMALY: 'red', NO_TRADING_CALENDAR: 'magenta', SYNC_FAILED: 'red' }[status] || 'default';
  }
  function qualityDiagnostics(record) {
    const items = [
      { label: '缺K', value: record.missingCount, color: 'gold' },
      { label: '重复', value: record.duplicateCount, color: 'red' },
      { label: '价异', value: record.abnormalPriceCount, color: 'volcano' },
      { label: '量异', value: record.abnormalVolumeCount, color: 'red' },
      { label: '连续缺口', value: record.maxContinuousGap, color: 'orange' },
    ].filter((item) => Number(item.value) > 0);
    if (!items.length && record.qualityStatus === 'COMPLETE') return [{ label: '无异常', value: '', color: 'green' }];
    return items.length ? items : [{ label: '未检查', value: '', color: 'default' }];
  }
  function taskStatusLabel(status) { return { RUNNING: '执行中', SUCCESS: '成功', PARTIAL_SUCCESS: '部分成功', FAILED: '失败' }[status] || status; }
  function taskStatusColor(status) { return { RUNNING: 'processing', SUCCESS: 'green', PARTIAL_SUCCESS: 'orange', FAILED: 'red' }[status] || 'default'; }
  function syncActionLabel(action) { return { INSERT: '新增', UPDATE: '更新', SKIP: '跳过', FAILED: '失败', RUNNING: '执行中' }[action] || action; }
  function syncActionColor(action) { return { INSERT: 'green', UPDATE: 'blue', SKIP: 'default', FAILED: 'red', RUNNING: 'processing' }[action] || 'default'; }
  function securitySortWeight(record) {
    if (record?.listedFlag === false) return 99;
    if (record?.securityType === 'STOCK' && (record?.styleTag === 'MAIN_BOARD' || /^(000|001|002|003|600|601|603|605)\d{3}$/.test(String(record?.code || '')))) return 0;
    if (record?.securityType === 'STOCK') return 1;
    if (record?.securityType === 'ETF') return 2;
    if (record?.securityType === 'INDEX') return 4;
    return 5;
  }
  function sortSecurityRows(rows = []) {
    return [...rows].sort((a, b) => securitySortWeight(a) - securitySortWeight(b) || String(a?.symbol || '').localeCompare(String(b?.symbol || '')));
  }
  function securityRowClassName(record) {
    if (record?.securityType === 'STOCK' && record?.styleTag === 'MAIN_BOARD') return 'security-row-main-board';
    if (record?.qualityStatus && record?.qualityStatus !== 'COMPLETE') return 'security-row-quality-warning';
    return '';
  }
  function formatDuration(seconds) {
    if (seconds < 60) return `${seconds}秒`;
    if (seconds < 3600) return `${Math.ceil(seconds / 60)}分钟`;
    return `${Math.floor(seconds / 3600)}小时${Math.ceil((seconds % 3600) / 60)}分钟`;
  }
  function metricNumber(value) {
    const number = Number(value);
    return value == null || Number.isNaN(number) ? '--' : number.toFixed(2);
  }


  let coverageLoadedAt = 0;
  let coverageRequest;
  let listRefreshTimer;
  let listRefreshQueued = false;
  let backgroundStatusLoadedAt = 0;
  async function loadCoverage(force = false) {
    if (!force && Date.now() - coverageLoadedAt < 30_000) return;
    if (coverageRequest) return coverageRequest;
    coverageRequest = quantApi.getSecurityCoverage()
      .then((response) => {
        Object.assign(coverage, response.data || {});
        coverageLoadedAt = Date.now();
      })
      .catch((error) => { smartSentry.captureError(error); })
      .finally(() => { coverageRequest = undefined; });
    return coverageRequest;
  }
  function disableFutureCoverageDate(value) {
    return value && value.isAfter(dayjs().subtract(1, 'day'), 'day');
  }
  async function loadStatusHistoryCoverage() {
    statusHistoryLoading.value = true;
    try {
      const range = statusHistoryRange.value;
      const params = range?.length === 2
        ? { startDate: range[0].format('YYYY-MM-DD'), endDate: range[1].format('YYYY-MM-DD') }
        : undefined;
      Object.assign(statusHistoryCoverage, (await quantApi.getSecurityStatusHistoryCoverage(params)).data || {});
    } catch (error) { smartSentry.captureError(error); }
    finally { statusHistoryLoading.value = false; }
  }
  async function loadData() {
    if (loading.value) {
      listRefreshQueued = true;
      return;
    }
    if (listRefreshTimer) {
      clearTimeout(listRefreshTimer);
      listRefreshTimer = undefined;
    }
    listRefreshQueued = false;
    loading.value = true;
    loadError.value = '';
    try {
      const [result] = await Promise.all([quantApi.querySecurities(queryForm), loadCoverage()]);
      const payload = result?.data || {};
      const rows = Array.isArray(payload.list) ? payload.list : Array.isArray(payload.records) ? payload.records : [];
      tableData.value = sortSecurityRows(rows);
      total.value = Number(payload.total || rows.length || 0);
    } catch (error) {
      loadError.value = '标的列表加载失败，请检查后端服务后重新加载';
      smartSentry.captureError(error);
    }
    finally {
      loading.value = false;
      if (listRefreshQueued && statusPollingActive) scheduleListRefresh(0);
    }
  }

  // Several background tasks can finish together. Coalesce their list refreshes
  // into one request so a completed batch does not trigger repeated queries.
  function scheduleListRefresh(delay = 180) {
    if (!statusPollingActive) return;
    listRefreshQueued = true;
    if (listRefreshTimer) clearTimeout(listRefreshTimer);
    listRefreshTimer = window.setTimeout(() => {
      listRefreshTimer = undefined;
      if (statusPollingActive) loadData();
    }, delay);
  }

  function search() { queryForm.pageNum = 1; loadData(); }
  function selectMainBoardStocks() {
    Object.assign(queryForm, { securityType: 'STOCK', styleTag: 'MAIN_BOARD', pageNum: 1 });
    loadData();
  }
  function reset() {
    Object.assign(queryForm, { searchWord: '', securityType: undefined, market: undefined, industryName: '', conceptKeyword: '', styleTag: undefined, qualityStatus: undefined, includeInactive: false, pageNum: 1 });
    loadData();
  }

  async function syncSecurities() {
    syncing.value = true;
    try {
      const result = await quantApi.syncSecurities();
      message.success(result.msg || '主数据同步任务已在后台启动');
      await loadSecuritySyncStatus();
      if (statusPollingActive && syncing.value && !securitySyncStatusTimer) securitySyncStatusTimer = setInterval(loadSecuritySyncStatus, 3000);
    } catch (error) {
      syncing.value = false;
      smartSentry.captureError(error);
    }
  }

  function handleMasterDataAction({ key }) {
    masterDataMenuOpen.value = false;
    const actions = {
      refreshMasterData,
      syncCurrentIndustry: startCurrentIndustrySync,
      officialEnrichment: openSecurityEnrichment,
      financialBackfill: openFinancialBackfill,
      conceptSync: openConceptSync,
      statusHistoryBackfill: openStatusHistoryBackfill,
      industryBackfill: openIndustryBackfill,
      syncStockList: confirmSyncStockList,
      refreshCompanyProfile: confirmCompanyProfileRefresh,
    };
    actions[key]?.();
  }

  function handleKlineAction({ key }) {
    klineMenuOpen.value = false;
    if (key === 'fullSync') {
      Modal.confirm({
        title: '确认完整同步日K？',
        content: '将为全部上市A股和ETF拉取最近1500根日K（约6年），耗时较长；质量完整的标的会自动跳过。',
        okText: '开始同步',
        cancelText: '取消',
        onOk: startFullBatchKlineSync,
      });
      return;
    }
    if (key === 'retryIncomplete') retryIncompleteKlineSync();
  }

  function confirmSyncStockList() {
    Modal.confirm({
      title: '确认同步外部A股清单？',
      content: '本次会调用外部资料接口并消耗1次免费额度，只补充沪深A股代码和名称。',
      okText: '同步',
      cancelText: '取消',
      onOk: syncZhituSecurities,
    });
  }

  function confirmCompanyProfileRefresh() {
    Modal.confirm({
      title: '确认补全公司资料？',
      content: '将使用今日外部资料剩余额度，补全缺失或过期的公司详情、财务指标和历史涨跌停。',
      okText: '开始补全',
      cancelText: '取消',
      onOk: startZhituBatchRefresh,
    });
  }
  async function loadSecuritySyncStatus() {
    try {
      const tasks = (await quantApi.getSecuritySyncTasks(1)).data || [];
      const latest = tasks[0];
      const wasRunning = syncing.value;
      syncing.value = latest?.taskStatus === 'RUNNING';
      if (syncing.value) {
        if (statusPollingActive && !securitySyncStatusTimer) securitySyncStatusTimer = setInterval(loadSecuritySyncStatus, 3000);
        return;
      }
      if (securitySyncStatusTimer) {
        clearInterval(securitySyncStatusTimer);
        securitySyncStatusTimer = undefined;
      }
      if (wasRunning && latest) {
        const text = latest.message || `主数据同步任务#${latest.taskId}已结束`;
        latest.taskStatus === 'SUCCESS' ? message.success(text, 6) : message.warning(text, 8);
        scheduleListRefresh();
      }
    } catch (error) {
      smartSentry.captureError(error);
    }
  }


  async function refreshMasterData() {
    masterDataRefreshing.value = true;
    try {
      const result = await quantApi.refreshSecurityMasterData();
      message.success(result.msg || '行业/风格主数据补齐完成');
      await loadData();
    } catch (error) { smartSentry.captureError(error); }
    finally { masterDataRefreshing.value = false; }
  }

  async function openSecurityEnrichment() {
    securityEnrichmentVisible.value = true;
    await loadSecurityEnrichmentStatus();
  }

  async function runSecurityEnrichmentAction(action, request, successText) {
    securityEnrichmentAction.value = action;
    try {
      const result = await request();
      message.success(result.msg || successText);
      await loadSecurityEnrichmentStatus();
    } catch (error) { smartSentry.captureError(error); }
    finally { securityEnrichmentAction.value = ''; }
  }

  function startSecurityEnrichment() {
    return runSecurityEnrichmentAction('start', quantApi.startSecurityEnrichment, '官方资料补全任务已启动');
  }

  function pauseSecurityEnrichment() {
    return runSecurityEnrichmentAction('pause', quantApi.pauseSecurityEnrichment, '任务将在当前标的完成后暂停');
  }

  function resumeSecurityEnrichment() {
    return runSecurityEnrichmentAction('resume', quantApi.resumeSecurityEnrichment, '官方资料补全任务已继续');
  }

  function retrySecurityEnrichment() {
    return runSecurityEnrichmentAction('retry', quantApi.retrySecurityEnrichment, '失败项重试任务已启动');
  }

  async function loadSecurityEnrichmentStatus() {
    try {
      const wasRunning = securityEnrichmentStatus.running;
      Object.assign(securityEnrichmentStatus, (await quantApi.getSecurityEnrichmentStatus()).data || {});
      if (statusPollingActive && securityEnrichmentStatus.running && !securityEnrichmentStatusTimer) {
        securityEnrichmentStatusTimer = setInterval(loadSecurityEnrichmentStatus, 3000);
      } else if (!securityEnrichmentStatus.running && securityEnrichmentStatusTimer) {
        clearInterval(securityEnrichmentStatusTimer);
        securityEnrichmentStatusTimer = undefined;
        if (wasRunning) {
          const text = securityEnrichmentStatus.message || '官方资料补全任务已结束';
          securityEnrichmentStatus.failedCount || securityEnrichmentStatus.lastError ? message.warning(text, 8) : message.success(text, 6);
          scheduleListRefresh();
        }
      }
    } catch (error) { smartSentry.captureError(error); }
  }

  async function openFinancialBackfill() {
    financialBackfillVisible.value = true;
    await nextTick();
    loadFinancialBackfillStatus();
  }

  async function openConceptSync() {
    conceptSyncVisible.value = true;
    await loadConceptSyncStatus();
  }

  async function runConceptSyncAction(action, request, successText) {
    conceptSyncAction.value = action;
    try {
      const result = await request();
      message.success(result.msg || successText);
      await loadConceptSyncStatus();
    } catch (error) {
      const errorMessage = error?.data?.msg || error?.response?.data?.msg || error?.msg || error?.message;
      message.error(errorMessage || '概念板块成分同步启动失败，请检查后端服务和数据源配置');
      smartSentry.captureError(error);
    }
    finally { conceptSyncAction.value = ''; }
  }

  async function loadConceptSyncStatus() {
    try {
      const wasRunning = conceptSyncStatus.running;
      Object.assign(conceptSyncStatus, (await quantApi.getConceptSyncStatus()).data || {});
      if (statusPollingActive && conceptSyncStatus.running && !conceptSyncStatusTimer) {
        conceptSyncStatusTimer = setInterval(loadConceptSyncStatus, 3000);
      } else if (!conceptSyncStatus.running && conceptSyncStatusTimer) {
        clearInterval(conceptSyncStatusTimer);
        conceptSyncStatusTimer = undefined;
        if (wasRunning) {
          const text = conceptSyncStatus.message || '概念板块成分同步任务已结束';
          conceptSyncStatus.failedConceptCount ? message.warning(text, 8) : message.success(text, 8);
          scheduleListRefresh();
        }
      }
    } catch (error) { smartSentry.captureError(error); }
  }

  async function runFinancialBackfillAction(action, request, successText) {
    financialBackfillAction.value = action;
    try {
      const result = await request();
      message.success(result.msg || successText);
      await loadFinancialBackfillStatus();
    } catch (error) { smartSentry.captureError(error); }
    finally { financialBackfillAction.value = ''; }
  }

  function startFinancialBackfill() {
    return runFinancialBackfillAction('start', quantApi.startFinancialCoverageBackfill, '基本面覆盖补齐已启动');
  }

  function startFinancialReportPeriodBackfill() {
    if (!financialReportDate.value) {
      message.warning('请选择需要补齐的财务报告期');
      return undefined;
    }
    return runFinancialBackfillAction(
      'report-period',
      () => quantApi.startFinancialReportPeriodBackfill(financialReportDate.value),
      `${financialReportDate.value} 报告期增量补齐已启动`,
    );
  }

  function stopFinancialBackfill() {
    return runFinancialBackfillAction('stop', quantApi.stopFinancialCoverageBackfill, '任务将在当前请求完成后停止');
  }

  async function loadFinancialBackfillStatus() {
    try {
      const wasRunning = financialBackfillStatus.running;
      Object.assign(financialBackfillStatus, (await quantApi.getFinancialCoverageBackfillStatus()).data || {});
      if (statusPollingActive && financialBackfillStatus.running && !financialBackfillStatusTimer) {
        financialBackfillStatusTimer = setInterval(loadFinancialBackfillStatus, 3000);
      } else if (!financialBackfillStatus.running && financialBackfillStatusTimer) {
        clearInterval(financialBackfillStatusTimer);
        financialBackfillStatusTimer = undefined;
        if (wasRunning) {
          const text = financialBackfillStatus.message || '基本面覆盖补齐任务已结束';
          (financialBackfillStatus.reportPeriodMode
            ? Number(financialBackfillStatus.failedCount || 0) === 0
            : Number(financialBackfillStatus.coveragePct || 0) >= 70)
            ? message.success(text, 8)
            : message.warning(text, 10);
          scheduleListRefresh();
        }
      }
    } catch (error) { smartSentry.captureError(error); }
  }

  async function openStatusHistoryBackfill() {
    statusHistoryBackfillVisible.value = true;
    await loadStatusHistoryBackfillStatus();
  }

  async function startStatusHistoryBackfill(retryFailedOnly) {
    const [startDate, endDate] = statusHistoryBackfillRange.value || [];
    if (!startDate || !endDate) {
      message.warning('请选择历史ST状态回填的起止日期');
      return;
    }
    statusHistoryBackfillAction.value = retryFailedOnly ? 'retry' : 'start';
    try {
      const result = await quantApi.startSecurityStatusHistoryBackfill({ startDate, endDate, retryFailedOnly });
      message.success(result.msg || (retryFailedOnly ? '失败项重试已启动' : '历史ST状态回填已启动'));
      await loadStatusHistoryBackfillStatus();
    } catch (error) { smartSentry.captureError(error); }
    finally { statusHistoryBackfillAction.value = ''; }
  }

  async function pauseStatusHistoryBackfill() {
    statusHistoryBackfillAction.value = 'pause';
    try {
      const result = await quantApi.pauseSecurityStatusHistoryBackfill();
      message.success(result.msg || '任务将在当前批次完成后暂停');
      await loadStatusHistoryBackfillStatus();
    } catch (error) { smartSentry.captureError(error); }
    finally { statusHistoryBackfillAction.value = ''; }
  }

  async function loadStatusHistoryBackfillStatus() {
    try {
      const wasRunning = statusHistoryBackfillStatus.running;
      Object.assign(statusHistoryBackfillStatus, (await quantApi.getSecurityStatusHistoryBackfillStatus()).data || {});
      if (statusPollingActive && statusHistoryBackfillStatus.running && !statusHistoryBackfillStatusTimer) {
        statusHistoryBackfillStatusTimer = setInterval(loadStatusHistoryBackfillStatus, 3000);
      } else if (!statusHistoryBackfillStatus.running && statusHistoryBackfillStatusTimer) {
        clearInterval(statusHistoryBackfillStatusTimer);
        statusHistoryBackfillStatusTimer = undefined;
        if (wasRunning) {
          Number(statusHistoryBackfillStatus.coveragePct || 0) >= 90
            ? message.success(statusHistoryBackfillStatus.message || '历史状态覆盖已达到门槛', 8)
            : message.warning(statusHistoryBackfillStatus.message || '历史状态回填已结束', 10);
          await loadStatusHistoryCoverage();
        }
      }
    } catch (error) { smartSentry.captureError(error); }
  }

  async function startCurrentIndustrySync() {
    try {
      const result = await quantApi.startCurrentIndustrySync();
      message.success(result.msg || '当前行业同步任务已启动');
      await loadCurrentIndustrySyncStatus();
    } catch (error) { smartSentry.captureError(error); }
  }

  async function loadCurrentIndustrySyncStatus() {
    try {
      const wasRunning = currentIndustrySyncStatus.running;
      Object.assign(currentIndustrySyncStatus, (await quantApi.getCurrentIndustrySyncStatus()).data || {});
      if (statusPollingActive && currentIndustrySyncStatus.running && !currentIndustrySyncStatusTimer) {
        currentIndustrySyncStatusTimer = setInterval(loadCurrentIndustrySyncStatus, 3000);
      } else if (!currentIndustrySyncStatus.running && currentIndustrySyncStatusTimer) {
        clearInterval(currentIndustrySyncStatusTimer);
        currentIndustrySyncStatusTimer = undefined;
        if (wasRunning) {
          currentIndustrySyncStatus.success
            ? message.success(currentIndustrySyncStatus.message || '当前行业同步完成', 8)
            : message.warning(currentIndustrySyncStatus.message || '当前行业同步失败', 10);
          scheduleListRefresh();
        }
      }
    } catch (error) { smartSentry.captureError(error); }
  }

  function disableIndustryBackfillDate(current) {
    return current && !current.isBefore(dayjs(), 'day');
  }

  async function openIndustryBackfill() {
    industryBackfillVisible.value = true;
    await loadIndustryBackfillStatus();
  }

  async function startIndustryBackfill() {
    const [startDate, endDate] = industryBackfillRange.value || [];
    if (!startDate || !endDate) {
      message.warning('请选择历史行业回填的起止日期');
      return;
    }
    industryBackfillStarting.value = true;
    try {
      const result = await quantApi.startIndustryHistoryBackfill({ startDate, endDate, stepMonths: industryBackfillStepMonths.value });
      message.success(result.msg || '历史行业回填任务已启动');
      await loadIndustryBackfillStatus();
    } catch (error) { smartSentry.captureError(error); }
    finally { industryBackfillStarting.value = false; }
  }

  async function pauseIndustryBackfill() {
    industryBackfillStarting.value = true;
    try {
      const result = await quantApi.stopIndustryHistoryBackfill();
      message.info(result.msg || '历史行业回填将在当前观察日完成后暂停');
      await loadIndustryBackfillStatus();
    } catch (error) { smartSentry.captureError(error); }
    finally { industryBackfillStarting.value = false; }
  }

  async function loadIndustryBackfillStatus() {
    try {
      const wasRunning = industryBackfillStatus.running;
      Object.assign(industryBackfillStatus, (await quantApi.getIndustryHistoryBackfillStatus()).data || {});
      if (statusPollingActive && industryBackfillStatus.running && !industryBackfillStatusTimer) {
        industryBackfillStatusTimer = setInterval(loadIndustryBackfillStatus, 3000);
      } else if (!industryBackfillStatus.running && industryBackfillStatusTimer) {
        clearInterval(industryBackfillStatusTimer);
        industryBackfillStatusTimer = undefined;
        if (wasRunning) {
          const text = industryBackfillStatus.message || '历史行业回填任务已结束';
          industryBackfillStatus.lastError ? message.warning(text, 8) : message.success(text, 6);
        }
      }
    } catch (error) { smartSentry.captureError(error); }
  }
  async function syncZhituSecurities() {
    syncingZhitu.value = true;
    try {
      const result = await quantApi.syncZhituSecurities();
      message.success(result.msg || 'A股清单同步完成');
          scheduleListRefresh();
    } catch (error) { smartSentry.captureError(error); }
    finally { syncingZhitu.value = false; }
  }

  async function startZhituBatchRefresh() {
    try {
      const result = await quantApi.startZhituBatchRefresh();
      message.success(result.msg || '已启动公司资料后台补全');
      await loadZhituBatchStatus();
    } catch (error) { smartSentry.captureError(error); }
  }

  async function loadZhituBatchStatus() {
    try {
      const wasRunning = zhituBatchStatus.running;
      Object.assign(zhituBatchStatus, (await quantApi.getZhituBatchRefreshStatus()).data || {});
      if (!zhituBatchStatus.running && zhituBatchStatusTimer) {
        clearInterval(zhituBatchStatusTimer);
        zhituBatchStatusTimer = undefined;
        if (wasRunning) message.success(zhituBatchStatus.message || '公司资料补全完成');
      } else if (statusPollingActive && zhituBatchStatus.running && !zhituBatchStatusTimer) {
        zhituBatchStatusTimer = setInterval(loadZhituBatchStatus, 2000);
      }
    } catch (error) { smartSentry.captureError(error); }
  }

  async function syncDailyKline(record) {
    syncingSecurityId.value = record.securityId;
    try {
      const result = await quantApi.syncKlines({ securityId: record.securityId, count: 1500, adjustType: 'forward' });
      const text = `${record.securityName}：${result.msg || '日K同步完成'}`;
      if (text.includes('明显滞后') || text.includes('注意')) message.warning(text, 6);
      else message.success(text);
      await loadData();
    } catch (error) { smartSentry.captureError(error); }
    finally { syncingSecurityId.value = undefined; }
  }

  async function startBatchKlineSync() {
    await quantApi.startBatchKlineSync();
    message.success('已启动全部标的日K后台同步');
    await loadBatchSyncStatus();
  }

  async function pauseBatchKlineSync() {
    batchSyncPauseLoading.value = true;
    try {
      const result = await quantApi.stopBatchKlineSync();
      message.info(result.msg || '日K同步将在当前批次完成后暂停');
      await loadBatchSyncStatus();
    } catch (error) { smartSentry.captureError(error); }
    finally { batchSyncPauseLoading.value = false; }
  }

  async function startFullBatchKlineSync() {
    await quantApi.startFullBatchKlineSync();
    message.success('已启动完整日K后台同步，目标为每只标的最近1500根');
    await loadBatchSyncStatus();
  }

  async function retryIncompleteKlineSync() {
    await quantApi.retryIncompleteKlineSync();
    message.success('已启动失败/不完整标的重试，完整标的会自动跳过');
    await loadBatchSyncStatus();
  }

  async function checkDataQuality() {
    qualityChecking.value = true;
    try {
      const result = await quantApi.checkKlineDataQuality();
      message.success(result.msg || '已启动后台数据质量检查');
      await loadQualityCheckStatus();
    } catch (error) { smartSentry.captureError(error); }
    finally { qualityChecking.value = false; }
  }

  async function loadQualityCheckStatus() {
    try {
      const wasRunning = qualityCheckStatus.running;
      Object.assign(qualityCheckStatus, (await quantApi.getKlineDataQualityStatus()).data || {});
      if (statusPollingActive && qualityCheckStatus.running && !qualityCheckStatusTimer) {
        qualityCheckStatusTimer = setInterval(loadQualityCheckStatus, 3000);
      } else if (!qualityCheckStatus.running && qualityCheckStatusTimer) {
        clearInterval(qualityCheckStatusTimer);
        qualityCheckStatusTimer = undefined;
        scheduleListRefresh();
        if (wasRunning) {
          qualityCheckStatus.lastError
            ? message.warning(qualityCheckStatus.message || '数据质量检查异常结束', 8)
            : message.success(qualityCheckStatus.message || '数据质量检查完成', 8);
        }
      }
    } catch (error) { smartSentry.captureError(error); }
  }

  async function loadBatchSyncStatus() {
    try {
      Object.assign(batchSyncStatus, (await quantApi.getBatchKlineSyncStatus()).data || {});
      if (!batchSyncStatus.running && batchStatusTimer) {
        clearInterval(batchStatusTimer);
        batchStatusTimer = undefined;
        scheduleListRefresh();
        await loadQualityCheckStatus();
      } else if (statusPollingActive && batchSyncStatus.running && !batchStatusTimer) {
        batchStatusTimer = setInterval(loadBatchSyncStatus, 5000);
      }
    } catch (error) { smartSentry.captureError(error); }
  }

  async function openTaskHistory() {
    taskHistoryVisible.value = true;
    taskHistoryTab.value = 'kline';
    selectedTask.value = undefined;
    selectedSecurityTask.value = undefined;
    taskDetails.value = [];
    securityTaskDetails.value = [];
    await Promise.all([loadKlineTaskHistory(), loadSecurityTaskHistory()]);
  }

  async function loadKlineTaskHistory() {
    taskHistoryLoading.value = true;
    try { taskHistory.value = (await quantApi.getKlineSyncTasks()).data || []; }
    catch (error) { smartSentry.captureError(error); }
    finally { taskHistoryLoading.value = false; }
  }

  async function loadTaskDetails(task) {
    selectedTask.value = task;
    taskDetailLoading.value = true;
    try { taskDetails.value = (await quantApi.getKlineSyncTaskDetails(task.taskId)).data || []; }
    catch (error) { smartSentry.captureError(error); }
    finally { taskDetailLoading.value = false; }
  }

  async function loadSecurityTaskHistory() {
    securityTaskHistoryLoading.value = true;
    try { securityTaskHistory.value = (await quantApi.getSecuritySyncTasks()).data || []; }
    catch (error) { smartSentry.captureError(error); }
    finally { securityTaskHistoryLoading.value = false; }
  }

  async function loadSecurityTaskDetails(task) {
    selectedSecurityTask.value = task;
    securityTaskDetailLoading.value = true;
    try { securityTaskDetails.value = (await quantApi.getSecuritySyncTaskDetails(task.taskId)).data || []; }
    catch (error) { smartSentry.captureError(error); }
    finally { securityTaskDetailLoading.value = false; }
  }
  async function loadGroups() {
    const result = await quantApi.listWatchlistGroups();
    groups.value = result.data;
  }

  async function openAdd(record) {
    selectedSecurity.value = record;
    await loadGroups();
    selectedGroupId.value = groups.value[0]?.groupId;
    addVisible.value = true;
  }

  async function addToWatchlist() {
    if (!selectedGroupId.value) return message.warning('请选择自选分组');
    await quantApi.addWatchlistItem({ groupId: selectedGroupId.value, securityId: selectedSecurity.value.securityId });
    message.success('已加入自选');
    addVisible.value = false;
  }

  async function openZhituData(record) {
    selectedZhituSecurity.value = record;
    zhituTab.value = 'quote';
    limitDateRange.value = [];
    limitPage.value = 1;
    zhituVisible.value = true;
    await loadZhituData();
  }

  async function loadZhituData() {
    zhituLoading.value = true;
    try { Object.assign(zhituData, blankZhituData(), (await quantApi.getZhituStockData(selectedZhituSecurity.value.securityId)).data || {}); }
    catch (error) { smartSentry.captureError(error); }
    finally { zhituLoading.value = false; }
  }

  async function refreshZhituData() {
    zhituRefreshing.value = true;
    try {
      Object.assign(zhituData, blankZhituData(), (await quantApi.refreshZhituStockData(selectedZhituSecurity.value.securityId)).data || {});
      message.success('第三方补充资料已更新');
    } catch (error) { smartSentry.captureError(error); }
    finally { zhituRefreshing.value = false; }
  }

  function formatNumber(value) { return value == null || value === '' ? '-' : Number(value).toFixed(2); }
  function formatPercent(value) { return value == null || value === '' ? '-' : `${Number(value) > 0 ? '+' : ''}${Number(value).toFixed(2)}%`; }
  function formatAmount(value) {
    const number = Number(value);
    if (!Number.isFinite(number)) return '-';
    if (Math.abs(number) >= 100000000) return `${(number / 100000000).toFixed(2)}亿`;
    if (Math.abs(number) >= 10000) return `${(number / 10000).toFixed(2)}万`;
    return number.toFixed(2);
  }
  function priceValueClass(value) { return Number(value) > 0 ? 'quote-up' : Number(value) < 0 ? 'quote-down' : ''; }
  function resetLimitPage() { limitPage.value = 1; }
  function clearLimitDateRange() { limitDateRange.value = []; limitPage.value = 1; }
  function changeLimitTable(pagination) {
    limitPage.value = pagination.current || 1;
    limitPageSize.value = pagination.pageSize || 20;
  }

  function openKline(record) { klineDrawer.value.show(record); }

  function loadBackgroundStatuses(force = false) {
    if (!force && Date.now() - backgroundStatusLoadedAt < 5_000) return Promise.resolve();
    backgroundStatusLoadedAt = Date.now();
    return Promise.allSettled([
      loadStatusHistoryBackfillStatus(), loadBatchSyncStatus(), loadQualityCheckStatus(),
      loadZhituBatchStatus(), loadSecuritySyncStatus(), loadSecurityEnrichmentStatus(),
      loadFinancialBackfillStatus(), loadCurrentIndustrySyncStatus(), loadIndustryBackfillStatus(),
      loadConceptSyncStatus(),
    ]);
  }

  // Keep the first list request ahead of non-critical status panels. This
  // reduces connection contention when the page opens after a cold login.
  function scheduleBackgroundLoads() {
    if (backgroundLoadTimer || !statusPollingActive) return;
    backgroundLoadTimer = window.setTimeout(() => {
      backgroundLoadTimer = undefined;
      if (!statusPollingActive) return;
      loadStatusHistoryCoverage();
      loadBackgroundStatuses();
    }, 120);
  }

  function clearStatusPollingTimers() {
    const timers = [
      batchStatusTimer, qualityCheckStatusTimer, securitySyncStatusTimer,
      zhituBatchStatusTimer, industryBackfillStatusTimer, securityEnrichmentStatusTimer,
      financialBackfillStatusTimer, conceptSyncStatusTimer, statusHistoryBackfillStatusTimer, currentIndustrySyncStatusTimer,
    ];
    timers.filter(Boolean).forEach((timer) => clearInterval(timer));
    batchStatusTimer = undefined;
    qualityCheckStatusTimer = undefined;
    securitySyncStatusTimer = undefined;
    zhituBatchStatusTimer = undefined;
    industryBackfillStatusTimer = undefined;
    securityEnrichmentStatusTimer = undefined;
    financialBackfillStatusTimer = undefined;
    conceptSyncStatusTimer = undefined;
    statusHistoryBackfillStatusTimer = undefined;
    currentIndustrySyncStatusTimer = undefined;
    if (listRefreshTimer) {
      clearTimeout(listRefreshTimer);
      listRefreshTimer = undefined;
    }
    if (backgroundLoadTimer) {
      clearTimeout(backgroundLoadTimer);
      backgroundLoadTimer = undefined;
    }
  }

  onMounted(() => {
    statusPollingActive = true;
    loadData();
    scheduleBackgroundLoads();
  });
  onActivated(() => {
    if (!activatedOnce) {
      activatedOnce = true;
      return;
    }
    statusPollingActive = true;
    if (!tableData.value.length && !loading.value) loadData();
    scheduleBackgroundLoads();
  });
  onDeactivated(() => {
    statusPollingActive = false;
    clearStatusPollingTimers();
  });
  onBeforeUnmount(() => {
    statusPollingActive = false;
    clearStatusPollingTimers();
  });
  onBeforeRouteLeave(() => {
    statusPollingActive = false;
    clearStatusPollingTimers();
    masterDataMenuOpen.value = false;
    klineMenuOpen.value = false;
    addVisible.value = false;
    securityEnrichmentVisible.value = false;
    financialBackfillVisible.value = false;
    statusHistoryBackfillVisible.value = false;
    industryBackfillVisible.value = false;
    taskHistoryVisible.value = false;
    zhituVisible.value = false;
  });
</script>

<style scoped lang="less">
  .security-query-panel { margin-bottom: 14px; padding: 14px 16px 0; }
  .security-query-panel :deep(.ant-form-item) { margin-bottom: 14px; }
  .inactive-filter-item :deep(.ant-form-item-control-input-content) { display: flex; align-items: center; gap: 7px; color: #667085; font-size: 12px; white-space: nowrap; }
  .security-center-card :deep(.ant-card-body) { padding: 16px; }
  .security-load-alert { margin: 0 0 12px; }
  .coverage-kpis { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 10px; min-width: 0; }
  .coverage-kpis article { position: relative; min-height: 78px; padding: 13px 14px 12px 16px; border: 1px solid #e6edf5; border-radius: 10px; background: #fff; overflow: hidden; }
  .coverage-kpis article::before { content: ''; position: absolute; inset: 0 auto 0 0; width: 4px; background: #98a2b3; }
  .coverage-kpis span, .coverage-kpis strong, .coverage-kpis small { display: block; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .coverage-kpis span { color: #667085; font-size: 12px; }
  .coverage-kpis strong { margin-top: 4px; color: #202939; font-size: 18px; font-variant-numeric: tabular-nums; }
  .coverage-kpis small { margin-top: 4px; color: #8a94a3; font-size: 12px; }
  .coverage-kpis .brand::before { background: #b42330; }
  .coverage-kpis .info::before { background: #1677ff; }
  .coverage-kpis .bond::before { background: #d48806; }
  .coverage-kpis .ok::before { background: #16845b; }
  .coverage-kpis .warn::before { background: #d48806; }
  .security-toolbar { display: flex; align-items: center; justify-content: space-between; gap: 12px 20px; padding: 12px; border: 1px solid #e6ebf0; border-radius: 8px; margin-bottom: 12px; background: #fbfcfe; }
  .security-toolbar-actions, .security-toolbar-meta { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; min-width: 0; }
  .security-toolbar-meta { flex: 1 1 360px; justify-content: flex-end; }
  .security-toolbar :deep(.ant-btn) { height: 34px; border-radius: 6px; }
  .security-toolbar :deep(.ant-btn-primary) { box-shadow: 0 2px 5px rgb(22 119 255 / 18%); }
  .toolbar-divider { width: 1px; height: 24px; margin: 0 2px; background: #dce3ea; }
  .dropdown-arrow { margin-left: 4px; color: #8a94a3; font-size: 11px; }
  .security-action-menu { min-width: 230px; padding: 5px; }
  .security-action-menu :deep(.ant-dropdown-menu-item) { display: flex; align-items: center; gap: 9px; min-height: 36px; border-radius: 5px; }
  .security-action-menu :deep(.anticon) { width: 16px; color: #667085; }
  .industry-backfill-note { display: flex; align-items: center; gap: 8px; margin: 0 0 12px; padding: 9px 12px; border: 1px solid #b7d5ff; border-radius: 8px; background: #f0f7ff; color: #31547a; }
  .industry-backfill-note span { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .industry-backfill-note strong { font-variant-numeric: tabular-nums; white-space: nowrap; }
  .industry-backfill-alert { margin-bottom: 18px; }
  .financial-report-period-row { display: flex; align-items: center; gap: 10px; margin: -4px 0 16px; color: #526070; font-size: 12px; }
  .financial-report-period-note { min-width: 0; color: #8a94a3; }
  .industry-backfill-form { display: grid; grid-template-columns: minmax(0, 2fr) minmax(180px, 1fr); gap: 14px; }
  .industry-backfill-status { padding: 14px; border: 1px solid #e6edf5; border-radius: 8px; background: #f8fafc; }
  .industry-backfill-status-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 10px; }
  .industry-backfill-metrics { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 8px; margin: 10px 0; }
  .industry-backfill-metrics span { padding: 8px; border-radius: 6px; background: #fff; color: #667085; font-size: 12px; text-align: center; }
  .industry-backfill-metrics strong { display: block; margin-top: 2px; color: #202939; font-size: 15px; font-variant-numeric: tabular-nums; }
  .industry-backfill-status p { margin: 6px 0 0; color: #667085; font-size: 12px; }
  .security-enrichment-note { border-color: #b9dfd2; background: #f2faf7; color: #245f4c; }
  .security-enrichment-metrics { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 8px; margin: 10px 0; }
  .security-enrichment-metrics span { padding: 8px; border-radius: 6px; background: #fff; color: #667085; font-size: 12px; text-align: center; }
  .security-enrichment-metrics strong { display: block; margin-top: 2px; color: #202939; font-size: 15px; font-variant-numeric: tabular-nums; }
  .security-table :deep(.ant-table-thead > tr > th) { padding: 7px 8px; background: #f6f8fb; color: #526070; font-weight: 650; line-height: 1.25; }
  .security-table :deep(.ant-table-tbody > tr > td) { padding: 5px 8px; vertical-align: middle; line-height: 1.3; }
  .security-table :deep(.ant-table-tbody > tr:hover > td) { background: #f7faf9; }
  .security-table :deep(.security-row-main-board > td:first-child) { box-shadow: inset 3px 0 0 #1677ff; }
  .security-table :deep(.security-row-quality-warning > td:first-child) { box-shadow: inset 3px 0 0 #faad14; }
  .security-table :deep(.ant-tag) { margin-inline-end: 0; line-height: 20px; }
  .security-cell { display: flex; min-width: 0; flex-direction: column; gap: 1px; line-height: 1.25; }
  .security-cell.is-clickable { cursor: pointer; }
  .security-cell.is-clickable:hover strong { color: #b42330; }
  .security-cell strong { overflow: hidden; color: #202939; text-overflow: ellipsis; white-space: nowrap; }
  .security-cell span { color: #667085; font-size: 12px; }
  .security-cell small { width: fit-content; max-width: 140px; padding: 0 6px; border-radius: 999px; background: #f2f4f7; color: #667085; font-size: 11px; line-height: 18px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .row-action-group { display: flex; align-items: center; flex-wrap: nowrap; gap: 4px; white-space: nowrap; }
  .row-action-group :deep(.ant-btn) { height: 24px; padding-inline: 4px; font-size: 12px; line-height: 22px; }
  .row-action-group :deep(.ant-btn-primary.ant-btn-background-ghost) { padding-inline: 7px; color: #b42330; border-color: #f0b4ba; background: #fffafa; }
  .coverage-panel { display: grid; grid-template-columns: minmax(220px, 300px) minmax(420px, 1fr) auto; align-items: start; gap: 12px 14px; padding: 12px 14px; border: 1px solid #e6edf5; border-radius: 8px; margin-bottom: 12px; background: linear-gradient(135deg, #f8fbff 0%, #f7faf9 100%); }
  .coverage-main { display: flex; flex-direction: column; gap: 2px; }
  .coverage-main span, .coverage-time { color: #7a8089; font-size: 12px; }
  .coverage-time { grid-column: 3; grid-row: 1 / 3; white-space: nowrap; }
  .coverage-main strong { color: #172b3a; font-size: 24px; line-height: 1.15; }
  .coverage-main em { color: #59636e; font-size: 12px; font-style: normal; }
  .status-history-panel { display: grid; grid-template-columns: minmax(190px, auto) minmax(360px, 1fr) auto; align-items: center; gap: 8px 18px; margin-bottom: 12px; padding: 10px 14px; border: 1px solid #eadfc4; border-radius: 8px; background: #fffdf7; }
  .status-history-summary, .status-history-counts, .status-history-actions { display: flex; align-items: center; gap: 10px; }
  .status-history-summary span, .status-history-counts span, .status-history-note { color: #667085; font-size: 12px; }
  .status-history-summary strong { color: #8a6116; font-size: 20px; font-variant-numeric: tabular-nums; }
  .status-history-counts strong { color: #344054; font-variant-numeric: tabular-nums; }
  .status-history-actions { justify-content: flex-end; }
  .status-history-note { grid-column: 1 / -1; overflow-wrap: anywhere; }
  .coverage-types { grid-column: 1 / 3; display: flex; flex-wrap: wrap; gap: 6px; }
  .coverage-types :deep(.ant-tag) { margin-inline-end: 0; }
  .table-toolbar { display: flex; align-items: center; flex-wrap: wrap; gap: 10px; margin-bottom: 12px; }
  .toolbar-note { min-width: 0; color: #7a8089; font-size: 12px; line-height: 20px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .zhitu-batch-note { display: flex; align-items: center; gap: 8px; padding: 8px 11px; border-left: 3px solid #0f766e; margin: -2px 0 12px; background: #f3f8f7; color: #52616a; font-size: 12px; line-height: 20px; }
  .zhitu-batch-note :deep(.anticon) { flex: none; color: #0f766e; }
  .ml8 { margin-left: 8px; }
  .muted { color: #a0a7b2; }
  .quality-detail-tags { display: flex; flex-wrap: wrap; gap: 4px; }
  .quality-detail-tags :deep(.ant-tag) { margin-inline-end: 0; font-size: 12px; }
  .zhitu-title { display: flex; align-items: baseline; gap: 10px; min-width: 0; }
  .zhitu-title strong { overflow: hidden; color: #172b3a; font-size: 16px; text-overflow: ellipsis; white-space: nowrap; }
  .zhitu-title span { flex: none; color: #7a8089; font-size: 12px; font-weight: 400; }
  .zhitu-status { display: grid; grid-template-columns: minmax(220px, 1fr) minmax(280px, 1.15fr); align-items: center; gap: 28px; padding: 18px; border: 1px solid #dfe8e5; border-radius: 6px; margin-top: 4px; background: #f7faf9; }
  .status-copy { display: flex; flex-direction: column; gap: 7px; color: #69737d; font-size: 12px; }
  .status-tags { display: flex; flex-wrap: wrap; gap: 6px; }
  .status-tags :deep(.ant-tag) { margin-inline-end: 0; }
  .quota-panel { display: flex; min-width: 0; flex-direction: column; gap: 6px; padding: 2px 0; }
  .quota-header, .quota-foot { display: flex; align-items: center; justify-content: space-between; gap: 16px; color: #59636e; font-size: 12px; line-height: 18px; }
  .quota-header strong { color: #172b3a; white-space: nowrap; }
  .quota-progress { display: block; width: 100%; padding: 1px 0; margin: 0; line-height: normal; }
  .quota-progress :deep(.ant-progress-outer) { display: block; width: 100%; padding: 0; margin: 0; }
  .quota-foot { color: #87919b; font-size: 11px; }
  .zhitu-notice { margin-top: 10px; }
  .zhitu-tabs { margin-top: 8px; }
  .zhitu-tabs :deep(.ant-tabs-nav) { margin-bottom: 8px; }
  .zhitu-section { min-width: 0; padding-bottom: 8px; }
  .drawer-section-title { display: flex; align-items: baseline; justify-content: space-between; gap: 14px; margin: 12px 0 10px; color: #172b3a; font-size: 15px; font-weight: 600; }
  .drawer-section-title > div { display: flex; align-items: center; gap: 7px; }
  .drawer-section-title > div :deep(.anticon) { color: #0f766e; }
  .drawer-section-title span { color: #87919b; font-size: 12px; font-weight: 400; }
  .quote-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); border: 1px solid #e3e8eb; border-radius: 6px; }
  .quote-metric { display: flex; flex-direction: column; justify-content: center; min-height: 82px; padding: 12px 16px; border-right: 1px solid #edf0f3; }
  .quote-metric:last-child { border-right: 0; }
  .quote-metric span { color: #7a8089; font-size: 12px; }
  .quote-metric strong { overflow: hidden; margin-top: 5px; color: #172b3a; font-size: 22px; line-height: 1.2; text-overflow: ellipsis; white-space: nowrap; }
  .quote-up { color: #cf1322 !important; }
  .quote-down { color: #07885a !important; }
  .quote-details { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); margin-top: 12px; border-top: 1px solid #edf0f3; border-left: 1px solid #edf0f3; }
  .quote-details > div { display: flex; flex-direction: column; gap: 4px; min-width: 0; padding: 10px 12px; border-right: 1px solid #edf0f3; border-bottom: 1px solid #edf0f3; }
  .quote-details span, .profile-block > span { color: #7a8089; font-size: 12px; }
  .quote-details strong { overflow: hidden; color: #333d47; font-size: 13px; text-overflow: ellipsis; white-space: nowrap; }
  .intraday-band { display: flex; align-items: center; justify-content: space-between; gap: 16px; min-height: 62px; padding: 11px 14px; border-left: 3px solid #d48806; background: #fffaf0; }
  .intraday-band > div:first-child { display: flex; align-items: center; gap: 7px; color: #6f6556; font-size: 12px; }
  .intraday-prices { display: flex; align-items: center; flex-wrap: wrap; gap: 14px; color: #7a7369; font-size: 12px; }
  .intraday-prices strong { margin-left: 3px; color: #332e28; font-size: 13px; }
  .profile-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); border-top: 1px solid #e7ebef; border-left: 1px solid #e7ebef; margin: 0; }
  .profile-grid > div { display: grid; grid-template-columns: 90px minmax(0, 1fr); min-height: 44px; border-right: 1px solid #e7ebef; border-bottom: 1px solid #e7ebef; }
  .profile-grid > div.wide { grid-column: 1 / -1; }
  .profile-grid dt, .profile-grid dd { display: flex; align-items: center; min-width: 0; padding: 9px 11px; margin: 0; overflow-wrap: anywhere; }
  .profile-grid dt { background: #f7f8fa; color: #727b85; font-size: 12px; }
  .profile-grid dd { color: #343d46; font-size: 13px; }
  .profile-block { margin-top: 14px; }
  .profile-block p { max-height: 150px; overflow-y: auto; margin: 6px 0 0; color: #59636e; font-size: 13px; line-height: 1.7; }
  .concept-tags { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 7px; }
  .concept-tags :deep(.ant-tag) { margin-inline-end: 0; }
  .table-note { margin-bottom: 10px; }
  .limit-toolbar { display: flex; align-items: center; flex-wrap: wrap; gap: 10px; margin-bottom: 10px; }
  .limit-toolbar > span { color: #7a8089; font-size: 12px; }
  .zhitu-empty { padding-top: 80px; }
  @media (max-width: 1180px) { .coverage-panel, .status-history-panel { grid-template-columns: 1fr; } .coverage-types, .coverage-time { grid-column: auto; grid-row: auto; } .coverage-kpis { grid-template-columns: repeat(2, minmax(0, 1fr)); } .status-history-actions { justify-content: flex-start; } }
  @media (max-width: 700px) {
    .security-toolbar { align-items: stretch; flex-direction: column; }
    .security-toolbar-actions, .security-toolbar-meta { width: 100%; justify-content: flex-start; }
    .security-toolbar-meta { flex-basis: auto; }
    .toolbar-note { flex: 1 1 100%; white-space: normal; }
    .toolbar-divider { display: none; }
    .industry-backfill-form { grid-template-columns: 1fr; gap: 0; }
    .industry-backfill-metrics { grid-template-columns: 1fr 1fr; }
    .security-enrichment-metrics { grid-template-columns: 1fr 1fr; }
    .industry-backfill-note span { white-space: normal; }
    .zhitu-title { align-items: flex-start; flex-direction: column; gap: 2px; }
    .zhitu-status { grid-template-columns: 1fr; gap: 16px; padding: 16px; }
    .quote-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .quote-metric:nth-child(2) { border-right: 0; }
    .quote-metric:nth-child(-n + 2) { border-bottom: 1px solid #edf0f3; }
    .quote-details { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .intraday-band, .intraday-band > div:first-child { align-items: flex-start; flex-direction: column; }
    .profile-grid { grid-template-columns: 1fr; }
    .profile-grid > div.wide { grid-column: auto; }
    .drawer-section-title { align-items: flex-start; flex-direction: column; gap: 3px; }
    .limit-toolbar :deep(.ant-picker) { width: 100%; }
  }
</style>

