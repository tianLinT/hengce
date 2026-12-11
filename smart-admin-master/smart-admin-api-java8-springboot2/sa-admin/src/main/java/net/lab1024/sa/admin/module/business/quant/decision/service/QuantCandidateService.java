package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.analysis.client.EastmoneyAnalysisClient;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.SectorFundFlowVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.ThemeSecurityVO;
import net.lab1024.sa.admin.module.business.quant.analysis.service.QuantFundFlowService;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantCandidateDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPositionDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.dto.CandidateQuoteRowDTO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.CandidateQueryForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPositionEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.CandidatePoolVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorScoreVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantCandidateIndustryStatsVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantCandidateVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantCorporateActionEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.RealtimeQuoteVO;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantCorporateActionDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantTradeCalendarDao;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantDataQualityService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantMarketRuleService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantMarketService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantSecurityStatusHistoryService;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.vo.QuantRiskGateResult;
import net.lab1024.sa.admin.module.business.quant.monitor.service.QuantRiskGateService;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 量化候选池扫描实现。
 *
 * <p>使用本地前复权日K和按披露日对齐的本地财报进行综合评分，并把主力净流入板块作为独立共振提示；
 * 扫描过程不调用知兔，资金流也不会直接增加100分综合评分。</p>
 */
@Slf4j
@Service
public class QuantCandidateService {

    private static final int HISTORY_COUNT = 80;
    private static final int DATABASE_BATCH_SIZE = 300;
    private static final int INTRADAY_PREFILTER_LIMIT = 50;
    private static final int MIN_STOCK_LISTING_CALENDAR_DAYS = 60;
    private static final long FLOW_CACHE_MILLIS = 60_000L;
    private static final BigDecimal FULL_MARKET_COVERAGE_PCT = new BigDecimal("80");
    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");
    private static final BigDecimal INTRADAY_INVALIDATION_PCT = new BigDecimal("5.00");
    private static final int CORPORATE_ACTION_LOOKAHEAD_DAYS = 5;
    private static final BigDecimal NEAR_SELECTION_BOUNDARY_POINTS = new BigDecimal("1.50");

    @Resource
    private QuantCandidateDao quantCandidateDao;
    @Resource
    private QuantPositionDao quantPositionDao;
    @Resource
    private QuantDecisionEngine quantDecisionEngine;
    @Resource
    private QuantFundFlowService quantFundFlowService;
    @Resource
    private EastmoneyAnalysisClient eastmoneyAnalysisClient;
    @Resource
    private QuantStrategyVersionService quantStrategyVersionService;
    @Resource
    private QuantFactorConfigService factorConfigService;
    @Resource
    private QuantCandidateEvidenceService candidateEvidenceService;
    @Resource
    private QuantCandidateRankSnapshotService candidateRankSnapshotService;
    @Resource
    private QuantResearchCandidateSnapshotService researchCandidateSnapshotService;
    @Resource
    private QuantRecommendationReadinessService recommendationReadinessService;
    @Resource
    private QuantMlInferenceService mlInferenceService;
    @Resource
    private QuantRiskGateService riskGateService;
    @Resource
    private QuantDataQualityService quantDataQualityService;
    @Resource
    private QuantMarketService quantMarketService;
    @Resource
    private QuantCorporateActionDao corporateActionDao;
    @Resource
    private QuantMarketRuleService quantMarketRuleService = new QuantMarketRuleService();
    @Resource
    private QuantTradeCalendarDao quantTradeCalendarDao;
    @Resource
    private QuantSecurityStatusHistoryService securityStatusHistoryService = new QuantSecurityStatusHistoryService();
    @Resource
    private QuantCandidateCrossSectionService candidateCrossSectionService = new QuantCandidateCrossSectionService();
    @Resource
    private QuantCandidateRankingStabilityEngine candidateRankingStabilityEngine =
            new QuantCandidateRankingStabilityEngine();
    private Clock clock = Clock.system(ZoneId.of("Asia/Shanghai"));
    private volatile FlowCache strongFlowCache;

    public ResponseDTO<CandidatePoolVO> scan(CandidateQueryForm form) {
        return scan(form, null, null);
    }

    public ResponseDTO<CandidatePoolVO> scan(CandidateQueryForm form, QuantFactorConfigEntity fixedConfig) {
        return scan(form, fixedConfig, null);
    }

    /** 定时任务没有HTTP登录上下文，正式候选固定归属系统所有者0。 */
    public ResponseDTO<CandidatePoolVO> scanForSystem(CandidateQueryForm form) {
        return scan(form, null, 0L);
    }

    private ResponseDTO<CandidatePoolVO> scan(CandidateQueryForm form, QuantFactorConfigEntity fixedConfig,
                                               Long ownerIdOverride) {
        CandidateQueryForm query = form == null ? new CandidateQueryForm() : form;
        String securityType = StringUtils.defaultIfBlank(query.getSecurityType(), "STOCK");
        String mode = StringUtils.defaultIfBlank(query.getMode(), "CLOSE").toUpperCase();
        boolean intradayMode = "INTRADAY".equals(mode);
        Set<Long> positionSecurityIds = intradayMode ? loadCurrentPositionSecurityIds() : Collections.emptySet();
        int minScore = query.getMinScore() == null ? 50 : query.getMinScore();
        int limit = query.getLimit() == null ? 20 : query.getLimit();
        BigDecimal minAverageAmount = query.getMinAverageAmount() == null ? BigDecimal.ZERO : query.getMinAverageAmount();
        LocalDateTime generatedAt = LocalDateTime.now(clock);
        Long activeVersionId = fixedConfig == null ? activeStrategyVersionId() : null;
        QuantFactorConfigEntity scoringConfig = fixedConfig == null ? factorConfigService.getConfig() : fixedConfig;
        String factorConfigFingerprint = QuantFactorConfigFingerprint.of(scoringConfig);
        Long snapshotOwnerId = ownerIdOverride == null ? requestOwnerId() : ownerIdOverride;
        boolean systemSnapshotContext = ownerIdOverride != null && ownerIdOverride == 0L;

        QuantRiskGateResult gateResult = null;
        if (fixedConfig == null && riskGateService != null) {
            QuantRiskGateService.EvaluationSnapshot gateSnapshot = ownerIdOverride == null
                    ? riskGateService.evaluateCurrent("FACTOR_VERSION", activeVersionId)
                    : riskGateService.evaluate(snapshotOwnerId, "FACTOR_VERSION", activeVersionId, false);
            gateResult = gateSnapshot == null ? null : gateSnapshot.getResult();
        }

        LocalDate completedDate = quantDataQualityService.latestCompletedTradingDate();
        Map<Long, List<CandidateQuoteRowDTO>> grouped = loadCandidateQuotes(securityType, completedDate);
        int dataQualityExcludedCount = quantCandidateDao.countQualityExcludedSecurities(securityType, completedDate);
        if (completedDate == null) {
            completedDate = grouped.values().stream().filter(list -> !list.isEmpty())
                    .map(list -> list.get(list.size() - 1).getTradeDate()).max(LocalDate::compareTo).orElse(null);
        }
        Map<String, FlowContext> flowMap = loadStrongFlowSecurities();

        List<CandidateEvaluation> evaluated = new ArrayList<>();
        int scannedCount = 0;
        int insufficientHistoryCount = 0;
        int staleQuoteCount = 0;
        int excludedNameCount = 0;
        int newStockExcludedCount = 0;
        int lowLiquidityCount = 0;
        int insufficientMetricCount = 0;
        int closeBelowScoreCount = 0;
        Integer highestCloseScore = null;
        int closeQualifiedCount = 0;
        for (List<CandidateQuoteRowDTO> securityRows : grouped.values()) {
            if (securityRows.isEmpty()) continue;
            CandidateQuoteRowDTO info = securityRows.get(0);
            if (!matchesType(info.getSecurityType(), securityType)) continue;
            boolean currentHolding = intradayMode && positionSecurityIds.contains(info.getSecurityId());
            scannedCount++;
            if (securityRows.size() < 60) {
                insufficientHistoryCount++;
                continue;
            }
            LocalDate securityLatestDate = securityRows.get(securityRows.size() - 1).getTradeDate();
            if (completedDate == null || !completedDate.equals(securityLatestDate)) {
                staleQuoteCount++;
                continue;
            }
            boolean stOrDelistingName = securityStatusHistoryService.isStOrDelistingName(
                    info.getSecurityType(), info.getSecurityName());
            if (stOrDelistingName && !currentHolding) {
                excludedNameCount++;
                continue;
            }
            boolean newStock = isNewStock(info, completedDate);
            if (newStock && !currentHolding) {
                newStockExcludedCount++;
                continue;
            }
            BigDecimal averageAmount20 = averageAmount(securityRows, 20);
            boolean lowLiquidity = averageAmount20.compareTo(minAverageAmount) < 0;
            if (lowLiquidity && !currentHolding) {
                lowLiquidityCount++;
                continue;
            }
            List<String> admissionBypassReasons = new ArrayList<>();
            if (currentHolding && stOrDelistingName) admissionBypassReasons.add("ST_OR_DELISTING_NAME");
            if (currentHolding && newStock) admissionBypassReasons.add("LISTING_AGE");
            if (currentHolding && lowLiquidity) admissionBypassReasons.add("LOW_LIQUIDITY");
            List<QuantDailyQuoteEntity> quotes = toQuotes(securityRows);
            QuantDecisionEngine.Metrics metrics = evaluate(quotes, info.getSecurityType(), scoringConfig);
            if (!metrics.isSufficient()) {
                insufficientMetricCount++;
                continue;
            }
            highestCloseScore = highestCloseScore == null ? metrics.getScore() : Math.max(highestCloseScore, metrics.getScore());
            if (metrics.getScore() < minScore) closeBelowScoreCount++;
            else closeQualifiedCount++;
            evaluated.add(new CandidateEvaluation(info, quotes, metrics, averageAmount20,
                    flowMap.get(info.getSymbol()), currentHolding, admissionBypassReasons,
                    factorConfigFingerprint));
        }

        attachUpcomingCorporateActions(evaluated, completedDate);

        List<QuantCandidateVO> closeCandidates = evaluated.stream()
                .filter(item -> item.closeMetrics.getScore() >= minScore)
                .map(this::buildCloseCandidate)
                .collect(Collectors.toCollection(ArrayList::new));
        IntradayScanResult intraday = null;
        List<QuantCandidateVO> qualified;
        int belowScoreCount;
        Integer highestScore;
        if ("INTRADAY".equals(mode)) {
            intraday = scanIntraday(evaluated, scoringConfig, minScore, generatedAt, positionSecurityIds);
            if (intraday.availableCount > 0) {
                qualified = intraday.candidates;
                belowScoreCount = intraday.belowScoreCount;
                highestScore = intraday.highestScore;
            } else {
                qualified = closeCandidates;
                belowScoreCount = closeBelowScoreCount;
                highestScore = highestCloseScore;
            }
        } else {
            qualified = closeCandidates;
            belowScoreCount = closeBelowScoreCount;
            highestScore = highestCloseScore;
        }

        int totalUniverseCount = grouped.size() + dataQualityExcludedCount;
        BigDecimal coveragePct = totalUniverseCount == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(grouped.size()).multiply(ONE_HUNDRED)
                .divide(BigDecimal.valueOf(totalUniverseCount), 2, RoundingMode.HALF_UP);
        boolean fullMarketComparable = coveragePct.compareTo(FULL_MARKET_COVERAGE_PCT) >= 0;
        candidateCrossSectionService.rank(qualified, fullMarketComparable);
        QuantCandidateRankingStabilityEngine.Result stabilityResult =
                new QuantCandidateRankingStabilityEngine.Result(Collections.emptyList(), Collections.emptyList(), false);
        QuantCandidateEvidenceService.LoadResult evidenceLoad = fixedConfig == null
                ? (candidateEvidenceService == null
                    ? QuantCandidateEvidenceService.LoadResult.missing("候选证据服务不可用")
                    : candidateEvidenceService.load(activeVersionId, securityType, completedDate,
                            factorConfigFingerprint))
                : QuantCandidateEvidenceService.LoadResult.simulation();
        boolean rankingHistoryAvailable = true;
        boolean snapshotStored = false;
        boolean snapshotStorageAvailable = true;
        String snapshotStorageType = fixedConfig == null
                ? (systemSnapshotContext ? "FORMAL_CANDIDATE" : "RESEARCH_OBSERVATION") : "NONE";
        String strategyKey = activeVersionId == null ? "CURRENT" : "VERSION:" + activeVersionId;
        if (fixedConfig == null) {
            QuantFactorConfigEntity rankingConfig = scoringConfig;
            FactorLayerValidationResultVO validation = evidenceLoad.getValidation();
            List<Long> historySecurityIds = qualified.stream().map(QuantCandidateVO::getSecurityId)
                    .filter(item -> item != null).collect(Collectors.toList());
            QuantCandidateRankSnapshotService.HistoryResult history;
            if (systemSnapshotContext) {
                history = candidateRankSnapshotService == null
                        ? new QuantCandidateRankSnapshotService.HistoryResult(Collections.emptyMap(), false)
                        : candidateRankSnapshotService.load(0L, strategyKey, securityType, completedDate,
                        historySecurityIds);
            } else {
                history = researchCandidateSnapshotService == null
                        ? new QuantCandidateRankSnapshotService.HistoryResult(Collections.emptyMap(), false)
                        : researchCandidateSnapshotService.load(snapshotOwnerId, strategyKey, securityType,
                        completedDate, historySecurityIds);
            }
            rankingHistoryAvailable = history.isStorageAvailable();
            snapshotStorageAvailable = history.isStorageAvailable();
            if (validation == null) {
                preserveCrossSectionRanking(qualified);
            } else {
                stabilityResult = candidateRankingStabilityEngine.rank(
                        qualified, rankingConfig, validation, history.getHistories(), fullMarketComparable,
                        loadRecentRankingTradingDates(completedDate));
            }
        } else {
            for (QuantCandidateVO candidate : qualified) {
                candidate.setRawRecommendationScore(candidate.getRecommendationScore());
                candidate.setStabilityAdjustedScore(candidate.getRecommendationScore());
            }
        }
        QuantMlInferenceService.Result mlResult = QuantMlInferenceService.Result.noModel("固定参数模拟不加载挑战者模型");
        if (fixedConfig == null && mlInferenceService != null) {
            Map<Long, List<QuantDailyQuoteEntity>> mlQuoteMap = evaluated.stream()
                    .filter(item -> item.info != null && item.info.getSecurityId() != null)
                    .collect(Collectors.toMap(item -> item.info.getSecurityId(), item -> item.quotes,
                            (left, right) -> left, LinkedHashMap::new));
            mlResult = mlInferenceService.enrich(qualified, mlQuoteMap);
        }
        assignIndustryRanks(qualified);
        int qualifiedCount = qualified.size();
        int industryCap = industryDiversifyCap(limit, securityType);
        List<QuantCandidateVO> resultList = pickIndustryDiversifiedCandidates(qualified, limit, industryCap);
        applySelectionBoundary(qualified, resultList, limit);
        int selectedIndustryCount = countSelectedIndustries(resultList);
        List<QuantCandidateIndustryStatsVO> industryStats = buildIndustryStats(qualified, resultList);
        for (int i = 0; i < resultList.size(); i++) resultList.get(i).setRank(i + 1);
        if (fixedConfig == null && "CLOSE".equals(mode) && fullMarketComparable) {
            if (systemSnapshotContext && candidateRankSnapshotService != null
                    && gateResult != null && gateResult.isBuyAllowed()
                    && "AVAILABLE".equals(evidenceLoad.getStatus())
                    && formalSnapshotAllowed(activeVersionId, completedDate)) {
                boolean saved = candidateRankSnapshotService.save(
                        0L, strategyKey, activeVersionId, securityType,
                        completedDate, qualified, resultList, fullMarketComparable, industryCap,
                        minAverageAmount);
                snapshotStored = saved && !qualified.isEmpty();
                snapshotStorageAvailable = saved && snapshotStorageAvailable;
                rankingHistoryAvailable = saved && rankingHistoryAvailable;
            } else if (!systemSnapshotContext && researchCandidateSnapshotService != null) {
                boolean saved = researchCandidateSnapshotService.save(snapshotOwnerId, strategyKey,
                        activeVersionId, securityType, completedDate, qualified, resultList,
                        evidenceLoad.getStatus());
                snapshotStored = saved && !qualified.isEmpty();
                snapshotStorageAvailable = saved && snapshotStorageAvailable;
                rankingHistoryAvailable = saved && rankingHistoryAvailable;
            }
        }

        if (!fullMarketComparable) {
            for (QuantCandidateVO candidate : resultList) {
                candidate.getRisks().add(0, "当前仅覆盖" + coveragePct + "%标的，排名只在本地样本内有效");
            }
        }

        CandidatePoolVO result = new CandidatePoolVO();
        result.setMode(mode);
        result.setQuoteDate(completedDate);
        result.setGeneratedTime(generatedAt);
        result.setTotalUniverseCount(totalUniverseCount);
        result.setLocalDataSecurityCount(grouped.size());
        result.setCoveragePct(coveragePct);
        result.setFullMarketComparable(fullMarketComparable);
        result.setDataQualityExcludedCount(dataQualityExcludedCount);
        result.setScannedCount(scannedCount);
        result.setQualifiedCount(qualifiedCount);
        result.setCloseQualifiedCount(closeQualifiedCount);
        result.setInsufficientHistoryCount(insufficientHistoryCount);
        result.setStaleQuoteCount(staleQuoteCount);
        result.setExcludedNameCount(excludedNameCount);
        result.setNewStockExcludedCount(newStockExcludedCount);
        result.setLowLiquidityCount(lowLiquidityCount);
        result.setInsufficientMetricCount(insufficientMetricCount);
        result.setBelowScoreCount(belowScoreCount);
        result.setHighestScore(highestScore);
        result.setFundFlowAvailable(!flowMap.isEmpty());
        result.setRealtimeRequestedCount(intraday == null ? 0 : intraday.requestedCount);
        result.setRealtimeAvailableCount(intraday == null ? 0 : intraday.availableCount);
        result.setRealtimeDelayedCount(intraday == null ? 0 : intraday.delayedCount);
        result.setRealtimeQuoteTime(intraday == null ? null : intraday.latestQuoteTime);
        result.setIntradayAvailable(intraday != null && intraday.availableCount > 0);
        result.setScanScope("本地覆盖" + grouped.size() + "/" + totalUniverseCount + "只" + typeLabel(securityType)
                + (fullMarketComparable ? "，可进行市场横向比较" : "，当前仅作样本内比较")
                + (intradayMode ? "；盘中仅复评当前持仓与日线候选，不做全市场分钟级选股" : ""));
        result.setDataNote(buildDataNote(mode, completedDate, intraday));
        result.setIndustryDiversified(industryCap > 0);
        result.setIndustryDiversifyCap(industryCap);
        result.setSelectedIndustryCount(selectedIndustryCount);
        result.setIndustryStats(industryStats);
        result.setRankingMethodVersion(QuantCandidateRankingStabilityEngine.METHOD_VERSION);
        result.setRankingHistoryAvailable(rankingHistoryAvailable);
        result.setSnapshotStorageType(snapshotStorageType);
        result.setSnapshotStored(snapshotStored);
        result.setSnapshotStorageAvailable(snapshotStorageAvailable);
        result.setStrategyVersionId(activeVersionId);
        result.setMultiHorizonEvidenceStatus(evidenceLoad.getStatus());
        result.setMultiHorizonEvidenceMethodVersion(evidenceLoad.getMethodVersion());
        result.setMultiHorizonEvidenceNote(evidenceLoad.getNote());
        result.setHorizonEvidences(stabilityResult.getHorizonEvidences());
        result.setGroupStabilities(stabilityResult.getGroupStabilities());
        result.setChallengerModelAvailable(mlResult.isModelAvailable());
        result.setChallengerModelStorageAvailable(mlResult.isStorageAvailable());
        result.setChallengerModelVersion(mlResult.getModelVersion());
        result.setChallengerModelStatus(mlResult.getStatus());
        result.setChallengerPredictedCount(mlResult.getPredictedCount());
        result.setChallengerModelNote(mlResult.getNote());
        result.setDiagnostics(buildDiagnostics(grouped.size(), scannedCount, qualifiedCount, insufficientHistoryCount,
                staleQuoteCount, excludedNameCount, newStockExcludedCount, lowLiquidityCount, insufficientMetricCount, belowScoreCount,
                highestScore, completedDate, minScore, minAverageAmount));
        if (!fullMarketComparable) {
            result.getDiagnostics().add(0, "本地数据覆盖率仅" + coveragePct + "%，当前最高分和排名不代表全市场");
        }
        if (dataQualityExcludedCount > 0) {
            result.getDiagnostics().add(0, dataQualityExcludedCount + "只标的因数据未检查或质量不合格被跳过，可到标的中心查看原因并重试");
        }
        if (industryCap > 0 && qualifiedCount > 0) {
            result.getDiagnostics().add(0, "已启用横截面与行业分散推荐：优先按行业内分位和行业中性推荐分排序，同一行业默认最多" + industryCap
                    + "只；本次入选覆盖" + selectedIndustryCount + "个行业，避免单一行业霸榜");
        }
        if (fixedConfig == null && !stabilityResult.isMultiHorizonAvailable()) {
            result.getDiagnostics().add(0, evidenceLoad.getNote() + "；当前缺少至少两个有效的5/10/20日验证周期，候选分未做多周期调整");
        }
        if (fixedConfig == null && !rankingHistoryAvailable) {
            result.getDiagnostics().add(0, systemSnapshotContext
                    ? "正式候选排名历史不可用，连续性和换手判断已降级；请核对20260829正式候选快照升级SQL"
                    : "研究观察历史不可用，连续性和换手判断已降级；请先执行20261107研究候选快照升级SQL并确认当前用户已登录");
        }
        if (fixedConfig == null && stabilityResult.isMultiHorizonAvailable()) {
            result.getDiagnostics().add(0, "已使用" + evidenceLoad.getMethodVersion()
                    + "的5/10/20日证据、连续观察、排名跳变和换手惩罚生成稳定推荐分");
        }
        if (fixedConfig == null && mlResult.isModelAvailable()) {
            result.getDiagnostics().add(0, "挑战者模型" + mlResult.getModelVersion() + "已旁路预测"
                    + mlResult.getPredictedCount() + "只A股，仅用于前向观察，不影响正式排序");
        } else if (fixedConfig == null && !mlResult.isStorageAvailable()) {
            result.getDiagnostics().add(0, mlResult.getNote());
        }
        if (intraday != null) {
            result.getDiagnostics().add(0, "盘中模式仅复评当前持仓" + intraday.positionCount + "只和日线候选" + intraday.closeCandidateCount + "只，避免全市场分钟级请求");
            if (!intraday.sessionOpen) {
                result.getDiagnostics().add(0, "当前不在连续交易时段，盘中模式已回退展示最近收盘候选");
            } else if (intraday.availableCount == 0) {
                result.getDiagnostics().add(0, "实时行情暂不可用，盘中模式已回退展示最近收盘候选");
            } else if (intraday.delayedCount > 0) {
                result.getDiagnostics().add(0, intraday.delayedCount + "只实时行情延迟或时间无效，未参与盘中复评");
            }
        }
        applyPoolBuyGate(result, resultList, gateResult, fixedConfig != null);
        applyEvidenceQualificationGate(result, resultList, fixedConfig, evidenceLoad);
        applyRecommendationActionStatus(resultList);
        applyLayeredEvidence(result, resultList);
        applyRecommendationActionSummary(result, resultList);
        result.setCandidates(resultList);
        return ResponseDTO.ok(result);
    }

    private Long activeStrategyVersionId() {
        if (quantStrategyVersionService == null) return null;
        try {
            return quantStrategyVersionService.list().stream()
                    .filter(item -> Boolean.TRUE.equals(item.getActiveFlag()))
                    .map(item -> item.getVersionId()).findFirst().orElse(null);
        } catch (Exception e) {
            log.warn("load active strategy version for candidate ranking failed", e);
            return null;
        }
    }

    private Long requestOwnerId() {
        try {
            return AdminRequestUtil.getRequestUserId();
        } catch (Exception ignored) {
            return null;
        }
    }

    /** 正式表必须同时满足统一就绪度，且版本和数据日都与本次扫描一致。 */
    private boolean formalSnapshotAllowed(Long activeVersionId, LocalDate completedDate) {
        if (recommendationReadinessService == null || activeVersionId == null || completedDate == null) return false;
        try {
            net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantRecommendationReadinessVO readiness =
                    recommendationReadinessService.current();
            return Boolean.TRUE.equals(readiness.getFormalRecommendationAllowed())
                    && activeVersionId.equals(readiness.getStrategyVersionId())
                    && completedDate.equals(readiness.getDataDate());
        } catch (Exception e) {
            log.warn("formal candidate readiness check failed; formal snapshot skipped", e);
            return false;
        }
    }
    /**
     * 将全市场候选日K拆成小批次读取，避免单条SQL返回约四十万行导致连接或驱动缓冲区中断。
     */
    private Map<Long, List<CandidateQuoteRowDTO>> loadCandidateQuotes(String securityType, LocalDate cutoffDate) {
        List<Long> securityIds = quantCandidateDao.selectCandidateSecurityIds(securityType, cutoffDate);
        if (securityIds == null || securityIds.isEmpty()) {
            return new LinkedHashMap<>();
        }
        LocalDate startDate = quantCandidateDao.selectCandidateHistoryStartDate(HISTORY_COUNT, cutoffDate);
        if (startDate == null) {
            return new LinkedHashMap<>();
        }

        Map<Long, List<CandidateQuoteRowDTO>> grouped = new LinkedHashMap<>();
        for (int from = 0; from < securityIds.size(); from += DATABASE_BATCH_SIZE) {
            List<Long> batch = securityIds.subList(from, Math.min(from + DATABASE_BATCH_SIZE, securityIds.size()));
            List<CandidateQuoteRowDTO> batchRows = loadCandidateBatch(batch, startDate, cutoffDate);
            for (CandidateQuoteRowDTO row : batchRows) {
                grouped.computeIfAbsent(row.getSecurityId(), key -> new ArrayList<>()).add(row);
            }
        }
        return grouped;
    }

    /**
     * 通信异常通常会使当前连接失效；重试一次可由连接池重新获取健康连接。
     */
    private List<CandidateQuoteRowDTO> loadCandidateBatch(List<Long> securityIds, LocalDate startDate, LocalDate cutoffDate) {
        try {
            return quantCandidateDao.selectRecentCandidateQuotesBySecurityIds(securityIds, startDate, cutoffDate);
        } catch (RecoverableDataAccessException exception) {
            log.warn("候选池读取{}只标的日K时连接中断，使用新连接重试一次", securityIds.size());
            return quantCandidateDao.selectRecentCandidateQuotesBySecurityIds(securityIds, startDate, cutoffDate);
        }
    }
    private QuantDecisionEngine.Metrics evaluate(List<QuantDailyQuoteEntity> quotes, String securityType,
                                                  QuantFactorConfigEntity scoringConfig) {
        return quantDecisionEngine.evaluate(quotes, quotes.size() - 1, scoringConfig, securityType);
    }

    private QuantCandidateVO buildCloseCandidate(CandidateEvaluation item) {
        QuantCandidateVO candidate = buildCandidate(item.info, item.quotes, item.closeMetrics,
                item.averageAmount20, item.flow, item.currentHolding, item.admissionBypassReasons,
                item.factorConfigFingerprint);
        candidate.setCurrentPrice(candidate.getClosePrice());
        candidate.setCloseScore(item.closeMetrics.getScore());
        candidate.setScoreChange(0);
        candidate.setIntraday(false);
        candidate.setDelayedFlag(false);
        applyCandidateTradability(candidate, item, null);
        return candidate;
    }

    private IntradayScanResult scanIntraday(List<CandidateEvaluation> evaluated,
                                            QuantFactorConfigEntity fixedConfig,
                                            int minScore,
                                            LocalDateTime now,
                                            Set<Long> positionSecurityIds) {
        IntradayScanResult result = new IntradayScanResult();
        result.sessionOpen = isContinuousTradingSession(now);
        if (!result.sessionOpen || evaluated.isEmpty()) return result;

        Map<Long, CandidateEvaluation> evaluationMap = evaluated.stream().collect(Collectors.toMap(
                item -> item.info.getSecurityId(), item -> item, (left, right) -> left, LinkedHashMap::new));
        LinkedHashSet<Long> preselectedIds = new LinkedHashSet<>();
        for (Long securityId : positionSecurityIds == null ? Collections.<Long>emptySet() : positionSecurityIds) {
            if (evaluationMap.containsKey(securityId)) preselectedIds.add(securityId);
        }
        result.positionCount = preselectedIds.size();

        List<CandidateEvaluation> closePreselected = evaluated.stream()
                .filter(item -> item.closeMetrics.getScore() >= minScore)
                .sorted(Comparator.comparing((CandidateEvaluation item) -> item.closeMetrics.getScore()).reversed()
                        .thenComparing(item -> item.averageAmount20, Comparator.nullsLast(Comparator.reverseOrder())))
                .collect(Collectors.toList());
        for (CandidateEvaluation item : closePreselected) {
            if (preselectedIds.size() - result.positionCount >= INTRADAY_PREFILTER_LIMIT) break;
            if (preselectedIds.add(item.info.getSecurityId())) result.closeCandidateCount++;
        }
        if (preselectedIds.isEmpty()) return result;
        List<CandidateEvaluation> preselected = preselectedIds.stream()
                .map(evaluationMap::get)
                .filter(item -> item != null)
                .collect(Collectors.toList());
        result.requestedCount = preselected.size();
        List<Long> securityIds = preselected.stream().map(item -> item.info.getSecurityId()).collect(Collectors.toList());
        Map<Long, RealtimeQuoteVO> realtimeMap = new HashMap<>();
        try {
            List<QuantSecurityEntity> securities = quantMarketService.getSecurities(securityIds);
            realtimeMap = quantMarketService.getRealtimeQuotes(securities, false).stream()
                    .collect(Collectors.toMap(RealtimeQuoteVO::getSecurityId, item -> item, (left, right) -> left));
        } catch (RuntimeException exception) {
            log.warn("候选池盘中实时行情刷新失败，回退最近收盘候选: {}", exception.getMessage());
            return result;
        }

        for (CandidateEvaluation item : preselected) {
            RealtimeQuoteVO realtime = realtimeMap.get(item.info.getSecurityId());
            if (!validIntradayQuote(realtime, now)) {
                result.delayedCount++;
                continue;
            }
            List<QuantDailyQuoteEntity> intradayQuotes = new ArrayList<>(item.quotes);
            intradayQuotes.add(buildIntradayQuote(item, realtime, now));
            QuantDecisionEngine.Metrics metrics = evaluate(intradayQuotes, item.info.getSecurityType(), fixedConfig);
            if (!metrics.isSufficient()) {
                result.delayedCount++;
                continue;
            }
            result.availableCount++;
            result.highestScore = result.highestScore == null ? metrics.getScore()
                    : Math.max(result.highestScore, metrics.getScore());
            if (metrics.getScore() < minScore) {
                result.belowScoreCount++;
                continue;
            }
            QuantCandidateVO candidate = buildCandidate(item.info, intradayQuotes, metrics,
                    item.averageAmount20, item.flow, item.currentHolding, item.admissionBypassReasons,
                    item.factorConfigFingerprint);
            BigDecimal closePrice = item.quotes.get(item.quotes.size() - 1).getClosePrice();
            candidate.setClosePrice(price(closePrice));
            candidate.setCurrentPrice(price(realtime.getLastPrice()));
            candidate.setQuoteDate(now.toLocalDate());
            candidate.setQuoteTime(realtime.getQuoteTime());
            candidate.setCloseScore(item.closeMetrics.getScore());
            candidate.setScoreChange(metrics.getScore() - item.closeMetrics.getScore());
            candidate.setIntraday(true);
            candidate.setDelayedFlag(Boolean.TRUE.equals(realtime.getDelayedFlag()));
            applyCandidateTradability(candidate, item, realtime);
            candidate.getReasons().add(0, "盘中临时评分" + metrics.getScore() + "分，上一收盘评分"
                    + item.closeMetrics.getScore() + "分；收盘后需重新确认");
            result.candidates.add(candidate);
            if (result.latestQuoteTime == null || result.latestQuoteTime.isBefore(realtime.getQuoteTime())) {
                result.latestQuoteTime = realtime.getQuoteTime();
            }
        }
        return result;
    }

    private boolean validIntradayQuote(RealtimeQuoteVO quote, LocalDateTime now) {
        return quote != null && quote.getLastPrice() != null && quote.getLastPrice().signum() > 0
                && quote.getQuoteTime() != null && quote.getQuoteTime().toLocalDate().equals(now.toLocalDate())
                && !quote.getQuoteTime().isAfter(now.plusMinutes(1))
                && !Boolean.TRUE.equals(quote.getDelayedFlag());
    }

    private QuantDailyQuoteEntity buildIntradayQuote(CandidateEvaluation item, RealtimeQuoteVO realtime,
                                                      LocalDateTime now) {
        QuantDailyQuoteEntity previous = item.quotes.get(item.quotes.size() - 1);
        BigDecimal lastPrice = realtime.getLastPrice();
        QuantDailyQuoteEntity quote = new QuantDailyQuoteEntity();
        quote.setSecurityId(item.info.getSecurityId());
        quote.setTradeDate(now.toLocalDate());
        quote.setOpenPrice(validPriceOr(realtime.getOpenPrice(), lastPrice));
        quote.setHighPrice(validPriceOr(realtime.getHighPrice(), lastPrice));
        quote.setLowPrice(validPriceOr(realtime.getLowPrice(), lastPrice));
        quote.setClosePrice(lastPrice);
        quote.setPrevClose(validPriceOr(realtime.getPrevClose(), previous.getClosePrice()));
        quote.setVolume(projectVolume(realtime.getVolume(), now.toLocalTime()));
        quote.setAmount(projectAmount(realtime.getAmount(), now.toLocalTime()));
        return quote;
    }

    private BigDecimal validPriceOr(BigDecimal value, BigDecimal fallback) {
        return value == null || value.signum() <= 0 ? fallback : value;
    }

    private Long projectVolume(Long current, LocalTime time) {
        if (current == null || current <= 0) return current;
        int elapsed = Math.max(15, elapsedTradingMinutes(time));
        return Math.max(current, BigDecimal.valueOf(current).multiply(BigDecimal.valueOf(240))
                .divide(BigDecimal.valueOf(elapsed), 0, RoundingMode.HALF_UP).longValue());
    }

    private BigDecimal projectAmount(BigDecimal current, LocalTime time) {
        if (current == null || current.signum() <= 0) return current;
        int elapsed = Math.max(15, elapsedTradingMinutes(time));
        return current.multiply(BigDecimal.valueOf(240))
                .divide(BigDecimal.valueOf(elapsed), 2, RoundingMode.HALF_UP).max(current);
    }

    private int elapsedTradingMinutes(LocalTime time) {
        LocalTime morningOpen = LocalTime.of(9, 30);
        LocalTime morningClose = LocalTime.of(11, 30);
        LocalTime afternoonOpen = LocalTime.of(13, 0);
        if (!time.isAfter(morningOpen)) return 0;
        if (!time.isAfter(morningClose)) return (int) java.time.Duration.between(morningOpen, time).toMinutes();
        if (time.isBefore(afternoonOpen)) return 120;
        return Math.min(240, 120 + (int) java.time.Duration.between(afternoonOpen, time).toMinutes());
    }

    private boolean isContinuousTradingSession(LocalDateTime now) {
        int weekday = now.getDayOfWeek().getValue();
        if (weekday > 5) return false;
        LocalTime time = now.toLocalTime();
        boolean morning = !time.isBefore(LocalTime.of(9, 30)) && !time.isAfter(LocalTime.of(11, 30));
        boolean afternoon = !time.isBefore(LocalTime.of(13, 0)) && !time.isAfter(LocalTime.of(15, 0));
        return morning || afternoon;
    }

    /**
     * 候选池默认做行业分散：先保留高分排序，再对同一行业设置软上限。
     * 如果行业数量不足导致结果不满，再用剩余高分候选补齐，避免为了分散而返回过少标的。
     */
    private List<QuantCandidateVO> pickIndustryDiversifiedCandidates(List<QuantCandidateVO> sortedCandidates,
                                                                     int limit,
                                                                     int industryCap) {
        int safeLimit = Math.max(0, Math.min(limit, sortedCandidates == null ? 0 : sortedCandidates.size()));
        if (safeLimit == 0) return new ArrayList<>();
        if (industryCap <= 0) return new ArrayList<>(sortedCandidates.subList(0, safeLimit));
        List<QuantCandidateVO> result = new ArrayList<>();
        Set<Long> selectedIds = new LinkedHashSet<>();
        Map<String, Integer> industryCounts = new LinkedHashMap<>();
        for (QuantCandidateVO candidate : sortedCandidates) {
            if (result.size() >= safeLimit) break;
            String industryKey = industryKey(candidate);
            int count = industryCounts.getOrDefault(industryKey, 0);
            if (count >= industryCap) continue;
            result.add(candidate);
            selectedIds.add(candidate.getSecurityId());
            industryCounts.put(industryKey, count + 1);
        }
        if (result.size() < safeLimit) {
            for (QuantCandidateVO candidate : sortedCandidates) {
                if (result.size() >= safeLimit) break;
                if (selectedIds.contains(candidate.getSecurityId())) continue;
                result.add(candidate);
                selectedIds.add(candidate.getSecurityId());
            }
        }
        return result;
    }

    private List<LocalDate> loadRecentRankingTradingDates(LocalDate completedDate) {
        if (completedDate == null || quantTradeCalendarDao == null) return Collections.emptyList();
        try {
            List<LocalDate> dates = quantTradeCalendarDao.selectRecentTradingDatesThroughDate(completedDate, 6);
            return dates == null ? Collections.emptyList() : dates;
        } catch (RuntimeException exception) {
            log.warn("候选连续观察交易日历读取失败，降级为历史出现次数: {}", exception.getMessage());
            return Collections.emptyList();
        }
    }

    private void applySelectionBoundary(List<QuantCandidateVO> qualified,
                                        List<QuantCandidateVO> selected,
                                        int limit) {
        if (qualified == null || qualified.isEmpty()) return;
        int safeLimit = Math.max(0, Math.min(limit, qualified.size()));
        if (safeLimit == 0) return;
        if (qualified.size() <= safeLimit) {
            for (QuantCandidateVO candidate : qualified) {
                candidate.setSelectionBoundaryStatus("NO_COMPETITIVE_CUTOFF");
            }
            return;
        }
        BigDecimal boundary = decimal(qualified.get(safeLimit - 1).getRecommendationScore());
        Set<Long> selectedIds = selected == null ? Collections.emptySet() : selected.stream()
                .filter(item -> item != null && item.getSecurityId() != null)
                .map(QuantCandidateVO::getSecurityId).collect(Collectors.toSet());
        for (QuantCandidateVO candidate : qualified) {
            BigDecimal distance = decimal(candidate.getRecommendationScore()).subtract(boundary)
                    .setScale(2, RoundingMode.HALF_UP);
            candidate.setSelectionBoundaryScore(boundary.setScale(2, RoundingMode.HALF_UP));
            candidate.setSelectionBoundaryDistance(distance);
            boolean selectedCandidate = candidate.getSecurityId() != null && selectedIds.contains(candidate.getSecurityId());
            if (distance.abs().compareTo(NEAR_SELECTION_BOUNDARY_POINTS) <= 0) {
                candidate.setSelectionBoundaryStatus("NEAR_BOUNDARY");
                addBoundaryWarning(candidate, "距入选边界仅" + distance.abs() + "分，需继续观察排名稳定性");
                if ("STABLE".equals(candidate.getStabilityStatus())) candidate.setStabilityStatus("BOUNDARY_NEAR");
            } else if (distance.signum() > 0) {
                candidate.setSelectionBoundaryStatus("CLEAR_ABOVE");
            } else if (selectedCandidate) {
                candidate.setSelectionBoundaryStatus("DIVERSIFIED_BELOW_BOUNDARY");
                addBoundaryWarning(candidate, "因行业分散进入展示，稳定推荐分低于全量Top-" + safeLimit
                        + "边界" + distance.abs() + "分");
            } else {
                candidate.setSelectionBoundaryStatus("BELOW_BOUNDARY");
            }
        }
    }

    private void addBoundaryWarning(QuantCandidateVO candidate, String message) {
        if (!candidate.getInvalidationReasons().contains(message)) candidate.getInvalidationReasons().add(message);
        if (!candidate.getRisks().contains(message)) candidate.getRisks().add(0, message);
    }

    private int industryDiversifyCap(int limit, String securityType) {
        if ("ETF".equalsIgnoreCase(securityType)) return 0;
        if (limit <= 10) return 2;
        if (limit <= 30) return 3;
        if (limit <= 60) return 5;
        return 8;
    }

    private int countSelectedIndustries(List<QuantCandidateVO> candidates) {
        if (candidates == null || candidates.isEmpty()) return 0;
        return (int) candidates.stream().map(this::industryKey).distinct().count();
    }

    private void assignIndustryRanks(List<QuantCandidateVO> candidates) {
        if (candidates == null || candidates.isEmpty()) return;
        Map<String, List<QuantCandidateVO>> grouped = new LinkedHashMap<>();
        for (QuantCandidateVO candidate : candidates) {
            grouped.computeIfAbsent(industryKey(candidate), key -> new ArrayList<>()).add(candidate);
        }
        for (List<QuantCandidateVO> items : grouped.values()) {
            int count = items.size();
            for (int i = 0; i < items.size(); i++) {
                QuantCandidateVO candidate = items.get(i);
                candidate.setIndustryRank(i + 1);
                candidate.setIndustryCandidateCount(count);
            }
        }
    }

    private List<QuantCandidateIndustryStatsVO> buildIndustryStats(List<QuantCandidateVO> qualified,
                                                                    List<QuantCandidateVO> selected) {
        if (qualified == null || qualified.isEmpty()) return new ArrayList<>();
        Map<String, List<QuantCandidateVO>> qualifiedMap = new LinkedHashMap<>();
        for (QuantCandidateVO candidate : qualified) {
            qualifiedMap.computeIfAbsent(industryKey(candidate), key -> new ArrayList<>()).add(candidate);
        }
        Map<String, List<QuantCandidateVO>> selectedMap = new LinkedHashMap<>();
        if (selected != null) {
            for (QuantCandidateVO candidate : selected) {
                selectedMap.computeIfAbsent(industryKey(candidate), key -> new ArrayList<>()).add(candidate);
            }
        }
        int totalQualified = qualified.size();
        List<QuantCandidateIndustryStatsVO> result = new ArrayList<>();
        for (Map.Entry<String, List<QuantCandidateVO>> entry : qualifiedMap.entrySet()) {
            List<QuantCandidateVO> items = entry.getValue();
            if (items.isEmpty()) continue;
            QuantCandidateIndustryStatsVO stats = new QuantCandidateIndustryStatsVO();
            QuantCandidateVO top = items.get(0);
            int scoreSum = 0;
            int highestScore = 0;
            for (QuantCandidateVO item : items) {
                int score = item.getTotalScore() == null ? 0 : item.getTotalScore();
                scoreSum += score;
                highestScore = Math.max(highestScore, score);
            }
            List<QuantCandidateVO> selectedItems = selectedMap.getOrDefault(entry.getKey(), Collections.emptyList());
            List<String> selectedNames = selectedItems.stream()
                    .limit(4)
                    .map(item -> item.getSecurityName() + "(" + item.getSymbol() + ")")
                    .collect(Collectors.toList());
            stats.setIndustryName(entry.getKey());
            stats.setQualifiedCount(items.size());
            stats.setSelectedCount(selectedItems.size());
            stats.setHighestScore(highestScore);
            stats.setAverageScore(BigDecimal.valueOf(scoreSum)
                    .divide(BigDecimal.valueOf(items.size()), 2, RoundingMode.HALF_UP));
            stats.setConcentrationPct(BigDecimal.valueOf(items.size()).multiply(ONE_HUNDRED)
                    .divide(BigDecimal.valueOf(totalQualified), 2, RoundingMode.HALF_UP));
            stats.setTopSecurityName(top.getSecurityName());
            stats.setTopSymbol(top.getSymbol());
            stats.setSelectedSecurityNames(selectedNames);
            result.add(stats);
        }
        result.sort(Comparator.comparing(QuantCandidateIndustryStatsVO::getSelectedCount, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(QuantCandidateIndustryStatsVO::getQualifiedCount, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(QuantCandidateIndustryStatsVO::getAverageScore, Comparator.nullsLast(Comparator.reverseOrder())));
        return result;
    }

    private String industryKey(QuantCandidateVO candidate) {
        if (candidate == null) return "行业待补充";
        if ("ETF".equalsIgnoreCase(candidate.getSecurityType())) return "ETF";
        return StringUtils.defaultIfBlank(candidate.getIndustryName(), "行业待补充").trim();
    }
    private String buildDataNote(String mode, LocalDate completedDate, IntradayScanResult intraday) {
        String base = "收盘基准日" + (completedDate == null ? "待确认" : completedDate)
                + "；基本面只读取该日前已披露财报，板块资金只作共振提示。";
        if (!"INTRADAY".equals(mode)) {
            return base + " 当前为收盘筛选，不请求全市场实时行情。结果不构成投资建议。";
        }
        if (intraday == null || !intraday.sessionOpen) {
            return base + " 当前不在连续交易时段，盘中模式已回退为收盘候选。";
        }
        if (intraday.availableCount == 0) {
            return base + " 实时行情不可用，盘中模式已回退为收盘候选。";
        }
        return base + " 盘中模式只复评当前持仓" + intraday.positionCount + "只 + 日线候选"
                + intraday.closeCandidateCount + "只，共" + intraday.requestedCount + "只刷新实时行情，"
                + intraday.availableCount + "只完成盘中临时复评；盘中评分不是收盘确认信号。";
    }

    private Set<Long> loadCurrentPositionSecurityIds() {
        Long employeeId = AdminRequestUtil.getRequestUserId();
        if (employeeId == null) return Collections.emptySet();
        return quantPositionDao.selectList(new LambdaQueryWrapper<QuantPositionEntity>()
                        .eq(QuantPositionEntity::getEmployeeId, employeeId)
                        .eq(QuantPositionEntity::getDeletedFlag, false))
                .stream()
                .filter(item -> item.getSecurityId() != null)
                .map(QuantPositionEntity::getSecurityId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private List<String> buildDiagnostics(int localDataSecurityCount, int scannedCount, int qualifiedCount,
                                          int insufficientHistoryCount, int staleQuoteCount, int excludedNameCount,
                                          int newStockExcludedCount,
                                          int lowLiquidityCount, int insufficientMetricCount, int belowScoreCount,
                                          Integer highestScore, LocalDate latestDate, int minScore,
                                          BigDecimal minAverageAmount) {
        List<String> result = new ArrayList<>();
        if (localDataSecurityCount == 0) {
            result.add("本地没有可用于候选扫描的前复权日K，请先到标的中心同步A股或ETF日K。");
        }
        if (localDataSecurityCount > 0 && scannedCount == 0) {
            result.add("当前标的类型下没有可扫描对象，可切换A股、ETF或全部后重试。");
        }
        if (latestDate == null) {
            result.add("未找到最新共同交易日，候选池无法判断日K是否新鲜。");
        }
        addDiagnostic(result, insufficientHistoryCount, "只标的日K不足60根");
        addDiagnostic(result, staleQuoteCount, "只标的不是最新共同交易日行情");
        addDiagnostic(result, excludedNameCount, "只标的因ST或退市名称被排除");
        addDiagnostic(result, newStockExcludedCount, "只股票因上市不足60个自然日被排除");
        addDiagnostic(result, lowLiquidityCount, "只标的低于20日日均成交额" + formatAmountForDiagnostic(minAverageAmount));
        addDiagnostic(result, insufficientMetricCount, "只标的关键技术指标不足，无法计算综合因子");
        if (belowScoreCount > 0) {
            result.add(belowScoreCount + "只标的低于最低评分" + minScore + "分");
        }
        if (highestScore != null) {
            result.add("本次可计算标的最高综合评分为" + highestScore + "分");
        }
        if (result.isEmpty()) {
            result.add(qualifiedCount > 0 ? "当前条件已有候选，可继续查看详细分析。" : "本次没有命中候选，可先把最低评分设为50、日均成交额设为0后复核本地数据。");
        }
        return result;
    }

    private void addDiagnostic(List<String> diagnostics, int count, String message) {
        if (count > 0) diagnostics.add(count + message);
    }

    private String formatAmountForDiagnostic(BigDecimal value) {
        if (value == null || value.signum() == 0) return "0";
        BigDecimal absolute = value.abs();
        if (absolute.compareTo(new BigDecimal("100000000")) >= 0) {
            return value.divide(new BigDecimal("100000000"), 2, RoundingMode.HALF_UP) + "亿";
        }
        return value.divide(new BigDecimal("10000"), 2, RoundingMode.HALF_UP) + "万";
    }

    private QuantCandidateVO buildCandidate(CandidateQuoteRowDTO info, List<QuantDailyQuoteEntity> quotes,
                                             QuantDecisionEngine.Metrics metrics, BigDecimal averageAmount20,
                                             FlowContext flow, boolean currentHolding,
                                             List<String> admissionBypassReasons,
                                             String factorConfigFingerprint) {
        QuantCandidateVO result = new QuantCandidateVO();
        QuantDailyQuoteEntity latest = quotes.get(quotes.size() - 1);
        result.setSecurityId(info.getSecurityId());
        result.setSymbol(info.getSymbol());
        result.setSecurityName(info.getSecurityName());
        result.setSecurityType(info.getSecurityType());
        result.setMarket(info.getMarket());
        result.setIndustryName(StringUtils.defaultIfBlank(info.getIndustryName(), "行业待补充"));
        result.setListingDate(info.getListingDate());
        result.setRecentKlineCount(quotes.size());
        result.setCurrentHolding(currentHolding);
        result.setAdmissionBypassReasons(admissionBypassReasons == null
                ? new ArrayList<>() : new ArrayList<>(admissionBypassReasons));
        result.setQuoteDate(latest.getTradeDate());
        result.setClosePrice(price(latest.getClosePrice()));
        result.setCurrentPrice(price(latest.getClosePrice()));
        BigDecimal previousClose = latest.getPrevClose() == null && quotes.size() > 1
                ? quotes.get(quotes.size() - 2).getClosePrice() : latest.getPrevClose();
        result.setChangePct(previousClose == null ? null : percentRatio(latest.getClosePrice().subtract(previousClose), previousClose));
        result.setReturn20Pct(metrics.getReturn20() == null ? null : metrics.getReturn20().multiply(ONE_HUNDRED).setScale(2, RoundingMode.HALF_UP));
        result.setAverageAmount20(averageAmount20.setScale(2, RoundingMode.HALF_UP));
        result.setTotalScore(metrics.getScore());
        result.setFactorConfigFingerprint(factorConfigFingerprint);
        result.setCloseScore(metrics.getScore());
        result.setScoreChange(0);
        result.setIntraday(false);
        result.setDelayedFlag(false);
        result.setFundamentalAvailable(metrics.isFundamentalAvailable());
        result.setFundamentalDataStatus(metrics.getFundamentalDataStatus());
        result.setFundamentalUnavailableReason(metrics.getFundamentalUnavailableReason());
        result.setFundamentalCoveragePct(metrics.getFundamentalCoveragePct());
        result.setConfiguredFundamentalWeight(metrics.getConfiguredFundamentalWeight());
        result.setEffectiveFundamentalWeight(metrics.getEffectiveFundamentalWeight());
        result.setTrendScore(factorScore(metrics, "TREND"));
        result.setTrendMaxScore(factorMaxScore(metrics, "TREND"));
        result.setMomentumScore(factorScore(metrics, "MOMENTUM"));
        result.setMomentumMaxScore(factorMaxScore(metrics, "MOMENTUM"));
        result.setVolumeScore(factorScore(metrics, "VOLUME"));
        result.setVolumeMaxScore(factorMaxScore(metrics, "VOLUME"));
        result.setRiskScore(factorScore(metrics, "RISK"));
        result.setRiskMaxScore(factorMaxScore(metrics, "RISK"));
        result.setStabilityScore(factorScore(metrics, "STABILITY"));
        result.setStabilityMaxScore(factorMaxScore(metrics, "STABILITY"));
        result.setFundamentalScore(factorScore(metrics, "FUNDAMENTAL"));
        result.setFundamentalMaxScore(factorMaxScore(metrics, "FUNDAMENTAL"));
        result.setCandidateLevel(metrics.getScore() >= 80 ? "重点关注" : metrics.getScore() >= 75 ? "参考买入" : "等待确认");
        int riskMaxScore = factorMaxScore(metrics, "RISK");
        double riskRatio = riskMaxScore == 0 ? 0 : (double) result.getRiskScore() / riskMaxScore;
        result.setRiskLevel(riskRatio >= 0.8 ? "较低" : riskRatio >= 0.5 ? "中等" : "较高");
        result.setTradabilityStatus("TRADABLE");
        result.getTradabilityReasons().add("评分日存在有效OHLC、成交量和成交额");
        result.getTradabilityReasons().add("近20日日均成交额" + formatAmountForDiagnostic(averageAmount20));
        result.setRecommendationValidFrom(latest.getTradeDate());
        result.setRecommendationValidThrough(latest.getTradeDate());
        result.setRecommendationValidityStatus("VALID_UNTIL_NEXT_CLOSE");
        result.setRecommendationValidityRule("仅对当前评分数据有效；出现新收盘K线、价格偏离基准收盘5%或风险状态变化后必须重新计算");
        result.setCorporateActionRiskStatus("CLEAR");
        BigDecimal atr = metrics.getAtr14() == null ? latest.getClosePrice().multiply(new BigDecimal("0.03")) : metrics.getAtr14();
        result.setEntryLow(price(latest.getClosePrice().subtract(atr.multiply(new BigDecimal("0.50")))));
        result.setEntryHigh(price(latest.getClosePrice().add(atr.multiply(new BigDecimal("0.25")))));
        result.setStopLoss(price(latest.getClosePrice().subtract(atr.multiply(new BigDecimal("2"))).max(latest.getClosePrice().multiply(new BigDecimal("0.85")))));
        result.setTargetPrice(price(latest.getClosePrice().add(atr.multiply(new BigDecimal("3")))));
        result.getReasons().add("量价与基本面综合评分" + metrics.getScore() + "分");
        result.getReasons().add("趋势" + result.getTrendScore() + "/" + factorMaxScore(metrics, "TREND")
                + "，动量" + result.getMomentumScore() + "/" + factorMaxScore(metrics, "MOMENTUM")
                + "，量价" + result.getVolumeScore() + "/" + factorMaxScore(metrics, "VOLUME"));
        if (metrics.isFundamentalAvailable()) {
            result.getReasons().add("基本面" + result.getFundamentalScore() + "/" + factorMaxScore(metrics, "FUNDAMENTAL")
                    + "，指标覆盖" + metrics.getFundamentalCoveragePct() + "%"
                    + "，有效权重" + metrics.getEffectiveFundamentalWeight() + "/"
                    + metrics.getConfiguredFundamentalWeight() + "，仅使用"
                    + metrics.getFinancialDisclosureDate() + "前已公开财报");
        } else if (factorMaxScore(metrics, "FUNDAMENTAL") == 0) {
            result.getReasons().add((metrics.getFundamentalUnavailableReason() == null
                    ? "基本面不适用或不可用" : metrics.getFundamentalUnavailableReason())
                    + "，基本面有效权重0/" + metrics.getConfiguredFundamentalWeight()
                    + "，已自动回配技术因子，不作零分惩罚");
        }
        if (flow != null) {
            result.setStrongFlowSector(flow.sectorName);
            result.setSectorMainNetInflow(flow.mainNetInflow);
            result.setCapitalFlowStatus("强势流入板块共振");
            result.getReasons().add("所属“" + flow.sectorName + "”位于主力净流入前列");
        } else {
            result.setCapitalFlowStatus("未匹配强流入板块");
        }
        if (metrics.getRsi14() != null && metrics.getRsi14().compareTo(new BigDecimal("70")) > 0) {
            result.getRisks().add("RSI14超过70，短线存在过热风险");
        }
        BigDecimal atrPct = metrics.getAtr14() == null ? BigDecimal.ZERO
                : metrics.getAtr14().divide(latest.getClosePrice(), 8, RoundingMode.HALF_UP);
        if (atrPct.compareTo(new BigDecimal("0.04")) > 0) {
            result.getRisks().add("ATR波动率超过4%，价格波动较大");
        }
        if (flow == null) result.getRisks().add("未匹配当前主力净流入前列板块");
        result.setBuyAllowed(true);
        if (result.getRisks().isEmpty()) result.getRisks().add("仍需核对公告、市场环境和次日成交条件");
        return result;
    }

    private void attachUpcomingCorporateActions(List<CandidateEvaluation> evaluated, LocalDate scoreDate) {
        if (evaluated == null || evaluated.isEmpty() || scoreDate == null) return;
        if (corporateActionDao == null) {
            evaluated.forEach(item -> item.corporateActionEvidenceAvailable = false);
            return;
        }
        Map<Long, List<QuantCorporateActionEntity>> bySecurity = new HashMap<>();
        List<Long> ids = evaluated.stream().map(item -> item.info.getSecurityId())
                .filter(item -> item != null).distinct().collect(Collectors.toList());
        try {
            for (int from = 0; from < ids.size(); from += DATABASE_BATCH_SIZE) {
                List<Long> batch = ids.subList(from, Math.min(from + DATABASE_BATCH_SIZE, ids.size()));
                List<QuantCorporateActionEntity> rows = corporateActionDao.selectBySecurityIdsAndExDateRange(
                        batch, scoreDate, scoreDate.plusDays(CORPORATE_ACTION_LOOKAHEAD_DAYS));
                if (rows == null) continue;
                for (QuantCorporateActionEntity row : rows) {
                    if (row == null || row.getSecurityId() == null || row.getExDate() == null) continue;
                    // 历史重算时只允许使用评分日已披露的信息，避免未来事件泄漏。
                    if (row.getDisclosureDate() == null || row.getDisclosureDate().isAfter(scoreDate)) continue;
                    bySecurity.computeIfAbsent(row.getSecurityId(), key -> new ArrayList<>()).add(row);
                }
            }
        } catch (RuntimeException exception) {
            log.warn("候选池未来公司行为证据读取失败，保留候选但明确标记证据不可用: {}", exception.getMessage());
            evaluated.forEach(item -> item.corporateActionEvidenceAvailable = false);
            return;
        }
        for (CandidateEvaluation item : evaluated) {
            item.upcomingCorporateActions = bySecurity.getOrDefault(item.info.getSecurityId(), Collections.emptyList());
        }
    }

    private void applyCandidateTradability(QuantCandidateVO candidate, CandidateEvaluation item,
                                            RealtimeQuoteVO realtime) {
        if (candidate == null || item == null || item.quotes.isEmpty()) return;
        QuantSecurityEntity security = marketRuleSecurity(item.info);
        QuantDailyQuoteEntity latest = item.quotes.get(item.quotes.size() - 1);
        if (realtime == null) {
            if (quantMarketRuleService.isSuspendedLike(latest)) {
                blockTradability(candidate, "NO_TRADE", "评分日无有效成交，按停牌或不可交易处理");
            } else if (quantMarketRuleService.lockedLimitUp(security, latest)) {
                blockTradability(candidate, "LIMIT_UP_CLOSED", "评分日一字涨停或封死涨停，无法假设次日可按收盘价买入");
            } else if (quantMarketRuleService.lockedLimitDown(security, latest)) {
                blockTradability(candidate, "LIMIT_DOWN_CLOSED", "评分日一字跌停或封死跌停，流动性风险过高");
            }
        } else {
            candidate.setRecommendationValidityStatus("INTRADAY_ONLY");
            candidate.setRecommendationValidityRule("盘中结果仅对当前实时快照有效；收盘后必须用完整日K重新计算");
            if (quantMarketRuleService.isSuspendedLike(realtime)) {
                blockTradability(candidate, "NO_TRADE", "实时行情无有效成交量和成交额");
            } else if (quantMarketRuleService.atUpperLimit(security, realtime)) {
                blockTradability(candidate, "LIMIT_UP_CLOSED", "实时价格位于涨停价，新增买入成交不可保证");
            } else if (quantMarketRuleService.atLowerLimit(security, realtime)) {
                blockTradability(candidate, "LIMIT_DOWN_CLOSED", "实时价格位于跌停价，流动性和价格风险过高");
            }
            BigDecimal deviation = percentRatio(realtime.getLastPrice().subtract(latest.getClosePrice()), latest.getClosePrice());
            if (deviation != null && deviation.abs().compareTo(INTRADAY_INVALIDATION_PCT) >= 0) {
                candidate.setRecommendationValidityStatus("INVALIDATED");
                blockTradability(candidate, "PRICE_DEVIATED", "实时价格较评分基准收盘偏离"
                        + deviation.setScale(2, RoundingMode.HALF_UP) + "%（阈值5%），原入场区间已失效");
            }
        }
        applyCorporateActionRisk(candidate, item);
        if (item.currentHolding && item.admissionBypassReasons != null && !item.admissionBypassReasons.isEmpty()) {
            blockCandidate(candidate, "已有持仓仅为退出管理保留，绕过的新买入门禁："
                    + String.join(",", item.admissionBypassReasons));
            if (candidate.getBuyBlockCode() == null) candidate.setBuyBlockCode("POSITION_ONLY");
        }
    }

    private void applyCorporateActionRisk(QuantCandidateVO candidate, CandidateEvaluation item) {
        if (!item.corporateActionEvidenceAvailable) {
            candidate.setCorporateActionRiskStatus("UNAVAILABLE");
            candidate.getTradabilityReasons().add("未来5日公司行为证据暂不可用，需人工核对公告");
            return;
        }
        if (item.upcomingCorporateActions == null || item.upcomingCorporateActions.isEmpty()) {
            candidate.setCorporateActionRiskStatus("CLEAR");
            candidate.getTradabilityReasons().add("未来5日未发现评分日已披露的公司行为事件");
            return;
        }
        QuantCorporateActionEntity action = item.upcomingCorporateActions.get(0);
        candidate.setUpcomingCorporateActionDate(action.getExDate());
        candidate.setUpcomingCorporateActionType(action.getActionType());
        boolean major = Arrays.asList("RIGHTS", "SPLIT", "MERGED", "MIXED")
                .contains(StringUtils.upperCase(StringUtils.defaultString(action.getActionType())));
        String reason = "未来5日存在已披露公司行为：" + action.getActionType() + "，除权日" + action.getExDate();
        if (major) {
            candidate.setCorporateActionRiskStatus("BLOCKED");
            blockTradability(candidate, "CORPORATE_ACTION_RISK", reason + "，价格与股数口径可能发生重大变化");
        } else {
            candidate.setCorporateActionRiskStatus("WARNING");
            candidate.getTradabilityReasons().add(reason + "，已提示但不单独阻断");
            candidate.getRisks().add(reason);
        }
    }

    private void blockTradability(QuantCandidateVO candidate, String status, String reason) {
        candidate.setTradabilityStatus(status);
        candidate.getTradabilityReasons().add(reason);
        blockCandidate(candidate, reason);
        if (candidate.getBuyBlockCode() == null) candidate.setBuyBlockCode(status);
    }

    private void blockCandidate(QuantCandidateVO candidate, String reason) {
        candidate.setBuyAllowed(false);
        candidate.setBuyBlockReason(StringUtils.isBlank(candidate.getBuyBlockReason())
                ? reason : candidate.getBuyBlockReason() + "；" + reason);
        if (!candidate.getRisks().contains(reason)) candidate.getRisks().add(0, reason);
    }

    private QuantSecurityEntity marketRuleSecurity(CandidateQuoteRowDTO info) {
        QuantSecurityEntity security = new QuantSecurityEntity();
        security.setSecurityId(info.getSecurityId());
        security.setSymbol(info.getSymbol());
        String symbol = StringUtils.defaultString(info.getSymbol());
        security.setCode(symbol.contains(".") ? symbol.substring(0, symbol.indexOf('.')) : symbol);
        security.setSecurityName(info.getSecurityName());
        security.setSecurityType(info.getSecurityType());
        security.setMarket(info.getMarket());
        return security;
    }

    private void applyPoolBuyGate(CandidatePoolVO pool, List<QuantCandidateVO> candidates,
                                  QuantRiskGateResult gateResult, boolean researchConfig) {
        boolean allowed = !researchConfig && gateResult != null && gateResult.isBuyAllowed();
        pool.setBuyAllowed(allowed);
        if (allowed) return;
        String reason = researchConfig ? "独立配置扫描仅供研究观察，未执行正式买入门禁"
                : gateResult == null ? "统一买入门禁结果不可用，禁止新增买入"
                : "统一买入门禁已关闭：" + gateResult.reasonText();
        pool.setBuyBlockReason(reason);
        pool.getDiagnostics().add(0, reason + "；候选结果仅作观察，不作为新增买入建议");
        pool.setDataNote(StringUtils.defaultString(pool.getDataNote()) + " " + reason + "，候选仅作研究观察。");
        for (QuantCandidateVO candidate : candidates) {
            candidate.setBuyAllowed(false);
            if (researchConfig) candidate.setBuyBlockCode("RESEARCH_CONFIG");
            else if (gateResult == null) candidate.setBuyBlockCode("GATE_UNAVAILABLE");
            else if (candidate.getBuyBlockCode() == null) candidate.setBuyBlockCode("RISK_GATE_CLOSED");
            candidate.setBuyBlockReason(StringUtils.isBlank(candidate.getBuyBlockReason())
                    ? reason : candidate.getBuyBlockReason() + "；" + reason);
            candidate.setCandidateLevel("仅观察");
            if (!candidate.getRisks().contains(reason)) candidate.getRisks().add(0, reason);
        }
    }

    private void applyEvidenceQualificationGate(CandidatePoolVO pool, List<QuantCandidateVO> candidates,
                                                QuantFactorConfigEntity fixedConfig,
                                                QuantCandidateEvidenceService.LoadResult evidenceLoad) {
        if (fixedConfig != null || evidenceLoad == null || "AVAILABLE".equals(evidenceLoad.getStatus())) return;
        String reason = "当前验证证据未达到正式排序门槛：" + evidenceLoad.getNote();
        pool.setBuyAllowed(false);
        pool.setBuyBlockReason(StringUtils.isBlank(pool.getBuyBlockReason())
                ? reason : pool.getBuyBlockReason() + "；" + reason);
        pool.getDiagnostics().add(0, reason + "；本次列表仅作研究观察，不写入正式候选快照");
        pool.setDataNote(StringUtils.defaultString(pool.getDataNote()) + " " + reason + "，候选仅作研究观察。");
        for (QuantCandidateVO candidate : candidates) {
            candidate.setBuyAllowed(false);
            if (!"GATE_UNAVAILABLE".equals(candidate.getBuyBlockCode())
                    && !"RISK_GATE_CLOSED".equals(candidate.getBuyBlockCode())) {
                candidate.setBuyBlockCode("EVIDENCE_UNQUALIFIED");
            }
            candidate.setBuyBlockReason(StringUtils.isBlank(candidate.getBuyBlockReason())
                    ? reason : candidate.getBuyBlockReason() + "；" + reason);
            candidate.setCandidateLevel("仅观察");
            candidate.getRisks().add(0, reason);
        }
    }

    private void preserveCrossSectionRanking(List<QuantCandidateVO> candidates) {
        for (QuantCandidateVO candidate : candidates) {
            candidate.setRawRecommendationScore(candidate.getRecommendationScore());
            candidate.setStabilityAdjustedScore(candidate.getRecommendationScore());
            candidate.setMultiHorizonScore(null);
            candidate.setHorizonScores(Collections.emptyList());
            candidate.setTurnoverPenalty(BigDecimal.ZERO.setScale(2));
            candidate.setRecommendationConfidence(BigDecimal.ZERO.setScale(2));
            candidate.setConfidenceLevel("LOW");
            candidate.setStabilityStatus("EVIDENCE_MISSING");
        }
    }

    private void applyRecommendationActionStatus(List<QuantCandidateVO> candidates) {
        if (candidates == null) return;
        for (QuantCandidateVO candidate : candidates) {
            String positiveSignal = strongestPositiveSignal(candidate);
            String watchPoint = primaryWatchPoint(candidate);
            candidate.setPrimaryPositiveSignal(positiveSignal);
            candidate.setPrimaryWatchPoint(watchPoint);
            if (Boolean.FALSE.equals(candidate.getBuyAllowed())) {
                candidate.setBuyBlockSeverity("BLOCK");
                String code = candidate.getBuyBlockCode();
                boolean evidenceBlocked = "EVIDENCE_UNQUALIFIED".equals(code) || "RESEARCH_CONFIG".equals(code);
                boolean riskBlocked = Arrays.asList("RISK_GATE_CLOSED", "NO_TRADE", "LIMIT_UP_CLOSED",
                        "LIMIT_DOWN_CLOSED", "PRICE_DEVIATED", "CORPORATE_ACTION_RISK", "POSITION_ONLY").contains(code);
                boolean systemBlocked = !evidenceBlocked && !riskBlocked;
                candidate.setRecommendationActionStatus(evidenceBlocked ? "EVIDENCE_BLOCKED" : systemBlocked ? "DATA_BLOCKED" : "RISK_BLOCKED");
                candidate.setRecommendationActionLabel(evidenceBlocked ? "证据不足" : systemBlocked ? "系统待检查" : "风险阻断");
                candidate.setRecommendationSummary(candidate.getRecommendationActionLabel() + "："
                        + StringUtils.defaultIfBlank(candidate.getBuyBlockReason(), watchPoint));
            } else if (!"AVAILABLE".equals(candidate.getCrossSectionStatus())) {
                candidate.setBuyBlockCode("CROSS_SECTION_UNAVAILABLE");
                candidate.setBuyBlockSeverity("OBSERVE");
                candidate.setRecommendationActionStatus("DATA_BLOCKED");
                candidate.setRecommendationActionLabel("数据待确认");
                candidate.setRecommendationSummary("数据待确认：" + StringUtils.defaultIfBlank(candidate.getRankingNote(), watchPoint));
            } else if (!eligibleForResearchReady(candidate)
                    || containsAny(candidate.getStabilityStatus(), "OBSERVING", "RANK_JUMP", "HORIZON_DIVERGED", "EVIDENCE_MISSING")) {
                candidate.setRecommendationActionStatus("WATCH_WAIT");
                candidate.setRecommendationActionLabel("观察等待");
                candidate.setRecommendationSummary("观察等待：" + watchPoint);
            } else {
                candidate.setRecommendationActionStatus("RESEARCH_READY");
                candidate.setRecommendationActionLabel("可重点研究");
                candidate.setRecommendationSummary("可重点研究：" + positiveSignal + "；" + watchPoint);
            }
            candidate.setRecommendationNextSteps(buildRecommendationNextSteps(candidate));
            applyManualReviewReadiness(candidate);
        }
    }

    private void applyLayeredEvidence(CandidatePoolVO pool, List<QuantCandidateVO> candidates) {
        if (candidates == null) return;
        String marketConclusion;
        if (Boolean.FALSE.equals(pool.getBuyAllowed())) {
            marketConclusion = "市场层：统一买入门禁关闭，当前全批候选仅作观察。";
        } else if (!"AVAILABLE".equals(pool.getMultiHorizonEvidenceStatus())) {
            marketConclusion = "市场层：多周期证据尚未达到正式门槛，等待验证样本成熟。";
        } else if (Boolean.FALSE.equals(pool.getFullMarketComparable())) {
            marketConclusion = "市场层：本地覆盖不足以完整代表全市场，结论需降低置信度。";
        } else {
            marketConclusion = "市场层：数据覆盖、前向证据和统一买入门禁均通过。";
        }
        for (QuantCandidateVO candidate : candidates) {
            candidate.setMarketLayerConclusion(marketConclusion);
            candidate.setIndustryLayerConclusion(industryLayerConclusion(candidate));
            candidate.setSecurityLayerConclusion("个股层：" + StringUtils.defaultIfBlank(
                    candidate.getRecommendationSummary(), candidate.getPrimaryWatchPoint()));
            String relation = championChallengerRelation(candidate);
            candidate.setChampionChallengerRelation(relation);
            candidate.setChampionChallengerRelationLabel(championChallengerRelationLabel(relation));
            candidate.setChampionChallengerComparison(championChallengerComparison(candidate, relation));
        }
    }

    private String industryLayerConclusion(QuantCandidateVO candidate) {
        String rank = candidate.getIndustryRank() == null ? "行业排名待补充"
                : "同行业第" + candidate.getIndustryRank() + "/" + Math.max(candidate.getIndustryCandidateCount() == null
                ? candidate.getIndustryRank() : candidate.getIndustryCandidateCount(), candidate.getIndustryRank());
        String percentile = candidate.getIndustryPercentile() == null ? "行业分位待补充"
                : "行业分位" + candidate.getIndustryPercentile().setScale(1, RoundingMode.HALF_UP) + "%";
        String flow = StringUtils.isBlank(candidate.getStrongFlowSector()) ? "未出现资金板块共振"
                : "与" + candidate.getStrongFlowSector() + "资金板块共振";
        return "行业层：" + rank + "，" + percentile + "，" + flow + "。";
    }

    static String championChallengerRelation(QuantCandidateVO candidate) {
        if (candidate == null || candidate.getChallengerPredictionPct() == null
                || StringUtils.isBlank(candidate.getChallengerDirection())) return "UNAVAILABLE";
        boolean championPositive = "RESEARCH_READY".equals(candidate.getRecommendationActionStatus());
        boolean championCaution = Arrays.asList("EVIDENCE_BLOCKED", "RISK_BLOCKED", "DATA_BLOCKED")
                .contains(candidate.getRecommendationActionStatus());
        boolean challengerPositive = "POSITIVE".equals(candidate.getChallengerDirection());
        boolean challengerNegative = "NEGATIVE".equals(candidate.getChallengerDirection());
        if (championPositive && challengerPositive) return "CONSENSUS_POSITIVE";
        if (championCaution && challengerNegative) return "CONSENSUS_CAUTION";
        if ((championPositive && challengerNegative) || (championCaution && challengerPositive)) return "DIVERGED";
        return "NEUTRAL";
    }

    private String championChallengerRelationLabel(String relation) {
        if ("CONSENSUS_POSITIVE".equals(relation)) return "共同偏强";
        if ("CONSENSUS_CAUTION".equals(relation)) return "共同谨慎";
        if ("DIVERGED".equals(relation)) return "结论分歧";
        if ("NEUTRAL".equals(relation)) return "方向中性";
        return "挑战者不可用";
    }

    private String championChallengerComparison(QuantCandidateVO candidate, String relation) {
        if ("UNAVAILABLE".equals(relation)) return "挑战者没有可用预测，正式规则结论独立有效。";
        String champion = StringUtils.defaultIfBlank(candidate.getRecommendationActionLabel(), "正式规则待判断");
        String challenger = "POSITIVE".equals(candidate.getChallengerDirection()) ? "相对偏强"
                : "NEGATIVE".equals(candidate.getChallengerDirection()) ? "相对偏弱" : "中性";
        String suffix = "DIVERGED".equals(relation) ? "；存在分歧时应增加人工复核，不允许挑战者覆盖冠军。"
                : "；挑战者仅旁路观察，不参与正式排序。";
        return "正式冠军为“" + champion + "”，挑战者预测“" + challenger + "”" + suffix;
    }

    /**
     * 只有多周期证据稳定且置信度达到高档，才允许进入重点研究队列。
     * 中等置信度仍可展示，但不能被误读为已经具备充分证据的推荐。
     */
    static boolean eligibleForResearchReady(QuantCandidateVO candidate) {
        return candidate != null
                && "HIGH".equals(candidate.getConfidenceLevel())
                && "STABLE".equals(candidate.getStabilityStatus());
    }

    private void applyRecommendationActionSummary(CandidatePoolVO pool, List<QuantCandidateVO> candidates) {
        List<QuantCandidateVO> safeCandidates = candidates == null ? Collections.emptyList() : candidates;
        int researchReady = countActionStatus(candidates, "RESEARCH_READY");
        int watchWait = countActionStatus(candidates, "WATCH_WAIT");
        int evidenceBlocked = countActionStatus(candidates, "EVIDENCE_BLOCKED");
        int riskBlocked = countActionStatus(candidates, "RISK_BLOCKED");
        int dataBlocked = countActionStatus(candidates, "DATA_BLOCKED");
        pool.setResearchReadyCount(researchReady);
        pool.setWatchWaitCount(watchWait);
        pool.setEvidenceBlockedCount(evidenceBlocked);
        pool.setRiskBlockedCount(riskBlocked);
        pool.setDataBlockedCount(dataBlocked);
        pool.setActionableCount(researchReady + watchWait);
        pool.setRecommendationActionNote(buildRecommendationActionNote(safeCandidates.size(), researchReady, watchWait,
                evidenceBlocked, riskBlocked, dataBlocked));
        pool.setTopWatchPoints(buildTopWatchPoints(safeCandidates));
        if (!safeCandidates.isEmpty()) {
            pool.getDiagnostics().add(0, "推荐行动分层：可重点研究" + researchReady + "只，观察等待" + watchWait
                    + "只，证据/风险/数据阻断" + (evidenceBlocked + riskBlocked + dataBlocked) + "只");
        }
    }

    private String buildRecommendationActionNote(int total, int researchReady, int watchWait, int evidenceBlocked,
                                                 int riskBlocked, int dataBlocked) {
        if (total <= 0) return "当前没有候选标的。";
        int blocked = evidenceBlocked + riskBlocked + dataBlocked;
        if (researchReady > 0) {
            return "本批有" + researchReady + "只可重点研究，优先核对K线形态、公告和次日成交条件。";
        }
        if (watchWait > 0) {
            return "本批暂无重点研究标的，有" + watchWait + "只可继续观察，等待前向证据或排名稳定。";
        }
        return "本批" + blocked + "只候选均被证据、风险或数据门槛阻断，暂不应解释为新增买入候选。";
    }

    private List<String> buildTopWatchPoints(List<QuantCandidateVO> candidates) {
        if (candidates == null || candidates.isEmpty()) return Collections.emptyList();
        Map<String, Integer> counts = new HashMap<>();
        for (QuantCandidateVO candidate : candidates) {
            String watchPoint = StringUtils.defaultIfBlank(candidate.getPrimaryWatchPoint(), "等待更多前向表现确认");
            counts.put(watchPoint, counts.getOrDefault(watchPoint, 0) + 1);
        }
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry::getKey))
                .limit(3)
                .map(item -> item.getKey() + " · " + item.getValue() + "只")
                .collect(Collectors.toList());
    }

    private int countActionStatus(List<QuantCandidateVO> candidates, String status) {
        if (candidates == null || candidates.isEmpty()) return 0;
        int count = 0;
        for (QuantCandidateVO candidate : candidates) {
            if (StringUtils.equals(status, candidate.getRecommendationActionStatus())) count++;
        }
        return count;
    }

    private String strongestPositiveSignal(QuantCandidateVO candidate) {
        List<String> signals = new ArrayList<>();
        addFactorSignal(signals, "趋势", candidate.getTrendScore(), candidate.getTrendMaxScore());
        addFactorSignal(signals, "动量", candidate.getMomentumScore(), candidate.getMomentumMaxScore());
        addFactorSignal(signals, "量价", candidate.getVolumeScore(), candidate.getVolumeMaxScore());
        addFactorSignal(signals, "风控", candidate.getRiskScore(), candidate.getRiskMaxScore());
        addFactorSignal(signals, "基本面", candidate.getFundamentalScore(), candidate.getFundamentalMaxScore());
        if (StringUtils.isNotBlank(candidate.getStrongFlowSector())) {
            signals.add("资金共振“" + candidate.getStrongFlowSector() + "”");
        }
        if (candidate.getIndustryRank() != null) {
            signals.add("行业内第" + candidate.getIndustryRank() + "/" + candidate.getIndustryCandidateCount());
        }
        if (signals.isEmpty()) {
            return candidate.getReasons().isEmpty() ? "综合评分进入候选池" : candidate.getReasons().get(0);
        }
        return signals.stream().limit(2).collect(Collectors.joining("，"));
    }

    private void addFactorSignal(List<String> signals, String name, Integer score, Integer maxScore) {
        if (score == null || maxScore == null || maxScore <= 0) return;
        BigDecimal ratio = BigDecimal.valueOf(score).multiply(ONE_HUNDRED)
                .divide(BigDecimal.valueOf(maxScore), 2, RoundingMode.HALF_UP);
        if (ratio.compareTo(new BigDecimal("70")) >= 0) {
            signals.add(name + score + "/" + maxScore);
        }
    }

    private String primaryWatchPoint(QuantCandidateVO candidate) {
        if (StringUtils.isNotBlank(candidate.getBuyBlockReason())) return candidate.getBuyBlockReason();
        if (candidate.getInvalidationReasons() != null && !candidate.getInvalidationReasons().isEmpty()) {
            return candidate.getInvalidationReasons().get(0);
        }
        if (candidate.getRisks() != null && !candidate.getRisks().isEmpty()) {
            return candidate.getRisks().get(0);
        }
        if ("LOW".equals(candidate.getConfidenceLevel())) return "推荐置信度偏低，等待更多前向样本";
        if ("MEDIUM".equals(candidate.getConfidenceLevel())) return "推荐置信度尚未达到高档，等待更多前向样本";
        if ("HORIZON_DIVERGED".equals(candidate.getStabilityStatus())) return "5/10/20日周期证据存在分歧";
        if ("RANK_JUMP".equals(candidate.getStabilityStatus())) return "排名跳变较大，等待连续性确认";
        if ("NEGATIVE_EVIDENCE".equals(candidate.getStabilityStatus())) return "历史前向证据偏弱";
        if ("EVIDENCE_MISSING".equals(candidate.getStabilityStatus())) return "缺少可用多周期证据";
        return "仍需结合公告、市场环境和次日成交条件确认";
    }

    private List<String> buildRecommendationNextSteps(QuantCandidateVO candidate) {
        List<String> steps = new ArrayList<>();
        String status = candidate.getRecommendationActionStatus();
        String watchPoint = StringUtils.defaultIfBlank(candidate.getPrimaryWatchPoint(), "等待更多前向表现确认");
        if ("RESEARCH_READY".equals(status)) {
            steps.add("打开K线确认趋势、量能和形态是否与入池原因一致");
            steps.add("核对公告、财报披露日和板块资金，排除突发利空");
            steps.add("仅在统一买入门禁仍允许时，再按参考区间、止损和目标价做人工计划");
        } else if ("WATCH_WAIT".equals(status)) {
            steps.add("加入自选继续观察，等待排名、周期证据或置信度连续改善");
            steps.add("优先核对：" + watchPoint);
            steps.add("未转为可重点研究前，不作为新增买入候选");
        } else if ("EVIDENCE_BLOCKED".equals(status)) {
            steps.add("打开前向验证，等待T+5/T+10/T+20样本成熟并重新评估");
            steps.add("优先核对：" + watchPoint);
            steps.add("证据门槛通过前，只能作为研究观察");
        } else if ("DATA_BLOCKED".equals(status)) {
            steps.add("先检查日K、财务、状态或横截面覆盖是否完整");
            steps.add("补齐数据后重新扫描候选池");
            steps.add("数据口径恢复前，不参与新增买入判断");
        } else if ("RISK_BLOCKED".equals(status)) {
            steps.add("先处理统一买入门禁、账户风险或候选失效原因");
            steps.add("优先核对：" + watchPoint);
            steps.add("风险阻断解除前，仅保留观察和复盘");
        } else {
            steps.add("先查看推荐摘要和观察重点，再进入个股研判");
            steps.add("若缺少前向证据或数据覆盖，等待补齐后重新扫描");
        }
        return steps;
    }

    private void applyManualReviewReadiness(QuantCandidateVO candidate) {
        String status = candidate.getRecommendationActionStatus();
        int confidenceBonus = candidate.getRecommendationConfidence() == null ? 0
                : candidate.getRecommendationConfidence().divide(BigDecimal.TEN, 0, RoundingMode.DOWN).intValue();
        int score;
        String label;
        if ("RESEARCH_READY".equals(status)) {
            score = 82 + Math.min(18, confidenceBonus);
            label = "优先复核";
        } else if ("WATCH_WAIT".equals(status)) {
            score = 50 + Math.min(24, confidenceBonus);
            label = "等待复核";
        } else if ("EVIDENCE_BLOCKED".equals(status)) {
            score = 30;
            label = "证据不足";
        } else if ("RISK_BLOCKED".equals(status)) {
            score = 20;
            label = "风险未解除";
        } else if ("DATA_BLOCKED".equals(status)) {
            score = 10;
            label = "数据未就绪";
        } else {
            score = 40;
            label = "待判断";
        }
        if (Boolean.FALSE.equals(candidate.getBuyAllowed())) {
            score = Math.min(score, 35);
        }
        candidate.setManualReviewReadinessScore(Math.max(0, Math.min(100, score)));
        candidate.setManualReviewReadinessLabel(label);
    }

    private boolean containsAny(String text, String... keywords) {
        if (StringUtils.isBlank(text)) return false;
        for (String keyword : keywords) {
            if (StringUtils.containsIgnoreCase(text, keyword)) return true;
        }
        return false;
    }

    private Map<String, FlowContext> loadStrongFlowSecurities() {
        FlowCache current = strongFlowCache;
        long now = System.currentTimeMillis();
        if (current != null && now - current.createdAtMillis < FLOW_CACHE_MILLIS) {
            return current.values;
        }
        synchronized (this) {
            current = strongFlowCache;
            now = System.currentTimeMillis();
            if (current != null && now - current.createdAtMillis < FLOW_CACHE_MILLIS) {
                return current.values;
            }
            Map<String, FlowContext> loaded = new HashMap<>();
            try {
                for (SectorFundFlowVO sector : quantFundFlowService.topInflowSectors(8)) {
                    for (ThemeSecurityVO security : eastmoneyAnalysisClient.getSectorSecurities(
                            sector.getSectorCode(), sector.getSectorName(), 100)) {
                        loaded.putIfAbsent(security.getSymbol(),
                                new FlowContext(sector.getSectorName(), sector.getMainNetInflow()));
                    }
                }
            } catch (Exception exception) {
                log.debug("候选池资金流增强信息读取失败，使用空结果：{}", exception.getMessage());
            }
            Map<String, FlowContext> cached = Collections.unmodifiableMap(loaded);
            strongFlowCache = new FlowCache(System.currentTimeMillis(), cached);
            return cached;
        }
    }

    private static class FlowCache {
        private final long createdAtMillis;
        private final Map<String, FlowContext> values;

        private FlowCache(long createdAtMillis, Map<String, FlowContext> values) {
            this.createdAtMillis = createdAtMillis;
            this.values = values;
        }
    }

    private List<QuantDailyQuoteEntity> toQuotes(List<CandidateQuoteRowDTO> rows) {
        List<QuantDailyQuoteEntity> result = new ArrayList<>();
        for (CandidateQuoteRowDTO row : rows) {
            QuantDailyQuoteEntity quote = new QuantDailyQuoteEntity();
            quote.setSecurityId(row.getSecurityId());
            quote.setTradeDate(row.getTradeDate());
            quote.setOpenPrice(row.getOpenPrice());
            quote.setHighPrice(row.getHighPrice());
            quote.setLowPrice(row.getLowPrice());
            quote.setClosePrice(row.getClosePrice());
            quote.setPrevClose(row.getPrevClose());
            quote.setVolume(row.getVolume());
            quote.setAmount(row.getAmount());
            result.add(quote);
        }
        return result;
    }

    private BigDecimal averageAmount(List<CandidateQuoteRowDTO> rows, int period) {
        BigDecimal total = BigDecimal.ZERO;
        int count = 0;
        for (int i = Math.max(0, rows.size() - period); i < rows.size(); i++) {
            if (rows.get(i).getAmount() != null) {
                total = total.add(rows.get(i).getAmount());
                count++;
            }
        }
        return count == 0 ? BigDecimal.ZERO : total.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP);
    }

    private int factorScore(QuantDecisionEngine.Metrics metrics, String factorCode) {
        return metrics.getFactors().stream().filter(item -> factorCode.equals(item.getFactorCode()))
                .map(FactorScoreVO::getScore).findFirst().orElse(0);
    }

    private int factorMaxScore(QuantDecisionEngine.Metrics metrics, String factorCode) {
        return metrics.getFactors().stream().filter(item -> factorCode.equals(item.getFactorCode()))
                .map(FactorScoreVO::getMaxScore).findFirst().orElse(0);
    }

    private boolean matchesType(String actual, String expected) {
        return "ALL".equals(expected) || StringUtils.equalsIgnoreCase(actual, expected);
    }

    private boolean isNewStock(CandidateQuoteRowDTO info, LocalDate cutoffDate) {
        return info != null && "STOCK".equalsIgnoreCase(info.getSecurityType())
                && info.getListingDate() != null && cutoffDate != null
                && ChronoUnit.DAYS.between(info.getListingDate(), cutoffDate) < MIN_STOCK_LISTING_CALENDAR_DAYS;
    }

    private String typeLabel(String type) {
        if ("STOCK".equals(type)) return "A股";
        if ("ETF".equals(type)) return "ETF";
        return "A股及ETF";
    }

    private BigDecimal percentRatio(BigDecimal value, BigDecimal base) {
        if (value == null || base == null || base.signum() == 0) return null;
        return value.multiply(ONE_HUNDRED).divide(base, 2, RoundingMode.HALF_UP);
    }

    private BigDecimal price(BigDecimal value) {
        return value == null ? null : value.max(BigDecimal.ZERO).setScale(4, RoundingMode.HALF_UP);
    }

    private BigDecimal decimal(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static class CandidateEvaluation {
        private final CandidateQuoteRowDTO info;
        private final List<QuantDailyQuoteEntity> quotes;
        private final QuantDecisionEngine.Metrics closeMetrics;
        private final BigDecimal averageAmount20;
        private final FlowContext flow;
        private final boolean currentHolding;
        private final List<String> admissionBypassReasons;
        private final String factorConfigFingerprint;
        private List<QuantCorporateActionEntity> upcomingCorporateActions = Collections.emptyList();
        private boolean corporateActionEvidenceAvailable = true;

        private CandidateEvaluation(CandidateQuoteRowDTO info, List<QuantDailyQuoteEntity> quotes,
                                    QuantDecisionEngine.Metrics closeMetrics, BigDecimal averageAmount20,
                                    FlowContext flow, boolean currentHolding,
                                     List<String> admissionBypassReasons,
                                     String factorConfigFingerprint) {
            this.info = info;
            this.quotes = quotes;
            this.closeMetrics = closeMetrics;
            this.averageAmount20 = averageAmount20;
            this.flow = flow;
            this.currentHolding = currentHolding;
            this.admissionBypassReasons = admissionBypassReasons;
            this.factorConfigFingerprint = factorConfigFingerprint;
        }
    }

    private static class IntradayScanResult {
        private boolean sessionOpen;
        private int requestedCount;
        private int positionCount;
        private int closeCandidateCount;
        private int availableCount;
        private int delayedCount;
        private int belowScoreCount;
        private Integer highestScore;
        private LocalDateTime latestQuoteTime;
        private final List<QuantCandidateVO> candidates = new ArrayList<>();
    }
    private static class FlowContext {
        private final String sectorName;
        private final BigDecimal mainNetInflow;

        private FlowContext(String sectorName, BigDecimal mainNetInflow) {
            this.sectorName = sectorName;
            this.mainNetInflow = mainNetInflow;
        }
    }
}



