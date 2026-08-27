<template>
  <div class="factor-config-page">
    <header class="page-header">
      <div class="page-title"><h1>策略配置</h1><p>统一配置量价、基本面、买卖阈值和风险控制规则</p></div>
      <a-space class="header-actions" wrap>
        <a-button @click="restoreDefaults"><ReloadOutlined />恢复默认值</a-button>
        <a-button type="primary" @click="openVersionDialog"><SaveOutlined />保存为新版本</a-button>
      </a-space>
    </header>
    <a-alert type="info" show-icon message="参数调整不会直接覆盖当前启用配置；请先保存为新策略版本，完成滚动验证或人工风险确认后再启用，保证每次调参都可追溯。" />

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
      <a-skeleton v-if="recommendationLoading && !recommendations.length" active :paragraph="{ rows: 3 }" />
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

          <div class="recommendation-section">
            <div class="recommendation-section-title">六项权重</div>
            <div class="recommendation-weight-grid">
              <div v-for="weight in recommendationWeightItems(item.proposedConfig)" :key="weight.key" class="recommendation-weight-item" :class="{ major: weight.major }">
                <span>{{ weight.label }}</span>
                <strong>{{ weight.value }}</strong>
              </div>
            </div>
          </div>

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
            <a-button size="small" @click="applyRecommendation(item)">载入参数</a-button>
            <a-button size="small" type="primary" @click="saveRecommendationDraft(item)">保存为观察版本</a-button>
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
              <a-tooltip v-if="!record.activeFlag" :title="record.activationBlockReason || '已具备启用条件'">
                <span><a-button type="link" size="small" :disabled="!record.activationAllowed" @click="activateVersion(record)">启用</a-button></span>
              </a-tooltip>
              <a-button type="link" size="small" @click="copyVersion(record)">复制</a-button>
              <a-popconfirm v-if="!record.activeFlag" title="确认删除该策略版本吗？" @confirm="deleteVersion(record)"><a-button type="link" danger size="small">删除</a-button></a-popconfirm>
            </a-space>
          </template>
        </template>
      </a-table>
    </section>

    <div class="section-heading layer-heading">
      <div><h2>因子分层收益验证</h2><span>用历史T日评分验证高分组是否跑赢低分组</span></div>
    </div>
    <section class="layer-panel">
      <div class="layer-form">
        <a-select v-model:value="layerForm.securityType" class="layer-control" placeholder="标的类型">
          <a-select-option value="STOCK">股票</a-select-option>
          <a-select-option value="ETF">ETF</a-select-option>
          <a-select-option value="ALL">全部</a-select-option>
        </a-select>
        <a-range-picker v-model:value="layerDateRange" class="layer-date" />
        <a-input-number v-model:value="layerForm.sampleLimit" class="layer-control" :min="20" :max="1000" addon-before="样本" />
        <a-input-number v-model:value="layerForm.holdingDays" class="layer-control" :min="1" :max="60" addon-before="持有" addon-after="日" />
        <a-input-number v-model:value="layerForm.layerCount" class="layer-control" :min="3" :max="10" addon-before="分层" />
        <a-button type="primary" :loading="layerLoading" @click="runLayerValidation">开始验证</a-button>
      </div>
      <a-alert
        v-if="layerResult"
        class="layer-alert"
        show-icon
        :type="layerResult.conclusion && layerResult.conclusion.includes('跑赢') ? 'success' : 'warning'"
        :message="layerResult.conclusion"
        :description="layerResult.note"
      />
      <div v-if="layerResult" class="layer-meta">
        <span>策略：{{ layerResult.strategyVersionName || '当前启用配置' }}</span>
        <span>样本标的：{{ layerResult.sampleSecurityCount }}</span>
        <span>观察样本：{{ layerResult.totalObservationCount }}</span>
        <span>收益周期：T+{{ layerResult.holdingDays }}交易日</span>
      </div>
      <div v-if="layerResult" class="factor-layer-list">
        <article v-for="item in layerResult.factors" :key="item.factorCode" class="factor-layer-card">
          <header>
            <div><strong>{{ item.factorName }}</strong><small>{{ item.factorCode }} · {{ item.observationCount }}条</small></div>
            <a-tag :color="Number(item.spreadPct || 0) > 0 ? 'green' : 'orange'">高低差 {{ item.spreadPct ?? '--' }}%</a-tag>
          </header>
          <p>{{ item.conclusion }}</p>
          <div class="layer-buckets">
            <div v-for="bucket in item.layers" :key="bucket.layerNo" class="layer-bucket">
              <span>{{ bucket.layerName }}</span>
              <strong>{{ bucket.avgForwardReturnPct ?? '--' }}%</strong>
              <small>均分 {{ bucket.avgScore ?? '--' }} · {{ bucket.sampleCount }}条</small>
            </div>
          </div>
        </article>
      </div>
      <div v-if="layerResult?.groupStabilities?.length" class="group-stability-block">
        <h3>分组稳定性</h3>
        <p>按市场环境、行业、风格和“市值/流动性代理”观察综合评分是否在不同样本里都有效。市场环境用同日全样本近20日平均涨跌幅划分，市值区间暂用 T 日成交额代理。</p>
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
      </div>      <div v-if="layerResult?.parameterSensitivities?.length" class="parameter-sensitivity-block">
        <h3>参数敏感性</h3>
        <p>在当前口径附近小幅扰动持有天数、分层数和样本规模，检查高低分组差是否仍然同向。它不是自动寻优，只用于识别过拟合风险。</p>
        <div class="parameter-sensitivity-list">
          <div v-for="item in layerResult.parameterSensitivities" :key="item.scenarioCode" class="parameter-sensitivity-item">
            <div class="parameter-sensitivity-title">
              <strong>{{ item.scenarioName }}</strong>
              <a-tag :color="item.stableFlag ? 'green' : 'orange'">{{ item.stableFlag ? '稳定' : '敏感/观察' }}</a-tag>
            </div>
            <div class="parameter-sensitivity-metrics">
              <span>T+{{ item.holdingDays }} · {{ item.layerCount }}层 · 样本{{ item.sampleLimit }}</span>
              <span>高低差 <b :class="{ positive: Number(item.spreadPct || 0) > 0, negative: Number(item.spreadPct || 0) <= 0 }">{{ signedPct(item.spreadPct) }}</b></span>
              <span>较当前 <b>{{ signedPct(item.deltaFromBasePct) }}</b> · {{ item.observationCount || 0 }}条</span>
            </div>
            <small>{{ item.conclusion }}</small>
          </div>
        </div>
      </div>      <div v-if="layerResult?.correlations?.length" class="correlation-block">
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
          :pagination="false"
          :scroll="{ x: 980 }"
        >
          <template #headerCell="{ column }">
            <QuantTermLabel :label="column.title" :term="column.dataIndex || column.key" :help="column.help" />
          </template>
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'strategyVersionName'">
              <strong>{{ record.strategyVersionName || '当前启用配置' }}</strong>
              <div class="history-sub">{{ securityTypeLabel(record.securityType) }} · T+{{ record.holdingDays }} · {{ record.layerCount }}层</div>
            </template>
            <template v-else-if="column.dataIndex === 'dateRange'">{{ record.startDate }} 至 {{ record.endDate }}</template>
            <template v-else-if="column.dataIndex === 'sample'">{{ record.sampleSecurityCount || 0 }}标的 / {{ record.totalObservationCount || 0 }}观察</template>
            <template v-else-if="column.dataIndex === 'totalSpreadPct'">
              <a-tag :color="Number(record.totalSpreadPct || 0) > 0 ? 'green' : 'orange'">{{ signedPct(record.totalSpreadPct) }}</a-tag>
            </template>
            <template v-else-if="column.dataIndex === 'returnRange'">高{{ signedPct(record.totalTopReturnPct) }} / 低{{ signedPct(record.totalBottomReturnPct) }}</template>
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
                <a-tag :color="Number(run.totalSpreadPct || 0) > 0 ? 'green' : 'orange'">高低差 {{ signedPct(run.totalSpreadPct) }}</a-tag>
              </header>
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
    <a-modal v-model:open="versionVisible" title="保存为新策略版本" :confirm-loading="versionSaving" ok-text="保存版本" cancel-text="取消" @ok="saveVersion">
      <a-form :label-col="{ span: 5 }">
        <a-form-item label="版本名称" required><a-input v-model:value="versionForm.versionName" maxlength="50" placeholder="例如：趋势增强V1" /></a-form-item>
        <a-form-item label="变更原因" required><a-textarea v-model:value="versionForm.remark" :rows="3" maxlength="255" placeholder="必填：说明本次调参目标、适用范围和后续验证方式，例如：降低追涨权重，准备做组合滚动验证" /></a-form-item>
      </a-form>
    </a-modal>
  </div>
</template>

<script setup>
  import { computed, onActivated, onMounted, reactive, ref, watch } from 'vue';
  import { Modal, message } from 'ant-design-vue';
  import dayjs from 'dayjs';
  import { LineChartOutlined, ThunderboltOutlined, BarChartOutlined, SafetyOutlined, FundOutlined, AuditOutlined, ReloadOutlined, SaveOutlined, QuestionCircleOutlined, SearchOutlined } from '@ant-design/icons-vue';
  import { quantDecisionApi } from '/@/api/business/quant/quant-decision-api';
  import { withQuantColumnHelp } from '/@/constants/business/quant/quant-term-glossary';
  import QuantTermLabel from '/@/views/business/quant/components/QuantTermLabel.vue';

  const versionVisible = ref(false);
  const evidenceVisible = ref(false);
  const evidenceRecord = ref(null);
  const versionSaving = ref(false);
  const versionForm = reactive({ versionName: '', remark: '' });
  const versions = ref([]);
  const versionKeyword = ref('');
  const layerLoading = ref(false);
  const layerHistoryLoading = ref(false);
  const layerResult = ref(null);
  const layerHistory = ref([]);
  const recommendationLoading = ref(false);
  const recommendationResult = ref({ recommendations: [] });
  const recommendationRuns = ref([]);
  const layerDateRange = ref([dayjs().subtract(6, 'month'), dayjs().subtract(7, 'day')]);
  const layerForm = reactive({ securityType: 'STOCK', sampleLimit: 200, holdingDays: 5, layerCount: 5, adjustType: 'forward', sensitivityEnabled: true, sensitivityStep: 2 });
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
  const evidenceRuns = computed(() => evidenceRecord.value ? versionEvidence(evidenceRecord.value) : []);
  const latestEvidenceResult = computed(() => safeJson(evidenceRuns.value[0]?.resultJson));
  const evidenceSummaryItems = computed(() => buildEvidenceSummary(evidenceRecord.value, evidenceRuns.value));
  const evidenceDecision = computed(() => buildEvidenceDecision(evidenceRecord.value, evidenceRuns.value));
  const recommendations = computed(() => recommendationResult.value?.recommendations || []);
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
  const versionColumns = withQuantColumnHelp([
    { title: '版本', dataIndex: 'versionName', width: 320 }, { title: '验证状态', dataIndex: 'validationStatus', width: 220 },

    { title: '因子证据', dataIndex: 'factorEvidence', width: 360 },{ title: '六项权重', dataIndex: 'weights', width: 210 },
    { title: '核心规则', dataIndex: 'rules', width: 280 }, { title: '创建时间', dataIndex: 'createTime', width: 170 },
    { title: '操作', dataIndex: 'action', width: 230, fixed: 'right' },
  ]);

  const layerHistoryColumns = withQuantColumnHelp([
    { title: '策略/口径', dataIndex: 'strategyVersionName', width: 220 },
    { title: '验证区间', dataIndex: 'dateRange', width: 190 },
    { title: '样本', dataIndex: 'sample', width: 150 },
    { title: '高低差', dataIndex: 'totalSpreadPct', width: 100 },
    { title: '高/低分组', dataIndex: 'returnRange', width: 150 },
    { title: '结论', dataIndex: 'conclusion', width: 260 },
    { title: '时间', dataIndex: 'createTime', width: 160 },
  ]);
  function validationLabel(value) { return ({ UNVALIDATED: '未验证', FAILED: '滚动验证失败（可风险启用）', READY_FOR_PAPER: '可进入模拟盘', PAPER_VALIDATED: '模拟验证通过', LEGACY_ACTIVE: '历史启用版本' })[value] || '未验证'; }
  function validationColor(value) { return ({ UNVALIDATED: 'default', FAILED: 'error', READY_FOR_PAPER: 'processing', PAPER_VALIDATED: 'success', LEGACY_ACTIVE: 'warning' })[value] || 'default'; }

  function restoreDefaults() {
    Object.assign(form, defaults);
    message.info('已恢复默认值；需要保存为新版本并启用后才会生效');
  }

  async function load() { Object.assign(form, (await quantDecisionApi.getFactorConfig()).data); await Promise.all([loadVersions(), loadRecommendations()]); }
  async function loadRecommendations() {
    recommendationLoading.value = true;
    try {
      recommendationResult.value = (await quantDecisionApi.getFactorRecommendations()).data || { recommendations: [] };
      await loadRecommendationRuns();
    } finally {
      recommendationLoading.value = false;
    }
  }
  async function loadRecommendationRuns() {
    try { recommendationRuns.value = (await quantDecisionApi.getFactorRecommendationRuns(8)).data || []; }
    catch (e) { recommendationRuns.value = []; }
  }
  function applyRecommendation(item) {
    if (!item?.proposedConfig) return;
    Object.assign(form, item.proposedConfig);
    message.info(`已载入${item.profileName}参数；尚未保存或启用`);
  }
  function saveRecommendationDraft(item) {
    if (!item?.proposedConfig) return;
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
  function versionEvidence(record) {
    return versionEvidenceMap.value[String(record.versionId)] || [];
  }
  function decorateLayerRunEvidence(run) {
    const result = safeJson(run.resultJson);
    const riskTags = [];
    if (Number(run.totalObservationCount || 0) < 100) riskTags.push('样本不足');
    if (Number(run.totalSpreadPct || 0) <= 0) riskTags.push('高分未跑赢');
    if (result?.parameterSensitivityRisk) riskTags.push('参数敏感');
    if ((result?.groupStabilities || []).some((item) => Number(item.observationCount || 0) >= 100 && Number(item.spreadPct || 0) <= 0)) riskTags.push('分组不稳');
    return { ...run, riskTags: riskTags.slice(0, 3) };
  }
  function safeJson(value) {
    if (!value) return null;
    try { return JSON.parse(value); } catch (e) { return null; }
  }
  function riskTagColor(value) { return ({ 样本不足: 'orange', 高分未跑赢: 'red', 参数敏感: 'volcano', 分组不稳: 'purple', 缺少滚动验证: 'orange', 滚动验证未通过: 'red', 滚动参数敏感: 'volcano', 超额收益不足: 'red', 缺少分层验证: 'orange', 分层样本不足: 'orange', 分层参数敏感: 'volcano', '环境/行业不稳': 'purple', 本地回测样本不足: 'orange', 回测验证失败: 'red', 回测标的样本偏少: 'orange', 回测天数偏少: 'orange', 交易样本偏少: 'orange', 收益依赖少数交易: 'volcano', 回撤偏大: 'red', 样本外回撤偏大: 'red', 盈亏结构偏弱: 'purple', 盈亏比样本偏少: 'volcano', 历史未跑赢基准: 'red', 样本外收益偏弱: 'red', 样本外未跑赢基准: 'red', 样本外交易偏少: 'orange', 更容易集中到热门行业: 'volcano' })[value] || 'default'; }
  async function loadVersions() {
    versions.value = (await quantDecisionApi.listStrategyVersions()).data || [];
    const maxPage = Math.max(1, Math.ceil(filteredVersions.value.length / versionPageSize.value));
    versionPage.value = Math.min(versionPage.value, maxPage);
  }
  function handleVersionTableChange(pagination) {
    versionPage.value = pagination.current || 1;
    versionPageSize.value = pagination.pageSize || 5;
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
    return [
      { label: '验证批次', value: `${runs?.length || 0} 次`, tip: latest ? `最近 ${latest.startDate} 至 ${latest.endDate}` : '暂无关联验证批次', level: runs?.length ? 'ok' : 'warn' },
      { label: '最近高低差', value: latest ? signedPct(latest.totalSpreadPct) : '--', tip: '高分组平均收益 - 低分组平均收益', level: Number(latest?.totalSpreadPct || 0) > 0 ? 'ok' : 'warn' },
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
    if (Number(latest.totalSpreadPct || 0) <= 0) return { type: 'warning', message: '最近验证不支持直接启用', description: '最近一次高低分组收益差不为正，说明高分样本没有稳定跑赢低分样本，应先调整参数或扩大样本。' };
    if (risks.includes('参数敏感') || risks.includes('分组不稳')) return { type: 'warning', message: '可观察，不宜直接重仓使用', description: '该版本存在参数敏感或分组不稳标签，建议先进入模拟盘/小仓位观察，并持续做样本外验证。' };
    if (Number(latest.totalObservationCount || 0) < 100) return { type: 'warning', message: '样本偏少，建议补充验证', description: '最近验证样本不足 100 条，结论容易受个别标的影响。建议扩大样本或延长验证区间。' };
    return { type: 'success', message: '证据链相对完整，可进入启用/模拟观察流程', description: '最近验证高分组跑赢低分组，且未发现明显稳定性风险。仍需结合滚动验证、账户风控和实盘观察，不代表收益承诺。' };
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
  async function runLayerValidation() {
    if (!validateConfigBeforeVersion()) return;
    layerLoading.value = true;
    try {
      const [startDate, endDate] = layerDateRange.value || [];
      const strategyVersionId = form.versionId || activeVersion.value?.versionId || null;
      const response = await quantDecisionApi.validateFactorLayer({
        ...layerForm,
        strategyVersionId,
        startDate: startDate ? startDate.format('YYYY-MM-DD') : undefined,
        endDate: endDate ? endDate.format('YYYY-MM-DD') : undefined,
      });
      layerResult.value = response.data;
      await loadLayerHistory();
      message.success('因子分层验证完成');
    } finally {
      layerLoading.value = false;
    }
  }
  function groupDimensionColor(value) { return ({ MARKET_ENV: 'gold', INDUSTRY: 'blue', STYLE: 'purple', LIQUIDITY_PROXY: 'cyan' })[value] || 'default'; }
  async function loadLayerHistory() {
    layerHistoryLoading.value = true;
    try { layerHistory.value = (await quantDecisionApi.getFactorLayerHistory(60)).data || []; }
    finally { layerHistoryLoading.value = false; }
  }
  function securityTypeLabel(value) { return ({ STOCK: '股票', ETF: 'ETF', CONVERTIBLE_BOND: '可转债', ALL: '全部' })[value] || value || '--'; }
  function signedPct(value) { return value === undefined || value === null ? '--' : `${Number(value) > 0 ? '+' : ''}${Number(value).toFixed(2)}%`; }
  function formatDateTime(value) { return value ? dayjs(value).format('YYYY-MM-DD HH:mm') : '--'; }
  async function activateVersion(record) {
    if (!record.activationAllowed) return message.warning(record.activationBlockReason || '该版本尚未通过滚动验证');
    if (record.validationStatus === 'FAILED') {
      return Modal.confirm({
        title: '启用滚动验证失败版本？',
        content: `“${record.versionName}”最近一次滚动验证未通过。启用后会立即影响候选池、个股决策和后续计划，仅建议用于研究或模拟观察。`,
        okText: '确认风险并启用',
        okType: 'danger',
        cancelText: '取消',
        onOk: () => doActivateVersion(record),
      });
    }
    await doActivateVersion(record);
  }
  async function doActivateVersion(record) {
    await quantDecisionApi.activateStrategyVersion(record.versionId);
    message.success(`已启用“${record.versionName}”`);
    await load();
  }
  async function copyVersion(record) { await quantDecisionApi.copyStrategyVersion(record.versionId); message.success('版本副本已创建'); await loadVersions(); }
  async function deleteVersion(record) { await quantDecisionApi.deleteStrategyVersion(record.versionId); message.success('策略版本已删除'); await loadVersions(); }
  watch(versionKeyword, () => { versionPage.value = 1; });
  onMounted(async () => {
    await load();
    await loadLayerHistory();
    pageMounted.value = true;
  });
  onActivated(() => {
    if (pageMounted.value) loadVersions();
  });
</script>

<style scoped lang="less">
  .factor-config-page { min-height: 100%; padding: 20px 24px 36px; background: #f5f7f9; color: #20242a; }
  .page-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 24px; margin-bottom: 16px; }
  .page-title h1 { margin: 0; font-size: 22px; letter-spacing: 0; }
  .page-title p { margin: 4px 0 0; color: #707780; }
  .header-actions { flex-shrink: 0; }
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
  .recommendation-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 14px; }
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
  .recommendation-weight-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 7px; }
  .recommendation-weight-item { padding: 8px; border-radius: 9px; background: #f3f6fa; display: flex; align-items: center; justify-content: space-between; gap: 6px; }
  .recommendation-weight-item span { color: #68717d; font-size: 12px; }
  .recommendation-weight-item strong { color: #20242a; font-size: 16px; }
  .recommendation-weight-item.major { background: #eaf4ff; box-shadow: inset 0 0 0 1px #bae0ff; }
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
  .layer-date { width: 260px; }
  .layer-alert { margin-top: 14px; }
  .layer-meta { margin-top: 12px; display: flex; flex-wrap: wrap; gap: 8px 18px; color: #68717d; font-size: 12px; }
  .factor-layer-list { margin-top: 14px; display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; }
  .factor-layer-card { min-width: 0; padding: 14px; border: 1px solid #edf0f3; border-radius: 6px; background: #fafbfc; }
  .factor-layer-card header { display: flex; align-items: flex-start; justify-content: space-between; gap: 10px; }
  .factor-layer-card strong { display: block; font-size: 15px; }
  .factor-layer-card small { color: #87909b; }
  .factor-layer-card p { margin: 8px 0 10px; color: #59636f; font-size: 12px; }
  .layer-buckets { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 6px; }
  .layer-bucket { min-width: 0; padding: 8px; border-radius: 5px; background: #fff; border: 1px solid #edf0f3; display: flex; flex-direction: column; gap: 2px; }
  .layer-bucket span { color: #7a8089; font-size: 12px; }
  .layer-bucket strong { font-size: 14px; }  .group-stability-block { margin-top: 16px; padding-top: 14px; border-top: 1px solid #edf0f3; }
  .group-stability-block h3 { margin: 0; font-size: 15px; }
  .group-stability-block p { margin: 6px 0 10px; color: #68717d; font-size: 12px; }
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
    .config-workspace { grid-template-columns: 1fr; gap: 0; }
    .config-workspace .strategy-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 2px 28px; }
  }
  @media (max-width: 900px) {
    .recommendation-history-item { grid-template-columns: 1fr; }
    .recommendation-history-metrics { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .factor-item { grid-template-columns: 44px minmax(180px, 1fr) 128px; }
    .factor-meter { display: none; }
    .config-workspace .strategy-grid { grid-template-columns: 1fr; }
  }
  @media (max-width: 640px) {
    .factor-config-page { padding: 12px; }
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
    .layer-control, .layer-date { width: 100%; }
    .factor-layer-list { grid-template-columns: 1fr; }
    .layer-buckets { grid-template-columns: repeat(2, minmax(0, 1fr)); }
    .correlation-list, .group-stability-list, .parameter-sensitivity-list { grid-template-columns: 1fr; }
    .rule-step:nth-child(2) { border-right: 0; }
    .rule-step:nth-child(-n+2) { border-bottom: 1px solid #edf0f3; }
  }
</style>
