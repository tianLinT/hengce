<template>
  <div class="factor-config-page">
    <header class="page-header">
      <div class="page-title"><h1>策略配置</h1><p>统一配置量价、基本面、买卖阈值和风险控制规则</p></div>
      <a-space class="header-actions" wrap>
        <a-button v-privilege="'quant:factor:update'" @click="openMlConsole"><ExperimentOutlined />挑战者模型</a-button>
        <a-button @click="restoreDefaults"><ReloadOutlined />恢复默认值</a-button>
        <a-button type="primary" @click="openVersionDialog"><SaveOutlined />保存为新版本</a-button>
      </a-space>
    </header>
    <a-alert type="info" show-icon message="参数调整不会直接覆盖当前启用配置；新版本必须依次通过滚动验证、同版本冻结前向审核和模拟验证登记，才允许正式启用。" />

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

    <section class="recommendation-panel">
      <div class="recommendation-head">
        <div class="recommendation-title-block">
          <span class="recommendation-eyebrow">参数推荐</span>
          <h2>生成观察版参数，不直接启用</h2>
          <p>{{ recommendationResult.evidenceSummary || '基于当前配置、最近验证证据和保守调参模板生成；推荐只作为观察版本候选。' }}</p>
        </div>
        <a-button class="recommendation-refresh" size="small" :loading="recommendationLoading" @click="loadRecommendations">刷新推荐</a-button>
      </div>
      <div class="recommendation-overview" v-if="recommendationOverview.length">
        <div v-for="item in recommendationOverview" :key="item.label" :class="['recommendation-overview-item', item.level]">
          <span>{{ item.label }}</span>
          <strong>{{ item.value }}</strong>
          <small>{{ item.tip }}</small>
        </div>
      </div>
      <div v-if="recommendationResult.methodVersion" class="recommendation-method-strip">
        <span><em>方法</em><b>{{ recommendationMethodLabel(recommendationResult.methodVersion) }}</b></span>
        <span><em>数据截止</em><b>{{ recommendationResult.dataCutoffDate || '暂无有效验证' }}</b></span>
        <span><em>训练区间</em><b>{{ recommendationTrainingRange(recommendationResult) }}</b></span>
        <span><em>代码版本</em><b>{{ recommendationResult.codeVersion || '--' }}</b></span>
        <a-tag color="gold">仅观察，不自动启用</a-tag>
      </div>
      <div
        v-if="recommendationResult.readinessStatus"
        class="recommendation-readiness"
        :class="{ blocked: !recommendationActionAllowed, ready: recommendationActionAllowed }"
      >
        <div class="recommendation-readiness-head">
          <div>
            <span>推荐可信度审计</span>
            <strong>{{ recommendationResult.readinessLabel || '待审计' }}</strong>
          </div>
          <a-tag :color="recommendationActionAllowed ? 'green' : 'red'">
            {{ recommendationActionAllowed ? '允许生成观察版本候选' : '未生成候选' }}
          </a-tag>
        </div>
        <div class="recommendation-readiness-metrics">
          <span>
            <em>基本面权重搜索</em>
            <b :class="{ positive: recommendationResult.fundamentalWeightSearchEnabled, negative: !recommendationResult.fundamentalWeightSearchEnabled }">
              {{ recommendationResult.fundamentalWeightSearchEnabled ? '搜索已启用' : '搜索已冻结' }}
            </b>
            <small :title="recommendationResult.fundamentalWeightSearchNote || ''">
              {{ recommendationResult.financialCoveredStockCount || 0 }}/{{ recommendationResult.listedStockCount || 0 }}，
              覆盖 {{ metricNumber(recommendationResult.financialCoveragePct) }}%，门槛 {{ metricNumber(recommendationResult.minimumFinancialCoveragePct) }}%
            </small>
          </span>
          <span v-if="recommendationResult.financialDataAudit">
            <em>财报新鲜度</em>
            <b :class="{ positive: Number(recommendationResult.financialDataAudit.freshCoveragePct || 0) >= 70, negative: Number(recommendationResult.financialDataAudit.freshCoveragePct || 0) < 70 }">
              {{ metricNumber(recommendationResult.financialDataAudit.freshCoveragePct) }}%
            </b>
            <small>
              {{ recommendationResult.financialDataAudit.freshStockCount || 0 }}/{{ recommendationResult.financialDataAudit.listedStockCount || 0 }}，
              报告期不早于 {{ recommendationResult.financialDataAudit.freshnessCutoffDate || '--' }}
            </small>
          </span>
          <span v-if="recommendationResult.financialDataAudit">
            <em>字段完整度</em>
            <b :class="{ positive: Number(recommendationResult.financialDataAudit.completeCoveragePct || 0) >= 70, negative: Number(recommendationResult.financialDataAudit.completeCoveragePct || 0) < 70 }">
              {{ metricNumber(recommendationResult.financialDataAudit.completeCoveragePct) }}%
            </b>
            <small>
              至少 {{ recommendationResult.financialDataAudit.minimumCompleteFieldCount || 5 }}/{{ recommendationResult.financialDataAudit.totalFieldCount || 7 }} 项；
              平均 {{ metricNumber(recommendationResult.financialDataAudit.averageFieldCompletenessPct) }}%
            </small>
          </span>
          <span v-if="recommendationResult.financialDataAudit">
            <em>行业覆盖均衡</em>
            <b :class="{ positive: Number(recommendationResult.financialDataAudit.qualifiedIndustryCoveragePct || 0) >= 70, negative: Number(recommendationResult.financialDataAudit.qualifiedIndustryCoveragePct || 0) < 70 }">
              {{ recommendationResult.financialDataAudit.qualifiedIndustryCount || 0 }}/{{ recommendationResult.financialDataAudit.auditedIndustryCount || 0 }} 行业
            </b>
            <small>
              达标 {{ metricNumber(recommendationResult.financialDataAudit.qualifiedIndustryCoveragePct) }}%，
              行业归类 {{ metricNumber(recommendationResult.financialDataAudit.classifiedStockCoveragePct) }}%
            </small>
          </span>
          <span>
            <em>有效因子证据</em>
            <b>{{ recommendationResult.availableFactorEvidenceCount || 0 }}/6</b>
            <small>至少 4 项，每项至少 2 个有效滚动窗口</small>
          </span>
          <span>
            <em>持续负向因子</em>
            <b>{{ recommendationResult.negativeFactorCount || 0 }} 项</b>
            <small>{{ (recommendationResult.negativeFactorCodes || []).join('、') || '暂无' }}</small>
          </span>
          <span>
            <em>训练区</em>
            <b :class="{ positive: recommendationResult.trainingQualified, negative: !recommendationResult.trainingQualified }">{{ validationGateLabel(recommendationResult.trainingQualified, recommendationResult.trainingStatus) }}</b>
            <small>冻结参数前的开发区独立验收</small>
          </span>
          <span>
            <em>固定留出</em>
            <b :class="{ positive: recommendationResult.fixedHoldoutQualified, negative: !recommendationResult.fixedHoldoutQualified }">{{ validationGateLabel(recommendationResult.fixedHoldoutQualified, recommendationResult.fixedHoldoutStatus) }}</b>
            <small>最后 126 个有效评分日</small>
          </span>
          <span>
            <em>Walk-forward</em>
            <b :class="{ positive: recommendationResult.walkForwardQualified, negative: !recommendationResult.walkForwardQualified }">{{ recommendationResult.walkForwardQualifiedWindowCount || 0 }}/{{ recommendationResult.walkForwardWindowCount || 0 }}</b>
            <small>{{ walkForwardLabel(recommendationResult.walkForwardConclusion) }}</small>
          </span>
        </div>
        <div
          v-if="recommendationResult.financialDataAudit && (recommendationResult.financialDataAudit.weakIndustries || []).length"
          class="financial-audit-weak"
        >
          <strong>优先补齐行业</strong>
          <span
            v-for="industry in recommendationResult.financialDataAudit.weakIndustries"
            :key="industry.industryName"
            :title="`${industry.usableStockCount || 0}/${industry.listedStockCount || 0} 只股票具有可用财务指标`"
          >
            {{ industry.industryName }} {{ metricNumber(industry.usableCoveragePct) }}%
          </span>
        </div>
        <div v-if="(recommendationResult.blockingReasons || []).length" class="recommendation-readiness-list danger">
          <strong>阻断原因</strong>
          <span v-for="reason in recommendationResult.blockingReasons" :key="reason">{{ reason }}</span>
        </div>
        <div v-if="(recommendationResult.readinessWarnings || []).length" class="recommendation-readiness-list warning">
          <strong>风险提示</strong>
          <span v-for="warning in recommendationResult.readinessWarnings" :key="warning">{{ warning }}</span>
        </div>
        <div v-if="(recommendationResult.nextActions || []).length" class="recommendation-readiness-list action">
          <strong>下一步</strong>
          <span v-for="action in recommendationResult.nextActions" :key="action">{{ action }}</span>
        </div>
      </div>
      <section v-if="forwardObservationLoaded" class="forward-readiness-panel">
        <header>
          <div class="forward-panel-heading"><strong>正式候选前向观察</strong><span>{{ forwardObservation.startDate || '--' }} 至 {{ forwardObservation.endDate || '--' }} · 仅展示真实快照结果</span></div>
          <a-space class="forward-panel-actions forward-panel-actions-single">
            <a-tag :color="forwardObservationColor(forwardObservation.conclusion)">{{ forwardObservation.conclusion || '等待样本' }}</a-tag>
            <a-button size="small" :loading="forwardObservationLoading" @click="loadForwardObservation"><ReloadOutlined />刷新</a-button>
          </a-space>
        </header>
        <div class="forward-readiness-metrics">
          <div><span>正式快照日</span><strong>{{ forwardObservation.snapshotDays || 0 }}</strong><small>至少20日后才评价</small></div>
          <div><span>入选记录</span><strong>{{ forwardObservation.selectedCount || 0 }}</strong><small>当前策略版本</small></div>
          <div v-for="item in forwardObservation.horizons || []" :key="item.holdingDays"><span>T+{{ item.holdingDays }}成熟记录</span><strong>{{ item.sampleCount || 0 }}</strong><small>记录数，不等于成熟交易日 · 成熟率 {{ pctText(item.maturityPct) }} · 待成熟 {{ item.pendingCount || 0 }}</small></div>
        </div>
        <a-alert type="info" show-icon :message="forwardObservation.note || '前向样本只用于观察，不作为自动调参依据。'" />
      </section>
      <section v-if="researchForwardLoaded || researchForwardLoading || !['IDLE', 'SUCCESS'].includes(researchForwardTaskStatus.status)" class="forward-readiness-panel research-forward-panel">
        <header>
          <div class="forward-panel-heading">
            <strong>冻结研究冠军前向检查</strong>
            <span>
              {{ researchForward.strategyVersionId ? `策略版本 #${researchForward.strategyVersionId}` : '未绑定策略版本' }}
              · 基线 #{{ researchForward.baselineValidationRunId || '--' }}
              · 基线截止 {{ researchForward.baselineEndDate || '--' }}
              · 前向批次截止 {{ researchForward.observationEndDate || '--' }}
              · {{ researchForward.baselineMethodVersion || '协议未知' }}
            </span>
          </div>
          <a-space class="forward-panel-actions forward-panel-actions-single">
            <a-tag v-if="isLegacyResearchForward(researchForward)" color="red">旧协议证据 · 仅供查看</a-tag>
            <a-tag :color="researchForwardColor(researchForward.checkpointStatus)">{{ researchForward.checkpointStatusLabel || '尚未运行' }}</a-tag>
            <a-button size="small" :loading="researchForwardLoading" @click="startResearchForward"><PlayCircleOutlined />运行检查</a-button>
          </a-space>
        </header>
        <a-alert
          v-if="researchForwardTaskStatus.status && !['IDLE', 'SUCCESS'].includes(researchForwardTaskStatus.status)"
          class="research-forward-legacy-alert"
          show-icon
          :type="backgroundTaskAlertType(researchForwardTaskStatus.status)"
          :message="backgroundTaskStatusText(researchForwardTaskStatus.status)"
          :description="researchForwardTaskStatus.message || '正在读取冻结研究前向检查状态'"
        />
        <a-alert
          v-if="isLegacyResearchForward(researchForward)"
          class="research-forward-legacy-alert"
          type="warning"
          show-icon
          message="当前显示的是旧协议历史批次，不等于当前协议已建立可晋级基线。"
          description="该批次未绑定策略版本或缺少完整 checksum，只能保留查看；再次运行前需先选择目标策略版本并执行当前协议的因子分层验证。"
        />
        <div class="forward-readiness-metrics">
          <div><span>冻结配置</span><strong>{{ researchForward.candidateName || '--' }}</strong><small>{{ researchForward.candidateCode || '--' }} · Top-{{ researchForward.topKCount || '--' }} · 行业{{ researchForward.topKIndustryCap || '--' }}只</small></div>
          <div><span>最长周期共同成熟日</span><strong>{{ researchForward.availableDateCount || 0 }}</strong><small>基线后行情 {{ researchForward.observedTradingDayCount || 0 }}日 · 最长 T+{{ researchForward.labelMaturityTradingDays || 20 }} · 首个20日检查点还差 {{ researchCheckpointRemaining(researchForward) }}日</small></div>
          <div><span>共同成熟且门禁保留</span><strong>{{ researchForward.retainedDateCount || 0 }}</strong><small>{{ researchForward.confidenceGateName || '全部日期' }} · {{ pctText(researchForward.retainedDatePct) }} · 检查点 {{ researchForward.checkpointTradingDays || 0 }}/60</small></div>
          <div v-for="item in researchForward.horizonResults || []" :key="item.holdingDays">
            <span>T+{{ item.holdingDays }} 前向</span>
            <strong :class="item.qualified ? 'positive' : 'negative'">{{ signedPct(item.netTopKReturnPct) }}</strong>
            <small>净差 {{ signedPct(item.netSpreadPct) }} · {{ item.validDateCount || 0 }}日</small>
          </div>
        </div>
        <a-alert :type="researchForward.checkpointStatus === 'FORWARD_WEAK' ? 'warning' : 'info'" show-icon :message="researchForward.note || '冻结配置尚未形成前向检查结果。'" />
        <div class="research-forward-explain">
          <div>
            <strong>为什么基线不能前推</strong>
            <span>基线日之前的数据已用于选出当前研究冠军，真实前向只统计 {{ researchForward.baselineEndDate || '基线日' }} 之后新增行情；前推会把已参与选型的数据重新当验证样本，结论会失真。</span>
          </div>
          <div>
            <strong>最近观察组合怎么来</strong>
            <span>每天按冻结公式重新打分，先按分数排序取 Top-{{ researchForward.topKCount || 20 }}，再套用每行业最多 {{ researchForward.topKIndustryCap || '--' }} 只的分散约束；不是随机抽样，也不进入正式推荐排序。</span>
          </div>
        </div>
        <div v-if="researchForward.portfolioObservation" class="research-portfolio-observation">
          <div class="research-portfolio-summary">
            <div><span>研究组合观察日</span><strong>{{ researchForward.portfolioObservation.portfolioDateCount || 0 }}</strong><small>{{ researchForward.portfolioObservation.selectionCount || 0 }}条入选记录；按日期评价成熟度</small></div>
            <div><span>平均换手</span><strong>{{ pctText(researchForward.portfolioObservation.averageTurnoverPct) }}</strong><small>相邻观察日 Top-20</small></div>
            <div><span>行业集中上限</span><strong>{{ pctText(researchForward.portfolioObservation.maximumIndustryConcentrationPct) }}</strong><small>每日最高实际占比</small></div>
            <div v-for="item in researchForward.portfolioObservation.horizons || []" :key="'portfolio-' + item.holdingDays">
              <span>T+{{ item.holdingDays }}组合收益</span>
              <strong :class="Number(item.averageRelativeReturnPct || 0) >= 0 ? 'positive' : 'negative'">{{ signedPct(item.averageGrossReturnPct) }}</strong>
              <small>相对 {{ signedPct(item.averageRelativeReturnPct) }} · {{ item.matureDateCount || 0 }}个评分日成熟</small>
            </div>
          </div>
          <details v-if="(researchForward.portfolioObservation.latestSelections || []).length" class="research-portfolio-latest">
            <summary>最近观察组合 · {{ researchForward.portfolioObservation.observationEndDate || '--' }}</summary>
            <p class="research-portfolio-latest-note">
              当天冻结规则组合：{{ researchForward.candidateName || '冻结公式' }} · Top-{{ researchForward.topKCount || 20 }} · 行业上限{{ researchForward.topKIndustryCap || '--' }}只。组合会随每日行情和分数变化而变化，仅用于研究前向观察。
            </p>
            <div class="research-portfolio-table-wrap">
              <table>
                <thead><tr><th>排名</th><th>标的</th><th>行业</th><th>分数</th><th>T+5</th><th>T+10</th><th>T+20</th><th>状态</th></tr></thead>
                <tbody>
                  <tr v-for="item in researchForward.portfolioObservation.latestSelections" :key="item.symbol">
                    <td>{{ item.rankNo }}</td><td><strong>{{ item.securityName || item.symbol }}</strong><small>{{ item.symbol }}</small></td><td>{{ item.industryName || '--' }}</td><td>{{ item.candidateScore }}</td>
                    <td>{{ signedPct(item.forward5ReturnPct) }}</td><td>{{ signedPct(item.forward10ReturnPct) }}</td><td>{{ signedPct(item.forward20ReturnPct) }}</td><td>{{ researchOutcomeLabel(item.outcomeStatus) }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
          </details>
        </div>
      </section>
      <section v-if="promotionReadinessLoaded" class="forward-readiness-panel promotion-readiness-panel">
        <header>
          <div class="forward-panel-heading">
            <strong>冻结冠军受限试用审核</strong>
            <span>前向批次 #{{ promotionReadiness.forwardRunId || '--' }} · 基线 #{{ promotionReadiness.baselineValidationRunId || '--' }}</span>
          </div>
          <a-space class="forward-panel-actions promotion-panel-actions">
            <a-tag color="blue">{{ promotionReadiness.governanceStageLabel || '等待治理状态' }}</a-tag>
            <a-tag :color="promotionStatusColor(promotionReadiness.readinessStatus)">{{ promotionReadiness.readinessStatusLabel || '等待证据' }}</a-tag>
            <a-button size="small" :loading="promotionReadinessLoading" @click="loadPromotionReadiness"><ReloadOutlined />刷新</a-button>
            <a-button size="small" type="primary" :disabled="!promotionReadiness.forwardRunId || promotionReadiness.storageAvailable === false" @click="openPromotionReview"><AuditOutlined />人工审核</a-button>
          </a-space>
        </header>
        <a-alert
          class="promotion-readiness-alert"
          :type="promotionReadiness.eligibleForReview ? 'success' : promotionReadiness.readinessStatus === 'BLOCKED' ? 'error' : 'warning'"
          show-icon
          :message="promotionReadiness.note || '尚未形成可审核的冻结前向证据。'"
        />
        <div v-if="promotionReadiness.forwardRunId" class="promotion-freshness">
          <span>前向检查批次截止 <strong>{{ promotionReadiness.evidenceObservationEndDate || '--' }}</strong></span>
          <span>最新日K <strong>{{ promotionReadiness.latestMarketDate || '--' }}</strong></span>
          <span>交易日滞后 <strong>{{ promotionReadiness.evidenceLagTradingDays ?? '--' }}</strong></span>
          <a-tag v-if="isLegacyResearchForward(researchForward)" color="red">旧协议证据不可晋级</a-tag>
          <a-tag :color="promotionReadiness.evidenceFresh ? 'green' : 'red'">{{ promotionReadiness.evidenceFresh ? '证据有效' : '需重新检查' }}</a-tag>
        </div>
        <a-table
          class="promotion-gate-table"
          size="small"
          row-key="gateCode"
          :columns="promotionGateColumns"
          :data-source="promotionReadiness.gates || []"
          :pagination="false"
          :scroll="{ x: 760 }"
        >
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'passed'">
              <a-tag :color="record.passed ? 'green' : 'red'">{{ record.passed ? '通过' : '未通过' }}</a-tag>
            </template>
          </template>
        </a-table>
        <div v-if="promotionReadiness.latestReview" class="promotion-latest-review">
          <a-tag :color="promotionDecisionColor(promotionReadiness.latestReview.decision)">{{ promotionReadiness.latestReview.decisionLabel }}</a-tag>
          <strong>{{ promotionReadiness.latestReview.reviewComment }}</strong>
          <span>{{ formatDateTime(promotionReadiness.latestReview.createTime) }} · 未改生产配置</span>
        </div>
      </section>
      <a-skeleton v-if="recommendationLoading && !recommendations.length" active :paragraph="{ rows: 3 }" />
      <a-empty
        v-else-if="!recommendations.length"
        class="recommendation-empty"
        :description="recommendationActionAllowed ? '当前没有可用的观察版本候选' : '训练区、固定留出和 Walk-forward 未同时通过，本次不生成观察版本候选'"
      />
      <div v-else class="recommendation-grid">
        <article v-for="item in recommendations" :key="item.profileCode" class="recommendation-card" :class="'profile-' + String(item.profileCode || '').toLowerCase()">
          <header class="recommendation-card-head">
            <div class="recommendation-profile">
              <span>推荐方案</span>
              <strong>{{ item.profileName }}</strong>
              <small>{{ item.summary || '根据近期验证证据生成的观察配置，保存后仍需重新验证。' }}</small>
            </div>
            <a-tag :color="recommendationColor(item.profileCode)">{{ item.riskLevel || '--' }}</a-tag>
          </header>

          <div class="recommendation-metrics">
            <div><span>证据分</span><strong>{{ metricNumber(item.evidenceScore) }}</strong></div>
            <div><span>平均高低差</span><strong :class="{ positive: Number(item.avgLayerSpreadPct || 0) > 0, negative: Number(item.avgLayerSpreadPct || 0) <= 0 }">{{ signedPct(item.avgLayerSpreadPct) }}</strong></div>
            <div><span>正向次数</span><strong>{{ item.positiveEvidenceCount || 0 }}/{{ item.evidenceCount || 0 }}</strong></div>
          </div>

          <div class="recommendation-fit-note">
            <div><span>适用市场</span><strong>{{ item.suitableMarket || '需结合当前市场环境和验证证据确认' }}</strong></div>
            <div v-if="(item.riskTags || []).length"><span>不可直接启用原因</span><strong>{{ item.riskTags.slice(0, 3).join('；') }}</strong></div>
            <div v-else><span>启用边界</span><strong>仅可保存为观察版本，完成验证和人工确认后再考虑启用</strong></div>
          </div>

          <div class="recommendation-section">
            <div class="recommendation-section-title">六项权重</div>
            <div class="recommendation-weight-grid">
              <div v-for="weight in recommendationWeightItems(item.proposedConfig)" :key="weight.key" class="recommendation-weight-item" :class="{ major: weight.major }">
                <span>{{ weight.label }}</span>
                <strong>{{ weight.value }}</strong>
              </div>
            </div>
          </div>

          <details v-if="(item.factorEvidences || []).length" class="recommendation-evidence-details">
            <summary>
              <span>权重变化依据</span>
              <small>{{ availableEvidenceCount(item.factorEvidences) }}/{{ item.factorEvidences.length }} 项证据可用</small>
            </summary>
            <div class="factor-evidence-list">
              <div v-for="factor in item.factorEvidences" :key="factor.factorCode" class="factor-evidence-row">
                <div class="factor-evidence-main">
                  <strong>{{ factor.factorName }}</strong>
                  <span>{{ factor.baseWeight }} <i>→</i> {{ factor.recommendedWeight }}</span>
                  <b :class="weightChangeClass(factor.weightChange)">{{ signedWeightChange(factor.weightChange) }}</b>
                </div>
                <div class="factor-evidence-metrics">
                  <span title="RankIC：因子排序与未来收益排序的相关性">RankIC <b>{{ metricFour(factor.rankIcMean) }}</b></span>
                  <span title="ICIR：RankIC均值除以波动，越高表示越稳定">ICIR <b>{{ metricFour(factor.icir) }}</b></span>
                  <span title="纳入计算的最大有效交易日数">有效日 <b>{{ factor.validDateCount || 0 }}</b></span>
                  <span title="证据向基础权重收缩的有效强度">收缩 <b>{{ metricNumber(factor.shrinkageRatioPct) }}%</b></span>
                </div>
                <div class="factor-evidence-note">
                  <a-tag :color="factorEvidenceColor(factor.evidenceStatus)">{{ factorEvidenceLabel(factor.evidenceStatus) }}</a-tag>
                  <span>{{ factor.conclusion }}</span>
                </div>
              </div>
            </div>
          </details>

          <div v-if="recommendationBacktests(item).length" class="recommendation-section">
            <div class="recommendation-section-title">验证摘要</div>
            <div class="recommendation-backtest">
              <div v-for="bt in recommendationBacktests(item)" :key="bt.scopeCode" class="recommendation-backtest-row">
                <div class="recommendation-backtest-title">
                  <strong>{{ bt.scopeName }}</strong>
                  <span>{{ bt.startDate || '--' }} 至 {{ bt.endDate || '--' }}</span>
                </div>
                <div class="recommendation-backtest-metrics">
                  <span>收益 <b :class="{ positive: Number(bt.totalReturnPct || 0) > 0, negative: Number(bt.totalReturnPct || 0) <= 0 }">{{ signedPct(bt.totalReturnPct) }}</b></span>
                  <span>回撤 <b class="negative">{{ signedPct(bt.maxDrawdownPct) }}</b></span>
                  <span>权益胜率 <b>{{ signedPct(bt.equityWinRatePct) }}</b></span>
                  <span>盈亏比 <b>{{ metricNumber(bt.profitLossRatio) }}</b></span>
                  <span>交易 <b>{{ bt.tradeCount || 0 }}</b></span>
                  <span>样本 <b>{{ bt.securityCount || 0 }}</b></span>
                  <span>样本外/超额 <b :class="{ positive: Number(bt.excessReturnPct || 0) > 0, negative: Number(bt.excessReturnPct || 0) <= 0 }">{{ signedPct(bt.excessReturnPct) }}</b></span>
                </div>
              </div>
            </div>
          </div>

          <div class="recommendation-section compact">
            <div class="recommendation-section-title">交易约束</div>
            <div class="recommendation-rules">
              <span v-for="rule in recommendationRuleItems(item.proposedConfig)" :key="rule.label"><b>{{ rule.label }}</b>{{ rule.value }}</span>
            </div>
          </div>

          <div class="recommendation-tags">
            <a-tag v-for="risk in item.riskTags || []" :key="risk" :color="riskTagColor(risk)">{{ risk }}</a-tag>
            <a-tag v-if="!(item.riskTags || []).length" color="green">暂无明显风险标签</a-tag>
          </div>
          <ul class="recommendation-reasons">
            <li v-for="reason in recommendationReasonList(item)" :key="reason">{{ reason }}</li>
          </ul>
          <footer class="recommendation-actions">
            <a-button size="small" :disabled="!recommendationActionAllowed" @click="applyRecommendation(item)">载入参数</a-button>
            <a-button size="small" type="primary" :disabled="!recommendationActionAllowed" @click="saveRecommendationDraft(item)">保存为观察版本</a-button>
          </footer>
        </article>
      </div>
      <div class="recommendation-history" v-if="recommendationRuns.length">
        <div class="recommendation-history-head">
          <div>
            <strong>最近推荐记录</strong>
            <span>每次刷新都会留痕，用来观察证据强度、样本外表现和风险标签是否改善。</span>
          </div>
          <a-tag color="blue">最近 {{ recommendationRuns.length }} 次</a-tag>
        </div>
        <div class="recommendation-history-list">
          <div v-for="run in recommendationRuns" :key="run.runId" class="recommendation-history-item">
            <div class="recommendation-history-main">
              <span class="history-batch">批次 #{{ run.runId }}</span>
              <strong>{{ run.activeVersionName || '当前启用配置' }}</strong>
              <small>{{ formatDateTime(run.createTime) }}</small>
            </div>
            <div class="recommendation-history-metrics">
              <span><em>证据分</em><b>{{ metricNumber(run.evidenceScore) }}</b></span>
              <span><em>高低差</em><b :class="{ positive: Number(run.avgLayerSpreadPct || 0) > 0, negative: Number(run.avgLayerSpreadPct || 0) <= 0 }">{{ signedPct(run.avgLayerSpreadPct) }}</b></span>
              <span><em>正向证据</em><b>{{ run.positiveEvidenceCount || 0 }}/{{ run.evidenceCount || 0 }}</b></span>
              <span><em>推荐方案</em><b>{{ run.recommendationCount || 0 }} 套</b></span>
            </div>
            <div class="recommendation-history-tags">
              <a-tag v-for="risk in run.riskTags || []" :key="`${run.runId}-${risk}`" :color="riskTagColor(risk)">{{ risk }}</a-tag>
              <a-tag v-if="!(run.riskTags || []).length" color="green">暂无明显风险</a-tag>
            </div>
          </div>
        </div>
        <div v-if="recommendationHistoryComparison" class="recommendation-history-compare">
          <div class="recommendation-history-compare-title">
            <strong>本次与上次运行对比</strong>
            <span>只比较推荐记录摘要，不会自动修改或启用任何策略</span>
          </div>
          <div class="recommendation-history-compare-grid">
            <div v-for="item in recommendationHistoryComparison" :key="item.label" class="recommendation-history-compare-item">
              <span>{{ item.label }}</span>
              <strong :class="item.tone">{{ item.value }}</strong>
              <small>{{ item.note }}</small>
            </div>
          </div>
        </div>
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
        :scroll="{ x: 1810 }"
        @change="handleVersionTableChange"
      >
        <template #headerCell="{ column }">
          <QuantTermLabel :label="column.title" :term="column.dataIndex || column.key" :help="column.help" />
        </template>
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'versionName'">
            <div class="version-title-row"><a-tooltip :title="record.versionName"><strong>{{ record.versionName }}</strong></a-tooltip><a-tag v-if="record.activeFlag" color="green">当前启用</a-tag></div>
            <a-tooltip :title="record.remark || '--'"><div class="version-remark">{{ record.remark || '--' }}</div></a-tooltip>
          </template>
          <template v-else-if="column.dataIndex === 'validationStatus'">
            <div class="version-status-tags">
              <a-tag :color="governanceColor(record.governanceStatus)">{{ record.governanceStatusLabel || '草稿' }}</a-tag>
              <a-tag :color="validationColor(record.validationStatus)">{{ validationLabel(record.validationStatus) }}</a-tag>
              <a-tag v-for="risk in record.evidenceRiskTags || []" :key="risk" :color="riskTagColor(risk)">{{ risk }}</a-tag>
            </div>
            <a-tooltip :title="record.evidenceSummary || record.validationNote || record.activationBlockReason">
              <div class="version-remark">{{ record.evidenceSummary || record.validationNote || record.activationBlockReason || '--' }}</div>
            </a-tooltip>
          </template>
          <template v-else-if="column.dataIndex === 'factorEvidence'">
            <div v-if="versionEvidence(record).length" class="version-evidence-list">
              <div v-for="item in versionEvidence(record)" :key="item.runId" class="version-evidence-item">
                <a-tag :color="item.resultParseFailed ? 'red' : isCrossSectionMethod(item) ? 'blue' : 'orange'">{{ item.resultParseFailed ? '解析失败' : layerMethodLabel(item) }}</a-tag>
                <a-tag :color="Number(item.totalSpreadPct || 0) > 0 ? 'green' : 'orange'">{{ signedPct(item.totalSpreadPct) }}</a-tag>
                <span>{{ item.startDate }}~{{ item.endDate }} · {{ item.totalObservationCount || 0 }}条</span>
                <a-tag v-for="risk in item.riskTags" :key="risk" :color="riskTagColor(risk)">{{ risk }}</a-tag>
              </div>
            </div>
            <span v-else class="no-evidence">暂无因子验证证据</span>
          </template>
          <template v-else-if="column.dataIndex === 'weights'">{{ record.trendWeight }}/{{ record.momentumWeight }}/{{ record.volumeWeight }}/{{ record.riskWeight }}/{{ record.stabilityWeight }}/{{ record.fundamentalWeight }}</template>
          <template v-else-if="column.dataIndex === 'rules'">{{ record.buyScore }}/{{ record.holdScore }}/{{ record.sellScore }} · 止损{{ record.atrStopMultiplier }}ATR · 止盈{{ record.atrTakeProfitMultiplier }}ATR</template>
          <template v-else-if="column.dataIndex === 'action'">
            <a-space>
              <a-button type="link" size="small" @click="openEvidenceChain(record)">证据链</a-button>
              <a-button type="link" size="small" @click="loadVersion(record)">载入参数</a-button>
              <a-button v-if="!record.activeFlag && record.validationStatus === 'READY_FOR_PAPER'" type="link" size="small" @click="openPaperValidation(record)">登记模拟验证</a-button>
              <a-tooltip v-if="!record.activeFlag" :title="record.activationBlockReason || '模拟验证已登记，可正式启用'">
                <span><a-button type="link" size="small" :disabled="!canActivateStrategyVersion(record)" @click="activateVersion(record)">正式启用</a-button></span>
              </a-tooltip>
              <a-button v-if="record.activeFlag" type="link" danger size="small" :disabled="!demotionFallbackVersions.length" @click="openDemotion(record)">正式降级</a-button>
              <a-button type="link" size="small" @click="copyVersion(record)">复制</a-button>
              <a-popconfirm v-if="!record.activeFlag && record.validationStatus !== 'DEMOTED'" title="确认删除该策略版本吗？" @confirm="deleteVersion(record)"><a-button type="link" danger size="small">删除</a-button></a-popconfirm>
            </a-space>
          </template>
        </template>
      </a-table>
    </section>

    <div class="section-heading layer-heading">
      <div><h2>横截面因子有效性验证</h2><span>每天独立排序，验证高分组能否持续取得相对收益</span></div>
    </div>
    <section class="layer-panel">
      <div class="layer-form">
        <a-select v-model:value="layerForm.securityType" class="layer-control" placeholder="标的类型">
          <a-select-option value="STOCK">股票</a-select-option>
          <a-select-option value="ETF">ETF</a-select-option>
          <a-select-option value="ALL">全部</a-select-option>
        </a-select>
        <a-select v-model:value="layerForm.benchmarkCode" class="layer-control" placeholder="宽基基准">
          <a-select-option value="000300.SH">沪深300</a-select-option>
          <a-select-option value="000905.SH">中证500</a-select-option>
          <a-select-option value="000852.SH">中证1000</a-select-option>
          <a-select-option value="000016.SH">上证50</a-select-option>
          <a-select-option value="000010.SH">上证180</a-select-option>
          <a-select-option value="399330.SZ">深证100</a-select-option>
          <a-select-option value="000688.SH">科创50</a-select-option>
          <a-select-option value="399006.SZ">创业板指</a-select-option>
          <a-select-option value="399673.SZ">创业板50</a-select-option>
          <a-select-option value="899050.BJ">北证50</a-select-option>
        </a-select>
                  <a-range-picker v-model:value="layerDateRange" value-format="YYYY-MM-DD" class="layer-date" />
        <a-input-number v-model:value="layerForm.sampleLimit" class="layer-control" :min="20" :max="1000" addon-before="样本" />
        <a-input-number v-model:value="layerForm.layerCount" class="layer-control" :min="3" :max="10" addon-before="分层" />
        <a-tooltip title="单组从买入到卖出的预计总成本，包含佣金、印花税和滑点">
          <a-input-number v-model:value="layerCostPct" class="layer-cost-control" :min="0" :max="5" :step="0.01" :precision="3" addon-before="往返成本" addon-after="%" />
        </a-tooltip>
        <a-button type="primary" :loading="layerLoading" @click="runLayerValidation">开始验证</a-button>
      </div>
      <a-alert
        v-if="layerLoading || ['PAUSED', 'FAILED'].includes(layerTaskStatus.status)"
        class="layer-running-alert"
        :type="backgroundTaskAlertType(layerTaskStatus.status)"
        show-icon
        :message="backgroundTaskStatusText(layerTaskStatus.status)"
        :description="layerTaskStatus.message || '页面可以停留或刷新，任务完成后会自动更新最近验证批次。'"
      />
      <a-alert
        v-if="layerResult"
        class="layer-alert"
        show-icon
        :type="layerAlertType(layerResult)"
        :message="layerResult.conclusion"
        :description="layerResult.note"
      />
      <div v-if="layerResult" class="layer-meta">
        <a-tag :color="isCrossSectionMethod(layerResult) ? 'blue' : 'orange'">{{ layerMethodLabel(layerResult) }}</a-tag>
        <span>策略：{{ layerResult.strategyVersionName || '当前启用配置' }}</span>
        <span>样本标的：{{ layerResult.sampleSecurityCount }}</span>
        <span>观察样本：{{ activeHorizonResult?.observationCount || layerResult.totalObservationCount }}</span>
        <span>有效交易日：{{ activeHorizonResult?.validDateCount || 0 }}</span>
        <span>基准：{{ benchmarkName(layerResult.benchmarkCode) }} · {{ benchmarkStatusLabel(activeHorizonResult?.benchmarkStatus || layerResult.benchmarkStatus) }}</span>
        <span>尾部隔离：{{ layerResult.labelEmbargoTradingDays || '--' }}个交易日</span>
        <span>成本：单组往返 {{ pctText(Number(layerResult.roundTripCostRate || 0) * 100) }}</span>
      </div>
      <section v-if="layerResult?.historicalUniverseStatus" class="universe-audit">
        <header>
          <div><strong>历史股票池与可交易性审计</strong><span>按历史日期恢复候选范围，不使用今天的上市状态反推过去</span></div>
          <a-tag :color="historicalStatusColor(layerResult.historicalUniverseStatus)">{{ historicalStatusLabel(layerResult.historicalUniverseStatus) }}</a-tag>
        </header>
        <div class="universe-audit-grid">
          <div><span>区间候选</span><strong>{{ layerResult.historicalUniverseCandidateCount ?? '--' }}</strong><small>存在真实日K的标的</small></div>
          <div><span>可用观察</span><strong>{{ layerResult.historicalEligibleObservationCount ?? '--' }}</strong><small>通过状态与停牌过滤</small></div>
          <div><span>评分观察覆盖</span><strong>{{ pctText(layerResult.historicalStatusCoveragePct) }}</strong><small>参与评分的逐日观察口径</small></div>
          <div v-if="layerResult.historicalContinuousCoverageRequired"><span>四年连续覆盖</span><strong>{{ pctText(layerResult.historicalContinuousCoveragePct) }}</strong><small>{{ layerResult.historicalContinuousCoveredStockCount ?? 0 }}/{{ layerResult.historicalContinuousRequiredStockCount ?? 0 }}只 · {{ layerResult.historicalContinuousCoverageStartDate || '--' }}至{{ layerResult.historicalContinuousCoverageEndDate || '--' }}</small></div>
          <div><span>评分日行业覆盖</span><strong>{{ pctText(layerResult.historicalIndustryCoveragePct) }}</strong><small>只接受可靠历史行业</small></div>
          <div><span>行业缺口观察</span><strong>{{ layerResult.historicalIndustryUnknownObservationCount ?? 0 }}</strong><small>不使用当前行业倒灌</small></div>
          <div><span>未来标签</span><strong>{{ layerResult.forwardLabelCount ?? '--' }}</strong><small>含敏感性扰动周期</small></div>
          <div><span>停牌估值</span><strong>{{ layerResult.forwardPriceCarriedCount ?? 0 }}</strong><small>沿用目标日前最近收盘价</small></div>
          <div><span>退市核销</span><strong>{{ layerResult.delistingWrittenOffCount ?? 0 }}</strong><small>仅限可靠退市且无行情</small></div>
          <div><span>交易日历</span><strong>{{ tradingCalendarLabel(layerResult.tradingCalendarStatus) }}</strong><small>T+n按市场交易日定位</small></div>
          <div><span>推断观察</span><strong>{{ layerResult.inferredStatusObservationCount ?? 0 }}</strong><small>仍有历史状态不确定性</small></div>
          <div><span>新股排除</span><strong>{{ layerResult.newStockExcludedCount ?? 0 }}</strong><small>上市未满60个自然日</small></div>
          <div><span>ST/退市排除</span><strong>{{ layerResult.stOrDelistingExcludedCount ?? 0 }}</strong><small>以有效期状态为准</small></div>
          <div><span>未上市排除</span><strong>{{ layerResult.notListedExcludedCount ?? 0 }}</strong><small>评分日不在上市期</small></div>
          <div><span>停牌排除</span><strong>{{ layerResult.suspendedExcludedCount ?? 0 }}</strong><small>无有效成交价量</small></div>
        </div>
        <a-alert :type="layerResult.historicalUniverseStatus === 'AVAILABLE' ? 'success' : 'warning'" show-icon :message="layerResult.survivorBiasNote" />
        <a-alert
          v-if="layerResult.historicalContinuousCoverageNote"
          class="industry-history-alert"
          :type="layerResult.historicalContinuousCoverageStatus === 'AVAILABLE' || layerResult.historicalContinuousCoverageStatus === 'NOT_REQUIRED' ? 'success' : 'warning'"
          show-icon
          :message="layerResult.historicalContinuousCoverageNote"
        />
        <a-alert class="industry-history-alert" :type="layerResult.historicalIndustryStatus === 'AVAILABLE' ? 'success' : 'warning'" show-icon :message="layerResult.historicalIndustryNote" />
        <a-alert v-if="layerResult.forwardLabelAuditNote" class="industry-history-alert" type="info" show-icon :message="layerResult.forwardLabelAuditNote" />
        <a-alert v-if="layerResult.tradingCalendarNote" class="industry-history-alert" :type="layerResult.tradingCalendarStatus === 'QUOTE_RECOVERED' ? 'warning' : 'success'" show-icon :message="layerResult.tradingCalendarNote" />
      </section>
      <div v-if="layerResult?.horizonResults?.length" class="horizon-summary">
        <button
          v-for="horizon in layerResult.horizonResults"
          :key="horizon.holdingDays"
          type="button"
          :class="['horizon-summary-item', { active: selectedHorizon === horizon.holdingDays }]"
          @click="selectedHorizon = horizon.holdingDays"
        >
          <span>T+{{ horizon.holdingDays }} 日</span>
          <strong :class="{ positive: Number(effectiveSpread(horizonTotal(horizon)) || 0) > 0, negative: Number(effectiveSpread(horizonTotal(horizon)) || 0) <= 0 }">{{ signedPct(effectiveSpread(horizonTotal(horizon))) }}</strong>
          <small>RankIC {{ metricNumber(horizonTotal(horizon)?.rankIcMean) }} · ICIR {{ metricNumber(horizonTotal(horizon)?.icir) }}</small>
        </button>
      </div>
      <section v-if="layerResult?.factorDirectionAudits?.length" class="factor-direction-audit">
        <header>
          <div><strong>六因子方向与标准化审计</strong><span>合并多周期方向和分数分布证据，只提示风险，不自动调整权重</span></div>
          <a-tag color="blue">{{ layerResult.methodVersion }}</a-tag>
        </header>
        <div class="factor-direction-grid">
          <div v-for="item in layerResult.factorDirectionAudits" :key="item.factorCode" class="factor-direction-item">
            <div><strong>{{ item.factorName }}</strong><a-tag :color="factorDiagnosticColor(item.diagnosticStatus || item.status)">{{ factorDiagnosticLabel(item.diagnosticStatus || item.status) }}</a-tag></div>
            <span>正向 {{ item.positiveHorizonCount || 0 }}/{{ item.evidenceHorizonCount || 0 }} · 负向 {{ item.negativeHorizonCount || 0 }} · 近期负窗 {{ item.recentNegativeWindowCount || 0 }}/{{ item.recentWindowCount || 0 }}</span>
            <span>近60日 RankIC {{ metricNumber(item.recentRankIcMean) }}（{{ factorWindowDirectionLabel(item.recentDirection) }}） · 长期252日 {{ metricNumber(item.longTermRankIcMean) }}（{{ factorWindowDirectionLabel(item.longTermDirection) }}）</span>
            <span>长短期一致性：{{ factorDirectionConsistencyLabel(item.directionConsistency) }}</span>
            <span>升权资格：{{ item.weightIncreaseAllowed ? '可进入样本外验证' : '未开放' }}</span>
            <span>简单反向扣费通过 {{ item.reversalQualifiedHorizonCount || 0 }}/{{ item.reversalEvaluatedHorizonCount || 0 }} 个周期</span>
            <div v-if="factorDistribution(item.factorCode)" class="factor-distribution-line">
              <span>覆盖 {{ pctText(factorDistribution(item.factorCode).coveragePct) }} · P05/P50/P95 {{ metricNumber(factorDistribution(item.factorCode).p05ScorePct) }}/{{ metricNumber(factorDistribution(item.factorCode).medianScorePct) }}/{{ metricNumber(factorDistribution(item.factorCode).p95ScorePct) }} · 边界 {{ pctText(factorDistribution(item.factorCode).boundaryRatePct) }}</span>
              <a-tag :color="factorDistributionColor(factorDistribution(item.factorCode).status)">{{ factorDistributionLabel(factorDistribution(item.factorCode).status) }}</a-tag>
            </div>
            <small>{{ item.conclusion }}</small>
            <small v-if="item.reversalConclusion">{{ item.reversalConclusion }}</small>
            <small v-if="factorDistribution(item.factorCode)?.conclusion">{{ factorDistribution(item.factorCode).conclusion }}</small>
          </div>
        </div>
      </section>
      <div v-if="activeHorizonResult" class="horizon-context">
        <strong>T+{{ activeHorizonResult.holdingDays }} 日横截面结果</strong>
        <span>{{ activeHorizonResult.returnMetricName || '未来相对收益' }}；{{ benchmarkStatusText(activeHorizonResult) }}</span>
      </div>
      <div v-if="activeFactorItems.length" class="factor-layer-list">
        <article v-for="item in activeFactorItems" :key="item.factorCode" class="factor-layer-card">
          <header>
            <div><strong>{{ item.factorName }}</strong><small>{{ item.factorCode }} · {{ item.validDateCount || 0 }}日 / {{ item.observationCount }}条</small></div>
            <a-tag :color="Number(effectiveSpread(item) || 0) > 0 ? 'green' : 'orange'">净高低差 {{ signedPct(effectiveSpread(item)) }}</a-tag>
          </header>
          <p>{{ item.conclusion }}</p>
          <div class="factor-ic-metrics">
            <div><span>毛高低差</span><strong>{{ signedPct(item.spreadPct) }}</strong></div>
            <div><span>RankIC</span><strong :class="{ positive: Number(item.rankIcMean || 0) > 0, negative: Number(item.rankIcMean || 0) < 0 }">{{ metricNumber(item.rankIcMean) }}</strong></div>
            <div><span>ICIR</span><strong>{{ metricNumber(item.icir) }}</strong></div>
            <div><span>正 IC 比例</span><strong>{{ pctText(item.positiveIcRatePct) }}</strong></div>
            <div><span>分层单调性</span><strong>{{ pctText(item.monotonicityPct) }}</strong></div>
          </div>
          <div v-if="item.rankIcWindows?.length" class="rank-ic-windows">
            <span v-for="window in item.rankIcWindows" :key="window.windowDays">近{{ window.windowDays }}日 <b>{{ metricNumber(window.rankIcMean) }}</b><small>({{ window.validDateCount }}日)</small></span>
          </div>
          <div class="layer-buckets">
            <div v-for="bucket in item.layers" :key="bucket.layerNo" class="layer-bucket">
              <span>{{ bucket.layerName }}</span>
              <strong :class="{ positive: Number(bucket.avgRelativeReturnPct || 0) > 0, negative: Number(bucket.avgRelativeReturnPct || 0) < 0 }">{{ signedPct(bucket.avgRelativeReturnPct) }}</strong>
              <small>原始 {{ signedPct(bucket.avgForwardReturnPct) }}</small>
              <small>均分 {{ bucket.avgScore ?? '--' }} · {{ bucket.sampleCount }}条</small>
            </div>
          </div>
        </article>
      </div>
      <section
        v-if="layerResult && ['ALL', 'STOCK'].includes(layerResult.securityType)"
        class="fundamental-segment-block"
      >
        <header>
          <div>
            <strong>基本面分口径验证</strong>
            <span>保留总基本面因子，同时单独检验金融行业与普通企业，诊断结果不作为额外权重重复计分。</span>
          </div>
          <a-tag color="blue">T+{{ activeHorizonResult?.holdingDays || layerResult.holdingDays }} 日</a-tag>
        </header>
        <a-empty
          v-if="!activeFundamentalSegments.length"
          description="当前周期没有足够的分口径基本面样本；先补齐财务数据后重新验证"
        />
        <div v-else class="fundamental-segment-list">
          <article v-for="item in activeFundamentalSegments" :key="item.factorCode">
            <div class="fundamental-segment-title">
              <div>
                <strong>{{ item.factorName }}</strong>
                <small>{{ fundamentalSegmentDescription(item.factorCode) }}</small>
              </div>
              <a-tag :color="Number(effectiveSpread(item) || 0) > 0 ? 'green' : 'orange'">
                {{ item.validDateCount || 0 }} 日 / {{ item.observationCount || 0 }} 条
              </a-tag>
            </div>
            <div class="fundamental-segment-metrics">
              <span><em>净高低差</em><b :class="{ positive: Number(effectiveSpread(item) || 0) > 0, negative: Number(effectiveSpread(item) || 0) <= 0 }">{{ signedPct(effectiveSpread(item)) }}</b></span>
              <span><em>RankIC</em><b :class="{ positive: Number(item.rankIcMean || 0) > 0, negative: Number(item.rankIcMean || 0) < 0 }">{{ metricNumber(item.rankIcMean) }}</b></span>
              <span><em>ICIR</em><b>{{ metricNumber(item.icir) }}</b></span>
              <span><em>正 IC</em><b>{{ pctText(item.positiveIcRatePct) }}</b></span>
            </div>
            <p>{{ item.conclusion }}</p>
          </article>
        </div>
      </section>
      <section class="market-cap-backfill-block">
        <header class="market-cap-backfill-header">
          <div>
            <h3>评分日市值覆盖</h3>
            <p>只使用未复权收盘价与当日已生效股本；全市场任务必须手动启动，不随日 K 同步自动运行。</p>
          </div>
          <div class="market-cap-actions">
            <a-input-number v-model:value="marketCapCount" :min="60" :max="5000" :step="100" :disabled="marketCapStatus.running" />
            <a-button type="primary" :loading="marketCapActionLoading" :disabled="marketCapStatus.running || marketCapStatus.canResume" @click="startMarketCapBackfill">启动回填</a-button>
            <a-button :disabled="!marketCapStatus.running" @click="pauseMarketCapBackfill">暂停</a-button>
            <a-button :disabled="!marketCapStatus.canResume" @click="resumeMarketCapBackfill">继续</a-button>
            <a-button :disabled="!marketCapStatus.canRetry" @click="retryMarketCapBackfill">重试失败</a-button>
            <a-button
              :loading="marketCapStatusLoading || marketCapStatus.coverage?.calculating"
              :disabled="marketCapStatus.coverage?.calculating"
              @click="loadMarketCapStatus(true)"
            ><ReloadOutlined />{{ marketCapStatus.coverage?.calculating ? '统计中' : '刷新' }}</a-button>
          </div>
        </header>
        <a-alert
          :type="marketCapStatus.coverage?.tableReady === false ? 'warning' : marketCapStatus.retryableFailureCount > 0 ? 'error' : marketCapStatus.skippedCount > 0 ? 'warning' : 'info'"
          show-icon
          :message="marketCapStatus.message || marketCapStatus.coverage?.message || '尚未读取市值覆盖状态'"
          :description="marketCapStatus.coverage?.message"
        />
        <div class="market-cap-summary">
          <span>
            <em>本次回填任务</em>
            <b v-if="marketCapStatus.totalCount">{{ marketCapStatus.processedCount || 0 }}/{{ marketCapStatus.totalCount }}（{{ marketCapStatus.progressPct || 0 }}%）</b>
            <b v-else>本次服务启动后未运行</b>
          </span>
          <span><em>成功 / 可重试 / 跳过</em><b>{{ marketCapStatus.successCount || 0 }} / {{ marketCapStatus.retryableFailureCount || 0 }} / {{ marketCapStatus.skippedCount || 0 }}</b></span>
          <span><em>全市场真实覆盖</em><b>{{ marketCapStatus.coverage?.coveragePct ?? 0 }}%</b></span>
          <span><em>支持范围覆盖</em><b>{{ marketCapStatus.coverage?.supportedCoveragePct ?? 0 }}%</b></span>
          <span><em>全市场覆盖股票</em><b>{{ marketCapStatus.coverage?.coveredSecurityCount || 0 }}/{{ marketCapStatus.coverage?.requiredSecurityCount || 0 }}</b></span>
          <span><em>支持范围覆盖股票</em><b>{{ marketCapStatus.coverage?.supportedCoveredSecurityCount || 0 }}/{{ marketCapStatus.coverage?.supportedRequiredSecurityCount || 0 }}</b></span>
          <span><em>最新业务日</em><b>{{ marketCapStatus.coverage?.latestBusinessDate || '--' }}</b></span>
          <span><em>当前标的</em><b>{{ marketCapStatus.currentSymbol || '--' }}</b></span>
        </div>
        <div v-if="marketCapStatus.recentFailures?.length" class="market-cap-failures">
          <strong>最近可重试失败</strong><span v-for="item in marketCapStatus.recentFailures" :key="item">{{ item }}</span>
        </div>
        <div v-if="marketCapStatus.recentSkips?.length" class="market-cap-failures market-cap-skips">
          <strong>最近不可重试跳过</strong><span v-for="item in marketCapStatus.recentSkips" :key="item">{{ item }}</span>
        </div>
      </section>
      <div v-if="layerResult?.groupStabilities?.length" class="group-stability-block">
        <h3>分组稳定性</h3>
        <p>按市场环境、行业、风格、评分日流通市值和成交额流动性观察综合评分是否在不同样本里都有效。市值只接受 T 日未复权收盘价乘以当日已生效流通股本，成交额不再冒充市值。</p>
        <div class="group-stability-list">
          <div v-for="item in layerResult.groupStabilities" :key="`${item.dimensionType}-${item.groupCode}`" class="group-stability-item">
            <div class="group-stability-title">
              <a-tag :color="groupDimensionColor(item.dimensionType)">{{ item.dimensionName }}</a-tag>
              <strong>{{ item.groupName }}</strong>
            </div>
            <div class="group-stability-metrics">
              <span>样本 {{ item.observationCount || 0 }}</span>
              <span>高低差 <b :class="{ positive: Number(item.spreadPct || 0) > 0, negative: Number(item.spreadPct || 0) <= 0 }">{{ signedPct(item.spreadPct) }}</b></span>
              <span>高{{ signedPct(item.topLayerReturnPct) }} / 低{{ signedPct(item.bottomLayerReturnPct) }}</span>
            </div>
            <small>{{ item.conclusion }}</small>
          </div>
        </div>
      </div>
      <div v-if="layerResult?.factorGroupStabilities?.length" class="group-stability-block">
        <div class="factor-group-header">
          <div><h3>逐因子分组诊断</h3><p>检查单个因子是否只在特定行业、风格、成交额区间或标的类型有效；仅作研究诊断，不自动调整权重。</p></div>
          <a-radio-group v-model:value="selectedGroupFactor" button-style="solid" size="small">
            <a-radio-button v-for="factor in factorGroupOptions" :key="factor.value" :value="factor.value">{{ factor.label }}</a-radio-button>
          </a-radio-group>
        </div>
        <a-alert type="info" show-icon message="评分日市值与成交额流动性已分开：市值证据缺失时明确归入“市值未知”，不会使用实时市值或当前股本倒灌历史。" />
        <div class="group-stability-list factor-group-list">
          <div v-for="item in activeFactorGroupItems" :key="`${item.factorCode}-${item.dimensionType}-${item.groupCode}`" class="group-stability-item">
            <div class="group-stability-title">
              <a-tag :color="groupDimensionColor(item.dimensionType)">{{ item.dimensionName }}</a-tag>
              <strong>{{ item.groupName }}</strong>
            </div>
            <div class="group-stability-metrics">
              <span>样本 {{ item.observationCount || 0 }}</span>
              <span>高低差 <b :class="{ positive: Number(item.spreadPct || 0) > 0, negative: Number(item.spreadPct || 0) <= 0 }">{{ signedPct(item.spreadPct) }}</b></span>
              <span>高{{ signedPct(item.topLayerReturnPct) }} / 低{{ signedPct(item.bottomLayerReturnPct) }}</span>
            </div>
            <small>{{ item.conclusion }}</small>
          </div>
        </div>
      </div>
      <section v-if="layerResult?.walkForwardValidation?.factorAblations?.length" class="factor-ablation-block">
        <header>
          <div><h3>逐因子消融实验</h3><p>仅使用最终固定留出区之前的开发数据，逐个移除因子并归一剩余权重；结果只用于研究，不会自动调权。</p></div>
          <a-tag color="blue">完整六因子基线对照</a-tag>
        </header>
        <div class="factor-ablation-grid">
          <article v-for="item in layerResult.walkForwardValidation.factorAblations" :key="item.factorCode">
            <header><strong>移除{{ item.factorName }}</strong><a-tag :color="factorAblationColor(item.status)">{{ factorAblationLabel(item.status) }}</a-tag></header>
            <span>{{ item.evaluationStartDate || '--' }} 至 {{ item.evaluationEndDate || '--' }} · {{ item.validDateCount || 0 }}日 · 原权重{{ item.removedWeight || 0 }}</span>
            <div><span>净高低差</span><b>{{ signedPct(item.baselineNetSpreadPct) }} → {{ signedPct(item.ablationNetSpreadPct) }}</b></div>
            <div><span>Top-10净超额</span><b>{{ signedPct(item.baselineNetTopKReturnPct) }} → {{ signedPct(item.ablationNetTopKReturnPct) }}</b></div>
            <div><span>RankIC</span><b>{{ metricNumber(item.baselineRankIc) }} → {{ metricNumber(item.ablationRankIc) }}</b></div>
            <div><span>回撤 / 换手</span><b>{{ signedPct(item.baselineMaxDrawdownPct) }} / {{ pctText(item.baselineTurnoverPct) }} → {{ signedPct(item.ablationMaxDrawdownPct) }} / {{ pctText(item.ablationTurnoverPct) }}</b></div>
            <div><span>行业集中度</span><b>{{ pctText(item.baselineIndustryConcentrationPct) }} → {{ pctText(item.ablationIndustryConcentrationPct) }}</b></div>
            <div><span>排名稳定性</span><b>Top-10重合 {{ pctText(item.topKOverlapPct) }} · 目标变化 {{ metricNumber(item.objectiveDelta) }}</b></div>
            <small>{{ item.conclusion }}</small>
          </article>
        </div>
      </section>
      <div v-if="layerResult?.parameterSensitivities?.length" class="parameter-sensitivity-block">
        <h3>参数敏感性</h3>
        <p>复用主验证的历史准入、评分日行业、缩尾和往返成本，小幅扰动持有天数、分层数和样本规模，检查净高低差是否仍然同向。</p>
        <div class="parameter-sensitivity-list">
          <div v-for="item in layerResult.parameterSensitivities" :key="item.scenarioCode" class="parameter-sensitivity-item">
            <div class="parameter-sensitivity-title">
              <strong>{{ item.scenarioName }}</strong>
              <a-tag :color="item.stableFlag ? 'green' : 'orange'">{{ item.stableFlag ? '稳定' : '敏感/观察' }}</a-tag>
            </div>
            <div class="parameter-sensitivity-metrics">
              <span>T+{{ item.holdingDays }} · {{ item.layerCount }}层 · 样本{{ item.sampleLimit }}</span>
              <span>净高低差 <b :class="{ positive: Number(item.spreadPct || 0) > 0, negative: Number(item.spreadPct || 0) <= 0 }">{{ signedPct(item.spreadPct) }}</b></span>
              <span>较当前 <b>{{ signedPct(item.deltaFromBasePct) }}</b> · {{ item.observationCount || 0 }}条</span>
            </div>
            <small>{{ item.conclusion }}</small>
          </div>
        </div>
      </div>
      <section v-if="layerResult?.technicalChallengerValidation" class="challenger-block">
        <header class="walk-forward-header">
          <div>
            <h3>连续值技术挑战者</h3>
            <p>{{ layerResult.technicalChallengerValidation.methodVersion }} · 研究隔离，不改变当前生产评分</p>
          </div>
          <a-tag :color="walkForwardColor(layerResult.technicalChallengerValidation.conclusion)">
            {{ layerResult.technicalChallengerValidation.conclusionLabel || '待判断' }}
          </a-tag>
        </header>
        <div class="walk-forward-protocol">
          <span>可评估候选 <strong>{{ layerResult.technicalChallengerValidation.evaluatedCandidateCount ?? layerResult.technicalChallengerValidation.candidateCount ?? 0 }}/{{ layerResult.technicalChallengerValidation.candidateCount || 0 }}组</strong></span>
          <span>组合配置 <strong>{{ layerResult.technicalChallengerValidation.evaluatedPortfolioConfigurationCount || 0 }}/{{ layerResult.technicalChallengerValidation.portfolioConfigurationCount || 0 }}组</strong></span>
          <span>最低评分覆盖 <strong>{{ pctText(layerResult.technicalChallengerValidation.minimumCandidateCoveragePct) }}</strong></span>
          <span>训练 <strong>{{ layerResult.technicalChallengerValidation.trainingTradingDays || 0 }}日</strong></span>
          <span>标签隔离 <strong>{{ layerResult.technicalChallengerValidation.labelEmbargoTradingDays || 0 }}日</strong></span>
          <span>样本外 <strong>{{ layerResult.technicalChallengerValidation.validationTradingDays || 0 }}日</strong></span>
          <span>逐窗通过 <strong>{{ layerResult.technicalChallengerValidation.qualifiedWindowCount || 0 }}/{{ layerResult.technicalChallengerValidation.completedWindowCount || 0 }}</strong></span>
          <span>冻结挑战者 <strong>{{ layerResult.technicalChallengerValidation.selectedCandidateName || '--' }} · Top-{{ layerResult.technicalChallengerValidation.selectedTopKCount || 10 }} · {{ layerResult.technicalChallengerValidation.selectedConfidenceGateName || '全部日期' }}</strong></span>
          <span>证据校验 <strong>{{ layerResult.evidenceChecksum ? 'SHA-256 已固化' : '旧批次未固化' }}</strong></span>
        </div>
        <div v-if="layerResult.technicalChallengerValidation.partitionAudit" class="challenger-partition-audit">
          <div>
            <span>开发与选型区</span>
            <strong>{{ layerResult.technicalChallengerValidation.partitionAudit.developmentStartDate || '--' }} 至 {{ layerResult.technicalChallengerValidation.partitionAudit.developmentEndDate || '--' }}</strong>
            <small>{{ layerResult.technicalChallengerValidation.partitionAudit.developmentTradingDays || 0 }}日 · {{ layerResult.technicalChallengerValidation.partitionAudit.rollingWindowCount || 0 }}个滚动窗</small>
          </div>
          <div>
            <span>最终标签隔离区</span>
            <strong>{{ layerResult.technicalChallengerValidation.partitionAudit.finalEmbargoStartDate || '--' }} 至 {{ layerResult.technicalChallengerValidation.partitionAudit.finalEmbargoEndDate || '--' }}</strong>
            <small>{{ layerResult.technicalChallengerValidation.partitionAudit.finalEmbargoTradingDays || 0 }}日 · 不参与选型</small>
          </div>
          <div>
            <span>固定留出区</span>
            <strong>{{ layerResult.technicalChallengerValidation.partitionAudit.fixedHoldoutStartDate || '--' }} 至 {{ layerResult.technicalChallengerValidation.partitionAudit.fixedHoldoutEndDate || '--' }}</strong>
            <small>{{ layerResult.technicalChallengerValidation.partitionAudit.fixedHoldoutTradingDays || 0 }}日 · {{ layerResult.technicalChallengerValidation.partitionAudit.holdoutExcludedFromSelection ? '完全隔离' : '数据不足' }}</small>
          </div>
          <a-tag :color="layerResult.technicalChallengerValidation.partitionAudit.status === 'BOUND' ? 'green' : 'orange'">
            {{ layerResult.technicalChallengerValidation.partitionAudit.status === 'BOUND' ? '分区已绑定' : '分区未完整' }}
          </a-tag>
        </div>
        <a-alert
          v-if="layerResult.technicalChallengerValidation.unavailableCandidateNames?.length"
          class="walk-forward-alert"
          type="error"
          show-icon
          :message="`候选评分不完整：${layerResult.technicalChallengerValidation.unavailableCandidateNames.join('、')}`"
        />
        <div v-if="layerResult.technicalChallengerValidation.fixedHoldout" class="challenger-holdout">
          <div class="challenger-holdout-title">
            <strong>126日固定留出</strong>
            <span>{{ layerResult.technicalChallengerValidation.fixedHoldout.holdoutStartDate || '--' }} 至 {{ layerResult.technicalChallengerValidation.fixedHoldout.holdoutEndDate || '--' }}</span>
            <span>开发区合格配置 {{ layerResult.technicalChallengerValidation.fixedHoldout.developmentQualifiedCandidateCount || 0 }}组 · 冻结 {{ layerResult.technicalChallengerValidation.fixedHoldout.selectedCandidateName || '--' }} Top-{{ layerResult.technicalChallengerValidation.fixedHoldout.selectedTopKCount || 10 }} / 行业上限{{ layerResult.technicalChallengerValidation.fixedHoldout.selectedTopKIndustryCap || 2 }}只 / {{ layerResult.technicalChallengerValidation.fixedHoldout.selectedConfidenceGateName || '全部日期' }}</span>
            <a-tag :color="layerResult.technicalChallengerValidation.fixedHoldout.qualified ? 'green' : 'red'">
              {{ layerResult.technicalChallengerValidation.fixedHoldout.qualified ? '全部周期通过' : '未通过' }}
            </a-tag>
          </div>
          <div class="challenger-segments">
            <div v-for="item in layerResult.technicalChallengerValidation.fixedHoldout.horizonResults || []" :key="item.dimensionCode">
              <strong>{{ item.dimensionName }}</strong>
              <span>净差 {{ signedPct(item.netSpreadPct) }}</span>
              <span>Top-{{ item.topKCount || 10 }} {{ signedPct(item.netTopKReturnPct) }}</span>
              <span>IC {{ metricNumber(item.rankIc) }}</span>
              <a-tag :color="item.qualified ? 'green' : 'red'">{{ item.qualified ? '通过' : '失败' }}</a-tag>
            </div>
          </div>
          <div class="challenger-regimes">
            <span v-for="item in layerResult.technicalChallengerValidation.fixedHoldout.marketRegimeResults || []" :key="item.dimensionCode">
              {{ item.dimensionName }} <b :class="{ positive: item.qualified, negative: !item.qualified }">{{ item.qualified ? '通过' : '观察' }}</b>
              · {{ item.validDateCount || 0 }}日 · IC {{ metricNumber(item.rankIc) }}
            </span>
          </div>
          <div v-if="layerResult.technicalChallengerValidation.fixedHoldoutComparison" class="champion-comparison">
            <div class="champion-comparison-title">
              <strong>冠军 / 挑战者同期排名对照</strong>
              <a-tag :color="layerResult.technicalChallengerValidation.fixedHoldoutComparison.status === 'AVAILABLE' ? 'blue' : 'orange'">
                {{ layerResult.technicalChallengerValidation.fixedHoldoutComparison.status === 'AVAILABLE' ? '可对照' : '证据不足' }}
              </a-tag>
            </div>
            <div class="champion-comparison-metrics">
              <span>同日样本 <b>{{ layerResult.technicalChallengerValidation.fixedHoldoutComparison.comparableDateCount || 0 }}日</b></span>
              <span>Top-{{ layerResult.technicalChallengerValidation.fixedHoldoutComparison.topKCount || 10 }}重合 <b>{{ pctText(layerResult.technicalChallengerValidation.fixedHoldoutComparison.averageTopKOverlapPct) }}</b></span>
              <span>排名相关 <b>{{ metricNumber(layerResult.technicalChallengerValidation.fixedHoldoutComparison.averageRankCorrelation) }}</b></span>
              <span>行业分布距离 <b>{{ pctText(layerResult.technicalChallengerValidation.fixedHoldoutComparison.averageIndustryDistributionDistancePct) }}</b></span>
              <span>冠军行业数 <b>{{ metricNumber(layerResult.technicalChallengerValidation.fixedHoldoutComparison.averageChampionIndustryCount) }}</b></span>
              <span>挑战者行业数 <b>{{ metricNumber(layerResult.technicalChallengerValidation.fixedHoldoutComparison.averageChallengerIndustryCount) }}</b></span>
            </div>
            <div class="champion-comparison-horizons">
              <article
                v-for="item in layerResult.technicalChallengerValidation.fixedHoldoutComparison.horizonResults || []"
                :key="item.holdingDays"
              >
                <strong>T+{{ item.holdingDays }}</strong>
                <span>净Top-N：冠军 {{ signedPct(item.championNetTopKReturnPct) }} / 挑战者 {{ signedPct(item.challengerNetTopKReturnPct) }} / 差值 {{ signedPct(item.netTopKReturnDifferencePct) }}</span>
                <span>换手：冠军 {{ pctText(item.championTurnoverPct) }} / 挑战者 {{ pctText(item.challengerTurnoverPct) }}</span>
                <span>最大回撤：冠军 {{ signedPct(item.championMaxDrawdownPct) }} / 挑战者 {{ signedPct(item.challengerMaxDrawdownPct) }}</span>
                <span>行业集中度：冠军 {{ pctText(item.championIndustryConcentrationPct) }} / 挑战者 {{ pctText(item.challengerIndustryConcentrationPct) }}</span>
              </article>
            </div>
            <small>{{ layerResult.technicalChallengerValidation.fixedHoldoutComparison.note }}</small>
          </div>
          <details
            v-if="layerResult.technicalChallengerValidation.fixedHoldout.confidenceGateAudits?.length"
            class="challenger-candidate-audit"
          >
            <summary>查看推荐日期置信门禁审计（{{ layerResult.technicalChallengerValidation.fixedHoldout.confidenceGateAudits.length }}档）</summary>
            <div>
              <article
                v-for="gate in layerResult.technicalChallengerValidation.fixedHoldout.confidenceGateAudits"
                :key="gate.gateCode"
                :class="{ selected: gate.gateCode === layerResult.technicalChallengerValidation.fixedHoldout.selectedConfidenceGateCode }"
              >
                <b>{{ gate.gateName }}</b>
                <em>实际保留 {{ gate.retainedDateCount || 0 }}/{{ gate.availableDateCount || 0 }}日 · {{ pctText(gate.retainedDatePct) }}</em>
                <small>冻结阈值 {{ gate.confidenceThreshold ?? '不限制' }} · 全区间 {{ gate.qualifiedHorizonCount || 0 }}/3周期</small>
                <small>稳定性 {{ gate.qualifiedStabilitySliceCount || 0 }}/3段 · {{ gate.stabilityQualifiedHorizonCount || 0 }}/{{ gate.stabilityTotalHorizonCount || 9 }}周期</small>
                <small v-for="horizon in gate.horizonResults || []" :key="horizon.dimensionCode">
                  {{ horizon.dimensionName }} 有效{{ horizon.validDateCount || 0 }}日 · 净差 {{ signedPct(horizon.netSpreadPct) }} · Top-{{ horizon.topKCount || 10 }} {{ signedPct(horizon.netTopKReturnPct) }} · IC {{ metricNumber(horizon.rankIc) }}
                </small>
              </article>
            </div>
          </details>
          <details
            v-if="layerResult.technicalChallengerValidation.fixedHoldout.developmentCandidateAudits?.length"
            class="challenger-candidate-audit"
          >
            <summary>查看开发区全部公式与组合宽度审计（{{ layerResult.technicalChallengerValidation.fixedHoldout.developmentCandidateAudits.length }}组）</summary>
            <div>
              <article
                v-for="audit in layerResult.technicalChallengerValidation.fixedHoldout.developmentCandidateAudits"
                :key="`${audit.candidateCode}-${audit.topKCount}`"
                :class="{ selected: audit.candidateCode === layerResult.technicalChallengerValidation.fixedHoldout.selectedCandidateCode && audit.topKCount === layerResult.technicalChallengerValidation.fixedHoldout.selectedTopKCount }"
              >
                <b>{{ audit.candidateName }} · Top-{{ audit.topKCount || 10 }} / 行业上限{{ audit.topKIndustryCap || 2 }}只</b>
                <em>{{ audit.fullRangeQualified ? '全区间3/3' : `全区间${audit.qualifiedHorizonCount || 0}/3` }} · 稳定性 {{ audit.qualifiedStabilitySliceCount || 0 }}/{{ audit.stabilitySliceCount || 3 }}段</em>
                <small>最弱目标 {{ metricNumber(audit.robustObjective) }}</small>
                <small>子区间 {{ audit.stabilityQualifiedHorizonCount || 0 }}/{{ audit.stabilityTotalHorizonCount || 9 }}周期 · 最弱目标 {{ metricNumber(audit.stabilityRobustObjective) }}</small>
                <small v-for="horizon in audit.horizonResults || []" :key="horizon.dimensionCode">
                  {{ horizon.dimensionName }} 净差 {{ signedPct(horizon.netSpreadPct) }} · Top-{{ horizon.topKCount || audit.topKCount || 10 }} {{ signedPct(horizon.netTopKReturnPct) }} · IC {{ metricNumber(horizon.rankIc) }} · 换手 {{ pctText(horizon.turnoverPct) }}
                </small>
                <details v-if="audit.stabilitySlices?.length" class="candidate-stability-detail">
                  <summary>查看3段训练明细</summary>
                  <div v-for="slice in audit.stabilitySlices" :key="slice.sequenceNo">
                    <b>第{{ slice.sequenceNo }}段 · {{ slice.startDate }} 至 {{ slice.endDate }}</b>
                    <em>{{ slice.qualifiedHorizonCount || 0 }}/{{ slice.totalHorizonCount || 3 }}周期 · 最弱目标 {{ metricNumber(slice.robustObjective) }}</em>
                    <small v-for="horizon in slice.horizonResults || []" :key="horizon.dimensionCode">
                      T+{{ horizon.holdingDays }} 净差 {{ signedPct(horizon.netSpreadPct) }} · Top-{{ horizon.topKCount || audit.topKCount || 10 }} {{ signedPct(horizon.netTopKReturnPct) }} · IC {{ metricNumber(horizon.rankIc) }} · {{ horizon.qualified ? '通过' : (horizon.failureReasons || []).join('；') }}
                    </small>
                  </div>
                </details>
              </article>
            </div>
          </details>
        </div>
        <div v-if="layerResult.technicalChallengerValidation.windows?.length" class="challenger-windows">
          <div v-for="item in layerResult.technicalChallengerValidation.windows" :key="item.sequenceNo">
            <span>#{{ item.sequenceNo }} {{ item.validationStartDate }} 至 {{ item.validationEndDate }}</span>
            <strong>{{ item.selectedCandidateName }} · Top-{{ item.selectedTopKCount || 10 }} / 行业上限{{ item.selectedTopKIndustryCap || 2 }}只 · {{ item.selectedConfidenceGateName || '全部日期' }}</strong>
            <div class="challenger-window-horizons">
              <span>基础训练合格配置 {{ item.trainingQualifiedCandidateCount || 0 }}组 · 门禁实际保留 {{ pctText(item.selectedConfidenceRetainedDatePct) }} · 阈值 {{ item.selectedConfidenceThreshold ?? '不限制' }} · 全区间 {{ item.selectedTrainingQualifiedHorizonCount || 0 }}/3 · 稳定性 {{ item.selectedTrainingQualifiedStabilitySliceCount || 0 }}/{{ item.selectedTrainingStabilitySliceCount || 3 }}段</span>
              <span v-for="horizon in item.horizonResults || []" :key="horizon.dimensionCode">
                {{ horizon.dimensionName }} · 净差 {{ signedPct(horizon.netSpreadPct) }} · Top-{{ horizon.topKCount || item.selectedTopKCount || 10 }} {{ signedPct(horizon.netTopKReturnPct) }} · IC {{ metricNumber(horizon.rankIc) }}
              </span>
              <span v-if="!item.horizonResults?.length">T+5 · 净差 {{ signedPct(item.validationNetSpreadPct) }} · Top-{{ item.selectedTopKCount || 10 }} {{ signedPct(item.validationNetTopKReturnPct) }} · IC {{ metricNumber(item.validationRankIc) }}</span>
            </div>
            <a-tag :color="item.qualified ? 'green' : 'red'">{{ item.qualified ? '通过' : '失败' }}</a-tag>
          </div>
        </div>
        <a-alert class="walk-forward-alert" :type="layerResult.technicalChallengerValidation.conclusion === 'READY_FOR_FORWARD' ? 'success' : 'warning'" show-icon :message="layerResult.technicalChallengerValidation.note" />
      </section>
      <section v-if="layerResult?.walkForwardValidation" class="walk-forward-block">
        <header class="walk-forward-header">
          <div>
            <h3>严格 Walk-forward 样本外验证</h3>
            <p>训练窗只使用样本外开始前已知标签；中间保留最大预测周期隔离带，训练选出的权重冻结后再评价样本外。</p>
          </div>
          <a-tag :color="walkForwardColor(layerResult.walkForwardValidation.conclusion)">{{ layerResult.walkForwardValidation.conclusionLabel || '待判断' }}</a-tag>
        </header>
        <div class="walk-forward-protocol">
          <span>训练 <strong>{{ layerResult.walkForwardValidation.trainingTradingDays }}日</strong></span>
          <span>标签隔离 <strong>{{ layerResult.walkForwardValidation.labelEmbargoTradingDays }}日</strong></span>
          <span>样本外 <strong>{{ layerResult.walkForwardValidation.validationTradingDays }}日</strong></span>
          <span>滚动 <strong>{{ layerResult.walkForwardValidation.stepTradingDays }}日</strong></span>
          <span>搜索 <strong>{{ layerResult.walkForwardValidation.weightSearchEnabled === false ? '当前基线（冻结）' : '有界粗搜 + 局部细搜' }}</strong></span>
          <span>粗搜 <strong>{{ layerResult.walkForwardValidation.coarseCandidateCount || 0 }}组</strong></span>
          <span>细搜 <strong>{{ layerResult.walkForwardValidation.fineCandidateCount || 0 }}组</strong></span>
          <span>单项最大偏移 <strong>{{ layerResult.walkForwardValidation.maximumWeightDrift || 0 }}点</strong></span>
        </div>
        <a-alert
          v-if="layerResult.walkForwardValidation.weightSearchEnabled === false"
          class="walk-forward-alert"
          type="warning"
          show-icon
          message="多因子权重搜索已冻结"
          :description="layerResult.walkForwardValidation.weightSearchNote"
        />
        <div
          v-if="layerResult.walkForwardValidation.fixedHoldoutValidation"
          class="fixed-holdout"
          :class="{ passed: layerResult.walkForwardValidation.fixedHoldoutValidation.qualified }"
        >
          <header>
            <div>
              <strong>最后 126 个有效评分日固定留出验收</strong>
              <span>
                开发区截至 {{ layerResult.walkForwardValidation.fixedHoldoutValidation.developmentEndDate || '--' }}
                · 隔离 {{ layerResult.walkForwardValidation.fixedHoldoutValidation.embargoStartDate || '--' }} 至
                {{ layerResult.walkForwardValidation.fixedHoldoutValidation.embargoEndDate || '--' }}
                · 留出 {{ layerResult.walkForwardValidation.fixedHoldoutValidation.holdoutStartDate || '--' }} 至
                {{ layerResult.walkForwardValidation.fixedHoldoutValidation.holdoutEndDate || '--' }}
              </span>
            </div>
            <a-tag :color="fixedHoldoutColor(layerResult.walkForwardValidation.fixedHoldoutValidation)">
              {{ layerResult.walkForwardValidation.fixedHoldoutValidation.statusLabel || '待验收' }}
            </a-tag>
          </header>
          <div class="fixed-holdout-metrics">
            <span><em>留出日期</em><b>{{ layerResult.walkForwardValidation.fixedHoldoutValidation.actualTradingDays || 0 }}/{{ layerResult.walkForwardValidation.fixedHoldoutValidation.requiredTradingDays || 126 }}</b></span>
            <span><em>有效横截面</em><b>{{ layerResult.walkForwardValidation.fixedHoldoutValidation.holdoutValidDateCount || 0 }}日</b></span>
            <span><em>主周期净高低差</em><b :class="{ positive: Number(layerResult.walkForwardValidation.fixedHoldoutValidation.holdoutNetSpreadPct || 0) > 0, negative: Number(layerResult.walkForwardValidation.fixedHoldoutValidation.holdoutNetSpreadPct || 0) <= 0 }">{{ signedPct(layerResult.walkForwardValidation.fixedHoldoutValidation.holdoutNetSpreadPct) }}</b></span>
            <span><em>主周期Top-10净超额</em><b :class="{ positive: Number(layerResult.walkForwardValidation.fixedHoldoutValidation.holdoutNetTopKReturnPct || 0) > 0, negative: Number(layerResult.walkForwardValidation.fixedHoldoutValidation.holdoutNetTopKReturnPct || 0) <= 0 }">{{ signedPct(layerResult.walkForwardValidation.fixedHoldoutValidation.holdoutNetTopKReturnPct) }}</b></span>
            <span><em>RankIC</em><b>{{ metricNumber(layerResult.walkForwardValidation.fixedHoldoutValidation.holdoutRankIc) }}</b></span>
            <span><em>换手</em><b>{{ pctText(layerResult.walkForwardValidation.fixedHoldoutValidation.holdoutTurnoverPct) }}</b></span>
            <span><em>最大回撤</em><b>{{ signedPct(layerResult.walkForwardValidation.fixedHoldoutValidation.holdoutMaxDrawdownPct) }}</b></span>
            <span><em>行业集中</em><b>{{ pctText(layerResult.walkForwardValidation.fixedHoldoutValidation.holdoutIndustryConcentrationPct) }}</b></span>
          </div>
          <div v-if="(layerResult.walkForwardValidation.fixedHoldoutValidation.horizonResults || []).length" class="fixed-holdout-horizons">
            <div v-for="item in layerResult.walkForwardValidation.fixedHoldoutValidation.horizonResults" :key="item.holdingDays" class="fixed-holdout-horizon">
              <strong>T+{{ item.holdingDays }}</strong>
              <span><em>净高低差</em><b :class="{ positive: Number(item.netSpreadPct || 0) > 0, negative: Number(item.netSpreadPct || 0) <= 0 }">{{ signedPct(item.netSpreadPct) }}</b></span>
              <span><em>Top-10净超额</em><b :class="{ positive: Number(item.netTopKReturnPct || 0) > 0, negative: Number(item.netTopKReturnPct || 0) <= 0 }">{{ signedPct(item.netTopKReturnPct) }}</b></span>
              <span><em>RankIC</em><b>{{ metricNumber(item.rankIc) }}</b></span>
              <span><em>换手</em><b>{{ pctText(item.turnoverPct) }}</b></span>
              <span><em>回撤</em><b>{{ signedPct(item.maxDrawdownPct) }}</b></span>
              <span><em>行业集中</em><b>{{ pctText(item.industryConcentrationPct) }}</b></span>
              <div>
                <a-tag :color="fixedHoldoutColor(item)">{{ fixedHorizonLabel(item) }}</a-tag>
                <small v-if="(item.failureReasons || []).length">{{ item.failureReasons.join('；') }}</small>
              </div>
            </div>
          </div>
          <div class="fixed-holdout-parameter"><span>冻结参数</span><strong>{{ layerResult.walkForwardValidation.fixedHoldoutValidation.selectedWeightSignature || '--' }}</strong></div>
          <a-alert v-if="(layerResult.walkForwardValidation.fixedHoldoutValidation.failureReasons || []).length" type="warning" show-icon :message="layerResult.walkForwardValidation.fixedHoldoutValidation.failureReasons.join('；')" />
        </div>
        <div class="walk-forward-summary">
          <div><span>达标窗口</span><strong>{{ layerResult.walkForwardValidation.qualifiedWindowCount || 0 }}/{{ layerResult.walkForwardValidation.completedWindowCount || 0 }}</strong><small>缺数窗口仍保留</small></div>
          <div><span>平均净高低差</span><strong :class="{ positive: Number(layerResult.walkForwardValidation.averageNetSpreadPct || 0) > 0, negative: Number(layerResult.walkForwardValidation.averageNetSpreadPct || 0) <= 0 }">{{ signedPct(layerResult.walkForwardValidation.averageNetSpreadPct) }}</strong><small>Top-Bottom扣双组成本</small></div>
          <div><span>平均净超额</span><strong :class="{ positive: Number(layerResult.walkForwardValidation.averageNetTopKReturnPct || 0) > 0, negative: Number(layerResult.walkForwardValidation.averageNetTopKReturnPct || 0) <= 0 }">{{ signedPct(layerResult.walkForwardValidation.averageNetTopKReturnPct) }}</strong><small>Top-10 扣往返成本</small></div>
          <div><span>平均 RankIC</span><strong>{{ metricNumber(layerResult.walkForwardValidation.averageRankIc) }}</strong><small>只统计有效样本外窗</small></div>
          <div><span>平均换手</span><strong>{{ pctText(layerResult.walkForwardValidation.averageTurnoverPct) }}</strong><small>相邻Top-10替换比例</small></div>
          <div><span>平均回撤</span><strong class="negative">{{ signedPct(layerResult.walkForwardValidation.averageMaxDrawdownPct) }}</strong><small>按持有期非重叠最差路径</small></div>
          <div><span>参数切换</span><strong>{{ layerResult.walkForwardValidation.parameterChangeCount || 0 }}次</strong><small>{{ pctText(layerResult.walkForwardValidation.parameterChangeRatePct) }}</small></div>
        </div>
        <a-alert class="walk-forward-alert" :type="layerResult.walkForwardValidation.conclusion === 'READY_FOR_FORWARD' ? 'success' : 'warning'" show-icon :message="layerResult.walkForwardValidation.note" />
        <a-table
          class="walk-forward-table"
          size="small"
          row-key="sequenceNo"
          :columns="walkForwardColumns"
          :data-source="layerResult.walkForwardValidation.windows || []"
          :pagination="false"
          :scroll="{ x: 1480 }"
        >
          <template #headerCell="{ column }">
            <QuantTermLabel :label="column.title" :term="column.dataIndex || column.key" :help="column.help" />
          </template>
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'sequenceNo'">#{{ record.sequenceNo }}</template>
            <template v-else-if="column.dataIndex === 'windowRange'">
              <div class="walk-range"><strong>训练 {{ record.trainingStartDate || '--' }} 至 {{ record.trainingEndDate || '--' }}</strong><span>隔离 {{ record.embargoStartDate || '--' }} 至 {{ record.embargoEndDate || '--' }}</span><span>样本外 {{ record.validationStartDate || '--' }} 至 {{ record.validationEndDate || '--' }}</span></div>
            </template>
            <template v-else-if="column.dataIndex === 'selectedParameterName'">
              <div class="walk-parameter"><strong>{{ record.selectedParameterName || '--' }}</strong><span>{{ record.selectedWeightSignature || '--' }}</span><a-tag v-if="record.parameterChanged" color="orange">本窗已切换</a-tag></div>
            </template>
            <template v-else-if="column.dataIndex === 'trainingEvidence'">
              <div class="walk-metrics"><span>有效 {{ record.trainingValidDateCount || 0 }}日</span><span>目标分 {{ metricNumber(record.trainingObjectiveScore) }}</span><span>净超额 {{ signedPct(record.trainingNetTopKReturnPct) }}</span></div>
            </template>
            <template v-else-if="column.dataIndex === 'validationEvidence'">
              <div class="walk-metrics compact"><span>有效 {{ record.validationValidDateCount || 0 }}日</span><span>净高低差 <b :class="{ positive: Number(record.validationNetSpreadPct || 0) > 0, negative: Number(record.validationNetSpreadPct || 0) <= 0 }">{{ signedPct(record.validationNetSpreadPct) }}</b></span><span>Top-10净超额 <b :class="{ positive: Number(record.validationNetTopKReturnPct || 0) > 0, negative: Number(record.validationNetTopKReturnPct || 0) <= 0 }">{{ signedPct(record.validationNetTopKReturnPct) }}</b></span><span>RankIC {{ metricNumber(record.validationRankIc) }}</span><span>换手 {{ pctText(record.validationTurnoverPct) }}</span><span>回撤 {{ signedPct(record.validationMaxDrawdownPct) }}</span><span>行业集中 {{ pctText(record.validationIndustryConcentrationPct) }}</span></div>
            </template>
            <template v-else-if="column.dataIndex === 'status'">
              <div class="walk-status"><a-tag :color="walkWindowColor(record.status, record.qualified)">{{ walkWindowLabel(record.status, record.qualified) }}</a-tag><span v-for="reason in (record.failureReasons || []).slice(0, 3)" :key="reason">{{ reason }}</span></div>
            </template>
          </template>
        </a-table>
      </section>
      <div v-if="layerResult?.correlations?.length" class="correlation-block">
        <h3>因子相关性</h3>
        <p>相关性越高，说明两个因子越可能在重复表达同一种市场特征；高度相关时应谨慎同时加大权重。</p>
        <div class="correlation-list">
          <div v-for="item in layerResult.correlations" :key="`${item.factorA}-${item.factorB}`" class="correlation-item">
            <span>{{ item.factorAName }} / {{ item.factorBName }}</span>
            <div class="correlation-metrics">
              <strong>Pearson {{ item.coefficient ?? '--' }}</strong>
              <strong>Spearman {{ item.spearmanCoefficient ?? '--' }}</strong>
            </div>
            <small>线性：{{ item.conclusion }} · 排序：{{ item.spearmanConclusion || '--' }} · {{ item.observationCount }}条</small>
          </div>
        </div>
      </div>
      <div class="layer-history-block">
        <div class="layer-history-header">
          <div><h3>最近验证批次</h3><p>每次验证成功后自动落库，便于观察参数长期稳定性。</p></div>
          <a-button size="small" :loading="layerHistoryLoading" @click="loadLayerHistory">刷新记录</a-button>
        </div>
        <a-table
          size="small"
          row-key="runId"
          :columns="layerHistoryColumns"
          :data-source="layerHistory"
          :loading="layerHistoryLoading"
          :pagination="layerHistoryPagination"
          :scroll="{ x: 1280 }"
          @change="handleLayerHistoryTableChange"
        >
          <template #headerCell="{ column }">
            <QuantTermLabel :label="column.title" :term="column.dataIndex || column.key" :help="column.help" />
          </template>
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'strategyVersionName'">
              <div class="history-method-row">
                <strong>{{ record.strategyVersionName || '当前启用配置' }}</strong>
                <a-tag :color="record.resultParseFailed ? 'red' : isCrossSectionMethod(record) ? 'blue' : 'orange'">{{ record.resultParseFailed ? '结果解析失败' : layerMethodLabel(record) }}</a-tag>
              </div>
              <div class="history-sub">{{ securityTypeLabel(record.securityType) }} · T+{{ record.holdingDays }} · {{ record.layerCount }}层 · {{ benchmarkName(record.benchmarkCode) }}</div>
            </template>
            <template v-else-if="column.dataIndex === 'dateRange'">{{ record.startDate }} 至 {{ record.endDate }}</template>
            <template v-else-if="column.dataIndex === 'sample'">{{ record.sampleSecurityCount || 0 }}标的 / {{ record.totalObservationCount || 0 }}观察</template>
            <template v-else-if="column.dataIndex === 'totalSpreadPct'">
              <a-tag :color="Number(record.totalSpreadPct || 0) > 0 ? 'green' : 'orange'">{{ signedPct(record.totalSpreadPct) }}</a-tag>
              <div v-if="isCrossSectionMethod(record)" class="history-sub">IC {{ metricNumber(record.totalRankIcMean) }} / IR {{ metricNumber(record.totalIcir) }}</div>
            </template>
            <template v-else-if="column.dataIndex === 'returnRange'">高{{ signedPct(record.totalTopReturnPct) }} / 低{{ signedPct(record.totalBottomReturnPct) }}</template>
            <template v-else-if="column.dataIndex === 'experimentContext'">
              <div class="history-method-row">
                <a-tag :color="record.experimentProtocolVersion ? 'cyan' : 'default'">{{ record.experimentProtocolVersion ? '上下文已固化' : '旧批次' }}</a-tag>
                <span>截止 {{ record.dataCutoffDate || '--' }}</span>
              </div>
              <div class="history-sub">实际 {{ record.effectiveStartDate || record.startDate }} 至 {{ record.effectiveEndDate || record.endDate }} · {{ durationText(record.executionDurationMillis) }}</div>
              <a-tooltip :title="record.experimentParameterSummary || '旧批次没有统一参数快照'">
                <div class="history-sub">配置 {{ shortFingerprint(record.factorConfigFingerprint) }} · 成本 {{ ratePct(record.experimentRoundTripCostRate) }}</div>
              </a-tooltip>
            </template>
            <template v-else-if="column.dataIndex === 'conclusion'">
              <a-tooltip :title="record.conclusion"><span class="history-conclusion">{{ record.conclusion || '--' }}</span></a-tooltip>
            </template>
            <template v-else-if="column.dataIndex === 'createTime'">{{ formatDateTime(record.createTime) }}</template>
          </template>
        </a-table>
      </div>    </section>
    <a-modal
      v-model:open="evidenceVisible"
      width="980px"
      title="策略版本启用证据链"
      :footer="null"
      class="evidence-chain-modal"
    >
      <div v-if="evidenceRecord" class="evidence-chain">
        <section class="evidence-hero">
          <div>
            <h2>{{ evidenceRecord.versionName }}</h2>
            <p>{{ evidenceRecord.remark || '暂无版本说明；建议补充调参目标、适用行情和验证计划。' }}</p>
          </div>
          <div class="evidence-hero-tags">
            <a-tag :color="evidenceRecord.activeFlag ? 'green' : validationColor(evidenceRecord.validationStatus)">{{ evidenceRecord.activeFlag ? '当前启用' : validationLabel(evidenceRecord.validationStatus) }}</a-tag>
            <a-tag :color="evidenceRecord.activationAllowed ? 'green' : 'orange'">{{ evidenceRecord.activationAllowed ? '允许启用' : '需谨慎' }}</a-tag>
          </div>
        </section>

        <section class="evidence-summary-grid">
          <div v-for="item in evidenceSummaryItems" :key="item.label" :class="['evidence-summary-card', item.level]">
            <span>{{ item.label }}</span>
            <strong>{{ item.value }}</strong>
            <small>{{ item.tip }}</small>
          </div>
        </section>

        <section class="evidence-section">
          <h3>参数快照</h3>
          <div class="evidence-param-grid">
            <div><span>六项权重</span><strong>{{ evidenceRecord.trendWeight }}/{{ evidenceRecord.momentumWeight }}/{{ evidenceRecord.volumeWeight }}/{{ evidenceRecord.riskWeight }}/{{ evidenceRecord.stabilityWeight }}/{{ evidenceRecord.fundamentalWeight }}</strong><small>趋势 / 动量 / 量价 / 风险 / 稳定 / 基本面</small></div>
            <div><span>分数线</span><strong>{{ evidenceRecord.buyScore }}/{{ evidenceRecord.holdScore }}/{{ evidenceRecord.sellScore }}</strong><small>买入 / 持有 / 清仓</small></div>
            <div><span>风控</span><strong>{{ evidenceRecord.atrStopMultiplier }}ATR / {{ evidenceRecord.atrTakeProfitMultiplier }}ATR</strong><small>止损 / 止盈</small></div>
            <div><span>持有规则</span><strong>{{ evidenceRecord.maxHoldingDays }}日 / 冷却{{ evidenceRecord.cooldownDays }}日</strong><small>最大持有 / 卖出冷静期</small></div>
          </div>
        </section>

        <section class="evidence-section">
          <div class="evidence-section-title"><h3>最近验证批次</h3><span>按该策略版本关联的因子分层验证记录汇总</span></div>
          <a-empty v-if="!evidenceRuns.length" description="暂无该版本的验证批次；建议先执行因子分层收益验证" />
          <div v-else class="evidence-run-list">
            <article v-for="run in evidenceRuns" :key="run.runId" class="evidence-run-card">
              <header>
                <div><strong>{{ run.startDate }} 至 {{ run.endDate }}</strong><small>{{ securityTypeLabel(run.securityType) }} · T+{{ run.holdingDays }} · {{ run.layerCount }}层 · {{ run.sampleSecurityCount || 0 }}标的/{{ run.totalObservationCount || 0 }}观察</small></div>
                <div class="evidence-run-tags">
                  <a-tag :color="run.resultParseFailed ? 'red' : isCrossSectionMethod(run) ? 'blue' : 'orange'">{{ run.resultParseFailed ? '结果解析失败' : layerMethodLabel(run) }}</a-tag>
                  <a-tag :color="Number(run.totalSpreadPct || 0) > 0 ? 'green' : 'orange'">高低差 {{ signedPct(run.totalSpreadPct) }}</a-tag>
                </div>
              </header>
              <div v-if="isCrossSectionMethod(run)" class="evidence-run-ic">RankIC {{ metricNumber(run.totalRankIcMean) }} · ICIR {{ metricNumber(run.totalIcir) }} · 正IC {{ pctText(run.totalPositiveIcRatePct) }} · 单调性 {{ pctText(run.totalMonotonicityPct) }}</div>
              <div v-if="run.negativeFactorNames?.length" class="evidence-run-ic negative">持续负向因子：{{ run.negativeFactorNames.join('、') }}</div>
              <p>{{ run.conclusion || '暂无结论' }}</p>
              <div class="evidence-risk-tags">
                <a-tag v-for="risk in run.riskTags" :key="risk" :color="riskTagColor(risk)">{{ risk }}</a-tag>
                <span v-if="!run.riskTags?.length">暂无明显风险标签</span>
              </div>
            </article>
          </div>
        </section>

        <section v-if="latestEvidenceResult" class="evidence-section two-column">
          <div>
            <div class="evidence-section-title"><h3>分组稳定性</h3><span>市场环境/行业/风格/流动性代理</span></div>
            <div v-if="latestEvidenceResult.groupStabilities?.length" class="mini-evidence-list">
              <div v-for="item in latestEvidenceResult.groupStabilities.slice(0, 8)" :key="`${item.dimensionType}-${item.groupCode}`">
                <span>{{ item.dimensionName }} · {{ item.groupName }}</span>
                <strong :class="{ positive: Number(item.spreadPct || 0) > 0, negative: Number(item.spreadPct || 0) <= 0 }">{{ signedPct(item.spreadPct) }}</strong>
              </div>
            </div>
            <a-empty v-else description="暂无分组稳定性证据" />
          </div>
          <div>
            <div class="evidence-section-title"><h3>参数敏感性</h3><span>扰动后是否仍有效</span></div>
            <div v-if="latestEvidenceResult.parameterSensitivities?.length" class="mini-evidence-list">
              <div v-for="item in latestEvidenceResult.parameterSensitivities" :key="item.scenarioCode">
                <span>{{ item.scenarioName }}</span>
                <strong :class="{ positive: item.stableFlag, negative: !item.stableFlag }">{{ item.stableFlag ? '稳定' : '敏感' }} · {{ signedPct(item.spreadPct) }}</strong>
              </div>
            </div>
            <a-empty v-else description="暂无参数敏感性证据" />
          </div>
        </section>

        <section v-if="latestEvidenceResult?.correlations?.length" class="evidence-section">
          <div class="evidence-section-title"><h3>因子相关性</h3><span>识别重复表达风险</span></div>
          <div class="correlation-mini-grid">
            <div v-for="item in latestEvidenceResult.correlations.slice(0, 8)" :key="`${item.factorA}-${item.factorB}`">
              <span>{{ item.factorAName }} / {{ item.factorBName }}</span>
              <strong>P {{ item.coefficient ?? '--' }} · S {{ item.spearmanCoefficient ?? '--' }}</strong>
            </div>
          </div>
        </section>

        <a-alert
          class="evidence-final-alert"
          show-icon
          :type="evidenceDecision.type"
          :message="evidenceDecision.message"
          :description="evidenceDecision.description"
        />
      </div>
    </a-modal>
    <a-drawer v-model:open="mlConsoleVisible" title="挑战者模型控制台" width="760" class="ml-console-drawer" @close="stopMlPolling">
      <div class="ml-console">
        <a-alert
          show-icon
          :type="mlTrainingStatus.available ? 'info' : 'warning'"
          :message="mlTrainingStatus.available ? '本地训练环境可用' : '当前仅支持导入训练制品'"
          :description="mlTrainingStatus.available ? '训练读取本地数据库并输出观察制品，不会修改正式策略。' : (mlTrainingStatus.unavailableReason || '线上环境禁止执行训练。')"
        />

        <section class="ml-console-section">
          <div class="ml-section-head">
            <div><h3>离线训练</h3><p>Ridge 生成可校验制品；LightGBM 只生成同窗口对照报告。</p></div>
            <a-tag :color="backgroundTaskTagColor(mlTrainingStatus.status)">
              {{ backgroundTaskStatusText(mlTrainingStatus.status) }}
            </a-tag>
          </div>
          <a-form layout="vertical" class="ml-training-form">
            <a-row :gutter="12">
              <a-col :span="9">
                <a-form-item label="训练类型">
                  <a-radio-group v-model:value="mlTrainingMode" button-style="solid" :disabled="!mlTrainingStatus.available || mlTrainingStatus.running">
                    <a-radio-button value="RIDGE">Ridge 制品</a-radio-button>
                    <a-radio-button value="LIGHTGBM_COMPARE">LightGBM 对照</a-radio-button>
                  </a-radio-group>
                </a-form-item>
              </a-col>
              <a-col :span="11">
                <a-form-item label="数据日期">
                  <a-range-picker v-model:value="mlTrainingDateRange" value-format="YYYY-MM-DD" style="width: 100%" :disabled="!mlTrainingStatus.available || mlTrainingStatus.running" />
                </a-form-item>
              </a-col>
              <a-col :span="4">
                <a-form-item label="执行">
                  <a-button v-if="!mlTrainingStatus.running" type="primary" block :disabled="!mlTrainingStatus.available" @click="startMlTraining"><PlayCircleOutlined />启动</a-button>
                  <a-button v-else danger block @click="stopMlTraining"><StopOutlined />停止</a-button>
                </a-form-item>
              </a-col>
            </a-row>
          </a-form>

          <a-alert
            v-if="['TIMEOUT', 'PAUSED', 'FAILED'].includes(mlTrainingStatus.status)"
            class="ml-validation-alert"
            show-icon
            :type="backgroundTaskAlertType(mlTrainingStatus.status)"
            :message="backgroundTaskStatusText(mlTrainingStatus.status)"
            :description="mlTrainingStatus.message || '请检查训练日志后重新执行。'"
          />

          <div class="ml-task-summary" v-if="mlTrainingStatus.startTime || mlTrainingStatus.message">
            <span><em>任务</em><b>{{ mlTrainingStatus.message || '--' }}</b></span>
            <span><em>开始</em><b>{{ formatDateTime(mlTrainingStatus.startTime) }}</b></span>
            <span><em>完成</em><b>{{ formatDateTime(mlTrainingStatus.finishTime) }}</b></span>
            <span><em>最长运行</em><b>{{ mlTrainingStatus.maxRunMinutes ? `${mlTrainingStatus.maxRunMinutes} 分钟` : '--' }}</b></span>
            <span><em>退出码</em><b>{{ mlTrainingStatus.exitCode ?? '--' }}</b></span>
          </div>
          <a-alert
            v-if="mlTrainingStatus.validationSummary"
            class="ml-validation-alert"
            show-icon
            :type="mlTrainingStatus.artifactImportable ? 'success' : 'warning'"
            :message="mlTrainingStatus.artifactImportable ? '制品达到导入门槛' : '结果仅供复盘'"
            :description="mlTrainingStatus.validationSummary"
          />
          <div class="ml-artifact-actions" v-if="mlTrainingStatus.artifactDownloadable">
            <div><span>最近结果</span><strong>{{ mlTrainingStatus.artifactFileName }}</strong></div>
            <a-button @click="downloadMlArtifact"><DownloadOutlined />下载 JSON</a-button>
          </div>
          <pre v-if="mlTrainingStatus.logs?.length" class="ml-training-logs">{{ mlTrainingStatus.logs.join('\n') }}</pre>
        </section>

        <section class="ml-console-section">
          <div class="ml-section-head">
            <div><h3>导入线上观察</h3><p>只接受样本外验证通过、校验和完整的 Ridge JSON。</p></div>
            <a-button size="small" :loading="mlVersionsLoading" @click="loadMlVersions"><SyncOutlined />刷新</a-button>
          </div>
          <div class="ml-import-row">
            <a-upload-dragger
              :before-upload="selectMlArtifact"
              :file-list="mlArtifactFiles"
              accept=".json,application/json"
              :max-count="1"
              @remove="removeMlArtifact"
            >
              <p class="ant-upload-drag-icon"><UploadOutlined /></p>
              <p class="ant-upload-text">选择本地 Ridge 模型制品</p>
            </a-upload-dragger>
            <a-button type="primary" :loading="mlImporting" :disabled="!mlArtifactFiles.length" @click="importMlArtifact">
              <UploadOutlined />校验并导入
            </a-button>
          </div>
          <a-table
            class="ml-version-table"
            row-key="modelId"
            size="small"
            :loading="mlVersionsLoading"
            :columns="mlVersionColumns"
            :data-source="mlModelVersions"
            :pagination="{ pageSize: 6, hideOnSinglePage: true }"
            :scroll="{ x: 900 }"
          >
            <template #bodyCell="{ column, record }">
              <template v-if="column.dataIndex === 'modelVersion'">
                <strong>{{ record.modelVersion }}</strong><small>{{ record.artifactFileName }}</small>
              </template>
              <template v-else-if="column.dataIndex === 'status'">
                <a-tag color="processing">{{ record.status === 'OBSERVING' ? '观察中' : record.status }}</a-tag>
              </template>
              <template v-else-if="column.dataIndex === 'trainingRange'">
                {{ record.trainingStartDate }} 至 {{ record.trainingEndDate }}
              </template>
              <template v-else-if="column.dataIndex === 'validationRange'">
                {{ record.validationStartDate }} 至 {{ record.validationEndDate }}
              </template>
              <template v-else-if="column.dataIndex === 'createTime'">{{ formatDateTime(record.createTime) }}</template>
            </template>
          </a-table>
        </section>
      </div>
    </a-drawer>

    <a-modal v-model:open="versionVisible" title="保存为新策略版本" :confirm-loading="versionSaving" ok-text="保存版本" cancel-text="取消" @ok="saveVersion">
      <a-form :label-col="{ span: 5 }">
        <a-form-item label="版本名称" required><a-input v-model:value="versionForm.versionName" maxlength="50" placeholder="例如：趋势增强V1" /></a-form-item>
        <a-form-item label="变更原因" required><a-textarea v-model:value="versionForm.remark" :rows="3" maxlength="255" placeholder="必填：说明本次调参目标、适用范围和后续验证方式，例如：降低追涨权重，准备做组合滚动验证" /></a-form-item>
      </a-form>
    </a-modal>
    <a-modal v-model:open="promotionReviewVisible" title="冻结冠军人工审核" :confirm-loading="promotionReviewSaving" ok-text="保存审核记录" cancel-text="取消" @ok="submitPromotionReview">
      <a-alert type="info" show-icon message="审核只保存证据与决定，不会启用策略、修改生产评分或创建订单。" />
      <a-form class="promotion-review-form" :label-col="{ span: 6 }">
        <a-form-item label="审核决定" required>
          <a-select v-model:value="promotionReviewForm.decision">
            <a-select-option value="APPROVE_LIMITED_TRIAL" :disabled="!promotionReadiness.eligibleForReview">批准受限试用</a-select-option>
            <a-select-option value="DEFER">延后观察</a-select-option>
            <a-select-option value="REJECT">拒绝</a-select-option>
          </a-select>
        </a-form-item>
        <a-form-item label="审核意见" required>
          <a-textarea v-model:value="promotionReviewForm.reviewComment" :rows="4" :maxlength="500" show-count placeholder="说明批准范围、继续观察原因或拒绝依据，至少10个字符" />
        </a-form-item>
      </a-form>
    </a-modal>
    <a-modal v-model:open="paperValidationVisible" title="登记策略模拟验证" :confirm-loading="paperValidationSaving" ok-text="确认登记" cancel-text="取消" @ok="submitPaperValidation">
      <a-alert type="warning" show-icon message="仅在该版本已完成真实模拟盘观察后登记；后端会校验同版本冻结前向证据、时效和最新人工批准。登记后才开放正式启用。" />
      <a-form class="promotion-review-form" :label-col="{ span: 6 }">
        <a-form-item label="策略版本"><strong>{{ paperValidationRecord?.versionName || '--' }}</strong></a-form-item>
        <a-form-item label="验证结论" required>
          <a-textarea v-model:value="paperValidationForm.reviewComment" :rows="4" :maxlength="500" show-count placeholder="至少10个字符：说明模拟周期、成交与滑点表现、回撤、异常情况和通过依据" />
        </a-form-item>
      </a-form>
    </a-modal>
    <a-modal v-model:open="demotionVisible" title="正式降级策略版本" :confirm-loading="demotionSaving" ok-text="确认降级并回退" ok-type="danger" cancel-text="取消" @ok="submitDemotion">
      <a-alert type="error" show-icon message="降级会立即停用当前冠军并切回所选的已验证版本。当前版本将冻结为“已正式降级”，不能再次直接启用。" />
      <a-form class="promotion-review-form" :label-col="{ span: 6 }">
        <a-form-item label="当前版本"><strong>{{ demotionRecord?.versionName || '--' }}</strong></a-form-item>
        <a-form-item label="回退版本" required>
          <a-select v-model:value="demotionForm.fallbackVersionId" placeholder="选择已完成模拟验证的历史版本">
            <a-select-option v-for="item in demotionFallbackVersions" :key="item.versionId" :value="item.versionId">{{ item.versionName }}（#{{ item.versionId }}）</a-select-option>
          </a-select>
        </a-form-item>
        <a-form-item label="降级原因" required>
          <a-textarea v-model:value="demotionForm.reason" :rows="4" :maxlength="500" show-count placeholder="至少10个字符：说明触发降级的回撤、漂移、数据或执行证据" />
        </a-form-item>
      </a-form>
    </a-modal>
  </div>
</template>

<script setup>
  import { computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, reactive, ref, watch } from 'vue';
  import { message } from 'ant-design-vue';
  import {
    backgroundTaskAlertType, backgroundTaskStatusText, backgroundTaskTagColor, canActivateStrategyVersion,
    factorAblationColor, factorAblationLabel, factorDiagnosticColor,
    factorDiagnosticLabel, factorDirectionConsistencyLabel, governanceColor, validationColor,
    normalizePaginationChange, runPreservingRequest, validateReviewComment, validationGateLabel, validationLabel,
  } from '/@/views/business/quant/shared/quant-status';
  import dayjs from 'dayjs';
  import { LineChartOutlined, ThunderboltOutlined, BarChartOutlined, SafetyOutlined, FundOutlined, AuditOutlined, ReloadOutlined, SaveOutlined, QuestionCircleOutlined, SearchOutlined, ExperimentOutlined, UploadOutlined, DownloadOutlined, PlayCircleOutlined, StopOutlined, SyncOutlined } from '@ant-design/icons-vue';
  import { quantDecisionApi } from '/@/api/business/quant/quant-decision-api';
  import { quantApi } from '/@/api/business/quant/quant-api';
  import { withQuantColumnHelp } from '/@/constants/business/quant/quant-term-glossary';
  import QuantTermLabel from '/@/views/business/quant/components/QuantTermLabel.vue';

  const versionVisible = ref(false);
  const mlConsoleVisible = ref(false);
  const mlTrainingStatus = ref({ available: false, running: false, status: 'IDLE', logs: [] });
  const mlTrainingMode = ref('RIDGE');
  const mlTrainingDateRange = ref(['2022-01-01', dayjs().subtract(1, 'day').format('YYYY-MM-DD')]);
  const mlArtifactFiles = ref([]);
  const mlImporting = ref(false);
  const mlVersionsLoading = ref(false);
  const mlModelVersions = ref([]);
  let mlPollingTimer = null;
  let layerPollingTimer = null;
  let researchForwardPollingTimer = null;
  let marketCapPollingTimer = null;
  let pageActive = false;
  const evidenceVisible = ref(false);
  const evidenceRecord = ref(null);
  const versionSaving = ref(false);
  const versionForm = reactive({ versionName: '', remark: '' });
  const versions = ref([]);
  const versionKeyword = ref('');
  const layerLoading = ref(false);
  const layerTaskStatus = ref({ running: false, status: 'IDLE', message: '' });
  const layerHistoryLoading = ref(false);
  const layerResult = ref(null);
  const layerHistory = ref([]);
  const layerHistoryPage = ref(1);
  const layerHistoryPageSize = ref(10);
  const selectedHorizon = ref(5);
  const selectedGroupFactor = ref('TREND');
  const marketCapCount = ref(2000);
  const marketCapStatusLoading = ref(false);
  const marketCapActionLoading = ref(false);
  const marketCapStatus = ref({
    running: false,
    canResume: false,
    canRetry: false,
    retryableFailureCount: 0,
    skippedCount: 0,
    coverage: null,
    recentFailures: [],
    recentSkips: [],
  });
  const layerCostPct = ref(0.302);
  const recommendationLoading = ref(false);
  const recommendationResult = ref({ recommendations: [] });
  const recommendationRuns = ref([]);
  const forwardObservationLoading = ref(false);
  const forwardObservationLoaded = ref(false);
  const forwardObservation = ref({ horizons: [] });
  const researchForwardLoading = ref(false);
  const researchForwardTaskStatus = ref({ running: false, status: 'IDLE', message: '' });
  const researchForwardLoaded = ref(false);
  const researchForward = ref({ horizonResults: [] });
  const promotionReadinessLoading = ref(false);
  const promotionReadinessLoaded = ref(false);
  const promotionReadiness = ref({ gates: [], storageAvailable: true, eligibleForReview: false });
  const promotionReviewVisible = ref(false);
  const promotionReviewSaving = ref(false);
  const promotionReviewForm = reactive({ decision: 'DEFER', reviewComment: '' });
  const paperValidationVisible = ref(false);
  const paperValidationSaving = ref(false);
  const paperValidationRecord = ref(null);
  const paperValidationForm = reactive({ reviewComment: '' });
  const demotionVisible = ref(false);
  const demotionSaving = ref(false);
  const demotionRecord = ref(null);
  const demotionForm = reactive({ fallbackVersionId: null, reason: '' });
  const defaultLayerEndDate = dayjs().subtract(21, 'day');
  const layerDateRange = ref([
    defaultLayerEndDate.subtract(4, 'year').format('YYYY-MM-DD'),
    defaultLayerEndDate.format('YYYY-MM-DD'),
  ]);
  const layerForm = reactive({
    securityType: 'STOCK',
    sampleLimit: 200,
    holdingDays: 5,
    horizons: [5, 10, 20],
    benchmarkCode: '000300.SH',
    layerCount: 5,
    adjustType: 'forward',
    sensitivityEnabled: true,
    sensitivityStep: 2,
  });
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
  const demotionFallbackVersions = computed(() => versions.value.filter((item) =>
    !item.activeFlag && item.validationStatus === 'PAPER_VALIDATED'));
  const activeHorizonResult = computed(() => {
    const horizons = layerResult.value?.horizonResults || [];
    return horizons.find((item) => Number(item.holdingDays) === Number(selectedHorizon.value))
      || horizons[0]
      || (layerResult.value ? { ...layerResult.value, factors: layerResult.value.factors || [] } : null);
  });
  const activeFactorItems = computed(() => activeHorizonResult.value?.factors || []);
  const factorGroupOptions = [
    { value: 'TREND', label: '趋势' }, { value: 'MOMENTUM', label: '动量' },
    { value: 'VOLUME', label: '量价' }, { value: 'RISK', label: '风险' },
    { value: 'STABILITY', label: '稳定性' }, { value: 'FUNDAMENTAL', label: '基本面' },
  ];
  const activeFactorGroupItems = computed(() => (layerResult.value?.factorGroupStabilities || [])
    .filter((item) => item.factorCode === selectedGroupFactor.value));
  const activeFundamentalSegments = computed(() => activeHorizonResult.value?.fundamentalSegmentValidations || []);
  const evidenceRuns = computed(() => evidenceRecord.value ? versionEvidence(evidenceRecord.value) : []);
  const latestEvidenceResult = computed(() => safeJson(evidenceRuns.value[0]?.resultJson));
  const evidenceSummaryItems = computed(() => buildEvidenceSummary(evidenceRecord.value, evidenceRuns.value));
  const evidenceDecision = computed(() => buildEvidenceDecision(evidenceRecord.value, evidenceRuns.value));
  const recommendations = computed(() => recommendationResult.value?.recommendations || []);
  const recommendationActionAllowed = computed(
    () => recommendationResult.value?.recommendationAvailable !== false
  );
  const recommendationOverview = computed(() => {
    const list = recommendations.value || [];
    if (!list.length && !recommendationRuns.value.length) return [];
    const avgEvidence = list.length ? list.reduce((sum, item) => sum + Number(item.evidenceScore || 0), 0) / list.length : null;
    const riskSet = new Set(list.flatMap((item) => item.riskTags || []));
    const latestRun = recommendationRuns.value?.[0];
    const outSampleWeak = list.some((item) => Number(item?.outOfSampleBacktest?.excessReturnPct || 0) <= 0);
    return [
      { label: '推荐方案', value: `${list.length || 0} 套`, tip: list.length ? '稳健 / 均衡 / 进攻分层对比' : '暂无可用推荐', level: list.length ? 'ok' : 'warn' },
      { label: '平均证据分', value: avgEvidence == null ? '--' : metricNumber(avgEvidence), tip: '综合最近验证与本地回测证据', level: Number(avgEvidence || 0) >= 60 ? 'ok' : 'warn' },
      { label: '风险标签', value: `${riskSet.size} 类`, tip: riskSet.size ? '需重点查看样本、回撤、样本外标签' : '暂未发现明显风险', level: riskSet.size ? 'warn' : 'ok' },
      { label: '样本外提醒', value: outSampleWeak ? '需复核' : '相对正常', tip: outSampleWeak ? '存在样本外超额收益偏弱的方案' : '当前方案未发现明显样本外弱化', level: outSampleWeak ? 'warn' : 'ok' },
      { label: '最近运行', value: latestRun ? formatDateTime(latestRun.createTime) : '--', tip: latestRun ? `批次 #${latestRun.runId || '--'}` : '刷新推荐后生成记录', level: latestRun ? 'ok' : 'warn' },
    ];
  });
  const recommendationHistoryComparison = computed(() => {
    const latest = recommendationRuns.value?.[0];
    const previous = recommendationRuns.value?.[1];
    if (!latest || !previous) return null;
    const delta = (key) => Number(latest[key] || 0) - Number(previous[key] || 0);
    const signed = (value, suffix = '', digits = 2) => `${value > 0 ? '+' : ''}${Number(value).toFixed(digits)}${suffix}`;
    const evidenceDelta = delta('evidenceScore');
    const spreadDelta = delta('avgLayerSpreadPct');
    const positiveDelta = delta('positiveEvidenceCount', 0);
    const riskLatest = (latest.riskTags || []).length;
    const riskPrevious = (previous.riskTags || []).length;
    const riskDelta = riskLatest - riskPrevious;
    return [
      { label: '证据分', value: signed(evidenceDelta), note: `本次 ${metricNumber(latest.evidenceScore)} · 上次 ${metricNumber(previous.evidenceScore)}`, tone: evidenceDelta >= 0 ? 'positive' : 'negative' },
      { label: '平均高低差', value: signed(spreadDelta, '%'), note: `本次 ${signedPct(latest.avgLayerSpreadPct)} · 上次 ${signedPct(previous.avgLayerSpreadPct)}`, tone: spreadDelta >= 0 ? 'positive' : 'negative' },
      { label: '正向证据', value: signed(positiveDelta, ' 次', 0), note: `本次 ${latest.positiveEvidenceCount || 0}/${latest.evidenceCount || 0} · 上次 ${previous.positiveEvidenceCount || 0}/${previous.evidenceCount || 0}`, tone: positiveDelta >= 0 ? 'positive' : 'negative' },
      { label: '风险标签', value: `${riskDelta > 0 ? '+' : ''}${riskDelta} 类`, note: `本次 ${riskLatest} 类 · 上次 ${riskPrevious} 类`, tone: riskDelta <= 0 ? 'positive' : 'negative' },
    ];
  });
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
  const versionEvidenceMap = computed(() => {
    const map = {};
    (layerHistory.value || []).forEach((run) => {
      if (!run.strategyVersionId) return;
      const key = String(run.strategyVersionId);
      if (!map[key]) map[key] = [];
      map[key].push(decorateLayerRunEvidence(run));
    });
    Object.keys(map).forEach((key) => {
      map[key] = map[key].sort((a, b) => Number(b.runId || 0) - Number(a.runId || 0)).slice(0, 3);
    });
    return map;
  });
  const versionPagination = computed(() => ({
    current: versionPage.value,
    pageSize: versionPageSize.value,
    total: filteredVersions.value.length,
    showSizeChanger: true,
    pageSizeOptions: ['5', '10', '20', '50'],
    showTotal: (totalCount) => `共 ${totalCount} 个版本`,
  }));
  const layerHistoryPagination = computed(() => ({
    current: layerHistoryPage.value,
    pageSize: layerHistoryPageSize.value,
    total: layerHistory.value.length,
    showSizeChanger: true,
    showQuickJumper: layerHistory.value.length > layerHistoryPageSize.value,
    pageSizeOptions: ['10', '20', '30', '60'],
    showTotal: (totalCount) => `共 ${totalCount} 个验证批次`,
  }));
  const versionColumns = withQuantColumnHelp([
    { title: '版本', dataIndex: 'versionName', width: 320 }, { title: '验证状态', dataIndex: 'validationStatus', width: 220 },

    { title: '因子证据', dataIndex: 'factorEvidence', width: 360 },{ title: '六项权重', dataIndex: 'weights', width: 210 },
    { title: '核心规则', dataIndex: 'rules', width: 280 }, { title: '创建时间', dataIndex: 'createTime', width: 170 },
    { title: '操作', dataIndex: 'action', width: 320, fixed: 'right' },
  ]);

  const layerHistoryColumns = withQuantColumnHelp([
    { title: '策略/口径', dataIndex: 'strategyVersionName', width: 220 },
    { title: '验证区间', dataIndex: 'dateRange', width: 190 },
    { title: '样本', dataIndex: 'sample', width: 150 },
    { title: '净高低差', dataIndex: 'totalSpreadPct', width: 110 },
    { title: '高/低分组', dataIndex: 'returnRange', width: 150 },
    { title: '实验上下文', dataIndex: 'experimentContext', width: 310, help: '固化请求与实际执行区间、数据截止日、配置指纹、交易成本、参数和运行耗时，用于复现实验。' },
    { title: '结论', dataIndex: 'conclusion', width: 260 },
    { title: '时间', dataIndex: 'createTime', width: 160 },
  ]);
  const mlVersionColumns = [
    { title: '模型版本', dataIndex: 'modelVersion', width: 230 },
    { title: '状态', dataIndex: 'status', width: 100 },
    { title: '训练区间', dataIndex: 'trainingRange', width: 190 },
    { title: '验证区间', dataIndex: 'validationRange', width: 190 },
    { title: '预测周期', dataIndex: 'predictionHorizonDays', width: 100, customRender: ({ text }) => `${text || '--'}日` },
    { title: '导入时间', dataIndex: 'createTime', width: 160 },
  ];
  const walkForwardColumns = [
    { title: '窗口', dataIndex: 'sequenceNo', width: 68, help: '按时间顺序编号；每个窗口独立执行训练、标签隔离和样本外评价。' },
    { title: '时间边界', dataIndex: 'windowRange', width: 310, help: '训练期与样本外期之间保留最大预测周期隔离带，防止训练标签跨入样本外。' },
    { title: '训练选参', dataIndex: 'selectedParameterName', width: 320, help: '仅在训练窗内先做有界粗搜，再围绕粗搜最优解局部细搜；单项权重相对当前配置最多偏移8点，样本外不再调参。' },
    { title: '训练证据', dataIndex: 'trainingEvidence', width: 170, help: '用于选参的训练窗有效日期、稳健目标分和Top-10扣费净超额。' },
    { title: '样本外证据', dataIndex: 'validationEvidence', width: 330, help: '冻结训练窗参数后，独立统计净超额、RankIC、换手、信号序列回撤和行业集中度。' },
    { title: '窗口结论', dataIndex: 'status', width: 310, help: '失败与数据不足窗口均如实保留，不从汇总中隐藏。' },
  ];
  const promotionGateColumns = [
    { title: '门禁', dataIndex: 'gateLabel', width: 170 },
    { title: '结果', dataIndex: 'passed', width: 90 },
    { title: '当前证据', dataIndex: 'actualValue', width: 210 },
    { title: '最低要求', dataIndex: 'requiredValue', width: 210 },
    { title: '说明', dataIndex: 'note', width: 300 },
  ];
  function fixedHoldoutColor(value) { return value?.status === 'INSUFFICIENT_DATA' ? 'orange' : value?.qualified ? 'green' : 'red'; }
  function fixedHorizonLabel(value) { return value?.status === 'INSUFFICIENT_DATA' ? '数据不足' : value?.qualified ? '通过' : '未通过'; }
  function walkForwardColor(value) { return ({ READY_FOR_FORWARD: 'green', UNSTABLE: 'red', NEED_MORE_DATA: 'orange', SEARCH_FROZEN: 'gold', DISABLED: 'default' })[value] || 'default'; }
  function walkForwardLabel(value) { return ({ READY_FOR_FORWARD: '可前向观察', UNSTABLE: '未通过', NEED_MORE_DATA: '数据不足', SEARCH_FROZEN: '覆盖不足已冻结', DISABLED: '未启用' })[value] || '待确认'; }
  function walkWindowColor(status, qualified) { return status === 'INSUFFICIENT_DATA' ? 'orange' : qualified ? 'green' : 'red'; }
  function walkWindowLabel(status, qualified) { return status === 'INSUFFICIENT_DATA' ? '数据不足' : qualified ? '样本外达标' : '样本外失败'; }
  function factorDistribution(code) { return (layerResult.value?.factorScoreDistributionAudits || []).find((item) => item.factorCode === code); }
  function factorDistributionColor(value) { return ({ HEALTHY: 'green', LOW_VARIANCE: 'orange', SATURATED: 'volcano', LOW_COVERAGE: 'orange', INVALID_RANGE: 'red', INSUFFICIENT: 'default' })[value] || 'default'; }
  function factorDistributionLabel(value) { return ({ HEALTHY: '分布正常', LOW_VARIANCE: '区分度不足', SATURATED: '边界饱和', LOW_COVERAGE: '覆盖不足', INVALID_RANGE: '分数越界', INSUFFICIENT: '样本不足' })[value] || '待确认'; }

  function restoreDefaults() {
    Object.assign(form, defaults);
    message.info('已恢复默认值；需要保存为新版本并启用后才会生效');
  }

  async function load() { Object.assign(form, (await quantDecisionApi.getFactorConfig()).data); await Promise.all([loadVersions(), loadRecommendations(), loadForwardObservation(), loadResearchForward(), loadPromotionReadiness()]); }
  async function loadForwardObservation() {
    forwardObservationLoading.value = true;
    try {
      forwardObservation.value = (await quantDecisionApi.getCandidateForwardValidation({ securityType: 'STOCK', lookbackDays: 180 })).data || { horizons: [] };
      forwardObservationLoaded.value = true;
    } catch (error) {
      forwardObservationLoaded.value = false;
    } finally {
      forwardObservationLoading.value = false;
    }
  }
  async function loadResearchForward() {
    try {
      researchForward.value = (await quantDecisionApi.getLatestResearchForwardValidation()).data || { horizonResults: [] };
      researchForwardLoaded.value = true;
    } catch (error) {
      researchForwardLoaded.value = false;
    }
  }
  async function loadPromotionReadiness() {
    promotionReadinessLoading.value = true;
    try {
      promotionReadiness.value = (await quantDecisionApi.getResearchPromotionReadiness()).data
        || { gates: [], storageAvailable: true, eligibleForReview: false };
      promotionReadinessLoaded.value = true;
    } catch (error) {
      promotionReadinessLoaded.value = false;
    } finally {
      promotionReadinessLoading.value = false;
    }
  }
  function openPromotionReview() {
    promotionReviewForm.decision = promotionReadiness.value.eligibleForReview ? 'APPROVE_LIMITED_TRIAL' : 'DEFER';
    promotionReviewForm.reviewComment = '';
    promotionReviewVisible.value = true;
  }
  async function submitPromotionReview() {
    const comment = promotionReviewForm.reviewComment.trim();
    if (comment.length < 10) return message.warning('审核意见至少填写10个字符');
    promotionReviewSaving.value = true;
    try {
      promotionReadiness.value = (await quantDecisionApi.submitResearchPromotionReview({
        decision: promotionReviewForm.decision,
        reviewComment: comment,
      })).data || promotionReadiness.value;
      promotionReadinessLoaded.value = true;
      promotionReviewVisible.value = false;
      message.success('审核记录已保存，生产配置未改变');
    } finally {
      promotionReviewSaving.value = false;
    }
  }
  function promotionStatusColor(value) {
    return ({ READY_FOR_MANUAL_REVIEW: 'green', APPROVED_LIMITED_TRIAL: 'green', BLOCKED: 'red', REJECTED: 'red', DEFERRED: 'orange', WAITING_DATA: 'gold', STORAGE_UNAVAILABLE: 'red', NO_EVIDENCE: 'default' })[value] || 'default';
  }
  function promotionDecisionColor(value) {
    return ({ APPROVE_LIMITED_TRIAL: 'green', DEFER: 'orange', REJECT: 'red' })[value] || 'default';
  }
  function stopResearchForwardPolling() {
    if (researchForwardPollingTimer) window.clearTimeout(researchForwardPollingTimer);
    researchForwardPollingTimer = null;
  }
  function scheduleResearchForwardPolling() {
    stopResearchForwardPolling();
    if (!pageActive) return;
    researchForwardPollingTimer = window.setTimeout(() => loadResearchForwardTaskStatus(true), 3000);
  }
  async function loadResearchForwardTaskStatus(notify = false) {
    try {
      const task = (await quantDecisionApi.getResearchForwardValidationStatus()).data || {};
      researchForwardTaskStatus.value = task;
      researchForwardLoading.value = Boolean(task.running);
      if (task.running) return scheduleResearchForwardPolling();
      stopResearchForwardPolling();
      if (task.status === 'SUCCESS' && task.result) {
        researchForward.value = task.result;
        researchForwardLoaded.value = true;
        await loadPromotionReadiness();
        if (notify) message.success(task.message || '冻结研究前向检查完成');
      } else if (['FAILED', 'PAUSED'].includes(task.status) && notify) {
        message[task.status === 'FAILED' ? 'error' : 'warning'](task.message || backgroundTaskStatusText(task.status));
      }
    } catch (error) {
      if (researchForwardLoading.value) scheduleResearchForwardPolling();
    }
  }
  async function startResearchForward() {
    researchForwardLoading.value = true;
    try {
      const response = await quantDecisionApi.startResearchForwardValidation();
      researchForwardTaskStatus.value = response.data || { running: true, status: 'RUNNING', message: '冻结研究前向检查正在后台运行' };
      if (!response?.data?.running) researchForwardLoading.value = false;
      message.success('冻结研究前向检查已提交');
      scheduleResearchForwardPolling();
    } catch (error) {
      researchForwardLoading.value = false;
      throw error;
    }
  }
  async function loadRecommendations() {
    recommendationLoading.value = true;
    try {
      recommendationResult.value = (await quantDecisionApi.getFactorRecommendations()).data || { recommendations: [] };
      await loadRecommendationRuns();
    } finally {
      recommendationLoading.value = false;
    }
  }
  async function openMlConsole() {
    mlConsoleVisible.value = true;
    await Promise.all([loadMlTrainingStatus(), loadMlVersions()]);
  }
  async function loadMlTrainingStatus() {
    try {
      mlTrainingStatus.value = (await quantDecisionApi.getMlTrainingStatus()).data || { available: false, running: false, status: 'IDLE', logs: [] };
      if (mlTrainingStatus.value.running && mlConsoleVisible.value) scheduleMlPolling();
    } catch (error) {
      mlTrainingStatus.value = { available: false, running: false, status: 'IDLE', logs: [], unavailableReason: '训练状态读取失败' };
    }
  }
  function scheduleMlPolling() {
    stopMlPolling();
    if (!pageActive) return;
    mlPollingTimer = window.setTimeout(async () => {
      if (!pageActive) return;
      await loadMlTrainingStatus();
      if (pageActive && mlTrainingStatus.value.running && mlConsoleVisible.value) scheduleMlPolling();
    }, 2500);
  }
  function stopMlPolling() {
    if (mlPollingTimer) window.clearTimeout(mlPollingTimer);
    mlPollingTimer = null;
  }
  async function startMlTraining() {
    const [startDate, endDate] = mlTrainingDateRange.value || [];
    if (!startDate) return message.warning('请选择训练开始日期');
    await quantDecisionApi.startMlTraining({ mode: mlTrainingMode.value, startDate, endDate: endDate || undefined });
    message.success('本地训练任务已启动');
    await loadMlTrainingStatus();
  }
  async function stopMlTraining() {
    await quantDecisionApi.stopMlTraining();
    message.info('正在停止本地训练任务');
    await loadMlTrainingStatus();
  }
  function downloadMlArtifact() {
    quantDecisionApi.downloadMlTrainingArtifact();
  }
  function selectMlArtifact(file) {
    if (!String(file?.name || '').toLowerCase().endsWith('.json')) {
      message.warning('只允许选择JSON模型制品');
      return false;
    }
    mlArtifactFiles.value = [file];
    return false;
  }
  function removeMlArtifact() {
    mlArtifactFiles.value = [];
    return true;
  }
  async function importMlArtifact() {
    const file = mlArtifactFiles.value[0]?.originFileObj || mlArtifactFiles.value[0];
    if (!file) return message.warning('请选择模型制品JSON');
    mlImporting.value = true;
    try {
      await quantDecisionApi.importMlModelArtifact(file);
      message.success('模型制品已导入观察');
      mlArtifactFiles.value = [];
      await loadMlVersions();
    } finally {
      mlImporting.value = false;
    }
  }
  async function loadMlVersions() {
    mlVersionsLoading.value = true;
    try {
      mlModelVersions.value = (await quantDecisionApi.listMlModelVersions()).data || [];
    } finally {
      mlVersionsLoading.value = false;
    }
  }
  async function loadRecommendationRuns() {
    try { recommendationRuns.value = (await quantDecisionApi.getFactorRecommendationRuns(8)).data || []; }
    catch (e) { recommendationRuns.value = []; }
  }
  function applyRecommendation(item) {
    if (!item?.proposedConfig) return;
    if (!recommendationActionAllowed.value) {
      message.warning(recommendationResult.value?.blockingReasons?.[0] || '当前证据未达到参数推荐门槛');
      return;
    }
    Object.assign(form, item.proposedConfig);
    message.info(`已载入${item.profileName}参数；尚未保存或启用`);
  }
  function saveRecommendationDraft(item) {
    if (!item?.proposedConfig) return;
    if (!recommendationActionAllowed.value) {
      message.warning(recommendationResult.value?.blockingReasons?.[0] || '当前证据未达到参数推荐门槛');
      return;
    }
    Object.assign(form, item.proposedConfig);
    const now = dayjs().format('YYYYMMDD-HHmm');
    versionForm.versionName = `${item.profileName}-观察-${now}`;
    versionForm.remark = `参数推荐：${item.profileName}。${item.summary || ''} 证据摘要：${recommendationResult.value?.evidenceSummary || '暂无'}。保存后必须重新执行分层、组合和滚动验证，不自动启用。`;
    versionVisible.value = true;
  }
  function recommendationWeights(config = {}) {
    return `${config.trendWeight || 0}/${config.momentumWeight || 0}/${config.volumeWeight || 0}/${config.riskWeight || 0}/${config.stabilityWeight || 0}/${config.fundamentalWeight || 0}`;
  }
  function recommendationWeightItems(config = {}) {
    const items = [
      { key: 'trendWeight', label: '趋势', value: config.trendWeight || 0 },
      { key: 'momentumWeight', label: '动量', value: config.momentumWeight || 0 },
      { key: 'volumeWeight', label: '量价', value: config.volumeWeight || 0 },
      { key: 'riskWeight', label: '风险', value: config.riskWeight || 0 },
      { key: 'stabilityWeight', label: '稳定', value: config.stabilityWeight || 0 },
      { key: 'fundamentalWeight', label: '基本面', value: config.fundamentalWeight || 0 },
    ];
    const maxValue = Math.max(...items.map((item) => Number(item.value || 0)), 0);
    return items.map((item) => ({ ...item, major: Number(item.value || 0) === maxValue && maxValue > 0 }));
  }
  function recommendationMethodLabel(value) {
    return ({ DYNAMIC_FACTOR_WEIGHT_V1: '动态权重 V1' })[value] || value || '--';
  }
  function forwardObservationColor(value) {
    return ({ '阶段表现为正': 'green', '阶段表现偏弱': 'orange', '漂移预警': 'red', '样本积累中': 'blue', '等待正式样本': 'default' })[value] || 'default';
  }
  function researchForwardColor(value) {
    return ({ CHECKPOINT_60_REVIEW: 'green', CHECKPOINT_40_POSITIVE: 'green', CHECKPOINT_20_POSITIVE: 'blue', FORWARD_WEAK: 'orange', WAITING_20_DAYS: 'processing', INVALID_BASELINE: 'red' })[value] || 'default';
  }
  function isLegacyResearchForward(value = {}) {
    if (!value?.baselineValidationRunId) return false;
    return !value.strategyVersionId
      || !value.checksumProtocolVersion
      || !value.baselineConfigurationChecksum
      || !value.baselineEvidenceChecksum
      || !value.evidenceChecksum;
  }
  function researchCheckpointRemaining(value = {}) {
    return Math.max(0, 20 - Number(value.availableDateCount || 0));
  }
  function researchOutcomeLabel(value) {
    return ({ MATURE: '已成熟', PARTIAL: '部分成熟', PENDING: '待成熟' })[value] || '待确认';
  }
  function recommendationTrainingRange(result = {}) {
    if (!result.trainingStartDate || !result.trainingEndDate) return '暂无有效验证';
    return result.trainingStartDate + ' 至 ' + result.trainingEndDate;
  }
  function fundamentalSegmentDescription(code) {
    return code === 'FUNDAMENTAL_FINANCIAL'
      ? 'ROE为核心，结合营收与净利润增长；不套用普通企业负债率与利润率阈值'
      : '至少三项指标，并同时具备经营成长类与现金流、负债或利润率质量类证据';
  }
  function availableEvidenceCount(items = []) {
    return items.filter((item) => item.evidenceStatus === 'AVAILABLE').length;
  }
  function factorEvidenceLabel(value) {
    return ({ AVAILABLE: '证据可用', INSUFFICIENT: '样本不足', MISSING: '证据缺失', FROZEN_COVERAGE: '覆盖不足已冻结' })[value] || '待确认';
  }
  function factorEvidenceColor(value) {
    return ({ AVAILABLE: 'blue', INSUFFICIENT: 'orange', MISSING: 'default', FROZEN_COVERAGE: 'gold' })[value] || 'default';
  }
  function signedWeightChange(value) {
    const number = Number(value || 0);
    return number > 0 ? '+' + number : String(number);
  }
  function weightChangeClass(value) {
    const number = Number(value || 0);
    return { positive: number > 0, negative: number < 0, neutral: number === 0 };
  }
  function recommendationRuleItems(config = {}) {
    return [
      { label: '买/持/卖：', value: `${config.buyScore || 0}/${config.holdScore || 0}/${config.sellScore || 0}` },
      { label: '减仓：', value: `${config.reducePositionPct || 0}%` },
      { label: '止损：', value: `${config.atrStopMultiplier || 0}ATR` },
      { label: '止盈：', value: `${config.atrTakeProfitMultiplier || 0}ATR` },
      { label: '持仓：', value: `${config.maxHoldingDays || 0}天` },
      { label: '冷却：', value: `${config.cooldownDays || 0}天` },
    ];
  }
  function recommendationReasonList(item) {
    const reasons = (item?.reasons || []).filter(Boolean);
    return reasons.length ? reasons.slice(0, 3) : ['暂无额外说明；请结合分层验证、滚动验证和实际样本外表现确认。'];
  }
  function recommendationColor(code) { return ({ ROBUST: 'green', BALANCED: 'blue', AGGRESSIVE: 'volcano' })[code] || 'default'; }
  function recommendationBacktests(item) { return [item?.backtest, item?.outOfSampleBacktest].filter(Boolean); }
  function metricNumber(value) { return value === undefined || value === null ? '--' : Number(value).toFixed(2); }
  function metricFour(value) { return value === undefined || value === null ? '--' : Number(value).toFixed(4); }
  function pctText(value) { return value === undefined || value === null ? '--' : Number(value).toFixed(2) + '%'; }
  function ratePct(value) { return value === undefined || value === null ? '--' : (Number(value) * 100).toFixed(3) + '%'; }
  function shortFingerprint(value) { return value ? `${String(value).slice(0, 10)}…` : '--'; }
  function durationText(value) {
    const milliseconds = Number(value);
    if (!Number.isFinite(milliseconds) || milliseconds < 0) return '耗时未记录';
    if (milliseconds < 1000) return `耗时 ${milliseconds}ms`;
    if (milliseconds < 60000) return `耗时 ${(milliseconds / 1000).toFixed(1)}秒`;
    return `耗时 ${(milliseconds / 60000).toFixed(1)}分钟`;
  }
  function horizonTotal(horizon) { return (horizon?.factors || []).find((item) => item.factorCode === 'TOTAL'); }
  function effectiveSpread(item) { return item?.netSpreadPct ?? item?.spreadPct; }
  function benchmarkName(value) {
    return ({
      '000300.SH': '沪深300',
      '000905.SH': '中证500',
      '000852.SH': '中证1000',
      '000016.SH': '上证50',
      '000010.SH': '上证180',
      '399330.SZ': '深证100',
      '000688.SH': '科创50',
      '399006.SZ': '创业板指',
      '399673.SZ': '创业板50',
      '899050.BJ': '北证50',
    })[value] || value || '未设置';
  }
  function benchmarkStatusLabel(value) { return ({ AVAILABLE: '真实指数覆盖充足', PARTIAL: '指数部分覆盖', MISSING: '指数缺失已降级' })[value] || '状态未知'; }
  function benchmarkStatusText(horizon) {
    const coverage = horizon?.benchmarkCoveragePct;
    const coverageText = coverage === undefined || coverage === null ? '' : '覆盖 ' + Number(coverage).toFixed(2) + '%';
    return benchmarkName(horizon?.benchmarkCode) + coverageText + '，' + benchmarkStatusLabel(horizon?.benchmarkStatus);
  }
  function isCrossSectionMethod(result) { return String(result?.methodVersion || '').startsWith('CROSS_SECTION_V'); }
  function layerMethodLabel(result) { return isCrossSectionMethod(result) ? `横截面相对收益 ${result.methodVersion.replace('CROSS_SECTION_', '')}` : '历史绝对收益口径'; }
  function historicalStatusLabel(status) { return ({ AVAILABLE: '历史状态可用', PARTIAL: '部分状态覆盖', INFERRED: '历史状态推断' })[status] || '状态待确认'; }
  function historicalStatusColor(status) { return status === 'AVAILABLE' ? 'green' : status === 'PARTIAL' ? 'blue' : 'orange'; }
  function tradingCalendarLabel(status) { return status === 'QUOTE_RECOVERED' ? '行情恢复' : status === 'OFFICIAL_WITH_QUOTE_REPAIR' ? '正式日历' : '待确认'; }
  function factorAuditLabel(status) { return ({ CONSISTENT_POSITIVE: '持续正向', MIXED: '方向混合', NEGATIVE: '持续负向', INSUFFICIENT: '样本不足' })[status] || '待确认'; }
  function factorAuditColor(status) { return ({ CONSISTENT_POSITIVE: 'green', MIXED: 'orange', NEGATIVE: 'red', INSUFFICIENT: 'default' })[status] || 'default'; }
  function factorWindowDirectionLabel(status) { return ({ POSITIVE: '正向', NEUTRAL: '接近零', NEGATIVE: '反向', INSUFFICIENT: '样本不足' })[status] || '旧批次未计算'; }
  function layerAlertType(result) {
    const totalItem = horizonTotal(activeHorizonResult.value);
    const walkForwardReady = result?.walkForwardValidation?.conclusion === 'READY_FOR_FORWARD';
    return isCrossSectionMethod(result)
      && Number(totalItem?.spreadPct || 0) > 0
      && Number(effectiveSpread(totalItem) || 0) > 0
      && Number(totalItem?.rankIcMean || 0) > 0
      && walkForwardReady ? 'success' : 'warning';
  }
  function versionEvidence(record) {
    return versionEvidenceMap.value[String(record.versionId)] || [];
  }
  function decorateLayerRunEvidence(run) {
    const result = safeJson(run.resultJson);
    const resultParseFailed = Boolean(run.resultJson) && !result;
    const totalItem = (result?.factors || []).find((item) => item.factorCode === 'TOTAL');
    const experimentContext = result?.experimentContext || null;
    const riskTags = [];
    if (resultParseFailed) riskTags.push('结果解析失败');
    if (Number(run.totalObservationCount || 0) < 100) riskTags.push('样本不足');
    if (Number(run.totalSpreadPct || 0) <= 0) riskTags.push('高分未跑赢');
    if (isCrossSectionMethod(result) && Number(totalItem?.rankIcMean || 0) <= 0) riskTags.push('RankIC为负');
    if (isCrossSectionMethod(result) && totalItem?.icir !== null && totalItem?.icir !== undefined && Number(totalItem.icir) < 0) riskTags.push('ICIR为负');
    if (result?.parameterSensitivityRisk) riskTags.push('参数敏感');
    if ((result?.groupStabilities || []).some((item) => Number(item.observationCount || 0) >= 100 && Number(item.spreadPct || 0) <= 0)) riskTags.push('分组不稳');
    if ((result?.walkForwardValidation?.factorAblations || []).some((item) => item.status === 'REMOVAL_IMPROVES')) riskTags.push('因子消融改善');
    if (result?.walkForwardValidation?.conclusion === 'NEED_MORE_DATA') riskTags.push('Walk-forward窗口不足');
    if (result?.walkForwardValidation?.conclusion === 'UNSTABLE') riskTags.push('Walk-forward未通过');
    if (result?.walkForwardValidation?.conclusion === 'SEARCH_FROZEN') riskTags.push('覆盖不足已冻结搜索');
    const negativeFactorNames = (result?.factorDirectionAudits || [])
      .filter((item) => item.status === 'NEGATIVE')
      .map((item) => item.factorName || item.factorCode)
      .filter(Boolean);
    if (negativeFactorNames.length) riskTags.push('存在持续负向因子');
    if ((result?.factorScoreDistributionAudits || []).some((item) => !['HEALTHY', 'INSUFFICIENT'].includes(item.status))) riskTags.push('因子标准化异常');
    return {
      ...run,
      resultParseFailed,
      methodVersion: result?.methodVersion || null,
      methodName: resultParseFailed ? '结果解析失败' : result?.methodName || '历史绝对收益口径',
      benchmarkCode: result?.benchmarkCode,
      benchmarkStatus: result?.benchmarkStatus,
      factorConfigFingerprint: experimentContext?.factorConfigFingerprint || result?.factorConfigFingerprint,
      experimentProtocolVersion: experimentContext?.protocolVersion,
      dataCutoffDate: experimentContext?.dataCutoffDate,
      effectiveStartDate: experimentContext?.effectiveStartDate,
      effectiveEndDate: experimentContext?.effectiveEndDate,
      executionDurationMillis: experimentContext?.executionDurationMillis,
      experimentRoundTripCostRate: experimentContext?.parameterSnapshot?.roundTripCostRate ?? result?.roundTripCostRate,
      experimentParameterSummary: experimentContext?.parameterSnapshot
        ? JSON.stringify(experimentContext.parameterSnapshot)
        : null,
      totalRankIcMean: totalItem?.rankIcMean,
      totalIcir: totalItem?.icir,
      totalPositiveIcRatePct: totalItem?.positiveIcRatePct,
      totalMonotonicityPct: totalItem?.monotonicityPct,
      negativeFactorNames,
      riskTags: riskTags.slice(0, 4),
    };
  }
  function safeJson(value) {
    if (!value) return null;
    try { return JSON.parse(value); } catch (e) { return null; }
  }
  function riskTagColor(value) { return ({ 样本不足: 'orange', 高分未跑赢: 'red', 结果解析失败: 'red', RankIC为负: 'red', ICIR为负: 'volcano', 参数敏感: 'volcano', 分组不稳: 'purple', 因子消融改善: 'volcano', 'Walk-forward窗口不足': 'orange', 'Walk-forward未通过': 'red', 存在持续负向因子: 'red', 因子标准化异常: 'volcano', 缺少滚动验证: 'orange', 滚动验证未通过: 'red', 滚动参数敏感: 'volcano', 超额收益不足: 'red', 缺少分层验证: 'orange', 分层样本不足: 'orange', 分层参数敏感: 'volcano', '环境/行业不稳': 'purple', 本地回测样本不足: 'orange', 回测验证失败: 'red', 回测标的样本偏少: 'orange', 回测天数偏少: 'orange', 交易样本偏少: 'orange', 收益依赖少数交易: 'volcano', 回撤偏大: 'red', 样本外回撤偏大: 'red', 盈亏结构偏弱: 'purple', 盈亏比样本偏少: 'volcano', 历史未跑赢基准: 'red', 样本外收益偏弱: 'red', 样本外未跑赢基准: 'red', 样本外交易偏少: 'orange', 更容易集中到热门行业: 'volcano' })[value] || 'default'; }
  async function loadVersions() {
    const result = await runPreservingRequest(
      () => quantDecisionApi.listStrategyVersions(),
      versions.value,
      '策略版本加载失败，已保留当前列表',
    );
    versions.value = result.data || [];
    if (!result.ok) message.error(result.message);
    const maxPage = Math.max(1, Math.ceil(filteredVersions.value.length / versionPageSize.value));
    versionPage.value = Math.min(versionPage.value, maxPage);
  }
  function handleVersionTableChange(pagination) {
    const next = normalizePaginationChange(pagination, 1, 5);
    versionPage.value = next.page;
    versionPageSize.value = next.pageSize;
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
  function openEvidenceChain(record) {
    evidenceRecord.value = record;
    evidenceVisible.value = true;
  }
  function buildEvidenceSummary(record, runs) {
    if (!record) return [];
    const latest = runs?.[0];
    const riskCount = (runs || []).reduce((sum, run) => sum + (run.riskTags || []).length, 0);
    const positiveCount = (runs || []).filter((run) => Number(run.totalSpreadPct || 0) > 0).length;
    const crossSection = isCrossSectionMethod(latest);
    const parseFailed = Boolean(latest?.resultParseFailed);
    return [
      { label: '验证批次', value: `${runs?.length || 0} 次`, tip: latest ? `最近 ${latest.startDate} 至 ${latest.endDate}` : '暂无关联验证批次', level: runs?.length ? 'ok' : 'warn' },
      { label: parseFailed ? '历史摘要高低差' : crossSection ? '相对高低差' : '旧口径高低差', value: latest ? signedPct(latest.totalSpreadPct) : '--', tip: parseFailed ? '完整结果解析失败，此处仅展示数据库摘要字段，不作为启用证据' : crossSection ? '每日横截面高分组相对收益 - 低分组相对收益' : '历史绝对收益口径，不与当前横截面结果直接比较', level: !parseFailed && Number(latest?.totalSpreadPct || 0) > 0 ? 'ok' : 'warn' },
      { label: '最近 RankIC', value: crossSection ? metricNumber(latest.totalRankIcMean) : '--', tip: parseFailed ? '结果JSON解析失败，无法读取RankIC明细' : crossSection ? `ICIR ${metricNumber(latest.totalIcir)} · 正IC ${pctText(latest.totalPositiveIcRatePct)}` : '旧批次未计算因子与未来收益的RankIC', level: crossSection && Number(latest.totalRankIcMean || 0) > 0 ? 'ok' : 'warn' },
      { label: '观察样本', value: latest ? `${latest.totalObservationCount || 0} 条` : '--', tip: latest ? `${latest.sampleSecurityCount || 0} 个标的参与` : '样本不足时不宜直接启用', level: Number(latest?.totalObservationCount || 0) >= 100 ? 'ok' : 'warn' },
      { label: '正向次数', value: `${positiveCount}/${runs?.length || 0}`, tip: '最近批次中高分组跑赢低分组的次数', level: positiveCount >= Math.max(1, Math.ceil((runs?.length || 0) / 2)) ? 'ok' : 'warn' },
      { label: '风险标签', value: `${riskCount} 个`, tip: riskCount ? '存在样本、收益或稳定性风险，需要人工复核' : '最近证据未发现明显风险标签', level: riskCount ? 'warn' : 'ok' },
      { label: '启用状态', value: record.activationAllowed ? '允许' : '受限', tip: record.activationBlockReason || record.validationNote || '以滚动验证和人工风险确认为准', level: record.activationAllowed ? 'ok' : 'warn' },
    ];
  }
  function buildEvidenceDecision(record, runs) {
    if (!record) return { type: 'info', message: '请选择策略版本', description: '' };
    if (!runs?.length) return { type: 'warning', message: '证据不足，不建议直接启用', description: '该版本暂无因子分层验证批次。建议先执行分层收益验证，至少覆盖股票、ETF、可转债等目标范围和多个日期窗口。' };
    const latest = runs[0];
    const risks = runs.flatMap((run) => run.riskTags || []);
    if (latest.resultParseFailed) return { type: 'error', message: '最近批次结果解析失败', description: '验证任务已经完成，但历史结果 JSON 损坏，不能作为策略启用证据。请更新后端后重新执行一次验证。' };
    if (!isCrossSectionMethod(latest)) return { type: 'warning', message: '最近批次仍是历史旧口径', description: '旧批次把不同交易日的绝对收益混合分层，不能作为新策略启用的主要证据。请按当前横截面方法重新验证。' };
    if (Number(latest.totalRankIcMean || 0) <= 0) return { type: 'warning', message: '最近 RankIC 不支持直接启用', description: '综合评分与未来相对收益的每日横截面排序关系不为正，应先扩大样本或调整参数。' };
    if (Number(latest.totalSpreadPct || 0) <= 0) return { type: 'warning', message: '最近相对高低差不支持直接启用', description: '每日横截面高分组没有稳定跑赢低分组，应先调整参数或扩大样本。' };
    if (risks.includes('参数敏感') || risks.includes('分组不稳')) return { type: 'warning', message: '可观察，不宜直接重仓使用', description: '该版本存在参数敏感或分组不稳标签，建议先进入模拟盘/小仓位观察，并持续做样本外验证。' };
    if (Number(latest.totalObservationCount || 0) < 100) return { type: 'warning', message: '样本偏少，建议补充验证', description: '最近验证样本不足 100 条，结论容易受个别标的影响。建议扩大样本或延长验证区间。' };
    return { type: 'success', message: '横截面证据相对完整，可进入模拟观察流程', description: '最近验证的相对高低差和RankIC均为正，且未发现明显稳定性风险。仍需结合严格滚动验证、交易成本和实盘观察，不代表收益承诺。' };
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
  function applyLayerValidationResult(result) {
    if (!result) return;
    layerResult.value = result;
    const horizons = result.horizonResults || [];
    selectedHorizon.value = horizons.some((item) => Number(item.holdingDays) === Number(layerForm.holdingDays))
      ? Number(layerForm.holdingDays)
      : Number(horizons[0]?.holdingDays || layerForm.holdingDays);
  }
  function stopLayerPolling() {
    if (layerPollingTimer) window.clearTimeout(layerPollingTimer);
    layerPollingTimer = null;
  }
  function scheduleLayerPolling() {
    stopLayerPolling();
    if (!pageActive) return;
    layerPollingTimer = window.setTimeout(() => loadLayerValidationTaskStatus(true), 3000);
  }
  async function loadLayerValidationTaskStatus(notify = false) {
    try {
      const task = (await quantDecisionApi.getFactorLayerValidationTaskStatus()).data || {};
      layerTaskStatus.value = task;
      layerLoading.value = Boolean(task.running);
      if (task.running) {
        scheduleLayerPolling();
        return;
      }
      stopLayerPolling();
      if (task.status === 'SUCCESS' && task.result) {
        applyLayerValidationResult(task.result);
        await loadLayerHistory();
        if (notify) message.success(task.message || '横截面因子验证完成');
      } else if (['FAILED', 'PAUSED'].includes(task.status) && notify) {
        message[task.status === 'FAILED' ? 'error' : 'warning'](task.message || backgroundTaskStatusText(task.status));
      }
    } catch (error) {
      if (layerLoading.value) scheduleLayerPolling();
    }
  }
  async function runLayerValidation() {
    if (!validateConfigBeforeVersion()) return;
    const [startDate, endDate] = layerDateRange.value || [];
    const strategyVersionId = form.versionId || activeVersion.value?.versionId || null;
    layerLoading.value = true;
    try {
      const response = await quantDecisionApi.startFactorLayerValidation({
        ...layerForm,
        roundTripCostRate: Number(layerCostPct.value || 0) / 100,
        strategyVersionId,
        startDate: startDate || undefined,
        endDate: endDate || undefined,
      });
      layerTaskStatus.value = response.data || { running: true, status: 'RUNNING', message: '横截面因子验证正在后台运行' };
      message.success('验证任务已提交，可在当前页面等待结果');
      scheduleLayerPolling();
    } catch (error) {
      layerLoading.value = false;
      throw error;
    }
  }
  function groupDimensionColor(value) { return ({ MARKET_ENV: 'gold', INDUSTRY: 'blue', STYLE: 'purple', MARKET_CAP: 'orange', LIQUIDITY: 'cyan', LIQUIDITY_PROXY: 'cyan', SECURITY_TYPE: 'green' })[value] || 'default'; }
  async function loadLayerHistory() {
    layerHistoryLoading.value = true;
    try {
      const result = await runPreservingRequest(
        () => quantDecisionApi.getFactorLayerHistory(60),
        layerHistory.value,
        '验证批次加载失败，已保留当前列表',
      );
      layerHistory.value = result.ok ? (result.data || []).map(decorateLayerRunEvidence) : result.data;
      if (!result.ok) message.error(result.message);
      const maxPage = Math.max(1, Math.ceil(layerHistory.value.length / layerHistoryPageSize.value));
      layerHistoryPage.value = Math.min(layerHistoryPage.value, maxPage);
    }
    finally { layerHistoryLoading.value = false; }
  }
  function handleLayerHistoryTableChange(pagination) {
    const next = normalizePaginationChange(pagination, 1, 10);
    layerHistoryPage.value = next.page;
    layerHistoryPageSize.value = next.pageSize;
  }
  function securityTypeLabel(value) { return ({ STOCK: '股票', ETF: 'ETF', CONVERTIBLE_BOND: '可转债', ALL: '全部' })[value] || value || '--'; }
  function signedPct(value) { return value === undefined || value === null ? '--' : `${Number(value) > 0 ? '+' : ''}${Number(value).toFixed(2)}%`; }
  function formatDateTime(value) { return value ? dayjs(value).format('YYYY-MM-DD HH:mm') : '--'; }
  async function activateVersion(record) {
    if (!canActivateStrategyVersion(record)) return message.warning(record.activationBlockReason || '该版本尚未完成模拟验证登记');
    await doActivateVersion(record);
  }
  function openPaperValidation(record) {
    paperValidationRecord.value = record;
    paperValidationForm.reviewComment = '';
    paperValidationVisible.value = true;
  }
  async function submitPaperValidation() {
    const record = paperValidationRecord.value;
    const comment = paperValidationForm.reviewComment.trim();
    if (!record) return message.warning('请选择策略版本');
    const validationMessage = validateReviewComment(comment);
    if (validationMessage) return message.warning(validationMessage);
    paperValidationSaving.value = true;
    try {
      await quantDecisionApi.markStrategyPaperValidated(record.versionId, { reviewComment: comment });
      message.success(`“${record.versionName}”已登记为模拟验证通过`);
      paperValidationVisible.value = false;
      await loadVersions();
    } finally {
      paperValidationSaving.value = false;
    }
  }
  function openDemotion(record) {
    if (!demotionFallbackVersions.value.length) return message.warning('没有可回退的模拟验证通过版本');
    demotionRecord.value = record;
    demotionForm.fallbackVersionId = demotionFallbackVersions.value[0].versionId;
    demotionForm.reason = '';
    demotionVisible.value = true;
  }
  async function submitDemotion() {
    const record = demotionRecord.value;
    const reason = demotionForm.reason.trim();
    if (!record || !demotionForm.fallbackVersionId) return message.warning('请选择回退版本');
    if (reason.length < 10) return message.warning('请填写至少10个字符的降级原因');
    demotionSaving.value = true;
    try {
      await quantDecisionApi.demoteStrategyVersion(record.versionId, {
        fallbackVersionId: demotionForm.fallbackVersionId,
        reason,
      });
      message.success(`“${record.versionName}”已降级并切换到回退版本`);
      demotionVisible.value = false;
      await load();
    } finally {
      demotionSaving.value = false;
    }
  }
  async function doActivateVersion(record) {
    await quantDecisionApi.activateStrategyVersion(record.versionId);
    message.success(`已启用“${record.versionName}”`);
    await load();
  }
  function scheduleMarketCapPolling() {
    if (marketCapPollingTimer) clearTimeout(marketCapPollingTimer);
    marketCapPollingTimer = null;
    if (!pageActive || (!marketCapStatus.value.running && !marketCapStatus.value.coverage?.calculating)) return;
    marketCapPollingTimer = setTimeout(() => loadMarketCapStatus(false), 3000);
  }
  async function loadMarketCapStatus(showLoading = true) {
    showLoading = showLoading === true;
    if (showLoading) marketCapStatusLoading.value = true;
    try {
      const response = await quantApi.getMarketCapBackfillStatus();
      marketCapStatus.value = response?.data || marketCapStatus.value;
      // 主动刷新只启动一次后台聚合；后续轮询读取缓存状态，不重复扫描数百万行。
      const coverageCalculating = marketCapStatus.value.coverage?.calculating;
      if (!marketCapStatus.value.running && (showLoading || coverageCalculating)) {
        const coverageResponse = await quantApi.getMarketCapCoverage({ refresh: showLoading });
        marketCapStatus.value = {
          ...marketCapStatus.value,
          coverage: coverageResponse?.data || marketCapStatus.value.coverage,
        };
      }
    } finally {
      marketCapStatusLoading.value = false;
      scheduleMarketCapPolling();
    }
  }
  async function runMarketCapAction(action, successText) {
    marketCapActionLoading.value = true;
    try {
      await action();
      message.success(successText);
      await loadMarketCapStatus(false);
    } finally {
      marketCapActionLoading.value = false;
    }
  }
  function startMarketCapBackfill() {
    return runMarketCapAction(() => quantApi.startMarketCapBackfill(marketCapCount.value), '评分日市值全市场回填已启动');
  }
  function pauseMarketCapBackfill() {
    return runMarketCapAction(() => quantApi.pauseMarketCapBackfill(), '暂停请求已提交');
  }
  function resumeMarketCapBackfill() {
    return runMarketCapAction(() => quantApi.resumeMarketCapBackfill(), '评分日市值回填已继续');
  }
  function retryMarketCapBackfill() {
    return runMarketCapAction(() => quantApi.retryMarketCapBackfill(), '失败标的重试已启动');
  }
  async function copyVersion(record) { await quantDecisionApi.copyStrategyVersion(record.versionId); message.success('版本副本已创建'); await loadVersions(); }
  async function deleteVersion(record) { await quantDecisionApi.deleteStrategyVersion(record.versionId); message.success('策略版本已删除'); await loadVersions(); }
  watch(versionKeyword, () => { versionPage.value = 1; });
  onMounted(async () => {
    pageActive = true;
    await load();
    await loadLayerHistory();
    await loadLayerValidationTaskStatus(false);
    await loadMarketCapStatus(false);
    pageMounted.value = true;
  });
  onActivated(() => {
    if (pageActive) return;
    pageActive = true;
    if (pageMounted.value) {
      loadVersions();
      loadLayerValidationTaskStatus(false);
      loadResearchForwardTaskStatus(false);
      loadMarketCapStatus(false);
      if (mlConsoleVisible.value) loadMlTrainingStatus();
    }
  });
  function stopPagePolling() {
    pageActive = false;
    stopMlPolling();
    stopLayerPolling();
    stopResearchForwardPolling();
    if (marketCapPollingTimer) clearTimeout(marketCapPollingTimer);
    marketCapPollingTimer = null;
  }
  onDeactivated(stopPagePolling);
  onBeforeUnmount(stopPagePolling);
</script>

<style scoped lang="less">
  .factor-config-page { min-height: 100%; padding: 20px 24px 36px; background: #f5f7f9; color: #20242a; }
  .market-cap-backfill-block { margin-top: 16px; padding: 16px; border: 1px solid #d9e5f5; border-radius: 8px; background: #f8fbff; }
  .market-cap-backfill-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; margin-bottom: 12px; }
  .market-cap-backfill-header h3 { margin: 0; }
  .market-cap-backfill-header p { margin: 4px 0 0; color: #737b86; }
  .market-cap-actions { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: 8px; }
  .market-cap-actions :deep(.ant-input-number) { width: 108px; }
  .market-cap-summary { display: grid; grid-template-columns: repeat(auto-fit, minmax(145px, 1fr)); margin-top: 12px; border: 1px solid #e2e9f3; border-radius: 6px; overflow: hidden; background: #fff; }
  .market-cap-summary span { padding: 10px 12px; border-right: 1px solid #edf1f6; }
  .market-cap-summary span:last-child { border-right: 0; }
  .market-cap-summary em { display: block; color: #818995; font-size: 12px; font-style: normal; }
  .market-cap-summary b { display: block; margin-top: 3px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .market-cap-failures { display: flex; flex-direction: column; gap: 4px; max-height: 240px; margin-top: 10px; overflow: auto; color: #b42318; font-size: 12px; }
  .market-cap-failures span { overflow-wrap: anywhere; }
  .market-cap-skips { color: #946200; }
  .page-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 24px; margin-bottom: 16px; }
  .page-title h1 { margin: 0; font-size: 22px; letter-spacing: 0; }
  .page-title p { margin: 4px 0 0; color: #707780; }
  .header-actions { flex-shrink: 0; }
  .ml-console { display: flex; flex-direction: column; gap: 18px; }
  .ml-console-section { padding: 0 0 18px; border-bottom: 1px solid #e6e9ed; }
  .ml-console-section:last-child { border-bottom: 0; }
  .ml-section-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; margin: 4px 0 14px; }
  .ml-section-head h3 { margin: 0; font-size: 16px; }
  .ml-section-head p { margin: 4px 0 0; color: #737b86; }
  .ml-training-form :deep(.ant-form-item) { margin-bottom: 10px; }
  .ml-task-summary { display: grid; grid-template-columns: 2fr repeat(4, minmax(0, 1fr)); margin-top: 4px; border: 1px solid #e4e8ed; border-radius: 6px; overflow: hidden; }
  .ml-task-summary span { min-width: 0; padding: 10px 12px; border-right: 1px solid #edf0f3; }
  .ml-task-summary span:last-child { border-right: 0; }
  .ml-task-summary em { display: block; color: #818995; font-size: 12px; font-style: normal; }
  .ml-task-summary b { display: block; margin-top: 3px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-weight: 600; }
  .ml-validation-alert { margin-top: 12px; }
  .ml-artifact-actions { display: flex; align-items: center; justify-content: space-between; gap: 16px; margin-top: 12px; padding: 10px 12px; background: #f7f9fb; border: 1px solid #e5e9ee; border-radius: 6px; }
  .ml-artifact-actions span { display: block; color: #818995; font-size: 12px; }
  .ml-artifact-actions strong { display: block; margin-top: 2px; word-break: break-all; }
  .ml-training-logs { max-height: 260px; margin: 12px 0 0; padding: 12px; overflow: auto; background: #15181d; color: #d7dde6; border-radius: 6px; font-size: 12px; line-height: 1.65; white-space: pre-wrap; word-break: break-all; }
  .ml-import-row { display: grid; grid-template-columns: minmax(0, 1fr) 132px; align-items: stretch; gap: 12px; margin-bottom: 14px; }
  .ml-import-row > .ant-btn { height: 100%; min-height: 92px; }
  .ml-import-row :deep(.ant-upload-drag) { min-height: 92px; padding: 8px; }
  .ml-import-row :deep(.ant-upload-drag-icon) { margin-bottom: 2px; }
  .ml-import-row :deep(.ant-upload-drag-icon .anticon) { font-size: 25px; }
  .ml-version-table strong, .ml-version-table small { display: block; }
  .ml-version-table small { max-width: 210px; margin-top: 2px; color: #8a929d; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .status-strip { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); width: 100%; margin: 16px auto 0; border: 1px solid #e0e5eb; border-radius: 6px; background: #fff; overflow: hidden; }
  .status-item { min-width: 0; min-height: 88px; padding: 15px 18px; border-right: 1px solid #edf0f3; display: flex; flex-direction: column; justify-content: center; }
  .status-item:last-child { border-right: 0; }
  .status-item > span { color: #707780; font-size: 12px; }
  .status-item > div { display: flex; align-items: center; gap: 8px; margin-top: 5px; }
  .status-item strong { display: block; margin-top: 5px; font-size: 18px; line-height: 1.35; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .status-item > div strong { margin-top: 0; }
  .status-item strong.invalid { color: #cf1322; }
  .status-item small { margin-top: 2px; color: #8b9199; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .recommendation-panel { margin: 16px auto 0; padding: 18px; border: 1px solid #dde5ef; border-radius: 16px; background: linear-gradient(180deg, #ffffff 0%, #fbfcff 100%); box-shadow: 0 12px 28px rgba(31, 45, 61, .05); }
  .recommendation-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 18px; margin-bottom: 14px; }
  .recommendation-title-block { min-width: 0; }
  .recommendation-eyebrow { display: inline-flex; align-items: center; width: fit-content; padding: 3px 9px; border-radius: 999px; background: #fff1f0; color: #b42330; font-size: 12px; font-weight: 600; }
  .recommendation-head h2 { margin: 8px 0 5px; color: #172033; font-size: 20px; line-height: 1.25; }
  .recommendation-head p { max-width: 880px; margin: 0; color: #68717d; line-height: 1.65; }
  .recommendation-refresh { flex: none; margin-top: 4px; }
  .recommendation-overview { margin-bottom: 16px; display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 10px; }
  .recommendation-overview-item { min-width: 0; padding: 12px 13px; border: 1px solid #e7edf4; border-radius: 12px; background: #fff; box-shadow: 0 6px 16px rgba(31, 45, 61, .035); display: flex; flex-direction: column; gap: 4px; }
  .recommendation-overview-item span { color: #7a8089; font-size: 12px; }
  .recommendation-overview-item strong { color: #172033; font-size: 18px; line-height: 1.2; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .recommendation-overview-item small { color: #8b929c; line-height: 1.45; display: -webkit-box; overflow: hidden; -webkit-box-orient: vertical; -webkit-line-clamp: 2; }
  .recommendation-overview-item.ok { border-top: 3px solid #168f63; }
  .recommendation-overview-item.warn { border-top: 3px solid #d46b08; }
  .recommendation-method-strip { margin: -4px 0 16px; padding: 9px 12px; border: 1px solid #e6ebf1; border-radius: 10px; background: #f7f9fc; display: flex; align-items: center; flex-wrap: wrap; gap: 8px 18px; }
  .recommendation-method-strip span { display: inline-flex; align-items: center; gap: 5px; color: #525b66; font-size: 12px; }
  .recommendation-method-strip em { color: #8a929c; font-style: normal; }
  .recommendation-method-strip b { color: #263142; font-weight: 600; }
  .recommendation-readiness { margin: 0 0 16px; padding: 14px; border: 1px solid #d9eadf; border-left: 4px solid #168f63; border-radius: 10px; background: #f6fffa; }
  .recommendation-readiness.blocked { border-color: #f1d3d3; border-left-color: #cf1322; background: #fff8f7; }
  .recommendation-readiness-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; }
  .recommendation-readiness-head > div { display: flex; flex-direction: column; gap: 3px; }
  .recommendation-readiness-head span { color: #7a8089; font-size: 12px; }
  .recommendation-readiness-head strong { color: #172033; font-size: 17px; }
  .recommendation-readiness-metrics { margin-top: 12px; display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px; }
  .recommendation-readiness-metrics > span { min-width: 0; padding: 9px 10px; border: 1px solid rgba(23, 143, 99, .14); border-radius: 8px; background: rgba(255, 255, 255, .86); display: flex; flex-direction: column; gap: 2px; }
  .recommendation-readiness.blocked .recommendation-readiness-metrics > span { border-color: rgba(207, 19, 34, .12); }
  .recommendation-readiness-metrics em { color: #7a8089; font-size: 12px; font-style: normal; }
  .recommendation-readiness-metrics b { color: #172033; font-size: 16px; }
  .recommendation-readiness-metrics small { min-width: 0; color: #7c858f; line-height: 1.4; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .forward-readiness-panel { margin: 0 0 16px; padding: 14px; border: 1px solid #dbe5ef; border-left: 4px solid #1677ff; border-radius: 10px; background: #f8fbff; }
  .forward-readiness-panel > header { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; }
  .forward-panel-heading { min-width: 0; flex: 1; display: flex; flex-direction: column; gap: 3px; }
  .forward-panel-heading > strong { color: #172033; font-size: 16px; }
  .forward-panel-heading > span { color: #7a8089; font-size: 12px; line-height: 1.5; overflow-wrap: anywhere; }
  .forward-panel-actions { flex: none; }
  .forward-panel-actions :deep(.ant-space-item) { display: flex; align-items: center; }
  .forward-panel-actions :deep(.ant-tag) { margin-inline-end: 0; }
  .promotion-readiness-panel { border-left-color: #389e0d; background: #fbfdf9; }
  .promotion-readiness-alert { margin: 12px 0; }
  .research-forward-legacy-alert { margin: 12px 0 0; }
  .promotion-freshness { margin: 0 0 12px; display: flex; flex-wrap: wrap; align-items: center; gap: 8px 18px; color: #697480; font-size: 12px; }
  .promotion-freshness strong { color: #273442; }
  .promotion-freshness :deep(.ant-tag) { margin: 0; }
  .promotion-gate-table { margin-top: 12px; }
  .promotion-latest-review { display: grid; grid-template-columns: auto minmax(0, 1fr) auto; align-items: center; gap: 10px; margin-top: 12px; padding: 10px 12px; border: 1px solid #dfe7d9; border-radius: 6px; background: #fff; }
  .promotion-latest-review strong { min-width: 0; overflow-wrap: anywhere; }
  .promotion-latest-review span { color: #7a8089; font-size: 12px; white-space: nowrap; }
  .promotion-review-form { margin-top: 16px; }
  .forward-readiness-metrics { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 8px; margin: 12px 0; }
  .forward-readiness-metrics > div { min-width: 0; padding: 9px 10px; border: 1px solid #e3edf7; border-radius: 8px; background: #fff; }
  .forward-readiness-metrics span, .forward-readiness-metrics small { display: block; color: #7a8089; font-size: 12px; }
  .forward-readiness-metrics strong { display: block; margin: 4px 0 2px; color: #172033; font-size: 18px; }
  .forward-readiness-metrics small { line-height: 1.5; overflow-wrap: anywhere; }
  .research-forward-explain { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px; margin: 10px 0 0; }
  .research-forward-explain > div { min-width: 0; padding: 9px 10px; border: 1px dashed #c8dcf3; border-radius: 8px; background: #fff; }
  .research-forward-explain strong { display: block; margin-bottom: 4px; color: #27476b; font-size: 12px; }
  .research-forward-explain span { display: block; color: #66717e; font-size: 12px; line-height: 1.55; }
  .research-portfolio-observation { margin-top: 12px; padding-top: 12px; border-top: 1px solid #dbe5ef; }
  .research-portfolio-summary { display: grid; grid-template-columns: repeat(6, minmax(0, 1fr)); gap: 8px; }
  .research-portfolio-summary > div { min-width: 0; padding: 8px 10px; border-left: 2px solid #91caff; background: #fff; }
  .research-portfolio-summary span, .research-portfolio-summary small { display: block; color: #7a8089; font-size: 12px; line-height: 1.5; overflow-wrap: anywhere; }
  .research-portfolio-summary strong { display: block; margin: 3px 0; color: #172033; font-size: 16px; }
  .research-portfolio-summary strong.positive { color: #168f63; }
  .research-portfolio-summary strong.negative { color: #cf1322; }
  .research-portfolio-latest { margin-top: 10px; }
  .research-portfolio-latest summary { color: #2f5f91; cursor: pointer; font-size: 13px; font-weight: 600; }
  .research-portfolio-latest-note { margin: 7px 0 0; padding: 8px 10px; border-left: 3px solid #91caff; background: #fff; color: #66717e; font-size: 12px; line-height: 1.55; }
  .research-portfolio-table-wrap { margin-top: 8px; overflow-x: auto; }
  .research-portfolio-table-wrap table { width: 100%; min-width: 720px; border-collapse: collapse; background: #fff; font-size: 12px; }
  .research-portfolio-table-wrap th, .research-portfolio-table-wrap td { padding: 7px 8px; border-bottom: 1px solid #edf1f5; text-align: left; white-space: nowrap; }
  .research-portfolio-table-wrap th { color: #68717d; font-weight: 500; background: #f4f7fa; }
  .research-portfolio-table-wrap td strong, .research-portfolio-table-wrap td small { display: block; }
  .research-portfolio-table-wrap td small { color: #8a929c; }
  .financial-audit-weak { margin-top: 8px; padding: 8px 10px; border: 1px dashed rgba(212, 136, 6, .28); border-radius: 6px; background: rgba(255, 251, 230, .66); display: flex; align-items: center; flex-wrap: wrap; gap: 6px; }
  .financial-audit-weak strong { margin-right: 2px; color: #8c5a00; font-size: 12px; }
  .financial-audit-weak span { padding: 2px 7px; border-radius: 4px; background: #fff; color: #6f5220; font-size: 12px; line-height: 20px; }
  .recommendation-readiness-list { margin-top: 9px; display: grid; grid-template-columns: 82px minmax(0, 1fr); gap: 4px 10px; color: #59636f; font-size: 12px; line-height: 1.55; }
  .recommendation-readiness-list strong { grid-row: 1 / span 20; color: #263142; }
  .recommendation-readiness-list span::before { content: '·'; margin-right: 6px; color: #8a929c; }
  .recommendation-readiness-list.danger strong, .recommendation-readiness-list.danger span::before { color: #cf1322; }
  .recommendation-readiness-list.warning strong, .recommendation-readiness-list.warning span::before { color: #d46b08; }
  .recommendation-readiness-list.action strong, .recommendation-readiness-list.action span::before { color: #1677ff; }
  .recommendation-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 14px; }
  .recommendation-empty { margin: 12px 0 4px; padding: 24px 12px; border: 1px dashed #dfe5ec; border-radius: 8px; background: #fafbfd; }
  .recommendation-card { min-width: 0; padding: 16px; border: 1px solid #e7edf4; border-top: 4px solid #8c8c8c; border-radius: 14px; background: linear-gradient(180deg, #fbfdff 0%, #f7f9fc 100%); box-shadow: 0 8px 24px rgba(31, 45, 61, .05); display: flex; flex-direction: column; gap: 12px; }
  .recommendation-card.profile-robust { border-top-color: #389e0d; }
  .recommendation-card.profile-balanced { border-top-color: #1677ff; }
  .recommendation-card.profile-aggressive { border-top-color: #d4380d; }
  .recommendation-card-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; }
  .recommendation-profile { min-width: 0; display: flex; flex-direction: column; gap: 4px; }
  .recommendation-profile span { color: #7a8089; font-size: 12px; }
  .recommendation-profile strong { font-size: 19px; color: #1f2733; letter-spacing: .2px; }
  .recommendation-profile small { color: #59636f; line-height: 1.5; }
  .recommendation-section { padding: 10px; border: 1px solid #edf1f6; border-radius: 10px; background: rgba(255, 255, 255, .78); }
  .recommendation-section.compact { padding-bottom: 8px; }
  .recommendation-section-title { margin-bottom: 8px; color: #20242a; font-size: 13px; font-weight: 600; }
  .recommendation-metrics { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px; }
  .recommendation-metrics > div { padding: 9px 10px; border: 1px solid #edf1f6; border-radius: 10px; background: #fff; display: flex; flex-direction: column; gap: 4px; }
  .recommendation-metrics span, .recommendation-rules span { color: #7a8089; font-size: 12px; }
  .recommendation-metrics strong { font-size: 18px; color: #20242a; }
  .recommendation-metrics strong.positive { color: #168f63; }
  .recommendation-metrics strong.negative { color: #cf1322; }
  .recommendation-fit-note { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 7px 10px; padding: 9px 10px; border: 1px dashed #cfe0f2; border-radius: 9px; background: #f7fbff; }
  .recommendation-fit-note > div { min-width: 0; display: flex; flex-direction: column; gap: 3px; }
  .recommendation-fit-note span { color: #68717d; font-size: 11px; }
  .recommendation-fit-note strong { color: #27476b; font-size: 12px; line-height: 1.5; overflow-wrap: anywhere; }
  .recommendation-weight-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 7px; }
  .recommendation-weight-item { padding: 8px; border-radius: 9px; background: #f3f6fa; display: flex; align-items: center; justify-content: space-between; gap: 6px; }
  .recommendation-weight-item span { color: #68717d; font-size: 12px; }
  .recommendation-weight-item strong { color: #20242a; font-size: 16px; }
  .recommendation-weight-item.major { background: #eaf4ff; box-shadow: inset 0 0 0 1px #bae0ff; }
  .recommendation-evidence-details { border: 1px solid #e5ebf2; border-radius: 10px; background: rgba(255, 255, 255, .84); overflow: hidden; }
  .recommendation-evidence-details summary { min-height: 38px; padding: 9px 11px; color: #273142; cursor: pointer; display: flex; align-items: center; justify-content: space-between; gap: 10px; font-size: 13px; font-weight: 600; list-style: none; }
  .recommendation-evidence-details summary::-webkit-details-marker { display: none; }
  .recommendation-evidence-details summary::after { content: '展开'; flex: none; color: #1677ff; font-size: 12px; font-weight: 500; }
  .recommendation-evidence-details[open] summary::after { content: '收起'; }
  .recommendation-evidence-details summary small { margin-left: auto; color: #8a929c; font-size: 12px; font-weight: 400; }
  .factor-evidence-list { padding: 0 10px 10px; display: flex; flex-direction: column; gap: 7px; }
  .factor-evidence-row { padding: 9px 10px; border: 1px solid #edf1f5; border-radius: 8px; background: #f8fafc; }
  .factor-evidence-main { display: grid; grid-template-columns: minmax(52px, 1fr) auto auto; align-items: center; gap: 8px; }
  .factor-evidence-main strong { color: #263142; font-size: 13px; }
  .factor-evidence-main span { color: #68717d; font-size: 12px; }
  .factor-evidence-main i { margin: 0 3px; color: #a0a7b0; font-style: normal; }
  .factor-evidence-main b { min-width: 24px; text-align: right; font-size: 13px; }
  .factor-evidence-main b.positive { color: #168f63; }
  .factor-evidence-main b.negative { color: #cf1322; }
  .factor-evidence-main b.neutral { color: #8b929c; }
  .factor-evidence-metrics { margin-top: 6px; display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 4px; }
  .factor-evidence-metrics span { min-width: 0; color: #8a929c; font-size: 11px; white-space: nowrap; }
  .factor-evidence-metrics b { color: #4f5966; font-weight: 600; }
  .factor-evidence-note { margin-top: 6px; display: flex; align-items: flex-start; gap: 5px; color: #68717d; font-size: 11px; line-height: 1.5; }
  .factor-evidence-note :deep(.ant-tag) { flex: none; margin-inline-end: 0; font-size: 11px; line-height: 18px; }
  .recommendation-backtest { display: flex; flex-direction: column; gap: 8px; }
  .recommendation-backtest-row { display: flex; flex-direction: column; gap: 6px; }
  .recommendation-backtest-row + .recommendation-backtest-row { padding-top: 8px; border-top: 1px dashed #dfe7f0; }
  .recommendation-backtest-title { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
  .recommendation-backtest-title strong { font-size: 13px; color: #20242a; }
  .recommendation-backtest-title span { color: #8b9199; font-size: 12px; }
  .recommendation-backtest-metrics { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 4px 10px; color: #69717c; font-size: 12px; }
  .recommendation-backtest-metrics span:last-child { grid-column: 1 / -1; }
  .recommendation-backtest-metrics b.positive { color: #168f63; }
  .recommendation-backtest-metrics b.negative { color: #cf1322; }
  .recommendation-rules { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 5px 8px; }
  .recommendation-rules b { margin-right: 2px; color: #4f5863; font-weight: 600; }
  .recommendation-tags { min-height: 24px; display: flex; flex-wrap: wrap; gap: 4px; }
  .recommendation-reasons { margin: 0; padding-left: 18px; color: #59636f; line-height: 1.55; }
  .recommendation-actions { margin-top: auto; display: flex; justify-content: flex-end; gap: 8px; }
  .recommendation-history { margin-top: 16px; padding: 14px; border: 1px solid #e7edf4; border-radius: 14px; background: #f8fafc; }
  .recommendation-history-head { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; margin-bottom: 12px; }
  .recommendation-history-head > div { min-width: 0; display: flex; flex-direction: column; gap: 3px; }
  .recommendation-history-head strong { color: #172033; font-size: 15px; }
  .recommendation-history-head span { color: #68717d; font-size: 12px; line-height: 1.5; }
  .recommendation-history-list { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; }
  .recommendation-history-item { min-width: 0; padding: 12px; border: 1px solid #e6ecf3; border-radius: 12px; background: #fff; display: grid; grid-template-columns: minmax(190px, .85fr) minmax(260px, 1.15fr); gap: 10px 14px; align-items: start; }
  .recommendation-history-main { min-width: 0; display: flex; flex-direction: column; gap: 4px; }
  .history-batch { width: fit-content; padding: 2px 8px; border-radius: 999px; background: #e6f4ff; color: #1677ff; font-size: 12px; }
  .recommendation-history-main strong { color: #172033; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .recommendation-history-main small { color: #8b929c; }
  .recommendation-history-metrics { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 6px; }
  .recommendation-history-metrics span { min-width: 0; padding: 7px 8px; border-radius: 8px; background: #f5f7fa; display: flex; flex-direction: column; gap: 2px; }
  .recommendation-history-metrics em { color: #7a8089; font-size: 12px; font-style: normal; }
  .recommendation-history-metrics b { color: #172033; font-size: 14px; }
  .recommendation-history-metrics b.positive { color: #168f63; }
  .recommendation-history-metrics b.negative { color: #cf1322; }
  .recommendation-history-tags { grid-column: 1 / -1; display: flex; flex-wrap: wrap; gap: 5px; }
  .recommendation-history-compare { margin-top: 12px; padding: 11px 12px; border: 1px solid #dbe8f5; border-radius: 10px; background: #f7fbff; }
  .recommendation-history-compare-title { display: flex; align-items: baseline; justify-content: space-between; gap: 10px; margin-bottom: 8px; }
  .recommendation-history-compare-title strong { color: #27476b; font-size: 13px; }
  .recommendation-history-compare-title span { color: #7a8796; font-size: 11px; }
  .recommendation-history-compare-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 7px; }
  .recommendation-history-compare-item { min-width: 0; padding: 7px 8px; border-radius: 8px; background: #fff; }
  .recommendation-history-compare-item span, .recommendation-history-compare-item small { display: block; color: #7a8089; font-size: 11px; line-height: 1.45; }
  .recommendation-history-compare-item strong { display: block; margin: 2px 0; color: #263142; font-size: 15px; }
  .recommendation-history-compare-item strong.positive { color: #168f63; }
  .recommendation-history-compare-item strong.negative { color: #cf1322; }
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
  .fundamental-segment-block { margin-top: 14px; padding: 14px; border: 1px solid #dbe8f5; border-radius: 8px; background: #f7fbff; }
  .fundamental-segment-block > header { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; margin-bottom: 10px; }
  .fundamental-segment-block > header > div { min-width: 0; display: flex; flex-direction: column; gap: 3px; }
  .fundamental-segment-block > header strong { color: #1f2d3d; font-size: 15px; }
  .fundamental-segment-block > header span { color: #697788; font-size: 12px; line-height: 1.5; }
  .fundamental-segment-list { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; }
  .fundamental-segment-list article { min-width: 0; padding: 12px; border: 1px solid #e0eaf4; border-radius: 7px; background: #fff; }
  .fundamental-segment-title { display: flex; align-items: flex-start; justify-content: space-between; gap: 10px; }
  .fundamental-segment-title > div { min-width: 0; display: flex; flex-direction: column; gap: 3px; }
  .fundamental-segment-title strong { color: #223044; font-size: 14px; }
  .fundamental-segment-title small { color: #778493; font-size: 11px; line-height: 1.45; }
  .fundamental-segment-metrics { margin-top: 9px; display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 6px; }
  .fundamental-segment-metrics span { min-width: 0; padding: 6px 7px; border-radius: 5px; background: #f5f8fb; display: flex; flex-direction: column; gap: 2px; }
  .fundamental-segment-metrics em { color: #7b8794; font-size: 11px; font-style: normal; }
  .fundamental-segment-metrics b { color: #27364a; font-size: 13px; }
  .fundamental-segment-block article > p { margin: 8px 0 0; color: #687687; font-size: 12px; line-height: 1.5; }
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
  .layer-cost-control { width: 200px; }
  .layer-date { width: 260px; }
  .layer-running-alert,
  .layer-alert { margin-top: 14px; }
  .layer-meta { margin-top: 12px; display: flex; flex-wrap: wrap; gap: 8px 18px; color: #68717d; font-size: 12px; }
  .universe-audit { margin-top: 14px; padding: 14px; border: 1px solid #e5eaf0; border-radius: 6px; background: #fafcff; }
  .universe-audit > header { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; }
  .universe-audit > header > div { display: flex; flex-direction: column; gap: 3px; }
  .universe-audit > header strong { color: #27313d; font-size: 14px; }
  .universe-audit > header span { color: #7a8592; font-size: 11px; }
  .universe-audit-grid { margin: 12px 0; display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 8px; }
  .universe-audit-grid > div { min-width: 0; padding: 9px 10px; border: 1px solid #edf1f5; border-radius: 5px; background: #fff; display: flex; flex-direction: column; }
  .universe-audit-grid span, .universe-audit-grid small { color: #87909b; font-size: 10px; }
  .universe-audit-grid strong { margin: 3px 0; color: #243142; font-size: 18px; }
  .horizon-summary { margin-top: 14px; display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; }
  .horizon-summary-item { min-width: 0; padding: 12px 14px; border: 1px solid #e1e7ee; border-radius: 6px; background: #fff; color: #28323d; text-align: left; cursor: pointer; display: grid; gap: 4px; transition: border-color .18s ease, box-shadow .18s ease; }
  .horizon-summary-item:hover, .horizon-summary-item.active { border-color: #1677ff; box-shadow: 0 0 0 2px rgb(22 119 255 / 8%); }
  .horizon-summary-item span { color: #69737f; font-size: 12px; }
  .horizon-summary-item strong { font-size: 20px; }
  .horizon-summary-item small { color: #87909b; }
  .factor-direction-audit { margin-top: 14px; padding: 14px 0; border-top: 1px solid #e8edf2; border-bottom: 1px solid #e8edf2; }
  .factor-direction-audit > header { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; }
  .factor-direction-audit > header > div { display: flex; flex-direction: column; gap: 3px; }
  .factor-direction-audit > header strong { color: #27313d; font-size: 14px; }
  .factor-direction-audit > header span { color: #7a8592; font-size: 11px; }
  .factor-direction-grid { margin-top: 10px; display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px 14px; }
  .factor-direction-item { min-width: 0; padding: 8px 0; display: grid; gap: 5px; }
  .factor-direction-item > div { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
  .factor-direction-item > span, .factor-direction-item > small { color: #687482; font-size: 11px; line-height: 1.5; overflow-wrap: anywhere; }
  .factor-distribution-line > span { color: #687482; font-size: 11px; line-height: 1.5; overflow-wrap: anywhere; }
  .horizon-context { margin-top: 12px; padding: 9px 12px; border-left: 3px solid #1677ff; background: #f6f9fc; display: flex; flex-wrap: wrap; align-items: center; gap: 6px 14px; }
  .horizon-context span { color: #68717d; font-size: 12px; }
  .factor-layer-list { margin-top: 14px; display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; }
  .factor-layer-card { min-width: 0; padding: 14px; border: 1px solid #edf0f3; border-radius: 6px; background: #fafbfc; }
  .factor-layer-card header { display: flex; align-items: flex-start; justify-content: space-between; gap: 10px; }
  .factor-layer-card strong { display: block; font-size: 15px; }
  .factor-layer-card small { color: #87909b; }
  .factor-layer-card p { margin: 8px 0 10px; color: #59636f; font-size: 12px; }
  .factor-ic-metrics { margin-bottom: 9px; display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 6px; }
  .factor-ic-metrics > div { min-width: 0; padding: 7px 8px; border: 1px solid #edf0f3; border-radius: 5px; background: #fff; }
  .factor-ic-metrics span { display: block; color: #7a8089; font-size: 11px; }
  .factor-ic-metrics strong { margin-top: 2px; font-size: 14px; }
  .rank-ic-windows { margin-bottom: 9px; display: flex; flex-wrap: wrap; gap: 6px; }
  .rank-ic-windows > span { padding: 4px 7px; border-radius: 4px; background: #edf3f9; color: #5f6975; font-size: 11px; }
  .rank-ic-windows b { color: #25303b; }
  .rank-ic-windows small { margin-left: 3px; }
  .layer-buckets { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 6px; }
  .layer-bucket { min-width: 0; padding: 8px; border-radius: 5px; background: #fff; border: 1px solid #edf0f3; display: flex; flex-direction: column; gap: 2px; }
  .layer-bucket span { color: #7a8089; font-size: 12px; }
  .layer-bucket strong { font-size: 14px; }  .group-stability-block { margin-top: 16px; padding-top: 14px; border-top: 1px solid #edf0f3; }
  .group-stability-block h3 { margin: 0; font-size: 15px; }
  .group-stability-block p { margin: 6px 0 10px; color: #68717d; font-size: 12px; }
  .factor-group-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; }
  .factor-group-header > div { min-width: 0; }
  .factor-group-header :deep(.ant-radio-group) { flex: 0 0 auto; display: flex; flex-wrap: wrap; justify-content: flex-end; }
  .factor-group-list { margin-top: 10px; }
  .factor-ablation-block { margin-top: 16px; padding-top: 14px; border-top: 1px solid #edf0f3; }
  .factor-ablation-block > header { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; }
  .factor-ablation-block h3 { margin: 0; font-size: 15px; }
  .factor-ablation-block p { margin: 6px 0 0; color: #68717d; font-size: 12px; }
  .factor-ablation-grid { margin-top: 10px; display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px 16px; }
  .factor-ablation-grid article { min-width: 0; padding: 10px 0; border-bottom: 1px solid #edf0f3; display: grid; grid-template-columns: minmax(110px, .8fr) minmax(0, 1.8fr); gap: 4px 12px; }
  .factor-ablation-grid article > header { grid-column: 1 / -1; display: flex; align-items: center; justify-content: space-between; gap: 8px; }
  .factor-ablation-grid article > span, .factor-ablation-grid article > small { grid-column: 1 / -1; color: #7b8590; font-size: 11px; line-height: 1.5; }
  .factor-ablation-grid article > div { display: contents; }
  .factor-ablation-grid article > div span { color: #7b8590; font-size: 11px; }
  .factor-ablation-grid article > div b { min-width: 0; color: #2d3947; font-size: 11px; overflow-wrap: anywhere; }
  .group-stability-list { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px; }
  .group-stability-item { min-width: 0; padding: 10px; border: 1px solid #edf0f3; border-radius: 6px; background: #fff; display: grid; gap: 7px; }
  .group-stability-title { min-width: 0; display: flex; align-items: center; gap: 7px; }
  .group-stability-title strong { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .group-stability-metrics { display: grid; gap: 3px; color: #68717d; font-size: 12px; }
  .group-stability-metrics b { font-weight: 700; }
  .group-stability-metrics b.positive { color: #168f63; }
  .group-stability-metrics b.negative { color: #b42330; }
  .group-stability-item small { color: #87909b; line-height: 1.5; }
  .parameter-sensitivity-block { margin-top: 16px; padding-top: 14px; border-top: 1px solid #edf0f3; }
  .parameter-sensitivity-block h3 { margin: 0; font-size: 15px; }
  .parameter-sensitivity-block p { margin: 6px 0 10px; color: #68717d; font-size: 12px; }
  .parameter-sensitivity-list { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px; }
  .parameter-sensitivity-item { min-width: 0; padding: 10px; border: 1px solid #edf0f3; border-radius: 6px; background: #fff; display: grid; gap: 7px; }
  .parameter-sensitivity-title { min-width: 0; display: flex; align-items: center; justify-content: space-between; gap: 7px; }
  .parameter-sensitivity-title strong { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .parameter-sensitivity-metrics { display: grid; gap: 3px; color: #68717d; font-size: 12px; }
  .parameter-sensitivity-metrics b { font-weight: 700; }
  .parameter-sensitivity-metrics b.positive { color: #168f63; }
  .parameter-sensitivity-metrics b.negative { color: #b42330; }
  .parameter-sensitivity-item small { color: #87909b; line-height: 1.5; }
  .challenger-block { margin-top: 16px; padding-top: 14px; border-top: 1px solid #edf0f3; }
  .challenger-holdout { margin-top: 10px; padding: 12px 0; border-top: 1px solid #e6ebf0; border-bottom: 1px solid #e6ebf0; }
  .challenger-partition-audit { margin-top: 10px; display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)) auto; gap: 8px; align-items: stretch; }
  .challenger-partition-audit > div { min-width: 0; padding: 9px; border-left: 3px solid #91caff; background: #f7faff; display: grid; gap: 2px; }
  .challenger-partition-audit span, .challenger-partition-audit small { color: #77818d; font-size: 11px; }
  .challenger-partition-audit strong { color: #273442; font-size: 12px; overflow-wrap: anywhere; }
  .challenger-partition-audit :deep(.ant-tag) { margin: 0; align-self: center; }
  .challenger-holdout-title { display: flex; flex-wrap: wrap; align-items: center; gap: 8px 14px; }
  .challenger-holdout-title span { color: #77818d; font-size: 11px; }
  .challenger-segments { margin-top: 9px; display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px; }
  .challenger-segments > div { min-width: 0; padding: 9px; border: 1px solid #e8edf2; border-radius: 5px; display: grid; gap: 3px; }
  .challenger-segments span { color: #707b87; font-size: 11px; }
  .challenger-regimes { margin-top: 8px; display: flex; flex-wrap: wrap; gap: 6px 16px; color: #707b87; font-size: 11px; }
  .challenger-regimes b.positive { color: #168f63; }
  .challenger-regimes b.negative { color: #cf1322; }
  .champion-comparison { margin-top: 10px; padding: 10px; background: #f7f9fb; border-left: 3px solid #52c41a; }
  .champion-comparison-title { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
  .champion-comparison-metrics { margin-top: 7px; display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 5px 12px; color: #65717e; font-size: 11px; }
  .champion-comparison-horizons { margin-top: 8px; display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px; }
  .champion-comparison-horizons article { display: flex; flex-direction: column; gap: 3px; padding: 7px; background: #fff; border: 1px solid #e8edf2; border-radius: 4px; font-size: 11px; color: #65717e; }
  .champion-comparison-horizons article strong { color: #27384a; }
  .champion-comparison > small { display: block; margin-top: 6px; color: #77818d; }
  .challenger-candidate-audit { margin-top: 10px; color: #596675; font-size: 11px; }
  .challenger-candidate-audit summary { cursor: pointer; user-select: none; }
  .challenger-candidate-audit > div { margin-top: 8px; display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 6px; }
  .challenger-candidate-audit article { min-width: 0; padding: 7px 8px; border: 1px solid #e7ebef; border-radius: 5px; display: grid; gap: 2px; }
  .challenger-candidate-audit article.selected { border-color: #91caff; background: #f5faff; }
  .challenger-candidate-audit b { color: #273442; overflow-wrap: anywhere; }
  .challenger-candidate-audit em, .challenger-candidate-audit small { color: #77818d; font-style: normal; }
  .candidate-stability-detail { margin-top: 5px; border-top: 1px solid #edf0f3; padding-top: 5px; }
  .candidate-stability-detail summary { color: #1677ff; cursor: pointer; }
  .candidate-stability-detail > div { margin-top: 6px; padding-left: 7px; border-left: 2px solid #d9e7f7; display: grid; gap: 2px; }
  .challenger-windows { margin-top: 10px; display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); border-top: 1px solid #edf0f3; }
  .challenger-windows > div { min-width: 0; padding: 9px 10px 9px 0; border-bottom: 1px solid #edf0f3; display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: 3px 8px; }
  .challenger-windows span { min-width: 0; color: #77818d; font-size: 11px; overflow-wrap: anywhere; }
  .challenger-windows strong { color: #273442; font-size: 12px; }
  .challenger-window-horizons { min-width: 0; display: grid; gap: 2px; }
  .challenger-window-horizons span { display: block; }
  .challenger-windows :deep(.ant-tag) { grid-column: 2; grid-row: 1 / span 3; margin: 0; align-self: center; }
  .walk-forward-block { margin-top: 16px; padding-top: 14px; border-top: 1px solid #edf0f3; }
  .walk-forward-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; }
  .walk-forward-header h3 { margin: 0; font-size: 15px; }
  .walk-forward-header p { margin: 6px 0 0; color: #68717d; font-size: 12px; line-height: 1.6; }
  .walk-forward-protocol { margin-top: 11px; padding: 9px 12px; border-left: 3px solid #1677ff; background: #f5f8fc; display: flex; flex-wrap: wrap; gap: 8px 20px; color: #6d7783; font-size: 12px; }
  .walk-forward-protocol strong { color: #263241; }
  .fixed-holdout { margin-top: 10px; padding: 12px; border: 1px solid #f0d4d4; border-left: 3px solid #cf1322; background: #fffafa; }
  .fixed-holdout.passed { border-color: #cfe9dc; border-left-color: #168f63; background: #f8fffb; }
  .fixed-holdout > header { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; }
  .fixed-holdout > header > div { min-width: 0; display: flex; flex-direction: column; gap: 4px; }
  .fixed-holdout > header strong { color: #253140; font-size: 13px; }
  .fixed-holdout > header span { color: #7a8490; font-size: 11px; line-height: 1.5; }
  .fixed-holdout-metrics { margin: 10px 0; display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 6px; }
  .fixed-holdout-metrics > span { min-width: 0; padding: 7px 8px; background: rgba(255, 255, 255, .82); display: flex; flex-direction: column; gap: 2px; }
  .fixed-holdout-metrics em { color: #87909b; font-size: 10px; font-style: normal; }
  .fixed-holdout-metrics b { color: #253140; font-size: 14px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .fixed-holdout-horizons { margin: 8px 0; border-top: 1px solid #e7ebef; }
  .fixed-holdout-horizon { min-width: 0; padding: 8px 0; border-bottom: 1px solid #e7ebef; display: grid; grid-template-columns: 52px repeat(6, minmax(78px, 1fr)) minmax(150px, 1.4fr); gap: 8px; align-items: center; }
  .fixed-holdout-horizon > strong { color: #253140; font-size: 13px; }
  .fixed-holdout-horizon > span { min-width: 0; display: flex; flex-direction: column; gap: 2px; }
  .fixed-holdout-horizon em { color: #87909b; font-size: 10px; font-style: normal; }
  .fixed-holdout-horizon b { color: #344150; font-size: 12px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .fixed-holdout-horizon > div { min-width: 0; display: flex; align-items: center; gap: 5px; }
  .fixed-holdout-horizon small { min-width: 0; color: #9a5c1f; font-size: 10px; line-height: 1.35; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .fixed-holdout-parameter { margin-bottom: 8px; color: #78828e; font-size: 11px; display: flex; gap: 8px; }
  .fixed-holdout-parameter strong { min-width: 0; color: #394656; overflow-wrap: anywhere; }
  .walk-forward-summary { margin-top: 10px; display: grid; grid-template-columns: repeat(auto-fit, minmax(130px, 1fr)); gap: 8px; }
  .walk-forward-summary > div { min-width: 0; padding: 10px; border: 1px solid #e8edf2; border-radius: 6px; background: #fff; display: flex; flex-direction: column; }
  .walk-forward-summary span, .walk-forward-summary small { color: #87909b; font-size: 10px; }
  .walk-forward-summary strong { margin: 3px 0; color: #253140; font-size: 17px; }
  .walk-forward-alert { margin-top: 10px; }
  .walk-forward-table { margin-top: 10px; }
  .walk-range, .walk-parameter, .walk-metrics, .walk-status { display: grid; gap: 3px; }
  .walk-range span, .walk-parameter span, .walk-metrics span, .walk-status span { color: #737e8a; font-size: 11px; line-height: 1.45; }
  .walk-parameter span { max-width: 260px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .walk-parameter :deep(.ant-tag), .walk-status :deep(.ant-tag) { width: max-content; margin: 2px 0 0; }
  .walk-metrics.compact { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .walk-status span { color: #9a5c1f; }
  .correlation-block { margin-top: 16px; padding-top: 14px; border-top: 1px solid #edf0f3; }
  .correlation-block h3 { margin: 0; font-size: 15px; }
  .correlation-block p { margin: 6px 0 10px; color: #68717d; font-size: 12px; }
  .correlation-list { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px; }
  .correlation-item { min-width: 0; padding: 10px; border: 1px solid #edf0f3; border-radius: 6px; background: #fff; display: grid; gap: 3px; }
  .correlation-item span { color: #30343a; font-weight: 600; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .correlation-item strong { color: #b42330; font-size: 16px; }
  .correlation-item small { color: #87909b; }  .layer-history-block { margin-top: 16px; padding-top: 14px; border-top: 1px solid #edf0f3; }
  .layer-history-header { margin-bottom: 10px; display: flex; align-items: center; justify-content: space-between; gap: 12px; }
  .layer-history-header h3 { margin: 0; font-size: 15px; }
  .layer-history-header p { margin: 4px 0 0; color: #87909b; font-size: 12px; }
  .history-sub { margin-top: 3px; color: #87909b; font-size: 12px; }
  .history-method-row { display: flex; align-items: center; gap: 7px; }
  .history-method-row :deep(.ant-tag) { margin-inline-end: 0; }
  .history-conclusion { display: inline-block; max-width: 240px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; vertical-align: middle; }  .evidence-chain { color: #20242a; }
  .evidence-hero { display: flex; align-items: flex-start; justify-content: space-between; gap: 18px; padding: 18px; border: 1px solid #e5eaf0; border-radius: 8px; background: linear-gradient(135deg, #f8fbff, #fff); }
  .evidence-hero h2 { margin: 0 0 6px; font-size: 20px; }
  .evidence-hero p { margin: 0; color: #69727c; line-height: 1.7; }
  .evidence-hero-tags { display: flex; gap: 8px; flex-shrink: 0; }
  .evidence-summary-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 12px; margin-top: 14px; }
  .evidence-summary-card { min-height: 92px; padding: 13px 14px; border: 1px solid #e7ebf0; border-left: 4px solid #d7dde5; border-radius: 6px; background: #fff; }
  .evidence-summary-card.ok { border-left-color: #36b37e; }
  .evidence-summary-card.warn { border-left-color: #faad14; }
  .evidence-summary-card span { color: #7a828c; font-size: 12px; }
  .evidence-summary-card strong { display: block; margin-top: 5px; font-size: 20px; }
  .evidence-summary-card small { display: block; margin-top: 5px; color: #8a929c; line-height: 1.5; }
  .evidence-section { margin-top: 16px; padding: 16px; border: 1px solid #e7ebf0; border-radius: 8px; background: #fff; }
  .evidence-section h3 { margin: 0; font-size: 15px; }
  .evidence-section-title { display: flex; align-items: baseline; justify-content: space-between; gap: 12px; margin-bottom: 10px; }
  .evidence-section-title span { color: #8a929c; font-size: 12px; }
  .evidence-param-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 10px; }
  .evidence-param-grid > div { min-width: 0; padding: 12px; border-radius: 6px; background: #f8fafc; }
  .evidence-param-grid span, .evidence-param-grid small { display: block; color: #7a828c; font-size: 12px; }
  .evidence-param-grid strong { display: block; margin: 5px 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .evidence-run-list { display: grid; gap: 10px; }
  .evidence-run-card { padding: 13px; border: 1px solid #edf0f3; border-radius: 6px; background: #fafbfc; }
  .evidence-run-card header { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; }
  .evidence-run-card small { display: block; margin-top: 4px; color: #8a929c; }
  .evidence-run-card p { margin: 10px 0; color: #586371; line-height: 1.6; }
  .evidence-run-tags { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: 5px; }
  .evidence-run-tags :deep(.ant-tag) { margin-inline-end: 0; }
  .evidence-run-ic { margin: 8px 0; padding: 7px 9px; border-radius: 5px; background: #f2f6fa; color: #56616d; font-size: 12px; }
  .evidence-risk-tags { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; color: #8a929c; font-size: 12px; }
  .evidence-section.two-column { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 16px; }
  .mini-evidence-list, .correlation-mini-grid { display: grid; gap: 8px; }
  .mini-evidence-list > div, .correlation-mini-grid > div { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 9px 10px; border-radius: 5px; background: #f8fafc; }
  .mini-evidence-list span, .correlation-mini-grid span { color: #606b77; font-size: 12px; }
  .mini-evidence-list strong, .correlation-mini-grid strong { white-space: nowrap; }
  .positive { color: #168f63; }
  .negative { color: #cf1322; }
  .evidence-final-alert { margin-top: 16px; }
  .version-panel { width: 100%; margin: 0 auto; border: 1px solid #e4e8ed; border-radius: 6px; background: #fff; overflow: hidden; }
  .version-title-row { min-width: 0; display: flex; align-items: center; gap: 8px; }
  .version-status-tags { display: flex; align-items: center; gap: 4px; flex-wrap: wrap; }
  .version-title-row strong { display: block; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .version-title-row :deep(.ant-tag) { flex-shrink: 0; }
  .version-remark { display: -webkit-box; margin-top: 5px; overflow: hidden; color: #7a8089; font-size: 12px; line-height: 1.55; -webkit-box-orient: vertical; -webkit-line-clamp: 2; }
  .version-evidence-list { display: grid; gap: 5px; }
  .version-evidence-item { min-width: 0; display: flex; align-items: center; flex-wrap: wrap; gap: 4px; color: #68717d; font-size: 12px; }
  .version-evidence-item span { max-width: 190px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .no-evidence { color: #a0a7b0; font-size: 12px; }
  @media (max-width: 1100px) { .recommendation-overview { grid-template-columns: repeat(2, minmax(0, 1fr)); } .recommendation-grid, .recommendation-history-list { grid-template-columns: 1fr; }
    .recommendation-readiness-metrics { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .forward-readiness-metrics { grid-template-columns: repeat(3, minmax(0, 1fr)); }
    .config-workspace { grid-template-columns: 1fr; gap: 0; }
    .config-workspace .strategy-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 2px 28px; }
    .fundamental-segment-list { grid-template-columns: 1fr; }
    .fundamental-segment-metrics { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  }
  @media (max-width: 900px) {
    .recommendation-history-item { grid-template-columns: 1fr; }
    .recommendation-history-metrics { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .recommendation-history-compare-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .factor-item { grid-template-columns: 44px minmax(180px, 1fr) 128px; }
    .factor-meter { display: none; }
    .config-workspace .strategy-grid { grid-template-columns: 1fr; }
  }
  @media (max-width: 640px) {
    .recommendation-fit-note { grid-template-columns: 1fr; }
    .recommendation-history-compare-title { align-items: flex-start; flex-direction: column; gap: 3px; }
    .forward-readiness-panel { padding: 12px; }
    .forward-readiness-panel > header { align-items: stretch; flex-direction: column; gap: 10px; }
    .forward-panel-heading { gap: 4px; }
    .forward-panel-actions { width: 100%; display: grid !important; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px !important; }
    .forward-panel-actions :deep(.ant-space-item) { min-width: 0; }
    .forward-panel-actions :deep(.ant-space-item:first-child) { grid-column: 1 / -1; }
    .forward-panel-actions-single :deep(.ant-space-item:not(:first-child)) { grid-column: 1 / -1; }
    .forward-panel-actions :deep(.ant-tag) { width: fit-content; min-height: 24px; display: inline-flex; align-items: center; }
    .forward-panel-actions :deep(.ant-btn) { width: 100%; min-height: 36px; }
    .promotion-latest-review { grid-template-columns: 1fr; }
    .promotion-latest-review span { white-space: normal; }
    .forward-readiness-metrics { grid-template-columns: 1fr; gap: 7px; }
    .forward-readiness-metrics > div { padding: 10px 12px; }
    .research-portfolio-summary { grid-template-columns: 1fr; gap: 7px; }
    .factor-config-page { padding: 12px; }
    .recommendation-readiness-metrics { grid-template-columns: 1fr; }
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
    .layer-control, .layer-cost-control, .layer-date { width: 100%; }
    .horizon-summary { grid-template-columns: 1fr; }
    .factor-direction-grid { grid-template-columns: 1fr; }
    .factor-group-header { flex-direction: column; }
    .factor-group-header :deep(.ant-radio-group) { justify-content: flex-start; }
    .factor-ablation-grid { grid-template-columns: 1fr; }
    .universe-audit-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .factor-layer-list { grid-template-columns: 1fr; }
    .factor-ic-metrics { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .layer-buckets { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .correlation-list, .group-stability-list, .parameter-sensitivity-list { grid-template-columns: 1fr; }
    .challenger-segments, .challenger-windows, .challenger-candidate-audit > div, .challenger-partition-audit, .champion-comparison-metrics, .champion-comparison-horizons { grid-template-columns: 1fr; }
    .fixed-holdout-metrics { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .walk-forward-summary { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .fixed-holdout-horizon { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .fixed-holdout-horizon > strong, .fixed-holdout-horizon > div { grid-column: 1 / -1; }
    .fixed-holdout-horizon > div { align-items: flex-start; flex-direction: column; }
    .rule-step:nth-child(2) { border-right: 0; }
    .rule-step:nth-child(-n+2) { border-bottom: 1px solid #edf0f3; }
  }
  @media (max-width: 420px) {
    .promotion-panel-actions { grid-template-columns: 1fr; }
    .promotion-panel-actions :deep(.ant-space-item) { grid-column: 1; }
  }
</style>
