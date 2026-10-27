<template>
  <div class="decision-page">
    <header class="page-toolbar">
      <div>
        <h1>个股决策</h1>
        <p>持仓、风控、量价评分与历史验证</p>
      </div>
      <div class="toolbar-actions">
        <a-tooltip title="刷新持仓行情"><a-button :loading="overviewLoading" @click="loadOverview(true)"><ReloadOutlined /></a-button></a-tooltip>
        <a-button @click="openSetting"><SettingOutlined />账户设置</a-button>
        <a-button type="primary" @click="openPosition"><PlusOutlined />录入持仓</a-button>
      </div>
    </header>

    <section class="account-summary">
      <div class="summary-item"><span>账户总资金</span><strong>{{ formatMoney(overview.setting?.totalCapital) }}</strong></div>
      <div class="summary-item"><span>当前市值</span><strong>{{ formatMoney(overview.totalMarketValue) }}</strong></div>
      <div class="summary-item"><span>持仓盈亏</span><strong :class="profitClass(overview.totalProfitAmount)">{{ signedMoney(overview.totalProfitAmount) }}</strong></div>
      <div class="summary-item"><span>总仓位</span><strong>{{ formatPct(overview.totalPositionPct) }}</strong><small>上限 {{ formatPct(overview.setting?.maxTotalPositionPct) }}</small></div>
    </section>

    <a-alert class="research-alert" type="info" show-icon message="决策来自规则化量价模型，仅用于研究；系统不连接券商，也不会自动下单。" />
    <a-alert v-if="pageError" class="page-error" type="error" show-icon :message="pageError">
      <template #action><a-button size="small" @click="reloadDecisionPage">重新加载</a-button></template>
    </a-alert>

    <a-tabs v-model:activeKey="activeTab" class="decision-tabs" @change="handleTabChange">
      <a-tab-pane key="positions" tab="现有持仓">
        <a-table row-key="positionId" :loading="overviewLoading" :columns="positionColumns" :data-source="overview.positions" :scroll="{ x: 1380 }">
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'security'">
              <div class="security-cell"><strong>{{ record.securityName }}</strong><span>{{ record.symbol }} · {{ securityTypeName(record.securityType) }}</span></div>
            </template>
            <template v-else-if="column.dataIndex === 'positionAmount'">{{ formatMoney(record.positionAmount) }}</template>
            <template v-else-if="column.dataIndex === 'costPrice'">{{ formatPrice(record.costPrice) }}</template>
            <template v-else-if="column.dataIndex === 'currentPrice'">
              <a-tooltip :title="record.delayedFlag ? '实时行情不可用或已延迟，当前显示最近可用价格' : 'TickFlow实时行情'">
                <span>{{ formatPrice(record.currentPrice) }}</span><ClockCircleOutlined v-if="record.delayedFlag" class="delay-icon" />
              </a-tooltip>
            </template>
            <template v-else-if="column.dataIndex === 'marketValue'">{{ formatMoney(record.marketValue) }}</template>
            <template v-else-if="column.dataIndex === 'profitAmount'"><span :class="profitClass(record.profitAmount)">{{ signedMoney(record.profitAmount) }}</span></template>
            <template v-else-if="column.dataIndex === 'profitPct'"><span :class="profitClass(record.profitPct)">{{ signedPct(record.profitPct) }}</span></template>
            <template v-else-if="column.dataIndex === 'positionPct'">{{ formatPct(record.positionPct) }}</template>
            <template v-else-if="column.dataIndex === 'action'">
              <a-space>
                <a-tooltip title="生成买卖建议"><a-button type="text" size="small" @click="analyzePosition(record)"><LineChartOutlined />分析</a-button></a-tooltip>
                <a-tooltip title="查看K线走势"><a-button type="text" size="small" @click="openKline(record)">K线</a-button></a-tooltip>
                <a-tooltip title="编辑持仓"><a-button type="text" size="small" @click="editPosition(record)"><EditOutlined /></a-button></a-tooltip>
                <a-tooltip title="删除持仓"><a-button type="text" danger size="small" @click="removePosition(record)"><DeleteOutlined /></a-button></a-tooltip>
              </a-space>
            </template>
          </template>
          <template #emptyText><a-empty description="尚未录入持仓"><a-button type="primary" @click="openPosition">录入第一笔持仓</a-button></a-empty></template>
        </a-table>
      </a-tab-pane>

      <a-tab-pane key="candidates" tab="量化候选池">
        <QuantCandidatePool @analyze="analyzeCandidate" @open-kline="openKline" @add-watchlist="openAddWatchlist" />
      </a-tab-pane>

      <a-tab-pane key="analysis" tab="决策分析">
        <div class="analysis-toolbar">
          <div class="target-picker" @click="openSecuritySearch('analysis')">
            <SearchOutlined />
            <div v-if="selectedSecurity"><strong>{{ selectedSecurity.securityName }}</strong><span>{{ selectedSecurity.symbol }}</span></div>
            <span v-else>搜索并选择股票、ETF或基金</span>
          </div>
          <a-button type="primary" :disabled="!selectedSecurity" :loading="analysisLoading" @click="runAnalysis(true)"><ThunderboltOutlined />开始分析</a-button>
          <a-button :disabled="!selectedSecurity" @click="openKline(selectedSecurity)"><LineChartOutlined />K线</a-button>
          <a-button :disabled="!selectedSecurity" v-privilege="'quant:watchlist:update'" @click="openAddWatchlist(selectedSecurity)"><PlusOutlined />加入自选</a-button>
        </div>

        <a-empty v-if="!decision" description="选择标的后生成决策" />
        <div v-else class="decision-result">
          <div class="decision-head">
            <div class="decision-title-block">
              <span class="decision-name">{{ decision.securityName }} <small>{{ decision.symbol }}</small></span>
              <div class="decision-meta">{{ decision.quoteDate || '--' }} · {{ decision.horizon }} · {{ decision.heldFlag ? '已持仓' : '未持仓' }}</div>
            </div>
            <div class="decision-action">
              <a-tag :color="actionColor(decision.action)">{{ decision.actionLabel }}</a-tag>
              <strong>{{ decision.totalScore ?? '--' }}<small>/100</small></strong>
              <span>置信度 {{ decision.confidence || '--' }}</span>
            </div>
          </div>

          <IntradayDecisionPanel :security-id="selectedSecurity?.securityId" />
          <IntradayTools :security-id="selectedSecurity?.securityId" />

          <a-alert v-if="!decision.dataSufficient" type="warning" show-icon :message="decision.dataNote" />
          <template v-else>
            <a-alert v-if="decision.buyAllowed === false" class="buy-gate-alert" type="warning" show-icon
              message="统一风控已拦截新增买入" :description="riskGateDescription(decision)" />
            <div class="level-grid">
              <div><span>当前价格</span><strong>{{ formatPrice(decision.currentPrice) }}</strong></div>
              <div><span>参考区间</span><strong>{{ formatPrice(decision.entryLow) }} - {{ formatPrice(decision.entryHigh) }}</strong></div>
              <div class="risk-value"><span>ATR止损</span><strong>{{ formatPrice(decision.stopLoss) }}</strong></div>
              <div><span>第一目标</span><strong>{{ formatPrice(decision.targetPrice1) }}</strong></div>
              <div><span>第二目标</span><strong>{{ formatPrice(decision.targetPrice2) }}</strong></div>
              <div><span>建议仓位</span><strong>{{ formatPct(decision.recommendedPositionPct) }}</strong></div>
            </div>

            <section class="position-plan">
              <div class="position-plan-head">
                <div><h3>仓位操作参考</h3><p>{{ decision.positionPlanDescription }}</p></div>
                <a-tag :color="tradeSideColor(decision.tradeSide)">{{ tradeSideName(decision.tradeSide) }}</a-tag>
              </div>
              <div class="position-plan-grid">
                <div><span>目标仓位</span><strong>{{ formatPct(decision.targetPositionPct) }}</strong></div>
                <div><span>建议{{ decision.tradeSide === 'SELL' ? '卖出' : '买入' }}金额</span><strong>{{ formatMoney(decision.recommendedTradeAmount) }}</strong></div>
                <div><span>建议{{ decision.tradeSide === 'SELL' ? '卖出' : '买入' }}数量</span><strong>{{ formatQuantity(decision.recommendedTradeQuantity) }}</strong></div>
                <div><span>本次操作比例</span><strong>{{ formatPct(decision.operationRatioPct) }}</strong></div>
                <div><span>操作后预计持仓</span><strong>{{ formatQuantity(decision.estimatedRemainingQuantity) }}</strong></div>
                <div><span>操作后预计市值</span><strong>{{ formatMoney(decision.estimatedRemainingAmount) }}</strong></div>
              </div>
              <a-alert type="warning" show-icon message="金额和数量按当前价格估算，未计入实际成交滑点与手续费；下单前请结合可用资金、可卖数量和实时价格确认。" />
            </section>


            <section class="factor-snapshot-card">
              <div>
                <h3>评分追溯</h3>
                <p>{{ decision.factorSnapshotNote || '本次因子评分尚未保存快照' }}</p>
              </div>
              <div class="snapshot-tags">
                <a-tooltip title="用于以后复盘这一次评分。为空通常表示尚未执行快照升级SQL。">
                  <a-tag :color="decision.scoreSnapshotId ? 'blue' : 'orange'">快照ID {{ decision.scoreSnapshotId || '未生成' }}</a-tag>
                </a-tooltip>
                <a-tooltip title="本次评分只使用该日期及以前的正式前复权日K，避免盘中临时K污染回测口径。">
                  <a-tag>数据截止 {{ decision.factorDataCutoffDate || decision.quoteDate || '--' }}</a-tag>
                </a-tooltip>
                <a-tooltip title="基本面因子只允许使用评分日之前已披露的财报；为空表示未使用或暂无可用财报。">
                  <a-tag>财报披露 {{ decision.financialDisclosureDate || '未使用' }}</a-tag>
                </a-tooltip>
                <a-tooltip title="本次分析关联的当前启用策略版本。">
                  <a-tag color="green">{{ decision.strategyVersionName || '当前因子配置' }}</a-tag>
                </a-tooltip>
              </div>
            </section>
            <div class="factor-section">
              <h3>因子评分</h3>
              <a-alert class="factor-help" type="info" show-icon message="六项因子权重可在“量化系统 → 因子配置”中维护；基本面只读取信号日之前已披露财报，修改后同时用于候选池、个股分析和历史回测。" />
              <div class="factor-list">
                <div v-for="factor in decision.factors" :key="factor.factorCode" class="factor-row">
                  <div>
                    <a-tooltip :title="factorTooltip(factor)">
                      <strong class="factor-term">{{ factor.factorName }}<QuestionCircleOutlined /></strong>
                    </a-tooltip>
                    <span>{{ factor.status }} · {{ factor.description }}</span>
                  </div>
                  <a-progress :percent="factorPercent(factor)" :show-info="false" :stroke-color="factorColor(factor)" />
                  <b>{{ factor.score }}/{{ factor.maxScore }}</b>
                </div>
              </div>
              <div v-if="decision.factorPercentiles?.length" class="factor-percentile-list">
                <a-tooltip v-for="item in decision.factorPercentiles" :key="item.factorCode" :title="item.note">
                  <div class="factor-percentile-pill">
                    <span class="percentile-factor-name">{{ item.factorName }}</span>
                    <div class="percentile-scope-row">
                      <small>市场</small>
                      <strong :class="percentileClass(item.marketPercentile)">{{ formatNullablePct(item.marketPercentile) }}</strong>
                      <em>{{ item.sampleCount || 0 }}样本</em>
                    </div>
                    <div class="percentile-scope-row">
                      <small>{{ item.industryScopeName || '行业' }}</small>
                      <strong :class="percentileClass(item.industryPercentile)">{{ formatNullablePct(item.industryPercentile) }}</strong>
                      <em>{{ item.industrySampleCount || 0 }}样本</em>
                    </div>
                    <div class="percentile-scope-row">
                      <small>{{ item.styleScopeName || '风格' }}</small>
                      <strong :class="percentileClass(item.stylePercentile)">{{ formatNullablePct(item.stylePercentile) }}</strong>
                      <em>{{ item.styleSampleCount || 0 }}样本</em>
                    </div>
                  </div>
                </a-tooltip>
              </div>
            </div>

            <div class="explanation-grid">
              <section class="evidence-card"><h3><CheckCircleOutlined />判断依据</h3><ul><li v-for="item in decision.reasons" :key="item">{{ item }}</li></ul></section>
              <section class="risk-card"><h3><WarningOutlined />风险提醒</h3><ul><li v-for="item in decision.risks" :key="item">{{ item }}</li></ul></section>
            </div>
          </template>
        </div>
      </a-tab-pane>

      <a-tab-pane key="backtest" tab="历史回测">
        <a-segmented v-model:value="backtestMode" class="backtest-mode" :options="[{ label: '单股回测', value: 'single' }, { label: '批量回测', value: 'batch' }, { label: '分段验证', value: 'segmented' }, { label: '组合回测', value: 'portfolio' }, { label: '滚动验证', value: 'rolling' }]" @change="handleBacktestModeChange" />
        <div class="backtest-toolbar">
          <a-button v-if="backtestMode === 'single'" @click="openSecuritySearch('analysis')"><SearchOutlined />{{ selectedSecurity ? `${selectedSecurity.securityName} ${selectedSecurity.symbol}` : '选择回测标的' }}</a-button>
          <a-select v-else-if="!isPortfolioMode || portfolioBacktestForm.poolType === 'MARKET'" v-model:value="batchBacktestForm.securityType" style="width: 130px" :options="batchTypeOptions" @change="changeBacktestSecurityType" />
          <a-select v-if="['batch', 'segmented'].includes(backtestMode) && batchBacktestForm.securityType !== 'ETF'"
            v-model:value="batchBacktestForm.industrySectorCodes" mode="multiple" allow-clear show-search option-filter-prop="label"
            :max-tag-count="1" :max-tag-text-length="8" :loading="industryLoading" :options="industryOptions"
            placeholder="全部行业（可选5个）" style="width: 250px" />
          <a-segmented v-if="isPortfolioMode" v-model:value="portfolioBacktestForm.poolType" :options="[{ label: '市场范围', value: 'MARKET' }, { label: '自选分组', value: 'WATCHLIST' }]" />
          <a-select v-if="isPortfolioMode && portfolioBacktestForm.poolType === 'WATCHLIST'" v-model:value="portfolioBacktestForm.watchlistGroupId" placeholder="选择自选分组" style="width: 180px" :options="watchlistGroupOptions" />
          <a-select v-if="backtestMode !== 'single'" v-model:value="batchBacktestForm.strategyVersionId"
            :allow-clear="backtestMode !== 'rolling'"
            :placeholder="backtestMode === 'rolling' ? '滚动验证必须选择版本' : '当前配置'"
            style="width: 200px" :options="strategyVersionOptions" />
          <a-range-picker v-if="backtestMode !== 'segmented'" v-model:value="backtestRange" />
          <template v-else><span class="range-label">调参区</span><a-range-picker v-model:value="tuningRange" /><span class="range-label">样本外</span><a-range-picker v-model:value="validationRange" /></template>
          <a-input-number v-model:value="backtestForm.initialCapital" :min="1000" :step="10000" addon-before="初始资金" />
          <a-select v-model:value="backtestForm.adjustType" style="width: 170px" :options="adjustTypeOptions" />
          <a-input-number v-if="backtestMode !== 'single'" v-model:value="batchBacktestForm.limit" :min="1" :max="200" addon-before="最多标的" />
          <a-input-number v-if="isPortfolioMode" v-model:value="portfolioBacktestForm.maxPositions" :min="1" :max="50" addon-before="最多持仓" />
          <a-select v-if="isPortfolioMode" v-model:value="portfolioBacktestForm.benchmarkCode" style="width: 150px" :options="benchmarkOptions" />
          <a-button @click="openBacktestCostSetting"><SettingOutlined />成交与风险设置</a-button>
          <a-button v-if="backtestMode === 'portfolio'" @click="openPortfolioHistory"><HistoryOutlined />回测记录</a-button>
          <a-button v-if="backtestMode === 'rolling'" @click="openRollingHistory"><HistoryOutlined />滚动记录</a-button>
          <a-button type="primary" :disabled="backtestMode === 'single' && !selectedSecurity" :loading="backtestLoading" @click="runBacktest"><PlayCircleOutlined />{{ backtestButtonText }}</a-button>
        </div>
        <div v-if="backtestMode === 'rolling'" class="rolling-parameters">
          <a-input-number v-model:value="rollingBacktestForm.trainingMonths" :min="3" :max="60" addon-before="训练月数" />
          <a-input-number v-model:value="rollingBacktestForm.validationMonths" :min="1" :max="24" addon-before="验证月数" />
          <a-input-number v-model:value="rollingBacktestForm.stepMonths" :min="1" :max="24" addon-before="滚动步长" />
          <a-input-number v-model:value="rollingBacktestForm.maxWindows" :min="3" :max="12" addon-before="最大窗口" />
          <a-input-number v-model:value="rollingBacktestForm.sensitivityScoreStep" :min="1" :max="10" addon-before="阈值扰动" addon-after="分" />
        </div>
        <a-alert type="info" show-icon :message="backtestHelpText" />

        <a-empty v-if="backtestMode === 'single' && !backtestResult" description="设置标的和日期后执行回测" />
        <template v-else-if="backtestMode === 'single'">
          <section class="backtest-summary">
            <div><span>策略收益</span><strong :class="profitClass(backtestResult.totalReturnPct)">{{ signedPct(backtestResult.totalReturnPct) }}</strong></div>
            <div><span>同期基准</span><strong :class="profitClass(backtestResult.benchmarkReturnPct)">{{ signedPct(backtestResult.benchmarkReturnPct) }}</strong></div>
            <div><span>年化收益</span><strong :class="profitClass(backtestResult.annualizedReturnPct)">{{ signedPct(backtestResult.annualizedReturnPct) }}</strong></div>
            <div><span>最大回撤</span><strong class="price-down">{{ formatPct(backtestResult.maxDrawdownPct) }}</strong></div>
            <div><span>胜率</span><strong>{{ formatPct(backtestResult.winRatePct) }}</strong></div>
            <div><span>交易次数</span><strong>{{ backtestResult.tradeCount }}</strong></div>
            <div><span>盈亏比 / 利润因子</span><strong>{{ metricNumber(backtestResult.payoffRatio) }} / {{ metricNumber(backtestResult.profitFactor) }}</strong></div>
            <div><span>夏普 / 卡玛</span><strong>{{ metricNumber(backtestResult.sharpeRatio) }} / {{ metricNumber(backtestResult.calmarRatio) }}</strong></div>
            <div><span>平均持有天数</span><strong>{{ metricNumber(backtestResult.averageHoldingDays) }}</strong></div>
            <div><span>费用合计</span><strong>{{ formatMoney(backtestResult.totalFee) }}</strong></div>
            <div><span>企业行为</span><strong>{{ backtestResult.corporateActionCount || 0 }} 次 / {{ formatMoney(backtestResult.corporateActionCashAmount || 0) }}</strong></div>
            <div><span>最大连续亏损</span><strong>{{ backtestResult.consecutiveLossCount }} 次</strong></div>
            <div><span>失败/部分/撤单</span><strong>{{ backtestResult.failedOrderCount || 0 }} / {{ backtestResult.partialOrderCount || 0 }} / {{ backtestResult.cancelledOrderCount || 0 }} 次</strong></div>
          </section>
          <a-alert v-if="backtestResult.corporateActionNote" class="qualification-alert" type="info" show-icon
            :message="`复权口径：${adjustTypeLabel(backtestResult.adjustType)}`" :description="backtestResult.corporateActionNote" />
          <div ref="equityChartRef" class="equity-chart"></div>
          <section v-if="backtestResult.factorAttributions?.length" class="factor-attribution-section">
            <div class="factor-attribution-head">
              <div>
                <h3>因子收益归因</h3>
                <p>基础版按买入成交时各因子得分占比，把每笔卖出盈亏分摊到因子，用于识别调参方向，不代表严格因果。</p>
              </div>
            </div>
            <a-table size="small" row-key="factorCode" :columns="factorAttributionColumns" :data-source="backtestResult.factorAttributions" :pagination="false">
              <template #bodyCell="{ column, record }">
                <template v-if="column.dataIndex === 'factorName'">
                  <a-tooltip :title="factorAttributionTooltip(record.factorCode)">
                    <span class="factor-term">{{ record.factorName }}<QuestionCircleOutlined /></span>
                  </a-tooltip>
                </template>
                <template v-else-if="column.dataIndex === 'profitAmount'">
                  <span :class="profitClass(record.profitAmount)">{{ signedMoney(record.profitAmount) }}</span>
                </template>
                <template v-else-if="column.dataIndex === 'profitPct'">
                  <span :class="profitClass(record.profitPct)">{{ signedPct(record.profitPct) }}</span>
                </template>
                <template v-else-if="column.dataIndex === 'contributionPct'">
                  <span :class="profitClass(record.contributionPct)">{{ signedPct(record.contributionPct) }}</span>
                </template>
                <template v-else-if="column.dataIndex === 'avgEntryScore'">
                  {{ metricNumber(record.avgEntryScore) }}
                </template>
                <template v-else-if="column.dataIndex === 'conclusion'">
                  <a-tag :color="factorAttributionColor(record.profitAmount)">{{ record.conclusion }}</a-tag>
                </template>
              </template>
            </a-table>
          </section>
          <h3 class="trade-title">交易记录</h3>
          <a-table size="small" row-key="buyDate" :columns="tradeColumns" :data-source="backtestResult.trades" :pagination="{ pageSize: 10 }">
            <template #bodyCell="{ column, record }">
              <template v-if="['buyPrice', 'sellPrice'].includes(column.dataIndex)">{{ formatPrice(record[column.dataIndex]) }}</template>
              <template v-else-if="['totalFee', 'plannedRiskAmount'].includes(column.dataIndex)">{{ formatMoney(record[column.dataIndex]) }}</template>
              <template v-else-if="column.dataIndex === 'profitAmount'"><span :class="profitClass(record.profitAmount)">{{ signedMoney(record.profitAmount) }}</span></template>
              <template v-else-if="column.dataIndex === 'returnPct'"><span :class="profitClass(record.returnPct)">{{ signedPct(record.returnPct) }}</span></template>
            </template>
          </a-table>
          <h3 class="trade-title">委托与失败原因</h3>
          <div v-if="hasOrderExplainStats(backtestResult)" class="order-stat-row">
            <div v-if="backtestResult.failedOrderStats?.length" class="order-stat-card">
              <strong>未成交原因</strong>
              <a-tag v-for="item in backtestResult.failedOrderStats" :key="`failed-${item.reason}`" color="orange">{{ item.reason }} × {{ item.count }}</a-tag>
            </div>
            <div v-if="backtestResult.partialOrderStats?.length" class="order-stat-card">
              <strong>部分成交原因</strong>
              <a-tag v-for="item in backtestResult.partialOrderStats" :key="`partial-${item.reason}`" color="blue">{{ item.reason }} × {{ item.count }}</a-tag>
            </div>
          </div>
          <a-table size="small" :row-key="(record, index) => `${record.orderDate}-${record.side}-${index}`" :columns="orderColumns" :data-source="backtestResult.orders" :pagination="{ pageSize: 10 }">
            <template #bodyCell="{ column, record }">
              <template v-if="column.dataIndex === 'status'"><a-tag :color="orderStatusMeta(record.status).color">{{ orderStatusMeta(record.status).label }}</a-tag></template>
              <template v-else-if="column.dataIndex === 'side'">{{ record.side === 'BUY' ? '买入' : '卖出' }}</template>
              <template v-else-if="column.dataIndex === 'fillPrice'">{{ formatPrice(record.fillPrice) }}</template>
              <template v-else-if="column.dataIndex === 'fee'">{{ formatMoney(record.fee) }}</template>
            </template>
          </a-table>
        </template>
        <a-empty v-else-if="backtestMode === 'batch' && !batchBacktestResult" description="选择标的范围和日期后执行批量回测" />
        <template v-else-if="backtestMode === 'batch'">
          <a-alert class="qualification-alert" type="info" show-icon
            :message="`标的选择：${batchBacktestResult.industryScope || '全部行业'}`" :description="batchBacktestResult.selectionNote" />
          <a-alert v-if="batchBacktestResult.dataQualitySkippedCount" class="qualification-alert" type="warning" show-icon
            message="部分标的因数据质量未达标被跳过" :description="batchBacktestResult.dataQualityNote" />
          <section class="backtest-summary batch-summary">
            <div><span>成功 / 尝试</span><strong>{{ batchBacktestResult.successCount }} / {{ batchBacktestResult.testedCount }}</strong></div>
            <div><span>平均策略收益</span><strong :class="profitClass(batchBacktestResult.averageStrategyReturnPct)">{{ signedPct(batchBacktestResult.averageStrategyReturnPct) }}</strong></div>
            <div><span>平均超额收益</span><strong :class="profitClass(batchBacktestResult.averageExcessReturnPct)">{{ signedPct(batchBacktestResult.averageExcessReturnPct) }}</strong></div>
            <div><span>平均最大回撤</span><strong class="price-down">{{ formatPct(batchBacktestResult.averageMaxDrawdownPct) }}</strong></div>
            <div><span>盈利标的</span><strong>{{ batchBacktestResult.profitableCount }}</strong></div>
            <div><span>跑赢基准</span><strong>{{ batchBacktestResult.outperformCount }}（{{ formatPct(batchBacktestResult.outperformRatePct) }}）</strong></div>
          </section>
          <a-alert class="qualification-alert" :type="batchBacktestResult.qualified ? 'success' : 'warning'" show-icon
            :message="batchBacktestResult.qualified ? '通过批量初筛；仍需组合回测和滚动验证' : '未通过批量初筛：暂停新增买入'">
            <template #description><div v-for="note in batchBacktestResult.qualificationNotes" :key="note">{{ note }}</div></template>
          </a-alert>
          <section v-if="batchBacktestResult.adjustmentSuggestions?.length" class="adjustment-section">
            <div class="adjustment-head">
              <div><h3>策略调整建议</h3><span>通过方案可创建调整版本；未通过方案只能创建观察版本继续验证</span></div>
              <a-button class="adjustment-create-button" :type="selectedAdjustmentSuggestion ? 'primary' : 'default'" :disabled="!selectedAdjustmentSuggestion" @click="openSuggestionVersionModal">
                <CopyOutlined />{{ selectedAdjustmentSuggestion ? (selectedAdjustmentSuggestion.applicable ? '创建调整版本' : '创建观察版本') : (hasApplicableAdjustment ? '请选择通过方案' : '当前策略仅保留为基线') }}
              </a-button>
            </div>
            <a-alert class="adjustment-decision" :type="hasApplicableAdjustment ? 'success' : 'info'" show-icon :message="adjustmentDecisionTitle">
              <template #description>
                <div class="adjustment-decision-body">
                  <span>{{ adjustmentDecisionDescription }}</span>
                  <a-button v-if="preferredAdjustmentSuggestion" size="small" @click="selectPreferredAdjustment">
                    {{ hasApplicableAdjustment ? '选择首选通过方案' : '选择最接近通过方案继续验证' }}
                  </a-button>
                </div>
              </template>
            </a-alert>
            <div class="adjustment-list">
              <article v-for="suggestion in batchBacktestResult.adjustmentSuggestions" :key="suggestion.issue"
                :class="{ selected: selectedAdjustmentSuggestion === suggestion, observation: !suggestion.applicable, preferred: isPreferredAdjustment(suggestion), unavailable: !suggestion.proposedConfig }"
                @click="selectAdjustmentSuggestion(suggestion)">
                <div class="adjustment-title">
                  <h4>{{ suggestion.issue }}</h4>
                  <a-tag :color="adjustmentTagColor(suggestion)">{{ adjustmentTagText(suggestion) }}</a-tag>
                  <CheckCircleOutlined v-if="selectedAdjustmentSuggestion === suggestion" />
                  <span v-else-if="suggestion.proposedConfig" class="selection-dot"></span>
                </div>
                <p>{{ suggestion.reason }}</p>
                <div class="change-tags"><a-tag v-for="change in suggestion.adjustments" :key="change" color="blue">{{ change }}</a-tag></div>
                <small>候选目标：{{ suggestion.expectedEffect }}</small>
                <small class="validation-summary">{{ suggestion.validationSummary }}</small>
                <small v-if="!suggestion.applicable && suggestion.proposedConfig" class="observation-note">该参数未通过后段验证，只能作为观察版本继续回测，不能作为当前策略采纳依据。</small>
              </article>
            </div>
          </section>
          <section class="batch-metrics">
            <div><span>盈利比例</span><strong>{{ formatPct(batchBacktestResult.profitableRatePct) }}</strong></div>
            <div><span>收益中位数</span><strong :class="profitClass(batchBacktestResult.medianStrategyReturnPct)">{{ signedPct(batchBacktestResult.medianStrategyReturnPct) }}</strong></div>
            <div><span>剔除极端值平均收益</span><strong :class="profitClass(batchBacktestResult.trimmedAverageStrategyReturnPct)">{{ signedPct(batchBacktestResult.trimmedAverageStrategyReturnPct) }}</strong></div>
            <div><span>回撤中位数</span><strong>{{ formatPct(batchBacktestResult.medianMaxDrawdownPct) }}</strong></div>
            <div><span>利润因子</span><strong>{{ metricNumber(batchBacktestResult.profitFactor) }}</strong></div>
            <div><span>平均持有天数</span><strong>{{ Number(batchBacktestResult.averageHoldingDays || 0).toFixed(2) }}</strong></div>
            <div><span>最好 / 最差</span><strong>{{ signedPct(batchBacktestResult.bestStrategyReturnPct) }} / {{ signedPct(batchBacktestResult.worstStrategyReturnPct) }}</strong></div>
            <div><span>无交易标的</span><strong>{{ batchBacktestResult.noTradeCount }}</strong></div>
          </section>
          <h3 class="trade-title">标的回测结果</h3>
          <a-table size="small" row-key="securityId" :columns="batchBacktestColumns" :data-source="batchBacktestResult.items" :pagination="{ pageSize: 20 }" :scroll="{ x: 1050 }">
            <template #bodyCell="{ column, record }">
              <template v-if="column.dataIndex === 'security'"><div class="security-cell"><strong>{{ record.securityName }}</strong><span>{{ record.symbol }} · {{ securityTypeName(record.securityType) }}</span></div></template>
              <template v-else-if="['strategyReturnPct', 'benchmarkReturnPct', 'excessReturnPct'].includes(column.dataIndex)"><span :class="profitClass(record[column.dataIndex])">{{ signedPct(record[column.dataIndex]) }}</span></template>
              <template v-else-if="['maxDrawdownPct', 'winRatePct'].includes(column.dataIndex)">{{ formatPct(record[column.dataIndex]) }}</template>
              <template v-else-if="column.dataIndex === 'outperform'"><a-tag :color="record.outperform ? 'green' : 'default'">{{ record.outperform ? '跑赢' : '未跑赢' }}</a-tag></template>
            </template>
          </a-table>
        </template>
        <a-empty v-else-if="backtestMode === 'segmented' && !segmentedBacktestResult" description="设置调参区和之后的样本外区间进行验证" />
        <template v-else-if="backtestMode === 'segmented'">
          <a-alert class="qualification-alert" type="info" show-icon message="两个区间使用相同的可复现标的选择规则"
            :description="segmentedBacktestResult.validationResult?.selectionNote" />
          <a-alert class="qualification-alert" :type="segmentedBacktestResult.conclusion === 'STABLE' ? 'success' : 'warning'" show-icon :message="segmentedBacktestResult.conclusionLabel" :description="segmentedBacktestResult.description" />
          <a-table size="small" :pagination="false" row-key="stage" :columns="segmentedColumns" :data-source="segmentedRows">
            <template #bodyCell="{ column, record }">
              <template v-if="column.dataIndex === 'qualified'"><a-tag :color="record.qualified ? 'green' : 'orange'">{{ record.qualified ? '达标' : '未达标' }}</a-tag></template>
              <template v-else-if="column.dataIndex !== 'stage'">{{ formatPct(record[column.dataIndex]) }}</template>
            </template>
          </a-table>
          <div class="segment-notes">
            <section><h3>调参区说明</h3><div v-for="item in segmentedBacktestResult.tuningResult.qualificationNotes" :key="item">{{ item }}</div></section>
            <section><h3>样本外说明</h3><div v-for="item in segmentedBacktestResult.validationResult.qualificationNotes" :key="item">{{ item }}</div></section>
          </div>
        </template>
        <a-empty v-else-if="backtestMode === 'rolling' && !rollingBacktestResult" description="设置总体区间和至少三个完整窗口后执行滚动验证" />
        <template v-else-if="backtestMode === 'rolling'">
          <a-alert class="qualification-alert" :type="rollingConclusionType" show-icon :message="rollingBacktestResult.conclusionLabel" :description="rollingBacktestResult.description" />
          <section class="backtest-summary rolling-summary">
            <div><span>达标 / 全部窗口</span><strong>{{ rollingBacktestResult.qualifiedWindowCount }} / {{ rollingBacktestResult.windowCount }}</strong></div>
            <div><span>平均验证收益</span><strong :class="profitClass(rollingBacktestResult.averageValidationReturnPct)">{{ signedPct(rollingBacktestResult.averageValidationReturnPct) }}</strong></div>
            <div><span>平均超额收益</span><strong :class="profitClass(rollingBacktestResult.averageExcessReturnPct)">{{ signedPct(rollingBacktestResult.averageExcessReturnPct) }}</strong></div>
            <div><span>平均最大回撤</span><strong class="price-down">{{ formatPct(rollingBacktestResult.averageMaxDrawdownPct) }}</strong></div>
            <div><span>敏感性风险</span><strong>{{ rollingBacktestResult.sensitivityRisk ? '存在' : '未发现' }}</strong></div>
            <div><span>数据截止日</span><strong>{{ rollingBacktestResult.dataCutoffDate || '--' }}</strong></div>
          </section>
          <div class="portfolio-meta">{{ rollingBacktestResult.poolDescription }} · {{ rollingBacktestResult.securityCount }}只 · {{ rollingBacktestResult.strategyVersionName }} · 运行编号 {{ rollingBacktestResult.runId }}</div>
          <a-alert class="qualification-alert" type="warning" show-icon :message="rollingBacktestResult.survivorBiasNote" />
          <section v-if="rollingBacktestResult.adjustmentSuggestions?.length" class="adjustment-section rolling-adjustment-section">
            <div class="adjustment-head">
              <div><h3>滚动失败调整方案</h3><span>候选参数已按相同股票池、成本和验证窗口复算；不会覆盖或自动启用当前版本</span></div>
              <a-button class="adjustment-create-button" :type="selectedAdjustmentSuggestion ? 'primary' : 'default'"
                :disabled="!selectedAdjustmentSuggestion" @click="openSuggestionVersionModal">
                <CopyOutlined />{{ selectedAdjustmentSuggestion ? (selectedAdjustmentSuggestion.applicable ? '创建调整版本' : '创建观察版本') : (hasApplicableAdjustment ? '请选择改善方案' : (preferredAdjustmentSuggestion ? '请选择观察方案' : '暂无可调整参数')) }}
              </a-button>
            </div>
            <a-alert class="adjustment-decision" :type="hasApplicableAdjustment ? 'success' : 'info'" show-icon :message="adjustmentDecisionTitle">
              <template #description>
                <div class="adjustment-decision-body">
                  <span>{{ adjustmentDecisionDescription }}</span>
                  <a-button v-if="preferredAdjustmentSuggestion" size="small" @click="selectPreferredAdjustment">
                    {{ hasApplicableAdjustment ? '选择同窗口改善最多方案' : '选择最接近改善方案' }}
                  </a-button>
                </div>
              </template>
            </a-alert>
            <div class="adjustment-list">
              <article v-for="suggestion in adjustmentSuggestionList" :key="suggestion.issue"
                :class="{ selected: selectedAdjustmentSuggestion === suggestion, observation: !suggestion.applicable, preferred: isPreferredAdjustment(suggestion), unavailable: !suggestion.proposedConfig }"
                @click="selectAdjustmentSuggestion(suggestion)">
                <div class="adjustment-title">
                  <h4>{{ suggestion.issue }}</h4>
                  <a-tag :color="adjustmentTagColor(suggestion)">{{ adjustmentTagText(suggestion) }}</a-tag>
                  <CheckCircleOutlined v-if="selectedAdjustmentSuggestion === suggestion" />
                  <span v-else-if="suggestion.proposedConfig" class="selection-dot"></span>
                </div>
                <p>{{ suggestion.reason }}</p>
                <div class="change-tags"><a-tag v-for="change in suggestion.adjustments" :key="change" color="blue">{{ change }}</a-tag></div>
                <small>候选目标：{{ suggestion.expectedEffect }}</small>
                <small class="validation-summary">{{ suggestion.validationSummary }}</small>
                <small v-if="suggestion.proposedConfig" class="observation-note">同窗口改善只用于筛选候选，不是独立样本外证明；创建后必须重新执行批量、组合和滚动验证。</small>
              </article>
            </div>
          </section>
          <h3 class="trade-title">滚动窗口</h3>
          <a-table size="small" row-key="sequenceNo" :columns="rollingWindowColumns" :data-source="rollingBacktestResult.windows" :pagination="{ pageSize: 10 }" :scroll="{ x: 1580 }">
            <template #bodyCell="{ column, record }">
              <template v-if="column.dataIndex === 'trainingRange'">{{ record.trainingStartDate }} 至 {{ record.trainingEndDate }}</template>
              <template v-else-if="column.dataIndex === 'validationRange'">{{ record.validationStartDate }} 至 {{ record.validationEndDate }}</template>
              <template v-else-if="['trainingReturnPct','validationReturnPct','benchmarkReturnPct','excessReturnPct'].includes(column.dataIndex)"><span :class="profitClass(record[column.dataIndex])">{{ signedPct(record[column.dataIndex]) }}</span></template>
              <template v-else-if="column.dataIndex === 'maxDrawdownPct'">{{ formatPct(record.maxDrawdownPct) }}</template>
              <template v-else-if="column.dataIndex === 'sharpeRatio'">{{ metricNumber(record.sharpeRatio) }}</template>
              <template v-else-if="column.dataIndex === 'qualified'"><a-tooltip :title="(record.qualificationNotes || []).join('；')"><a-tag :color="record.qualified ? 'green' : 'orange'">{{ record.qualified ? '达标' : '未达标' }}</a-tag></a-tooltip></template>
            </template>
          </a-table>
          <h3 class="trade-title rolling-sensitivity-title">买入阈值敏感性</h3>
          <a-table size="small" row-key="scenarioCode" :columns="rollingSensitivityColumns" :data-source="rollingBacktestResult.sensitivities" :pagination="false">
            <template #bodyCell="{ column, record }">
              <template v-if="column.dataIndex === 'averageReturnPct'"><span :class="profitClass(record.averageReturnPct)">{{ signedPct(record.averageReturnPct) }}</span></template>
              <template v-else-if="column.dataIndex === 'averageMaxDrawdownPct'">{{ formatPct(record.averageMaxDrawdownPct) }}</template>
              <template v-else-if="column.dataIndex === 'sensitiveFlag'"><a-tag :color="record.sensitiveFlag ? 'orange' : 'green'">{{ record.sensitiveFlag ? '敏感' : '稳定' }}</a-tag></template>
            </template>
          </a-table>
        </template>
        <a-empty v-else-if="backtestMode === 'portfolio' && !portfolioBacktestResult" description="设置共享账户、股票池和真实市场基准后执行组合回测" />
        <template v-else-if="backtestMode === 'portfolio'">
          <a-alert class="qualification-alert" :type="portfolioBacktestResult.benchmarkStatus === 'AVAILABLE' ? 'info' : 'warning'" show-icon
            :message="portfolioBacktestResult.benchmarkStatus === 'AVAILABLE' ? `已使用真实${portfolioBacktestResult.benchmarkName}日线` : '市场基准缺失'" :description="portfolioBacktestResult.benchmarkNote" />
          <a-alert class="qualification-alert" type="info" show-icon message="执行口径已审计"
            :description="portfolioBacktestResult.executionAuditNote" />
          <a-alert v-if="portfolioBacktestResult.corporateActionNote" class="qualification-alert" type="info" show-icon
            :message="`复权口径：${adjustTypeLabel(portfolioBacktestResult.adjustType)}`" :description="portfolioBacktestResult.corporateActionNote" />
          <section class="backtest-summary portfolio-summary">
            <div><span>组合收益</span><strong :class="profitClass(portfolioBacktestResult.totalReturnPct)">{{ signedPct(portfolioBacktestResult.totalReturnPct) }}</strong></div>
            <div><span>基准收益</span><strong :class="profitClass(portfolioBacktestResult.benchmarkReturnPct)">{{ signedPct(portfolioBacktestResult.benchmarkReturnPct) }}</strong></div>
            <div><span>超额收益</span><strong :class="profitClass(portfolioBacktestResult.excessReturnPct)">{{ signedPct(portfolioBacktestResult.excessReturnPct) }}</strong></div>
            <div><span>最大回撤</span><strong class="price-down">{{ formatPct(portfolioBacktestResult.maxDrawdownPct) }}</strong></div>
            <div><span>夏普 / Sortino</span><strong>{{ metricNumber(portfolioBacktestResult.sharpeRatio) }} / {{ metricNumber(portfolioBacktestResult.sortinoRatio) }}</strong></div>
            <div><span>卡玛 / 利润因子</span><strong>{{ metricNumber(portfolioBacktestResult.calmarRatio) }} / {{ metricNumber(portfolioBacktestResult.profitFactor) }}</strong></div>
            <div><span>换手率</span><strong>{{ formatPct(portfolioBacktestResult.turnoverRatePct) }}</strong></div>
            <div><span>最终现金</span><strong>{{ formatMoney(portfolioBacktestResult.finalCash) }}</strong></div>
            <div><span>费用 / 成交额占比</span><strong>{{ formatMoney(portfolioBacktestResult.totalFee) }} / {{ formatPct(portfolioBacktestResult.feeRatioPct) }}</strong></div>
            <div><span>企业行为</span><strong>{{ portfolioBacktestResult.corporateActionCount || 0 }} 次 / {{ formatMoney(portfolioBacktestResult.corporateActionCashAmount || 0) }}</strong></div>
            <div><span>卖出/失败/部分/撤单</span><strong>{{ portfolioBacktestResult.tradeCount }} / {{ portfolioBacktestResult.failedOrderCount || 0 }} / {{ portfolioBacktestResult.partialOrderCount || 0 }} / {{ portfolioBacktestResult.cancelledOrderCount || 0 }} 次</strong></div>
          </section>
          <div class="portfolio-meta">{{ portfolioBacktestResult.poolDescription }} · {{ portfolioBacktestResult.securityCount }}只 · {{ portfolioBacktestResult.strategyVersionName }} · 运行编号 {{ portfolioBacktestResult.runId }}</div>
          <div ref="portfolioChartRef" class="equity-chart"></div>
          <a-tabs class="portfolio-detail-tabs">
            <a-tab-pane key="account" tab="每日账户">
              <a-table size="small" row-key="tradeDate" :columns="portfolioPointColumns" :data-source="portfolioBacktestResult.equityCurve" :pagination="{ pageSize: 15 }">
                <template #bodyCell="{ column, record }"><template v-if="['cash','marketValue','totalEquity','benchmarkEquity'].includes(column.dataIndex)">{{ formatMoney(record[column.dataIndex]) }}</template><template v-else-if="column.dataIndex === 'positionPct'">{{ formatPct(record.positionPct) }}</template></template>
              </a-table>
            </a-tab-pane>
            <a-tab-pane key="orders" tab="订单与成交">
              <div v-if="hasOrderExplainStats(portfolioBacktestResult)" class="order-stat-row">
                <div v-if="portfolioBacktestResult.failedOrderStats?.length" class="order-stat-card">
                  <strong>未成交原因</strong>
                  <a-tag v-for="item in portfolioBacktestResult.failedOrderStats" :key="`portfolio-failed-${item.reason}`" color="orange">{{ item.reason }} × {{ item.count }}</a-tag>
                </div>
                <div v-if="portfolioBacktestResult.partialOrderStats?.length" class="order-stat-card">
                  <strong>部分成交原因</strong>
                  <a-tag v-for="item in portfolioBacktestResult.partialOrderStats" :key="`portfolio-partial-${item.reason}`" color="blue">{{ item.reason }} × {{ item.count }}</a-tag>
                </div>
              </div>
              <a-table size="small" row-key="orderKey" :columns="portfolioOrderColumns" :data-source="portfolioOrders" :pagination="{ pageSize: 15 }" :scroll="{ x: 1250 }">
                <template #bodyCell="{ column, record }">
                  <template v-if="column.dataIndex === 'security'"><div class="security-cell"><strong>{{ record.securityName }}</strong><span>{{ record.symbol }}</span></div></template>
                  <template v-else-if="column.dataIndex === 'side'">{{ record.side === 'BUY' ? '买入' : '卖出' }}</template>
                  <template v-else-if="column.dataIndex === 'status'"><a-tag :color="orderStatusMeta(record.status).color">{{ orderStatusMeta(record.status).label }}</a-tag></template>
                  <template v-else-if="column.dataIndex === 'fillPrice'">{{ formatPrice(record.fillPrice) }}</template>
                  <template v-else-if="['amount','fee'].includes(column.dataIndex)">{{ formatMoney(record[column.dataIndex]) }}</template>
                </template>
              </a-table>
            </a-tab-pane>
            <a-tab-pane key="holdings" tab="每日持仓">
              <a-table size="small" row-key="holdingKey" :columns="portfolioHoldingColumns" :data-source="portfolioHoldings" :pagination="{ pageSize: 15 }" :scroll="{ x: 1050 }">
                <template #bodyCell="{ column, record }">
                  <template v-if="column.dataIndex === 'security'"><div class="security-cell"><strong>{{ record.securityName }}</strong><span>{{ record.symbol }}</span></div></template>
                  <template v-else-if="['averageCost','closePrice'].includes(column.dataIndex)">{{ formatPrice(record[column.dataIndex]) }}</template>
                  <template v-else-if="['marketValue','unrealizedProfit'].includes(column.dataIndex)"><span :class="column.dataIndex === 'unrealizedProfit' ? profitClass(record[column.dataIndex]) : ''">{{ formatMoney(record[column.dataIndex]) }}</span></template>
                  <template v-else-if="column.dataIndex === 'positionPct'">{{ formatPct(record.positionPct) }}</template>
                </template>
              </a-table>
              <a-alert type="info" show-icon :message="portfolioBacktestResult.industryConcentrationStatus" />
            </a-tab-pane>
          </a-tabs>
        </template>
      </a-tab-pane>

      <a-tab-pane key="paper" tab="模拟盘">
        <div class="paper-toolbar">
          <a-button type="primary" @click="openPaperAccount"><PlusOutlined />{{ paperOverview.account ? '查看开户参数' : '创建模拟账户' }}</a-button>
          <a-button :disabled="!paperOverview.account" :loading="paperPlanLoading" @click="generatePaperPlans"><ThunderboltOutlined />生成次日计划</a-button>
          <a-date-picker v-model:value="paperMatchDate" placeholder="撮合交易日（可选）" />
          <a-button :disabled="!paperOverview.account" :loading="paperMatchLoading" @click="matchPaperPlans"><PlayCircleOutlined />执行日线撮合</a-button>
          <a-button :disabled="!paperOverview.account" @click="openPaperCash"><PlusOutlined />记录分红/流水</a-button>
          <a-tooltip title="刷新模拟账户"><a-button :loading="paperLoading" @click="loadPaperOverview"><ReloadOutlined /></a-button></a-tooltip>
          <a-button :disabled="!paperOverview.account" @click="quantDecisionApi.exportPaperTrading()"><DownloadOutlined />导出台账</a-button>
        </div>
        <a-alert class="qualification-alert" type="info" show-icon message="模拟盘只使用本地日K执行向前验证，不连接券商。生成计划不会立即成交，必须等信号日之后的交易日日K可用再执行撮合。" />
        <a-empty v-if="!paperOverview.account" description="尚未创建模拟账户，开户后才能生成不可变的次日计划">
          <a-button type="primary" @click="openPaperAccount">创建模拟账户</a-button>
        </a-empty>
        <template v-else>
          <section class="account-summary paper-summary">
            <div class="summary-item"><span>账户权益</span><strong>{{ formatMoney(paperOverview.account.totalEquity) }}</strong></div>
            <div class="summary-item"><span>可用 / 冻结</span><strong>{{ formatMoney(paperOverview.account.availableCash) }}</strong><small>冻结 {{ formatMoney(paperOverview.account.frozenCash) }}</small></div>
            <div class="summary-item"><span>模拟收益</span><strong :class="profitClass(paperOverview.deviation?.paperReturnPct)">{{ signedPct(paperOverview.deviation?.paperReturnPct) }}</strong><small>回撤 {{ formatPct(paperOverview.deviation?.paperMaxDrawdownPct) }}</small></div>
            <div class="summary-item"><span>成交率</span><strong>{{ formatPct(paperOverview.deviation?.fillRatePct) }}</strong><small>{{ paperOverview.deviation?.filledOrderCount || 0 }} / {{ paperOverview.deviation?.orderCount || 0 }} 笔</small></div>
          </section>
          <div class="portfolio-meta">{{ paperOverview.account.accountName }} · {{ paperOverview.account.strategyVersionName }} · {{ paperOverview.account.securityType }} · 最多持仓 {{ paperOverview.account.maxPositions }}只</div>
          <a-tabs class="paper-detail-tabs" @change="handlePaperDetailTabChange">
            <a-tab-pane key="paper-position" tab="当前持仓">
              <a-table size="small" row-key="securityId" :columns="paperPositionColumns" :data-source="paperOverview.positions" :pagination="false" :scroll="{ x: 1050 }">
                <template #bodyCell="{ column, record }">
                  <template v-if="column.dataIndex === 'security'"><div class="security-cell"><strong>{{ record.securityName }}</strong><span>{{ record.symbol }}</span></div></template>
                  <template v-else-if="['averageCost','latestPrice'].includes(column.dataIndex)">{{ formatPrice(record[column.dataIndex]) }}</template>
                  <template v-else-if="['marketValue','unrealizedProfit'].includes(column.dataIndex)"><span :class="column.dataIndex === 'unrealizedProfit' ? profitClass(record.unrealizedProfit) : ''">{{ formatMoney(record[column.dataIndex]) }}</span></template>
                  <template v-else-if="column.dataIndex === 'positionPct'">{{ formatPct(record.positionPct) }}</template>
                </template>
              </a-table>
            </a-tab-pane>
            <a-tab-pane key="paper-plan" tab="次日计划">
              <a-table size="small" row-key="planId" :columns="paperPlanColumns" :data-source="paperOverview.plans" :pagination="{ pageSize: 15 }" :scroll="{ x: 1300 }">
                <template #bodyCell="{ column, record }">
                  <template v-if="column.dataIndex === 'security'"><div class="security-cell"><strong>{{ record.securityName }}</strong><span>{{ record.symbol }}</span></div></template>
                  <template v-else-if="column.dataIndex === 'side'"><a-tag :color="record.side === 'BUY' ? 'red' : 'green'">{{ record.side === 'BUY' ? '买入' : '卖出' }}</a-tag></template>
                  <template v-else-if="column.dataIndex === 'planStatus'"><a-tag :color="paperStatusColor(record.planStatus)">{{ paperStatusName(record.planStatus) }}</a-tag></template>
                  <template v-else-if="column.dataIndex === 'reasonJson'">{{ paperReasonText(record.reasonJson) }}</template>
                  <template v-else-if="['stopLoss','takeProfit'].includes(column.dataIndex)">{{ formatPrice(record[column.dataIndex]) }}</template>
                  <template v-else-if="column.dataIndex === 'action' && record.planStatus === 'PENDING'"><a-button type="link" danger @click="cancelPaperPlan(record)">取消</a-button></template>
                </template>
              </a-table>
            </a-tab-pane>
            <a-tab-pane key="paper-order" tab="订单">
              <a-table size="small" row-key="orderId" :columns="paperOrderColumns" :data-source="paperOverview.orders" :pagination="{ pageSize: 15 }" :scroll="{ x: 1100 }">
                <template #bodyCell="{ column, record }"><template v-if="column.dataIndex === 'security'"><div class="security-cell"><strong>{{ record.securityName }}</strong><span>{{ record.symbol }}</span></div></template><template v-else-if="column.dataIndex === 'side'">{{ record.side === 'BUY' ? '买入' : '卖出' }}</template><template v-else-if="column.dataIndex === 'orderStatus'"><a-tag :color="paperStatusColor(record.orderStatus)">{{ paperStatusName(record.orderStatus) }}</a-tag></template></template>
              </a-table>
            </a-tab-pane>
            <a-tab-pane key="paper-fill" tab="成交">
              <a-table size="small" row-key="fillId" :columns="paperFillColumns" :data-source="paperOverview.fills" :pagination="{ pageSize: 15 }" :scroll="{ x: 1000 }">
                <template #bodyCell="{ column, record }"><template v-if="column.dataIndex === 'security'"><div class="security-cell"><strong>{{ record.securityName }}</strong><span>{{ record.symbol }}</span></div></template><template v-else-if="column.dataIndex === 'side'">{{ record.side === 'BUY' ? '买入' : '卖出' }}</template><template v-else-if="column.dataIndex === 'fillPrice'">{{ formatPrice(record.fillPrice) }}</template><template v-else-if="['amount','fee','realizedProfit'].includes(column.dataIndex)"><span :class="column.dataIndex === 'realizedProfit' ? profitClass(record.realizedProfit) : ''">{{ formatMoney(record[column.dataIndex]) }}</span></template></template>
              </a-table>
            </a-tab-pane>
            <a-tab-pane key="paper-ledger" tab="资金流水">
              <a-table size="small" row-key="ledgerId" :columns="paperLedgerColumns" :data-source="paperOverview.ledger" :pagination="{ pageSize: 15 }">
                <template #bodyCell="{ column, record }"><template v-if="['cashChange','cashBalance'].includes(column.dataIndex)"><span :class="column.dataIndex === 'cashChange' ? profitClass(record.cashChange) : ''">{{ signedMoney(record[column.dataIndex]) }}</span></template><template v-else-if="column.dataIndex === 'action' && ['DIVIDEND','ADJUSTMENT'].includes(record.businessType)"><a-button type="link" danger @click="reversePaperLedger(record)">冲正</a-button></template></template>
              </a-table>
            </a-tab-pane>
            <a-tab-pane key="paper-nav" tab="每日净值">
              <div ref="paperChartRef" class="equity-chart"></div>
              <a-table size="small" row-key="tradeDate" :columns="paperNavColumns" :data-source="paperOverview.nav" :pagination="{ pageSize: 15 }"><template #bodyCell="{ column, record }"><template v-if="['availableCash','marketValue','totalEquity','realizedProfit','unrealizedProfit'].includes(column.dataIndex)">{{ formatMoney(record[column.dataIndex]) }}</template></template></a-table>
            </a-tab-pane>
            <a-tab-pane key="paper-deviation" tab="回测偏差">
              <section class="backtest-summary paper-deviation-summary">
                <div><span>模拟收益</span><strong :class="profitClass(paperOverview.deviation?.paperReturnPct)">{{ signedPct(paperOverview.deviation?.paperReturnPct) }}</strong></div>
                <div><span>滚动平均收益</span><strong :class="profitClass(paperOverview.deviation?.rollingAverageReturnPct)">{{ signedPct(paperOverview.deviation?.rollingAverageReturnPct) }}</strong></div>
                <div><span>模拟最大回撤</span><strong>{{ formatPct(paperOverview.deviation?.paperMaxDrawdownPct) }}</strong></div>
                <div><span>滚动平均回撤</span><strong>{{ formatPct(paperOverview.deviation?.rollingAverageMaxDrawdownPct) }}</strong></div>
                <div><span>已完成卖出</span><strong>{{ paperOverview.deviation?.completedSellCount || 0 }}笔</strong></div>
                <div><span>配置滑点</span><strong>{{ formatPct(paperOverview.deviation?.configuredSlippagePct) }}</strong></div>
              </section>
              <a-alert type="info" show-icon :message="paperOverview.deviation?.comparisonNote" />
            </a-tab-pane>
          </a-tabs>
        </template>
      </a-tab-pane>
    </a-tabs>

    <a-modal v-model:open="positionVisible" :title="positionForm.positionId ? '编辑持仓' : '录入现有持仓'" width="680px" :confirm-loading="positionSaving" :after-close="handlePositionAfterClose" @ok="savePosition">
      <a-form :model="positionForm" :label-col="{ span: 6 }">
        <a-form-item label="股票 / 基金" required>
          <a-button v-if="!positionForm.securityId" block @click="openSecuritySearch('position')"><SearchOutlined />搜索标的</a-button>
          <div v-else class="selected-target"><div><strong>{{ positionSecurity.securityName }}</strong><span>{{ positionSecurity.symbol }} · {{ securityTypeName(positionSecurity.securityType) }}</span></div><a-button v-if="!positionForm.positionId" type="link" @click="openSecuritySearch('position')">更换</a-button></div>
        </a-form-item>
        <a-row :gutter="16">
          <a-col :span="12"><a-form-item label="持仓数量" :label-col="{ span: 10 }" required><a-input-number v-model:value="positionForm.quantity" :min="0.0001" :precision="4" style="width:100%" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="可用数量" :label-col="{ span: 10 }"><a-input-number v-model:value="positionForm.availableQuantity" :min="0" :precision="4" style="width:100%" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="成本价" :label-col="{ span: 10 }" required><a-input-number v-model:value="positionForm.costPrice" :min="0.000001" :precision="6" style="width:100%" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="持仓金额" :label-col="{ span: 10 }"><a-input-number v-model:value="positionForm.positionAmount" :min="0.01" :precision="2" style="width:100%" placeholder="自动计算" /></a-form-item></a-col>
        </a-row>
        <a-form-item label="首次买入日期"><a-date-picker v-model:value="positionForm.firstBuyDate" style="width:100%" /></a-form-item>
        <a-form-item label="备注"><a-textarea v-model:value="positionForm.remark" :rows="3" maxlength="255" /></a-form-item>
      </a-form>
    </a-modal>

    <a-modal v-model:open="settingVisible" title="账户与风控设置" :confirm-loading="settingSaving" @ok="saveSetting">
      <a-form :model="settingForm" :label-col="{ span: 8 }">
        <a-form-item label="账户总资金" required><a-input-number v-model:value="settingForm.totalCapital" :min="1" :precision="2" style="width:100%" /></a-form-item>
        <a-form-item label="总仓位上限" required><a-input-number v-model:value="settingForm.maxTotalPositionPct" :min="1" :max="100" addon-after="%" style="width:100%" /></a-form-item>
        <a-form-item label="单只仓位上限" required><a-input-number v-model:value="settingForm.maxSinglePositionPct" :min="1" :max="100" addon-after="%" style="width:100%" /></a-form-item>
        <a-form-item label="单笔风险预算" required><a-input-number v-model:value="settingForm.riskBudgetPct" :min="0.01" :max="20" :step="0.1" :precision="2" addon-after="%" style="width:100%" /><div class="setting-help">按入场价到止损价的预计最大损失约束建议数量。</div></a-form-item>
        <a-form-item label="风险偏好"><a-segmented v-model:value="settingForm.riskProfile" :options="riskOptions" block /><div class="setting-help">稳健=建议仓位×60%，均衡=×80%，进取=×100%；只影响建议仓位，不改变技术评分。</div></a-form-item>
      </a-form>
    </a-modal>

    <a-modal v-model:open="backtestCostVisible" title="成交与风险设置" width="620px" @ok="saveBacktestCostSetting">
      <a-form :model="backtestCostForm" :label-col="{ span: 8 }">
        <a-form-item label="总仓位上限"><a-input-number v-model:value="backtestCostForm.maxTotalPositionPct" :min="1" :max="100" addon-after="%" style="width:100%" /></a-form-item>
        <a-form-item label="单只仓位上限"><a-input-number v-model:value="backtestCostForm.maxSinglePositionPct" :min="1" :max="100" addon-after="%" style="width:100%" /></a-form-item>
        <a-form-item label="单笔风险预算"><a-input-number v-model:value="backtestCostForm.riskBudgetPct" :min="0.01" :max="20" :step="0.1" :precision="2" addon-after="%" style="width:100%" /></a-form-item>
        <a-form-item label="买卖佣金">
          <a-input-number v-model:value="backtestCostForm.commissionPct" :min="0" :max="2" :step="0.005" :precision="4" addon-after="%" style="width:100%" />
        </a-form-item>
        <a-form-item label="单笔最低佣金"><a-input-number v-model:value="backtestCostForm.minimumCommission" :min="0" :max="100" :step="1" :precision="2" addon-after="元" style="width:100%" /></a-form-item>
        <a-form-item label="股票卖出印花税">
          <a-input-number v-model:value="backtestCostForm.stampDutyPct" :min="0" :max="2" :step="0.01" :precision="4" addon-after="%" style="width:100%" />
        </a-form-item>
        <a-form-item label="股票过户费"><a-input-number v-model:value="backtestCostForm.transferFeePct" :min="0" :max="2" :step="0.0001" :precision="5" addon-after="%" style="width:100%" /></a-form-item>
        <a-form-item label="单边滑点">
          <a-input-number v-model:value="backtestCostForm.slippagePct" :min="0" :max="2" :step="0.01" :precision="4" addon-after="%" style="width:100%" />
        </a-form-item>
        <a-form-item label="最大成交参与率">
          <a-input-number v-model:value="backtestCostForm.maxParticipationPct" :min="0.01" :max="100" :step="0.5" :precision="2" addon-after="%" style="width:100%" />
        </a-form-item>
        <a-alert type="info" show-icon message="买入数量同时受资金、风险预算、总/单只仓位、100股整数手和成交额参与率约束；股票卖出另收印花税，ETF不收。" />
      </a-form>
      <template #footer>
        <a-button @click="restoreBacktestCostDefaults"><ReloadOutlined />恢复默认值</a-button>
        <a-button @click="backtestCostVisible = false">取消</a-button>
        <a-button type="primary" @click="saveBacktestCostSetting">确定</a-button>
      </template>
    </a-modal>

    <a-modal v-model:open="suggestionVersionVisible" :title="selectedAdjustmentSuggestion?.applicable ? '按改善建议创建调整版本' : '按未通过候选创建观察版本'" :confirm-loading="suggestionVersionSaving" ok-text="确认创建" @ok="createSuggestionVersion">
      <a-alert :type="selectedAdjustmentSuggestion?.applicable ? 'info' : 'warning'" show-icon
        :message="selectedAdjustmentSuggestion?.applicable ? '候选只在既有验证区间复算中改善。新版本不会自动启用或覆盖当前策略，仍需重新完成独立验证。' : '该候选没有同时改善收益与风险条件。观察版本只用于追加回测，验证通过前不要启用。'" />
      <div v-if="selectedAdjustmentSuggestion" class="suggestion-confirm">
        <div><span>调整目标</span><strong>{{ selectedAdjustmentSuggestion.issue }}</strong></div>
        <p>{{ selectedAdjustmentSuggestion.reason }}</p>
        <div class="suggestion-change-list">
          <div v-for="change in selectedAdjustmentSuggestion.adjustments" :key="change"><CheckCircleOutlined />{{ change }}</div>
        </div>
        <a-form-item label="新版本名称" required><a-input v-model:value="suggestionVersionName" :maxlength="50" /></a-form-item>
        <small>创建后将自动选为历史回测使用的版本；确认效果稳定后，再到因子配置页面手动启用。</small>
      </div>
    </a-modal>

    <a-modal v-model:open="portfolioHistoryVisible" title="组合回测记录" width="980px" :footer="null">
      <a-table size="small" row-key="runId" :loading="portfolioHistoryLoading" :columns="portfolioHistoryColumns" :data-source="portfolioHistory" :pagination="{ pageSize: 10 }">
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'totalReturnPct'"><span :class="profitClass(record.totalReturnPct)">{{ signedPct(record.totalReturnPct) }}</span></template>
          <template v-else-if="column.dataIndex === 'maxDrawdownPct'">{{ formatPct(record.maxDrawdownPct) }}</template>
          <template v-else-if="column.dataIndex === 'action'"><a-button type="link" @click="loadPortfolioHistory(record)">查看结果</a-button></template>
        </template>
      </a-table>
    </a-modal>

    <a-modal v-model:open="rollingHistoryVisible" title="滚动验证记录" width="1120px" :footer="null">
      <a-table size="small" row-key="runId" :loading="rollingHistoryLoading" :columns="rollingHistoryColumns" :data-source="rollingHistory" :pagination="{ pageSize: 10 }" :scroll="{ x: 1050 }">
        <template #bodyCell="{ column, record }">
          <template v-if="['averageValidationReturnPct','averageExcessReturnPct'].includes(column.dataIndex)"><span :class="profitClass(record[column.dataIndex])">{{ signedPct(record[column.dataIndex]) }}</span></template>
          <template v-else-if="column.dataIndex === 'conclusionLabel'"><a-tag :color="record.conclusion === 'READY_FOR_PAPER' ? 'green' : record.conclusion === 'NEED_MORE_DATA' ? 'blue' : 'orange'">{{ record.conclusionLabel }}</a-tag></template>
          <template v-else-if="column.dataIndex === 'action'"><a-button type="link" @click="loadRollingHistory(record)">查看结果</a-button></template>
        </template>
      </a-table>
    </a-modal>

    <a-modal v-model:open="paperAccountVisible" title="模拟账户参数" width="720px" :confirm-loading="paperAccountSaving" :ok-button-props="{ disabled: paperAccountLocked }" @ok="savePaperAccount">
      <a-alert type="warning" show-icon message="账户产生计划、订单或持仓后，开户参数不能覆盖修改；策略与费用会保存为不可变快照。" />
      <a-form :model="paperAccountForm" :label-col="{ span: 8 }" class="paper-account-form" :disabled="paperAccountLocked">
        <a-row :gutter="16">
          <a-col :span="12"><a-form-item label="账户名称" required><a-input v-model:value="paperAccountForm.accountName" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="策略版本"><a-select v-model:value="paperAccountForm.strategyVersionId" allow-clear placeholder="当前启用配置" :options="strategyVersionOptions" style="width:100%" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="候选范围"><a-select v-model:value="paperAccountForm.securityType" :options="batchTypeOptions" style="width:100%" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="候选数量"><a-input-number v-model:value="paperAccountForm.candidateLimit" :min="5" :max="100" style="width:100%" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="初始资金" required><a-input-number v-model:value="paperAccountForm.initialCash" :min="1000" :step="10000" style="width:100%" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="最多持仓"><a-input-number v-model:value="paperAccountForm.maxPositions" :min="1" :max="50" style="width:100%" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="总仓位上限"><a-input-number v-model:value="paperAccountForm.maxTotalPositionPct" :min="1" :max="100" addon-after="%" style="width:100%" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="单只仓位"><a-input-number v-model:value="paperAccountForm.maxSinglePositionPct" :min="1" :max="100" addon-after="%" style="width:100%" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="风险预算"><a-input-number v-model:value="paperAccountForm.riskBudgetPct" :min="0.01" :max="20" addon-after="%" style="width:100%" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="佣金"><a-input-number v-model:value="paperAccountForm.commissionPct" :min="0" :max="2" :precision="4" addon-after="%" style="width:100%" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="最低佣金"><a-input-number v-model:value="paperAccountForm.minimumCommission" :min="0" addon-after="元" style="width:100%" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="印花税"><a-input-number v-model:value="paperAccountForm.stampDutyPct" :min="0" :max="2" :precision="4" addon-after="%" style="width:100%" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="过户费"><a-input-number v-model:value="paperAccountForm.transferFeePct" :min="0" :max="2" :precision="5" addon-after="%" style="width:100%" /></a-form-item></a-col>
          <a-col :span="12"><a-form-item label="滑点"><a-input-number v-model:value="paperAccountForm.slippagePct" :min="0" :max="2" :precision="4" addon-after="%" style="width:100%" /></a-form-item></a-col>
        </a-row>
      </a-form>
    </a-modal>

    <a-modal v-model:open="paperCashVisible" title="记录模拟分红或补充流水" :confirm-loading="paperCashSaving" @ok="savePaperCash">
      <a-form :model="paperCashForm" :label-col="{ span: 7 }">
        <a-form-item label="业务日期" required><a-date-picker v-model:value="paperCashForm.tradeDate" style="width:100%" /></a-form-item>
        <a-form-item label="业务类型"><a-select v-model:value="paperCashForm.businessType" :options="[{ label: '现金分红', value: 'DIVIDEND' }, { label: '补充资金流水', value: 'ADJUSTMENT' }]" /></a-form-item>
        <a-form-item label="金额" required><a-input-number v-model:value="paperCashForm.amount" :min="0.01" :precision="2" addon-after="元" style="width:100%" /></a-form-item>
        <a-form-item label="说明" required><a-textarea v-model:value="paperCashForm.note" :rows="3" maxlength="500" /></a-form-item>
      </a-form>
    </a-modal>

    <a-modal v-model:open="addWatchlistVisible" title="加入自选" @ok="addToWatchlist">
      <a-form :label-col="{ span: 5 }">
        <a-form-item label="标的"><strong>{{ addWatchlistTarget?.securityName }} {{ addWatchlistTarget?.symbol }}</strong></a-form-item>
        <a-form-item label="自选分组" required>
          <a-select v-model:value="selectedWatchlistGroupId" :options="watchlistGroupOptions" placeholder="请选择自选分组" />
        </a-form-item>
      </a-form>
    </a-modal>

    <SecurityKlineDrawer ref="klineDrawer" />

    <a-modal v-model:open="securityVisible" title="选择股票、ETF或基金" :footer="null" width="760px" :z-index="1100" :after-close="handleSecurityAfterClose">
      <a-input-search v-model:value="securityKeyword" placeholder="输入代码或名称" :loading="securityLoading" @search="searchSecurities" />
      <a-table class="security-table" size="small" row-key="securityId" :loading="securityLoading" :columns="securityColumns" :data-source="securityResults" :pagination="false">
        <template #bodyCell="{ column, record }"><template v-if="column.dataIndex === 'action'"><a-button type="primary" size="small" @click="chooseSecurity(record)">选择</a-button></template></template>
      </a-table>
    </a-modal>
  </div>
</template>

<script setup>
  import { computed, nextTick, onActivated, onBeforeUnmount, onMounted, reactive, ref } from 'vue';
  import { useRouter } from 'vue-router';
  import dayjs from 'dayjs';
  import * as echarts from 'echarts';
  import { message, Modal } from 'ant-design-vue';
  import { CheckCircleOutlined, ClockCircleOutlined, CopyOutlined, DeleteOutlined, DownloadOutlined, EditOutlined, HistoryOutlined, LineChartOutlined, PlayCircleOutlined, PlusOutlined, QuestionCircleOutlined, ReloadOutlined, SearchOutlined, SettingOutlined, ThunderboltOutlined, WarningOutlined } from '@ant-design/icons-vue';
  import { quantApi } from '/@/api/business/quant/quant-api';
  import { quantDecisionApi } from '/@/api/business/quant/quant-decision-api';
  import { quantActionColor, quantTradeSideColor, quantTradeSideLabel } from '/@/constants/business/quant/quant-const';
  import QuantCandidatePool from './components/quant-candidate-pool.vue';
  import SecurityKlineDrawer from '../components/security-kline-drawer.vue';
  import IntradayDecisionPanel from './components/intraday-decision-panel.vue';
  import IntradayTools from './components/intraday-tools.vue';

  const router = useRouter();
  const activeTab = ref('positions');
  const overviewLoading = ref(false);
  const overviewError = ref('');
  const overview = reactive({ setting: {}, positions: [], totalPositionAmount: 0, totalMarketValue: 0, totalProfitAmount: 0, totalProfitPct: 0, totalPositionPct: 0 });
  const positionVisible = ref(false);
  const positionSaving = ref(false);
  const positionForm = reactive(emptyPosition());
  const positionSecurity = reactive({});
  const settingVisible = ref(false);
  const settingSaving = ref(false);
  const settingForm = reactive({ totalCapital: 100000, maxTotalPositionPct: 70, maxSinglePositionPct: 10, riskBudgetPct: 1, riskProfile: 'BALANCED' });
  const securityVisible = ref(false);
  const pendingSecurityOpen = ref(false);
  const reopenPositionAfterSearch = ref(false);
  const securityLoading = ref(false);
  const securitySearchError = ref('');
  const securityKeyword = ref('');
  const securityResults = ref([]);
  const securityPurpose = ref('analysis');
  const selectedSecurity = ref(null);
  const klineDrawer = ref();
  const addWatchlistVisible = ref(false);
  const addWatchlistTarget = ref(null);
  const selectedWatchlistGroupId = ref();
  const decision = ref(null);
  const analysisLoading = ref(false);
  const analysisError = ref('');
  const backtestLoading = ref(false);
  const backtestCostVisible = ref(false);
  const backtestMode = ref('single');
  const backtestResult = ref(null);
  const batchBacktestResult = ref(null);
  const segmentedBacktestResult = ref(null);
  const portfolioBacktestResult = ref(null);
  const portfolioHistoryVisible = ref(false);
  const portfolioHistoryLoading = ref(false);
  const portfolioHistory = ref([]);
  const rollingBacktestResult = ref(null);
  const rollingHistoryVisible = ref(false);
  const rollingHistoryLoading = ref(false);
  const rollingHistory = ref([]);
  const watchlistGroups = ref([]);
  const industryOptions = ref([]);
  const industryLoading = ref(false);
  const backtestRange = ref([]);
  const tuningRange = ref([]);
  const validationRange = ref([]);
  const selectedAdjustmentSuggestion = ref(null);
  const adjustmentSuggestionList = computed(() => (backtestMode.value === 'rolling'
    ? rollingBacktestResult.value?.adjustmentSuggestions
    : batchBacktestResult.value?.adjustmentSuggestions) || []);
  const applicableAdjustmentSuggestions = computed(() => adjustmentSuggestionList.value
    .filter((item) => item.applicable && item.proposedConfig));
  const preferredAdjustmentSuggestion = computed(() => {
    const all = adjustmentSuggestionList.value;
    const pool = applicableAdjustmentSuggestions.value.length
      ? applicableAdjustmentSuggestions.value
      : all.filter((item) => item.proposedConfig);
    return [...pool].sort((left, right) => Number(right.validationScoreImprovement || 0) - Number(left.validationScoreImprovement || 0))[0] || null;
  });
  const hasApplicableAdjustment = computed(() => applicableAdjustmentSuggestions.value.length > 0);
  const adjustmentDecisionTitle = computed(() => {
    if (hasApplicableAdjustment.value) {
      return backtestMode.value === 'rolling'
        ? `系统结论：有 ${applicableAdjustmentSuggestions.value.length} 条方案在相同窗口复算中改善`
        : `系统结论：有 ${applicableAdjustmentSuggestions.value.length} 条方案通过后段验证`;
    }
    return backtestMode.value === 'rolling'
      ? '系统结论：当前策略和候选方案均未满足改善条件'
      : '系统结论：当前策略未通过，暂停新增买入并保留为基线';
  });
  const adjustmentDecisionDescription = computed(() => {
    if (hasApplicableAdjustment.value) {
      return backtestMode.value === 'rolling'
        ? '优先选择综合得分改善最大且通过回撤保护的方案；这只是使用相同历史窗口筛选候选，创建后必须重新执行完整验证，不能直接用于模拟盘或实盘。'
        : '优先选择综合得分改善最大且已通过收益、回撤保护条件的方案；创建后仍需继续滚动验证，不能直接用于实盘。';
    }
    const preferred = preferredAdjustmentSuggestion.value;
    if (!preferred) return '当前策略没有足够证据支持新增买入。先扩大回测区间和标的数量，再执行组合回测与滚动验证。';
    const score = Number(preferred.validationScoreImprovement || 0).toFixed(2);
    return `当前策略未通过且所有候选都未同时改善收益与风险条件，因此原配置只保留为研究基线。可选“${preferred.issue}”创建观察版本；它的综合得分变化为 ${score}，仍不代表建议采纳。`;
  });
  const suggestionVersionVisible = ref(false);
  const suggestionVersionSaving = ref(false);
  const suggestionVersionName = ref('');
  const backtestForm = reactive({ initialCapital: 100000, adjustType: 'forward', maxTotalPositionPct: 70, maxSinglePositionPct: 10, riskBudgetPct: 1, commissionRate: 0.00025, minimumCommission: 5, stampDutyRate: 0.0005, transferFeeRate: 0.00001, slippageRate: 0.001, maxParticipationPct: 5 });
  const backtestCostForm = reactive({ maxTotalPositionPct: 70, maxSinglePositionPct: 10, riskBudgetPct: 1, commissionPct: 0.025, minimumCommission: 5, stampDutyPct: 0.05, transferFeePct: 0.001, slippagePct: 0.1, maxParticipationPct: 5 });
  const batchBacktestForm = reactive({ securityType: 'ALL', industrySectorCodes: [], strategyVersionId: undefined, limit: 100 });
  const portfolioBacktestForm = reactive({ poolType: 'MARKET', watchlistGroupId: undefined, maxPositions: 10, benchmarkCode: '000300.SH' });
  const rollingBacktestForm = reactive({ trainingMonths: 12, validationMonths: 3, stepMonths: 3, maxWindows: 6, sensitivityScoreStep: 2 });
  const strategyVersions = ref([]);
  const equityChartRef = ref();
  const portfolioChartRef = ref();
  const paperChartRef = ref();
  const paperLoading = ref(false);
  const paperPlanLoading = ref(false);
  const paperMatchLoading = ref(false);
  const paperAccountVisible = ref(false);
  const paperAccountSaving = ref(false);
  const paperCashVisible = ref(false);
  const paperCashSaving = ref(false);
  const paperMatchDate = ref();
  const paperOverview = reactive({ account: null, positions: [], plans: [], orders: [], fills: [], ledger: [], nav: [], deviation: {} });
  const paperAccountForm = reactive({ accountName: '衡策模拟账户', strategyVersionId: undefined, securityType: 'ALL', candidateLimit: 20, initialCash: 100000, maxTotalPositionPct: 70, maxSinglePositionPct: 10, riskBudgetPct: 1, maxPositions: 10, commissionPct: 0.025, minimumCommission: 5, stampDutyPct: 0.05, transferFeePct: 0.001, slippagePct: 0.1 });
  const paperCashForm = reactive({ tradeDate: dayjs(), businessType: 'DIVIDEND', amount: undefined, note: '' });
  let equityChart;
  let portfolioChart;
  let paperChart;
  let overviewRequestVersion = 0;
  let securitySearchRequestVersion = 0;
  let analysisRequestVersion = 0;
  let lastOverviewLoadAt = 0;

  const riskOptions = [{ label: '稳健 60%', value: 'CONSERVATIVE' }, { label: '均衡 80%', value: 'BALANCED' }, { label: '进取 100%', value: 'AGGRESSIVE' }];
  const positionColumns = [
    { title: '标的', dataIndex: 'security', width: 180, fixed: 'left' }, { title: '数量/份额', dataIndex: 'quantity', width: 110, align: 'right' },
    { title: '可用数量', dataIndex: 'availableQuantity', width: 110, align: 'right' }, { title: '成本价', dataIndex: 'costPrice', width: 100, align: 'right' },
    { title: '投入金额', dataIndex: 'positionAmount', width: 120, align: 'right' }, { title: '现价', dataIndex: 'currentPrice', width: 110, align: 'right' },
    { title: '当前市值', dataIndex: 'marketValue', width: 120, align: 'right' }, { title: '持仓盈亏', dataIndex: 'profitAmount', width: 120, align: 'right' },
    { title: '收益率', dataIndex: 'profitPct', width: 100, align: 'right' }, { title: '账户仓位', dataIndex: 'positionPct', width: 100, align: 'right' },
    { title: '首次买入', dataIndex: 'firstBuyDate', width: 120 }, { title: '操作', dataIndex: 'action', width: 170, fixed: 'right' },
  ];
  const securityColumns = [{ title: '代码', dataIndex: 'symbol', width: 150 }, { title: '名称', dataIndex: 'securityName' }, { title: '类型', dataIndex: 'securityType', width: 100 }, { title: '市场', dataIndex: 'market', width: 80 }, { title: '操作', dataIndex: 'action', width: 80 }];
  const tradeColumns = [{ title: '买入日期', dataIndex: 'buyDate' }, { title: '买入价', dataIndex: 'buyPrice', align: 'right' }, { title: '卖出日期', dataIndex: 'sellDate' }, { title: '卖出价', dataIndex: 'sellPrice', align: 'right' }, { title: '数量', dataIndex: 'quantity', align: 'right' }, { title: '费用', dataIndex: 'totalFee', align: 'right' }, { title: '计划风险', dataIndex: 'plannedRiskAmount', align: 'right' }, { title: '持有天数', dataIndex: 'holdingDays', align: 'right' }, { title: '盈亏', dataIndex: 'profitAmount', align: 'right' }, { title: '收益率', dataIndex: 'returnPct', align: 'right' }, { title: '退出原因', dataIndex: 'exitReason', width: 220 }];
  const orderColumns = [{ title: '信号日', dataIndex: 'signalDate' }, { title: '委托日', dataIndex: 'orderDate' }, { title: '方向', dataIndex: 'side' }, { title: '状态', dataIndex: 'status' }, { title: '申请数量', dataIndex: 'requestedQuantity', align: 'right' }, { title: '成交数量', dataIndex: 'filledQuantity', align: 'right' }, { title: '成交价', dataIndex: 'fillPrice', align: 'right' }, { title: '费用', dataIndex: 'fee', align: 'right' }, { title: '说明', dataIndex: 'reason', width: 260 }];
  const factorAttributionColumns = [
    { title: '因子', dataIndex: 'factorName', width: 150 },
    { title: '分摊盈亏', dataIndex: 'profitAmount', width: 120, align: 'right', sorter: (a, b) => Number(a.profitAmount || 0) - Number(b.profitAmount || 0) },
    { title: '分摊收益率', dataIndex: 'profitPct', width: 120, align: 'right' },
    { title: '净盈亏贡献', dataIndex: 'contributionPct', width: 120, align: 'right' },
    { title: '平均入场分', dataIndex: 'avgEntryScore', width: 120, align: 'right' },
    { title: '参与交易', dataIndex: 'tradeCount', width: 100, align: 'right' },
    { title: '结论', dataIndex: 'conclusion', width: 100 },
  ];
  const batchTypeOptions = [{ label: '全部', value: 'ALL' }, { label: 'A股', value: 'STOCK' }, { label: 'ETF', value: 'ETF' }];
  const benchmarkOptions = [{ label: '沪深300', value: '000300.SH' }, { label: '中证500', value: '000905.SH' }];
  const adjustTypeOptions = [
    { label: '前复权（默认）', value: 'forward' },
    { label: '差值前复权', value: 'forward_additive' },
    { label: '不复权+企业行为', value: 'none' },
  ];
  const batchBacktestColumns = [
    { title: '标的', dataIndex: 'security', width: 190, fixed: 'left' },
    { title: '策略收益', dataIndex: 'strategyReturnPct', width: 110, align: 'right', sorter: (a, b) => Number(a.strategyReturnPct) - Number(b.strategyReturnPct) },
    { title: '同期基准', dataIndex: 'benchmarkReturnPct', width: 110, align: 'right' },
    { title: '超额收益', dataIndex: 'excessReturnPct', width: 110, align: 'right', sorter: (a, b) => Number(a.excessReturnPct) - Number(b.excessReturnPct) },
    { title: '最大回撤', dataIndex: 'maxDrawdownPct', width: 110, align: 'right', sorter: (a, b) => Number(a.maxDrawdownPct) - Number(b.maxDrawdownPct) },
    { title: '胜率', dataIndex: 'winRatePct', width: 90, align: 'right' },
    { title: '交易次数', dataIndex: 'tradeCount', width: 100, align: 'right' },
    { title: '相对基准', dataIndex: 'outperform', width: 100 },
  ];
  const strategyVersionOptions = computed(() => strategyVersions.value.map((item) => ({ label: `${item.versionName}${item.activeFlag ? '（启用）' : ''}`, value: item.versionId })));
  const paperAccountLocked = computed(() => Boolean(paperOverview.account && ((paperOverview.plans || []).length || (paperOverview.orders || []).length || (paperOverview.positions || []).length)));
  const segmentedColumns = [
    { title: '验证区间', dataIndex: 'stage', width: 120 }, { title: '平均收益', dataIndex: 'averageStrategyReturnPct', align: 'right' },
    { title: '收益中位数', dataIndex: 'medianStrategyReturnPct', align: 'right' }, { title: '平均超额收益', dataIndex: 'averageExcessReturnPct', align: 'right' },
    { title: '盈利比例', dataIndex: 'profitableRatePct', align: 'right' }, { title: '跑赢比例', dataIndex: 'outperformRatePct', align: 'right' },
    { title: '平均最大回撤', dataIndex: 'averageMaxDrawdownPct', align: 'right' }, { title: '评价', dataIndex: 'qualified', width: 90 },
  ];
  const segmentedRows = computed(() => segmentedBacktestResult.value ? [
    { stage: '调参区', ...segmentedBacktestResult.value.tuningResult },
    { stage: '样本外', ...segmentedBacktestResult.value.validationResult },
  ] : []);
  const isPortfolioMode = computed(() => ['portfolio', 'rolling'].includes(backtestMode.value));
  const backtestButtonText = computed(() => ({ single: '执行回测', batch: '批量回测', segmented: '开始分段验证', portfolio: '组合回测', rolling: '开始滚动验证' }[backtestMode.value]));
  const backtestHelpText = computed(() => {
    if (backtestMode.value === 'rolling') return '固定同一策略版本，按月份生成互不重叠的验证窗口，并仅对买入分数做上下邻域扰动；结论最多到“可进入模拟盘”。';
    if (backtestMode.value === 'portfolio') return `组合回测使用一个共享账户，每日先卖后买；同日候选按评分降序和标的ID稳定排序，现金不会重复分配；当前复权口径：${adjustTypeLabel(backtestForm.adjustType)}。`;
    if (['batch', 'segmented'].includes(backtestMode.value)) return '可限定一个或多个行业。标的超过上限时按类型、市场和行业比例分层，在层内按代码均匀选取；不按当前评分预选，避免未来数据偏差。';
    return `前一交易日收盘信号、下一交易日成交；复权口径 ${adjustTypeLabel(backtestForm.adjustType)}；单只仓位 ${backtestForm.maxSinglePositionPct}%、风险预算 ${backtestForm.riskBudgetPct}%、佣金 ${ratePct(backtestForm.commissionRate)}（最低 ${formatMoney(backtestForm.minimumCommission)}）。`;
  });
  const rollingConclusionType = computed(() => rollingBacktestResult.value?.conclusion === 'READY_FOR_PAPER' ? 'success' : rollingBacktestResult.value?.conclusion === 'NEED_MORE_DATA' ? 'info' : 'warning');
  const watchlistGroupOptions = computed(() => watchlistGroups.value.map((item) => ({ label: `${item.groupName}（${item.itemCount || 0}）`, value: item.groupId })));
  const portfolioOrders = computed(() => (portfolioBacktestResult.value?.orders || []).map((item, index) => ({ ...item, orderKey: `${item.tradeDate}-${item.securityId}-${item.side}-${index}` })));
  const portfolioHoldings = computed(() => (portfolioBacktestResult.value?.holdings || []).map((item, index) => ({ ...item, holdingKey: `${item.tradeDate}-${item.securityId}-${index}` })));
  const portfolioPointColumns = [{ title: '日期', dataIndex: 'tradeDate' }, { title: '现金', dataIndex: 'cash', align: 'right' }, { title: '持仓市值', dataIndex: 'marketValue', align: 'right' }, { title: '总资产', dataIndex: 'totalEquity', align: 'right' }, { title: '仓位', dataIndex: 'positionPct', align: 'right' }, { title: '持仓数', dataIndex: 'positionCount', align: 'right' }, { title: '基准资产', dataIndex: 'benchmarkEquity', align: 'right' }];
  const portfolioOrderColumns = [{ title: '信号日', dataIndex: 'signalDate', width: 110 }, { title: '交易日', dataIndex: 'tradeDate', width: 110 }, { title: '标的', dataIndex: 'security', width: 180 }, { title: '评分', dataIndex: 'score', width: 70, align: 'right' }, { title: '方向', dataIndex: 'side', width: 70 }, { title: '状态', dataIndex: 'status', width: 105 }, { title: '成交数量', dataIndex: 'filledQuantity', width: 100, align: 'right' }, { title: '成交价', dataIndex: 'fillPrice', width: 90, align: 'right' }, { title: '成交额', dataIndex: 'amount', width: 110, align: 'right' }, { title: '费用', dataIndex: 'fee', width: 90, align: 'right' }, { title: '原因', dataIndex: 'reason', width: 280 }];
  const portfolioHoldingColumns = [{ title: '日期', dataIndex: 'tradeDate', width: 110 }, { title: '标的', dataIndex: 'security', width: 180 }, { title: '数量', dataIndex: 'quantity', width: 100, align: 'right' }, { title: '平均成本', dataIndex: 'averageCost', width: 100, align: 'right' }, { title: '收盘价', dataIndex: 'closePrice', width: 90, align: 'right' }, { title: '市值', dataIndex: 'marketValue', width: 120, align: 'right' }, { title: '浮动盈亏', dataIndex: 'unrealizedProfit', width: 120, align: 'right' }, { title: '账户占比', dataIndex: 'positionPct', width: 100, align: 'right' }];
  const portfolioHistoryColumns = [{ title: '编号', dataIndex: 'runId', width: 80 }, { title: '股票池', dataIndex: 'poolDescription' }, { title: '区间', customRender: ({ record }) => `${record.startDate} 至 ${record.endDate}`, width: 210 }, { title: '收益', dataIndex: 'totalReturnPct', width: 100 }, { title: '最大回撤', dataIndex: 'maxDrawdownPct', width: 100 }, { title: '时间', dataIndex: 'createTime', width: 170 }, { title: '操作', dataIndex: 'action', width: 90 }];
  const rollingWindowColumns = [
    { title: '窗口', dataIndex: 'sequenceNo', width: 70, fixed: 'left' }, { title: '训练区', dataIndex: 'trainingRange', width: 220 }, { title: '验证区', dataIndex: 'validationRange', width: 220 },
    { title: '训练收益', dataIndex: 'trainingReturnPct', width: 100, align: 'right' }, { title: '验证收益', dataIndex: 'validationReturnPct', width: 100, align: 'right' },
    { title: '基准收益', dataIndex: 'benchmarkReturnPct', width: 100, align: 'right' }, { title: '超额收益', dataIndex: 'excessReturnPct', width: 100, align: 'right' },
    { title: '最大回撤', dataIndex: 'maxDrawdownPct', width: 100, align: 'right' }, { title: '夏普', dataIndex: 'sharpeRatio', width: 80, align: 'right' },
    { title: '卖出交易', dataIndex: 'tradeCount', width: 90, align: 'right' }, { title: '市场环境', dataIndex: 'marketRegimeLabel', width: 100 }, { title: '评价', dataIndex: 'qualified', width: 90, fixed: 'right' },
  ];
  const rollingSensitivityColumns = [
    { title: '场景', dataIndex: 'scenarioLabel', width: 150 }, { title: '买入分数', dataIndex: 'buyScore', width: 100, align: 'right' },
    { title: '平均验证收益', dataIndex: 'averageReturnPct', width: 130, align: 'right' }, { title: '平均最大回撤', dataIndex: 'averageMaxDrawdownPct', width: 130, align: 'right' },
    { title: '盈利窗口', dataIndex: 'profitableWindowCount', width: 100, align: 'right' }, { title: '达标窗口', dataIndex: 'qualifiedWindowCount', width: 100, align: 'right' },
    { title: '敏感性', dataIndex: 'sensitiveFlag', width: 90 }, { title: '说明', dataIndex: 'note' },
  ];
  const rollingHistoryColumns = [
    { title: '编号', dataIndex: 'runId', width: 75, fixed: 'left' }, { title: '股票池', dataIndex: 'poolDescription', width: 180 },
    { title: '总体区间', customRender: ({ record }) => `${record.startDate} 至 ${record.endDate}`, width: 210 }, { title: '达标窗口', customRender: ({ record }) => `${record.qualifiedWindowCount}/${record.windowCount}`, width: 100 },
    { title: '平均收益', dataIndex: 'averageValidationReturnPct', width: 105 }, { title: '平均超额', dataIndex: 'averageExcessReturnPct', width: 105 },
    { title: '结论', dataIndex: 'conclusionLabel', width: 130 }, { title: '时间', dataIndex: 'createTime', width: 170 }, { title: '操作', dataIndex: 'action', width: 90, fixed: 'right' },
  ];
  const paperPositionColumns = [
    { title: '标的', dataIndex: 'security', width: 180, fixed: 'left' }, { title: '持仓数量', dataIndex: 'quantity', width: 110, align: 'right' },
    { title: '可卖数量', dataIndex: 'availableQuantity', width: 110, align: 'right' }, { title: '平均成本', dataIndex: 'averageCost', width: 105, align: 'right' },
    { title: '最新价', dataIndex: 'latestPrice', width: 95, align: 'right' }, { title: '持仓市值', dataIndex: 'marketValue', width: 120, align: 'right' },
    { title: '浮动盈亏', dataIndex: 'unrealizedProfit', width: 120, align: 'right' }, { title: '仓位', dataIndex: 'positionPct', width: 90, align: 'right' },
    { title: '最近买入日', dataIndex: 'latestBuyDate', width: 120 },
  ];
  const paperPlanColumns = [
    { title: '信号日', dataIndex: 'signalDate', width: 110 }, { title: '数据截止日', dataIndex: 'dataCutoffDate', width: 110 }, { title: '标的', dataIndex: 'security', width: 180 }, { title: '方向', dataIndex: 'side', width: 75 },
    { title: '评分', dataIndex: 'score', width: 75, align: 'right' }, { title: '目标仓位', dataIndex: 'targetPositionPct', width: 100, align: 'right' },
    { title: '止损价', dataIndex: 'stopLoss', width: 95, align: 'right' }, { title: '止盈价', dataIndex: 'takeProfit', width: 95, align: 'right' },
    { title: '策略版本', dataIndex: 'strategyVersionName', width: 150 }, { title: '状态', dataIndex: 'planStatus', width: 100 },
    { title: '建议理由', dataIndex: 'reasonJson', width: 300 }, { title: '状态说明', dataIndex: 'statusNote', width: 260 }, { title: '操作', dataIndex: 'action', width: 80, fixed: 'right' },
  ];
  const paperOrderColumns = [
    { title: '订单日', dataIndex: 'orderDate', width: 110 }, { title: '标的', dataIndex: 'security', width: 180 }, { title: '方向', dataIndex: 'side', width: 75 },
    { title: '申请数量', dataIndex: 'requestedQuantity', width: 110, align: 'right' }, { title: '成交数量', dataIndex: 'filledQuantity', width: 110, align: 'right' },
    { title: '状态', dataIndex: 'orderStatus', width: 100 }, { title: '说明', dataIndex: 'reason', width: 300 },
  ];
  const paperFillColumns = [
    { title: '成交日', dataIndex: 'tradeDate', width: 110 }, { title: '标的', dataIndex: 'securityName', width: 150 }, { title: '代码', dataIndex: 'symbol', width: 120 },
    { title: '方向', dataIndex: 'side', width: 75, customRender: ({ text }) => text === 'BUY' ? '买入' : '卖出' },
    { title: '数量', dataIndex: 'quantity', width: 110, align: 'right' }, { title: '成交价', dataIndex: 'fillPrice', width: 100, align: 'right' },
    { title: '成交额', dataIndex: 'amount', width: 120, align: 'right' }, { title: '费用', dataIndex: 'fee', width: 90, align: 'right' },
    { title: '已实现盈亏', dataIndex: 'realizedProfit', width: 120, align: 'right' },
  ];
  const paperLedgerColumns = [
    { title: '日期', dataIndex: 'tradeDate', width: 110 }, { title: '类型', dataIndex: 'businessType', width: 110, customRender: ({ text }) => paperStatusName(text) },
    { title: '资金变动', dataIndex: 'cashChange', width: 130, align: 'right' }, { title: '变动后余额', dataIndex: 'cashBalance', width: 130, align: 'right' },
    { title: '说明', dataIndex: 'note' }, { title: '操作', dataIndex: 'action', width: 80 },
  ];
  const paperNavColumns = [
    { title: '日期', dataIndex: 'tradeDate', width: 110 }, { title: '可用现金', dataIndex: 'availableCash', align: 'right' },
    { title: '持仓市值', dataIndex: 'marketValue', align: 'right' }, { title: '账户权益', dataIndex: 'totalEquity', align: 'right' },
    { title: '已实现盈亏', dataIndex: 'realizedProfit', align: 'right' }, { title: '浮动盈亏', dataIndex: 'unrealizedProfit', align: 'right' },
    { title: '持仓数', dataIndex: 'positionCount', width: 90, align: 'right' },
  ];
  const strategyConfigKeys = ['trendWeight', 'momentumWeight', 'volumeWeight', 'riskWeight', 'stabilityWeight', 'fundamentalWeight', 'buyScore', 'holdScore', 'sellScore', 'reducePositionPct', 'atrStopMultiplier', 'atrTakeProfitMultiplier', 'maxHoldingDays', 'cooldownDays'];
  const pageError = computed(() => overviewError.value || securitySearchError.value || analysisError.value);

  function emptyPosition() { return { positionId: undefined, securityId: undefined, quantity: undefined, availableQuantity: undefined, costPrice: undefined, positionAmount: undefined, firstBuyDate: undefined, remark: '' }; }

  async function loadOverview(forceRefresh = false) {
    const currentRequestVersion = ++overviewRequestVersion;
    overviewLoading.value = true;
    try {
      const response = await quantDecisionApi.getOverview(forceRefresh);
      if (currentRequestVersion !== overviewRequestVersion) return;
      Object.assign(overview, response.data || {});
      overviewError.value = '';
      lastOverviewLoadAt = Date.now();
    } catch (error) {
      if (currentRequestVersion !== overviewRequestVersion) return;
      overviewError.value = '持仓概览加载失败，当前仍保留上一次可用结果。';
    } finally {
      if (currentRequestVersion === overviewRequestVersion) overviewLoading.value = false;
    }
  }

  function openPosition() { Object.assign(positionForm, emptyPosition()); Object.keys(positionSecurity).forEach((key) => delete positionSecurity[key]); positionVisible.value = true; }
  function editPosition(record) { Object.assign(positionForm, { positionId: record.positionId, securityId: record.securityId, quantity: record.quantity, availableQuantity: record.availableQuantity, costPrice: record.costPrice, positionAmount: record.positionAmount, firstBuyDate: record.firstBuyDate ? dayjs(record.firstBuyDate) : undefined, remark: record.remark }); Object.assign(positionSecurity, record); positionVisible.value = true; }
  async function savePosition() {
    if (!positionForm.securityId || !positionForm.quantity || !positionForm.costPrice) return message.warning('请选择标的并填写持仓数量和成本价');
    positionSaving.value = true;
    try {
      await quantDecisionApi.savePosition({ ...positionForm, firstBuyDate: positionForm.firstBuyDate?.format('YYYY-MM-DD') });
      message.success('持仓已保存'); positionVisible.value = false; await loadOverview(true);
    } finally { positionSaving.value = false; }
  }
  function removePosition(record) { Modal.confirm({ title: '删除持仓', content: `确认删除“${record.securityName}”的当前持仓吗？`, okType: 'danger', onOk: async () => { await quantDecisionApi.deletePosition(record.positionId); message.success('持仓已删除'); await loadOverview(); } }); }

  function openSetting() { Object.assign(settingForm, overview.setting || {}); settingVisible.value = true; }
  async function saveSetting() {
    if (Number(settingForm.maxSinglePositionPct) > Number(settingForm.maxTotalPositionPct)) return message.warning('单只仓位上限不能大于总仓位上限');
    settingSaving.value = true;
    try { await quantDecisionApi.saveSetting(settingForm); message.success('账户设置已保存'); settingVisible.value = false; await loadOverview(); }
    finally { settingSaving.value = false; }
  }

  function openSecuritySearch(purpose) {
    securityPurpose.value = purpose;
    securityKeyword.value = '';
    securityResults.value = [];
    if (purpose === 'position' && positionVisible.value) {
      pendingSecurityOpen.value = true;
      reopenPositionAfterSearch.value = true;
      positionVisible.value = false;
      return;
    }
    securityVisible.value = true;
  }
  function handlePositionAfterClose() {
    if (!pendingSecurityOpen.value) return;
    pendingSecurityOpen.value = false;
    securityVisible.value = true;
  }
  function handleSecurityAfterClose() {
    if (!reopenPositionAfterSearch.value) return;
    reopenPositionAfterSearch.value = false;
    positionVisible.value = true;
  }
  async function searchSecurities() {
    if (!securityKeyword.value.trim()) return message.warning('请输入股票、ETF或基金代码/名称');
    const currentRequestVersion = ++securitySearchRequestVersion;
    securityLoading.value = true;
    try {
      const response = await quantApi.querySecurities({ searchWord: securityKeyword.value, pageNum: 1, pageSize: 20 });
      if (currentRequestVersion !== securitySearchRequestVersion) return;
      securityResults.value = response.data?.list || [];
      securitySearchError.value = '';
    } catch (error) {
      if (currentRequestVersion !== securitySearchRequestVersion) return;
      securitySearchError.value = '标的搜索失败，请稍后重试。';
    } finally {
      if (currentRequestVersion === securitySearchRequestVersion) securityLoading.value = false;
    }
  }
  function chooseSecurity(record) {
    analysisRequestVersion += 1;
    analysisError.value = '';
    if (securityPurpose.value === 'position') { positionForm.securityId = record.securityId; Object.assign(positionSecurity, record); }
    else { selectedSecurity.value = record; decision.value = null; backtestResult.value = null; }
    securityVisible.value = false;
  }
  function analyzePosition(record) { selectedSecurity.value = record; activeTab.value = 'analysis'; runAnalysis(false); }
  function analyzeCandidate(record) { selectedSecurity.value = record; activeTab.value = 'analysis'; runAnalysis(false); }
  function openKline(record) {
    if (!record?.securityId) return message.warning('请选择标的');
    klineDrawer.value?.show(record);
  }
  async function openAddWatchlist(record) {
    if (!record?.securityId) return message.warning('请选择标的');
    addWatchlistTarget.value = record;
    if (!watchlistGroups.value.length) await loadWatchlistGroups();
    selectedWatchlistGroupId.value = watchlistGroups.value[0]?.groupId;
    if (!selectedWatchlistGroupId.value) return message.warning('请先在自选股页面创建自选分组');
    addWatchlistVisible.value = true;
  }
  async function addToWatchlist() {
    if (!selectedWatchlistGroupId.value) return message.warning('请选择自选分组');
    if (!addWatchlistTarget.value?.securityId) return message.warning('请选择标的');
    await quantApi.addWatchlistItem({ groupId: selectedWatchlistGroupId.value, securityId: addWatchlistTarget.value.securityId });
    message.success(`${addWatchlistTarget.value.securityName || '标的'}已加入自选`);
    addWatchlistVisible.value = false;
  }
  async function runAnalysis(forceRefresh) {
    if (!selectedSecurity.value) return;
    const securityId = selectedSecurity.value.securityId;
    const currentRequestVersion = ++analysisRequestVersion;
    analysisLoading.value = true;
    try {
      const response = await quantDecisionApi.analyze({ securityId, forceRefresh });
      if (currentRequestVersion !== analysisRequestVersion || selectedSecurity.value?.securityId !== securityId) return;
      decision.value = response.data || null;
      analysisError.value = '';
    } catch (error) {
      if (currentRequestVersion !== analysisRequestVersion || selectedSecurity.value?.securityId !== securityId) return;
      analysisError.value = '个股决策分析失败，当前仍保留上一次结果。';
    } finally {
      if (currentRequestVersion === analysisRequestVersion) analysisLoading.value = false;
    }
  }
  async function reloadDecisionPage() {
    await loadOverview(true);
    if (selectedSecurity.value) await runAnalysis(true);
  }
  async function runBacktest() {
    if (backtestMode.value === 'single' && !selectedSecurity.value) return;
    backtestLoading.value = true;
    try {
      const range = backtestRange.value || [];
      const dates = { startDate: range[0]?.format('YYYY-MM-DD'), endDate: range[1]?.format('YYYY-MM-DD') };
      if (backtestMode.value === 'portfolio') {
        if (portfolioBacktestForm.poolType === 'WATCHLIST' && !portfolioBacktestForm.watchlistGroupId) return message.warning('请选择自选分组');
        portfolioBacktestResult.value = (await quantDecisionApi.portfolioBacktest({ ...backtestForm, ...batchBacktestForm, ...portfolioBacktestForm, ...dates })).data;
        message.success(`组合回测完成，共使用 ${portfolioBacktestResult.value.securityCount} 只标的`);
        await nextTick(); renderPortfolioChart();
      } else if (backtestMode.value === 'rolling') {
        if (portfolioBacktestForm.poolType === 'WATCHLIST' && !portfolioBacktestForm.watchlistGroupId) return message.warning('请选择自选分组');
        if (!dates.startDate || !dates.endDate) return message.warning('请完整设置滚动验证总体区间');
        if (Number(rollingBacktestForm.stepMonths) < Number(rollingBacktestForm.validationMonths)) return message.warning('滚动步长不能小于验证月数');
        rollingBacktestResult.value = (await quantDecisionApi.rollingBacktest({ ...backtestForm, ...batchBacktestForm, ...portfolioBacktestForm, ...rollingBacktestForm, ...dates })).data;
        selectedAdjustmentSuggestion.value = null;
        message.success(`滚动验证完成，共生成 ${rollingBacktestResult.value.windowCount} 个窗口`);
      } else if (backtestMode.value === 'batch') {
        batchBacktestResult.value = (await quantDecisionApi.batchBacktest({ ...backtestForm, ...batchBacktestForm, ...dates })).data;
        selectedAdjustmentSuggestion.value = null;
        message.success(`批量回测完成，成功 ${batchBacktestResult.value.successCount} 只`);
      } else if (backtestMode.value === 'segmented') {
        if (tuningRange.value.length !== 2 || validationRange.value.length !== 2) return message.warning('请完整设置调参区和样本外区间');
        segmentedBacktestResult.value = (await quantDecisionApi.segmentedBacktest({
          ...backtestForm, ...batchBacktestForm,
          tuningStartDate: tuningRange.value[0].format('YYYY-MM-DD'), tuningEndDate: tuningRange.value[1].format('YYYY-MM-DD'),
          validationStartDate: validationRange.value[0].format('YYYY-MM-DD'), validationEndDate: validationRange.value[1].format('YYYY-MM-DD'),
        })).data;
        message.success('分段验证完成');
      } else {
        backtestResult.value = (await quantDecisionApi.backtest({ ...backtestForm, securityId: selectedSecurity.value.securityId, ...dates })).data;
        await nextTick(); renderEquityChart();
      }
    } finally { backtestLoading.value = false; }
  }

  async function loadStrategyVersions() { strategyVersions.value = (await quantDecisionApi.listStrategyVersions()).data || []; }
  async function loadWatchlistGroups() { watchlistGroups.value = (await quantApi.listWatchlistGroups()).data || []; }
  async function loadIndustryOptions() {
    industryLoading.value = true;
    try {
      const rows = (await quantDecisionApi.listBacktestIndustries()).data || [];
      industryOptions.value = rows.map((item) => ({ label: item.sectorName, value: item.sectorCode }));
    } finally { industryLoading.value = false; }
  }
  function changeBacktestSecurityType(value) {
    if (value === 'ETF') batchBacktestForm.industrySectorCodes = [];
  }

  async function openPortfolioHistory() {
    portfolioHistoryVisible.value = true; portfolioHistoryLoading.value = true;
    try { portfolioHistory.value = (await quantDecisionApi.portfolioBacktestHistory()).data || []; }
    finally { portfolioHistoryLoading.value = false; }
  }

  async function loadPortfolioHistory(record) {
    backtestLoading.value = true;
    try {
      portfolioBacktestResult.value = (await quantDecisionApi.portfolioBacktestDetail(record.runId)).data;
      portfolioHistoryVisible.value = false;
      await nextTick(); renderPortfolioChart();
    } finally { backtestLoading.value = false; }
  }

  async function openRollingHistory() {
    rollingHistoryVisible.value = true; rollingHistoryLoading.value = true;
    try { rollingHistory.value = (await quantDecisionApi.rollingBacktestHistory()).data || []; }
    finally { rollingHistoryLoading.value = false; }
  }

  async function loadRollingHistory(record) {
    backtestLoading.value = true;
    try {
      rollingBacktestResult.value = (await quantDecisionApi.rollingBacktestDetail(record.runId)).data;
      selectedAdjustmentSuggestion.value = null;
      rollingHistoryVisible.value = false;
    } finally { backtestLoading.value = false; }
  }

  function isPreferredAdjustment(suggestion) { return preferredAdjustmentSuggestion.value === suggestion; }
  function adjustmentTagText(suggestion) {
    if (suggestion.applicable) {
      if (backtestMode.value === 'rolling') return isPreferredAdjustment(suggestion) ? '首选 · 同窗口改善' : '同窗口改善';
      return isPreferredAdjustment(suggestion) ? '首选 · 后段验证通过' : '后段验证通过';
    }
    if (isPreferredAdjustment(suggestion) && suggestion.proposedConfig) return '最接近改善 · 仅观察';
    return '暂不建议采用';
  }
  function adjustmentTagColor(suggestion) {
    if (suggestion.applicable) return 'green';
    return isPreferredAdjustment(suggestion) && suggestion.proposedConfig ? 'gold' : 'orange';
  }
  function selectPreferredAdjustment() {
    if (!preferredAdjustmentSuggestion.value) return;
    selectedAdjustmentSuggestion.value = preferredAdjustmentSuggestion.value;
    if (!preferredAdjustmentSuggestion.value.applicable) {
      message.warning('已选择最接近通过的候选，只能创建观察版本继续回测，当前策略仍保持不变');
    }
  }
  function selectAdjustmentSuggestion(suggestion) {
    if (!suggestion.proposedConfig) return message.info(suggestion.validationSummary || '当前没有可供继续验证的候选参数');
    selectedAdjustmentSuggestion.value = selectedAdjustmentSuggestion.value === suggestion ? null : suggestion;
    if (selectedAdjustmentSuggestion.value && !suggestion.applicable) {
      message.warning('该候选未同时改善收益与风险条件，只能创建观察版本继续回测，不能视为建议采纳');
    }
  }

  function openSuggestionVersionModal() {
    if (!selectedAdjustmentSuggestion.value?.proposedConfig) return;
    const prefix = selectedAdjustmentSuggestion.value.applicable ? '回测建议' : '观察候选';
    suggestionVersionName.value = `${prefix}-${selectedAdjustmentSuggestion.value.issue}-${dayjs().format('YYYYMMDD-HHmm')}`.slice(0, 50);
    suggestionVersionVisible.value = true;
  }

  async function createSuggestionVersion() {
    const suggestion = selectedAdjustmentSuggestion.value;
    if (!suggestion?.proposedConfig) return;
    if (!suggestionVersionName.value.trim()) return message.warning('请填写新版本名称');
    const config = {};
    strategyConfigKeys.forEach((key) => { config[key] = suggestion.proposedConfig[key]; });
    const sourceName = strategyVersions.value.find((item) => item.versionId === batchBacktestForm.strategyVersionId)?.versionName || '当前配置';
    const versionType = backtestMode.value === 'rolling'
      ? (suggestion.applicable ? '同窗口复算改善的滚动验证建议' : '滚动验证未通过的观察候选')
      : (suggestion.applicable ? '已通过后段验证的批量回测建议' : '未通过后段验证的观察候选');
    const remark = `基于${sourceName}的${versionType}：${suggestion.reason}；预期：${suggestion.expectedEffect}`.slice(0, 255);
    suggestionVersionSaving.value = true;
    try {
      const created = (await quantDecisionApi.saveStrategyVersion({ ...config, versionName: suggestionVersionName.value.trim(), remark })).data;
      suggestionVersionVisible.value = false;
      await loadStrategyVersions();
      batchBacktestForm.strategyVersionId = created.versionId;
      if (suggestion.applicable) {
        Modal.success({
          title: '调整版本已创建',
          content: '新版本已自动选为下一次回测版本，但尚未启用。请重新执行批量、组合和滚动验证；同窗口改善不能替代独立验证。',
          okText: '前往因子配置',
          onOk: () => router.push('/quant/factor-config'),
        });
      } else {
        Modal.success({
          title: '观察版本已创建',
          content: '该版本已自动选为下一次回测版本，但仍属于未通过候选。请继续执行批量回测和滚动验证，验证通过前不要启用。',
          okText: '留在回测页继续验证',
        });
      }
    } finally { suggestionVersionSaving.value = false; }
  }

  function openBacktestCostSetting() {
    Object.assign(backtestCostForm, {
      maxTotalPositionPct: Number(backtestForm.maxTotalPositionPct),
      maxSinglePositionPct: Number(backtestForm.maxSinglePositionPct),
      riskBudgetPct: Number(backtestForm.riskBudgetPct),
      commissionPct: Number(backtestForm.commissionRate) * 100,
      minimumCommission: Number(backtestForm.minimumCommission),
      stampDutyPct: Number(backtestForm.stampDutyRate) * 100,
      transferFeePct: Number(backtestForm.transferFeeRate) * 100,
      slippagePct: Number(backtestForm.slippageRate) * 100,
      maxParticipationPct: Number(backtestForm.maxParticipationPct || 5),
    });
    backtestCostVisible.value = true;
  }

  function restoreBacktestCostDefaults() {
    Object.assign(backtestCostForm, { maxTotalPositionPct: 70, maxSinglePositionPct: 10, riskBudgetPct: 1, commissionPct: 0.025, minimumCommission: 5, stampDutyPct: 0.05, transferFeePct: 0.001, slippagePct: 0.1, maxParticipationPct: 5 });
    message.info('已恢复默认成交与风险参数，点击确定后用于回测');
  }

  function saveBacktestCostSetting() {
    if (Number(backtestCostForm.maxSinglePositionPct) > Number(backtestCostForm.maxTotalPositionPct)) return message.warning('单只仓位上限不能大于总仓位上限');
    Object.assign(backtestForm, {
      maxTotalPositionPct: Number(backtestCostForm.maxTotalPositionPct),
      maxSinglePositionPct: Number(backtestCostForm.maxSinglePositionPct),
      riskBudgetPct: Number(backtestCostForm.riskBudgetPct),
      commissionRate: Number(backtestCostForm.commissionPct || 0) / 100,
      minimumCommission: Number(backtestCostForm.minimumCommission || 0),
      stampDutyRate: Number(backtestCostForm.stampDutyPct || 0) / 100,
      transferFeeRate: Number(backtestCostForm.transferFeePct || 0) / 100,
      slippageRate: Number(backtestCostForm.slippagePct || 0) / 100,
      maxParticipationPct: Number(backtestCostForm.maxParticipationPct || 5),
    });
    backtestCostVisible.value = false;
    message.success('成交与风险设置已更新');
  }

  function renderEquityChart() {
    if (!equityChartRef.value || !backtestResult.value) return;
    equityChart ||= echarts.init(equityChartRef.value);
    const points = backtestResult.value.equityCurve || [];
    equityChart.setOption({ animation: false, tooltip: { trigger: 'axis' }, legend: { data: ['策略资金', '同期基准'] }, grid: { left: 68, right: 24, top: 48, bottom: 40 }, xAxis: { type: 'category', boundaryGap: false, data: points.map((item) => item.tradeDate) }, yAxis: { type: 'value', scale: true }, series: [{ name: '策略资金', type: 'line', showSymbol: false, data: points.map((item) => item.strategyEquity), lineStyle: { color: '#1677ff', width: 2 } }, { name: '同期基准', type: 'line', showSymbol: false, data: points.map((item) => item.benchmarkEquity), lineStyle: { color: '#7a8089', width: 1 } }] });
    equityChart.resize();
  }

  function renderPortfolioChart() {
    if (!portfolioChartRef.value || !portfolioBacktestResult.value) return;
    portfolioChart ||= echarts.init(portfolioChartRef.value);
    const points = portfolioBacktestResult.value.equityCurve || [];
    const benchmarkAvailable = portfolioBacktestResult.value.benchmarkStatus === 'AVAILABLE';
    const series = [
      { name: '组合总资产', type: 'line', showSymbol: false, data: points.map((item) => item.totalEquity), lineStyle: { color: '#1677ff', width: 2 } },
      { name: '可用现金', type: 'line', showSymbol: false, data: points.map((item) => item.cash), lineStyle: { color: '#168f63', width: 1 } },
    ];
    if (benchmarkAvailable) {
      series.splice(1, 0, { name: portfolioBacktestResult.value.benchmarkName || '市场基准', type: 'line', showSymbol: false, data: points.map((item) => item.benchmarkEquity), lineStyle: { color: '#7a8089', width: 1 } });
    }
    portfolioChart.setOption({
      animation: false,
      tooltip: { trigger: 'axis' },
      legend: { data: series.map((item) => item.name) },
      grid: { left: 68, right: 24, top: 48, bottom: 40 },
      xAxis: { type: 'category', boundaryGap: false, data: points.map((item) => item.tradeDate) },
      yAxis: { type: 'value', scale: true },
      series,
    }, true);
    portfolioChart.resize();
  }

  function handleTabChange(key) {
    if (key === 'paper') loadPaperOverview();
  }

  function handleBacktestModeChange() {
    selectedAdjustmentSuggestion.value = null;
  }

  async function handlePaperDetailTabChange(key) {
    if (key !== 'paper-nav') return;
    await nextTick();
    renderPaperChart();
  }

  async function loadPaperOverview() {
    paperLoading.value = true;
    try {
      const data = (await quantDecisionApi.paperOverview()).data || {};
      Object.assign(paperOverview, { account: null, positions: [], plans: [], orders: [], fills: [], ledger: [], nav: [], deviation: {}, ...data });
      await nextTick();
      renderPaperChart();
    } finally { paperLoading.value = false; }
  }

  function openPaperAccount() {
    const account = paperOverview.account;
    Object.assign(paperAccountForm, account ? {
      accountName: account.accountName,
      strategyVersionId: account.strategyVersionId,
      securityType: account.securityType,
      candidateLimit: account.candidateLimit,
      initialCash: Number(account.initialCash),
      maxTotalPositionPct: Number(account.maxTotalPositionPct),
      maxSinglePositionPct: Number(account.maxSinglePositionPct),
      riskBudgetPct: Number(account.riskBudgetPct),
      maxPositions: account.maxPositions,
      commissionPct: Number(account.commissionRate) * 100,
      minimumCommission: Number(account.minimumCommission),
      stampDutyPct: Number(account.stampDutyRate) * 100,
      transferFeePct: Number(account.transferFeeRate) * 100,
      slippagePct: Number(account.slippageRate) * 100,
    } : { accountName: '衡策模拟账户', strategyVersionId: undefined, securityType: 'ALL', candidateLimit: 20, initialCash: 100000, maxTotalPositionPct: 70, maxSinglePositionPct: 10, riskBudgetPct: 1, maxPositions: 10, commissionPct: 0.025, minimumCommission: 5, stampDutyPct: 0.05, transferFeePct: 0.001, slippagePct: 0.1 });
    paperAccountVisible.value = true;
  }

  async function savePaperAccount() {
    if (!paperAccountForm.accountName?.trim()) return message.warning('请填写模拟账户名称');
    if (Number(paperAccountForm.maxSinglePositionPct) > Number(paperAccountForm.maxTotalPositionPct)) return message.warning('单只仓位上限不能大于总仓位上限');
    paperAccountSaving.value = true;
    try {
      await quantDecisionApi.savePaperAccount({
        ...paperAccountForm,
        accountName: paperAccountForm.accountName.trim(),
        commissionRate: Number(paperAccountForm.commissionPct || 0) / 100,
        stampDutyRate: Number(paperAccountForm.stampDutyPct || 0) / 100,
        transferFeeRate: Number(paperAccountForm.transferFeePct || 0) / 100,
        slippageRate: Number(paperAccountForm.slippagePct || 0) / 100,
      });
      paperAccountVisible.value = false;
      message.success('模拟账户已保存，策略和参数已生成开户快照');
      await loadPaperOverview();
    } finally { paperAccountSaving.value = false; }
  }

  async function generatePaperPlans() {
    paperPlanLoading.value = true;
    try {
      const result = (await quantDecisionApi.generatePaperPlans({ accountId: paperOverview.account.accountId })).data;
      message.success(`已生成 ${result?.createdPlanCount || 0} 条次日计划，计划尚未成交`);
      await loadPaperOverview();
    } finally { paperPlanLoading.value = false; }
  }

  async function matchPaperPlans() {
    paperMatchLoading.value = true;
    try {
      const result = (await quantDecisionApi.matchPaperPlans({ accountId: paperOverview.account.accountId, tradeDate: paperMatchDate.value?.format('YYYY-MM-DD') })).data;
      message.success(`撮合完成：成交 ${result?.filledOrderCount || 0} 笔，部分成交 ${result?.partialOrderCount || 0} 笔，失败 ${result?.failedOrderCount || 0} 笔`);
      await loadPaperOverview();
    } finally { paperMatchLoading.value = false; }
  }

  function cancelPaperPlan(record) {
    Modal.confirm({ title: '取消模拟计划', content: `确认取消 ${record.securityName} 的待执行${record.side === 'BUY' ? '买入' : '卖出'}计划吗？取消后不会生成订单。`, onOk: async () => { await quantDecisionApi.cancelPaperPlan(record.planId); message.success('计划已取消'); await loadPaperOverview(); } });
  }

  function openPaperCash() {
    Object.assign(paperCashForm, { tradeDate: dayjs(), businessType: 'DIVIDEND', amount: undefined, note: '' });
    paperCashVisible.value = true;
  }

  async function savePaperCash() {
    if (!paperCashForm.tradeDate || !Number(paperCashForm.amount) || !paperCashForm.note?.trim()) return message.warning('请完整填写业务日期、金额和说明');
    paperCashSaving.value = true;
    try {
      await quantDecisionApi.addPaperCashAdjustment({ ...paperCashForm, accountId: paperOverview.account.accountId, tradeDate: paperCashForm.tradeDate.format('YYYY-MM-DD'), note: paperCashForm.note.trim() });
      paperCashVisible.value = false;
      message.success('资金流水已记录');
      await loadPaperOverview();
    } finally { paperCashSaving.value = false; }
  }

  function reversePaperLedger(record) {
    Modal.confirm({ title: '冲正资金流水', content: `系统会新增一笔 ${signedMoney(-Number(record.cashChange))} 的冲正流水，原流水仍会保留。确认继续吗？`, okType: 'danger', onOk: async () => { await quantDecisionApi.reversePaperLedger(record.ledgerId); message.success('冲正流水已新增'); await loadPaperOverview(); } });
  }

  function orderStatusMeta(status) {
    return ({
      FILLED: { label: '已成交', color: 'green' },
      PARTIAL_FILLED: { label: '部分成交', color: 'blue' },
      FAILED: { label: '未成交', color: 'orange' },
      CANCELLED: { label: '已撤单', color: 'default' },
    })[status] || { label: status || '--', color: 'default' };
  }
  function adjustTypeLabel(value) { return (adjustTypeOptions.find((item) => item.value === value)?.label || '前复权').replace('（默认）', ''); }
  function hasOrderExplainStats(result) { return Boolean((result?.failedOrderStats || []).length || (result?.partialOrderStats || []).length); }
  function paperStatusColor(status) { return ({ PENDING: 'processing', EXECUTED: 'success', FILLED: 'success', PARTIAL: 'warning', FAILED: 'error', CANCELLED: 'default' })[status] || 'default'; }
  function paperStatusName(status) { return ({ PENDING: '待执行', EXECUTED: '已执行', FILLED: '已成交', PARTIAL: '部分成交', FAILED: '失败', CANCELLED: '已取消', INITIAL: '初始资金', BUY: '买入', SELL: '卖出', FEE: '交易费用', DIVIDEND: '现金分红', ADJUSTMENT: '补充流水', REVERSAL: '冲正' })[status] || status || '--'; }
  function paperReasonText(value) { try { const reasons = JSON.parse(value || '[]'); return Array.isArray(reasons) ? reasons.join('；') : value; } catch { return value || '--'; } }
  function riskGateDescription(item) {
    const reasons = item?.riskGateReasons || [];
    if (reasons.length) return reasons.join('；');
    return item?.buyBlockReason || '当前账户现金、仓位、数据质量或策略状态不满足新增买入条件；减仓、止损、退出仍可参考执行。';
  }

  function renderPaperChart() {
    if (!paperChartRef.value) return;
    paperChart ||= echarts.init(paperChartRef.value);
    const points = paperOverview.nav || [];
    paperChart.setOption({
      animation: false,
      tooltip: { trigger: 'axis' },
      legend: { data: ['账户权益', '可用现金', '持仓市值'] },
      grid: { left: 68, right: 24, top: 48, bottom: 40 },
      xAxis: { type: 'category', boundaryGap: false, data: points.map((item) => item.tradeDate) },
      yAxis: { type: 'value', scale: true },
      series: [
        { name: '账户权益', type: 'line', showSymbol: false, data: points.map((item) => item.totalEquity), lineStyle: { color: '#1677ff', width: 2 } },
        { name: '可用现金', type: 'line', showSymbol: false, data: points.map((item) => item.availableCash), lineStyle: { color: '#168f63', width: 1 } },
        { name: '持仓市值', type: 'line', showSymbol: false, data: points.map((item) => item.marketValue), lineStyle: { color: '#d46b08', width: 1 } },
      ],
    }, true);
    paperChart.resize();
  }

  function formatMoney(value) { return value == null ? '--' : `¥${Number(value).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`; }
  function signedMoney(value) { if (value == null) return '--'; const n = Number(value); return `${n > 0 ? '+' : ''}${formatMoney(n)}`; }
  function formatPrice(value) { return value == null ? '--' : Number(value).toFixed(Number(value) < 10 ? 3 : 2); }
  function formatQuantity(value) { return value == null ? '--' : Number(value).toLocaleString('zh-CN', { maximumFractionDigits: 4 }); }
  function formatPct(value) { return value == null ? '--' : `${Number(value).toFixed(2)}%`; }
  function formatNullablePct(value) { return value == null ? '观察' : `${Number(value).toFixed(1)}%`; }
  function ratePct(value) { return `${(Number(value || 0) * 100).toFixed(4).replace(/0+$/, '').replace(/\.$/, '')}%`; }
  function metricNumber(value) { return value == null ? '--' : Number(value).toFixed(2); }
  function signedPct(value) { if (value == null) return '--'; return `${Number(value) > 0 ? '+' : ''}${Number(value).toFixed(2)}%`; }
  function profitClass(value) { return Number(value) > 0 ? 'price-up' : Number(value) < 0 ? 'price-down' : ''; }
  function securityTypeName(type) { return ({ STOCK: '股票', ETF: 'ETF', FUND: '基金', INDEX: '指数' })[type] || type || '其他'; }
  function actionColor(action) { return quantActionColor(action); }
  function tradeSideName(side) { return quantTradeSideLabel(side); }
  function tradeSideColor(side) { return quantTradeSideColor(side); }
  const factorTooltips = {
    TREND: '趋势：比较现价、MA20 和 MA60 的位置关系，判断中短期价格方向是否一致。',
    MOMENTUM: '动量：结合 RSI14 与近 20 日涨跌幅，衡量近期上涨或下跌的速度和力度。',
    VOLUME: '量价：比较近 5 日和近 20 日平均成交量，判断价格变化是否得到成交量配合。',
    RISK: '波动风险：结合 ATR14 与近 20 日回撤。分数越高表示波动和回撤相对更可控。',
    STABILITY: '走势稳定性：观察近 20 日上涨天数与价格连续性，避免评分过度依赖少数单日大涨。',
    FUNDAMENTAL: '基本面：使用评分日前已披露财报中的 ROE、成长、现金质量、负债率和利润率；金融行业采用简化模型。无可用财报或 ETF 不按零分处罚，权重会回配给技术因子。',
  };
  function factorTooltip(factor) { return factorTooltips[factor.factorCode] || factor.description || '该项用于综合评分。'; }
  function factorAttributionTooltip(factorCode) {
    const factorText = factorTooltips[factorCode] || '该因子参与买入评分。';
    return `${factorText} 归因口径：按买入成交时该因子得分占全部正向因子得分的比例，分摊对应交易的卖出盈亏。`;
  }
  function factorAttributionColor(value) { return Number(value) > 0 ? 'red' : Number(value) < 0 ? 'green' : 'default'; }
  function factorPercent(factor) {
    const maxScore = Number(factor.maxScore);
    return maxScore > 0 ? Math.round(Number(factor.score) / maxScore * 100) : 0;
  }
  function factorColor(factor) { const pct = factorPercent(factor); return pct >= 75 ? '#168f63' : pct >= 50 ? '#1677ff' : '#d46b08'; }
  function percentileClass(value) { const n = Number(value); return n >= 70 ? 'price-up' : n <= 30 ? 'price-down' : ''; }

  function resizeChart() { equityChart?.resize(); portfolioChart?.resize(); paperChart?.resize(); }
  onMounted(() => { loadOverview(); loadStrategyVersions(); loadWatchlistGroups(); loadIndustryOptions(); window.addEventListener('resize', resizeChart); });
  onActivated(() => {
    if (overviewLoading.value) return;
    if (lastOverviewLoadAt && Date.now() - lastOverviewLoadAt < 60 * 1000) return;
    loadOverview();
    if (activeTab.value === 'analysis' && selectedSecurity.value) runAnalysis(false);
  });
  onBeforeUnmount(() => { window.removeEventListener('resize', resizeChart); equityChart?.dispose(); portfolioChart?.dispose(); paperChart?.dispose(); });
</script>

<style scoped lang="less">
  .decision-page { min-height: 100%; padding: 18px 20px 28px; background: linear-gradient(180deg, #fff7f7 0%, #f5f7fb 260px, #f6f8fb 100%); color: #1f2329; }
  .page-toolbar { display: flex; align-items: center; justify-content: space-between; gap: 20px; border: 1px solid rgba(207, 19, 34, 0.16); border-radius: 16px; margin-bottom: 14px; padding: 22px 24px; background: linear-gradient(135deg, rgba(207, 19, 34, 0.98), rgba(135, 24, 28, 0.95)); box-shadow: 0 16px 36px rgba(145, 32, 38, 0.18); color: #fff; }
  .page-toolbar h1 { margin: 0; color: #fff; font-size: 24px; font-weight: 650; line-height: 1.4; letter-spacing: 0; }
  .page-toolbar p { margin: 3px 0 0; color: rgba(255, 255, 255, 0.78); }
  .toolbar-actions { display: flex; gap: 8px; }
  .account-summary, .backtest-summary { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); overflow: hidden; border: 1px solid #e4eaf1; background: linear-gradient(180deg, #fff, #fbfcfe); border-radius: 14px; margin-bottom: 12px; box-shadow: 0 10px 24px rgba(21, 35, 52, 0.06); }
  .summary-item, .backtest-summary > div { min-height: 92px; padding: 16px 20px; border-right: 1px solid #edf0f3; display: flex; flex-direction: column; justify-content: center; }
  .summary-item:last-child { border-right: 0; }
  .summary-item span, .backtest-summary span { color: #7a8089; font-size: 13px; }
  .summary-item strong, .backtest-summary strong { margin-top: 5px; font-size: 22px; line-height: 1.25; letter-spacing: 0; }
  .summary-item small { color: #9aa0a8; }
  .research-alert, .buy-gate-alert, .page-error { margin-bottom: 12px; }
  .decision-tabs { padding: 0 16px 18px; border: 1px solid #e4eaf1; background: rgba(255,255,255,.94); border-radius: 14px; box-shadow: 0 10px 24px rgba(21, 35, 52, 0.06); }
  .decision-tabs :deep(.ant-tabs-nav) { margin-bottom: 16px; }
  .decision-tabs :deep(.ant-tabs-tab) { padding: 14px 4px; }
  .security-cell, .selected-target > div { display: flex; flex-direction: column; }
  .security-cell span, .selected-target span { color: #7a8089; font-size: 12px; }
  .delay-icon { margin-left: 5px; color: #d46b08; }
  .price-up { color: #cf1322; }
  .price-down { color: #07885a; }
  .analysis-toolbar, .backtest-toolbar { display: flex; align-items: center; gap: 10px; margin-bottom: 16px; flex-wrap: wrap; }
  .analysis-toolbar { padding: 12px; border: 1px solid #e7edf5; border-radius: 12px; background: linear-gradient(180deg, #fbfdff, #fff); }
  .paper-toolbar { display: flex; align-items: center; gap: 10px; margin-bottom: 14px; flex-wrap: wrap; }
  .paper-detail-tabs { margin-top: 6px; }
  .paper-detail-tabs :deep(.ant-table-wrapper) { width: 100%; }
  .paper-account-form :deep(.ant-form-item) { margin-bottom: 14px; }
  .paper-summary { margin-top: 4px; }
  .paper-deviation-summary { grid-template-columns: repeat(6, minmax(0, 1fr)); }
  .backtest-mode { margin-bottom: 12px; }
  .range-label { color: #707780; font-size: 12px; }
  .rolling-parameters { display: flex; align-items: center; gap: 10px; margin: -4px 0 12px; flex-wrap: wrap; }
  .target-picker { width: min(460px, 100%); min-height: 42px; padding: 8px 13px; border: 1px solid #dce4ec; border-radius: 10px; display: flex; align-items: center; gap: 10px; cursor: pointer; background: #fbfcfe; transition: border-color 0.2s, box-shadow 0.2s, transform .2s; }
  .target-picker:hover { border-color: rgba(207, 19, 34, 0.25); box-shadow: 0 0 0 3px rgba(207, 19, 34, 0.07); transform: translateY(-1px); }
  .target-picker > div { display: flex; gap: 8px; align-items: baseline; }
  .target-picker span { color: #7a8089; }
  .decision-result { border-top: 1px solid #edf0f3; padding-top: 18px; }
  .decision-head { position: relative; display: flex; align-items: stretch; justify-content: space-between; gap: 16px; overflow: hidden; margin-bottom: 16px; padding: 18px 20px; border: 1px solid #e7edf5; border-radius: 16px; background: radial-gradient(circle at 88% 10%, rgba(207,19,34,.08), transparent 30%), linear-gradient(135deg, #ffffff 0%, #fff9f8 46%, #f8fbff 100%); box-shadow: 0 12px 26px rgba(21, 35, 52, 0.07); }
  .decision-head::before { position: absolute; left: 0; top: 18px; bottom: 18px; width: 4px; border-radius: 0 4px 4px 0; background: linear-gradient(180deg, #cf1322, #f0b849); content: ''; }
  .decision-title-block { display: flex; flex-direction: column; justify-content: center; min-width: 0; padding-left: 4px; }
  .decision-name { font-size: 22px; font-weight: 700; color: #202631; }
  .decision-name small { margin-left: 8px; color: #7a8089; font-size: 13px; font-weight: 400; }
  .decision-meta { color: #7a8089; margin-top: 6px; }
  .decision-action { min-width: 245px; padding: 12px 14px; border: 1px solid #e9edf4; border-radius: 14px; background: rgba(255,255,255,.78); display: grid; grid-template-columns: auto 1fr; align-items: center; gap: 6px 12px; }
  .decision-action :deep(.ant-tag) { margin: 0; justify-self: start; font-size: 15px; padding: 5px 13px; border-radius: 999px; }
  .decision-action strong { grid-row: span 2; justify-self: end; font-size: 34px; line-height: 1; color: #202631; font-family: DINAlternate, DIN, Arial, sans-serif; }
  .decision-action strong small { color: #98a2b3; font-size: 12px; }
  .decision-action > span { color: #7a8089; font-size: 12px; }
  .level-grid { display: grid; grid-template-columns: repeat(6, minmax(0, 1fr)); gap: 10px; overflow: visible; border: 0; margin-bottom: 16px; background: transparent; }
  .level-grid > div { min-height: 82px; padding: 13px 14px; border: 1px solid #e7edf5; border-radius: 12px; background: linear-gradient(180deg, #fff, #fbfcfe); box-shadow: 0 8px 18px rgba(21, 35, 52, 0.04); display: flex; flex-direction: column; justify-content: center; }
  .level-grid > div:last-child { border-right: 1px solid #e7edf5; }
  .level-grid span { color: #7a8089; font-size: 12px; }
  .level-grid strong { margin-top: 6px; font-size: 16px; color: #202631; }
  .level-grid .risk-value { border-color: rgba(7,136,90,.22); background: linear-gradient(180deg, #f8fffc, #fff); }
  .level-grid .risk-value strong { color: #07885a; }
  .position-plan, .factor-section, .factor-snapshot-card, .explanation-grid > section { border: 1px solid #e6edf5; border-radius: 14px; background: linear-gradient(180deg, #fff, #fbfcfe); box-shadow: 0 10px 24px rgba(21, 35, 52, 0.055); }
  .position-plan { margin-bottom: 16px; padding: 16px; }
  .factor-snapshot-card { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; margin-bottom: 16px; padding: 14px 16px; background: linear-gradient(180deg, #f8fbff, #fff); }
  .factor-snapshot-card h3 { margin: 0 0 4px; font-size: 15px; }
  .factor-snapshot-card p { margin: 0; color: #667085; line-height: 1.6; }
  .snapshot-tags { display: flex; justify-content: flex-end; gap: 6px; flex-wrap: wrap; }
  .position-plan-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; margin-bottom: 14px; }
  .position-plan-head h3 { margin: 0; font-size: 16px; color: #202631; }
  .position-plan-head p { margin: 5px 0 0; color: #707780; }
  .position-plan-grid { display: grid; grid-template-columns: repeat(6, minmax(0, 1fr)); overflow: hidden; border: 1px solid #e4e8ed; border-radius: 10px; margin-bottom: 12px; background: #fff; }
  .position-plan-grid > div { min-height: 70px; padding: 12px; border-right: 1px solid #edf0f3; display: flex; flex-direction: column; justify-content: center; }
  .position-plan-grid > div:last-child { border-right: 0; }
  .position-plan-grid span { color: #7a8089; font-size: 12px; }
  .position-plan-grid strong { margin-top: 5px; font-size: 16px; }
  .factor-section { margin-bottom: 16px; padding: 16px; }
  .factor-section h3, .explanation-grid h3, .trade-title { font-size: 16px; margin: 0 0 12px; color: #202631; }
  .factor-help { margin: 0 0 14px; }
  .setting-help { margin-top: 8px; color: #707780; font-size: 12px; line-height: 1.6; }
  .factor-list { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px 28px; }
  .factor-row { display: grid; grid-template-columns: minmax(160px, 1fr) minmax(100px, 1fr) 48px; align-items: center; gap: 12px; padding: 10px 12px; border: 1px solid #edf1f6; border-radius: 10px; background: #fff; }
  .factor-row > div { display: flex; flex-direction: column; }
  .factor-term { display: inline-flex; align-items: center; align-self: flex-start; gap: 6px; cursor: help; }
  .factor-term :deep(.anticon) { color: #9aa1aa; font-size: 12px; }
  .factor-row span { color: #7a8089; font-size: 12px; }
  .factor-row b { text-align: right; font-family: DINAlternate, DIN, Arial, sans-serif; }
  .factor-percentile-list { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; margin-top: 14px; }
  .factor-percentile-pill { min-height: 116px; padding: 10px 12px; border: 1px solid #e8eef6; border-radius: 10px; background: #fbfdff; display: flex; flex-direction: column; justify-content: center; gap: 6px; cursor: help; }
  .factor-percentile-pill .percentile-factor-name { color: #344054; font-size: 13px; font-weight: 600; }
  .percentile-scope-row { display: grid; grid-template-columns: minmax(62px, 1fr) 52px 48px; align-items: center; gap: 6px; }
  .percentile-scope-row small { color: #98a2b3; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .percentile-scope-row strong { font-size: 15px; text-align: right; }
  .percentile-scope-row em { color: #98a2b3; font-size: 11px; font-style: normal; text-align: right; }
  .explanation-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 16px; border-top: 0; margin-top: 0; padding-top: 0; }
  .explanation-grid > section { min-height: 150px; padding: 16px 18px; }
  .explanation-grid h3 { display: flex; align-items: center; gap: 7px; }
  .explanation-grid ul { padding-left: 20px; margin: 0; line-height: 1.9; color: #565c65; }
  .risk-card { border-color: rgba(207, 19, 34, .18) !important; background: linear-gradient(180deg, #fffafa, #fff) !important; }
  .backtest-summary { grid-template-columns: repeat(6, minmax(0, 1fr)); margin-top: 16px; }
  .portfolio-summary { grid-template-columns: repeat(5, minmax(0, 1fr)); }
  .backtest-summary > div { min-height: 78px; padding: 12px 16px; }
  .backtest-summary > div:last-child { border-right: 0; }
  .backtest-summary strong { font-size: 18px; }
  .qualification-alert { margin: 12px 0; }
  .factor-attribution-section { margin: 0 0 18px; padding: 14px 16px 16px; border: 1px solid #e5edf8; border-radius: 8px; background: linear-gradient(180deg, #fbfdff, #fff); }
  .factor-attribution-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; margin-bottom: 12px; }
  .factor-attribution-head h3 { margin: 0 0 4px; font-size: 15px; }
  .factor-attribution-head p { margin: 0; color: #7a8089; line-height: 1.6; }
  .adjustment-section { margin: 12px 0 18px; padding: 14px 0; border-top: 1px solid #edf0f3; border-bottom: 1px solid #edf0f3; }
  .adjustment-head { display: flex; align-items: center; justify-content: space-between; gap: 16px; margin-bottom: 12px; }
  .adjustment-head h3 { margin: 0; font-size: 15px; }
  .adjustment-head > div > span { display: block; margin-top: 3px; color: #9a6700; font-size: 12px; }
  .adjustment-create-button { min-width: 176px; height: 36px; flex-shrink: 0; display: inline-flex; align-items: center; justify-content: center; gap: 6px; }
  .adjustment-decision { margin-bottom: 12px; }
  .adjustment-decision-body { display: flex; align-items: center; justify-content: space-between; gap: 14px; }
  .adjustment-decision-body > span { line-height: 1.6; }
  .adjustment-decision-body > button { flex: none; }
  .adjustment-list { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; }
  .adjustment-list article { padding: 13px 14px; border: 1px solid #e4e8ed; border-radius: 8px; background: #fff; cursor: pointer; transition: border-color 0.2s ease, background-color 0.2s ease, box-shadow 0.2s ease, transform 0.2s ease; }
  .adjustment-list article:hover { border-color: #91caff; box-shadow: 0 8px 18px rgba(21, 35, 52, 0.06); transform: translateY(-1px); }
  .adjustment-list article.selected { border-color: #1677ff; background: #f5f9ff; box-shadow: 0 0 0 1px #1677ff inset; }
  .adjustment-list article.observation { background: #fffdfa; }
  .adjustment-list article.preferred:not(.selected) { border-color: #e8bd62; }
  .adjustment-list article.unavailable { cursor: default; background: #fafafa; }
  .adjustment-list article.unavailable:hover { border-color: #e4e8ed; box-shadow: none; transform: none; }
  .adjustment-title { display: flex; align-items: center; justify-content: space-between; gap: 10px; }
  .adjustment-title > span.anticon { color: #1677ff; font-size: 17px; }
  .selection-dot { width: 16px; height: 16px; border: 1px solid #b7bdc5; border-radius: 50%; }
  .adjustment-list h4 { margin: 0 0 5px; font-size: 14px; }
  .adjustment-list p { margin: 0 0 8px; color: #565c65; }
  .adjustment-list small { display: block; margin-top: 8px; color: #7a8089; line-height: 1.5; }
  .adjustment-list .validation-summary { padding-top: 8px; border-top: 1px dashed #e1e5ea; color: #4f5965; }
  .adjustment-list .observation-note { color: #ad6800; }
  .change-tags { display: flex; gap: 6px; flex-wrap: wrap; }
  .suggestion-confirm { margin-top: 16px; }
  .suggestion-confirm > div:first-child { display: flex; align-items: baseline; gap: 10px; }
  .suggestion-confirm > div:first-child span { color: #7a8089; }
  .suggestion-confirm > p { margin: 8px 0 12px; color: #565c65; }
  .suggestion-change-list { margin-bottom: 16px; padding: 10px 12px; border: 1px solid #e4e8ed; border-radius: 6px; background: #fafbfc; }
  .suggestion-change-list > div { padding: 3px 0; display: flex; align-items: center; gap: 8px; }
  .suggestion-change-list > div > span { color: #168f63; }
  .suggestion-confirm :deep(.ant-form-item) { margin-bottom: 10px; }
  .suggestion-confirm > small { display: block; color: #8b9199; line-height: 1.6; }
  .batch-metrics { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); border: 1px solid #e4e8ed; border-radius: 6px; margin-bottom: 18px; }
  .batch-metrics > div { min-height: 68px; padding: 11px 14px; border-right: 1px solid #edf0f3; border-bottom: 1px solid #edf0f3; display: flex; flex-direction: column; justify-content: center; }
  .batch-metrics > div:nth-child(4n) { border-right: 0; }
  .batch-metrics > div:nth-last-child(-n+4) { border-bottom: 0; }
  .batch-metrics span { color: #7a8089; font-size: 12px; }
  .batch-metrics strong { margin-top: 4px; font-size: 16px; }
  .segment-notes { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 24px; margin-top: 16px; padding-top: 16px; border-top: 1px solid #edf0f3; color: #565c65; line-height: 1.8; }
  .segment-notes h3 { margin: 0 0 6px; font-size: 14px; }
  .order-stat-row { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; margin: -2px 0 12px; }
  .order-stat-card { min-height: 48px; padding: 10px 12px; border: 1px solid #e8eef6; border-radius: 8px; background: #fbfdff; display: flex; align-items: center; flex-wrap: wrap; gap: 8px; }
  .order-stat-card strong { color: #253245; margin-right: 4px; }
  .portfolio-meta { margin: 12px 0 4px; color: #707780; font-size: 13px; line-height: 1.6; }
  .rolling-sensitivity-title { margin-top: 20px; }
  .portfolio-detail-tabs { margin-top: 4px; }
  .portfolio-detail-tabs :deep(.ant-table-wrapper) { width: 100%; }
  .equity-chart { width: 100%; height: 360px; margin: 8px 0 20px; }
  .selected-target { min-height: 32px; padding: 5px 10px; border: 1px solid #d9d9d9; border-radius: 6px; display: flex; align-items: center; justify-content: space-between; }
  .security-table { margin-top: 12px; }
  :deep(.ant-tabs-nav) { margin-bottom: 14px; }
  :deep(.ant-table-thead > tr > th) { background: #f6f8fb; color: #526070; font-weight: 600; }
  :deep(.ant-table-tbody > tr:hover > td) { background: #f4f9f8; }
  :deep(.ant-btn-primary) { box-shadow: 0 4px 10px rgba(22, 119, 255, 0.16); }
  @media (max-width: 1100px) {
    .level-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); }
    .position-plan-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); }
    .level-grid > div:nth-child(3) { border-right: 0; }
    .backtest-summary, .paper-deviation-summary { grid-template-columns: repeat(3, minmax(0, 1fr)); }
    .portfolio-summary { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .rolling-summary { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .batch-metrics { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .batch-metrics > div:nth-child(2n) { border-right: 0; }
  }
  @media (max-width: 760px) {
    .decision-page { padding: 12px; }
    .page-toolbar, .decision-head { align-items: flex-start; flex-direction: column; }
    .toolbar-actions { width: 100%; flex-wrap: wrap; }
    .account-summary { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .backtest-summary, .portfolio-summary, .rolling-summary, .paper-deviation-summary { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .backtest-summary > div:nth-child(2n), .portfolio-summary > div:nth-child(2n), .rolling-summary > div:nth-child(2n), .paper-deviation-summary > div:nth-child(2n) { border-right: 0; }
    .paper-toolbar > .ant-picker { width: 100%; }
    .paper-account-form :deep(.ant-col-12) { max-width: 100%; flex: 0 0 100%; }
    .equity-chart { height: 300px; }
    .summary-item:nth-child(2) { border-right: 0; }
    .factor-list, .explanation-grid { grid-template-columns: 1fr; }
    .factor-percentile-list { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .adjustment-list { grid-template-columns: 1fr; }
    .adjustment-head { align-items: stretch; flex-direction: column; }
    .adjustment-create-button { width: 100%; }
    .adjustment-decision-body { align-items: stretch; flex-direction: column; }
    .segment-notes { grid-template-columns: 1fr; }
    .factor-row { grid-template-columns: minmax(130px, 1fr) minmax(80px, 1fr) 44px; }
    .decision-action { flex-wrap: wrap; }
    .factor-snapshot-card { flex-direction: column; }
    .snapshot-tags { justify-content: flex-start; }
  }
</style>
