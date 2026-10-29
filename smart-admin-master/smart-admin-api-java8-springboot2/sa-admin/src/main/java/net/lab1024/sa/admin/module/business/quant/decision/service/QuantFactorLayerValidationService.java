package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.serializer.SerializerFeature;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;

import net.lab1024.sa.admin.module.business.quant.analysis.client.QuantIndexClient;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.IndexTrendPointVO;
import net.lab1024.sa.admin.module.business.quant.analysis.domain.vo.IndexTrendVO;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantFactorLayerValidationRunDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantResearchForwardRunDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantResearchPortfolioSnapshotDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.QuantTradingCostDefaults;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorLayerValidationRunEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantResearchForwardRunEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantResearchPortfolioSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.FactorLayerValidationForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchChampionForwardResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchPortfolioObservationVO;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantFinancialDataAuditVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantSecurityStatusHistoryCoverageVO;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityIndustryHistoryDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityMarketCapSnapshotDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantTradeCalendarDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantFinancialMetricEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityStatusHistoryEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityIndustryHistoryEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityMarketCapSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantSecurityStatusHistoryService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantFinancialDataAuditService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantFinancialMetricService;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * 因子分层收益验证。
 *
 * <p>评分只使用 T 日及以前数据，收益观察 T+n 的真实收盘价，避免未来数据泄漏。</p>
 */
@Service
@Slf4j
public class QuantFactorLayerValidationService {

    public static final String METHOD_VERSION = "CROSS_SECTION_V32";
    private static final int MIN_OBSERVATIONS = 100;
    private static final int MIN_DAILY_CROSS_SECTION = 10;
    private static final int WARMUP_CALENDAR_DAYS = 180;
    /**
     * 四年区间日 K 单只标的约千余行；过大的 IN 批次会让 MySQL 返回包超过开发环境读取窗口。
     * 64 只仍能保持较少往返，同时把最坏单批结果集控制在可稳定传输的范围内。
     */
    private static final int VALIDATION_QUERY_BATCH_SIZE = 64;
    private static final int VALIDATION_METADATA_QUERY_BATCH_SIZE = 500;
    private static final ObjectMapper RESULT_JSON_VALIDATOR = new ObjectMapper();

    @Resource
    private QuantSecurityDao quantSecurityDao;
    @Resource
    private QuantDailyQuoteDao quantDailyQuoteDao;
    @Resource
    private QuantSecurityIndustryHistoryDao industryHistoryDao;
    @Resource
    private QuantSecurityMarketCapSnapshotDao marketCapSnapshotDao;
    @Resource
    private QuantTradeCalendarDao tradeCalendarDao;
    @Resource
    private QuantFinancialDataAuditService financialDataAuditService;
    @Resource
    private QuantFinancialMetricService financialMetricService;
    @Resource
    private QuantFundamentalFactorScorer fundamentalFactorScorer;
    @Resource
    private QuantDecisionEngine decisionEngine;
    @Resource
    private QuantStrategyVersionService strategyVersionService;
    @Resource
    private QuantFactorLayerValidationRunDao validationRunDao;
    @Resource
    private QuantResearchForwardRunDao researchForwardRunDao;
    @Resource
    private QuantResearchPortfolioSnapshotDao researchPortfolioSnapshotDao;
    @Resource
    private QuantIndexClient indexClient;
    @Resource
    private QuantSecurityStatusHistoryService securityStatusHistoryService = new QuantSecurityStatusHistoryService();
    private final QuantCrossSectionValidationEngine crossSectionEngine = new QuantCrossSectionValidationEngine();
    private final QuantWalkForwardValidationEngine walkForwardEngine = new QuantWalkForwardValidationEngine();
    private final QuantFactorDirectionAuditEngine factorDirectionAuditEngine = new QuantFactorDirectionAuditEngine();
    private final QuantFactorScoreDistributionAuditEngine factorScoreDistributionAuditEngine =
            new QuantFactorScoreDistributionAuditEngine();
    private final QuantTechnicalChallengerSignalEngine technicalChallengerSignalEngine =
            new QuantTechnicalChallengerSignalEngine();
    private final QuantTechnicalChallengerValidationEngine technicalChallengerValidationEngine =
            new QuantTechnicalChallengerValidationEngine();

    public ResponseDTO<FactorLayerValidationResultVO> validate(FactorLayerValidationForm form) {
        return validate(form, AdminRequestUtil.getRequestUserId());
    }

    public ResponseDTO<FactorLayerValidationResultVO> validate(FactorLayerValidationForm form, Long employeeId) {
        LocalDateTime executionStartedTime = LocalDateTime.now().withNano(0);
        FactorLayerValidationForm normalized = normalize(form);
        LocalDate requestedStartDate = normalized.getStartDate();
        LocalDate requestedEndDate = normalized.getEndDate();
        int maxHorizon = normalized.getHorizons().stream().mapToInt(Integer::intValue).max()
                .orElse(normalized.getHoldingDays());
        QuantFactorConfigEntity config = strategyVersionService.getConfig(normalized.getStrategyVersionId());
        if (config == null) {
            return ResponseDTO.userErrorParam("策略版本不存在");
        }
        LocalDate queryStart = normalized.getStartDate().minusDays(WARMUP_CALENDAR_DAYS);
        LocalDate queryEnd = LocalDate.now().plusDays(1);
        List<QuantSecurityEntity> universe = quantSecurityDao.selectHistoricalValidationUniverse(
                normalized.getSecurityType(), queryStart, queryEnd, normalized.getAdjustType());
        if (universe == null || universe.isEmpty()) {
            return ResponseDTO.userErrorParam("验证区间没有历史日K候选样本，请先同步日K并检查数据范围");
        }
        List<QuantSecurityEntity> sampled = sample(universe, normalized.getSampleLimit());
        List<Long> securityIds = sampled.stream().map(QuantSecurityEntity::getSecurityId).collect(Collectors.toList());
        List<QuantDailyQuoteEntity> quotes;
        try {
            quotes = loadValidationQuotes(securityIds, queryStart, queryEnd, normalized.getAdjustType());
        } catch (ValidationQuoteLoadException exception) {
            return ResponseDTO.userErrorParam(exception.getMessage());
        }
        if (quotes == null || quotes.isEmpty()) {
            return ResponseDTO.userErrorParam("验证区间内没有可用日K数据");
        }
        TradingCalendarContext tradingCalendar = validationTradingCalendar(quotes);
        List<LocalDate> tradingDates = tradingCalendar.dates;
        if (tradingDates.isEmpty()) {
            return ResponseDTO.userErrorParam("验证区间没有可用市场交易日历");
        }

        // The UI may submit a weekend or a date newer than the locally synchronized market data.
        // Use the last available trading day so the persisted run and coverage audit describe the
        // actual sample instead of an empty tail that can incorrectly trip the history gate.
        LocalDate effectiveEndDate = floorTradingDate(tradingDates, requestedEndDate);
        if (effectiveEndDate == null) {
            return ResponseDTO.userErrorParam("验证结束日期早于当前可用行情，请先同步日K或调整验证区间");
        }
        normalized.setEndDate(effectiveEndDate);
        if (normalized.getStartDate().isAfter(effectiveEndDate)) {
            normalized.setStartDate(effectiveEndDate.minusYears(4));
        }

        Map<Long, QuantSecurityEntity> securityMap = sampled.stream().collect(Collectors.toMap(QuantSecurityEntity::getSecurityId, item -> item));
        Map<Long, String> typeMap = sampled.stream().collect(Collectors.toMap(QuantSecurityEntity::getSecurityId, QuantSecurityEntity::getSecurityType));
        Map<Long, List<QuantDailyQuoteEntity>> quoteMap = quotes.stream().collect(Collectors.groupingBy(QuantDailyQuoteEntity::getSecurityId, LinkedHashMap::new, Collectors.toList()));
        LocalDate labelEndDate = tradingDates.get(tradingDates.size() - 1);
        Map<Long, List<QuantSecurityStatusHistoryEntity>> statusHistories = securityStatusHistoryService.load(
                securityIds, normalized.getStartDate(), labelEndDate);
        Map<Long, List<QuantSecurityIndustryHistoryEntity>> industryHistories = loadIndustryHistories(
                securityIds, normalized.getStartDate(), normalized.getEndDate());
        Map<Long, Map<LocalDate, QuantSecurityMarketCapSnapshotEntity>> marketCapSnapshots =
                loadMarketCapSnapshots(securityIds, normalized.getStartDate(), normalized.getEndDate());
        UniverseAudit universeAudit = new UniverseAudit();
        ForwardLabelAudit forwardLabelAudit = new ForwardLabelAudit();
        Map<LocalDate, BigDecimal> marketTrendMap = buildMarketTrendMap(quoteMap, 20);
        List<ScoreSnapshot> snapshots = buildScoreSnapshots(normalized, tradingDates, quoteMap, securityMap, typeMap,
                statusHistories, industryHistories, marketCapSnapshots, universeAudit, forwardLabelAudit, config, true);
        if (snapshots.isEmpty()) {
            return ResponseDTO.userErrorParam("验证区间没有同时满足评分和未来收益要求的横截面样本");
        }
        decorateTechnicalChallengerScores(snapshots);
        Map<LocalDate, BigDecimal> benchmarkCloses = loadBenchmark(normalized.getBenchmarkCode());
        Map<LocalDate, List<Map<String, Integer>>> correlationRowsByDate = snapshots.stream()
                .filter(item -> item.factorScores.size() > 2)
                .collect(Collectors.groupingBy(item -> item.quote.getTradeDate(), TreeMap::new,
                        Collectors.mapping(item -> item.factorScores, Collectors.toList())));
        List<HorizonContext> horizonContexts = new ArrayList<>();
        for (Integer horizon : normalized.getHorizons()) {
            horizonContexts.add(buildHorizonContext(snapshots, horizon, normalized, benchmarkCloses, marketTrendMap));
        }
        HorizonContext primary = horizonContexts.stream()
                .filter(item -> item.holdingDays == normalized.getHoldingDays())
                .findFirst().orElse(horizonContexts.get(0));

        FactorLayerValidationResultVO result = new FactorLayerValidationResultVO();
        result.setMethodVersion(METHOD_VERSION);
        result.setMethodName("按市场交易日、独立原始因子分、可靠退市核销、历史准入、行业相对收益、缩尾、扣费及因子分布审计口径");
        result.setSecurityType(normalized.getSecurityType());
        result.setStrategyVersionId(normalized.getStrategyVersionId());
        result.setStrategyVersionName(strategyVersionService.getVersionName(normalized.getStrategyVersionId()));
        result.setFactorConfigFingerprint(QuantFactorConfigFingerprint.of(config));
        result.setStrategyConfigurationChecksum(
                QuantResearchEvidenceChecksum.strategyConfigurationChecksum(config));
        result.setStartDate(normalized.getStartDate());
        result.setEndDate(normalized.getEndDate());
        result.setAdjustType(normalized.getAdjustType());
        result.setSampleSecurityCount(sampled.size());
        result.setHistoricalUniverseCandidateCount(universe.size());
        result.setHistoricalEligibleObservationCount(universeAudit.eligibleCount);
        result.setHistoricalStatusCoveragePct(universeAudit.coveragePct());
        result.setHistoricalUniverseStatus(universeAudit.status());
        QuantSecurityStatusHistoryCoverageVO continuousStatusCoverage = loadContinuousStatusCoverage(normalized);
        decorateContinuousStatusCoverage(result, normalized.getSecurityType(), continuousStatusCoverage);
        result.setInferredStatusObservationCount(universeAudit.inferredCount);
        result.setNewStockExcludedCount(universeAudit.newStockExcludedCount);
        result.setStOrDelistingExcludedCount(universeAudit.stExcludedCount);
        result.setNotListedExcludedCount(universeAudit.notListedExcludedCount);
        result.setSuspendedExcludedCount(universeAudit.suspendedExcludedCount);
        result.setSurvivorBiasNote(universeAudit.note());
        IndustryHistoryAudit industryAudit = IndustryHistoryAudit.from(snapshots);
        result.setHistoricalIndustryCoveredObservationCount(industryAudit.coveredCount);
        result.setHistoricalIndustryUnknownObservationCount(industryAudit.unknownCount);
        result.setHistoricalIndustryCoveragePct(industryAudit.coveragePct());
        result.setHistoricalIndustryStatus(industryAudit.status());
        result.setHistoricalIndustryNote(industryAudit.note());
        result.setForwardLabelCount(forwardLabelAudit.labelCount);
        result.setForwardPriceCarriedCount(forwardLabelAudit.carriedForwardCount);
        result.setDelistingWrittenOffCount(forwardLabelAudit.writtenOffCount);
        result.setForwardLabelAuditNote(forwardLabelAudit.note());
        result.setTradingCalendarStatus(tradingCalendar.status);
        result.setTradingCalendarNote(tradingCalendar.note);
        result.setHoldingDays(normalized.getHoldingDays());
        result.setLayerCount(normalized.getLayerCount());
        result.setBenchmarkCode(normalized.getBenchmarkCode());
        result.setBenchmarkStatus(primary.benchmarkStatus);
        result.setBenchmarkNote(primary.benchmarkNote);
        result.setLabelEmbargoTradingDays(maxHorizon);
        result.setLeakageControlNote("股票行业中性、行业分组和Top-10分散均按评分日有效且可靠的行业历史计算，缺失时标记为行业待补齐，不使用当前行业倒灌历史。所有周期统一要求评分日之后至少存在" + maxHorizon
                + "个完整交易日标签；尾部标签不完整的评分日不进入任何周期统计。Walk-forward在训练窗和样本外窗之间另设"
                + maxHorizon + "个交易日标签隔离带；最后126个有效评分日固定留出，并在开发区与留出区之间再次设置"
                + maxHorizon + "日隔离带。滚动样本外和固定留出结果均不能参与训练选参。");
        result.setRoundTripCostRate(normalized.getRoundTripCostRate());
        result.setCostModelCode(QuantTradingCostDefaults.MODEL_CODE);
        result.setPortfolioDefaultCostAligned(
                QuantTradingCostDefaults.matchesDefaultRoundTrip(normalized.getRoundTripCostRate()));
        result.setCostAssumptionNote((Boolean.TRUE.equals(result.getPortfolioDefaultCostAligned())
                ? "单组比例往返成本与组合回测默认参数合计一致：" : "本批使用自定义单组比例往返成本：")
                + normalized.getRoundTripCostRate().multiply(BigDecimal.valueOf(100)).setScale(3, RoundingMode.HALF_UP)
                + "%；Top组净收益扣一组成本，Top-Bottom净高低差扣两组成本。因子分层没有订单金额，"
                + "不模拟最低5元佣金；组合回测仍按每笔订单金额精确应用最低佣金。");
        decorateFinancialCoverage(result, normalized.getEndDate());
        result.setFactors(primary.factorItems);
        result.setFundamentalSegmentValidations(primary.fundamentalSegmentValidations);
        FactorLayerValidationResultVO.FactorLayerItemVO primaryTotal = findFactor(primary.factorItems, "TOTAL");
        result.setTotalObservationCount(primaryTotal == null ? 0 : primaryTotal.getObservationCount());
        for (HorizonContext context : horizonContexts) result.getHorizonResults().add(toHorizonVO(context));
        result.setFactorDirectionAudits(factorDirectionAuditEngine.audit(result.getHorizonResults()));
        result.setFactorScoreDistributionAudits(factorScoreDistributionAuditEngine.audit(
                snapshots.stream().map(item -> item.factorScores).collect(Collectors.toList()),
                snapshots.stream().map(item -> item.factorMaxScores).collect(Collectors.toList())));
        result.setScoringConsistencySamples(buildScoringConsistencySamples(snapshots,
                normalized.getStrategyVersionId(), result.getFactorConfigFingerprint()));
        BigDecimal historicalFundamentalCoveragePct = factorCoveragePct(
                result.getFactorScoreDistributionAudits(), "FUNDAMENTAL");
        boolean historicalFundamentalCoverageRequired = requiresStockCoverage(normalized.getSecurityType());
        boolean historicalFundamentalCoverageReady = !historicalFundamentalCoverageRequired
                || historicalFundamentalCoveragePct.compareTo(
                QuantFactorRecommendationReadinessEvaluator.MINIMUM_FINANCIAL_COVERAGE_PCT) >= 0;
        result.setHistoricalFundamentalCoveragePct(historicalFundamentalCoveragePct);
        result.setHistoricalFundamentalCoverageStatus(!historicalFundamentalCoverageRequired
                ? "NOT_REQUIRED" : historicalFundamentalCoverageReady ? "AVAILABLE" : "PARTIAL");
        if (!historicalFundamentalCoverageReady) {
            result.setFundamentalWeightSearchEnabled(false);
            result.setFundamentalWeightSearchNote(result.getFundamentalWeightSearchNote()
                    + "；历史评分观察基本面覆盖仅" + historicalFundamentalCoveragePct
                    + "% ，低于70%，全部多因子权重搜索继续冻结。");
        }
        result.setCorrelations(buildCorrelationsByDate(correlationRowsByDate));
        List<FactorLayerValidationResultVO.GroupStabilityVO> groupStabilities =
                buildGroupStabilitiesFromPoints(primary.groupPoints, normalized.getLayerCount());
        result.setGroupStabilities(groupStabilities.stream()
                .filter(item -> "TOTAL".equals(item.getFactorCode())).collect(Collectors.toList()));
        result.setFactorGroupStabilities(groupStabilities.stream()
                .filter(item -> !"TOTAL".equals(item.getFactorCode())).collect(Collectors.toList()));
        result.setParameterSensitivities(buildParameterSensitivities(normalized, snapshots, benchmarkCloses));
        result.setParameterSensitivityRisk(result.getParameterSensitivities().stream().anyMatch(item -> Boolean.FALSE.equals(item.getStableFlag())
                && item.getObservationCount() != null && item.getObservationCount() >= MIN_OBSERVATIONS));
        Map<Integer, List<QuantWalkForwardValidationEngine.Observation>> walkForwardHorizons =
                new LinkedHashMap<>();
        for (HorizonContext context : horizonContexts) {
            walkForwardHorizons.put(context.holdingDays, context.walkForwardObservations);
        }
        boolean financialCoverageRequired = "STOCK".equalsIgnoreCase(normalized.getSecurityType())
                || "ALL".equalsIgnoreCase(normalized.getSecurityType());
        boolean pointInTimeFinancialCoverageReady = !financialCoverageRequired
                || Boolean.TRUE.equals(result.getFundamentalWeightSearchEnabled());
        WeightSearchGate weightSearchGate = weightSearchGate(pointInTimeFinancialCoverageReady,
                historicalFundamentalCoverageReady, historicalFundamentalCoveragePct,
                normalized.getSecurityType(), result.getHistoricalUniverseStatus(),
                result.getHistoricalStatusCoveragePct(), continuousStatusCoverage,
                result.getMinimumFinancialCoveragePct());
        result.setWalkForwardValidation(walkForwardEngine.evaluate(
                walkForwardHorizons, primary.holdingDays, config, normalized, maxHorizon,
                Boolean.TRUE.equals(result.getFundamentalWeightSearchEnabled()),
                weightSearchGate.enabled, weightSearchGate.status, weightSearchGate.note));
        Map<Integer, List<QuantTechnicalChallengerValidationEngine.Observation>> challengerHorizons =
                new LinkedHashMap<>();
        for (HorizonContext context : horizonContexts) {
            challengerHorizons.put(context.holdingDays, context.technicalChallengerObservations);
        }
        result.setTechnicalChallengerValidation(technicalChallengerValidationEngine.evaluate(
                challengerHorizons, primary.holdingDays, normalized, maxHorizon,
                weightSearchGate.enabled, weightSearchGate.note));
        result.setExperimentContext(QuantFactorExperimentContextFactory.build(normalized, result,
                requestedStartDate, requestedEndDate, latestScoreDate(snapshots),
                executionStartedTime, LocalDateTime.now().withNano(0)));
        result.setConclusion(overallConclusion(result));
        result.setNote("新口径按每个交易日分别做横截面分层和RankIC，再汇总日度结果；单日有效样本不少于50只时，对原始、行业及基准相对收益分别执行1%/99%横截面缩尾，避免异常复权标签污染平均收益，但不删除样本。股票优先使用行业相对收益，行业样本不足时回退"
                + normalized.getBenchmarkCode() + "超额收益，宽基缺失时再回退同日样本均值。已同时验证"
                + normalized.getHorizons().stream().map(String::valueOf).collect(Collectors.joining("/"))
                + "个交易日周期；统一按最大周期" + maxHorizon + "日隔离尾部不完整标签，并按"
                + normalized.getRoundTripCostRate().multiply(BigDecimal.valueOf(100)).setScale(2, RoundingMode.HALF_UP)
                + "%单组往返成本报告净收益。历史股票池按验证区间真实日K恢复，并执行上市日期、新股期、ST/退市状态和停牌过滤；"
                + universeAudit.note() + "。参数敏感性复用相同历史准入、评分日行业、缩尾和成本口径，并以净高低差判断稳定性。评分只使用T日及以前数据，基本面按披露日生效；"
                + "未来收益按市场交易日历定位T+n；目标日有真实行情时优先使用，普通停牌和ST沿用最近收盘价，只有可靠历史状态明确退市且目标日无行情时才按零值核销。"
                + "本批次五类技术因子统一使用不受当前策略权重影响的原始分验证，即使生产权重为0也保留独立覆盖；TOTAL仍使用当前策略加权总分。"
                + "研究挑战者包含评分日同行业内的防御质量组合，以及20日均值回归与低波动20日回归的固定等权、保守共识组合；全部仅进入训练和样本外验证，不写入生产评分。"
                + "每个挑战者预注册Top-10/20/30三种组合宽度和2/4/6只同行业上限，训练区联合选择评分公式与组合宽度，样本外及固定留出只验证冻结配置。"
                + "每个训练窗再对已选公式与组合宽度预注册全部日期、评分置信度前75%日期和前50%日期三档推荐门禁；置信度只由当日Top-N平均分与横截面中位分之差计算，阈值仅由训练评分分布生成并冻结。"
                + "开发区全部挑战者配置逐项输出T+5/T+10/T+20的净高低差、Top-N净超额、RankIC、换手和失败原因，且不混入固定留出标签。"
                + "每个训练区另按时间顺序切为3个连续子区间，候选必须在全部子区间的T+5/T+10/T+20同时通过，才可标记为训练合格；每段日期、逐周期指标和失败原因均单独留痕。"
                + "同时输出六因子在5/10/20日及60/120/252日窗口的方向一致性审计，以及标准化分数覆盖、区分度、边界饱和与越界审计；股票历史评分观察的基本面覆盖低于70%时冻结全部权重搜索。"
                + "CROSS_SECTION_V3以前的批次未采用相同缩尾口径，CROSS_SECTION_V4及以前的参数敏感性仍使用原始收益旧口径，CROSS_SECTION_V5及以前未统一市场T+n标签，CROSS_SECTION_V6及以前未执行可靠退市零值标签，CROSS_SECTION_V7及以前仍存在RSI边界跳变且没有跨周期方向审计，CROSS_SECTION_V8及以前未用财务与历史状态双门禁冻结全部多因子搜索，CROSS_SECTION_V9及以前没有因子标准化分布审计，CROSS_SECTION_V10及以前没有用历史评分日基本面覆盖冻结权重搜索，CROSS_SECTION_V11及以前没有独立连续值挑战者的全窗口和固定留出门禁，CROSS_SECTION_V23及以前的五类技术因子分层仍受生产权重及取整影响且零权重因子缺失，CROSS_SECTION_V24及以前没有行业中性防御质量挑战者，CROSS_SECTION_V25及以前没有逐候选训练周期证据，CROSS_SECTION_V26及以前没有回归核心稳健组合，CROSS_SECTION_V27及以前没有训练子区间稳定性门禁，CROSS_SECTION_V28及以前没有训练子区间逐周期明细，CROSS_SECTION_V29及以前固定使用Top-10而未联合验证组合宽度，CROSS_SECTION_V30及以前没有训练冻结的评分置信度日期门禁，CROSS_SECTION_V31及以前没有不可变checksum、统一数据分区绑定和冠军/挑战者同期排名对照，不应与本结果直接混算。");
        persistRun(normalized, result, employeeId);
        return ResponseDTO.ok(result);
    }

    private void decorateFinancialCoverage(FactorLayerValidationResultVO result, LocalDate cutoffDate) {
        QuantFinancialDataAuditVO audit = financialDataAuditService.audit(cutoffDate);
        BigDecimal minimum = QuantFactorRecommendationReadinessEvaluator.MINIMUM_FINANCIAL_COVERAGE_PCT;
        boolean enabled = audit != null
                && !"ERROR".equals(audit.getStatus())
                && audit.getUsableCoveragePct().compareTo(minimum) >= 0;
        result.setFinancialDataAudit(audit);
        result.setListedStockCount(audit == null ? 0 : audit.getListedStockCount());
        result.setFinancialCoveredStockCount(audit == null ? 0 : audit.getUsableStockCount());
        result.setFinancialCoveragePct(audit == null ? BigDecimal.ZERO : audit.getUsableCoveragePct());
        result.setMinimumFinancialCoveragePct(minimum);
        result.setFundamentalWeightSearchEnabled(enabled);
        if (audit == null || "ERROR".equals(audit.getStatus())) {
            result.setFundamentalWeightSearchNote("读取财务质量审计失败，基本面权重搜索按冻结处理。");
        } else if (enabled) {
            result.setFundamentalWeightSearchNote("最新有效财务覆盖率已达到" + minimum
                    + "%，本次允许基本面参与粗搜、细搜和动态调权；"
                    + audit.getNote());
        } else {
            result.setFundamentalWeightSearchNote("最新有效财务覆盖率低于" + minimum
                    + "%，本次固定基本面基础权重，仅搜索其他五因子；"
                    + audit.getNote());
        }
    }

    public List<QuantFactorLayerValidationRunEntity> history(int limit) {
        int safeLimit = Math.max(1, Math.min(100, limit));
        try {
            return validationRunDao.selectList(new LambdaQueryWrapper<QuantFactorLayerValidationRunEntity>()
                    .eq(QuantFactorLayerValidationRunEntity::getEmployeeId, AdminRequestUtil.getRequestUserId())
                    .orderByDesc(QuantFactorLayerValidationRunEntity::getRunId)
                    .last("LIMIT " + safeLimit));
        } catch (Exception e) {
            log.warn("查询因子验证批次失败，可能尚未执行增量SQL", e);
            return Collections.emptyList();
        }
    }

    private void persistRun(FactorLayerValidationForm form, FactorLayerValidationResultVO result, Long employeeId) {
        QuantFactorLayerValidationRunEntity entity = new QuantFactorLayerValidationRunEntity();
        try {
            QuantResearchEvidenceChecksum.sealBaseline(form, result);
            entity.setEmployeeId(employeeId);
            entity.setStrategyVersionId(result.getStrategyVersionId());
            entity.setStrategyVersionName(result.getStrategyVersionName());
            entity.setSecurityType(result.getSecurityType());
            entity.setAdjustType(result.getAdjustType());
            entity.setStartDate(result.getStartDate());
            entity.setEndDate(result.getEndDate());
            entity.setSampleLimit(form.getSampleLimit());
            entity.setSampleSecurityCount(result.getSampleSecurityCount());
            entity.setHoldingDays(result.getHoldingDays());
            entity.setLayerCount(result.getLayerCount());
            entity.setTotalObservationCount(result.getTotalObservationCount());
            entity.setConclusion(result.getConclusion());
            FactorLayerValidationResultVO.FactorLayerItemVO total = findFactor(result, "TOTAL");
            if (total != null) {
                entity.setTotalSpreadPct(total.getNetSpreadPct() == null ? total.getSpreadPct() : total.getNetSpreadPct());
                entity.setTotalTopReturnPct(total.getTopLayerNetReturnPct() == null
                        ? total.getTopLayerReturnPct() : total.getTopLayerNetReturnPct());
                entity.setTotalBottomReturnPct(total.getBottomLayerCostAdjustedReturnPct() == null
                        ? total.getBottomLayerReturnPct() : total.getBottomLayerCostAdjustedReturnPct());
            }
            entity.setRequestJson(JSON.toJSONString(form));
            entity.setResultJson(serializeResultJson(result));
            entity.setCreateTime(LocalDateTime.now().withNano(0));
            validationRunDao.insert(entity);
        } catch (Exception e) {
            if (validationRunPersisted(entity)) {
                log.info("因子验证批次已由数据库提交，仅客户端回包失败，核验后不再标记为未落库");
                return;
            }
            log.warn("保存因子验证批次失败，验证结果仍返回给前端", e);
            result.setNote(result.getNote() + "；本次批次记录未落库，请检查后台日志和数据库升级状态。");
        }
    }

    public ResponseDTO<ResearchChampionForwardResultVO> runResearchForward(Long employeeId) {
        QuantFactorLayerValidationRunEntity baselineEntity = latestCurrentProtocolBaseline(employeeId);
        if (baselineEntity == null) {
            return ResponseDTO.userErrorParam(currentProtocolBaselineMissingMessage());
        }
        FactorLayerValidationResultVO baseline;
        FactorLayerValidationForm form;
        try {
            baseline = JSON.parseObject(baselineEntity.getResultJson(), FactorLayerValidationResultVO.class);
            form = JSON.parseObject(baselineEntity.getRequestJson(), FactorLayerValidationForm.class);
        } catch (RuntimeException exception) {
            return ResponseDTO.userErrorParam("研究验证基线无法读取，请重新执行当前协议验证");
        }
        QuantResearchEvidenceChecksum.Verification baselineVerification =
                QuantResearchEvidenceChecksum.verifyBaseline(form, baseline);
        if (!baselineVerification.valid) {
            return ResponseDTO.userErrorParam(baselineVerification.message);
        }
        FactorLayerValidationResultVO.TechnicalChallengerValidationVO challenger =
                baseline == null ? null : baseline.getTechnicalChallengerValidation();
        FactorLayerValidationResultVO.TechnicalChallengerHoldoutVO frozen =
                challenger == null ? null : challenger.getFixedHoldout();
        if (baseline == null || form == null || frozen == null
                || frozen.getSelectedCandidateCode() == null || frozen.getSelectedTopKCount() == null
                || frozen.getSelectedTopKIndustryCap() == null || frozen.getSelectedConfidenceGateCode() == null) {
            return ResponseDTO.userErrorParam("当前基线缺少可冻结的研究冠军配置");
        }
        LocalDate baselineEndDate = baseline.getEndDate();
        if (baselineEndDate == null) return ResponseDTO.userErrorParam("当前基线缺少结束日期");
        FactorLayerValidationForm normalized = normalize(form);
        QuantFactorConfigEntity config = strategyVersionService.getConfig(normalized.getStrategyVersionId());
        if (config == null) return ResponseDTO.userErrorParam("基线对应的策略版本不存在");
        QuantResearchEvidenceChecksum.Verification strategyVerification =
                QuantResearchEvidenceChecksum.verifyStrategyConfiguration(config, baseline);
        if (!strategyVerification.valid) {
            return ResponseDTO.userErrorParam(strategyVerification.message);
        }
        LocalDate scoringStartDate = baselineEndDate.plusDays(1);
        LocalDate queryStart = scoringStartDate.minusDays(WARMUP_CALENDAR_DAYS);
        normalized.setStartDate(scoringStartDate);
        // Freeze the eligible universe at the baseline cutoff so later listings cannot change the experiment.
        List<QuantSecurityEntity> universe = quantSecurityDao.selectHistoricalValidationUniverse(
                normalized.getSecurityType(), queryStart, baselineEndDate.plusDays(1), normalized.getAdjustType());
        if (universe == null || universe.isEmpty()) return ResponseDTO.userErrorParam("冻结基线股票池为空");
        List<QuantSecurityEntity> sampled = sample(universe, normalized.getSampleLimit());
        List<Long> securityIds = sampled.stream().map(QuantSecurityEntity::getSecurityId)
                .collect(Collectors.toList());
        List<QuantDailyQuoteEntity> quotes;
        try {
            quotes = loadValidationQuotes(securityIds, queryStart, LocalDate.now().plusDays(1),
                    normalized.getAdjustType());
        } catch (ValidationQuoteLoadException exception) {
            return ResponseDTO.userErrorParam(exception.getMessage());
        }
        if (quotes == null || quotes.isEmpty()) return ResponseDTO.userErrorParam("冻结股票池没有可用日K");
        TradingCalendarContext tradingCalendar = validationTradingCalendar(quotes);
        if (tradingCalendar.dates.isEmpty()) return ResponseDTO.userErrorParam("没有可用市场交易日历");
        LocalDate effectiveEndDate = floorTradingDate(tradingCalendar.dates, LocalDate.now());
        if (effectiveEndDate == null || !effectiveEndDate.isAfter(baselineEndDate)) {
            return ResponseDTO.userErrorParam("基线结束后还没有新增完整行情日");
        }
        normalized.setEndDate(effectiveEndDate);
        Map<Long, QuantSecurityEntity> securityMap = sampled.stream().collect(Collectors.toMap(
                QuantSecurityEntity::getSecurityId, item -> item));
        Map<Long, String> typeMap = sampled.stream().collect(Collectors.toMap(
                QuantSecurityEntity::getSecurityId, QuantSecurityEntity::getSecurityType));
        Map<Long, List<QuantDailyQuoteEntity>> quoteMap = quotes.stream().collect(Collectors.groupingBy(
                QuantDailyQuoteEntity::getSecurityId, LinkedHashMap::new, Collectors.toList()));
        LocalDate labelEndDate = tradingCalendar.dates.get(tradingCalendar.dates.size() - 1);
        Map<Long, List<QuantSecurityStatusHistoryEntity>> statusHistories = securityStatusHistoryService.load(
                securityIds, normalized.getStartDate(), labelEndDate);
        Map<Long, List<QuantSecurityIndustryHistoryEntity>> industryHistories = loadIndustryHistories(
                securityIds, normalized.getStartDate(), effectiveEndDate);
        Map<Long, Map<LocalDate, QuantSecurityMarketCapSnapshotEntity>> marketCapSnapshots =
                loadMarketCapSnapshots(securityIds, normalized.getStartDate(), effectiveEndDate);
        UniverseAudit universeAudit = new UniverseAudit();
        ForwardLabelAudit forwardLabelAudit = new ForwardLabelAudit();
        Map<LocalDate, BigDecimal> marketTrendMap = buildMarketTrendMap(quoteMap, 20);
        List<ScoreSnapshot> snapshots = buildScoreSnapshots(normalized, tradingCalendar.dates, quoteMap,
                securityMap, typeMap, statusHistories, industryHistories, marketCapSnapshots,
                universeAudit, forwardLabelAudit, config, false);
        decorateTechnicalChallengerScores(snapshots);
        Map<LocalDate, BigDecimal> benchmarkCloses = loadBenchmark(normalized.getBenchmarkCode());
        Map<Integer, List<QuantTechnicalChallengerValidationEngine.Observation>> horizons = new LinkedHashMap<>();
        for (Integer horizon : normalized.getHorizons()) {
            HorizonContext context = buildHorizonContext(
                    snapshots, horizon, normalized, benchmarkCloses, marketTrendMap);
            horizons.put(horizon, context.technicalChallengerObservations);
        }
        ResearchChampionForwardResultVO result = technicalChallengerValidationEngine.evaluateFrozenForward(
                horizons, normalized.getHoldingDays(), normalized, baselineEndDate,
                frozen.getSelectedCandidateCode(), frozen.getSelectedTopKCount(),
                frozen.getSelectedTopKIndustryCap(), frozen.getSelectedConfidenceGateCode(),
                frozen.getSelectedConfidenceGateName(), frozen.getSelectedConfidenceThreshold());
        result.setProtocolVersion("FROZEN_RESEARCH_FORWARD_V1");
        result.setBaselineValidationRunId(baselineEntity.getRunId());
        result.setStrategyVersionId(normalized.getStrategyVersionId());
        result.setFactorConfigFingerprint(baseline.getFactorConfigFingerprint() == null
                ? QuantFactorConfigFingerprint.of(config) : baseline.getFactorConfigFingerprint());
        result.setBaselineMethodVersion(baseline.getMethodVersion());
        result.setChecksumProtocolVersion(QuantResearchEvidenceChecksum.PROTOCOL_VERSION);
        result.setBaselineConfigurationChecksum(baseline.getConfigurationChecksum());
        result.setBaselineEvidenceChecksum(baseline.getEvidenceChecksum());
        result.setSecurityType(normalized.getSecurityType());
        result.setBaselineEndDate(baselineEndDate);
        result.setSampleSecurityCount(sampled.size());
        result.setObservedTradingDayCount((int) tradingCalendar.dates.stream()
                .filter(date -> date != null && date.isAfter(baselineEndDate) && !date.isAfter(effectiveEndDate))
                .count());
        result.setLabelMaturityTradingDays(normalized.getHorizons().stream()
                .filter(java.util.Objects::nonNull).mapToInt(Integer::intValue).max()
                .orElse(normalized.getHoldingDays()));
        result.setGeneratedTime(LocalDateTime.now().withNano(0));
        result.setPortfolioObservation(buildAndPersistResearchPortfolio(employeeId, baselineEntity.getRunId(),
                baselineEndDate, snapshots, horizons, marketTrendMap, frozen));
        // This checkpoint represents all market data observed by the run, including
        // portfolio dates whose longest label is still pending. Same-day reruns then upsert one row.
        result.setObservationEndDate(effectiveEndDate);
        result.setNote((result.getNote() == null ? "" : result.getNote()) + " 当前基线后已有"
                + result.getObservedTradingDayCount()
                + "个交易日，最长T+" + result.getLabelMaturityTradingDays()
                + "标签成熟后才计入新增成熟日期。");
        QuantResearchEvidenceChecksum.sealForward(result);
        persistResearchForward(result, employeeId);
        return ResponseDTO.ok(result);
    }

    String currentProtocolBaselineMissingMessage() {
        return "没有找到当前协议（" + METHOD_VERSION + "）的研究验证基线；"
                + "当前页面显示的旧协议前向批次只能查看，请先绑定目标策略版本并重新执行因子分层验证";
    }

    public ResearchChampionForwardResultVO latestResearchForward(Long employeeId) {
        try {
            QuantResearchForwardRunEntity entity = researchForwardRunDao.selectLatest(employeeId);
            return entity == null || entity.getResultJson() == null ? null
                    : JSON.parseObject(entity.getResultJson(), ResearchChampionForwardResultVO.class);
        } catch (Exception exception) {
            log.warn("读取冻结研究冠军前向检查失败", exception);
            return null;
        }
    }

    private ResearchPortfolioObservationVO buildAndPersistResearchPortfolio(
            Long employeeId, Long baselineRunId, LocalDate baselineEndDate,
            List<ScoreSnapshot> snapshots,
            Map<Integer, List<QuantTechnicalChallengerValidationEngine.Observation>> horizons,
            Map<LocalDate, BigDecimal> marketTrendMap,
            FactorLayerValidationResultVO.TechnicalChallengerHoldoutVO frozen) {
        final String protocolVersion = "FROZEN_RESEARCH_PORTFOLIO_V1";
        Map<String, QuantTechnicalChallengerValidationEngine.Observation> observations = new HashMap<>();
        if (horizons != null) {
            for (Map.Entry<Integer, List<QuantTechnicalChallengerValidationEngine.Observation>> entry
                    : horizons.entrySet()) {
                if (entry.getValue() == null) continue;
                for (QuantTechnicalChallengerValidationEngine.Observation observation : entry.getValue()) {
                    observations.put(researchObservationKey(entry.getKey(), observation.scoreDate,
                            observation.securityId), observation);
                }
            }
        }
        Map<LocalDate, List<ScoreSnapshot>> byDate = snapshots.stream()
                .filter(item -> item != null && item.quote != null && item.quote.getTradeDate() != null
                        && item.quote.getTradeDate().isAfter(baselineEndDate))
                .collect(Collectors.groupingBy(item -> item.quote.getTradeDate(), TreeMap::new,
                        Collectors.toList()));
        List<QuantResearchPortfolioSnapshotEntity> rows = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now().withNano(0);
        for (Map.Entry<LocalDate, List<ScoreSnapshot>> dateEntry : byDate.entrySet()) {
            String regime = marketRegime(marketTrendMap.get(dateEntry.getKey()));
            List<ResearchCandidate> candidates = dateEntry.getValue().stream()
                    .map(item -> new ResearchCandidate(item, technicalChallengerValidationEngine.candidateScore(
                            item.technicalChallengerScores, regime, frozen.getSelectedCandidateCode())))
                    .filter(item -> item.score != null)
                    .sorted(Comparator.comparing((ResearchCandidate item) -> item.score).reversed()
                            .thenComparing(item -> item.snapshot.securityId))
                    .collect(Collectors.toList());
            if (candidates.size() < 10 || !researchConfidenceRetained(candidates, frozen)) continue;
            List<ResearchCandidate> selected = pickResearchPortfolio(candidates,
                    frozen.getSelectedTopKCount(), frozen.getSelectedTopKIndustryCap());
            for (int index = 0; index < selected.size(); index++) {
                ResearchCandidate selectedCandidate = selected.get(index);
                ScoreSnapshot snapshot = selectedCandidate.snapshot;
                QuantResearchPortfolioSnapshotEntity row = new QuantResearchPortfolioSnapshotEntity();
                row.setEmployeeId(employeeId);
                row.setBaselineValidationRunId(baselineRunId);
                row.setProtocolVersion(protocolVersion);
                row.setCandidateCode(frozen.getSelectedCandidateCode());
                row.setScoreDate(dateEntry.getKey());
                row.setSecurityId(snapshot.securityId);
                row.setSymbol(snapshot.security == null ? null : snapshot.security.getSymbol());
                row.setSecurityName(snapshot.security == null ? null : snapshot.security.getSecurityName());
                row.setIndustryName(industryKey(snapshot));
                row.setRankNo(index + 1);
                row.setCandidateScore(selectedCandidate.score);
                row.setReferenceClose(snapshot.quote.getClosePrice());
                applyResearchHorizon(row, snapshot, observations, 5);
                applyResearchHorizon(row, snapshot, observations, 10);
                applyResearchHorizon(row, snapshot, observations, 20);
                int matureCount = (row.getForward5ReturnPct() == null ? 0 : 1)
                        + (row.getForward10ReturnPct() == null ? 0 : 1)
                        + (row.getForward20ReturnPct() == null ? 0 : 1);
                row.setOutcomeStatus(matureCount == 3 ? "MATURE" : matureCount == 0 ? "PENDING" : "PARTIAL");
                row.setCreateTime(now);
                row.setUpdateTime(now);
                rows.add(row);
            }
        }
        for (int from = 0; from < rows.size(); from += 300) {
            researchPortfolioSnapshotDao.upsertBatch(rows.subList(from, Math.min(from + 300, rows.size())));
        }
        return researchPortfolioSummary(protocolVersion, rows);
    }

    private boolean researchConfidenceRetained(
            List<ResearchCandidate> candidates,
            FactorLayerValidationResultVO.TechnicalChallengerHoldoutVO frozen) {
        if ("ALL_DATES".equals(frozen.getSelectedConfidenceGateCode())) return true;
        if (frozen.getSelectedConfidenceThreshold() == null) return false;
        int topCount = Math.min(frozen.getSelectedTopKCount(), candidates.size());
        double topMean = candidates.subList(0, topCount).stream()
                .mapToInt(item -> item.score).average().orElse(0D);
        List<Integer> scores = candidates.stream().map(item -> item.score).sorted().collect(Collectors.toList());
        int middle = scores.size() / 2;
        double median = scores.size() % 2 == 0
                ? (scores.get(middle - 1) + scores.get(middle)) / 2D : scores.get(middle);
        return BigDecimal.valueOf(topMean - median)
                .compareTo(frozen.getSelectedConfidenceThreshold()) >= 0;
    }

    private List<ResearchCandidate> pickResearchPortfolio(List<ResearchCandidate> candidates,
                                                           int topKCount, int industryCap) {
        int limit = Math.min(Math.max(1, topKCount), candidates.size());
        int cap = Math.max(1, Math.min(limit, industryCap));
        List<ResearchCandidate> selected = new ArrayList<>();
        Set<Long> selectedIds = new LinkedHashSet<>();
        Map<String, Integer> industryCounts = new LinkedHashMap<>();
        for (ResearchCandidate candidate : candidates) {
            if (selected.size() >= limit) break;
            boolean stock = candidate.snapshot.security == null
                    || "STOCK".equalsIgnoreCase(candidate.snapshot.security.getSecurityType());
            String industry = industryKey(candidate.snapshot);
            if (stock && industryCounts.getOrDefault(industry, 0) >= cap) continue;
            selected.add(candidate);
            selectedIds.add(candidate.snapshot.securityId);
            if (stock) industryCounts.put(industry, industryCounts.getOrDefault(industry, 0) + 1);
        }
        if (selected.size() < limit) {
            for (ResearchCandidate candidate : candidates) {
                if (selected.size() >= limit) break;
                if (selectedIds.add(candidate.snapshot.securityId)) selected.add(candidate);
            }
        }
        return selected;
    }

    private void applyResearchHorizon(QuantResearchPortfolioSnapshotEntity row, ScoreSnapshot snapshot,
                                      Map<String, QuantTechnicalChallengerValidationEngine.Observation> observations,
                                      int horizon) {
        HorizonReturn forward = snapshot.horizonReturns.get(horizon);
        if (forward == null) return;
        QuantTechnicalChallengerValidationEngine.Observation observation = observations.get(
                researchObservationKey(horizon, row.getScoreDate(), row.getSecurityId()));
        BigDecimal relative = observation == null ? null : observation.relativeReturn;
        if (horizon == 5) {
            row.setForward5TradeDate(forward.futureDate);
            row.setForward5ReturnPct(forward.value);
            row.setForward5RelativePct(relative);
        } else if (horizon == 10) {
            row.setForward10TradeDate(forward.futureDate);
            row.setForward10ReturnPct(forward.value);
            row.setForward10RelativePct(relative);
        } else if (horizon == 20) {
            row.setForward20TradeDate(forward.futureDate);
            row.setForward20ReturnPct(forward.value);
            row.setForward20RelativePct(relative);
        }
    }

    private String researchObservationKey(int horizon, LocalDate date, Long securityId) {
        return horizon + "|" + date + "|" + securityId;
    }

    private ResearchPortfolioObservationVO researchPortfolioSummary(
            String protocolVersion, List<QuantResearchPortfolioSnapshotEntity> rows) {
        ResearchPortfolioObservationVO result = new ResearchPortfolioObservationVO();
        result.setProtocolVersion(protocolVersion);
        TreeSet<LocalDate> dates = rows.stream().map(QuantResearchPortfolioSnapshotEntity::getScoreDate)
                .collect(Collectors.toCollection(TreeSet::new));
        result.setPortfolioDateCount(dates.size());
        result.setSelectionCount(rows.size());
        result.setObservationStartDate(dates.isEmpty() ? null : dates.first());
        result.setObservationEndDate(dates.isEmpty() ? null : dates.last());
        result.setPendingSelectionCount((int) rows.stream()
                .filter(item -> "PENDING".equals(item.getOutcomeStatus())).count());
        result.setPartiallyMatureSelectionCount((int) rows.stream()
                .filter(item -> "PARTIAL".equals(item.getOutcomeStatus())).count());
        result.setFullyMatureSelectionCount((int) rows.stream()
                .filter(item -> "MATURE".equals(item.getOutcomeStatus())).count());
        result.setAverageTurnoverPct(researchTurnoverPct(rows));
        result.setMaximumIndustryConcentrationPct(researchIndustryConcentrationPct(rows));
        for (int horizon : Arrays.asList(5, 10, 20)) {
            result.getHorizons().add(researchHorizonSummary(rows, horizon));
        }
        if (!dates.isEmpty()) {
            LocalDate latest = dates.last();
            rows.stream().filter(item -> latest.equals(item.getScoreDate()))
                    .sorted(Comparator.comparing(QuantResearchPortfolioSnapshotEntity::getRankNo))
                    .forEach(item -> result.getLatestSelections().add(researchSelection(item)));
        }
        return result;
    }

    private BigDecimal researchTurnoverPct(List<QuantResearchPortfolioSnapshotEntity> rows) {
        Map<LocalDate, Set<Long>> byDate = rows.stream().collect(Collectors.groupingBy(
                QuantResearchPortfolioSnapshotEntity::getScoreDate, TreeMap::new,
                Collectors.mapping(QuantResearchPortfolioSnapshotEntity::getSecurityId,
                        Collectors.toCollection(LinkedHashSet::new))));
        Set<Long> previous = null;
        List<BigDecimal> turnovers = new ArrayList<>();
        for (Set<Long> current : byDate.values()) {
            if (previous != null && !previous.isEmpty() && !current.isEmpty()) {
                int overlap = 0;
                for (Long securityId : current) if (previous.contains(securityId)) overlap++;
                int comparable = Math.min(previous.size(), current.size());
                turnovers.add(BigDecimal.ONE.subtract(BigDecimal.valueOf(overlap)
                        .divide(BigDecimal.valueOf(comparable), 8, RoundingMode.HALF_UP)));
            }
            previous = current;
        }
        return percentAverage(turnovers);
    }

    private BigDecimal researchIndustryConcentrationPct(List<QuantResearchPortfolioSnapshotEntity> rows) {
        Map<LocalDate, List<QuantResearchPortfolioSnapshotEntity>> byDate = rows.stream()
                .collect(Collectors.groupingBy(QuantResearchPortfolioSnapshotEntity::getScoreDate));
        BigDecimal maximum = BigDecimal.ZERO;
        for (List<QuantResearchPortfolioSnapshotEntity> values : byDate.values()) {
            int largest = values.stream().collect(Collectors.groupingBy(
                    QuantResearchPortfolioSnapshotEntity::getIndustryName, Collectors.counting()))
                    .values().stream().mapToInt(Long::intValue).max().orElse(0);
            if (!values.isEmpty()) {
                BigDecimal concentration = BigDecimal.valueOf(largest)
                        .divide(BigDecimal.valueOf(values.size()), 8, RoundingMode.HALF_UP)
                        .multiply(BigDecimal.valueOf(100)).setScale(2, RoundingMode.HALF_UP);
                if (concentration.compareTo(maximum) > 0) maximum = concentration;
            }
        }
        return maximum.setScale(2, RoundingMode.HALF_UP);
    }

    private ResearchPortfolioObservationVO.HorizonSummaryVO researchHorizonSummary(
            List<QuantResearchPortfolioSnapshotEntity> rows, int horizon) {
        List<QuantResearchPortfolioSnapshotEntity> mature = rows.stream()
                .filter(item -> researchReturn(item, horizon) != null).collect(Collectors.toList());
        ResearchPortfolioObservationVO.HorizonSummaryVO result =
                new ResearchPortfolioObservationVO.HorizonSummaryVO();
        result.setHoldingDays(horizon);
        result.setMatureSelectionCount(mature.size());
        result.setMatureDateCount((int) mature.stream()
                .map(QuantResearchPortfolioSnapshotEntity::getScoreDate).distinct().count());
        result.setAverageGrossReturnPct(percentAverage(mature.stream()
                .map(item -> researchReturn(item, horizon)).collect(Collectors.toList())));
        result.setAverageRelativeReturnPct(percentAverage(mature.stream()
                .map(item -> researchRelativeReturn(item, horizon)).filter(java.util.Objects::nonNull)
                .collect(Collectors.toList())));
        return result;
    }

    private BigDecimal researchReturn(QuantResearchPortfolioSnapshotEntity row, int horizon) {
        return horizon == 5 ? row.getForward5ReturnPct()
                : horizon == 10 ? row.getForward10ReturnPct() : row.getForward20ReturnPct();
    }

    private BigDecimal researchRelativeReturn(QuantResearchPortfolioSnapshotEntity row, int horizon) {
        return horizon == 5 ? row.getForward5RelativePct()
                : horizon == 10 ? row.getForward10RelativePct() : row.getForward20RelativePct();
    }

    private BigDecimal percentAverage(List<BigDecimal> values) {
        if (values == null || values.isEmpty()) return null;
        BigDecimal sum = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(values.size()), 8, RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(100)).setScale(2, RoundingMode.HALF_UP);
    }

    private ResearchPortfolioObservationVO.SelectionVO researchSelection(
            QuantResearchPortfolioSnapshotEntity row) {
        ResearchPortfolioObservationVO.SelectionVO result = new ResearchPortfolioObservationVO.SelectionVO();
        result.setScoreDate(row.getScoreDate());
        result.setRankNo(row.getRankNo());
        result.setSymbol(row.getSymbol());
        result.setSecurityName(row.getSecurityName());
        result.setIndustryName(row.getIndustryName());
        result.setCandidateScore(row.getCandidateScore());
        result.setReferenceClose(row.getReferenceClose());
        result.setOutcomeStatus(row.getOutcomeStatus());
        result.setForward5ReturnPct(toPercent(row.getForward5ReturnPct()));
        result.setForward10ReturnPct(toPercent(row.getForward10ReturnPct()));
        result.setForward20ReturnPct(toPercent(row.getForward20ReturnPct()));
        return result;
    }

    private BigDecimal toPercent(BigDecimal value) {
        return value == null ? null : value.multiply(BigDecimal.valueOf(100))
                .setScale(2, RoundingMode.HALF_UP);
    }

    QuantFactorLayerValidationRunEntity latestCurrentProtocolBaseline(Long employeeId) {
        List<QuantFactorLayerValidationRunEntity> rows = validationRunDao.selectList(
                new LambdaQueryWrapper<QuantFactorLayerValidationRunEntity>()
                        .eq(QuantFactorLayerValidationRunEntity::getEmployeeId, employeeId)
                        .orderByDesc(QuantFactorLayerValidationRunEntity::getRunId)
                        .last("LIMIT 20"));
        if (rows == null) return null;
        for (QuantFactorLayerValidationRunEntity row : rows) {
            try {
                FactorLayerValidationResultVO parsed = JSON.parseObject(
                        row.getResultJson(), FactorLayerValidationResultVO.class);
                if (parsed != null && METHOD_VERSION.equals(parsed.getMethodVersion())
                        && parsed.getTechnicalChallengerValidation() != null) return row;
            } catch (RuntimeException exception) {
                log.warn("跳过不可读取的研究验证基线，runId={}", row.getRunId());
            }
        }
        return null;
    }

    private void persistResearchForward(ResearchChampionForwardResultVO result, Long employeeId) {
        QuantResearchForwardRunEntity entity = new QuantResearchForwardRunEntity();
        LocalDateTime now = LocalDateTime.now().withNano(0);
        entity.setEmployeeId(employeeId);
        entity.setBaselineValidationRunId(result.getBaselineValidationRunId());
        entity.setProtocolVersion(result.getProtocolVersion());
        entity.setBaselineMethodVersion(result.getBaselineMethodVersion());
        entity.setSecurityType(result.getSecurityType());
        entity.setBaselineEndDate(result.getBaselineEndDate());
        entity.setObservationEndDate(result.getObservationEndDate());
        entity.setSampleSecurityCount(result.getSampleSecurityCount());
        entity.setAvailableDateCount(result.getAvailableDateCount());
        entity.setRetainedDateCount(result.getRetainedDateCount());
        entity.setCheckpointStatus(result.getCheckpointStatus());
        entity.setConclusion(result.getConclusion());
        entity.setResultJson(JSON.toJSONString(result, SerializerFeature.DisableCircularReferenceDetect));
        entity.setCreateTime(now);
        entity.setUpdateTime(now);
        researchForwardRunDao.upsert(entity);
    }

    private boolean validationRunPersisted(QuantFactorLayerValidationRunEntity entity) {
        if (entity == null || entity.getEmployeeId() == null || entity.getCreateTime() == null) return false;
        try {
            Long count = validationRunDao.selectCount(new LambdaQueryWrapper<QuantFactorLayerValidationRunEntity>()
                    .eq(QuantFactorLayerValidationRunEntity::getEmployeeId, entity.getEmployeeId())
                    .eq(QuantFactorLayerValidationRunEntity::getSecurityType, entity.getSecurityType())
                    .eq(QuantFactorLayerValidationRunEntity::getStartDate, entity.getStartDate())
                    .eq(QuantFactorLayerValidationRunEntity::getEndDate, entity.getEndDate())
                    .eq(QuantFactorLayerValidationRunEntity::getTotalObservationCount,
                            entity.getTotalObservationCount())
                    .eq(QuantFactorLayerValidationRunEntity::getCreateTime, entity.getCreateTime()));
            return count != null && count > 0;
        } catch (Exception verifyException) {
            log.warn("因子验证批次提交状态二次核验失败", verifyException);
            return false;
        }
    }

    String serializeResultJson(FactorLayerValidationResultVO result) throws JsonProcessingException {
        String json = JSON.toJSONString(result, SerializerFeature.DisableCircularReferenceDetect);
        RESULT_JSON_VALIDATOR.readTree(json);
        return json;
    }

    private FactorLayerValidationResultVO.FactorLayerItemVO findFactor(FactorLayerValidationResultVO result, String factorCode) {
        if (result == null || result.getFactors() == null) return null;
        return findFactor(result.getFactors(), factorCode);
    }

    private FactorLayerValidationResultVO.FactorLayerItemVO findFactor(
            List<FactorLayerValidationResultVO.FactorLayerItemVO> factors, String factorCode) {
        if (factors == null) return null;
        for (FactorLayerValidationResultVO.FactorLayerItemVO item : factors) {
            if (factorCode.equals(item.getFactorCode())) return item;
        }
        return null;
    }

    private List<ScoreSnapshot> buildScoreSnapshots(FactorLayerValidationForm form,
                                                     List<LocalDate> tradingDates,
                                                     Map<Long, List<QuantDailyQuoteEntity>> quoteMap,
                                                     Map<Long, QuantSecurityEntity> securityMap,
                                                     Map<Long, String> typeMap,
                                                     Map<Long, List<QuantSecurityStatusHistoryEntity>> statusHistories,
                                                     Map<Long, List<QuantSecurityIndustryHistoryEntity>> industryHistories,
                                                     Map<Long, Map<LocalDate, QuantSecurityMarketCapSnapshotEntity>> marketCapSnapshots,
                                                     UniverseAudit universeAudit,
                                                     ForwardLabelAudit forwardLabelAudit,
                                                     QuantFactorConfigEntity config,
                                                     boolean requireMaxHorizon) {
        List<ScoreSnapshot> result = new ArrayList<>();
        int maxHorizon = form.getHorizons().stream().mapToInt(Integer::intValue).max()
                .orElse(form.getHoldingDays());
        List<Integer> scoreHorizons = scoreHorizonDays(form);
        Map<LocalDate, Integer> tradingDateIndexes = new HashMap<>();
        for (int index = 0; index < tradingDates.size(); index++) {
            tradingDateIndexes.put(tradingDates.get(index), index);
        }
        for (Map.Entry<Long, List<QuantDailyQuoteEntity>> entry : quoteMap.entrySet()) {
            List<QuantDailyQuoteEntity> securityQuotes = entry.getValue();
            if (securityQuotes == null || securityQuotes.isEmpty()) continue;
            securityQuotes.sort(Comparator.comparing(QuantDailyQuoteEntity::getTradeDate));
            NavigableMap<LocalDate, BigDecimal> closingPrices = new TreeMap<>();
            for (QuantDailyQuoteEntity securityQuote : securityQuotes) {
                if (securityQuote.getTradeDate() != null && securityQuote.getClosePrice() != null) {
                    closingPrices.put(securityQuote.getTradeDate(), securityQuote.getClosePrice());
                }
            }
            for (int i = 59; i < securityQuotes.size(); i++) {
                QuantDailyQuoteEntity quote = securityQuotes.get(i);
                if (quote.getTradeDate() == null || quote.getTradeDate().isBefore(form.getStartDate())
                        || quote.getTradeDate().isAfter(form.getEndDate())) continue;
                QuantSecurityStatusHistoryService.Evaluation eligibility = securityStatusHistoryService.evaluate(
                        securityMap.get(entry.getKey()), quote, statusHistories.get(entry.getKey()));
                universeAudit.record(eligibility);
                if (!eligibility.isEligible()) continue;
                Map<Integer, HorizonReturn> horizonReturns = new LinkedHashMap<>();
                List<QuantSecurityStatusHistoryService.ForwardPriceEvaluation> forwardPriceEvaluations =
                        new ArrayList<>();
                for (Integer horizon : scoreHorizons) {
                    LocalDate targetDate = targetTradingDate(
                            tradingDates, tradingDateIndexes, quote.getTradeDate(), horizon);
                    QuantSecurityStatusHistoryService.ForwardPriceEvaluation forwardPrice =
                            securityStatusHistoryService.evaluateForwardPrice(
                                    securityMap.get(entry.getKey()), quote.getTradeDate(), targetDate,
                                    closingPrices, statusHistories.get(entry.getKey()));
                    BigDecimal value = forwardPrice == null || !forwardPrice.isAvailable()
                            ? null : forwardReturn(quote.getClosePrice(), forwardPrice.getPrice());
                    if (value != null && targetDate != null) {
                        horizonReturns.put(horizon, new HorizonReturn(targetDate, value));
                        forwardPriceEvaluations.add(forwardPrice);
                    }
                }
                if (requireMaxHorizon && !horizonReturns.containsKey(maxHorizon)) continue;
                QuantDecisionEngine.Metrics metrics = decisionEngine.evaluate(
                        securityQuotes, i, config, typeMap.get(entry.getKey()));
                if (metrics == null || !metrics.isSufficient()) continue;
                for (QuantSecurityStatusHistoryService.ForwardPriceEvaluation evaluation : forwardPriceEvaluations) {
                    forwardLabelAudit.record(evaluation);
                }
                Map<String, Integer> factorScores = new LinkedHashMap<>();
                Map<String, Integer> factorMaxScores = new LinkedHashMap<>();
                factorScores.put("TOTAL", metrics.getScore());
                factorMaxScores.put("TOTAL", 100);
                appendIndependentTechnicalScores(metrics, factorScores, factorMaxScores);
                String fundamentalModelCode = metrics.getFundamentalModelCode();
                QuantFinancialMetricEntity financialMetric = financialMetricService.findLatestAvailable(
                        entry.getKey(), quote.getTradeDate());
                QuantFundamentalFactorScorer.ScoreResult independentFundamental =
                        fundamentalFactorScorer.score(financialMetric);
                if (independentFundamental.isAvailable()) {
                    factorScores.put("FUNDAMENTAL", independentFundamental.getRawScore());
                    factorMaxScores.put("FUNDAMENTAL", 100);
                    fundamentalModelCode = independentFundamental.getModelCode();
                }
                String historicalIndustry = resolveIndustryName(securityMap.get(entry.getKey()),
                        quote.getTradeDate(), industryHistories.get(entry.getKey()));
                QuantSecurityMarketCapSnapshotEntity marketCap = resolveMarketCap(
                        quote.getTradeDate(), marketCapSnapshots.get(entry.getKey()));
                result.add(new ScoreSnapshot(entry.getKey(), securityMap.get(entry.getKey()), historicalIndustry, quote,
                        factorScores, factorMaxScores, technicalChallengerSignalEngine.signals(metrics),
                        fundamentalModelCode, horizonReturns, marketCap));
            }
        }
        return result;
    }

    void appendIndependentTechnicalScores(QuantDecisionEngine.Metrics metrics,
                                          Map<String, Integer> factorScores,
                                          Map<String, Integer> factorMaxScores) {
        if (metrics == null || factorScores == null || factorMaxScores == null) return;
        for (Map.Entry<String, Integer> entry : metrics.getRawFactorScores().entrySet()) {
            Integer maximum = metrics.getRawFactorMaxScores().get(entry.getKey());
            if (entry.getValue() == null || maximum == null || maximum <= 0) continue;
            factorScores.put(entry.getKey(), entry.getValue());
            factorMaxScores.put(entry.getKey(), maximum);
        }
    }

    private List<FactorLayerValidationResultVO.ScoringConsistencySampleVO> buildScoringConsistencySamples(
            List<ScoreSnapshot> snapshots, Long strategyVersionId, String factorConfigFingerprint) {
        LocalDate latestScoreDate = latestScoreDate(snapshots);
        if (latestScoreDate == null) return Collections.emptyList();
        return snapshots.stream()
                .filter(item -> latestScoreDate.equals(item.quote.getTradeDate()))
                .sorted(Comparator
                        .comparing((ScoreSnapshot item) -> item.factorScores.getOrDefault("TOTAL", 0),
                                Comparator.reverseOrder())
                        .thenComparing(item -> item.securityId, Comparator.nullsLast(Long::compareTo)))
                .limit(100)
                .map(item -> {
                    FactorLayerValidationResultVO.ScoringConsistencySampleVO sample =
                            new FactorLayerValidationResultVO.ScoringConsistencySampleVO();
                    sample.setSecurityId(item.securityId);
                    sample.setSymbol(item.security == null ? null : item.security.getSymbol());
                    sample.setSecurityName(item.security == null ? null : item.security.getSecurityName());
                    sample.setScoreDate(item.quote.getTradeDate());
                    sample.setStrategyVersionId(strategyVersionId);
                    sample.setFactorConfigFingerprint(factorConfigFingerprint);
                    sample.setTotalScore(item.factorScores.get("TOTAL"));
                    sample.setNormalizedFactorScores(QuantScoringEvidenceNormalizer.fromRawScores(
                            item.factorScores, item.factorMaxScores));
                    return sample;
                })
                .collect(Collectors.toList());
    }

    private LocalDate latestScoreDate(List<ScoreSnapshot> snapshots) {
        return snapshots.stream().map(item -> item.quote.getTradeDate())
                .filter(date -> date != null).max(LocalDate::compareTo).orElse(null);
    }

    /** Converts each continuous signal to a same-day percentile; no future date participates. */
    private void decorateTechnicalChallengerScores(List<ScoreSnapshot> snapshots) {
        Map<LocalDate, List<ScoreSnapshot>> byDate = snapshots.stream()
                .filter(item -> item.quote != null && item.quote.getTradeDate() != null)
                .collect(Collectors.groupingBy(item -> item.quote.getTradeDate(), TreeMap::new, Collectors.toList()));
        List<String> codes = QuantTechnicalChallengerSignalEngine.baseCodes();
        for (List<ScoreSnapshot> dateSnapshots : byDate.values()) {
            for (String code : codes) {
                List<ScoreSnapshot> available = dateSnapshots.stream()
                        .filter(item -> item.technicalChallengerSignals.get(code) != null)
                        .sorted(Comparator.comparing(item -> item.technicalChallengerSignals.get(code)))
                        .collect(Collectors.toList());
                int index = 0;
                while (index < available.size()) {
                    int end = index + 1;
                    BigDecimal value = available.get(index).technicalChallengerSignals.get(code);
                    while (end < available.size()
                            && value.compareTo(available.get(end).technicalChallengerSignals.get(code)) == 0) end++;
                    double midpointRank = (index + end - 1) / 2D;
                    int percentile = available.size() <= 1 ? 50
                            : (int) Math.round(midpointRank * 100D / (available.size() - 1));
                    String scoreCode = QuantTechnicalChallengerSignalEngine.BOUNDED_QUALITY_REVERSAL_20.equals(code)
                            ? QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_BOUNDED_QUALITY_20 : code;
                    for (int position = index; position < end; position++) {
                        available.get(position).technicalChallengerScores.put(scoreCode, percentile);
                    }
                    index = end;
                }
            }
            decorateIndustryNeutralScores(dateSnapshots);
            decorateIndustryNeutralFactorScore(dateSnapshots, "RISK",
                    QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_RISK_COMPONENT);
            decorateIndustryNeutralFactorScore(dateSnapshots, "FUNDAMENTAL",
                    QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_FUNDAMENTAL_COMPONENT);
        }
        Map<Long, Map<String, BigDecimal>> persistentStates = new HashMap<>();
        for (List<ScoreSnapshot> dateSnapshots : byDate.values()) {
            for (ScoreSnapshot snapshot : dateSnapshots) {
                Map<String, BigDecimal> state = persistentStates.computeIfAbsent(
                        snapshot.securityId, key -> new LinkedHashMap<>());
                technicalChallengerSignalEngine.decorateDerivedScores(
                        snapshot.technicalChallengerScores, state);
            }
        }
        for (ScoreSnapshot snapshot : snapshots) {
            if (!snapshot.technicalChallengerSignals.isEmpty()) snapshot.technicalChallengerSignals.clear();
        }
    }

    /** Ranks the two quality/reversal composites within the historical industry on each date. */
    private void decorateIndustryNeutralScores(List<ScoreSnapshot> dateSnapshots) {
        for (String code : Arrays.asList(
                QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_LOW_VOL_REVERSAL_20,
                QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_QUALITY_REVERSAL_20,
                QuantTechnicalChallengerSignalEngine.BOUNDED_QUALITY_REVERSAL_20)) {
            Map<String, List<ScoreSnapshot>> byIndustry = dateSnapshots.stream()
                    .filter(item -> industrySignal(item, code) != null)
                    .collect(Collectors.groupingBy(item -> item.industryName == null
                            ? "__UNKNOWN__" : item.industryName));
            for (List<ScoreSnapshot> industrySnapshots : byIndustry.values()) {
                List<ScoreSnapshot> available = industrySnapshots.stream()
                        .sorted(Comparator.comparing(item -> industrySignal(item, code)))
                        .collect(Collectors.toList());
                int index = 0;
                while (index < available.size()) {
                    int end = index + 1;
                    BigDecimal value = industrySignal(available.get(index), code);
                    while (end < available.size()
                            && value.compareTo(industrySignal(available.get(end), code)) == 0) end++;
                    double midpointRank = (index + end - 1) / 2D;
                    int percentile = available.size() <= 1 ? 50
                            : (int) Math.round(midpointRank * 100D / (available.size() - 1));
                    for (int position = index; position < end; position++) {
                        available.get(position).technicalChallengerScores.put(code, percentile);
                    }
                    index = end;
                }
            }
        }
    }

    /** Ranks independent raw factors within the score-date industry before research-only composition. */
    private void decorateIndustryNeutralFactorScore(List<ScoreSnapshot> dateSnapshots,
                                                     String factorCode, String challengerCode) {
        Map<String, List<ScoreSnapshot>> byIndustry = dateSnapshots.stream()
                .filter(item -> item.factorScores.get(factorCode) != null)
                .collect(Collectors.groupingBy(item -> item.industryName == null
                        ? "__UNKNOWN__" : item.industryName));
        for (List<ScoreSnapshot> industrySnapshots : byIndustry.values()) {
            List<ScoreSnapshot> available = industrySnapshots.stream()
                    .sorted(Comparator.comparing(item -> item.factorScores.get(factorCode)))
                    .collect(Collectors.toList());
            int index = 0;
            while (index < available.size()) {
                int end = index + 1;
                Integer value = available.get(index).factorScores.get(factorCode);
                while (end < available.size()
                        && value.equals(available.get(end).factorScores.get(factorCode))) end++;
                double midpointRank = (index + end - 1) / 2D;
                int percentile = available.size() <= 1 ? 50
                        : (int) Math.round(midpointRank * 100D / (available.size() - 1));
                for (int position = index; position < end; position++) {
                    available.get(position).technicalChallengerScores.put(challengerCode, percentile);
                }
                index = end;
            }
        }
    }

    private BigDecimal industrySignal(ScoreSnapshot snapshot, String code) {
        if (snapshot == null) return null;
        if (QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_LOW_VOL_REVERSAL_20.equals(code)) {
            return snapshot.technicalChallengerSignals.get(QuantTechnicalChallengerSignalEngine.LOW_VOL_REVERSAL_20);
        }
        if (QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_QUALITY_REVERSAL_20.equals(code)) {
            return technicalChallengerSignalEngine.qualitySignal(snapshot.technicalChallengerSignals);
        }
        if (QuantTechnicalChallengerSignalEngine.BOUNDED_QUALITY_REVERSAL_20.equals(code)) {
            return snapshot.technicalChallengerSignals.get(
                    QuantTechnicalChallengerSignalEngine.BOUNDED_QUALITY_REVERSAL_20);
        }
        return null;
    }

    private QuantSecurityStatusHistoryCoverageVO loadContinuousStatusCoverage(FactorLayerValidationForm form) {
        if (!requiresStockCoverage(form.getSecurityType())) return null;
        try {
            return securityStatusHistoryService.coverage(continuousCoverageStartDate(form), form.getEndDate());
        } catch (RuntimeException exception) {
            log.warn("读取V10历史状态连续覆盖诊断失败，权重搜索保持冻结", exception);
            return null;
        }
    }

    private void decorateContinuousStatusCoverage(FactorLayerValidationResultVO result, String securityType,
                                                   QuantSecurityStatusHistoryCoverageVO coverage) {
        boolean required = requiresStockCoverage(securityType);
        result.setHistoricalContinuousCoverageRequired(required);
        if (!required) {
            result.setHistoricalContinuousCoverageStatus("NOT_REQUIRED");
            result.setHistoricalContinuousCoveragePartialResult(false);
            result.setHistoricalContinuousCoverageNote("当前验证范围不包含股票，不要求全市场股票历史状态连续覆盖。");
            return;
        }
        if (coverage == null) {
            result.setHistoricalContinuousCoverageStatus("UNAVAILABLE");
            result.setHistoricalContinuousCoveragePartialResult(true);
            result.setHistoricalContinuousCoverageNote("全市场历史状态连续覆盖诊断失败，按未达到门槛处理并冻结权重搜索。");
            return;
        }
        result.setHistoricalContinuousCoveragePct(coverage.getCoveragePct());
        result.setHistoricalContinuousCoverageStartDate(coverage.getStartDate());
        result.setHistoricalContinuousCoverageEndDate(coverage.getEndDate());
        result.setHistoricalContinuousCoveredStockCount(coverage.getCoveredStockCount());
        result.setHistoricalContinuousRequiredStockCount(coverage.getRequiredStockCount());
        result.setHistoricalContinuousCoveragePartialResult(Boolean.TRUE.equals(coverage.getPartialResult()));
        boolean ready = continuousCoverageReady(coverage);
        result.setHistoricalContinuousCoverageStatus(ready ? "AVAILABLE" : "PARTIAL");
        result.setHistoricalContinuousCoverageNote(ready
                ? "验证区间全市场股票历史状态完整连续覆盖已达到90%，可参与权重搜索门禁判断。"
                : "验证区间全市场股票历史状态完整连续覆盖未达到90%，或诊断只返回部分结果；权重搜索保持冻结。"
                + (coverage.getMessage() == null ? "" : " " + coverage.getMessage()));
    }

    WeightSearchGate weightSearchGate(boolean pointInTimeFinancialCoverageReady,
                                      boolean historicalFundamentalCoverageReady,
                                      BigDecimal historicalFundamentalCoveragePct, String securityType,
                                      String historicalUniverseStatus, BigDecimal observationCoveragePct,
                                      QuantSecurityStatusHistoryCoverageVO continuousCoverage,
                                      BigDecimal minimumFinancialCoveragePct) {
        boolean observationReady = "AVAILABLE".equals(historicalUniverseStatus);
        boolean continuousRequired = requiresStockCoverage(securityType);
        boolean continuousReady = !continuousRequired || continuousCoverageReady(continuousCoverage);
        boolean historicalReady = observationReady && continuousReady;
        boolean financialCoverageReady = pointInTimeFinancialCoverageReady
                && historicalFundamentalCoverageReady;
        boolean enabled = financialCoverageReady && historicalReady;
        String status = enabled ? "AVAILABLE"
                : !financialCoverageReady && !historicalReady ? "FROZEN_MULTIPLE"
                : !financialCoverageReady ? "FROZEN_FINANCIAL" : "FROZEN_HISTORY";
        String note;
        if (enabled) {
            note = continuousRequired
                    ? "股票财务覆盖、评分观察历史状态覆盖和全市场连续覆盖均达到门槛，允许在训练窗内执行有界权重搜索。"
                    : "当前品种不要求股票财务与全市场股票连续覆盖，评分观察历史状态覆盖已达到门槛，允许在训练窗内执行有界权重搜索。";
        } else {
            StringBuilder reason = new StringBuilder("多因子权重搜索已冻结：");
            if (!pointInTimeFinancialCoverageReady) {
                reason.append("截止日股票财务有效覆盖低于")
                        .append(minimumFinancialCoveragePct == null ? 70 : minimumFinancialCoveragePct)
                        .append("%；");
            }
            if (!historicalFundamentalCoverageReady) {
                reason.append("历史评分观察基本面覆盖低于")
                        .append(minimumFinancialCoveragePct == null ? 70 : minimumFinancialCoveragePct)
                        .append("%（当前")
                        .append(historicalFundamentalCoveragePct == null
                                ? BigDecimal.ZERO : historicalFundamentalCoveragePct).append("%）；");
            }
            if (!observationReady) {
                reason.append("评分观察历史状态可靠覆盖低于90%（当前")
                        .append(observationCoveragePct == null ? 0 : observationCoveragePct).append("%）；");
            }
            if (!continuousReady) {
                reason.append("验证区间全市场历史状态完整连续覆盖未达到90%或诊断不完整（当前")
                        .append(continuousCoverage == null || continuousCoverage.getCoveragePct() == null
                                ? 0 : continuousCoverage.getCoveragePct()).append("%）；");
            }
            note = reason.append("单因子诊断和当前基线参数验证仍会继续。").toString();
        }
        return new WeightSearchGate(enabled, status, note);
    }

    private BigDecimal factorCoveragePct(
            List<FactorLayerValidationResultVO.FactorScoreDistributionAuditVO> audits,
            String factorCode) {
        if (audits == null) return BigDecimal.ZERO;
        return audits.stream()
                .filter(item -> item != null && factorCode.equals(item.getFactorCode()))
                .map(FactorLayerValidationResultVO.FactorScoreDistributionAuditVO::getCoveragePct)
                .filter(item -> item != null)
                .findFirst().orElse(BigDecimal.ZERO);
    }

    private boolean requiresStockCoverage(String securityType) {
        return "STOCK".equalsIgnoreCase(securityType) || "ALL".equalsIgnoreCase(securityType);
    }

    LocalDate continuousCoverageStartDate(FactorLayerValidationForm form) {
        LocalDate fourYearStart = form.getEndDate().minusYears(4);
        return form.getStartDate().isBefore(fourYearStart) ? form.getStartDate() : fourYearStart;
    }

    private boolean continuousCoverageReady(QuantSecurityStatusHistoryCoverageVO coverage) {
        return coverage != null && !Boolean.TRUE.equals(coverage.getPartialResult())
                && coverage.getRequiredStockCount() != null && coverage.getRequiredStockCount() > 0
                && coverage.getCoveragePct() != null
                && coverage.getCoveragePct().compareTo(new BigDecimal("90")) >= 0;
    }

    private TradingCalendarContext validationTradingCalendar(List<QuantDailyQuoteEntity> quotes) {
        TreeSet<LocalDate> dates = new TreeSet<>();
        boolean officialAvailable = false;
        try {
            List<LocalDate> configured = tradeCalendarDao.selectTradingDates();
            if (configured != null && !configured.isEmpty()) {
                dates.addAll(configured);
                officialAvailable = true;
            }
        } catch (RuntimeException exception) {
            log.warn("读取市场交易日历失败，使用本次历史行情日期恢复验证日历: {}", exception.getMessage());
        }
        LocalDate latestObserved = null;
        for (QuantDailyQuoteEntity quote : quotes) {
            if (quote == null || quote.getTradeDate() == null) continue;
            dates.add(quote.getTradeDate());
            if (latestObserved == null || quote.getTradeDate().isAfter(latestObserved)) {
                latestObserved = quote.getTradeDate();
            }
        }
        if (latestObserved != null) {
            LocalDate calendarCutoff = latestObserved;
            dates.removeIf(date -> date.isAfter(calendarCutoff));
        }
        return new TradingCalendarContext(new ArrayList<>(dates),
                officialAvailable ? "OFFICIAL_WITH_QUOTE_REPAIR" : "QUOTE_RECOVERED",
                officialAvailable
                        ? "使用正式市场交易日历，并用本批真实行情日期修复可能缺口"
                        : "正式市场交易日历不可用，已从本批真实行情日期保守恢复；目标日精度存在降级风险");
    }

    LocalDate targetTradingDate(List<LocalDate> tradingDates, Map<LocalDate, Integer> tradingDateIndexes,
                                LocalDate scoreDate, Integer horizon) {
        if (tradingDates == null || tradingDateIndexes == null || scoreDate == null
                || horizon == null || horizon < 1) return null;
        Integer startIndex = tradingDateIndexes.get(scoreDate);
        if (startIndex == null || startIndex + horizon >= tradingDates.size()) return null;
        return tradingDates.get(startIndex + horizon);
    }

    BigDecimal closeAtOrBefore(NavigableMap<LocalDate, BigDecimal> closingPrices, LocalDate targetDate) {
        if (closingPrices == null || closingPrices.isEmpty() || targetDate == null) return null;
        Map.Entry<LocalDate, BigDecimal> entry = closingPrices.floorEntry(targetDate);
        return entry == null ? null : entry.getValue();
    }

    private HorizonContext buildHorizonContext(List<ScoreSnapshot> snapshots,
                                                int holdingDays,
                                                FactorLayerValidationForm form,
                                                Map<LocalDate, BigDecimal> benchmarkCloses,
                                                Map<LocalDate, BigDecimal> marketTrendMap) {
        List<ScoreSnapshot> available = snapshots.stream()
                .filter(item -> item.horizonReturns.containsKey(holdingDays))
                .collect(Collectors.toList());
        Map<LocalDate, List<ScoreSnapshot>> byDate = available.stream()
                .collect(Collectors.groupingBy(item -> item.quote.getTradeDate(),
                        LinkedHashMap::new, Collectors.toList()));
        Map<String, List<QuantCrossSectionValidationEngine.Point>> factorPoints = new LinkedHashMap<>();
        Map<String, List<QuantCrossSectionValidationEngine.Point>> fundamentalSegmentPoints = new LinkedHashMap<>();
        Map<GroupKey, List<QuantCrossSectionValidationEngine.Point>> groupPoints = new LinkedHashMap<>();
        List<QuantWalkForwardValidationEngine.Observation> walkForwardObservations = new ArrayList<>();
        List<QuantTechnicalChallengerValidationEngine.Observation> technicalChallengerObservations =
                new ArrayList<>();
        int benchmarkAvailable = 0;
        int benchmarkRequested = 0;

        for (Map.Entry<LocalDate, List<ScoreSnapshot>> dateEntry : byDate.entrySet()) {
            List<ScoreSnapshot> dateSnapshots = dateEntry.getValue();
            BigDecimal marketAverage = averageReturn(dateSnapshots, holdingDays);
            Map<String, List<ScoreSnapshot>> byIndustry = dateSnapshots.stream()
                    .collect(Collectors.groupingBy(this::industryKey));
            Map<String, BigDecimal> industryAverages = new HashMap<>();
            for (Map.Entry<String, List<ScoreSnapshot>> industryEntry : byIndustry.entrySet()) {
                if (!"行业待补齐".equals(industryEntry.getKey()) && industryEntry.getValue().size() >= 3) {
                    industryAverages.put(industryEntry.getKey(), averageReturn(industryEntry.getValue(), holdingDays));
                }
            }
            for (ScoreSnapshot snapshot : dateSnapshots) {
                HorizonReturn horizonReturn = snapshot.horizonReturns.get(holdingDays);
                BigDecimal industryAverage = industryAverages.get(industryKey(snapshot));
                BigDecimal industryExcess = industryAverage == null ? null
                        : horizonReturn.value.subtract(industryAverage);
                benchmarkRequested++;
                BigDecimal benchmarkReturn = benchmarkReturn(
                        benchmarkCloses, snapshot.quote.getTradeDate(), horizonReturn.futureDate);
                BigDecimal benchmarkExcess = null;
                if (benchmarkReturn != null) {
                    benchmarkAvailable++;
                    benchmarkExcess = horizonReturn.value.subtract(benchmarkReturn);
                }
                BigDecimal marketExcess = marketAverage == null ? horizonReturn.value
                        : horizonReturn.value.subtract(marketAverage);
                boolean stock = snapshot.security == null
                        || "STOCK".equalsIgnoreCase(snapshot.security.getSecurityType());
                BigDecimal relative = stock && industryExcess != null
                        ? industryExcess : benchmarkExcess != null ? benchmarkExcess : marketExcess;
                walkForwardObservations.add(new QuantWalkForwardValidationEngine.Observation(
                        snapshot.quote.getTradeDate(), snapshot.securityId, industryKey(snapshot), stock,
                        snapshot.factorScores.getOrDefault("TOTAL", 0), snapshot.factorScores,
                        snapshot.factorMaxScores, horizonReturn.value, relative, industryExcess, benchmarkExcess));
                technicalChallengerObservations.add(new QuantTechnicalChallengerValidationEngine.Observation(
                        snapshot.quote.getTradeDate(), snapshot.securityId, industryKey(snapshot), stock,
                        snapshot.factorScores.get("TOTAL"),
                        snapshot.technicalChallengerScores,
                        marketRegime(marketTrendMap.get(snapshot.quote.getTradeDate())),
                        horizonReturn.value, relative, industryExcess, benchmarkExcess));
                for (Map.Entry<String, Integer> factor : snapshot.factorScores.entrySet()) {
                    QuantCrossSectionValidationEngine.Point point = new QuantCrossSectionValidationEngine.Point(
                            snapshot.quote.getTradeDate(), snapshot.securityId, industryKey(snapshot), stock, factor.getValue(),
                            horizonReturn.value, relative, industryExcess, benchmarkExcess);
                    factorPoints.computeIfAbsent(factor.getKey(), key -> new ArrayList<>()).add(point);
                    if ("FUNDAMENTAL".equals(factor.getKey())) {
                        String segmentCode = fundamentalSegmentCode(snapshot.fundamentalModelCode);
                        if (segmentCode != null) {
                            fundamentalSegmentPoints.computeIfAbsent(segmentCode, key -> new ArrayList<>()).add(point);
                        }
                    }
                    collectGroupPoints(groupPoints, snapshot, point,
                            marketEnvironment(marketTrendMap.get(snapshot.quote.getTradeDate())),
                            factor.getKey());
                }
            }
        }

        List<FactorLayerValidationResultVO.FactorLayerItemVO> factors = new ArrayList<>();
        for (Map.Entry<String, List<QuantCrossSectionValidationEngine.Point>> entry : factorPoints.entrySet()) {
            FactorLayerValidationResultVO.FactorLayerItemVO item = crossSectionEngine.evaluate(
                    entry.getKey(), factorName(entry.getKey()), entry.getValue(),
                    form.getLayerCount(), MIN_DAILY_CROSS_SECTION, form.getRoundTripCostRate());
            item.setReturnMetricName(returnMetricName(form.getSecurityType()));
            if (item.getObservationCount() != null && item.getObservationCount() > 0) factors.add(item);
        }
        factors.sort(Comparator.comparingInt(item -> factorOrder(item.getFactorCode())));
        List<FactorLayerValidationResultVO.FactorLayerItemVO> fundamentalSegments = new ArrayList<>();
        for (Map.Entry<String, List<QuantCrossSectionValidationEngine.Point>> entry
                : fundamentalSegmentPoints.entrySet()) {
            FactorLayerValidationResultVO.FactorLayerItemVO item = crossSectionEngine.evaluate(
                    entry.getKey(), factorName(entry.getKey()), entry.getValue(),
                    form.getLayerCount(), MIN_DAILY_CROSS_SECTION, form.getRoundTripCostRate());
            item.setReturnMetricName(returnMetricName(form.getSecurityType()));
            if (item.getObservationCount() != null && item.getObservationCount() > 0) {
                fundamentalSegments.add(item);
            }
        }
        fundamentalSegments.sort(Comparator.comparing(
                FactorLayerValidationResultVO.FactorLayerItemVO::getFactorCode));
        BigDecimal coverage = benchmarkRequested == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(benchmarkAvailable * 100.0 / benchmarkRequested)
                .setScale(2, RoundingMode.HALF_UP);
        String status = benchmarkAvailable == 0 ? "MISSING"
                : coverage.compareTo(new BigDecimal("80")) >= 0 ? "AVAILABLE" : "PARTIAL";
        String note = "AVAILABLE".equals(status)
                ? "真实指数日K覆盖充足，已计算" + form.getBenchmarkCode() + "超额收益"
                : "PARTIAL".equals(status)
                ? "真实指数日K仅覆盖" + coverage + "%观察值，缺失部分回退同日样本均值"
                : "未取得真实指数日K，宽基超额收益回退为同日样本均值，不伪造指数收益";
        return new HorizonContext(holdingDays, form.getBenchmarkCode(), factors, fundamentalSegments,
                groupPoints, walkForwardObservations, technicalChallengerObservations, status, note, coverage);
    }

    private FactorLayerValidationResultVO.HorizonValidationVO toHorizonVO(HorizonContext context) {
        FactorLayerValidationResultVO.HorizonValidationVO vo = new FactorLayerValidationResultVO.HorizonValidationVO();
        vo.setHoldingDays(context.holdingDays);
        vo.setBenchmarkCode(context.benchmarkCode);
        vo.setBenchmarkStatus(context.benchmarkStatus);
        vo.setBenchmarkCoveragePct(context.benchmarkCoveragePct);
        vo.setReturnMetricName(context.factorItems.isEmpty() ? null : context.factorItems.get(0).getReturnMetricName());
        vo.setFactors(context.factorItems);
        vo.setFundamentalSegmentValidations(context.fundamentalSegmentValidations);
        FactorLayerValidationResultVO.FactorLayerItemVO total = findFactor(context.factorItems, "TOTAL");
        vo.setObservationCount(total == null ? 0 : total.getObservationCount());
        vo.setValidDateCount(total == null ? 0 : total.getValidDateCount());
        if (total != null) {
            vo.setTopKCount(total.getTopKCount());
            vo.setTopKValidDateCount(total.getTopKValidDateCount());
            vo.setTopKGrossReturnPct(total.getTopKGrossReturnPct());
            vo.setTopKNetReturnPct(total.getTopKNetReturnPct());
            vo.setTopKTurnoverPct(total.getTopKTurnoverPct());
            vo.setTopKTransactionCostPct(total.getTopKTransactionCostPct());
        }
        vo.setConclusion(total == null ? "无有效样本" : total.getConclusion());
        return vo;
    }

    private Map<LocalDate, BigDecimal> loadBenchmark(String code) {
        try {
            IndexTrendVO trend = indexClient.getIndexDailyHistory(code, 2000);
            if (trend == null || trend.getPoints() == null) return Collections.emptyMap();
            Map<LocalDate, BigDecimal> result = new HashMap<>();
            for (IndexTrendPointVO point : trend.getPoints()) {
                if (point.getTime() == null || point.getTime().length() < 10 || point.getClosePrice() == null) continue;
                result.put(LocalDate.parse(point.getTime().substring(0, 10)), point.getClosePrice());
            }
            return result;
        } catch (RuntimeException exception) {
            log.warn("因子横截面验证读取宽基{}失败，回退同日样本均值: {}", code, exception.getMessage());
            return Collections.emptyMap();
        }
    }

    private BigDecimal benchmarkReturn(Map<LocalDate, BigDecimal> closes, LocalDate start, LocalDate end) {
        if (closes == null || closes.isEmpty() || start == null || end == null) return null;
        return forwardReturn(closes.get(start), closes.get(end));
    }

    private BigDecimal averageReturn(List<ScoreSnapshot> snapshots, int holdingDays) {
        BigDecimal total = BigDecimal.ZERO;
        int count = 0;
        for (ScoreSnapshot snapshot : snapshots) {
            HorizonReturn value = snapshot.horizonReturns.get(holdingDays);
            if (value == null) continue;
            total = total.add(value.value);
            count++;
        }
        return count == 0 ? null : total.divide(BigDecimal.valueOf(count), 8, RoundingMode.HALF_UP);
    }

    private String industryKey(ScoreSnapshot snapshot) {
        return snapshot == null ? "行业待补齐" : trimToDefault(snapshot.industryName, "行业待补齐");
    }

    List<QuantDailyQuoteEntity> loadValidationQuotes(List<Long> securityIds, LocalDate startDate,
                                                     LocalDate endDate, String adjustType) {
        if (securityIds == null || securityIds.isEmpty()) return Collections.emptyList();
        List<QuantDailyQuoteEntity> rows = new ArrayList<>();
        int batchCount = (securityIds.size() + VALIDATION_QUERY_BATCH_SIZE - 1) / VALIDATION_QUERY_BATCH_SIZE;
        for (int from = 0; from < securityIds.size(); from += VALIDATION_QUERY_BATCH_SIZE) {
            int to = Math.min(securityIds.size(), from + VALIDATION_QUERY_BATCH_SIZE);
            try {
                List<QuantDailyQuoteEntity> batch = quantDailyQuoteDao.selectBySecurityIdsAndDateRange(
                        securityIds.subList(from, to), startDate, endDate, adjustType);
                if (batch != null) rows.addAll(batch);
            } catch (RuntimeException exception) {
                int batchNumber = from / VALIDATION_QUERY_BATCH_SIZE + 1;
                log.warn("load validation quotes batch {}/{} failed; partial quote samples are discarded",
                        batchNumber, batchCount, exception);
                throw new ValidationQuoteLoadException("验证日K加载失败（第" + batchNumber + "/" + batchCount
                        + "批，标的" + (from + 1) + "-" + to + "）：" + rootCauseMessage(exception), exception);
            }
        }
        return rows;
    }

    private String rootCauseMessage(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null && current.getCause() != current) current = current.getCause();
        String message = current.getMessage();
        return message == null || message.trim().isEmpty()
                ? current.getClass().getSimpleName() : message.trim();
    }

    static class ValidationQuoteLoadException extends RuntimeException {
        ValidationQuoteLoadException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    Map<Long, List<QuantSecurityIndustryHistoryEntity>> loadIndustryHistories(
            List<Long> securityIds, LocalDate startDate, LocalDate endDate) {
        if (industryHistoryDao == null || securityIds == null || securityIds.isEmpty()) return Collections.emptyMap();
        List<QuantSecurityIndustryHistoryEntity> rows = new ArrayList<>();
        for (int from = 0; from < securityIds.size(); from += VALIDATION_METADATA_QUERY_BATCH_SIZE) {
            int to = Math.min(securityIds.size(), from + VALIDATION_METADATA_QUERY_BATCH_SIZE);
            try {
                List<QuantSecurityIndustryHistoryEntity> batch = industryHistoryDao.selectEffectiveRange(
                        securityIds.subList(from, to), startDate, endDate);
                if (batch != null) rows.addAll(batch);
            } catch (Exception exception) {
                log.warn("load point-in-time industry history batch failed, remaining securities fall back to unknown industry", exception);
                break;
            }
        }
        return rows.stream().filter(item -> item != null && item.getSecurityId() != null)
                .collect(Collectors.groupingBy(QuantSecurityIndustryHistoryEntity::getSecurityId,
                        LinkedHashMap::new, Collectors.toList()));
    }

    String resolveIndustryName(QuantSecurityEntity security, LocalDate scoreDate,
                               List<QuantSecurityIndustryHistoryEntity> histories) {
        if (security != null && !"STOCK".equalsIgnoreCase(security.getSecurityType())) {
            return trimToDefault(security.getIndustryName(), "行业待补齐");
        }
        if (scoreDate == null || histories == null) return "行业待补齐";
        QuantSecurityIndustryHistoryEntity selected = null;
        for (QuantSecurityIndustryHistoryEntity item : histories) {
            if (item == null || !Boolean.TRUE.equals(item.getReliableFlag())
                    || item.getEffectiveStartDate() == null || item.getEffectiveStartDate().isAfter(scoreDate)
                    || item.getEffectiveEndDate() != null && item.getEffectiveEndDate().isBefore(scoreDate)
                    || item.getIndustryName() == null || item.getIndustryName().trim().isEmpty()) continue;
            if (selected == null || item.getEffectiveStartDate().isAfter(selected.getEffectiveStartDate())) {
                selected = item;
            }
        }
        return selected == null ? "行业待补齐" : selected.getIndustryName().trim();
    }

    private Map<Long, Map<LocalDate, QuantSecurityMarketCapSnapshotEntity>> loadMarketCapSnapshots(
            List<Long> securityIds, LocalDate startDate, LocalDate endDate) {
        if (securityIds == null || securityIds.isEmpty() || startDate == null || endDate == null) {
            return Collections.emptyMap();
        }
        List<QuantSecurityMarketCapSnapshotEntity> rows = new ArrayList<>();
        for (int from = 0; from < securityIds.size(); from += VALIDATION_METADATA_QUERY_BATCH_SIZE) {
            int to = Math.min(securityIds.size(), from + VALIDATION_METADATA_QUERY_BATCH_SIZE);
            try {
                List<QuantSecurityMarketCapSnapshotEntity> batch = marketCapSnapshotDao.selectRange(
                        securityIds.subList(from, to), startDate, endDate);
                if (batch != null) rows.addAll(batch);
            } catch (Exception exception) {
                // SQL upgrade is intentionally manual. Missing table must degrade to "market cap unknown"
                // instead of blocking existing validation runs or falling back to today's market value.
                log.warn("load point-in-time market cap snapshot failed; market-cap groups stay unknown", exception);
                return Collections.emptyMap();
            }
        }
        return rows.stream()
                .filter(item -> item != null && item.getSecurityId() != null && item.getTradeDate() != null)
                .collect(Collectors.groupingBy(QuantSecurityMarketCapSnapshotEntity::getSecurityId,
                        LinkedHashMap::new,
                        Collectors.toMap(QuantSecurityMarketCapSnapshotEntity::getTradeDate, item -> item,
                                (left, right) -> right, TreeMap::new)));
    }

    QuantSecurityMarketCapSnapshotEntity resolveMarketCap(
            LocalDate scoreDate, Map<LocalDate, QuantSecurityMarketCapSnapshotEntity> snapshots) {
        if (scoreDate == null || snapshots == null) return null;
        QuantSecurityMarketCapSnapshotEntity item = snapshots.get(scoreDate);
        if (item == null || !Boolean.TRUE.equals(item.getReliableFlag())
                || !"RAW".equalsIgnoreCase(trimToDefault(item.getPriceBasis(), ""))
                || item.getShareEffectiveDate() == null || item.getShareEffectiveDate().isAfter(scoreDate)
                || item.getFloatMarketValue() == null || item.getFloatMarketValue().signum() <= 0) {
            return null;
        }
        return item;
    }

    private String returnMetricName(String securityType) {
        if ("STOCK".equalsIgnoreCase(securityType)) return "行业相对收益（行业不足时回退宽基）";
        if ("ALL".equalsIgnoreCase(securityType)) return "股票行业相对收益 / 其他标的宽基超额收益";
        return "宽基超额收益（宽基缺失时回退样本均值）";
    }

    private int factorOrder(String code) {
        List<String> order = Arrays.asList("TOTAL", "TREND", "MOMENTUM", "VOLUME", "RISK", "STABILITY", "FUNDAMENTAL");
        int index = order.indexOf(code);
        return index < 0 ? 99 : index;
    }

    private void collectGroupPoints(Map<GroupKey, List<QuantCrossSectionValidationEngine.Point>> target,
                                    ScoreSnapshot snapshot,
                                    QuantCrossSectionValidationEngine.Point point,
                                    String marketEnvironment,
                                    String factorCode) {
        if (snapshot == null || snapshot.security == null) return;
        String factorName = factorName(factorCode);
        String env = trimToDefault(marketEnvironment, "行情环境待判断");
        addGroupPoint(target, new GroupKey(factorCode, factorName,
                "MARKET_ENV", "市场环境", env, env), point);
        String industry = industryKey(snapshot);
        addGroupPoint(target, new GroupKey(factorCode, factorName,
                "INDUSTRY", "行业", industry, industry), point);
        String style = trimToDefault(snapshot.security.getStyleTag(), "UNKNOWN_STYLE");
        addGroupPoint(target, new GroupKey(factorCode, factorName,
                "STYLE", "风格", style, styleName(style)), point);
        String liquidity = liquidityBucketCode(snapshot.quote.getAmount());
        addGroupPoint(target, new GroupKey(factorCode, factorName,
                "LIQUIDITY", "成交额流动性", liquidity, liquidityBucketName(liquidity)), point);
        BigDecimal floatMarketValue = snapshot.marketCap == null
                ? null : snapshot.marketCap.getFloatMarketValue();
        String marketCap = marketCapBucketCode(floatMarketValue);
        addGroupPoint(target, new GroupKey(factorCode, factorName,
                "MARKET_CAP", "评分日流通市值", marketCap, marketCapBucketName(marketCap)), point);
        String securityType = trimToDefault(snapshot.security.getSecurityType(), "UNKNOWN").toUpperCase();
        addGroupPoint(target, new GroupKey(factorCode, factorName,
                "SECURITY_TYPE", "标的类型", securityType, securityTypeName(securityType)), point);
    }

    private void addGroupPoint(Map<GroupKey, List<QuantCrossSectionValidationEngine.Point>> target,
                               GroupKey key, QuantCrossSectionValidationEngine.Point point) {
        target.computeIfAbsent(key, ignored -> new ArrayList<>()).add(point);
    }

    List<FactorLayerValidationResultVO.GroupStabilityVO> buildGroupStabilitiesFromPoints(
            Map<GroupKey, List<QuantCrossSectionValidationEngine.Point>> groupMap, int layerCount) {
        List<FactorLayerValidationResultVO.GroupStabilityVO> result = new ArrayList<>();
        for (Map.Entry<GroupKey, List<QuantCrossSectionValidationEngine.Point>> entry : groupMap.entrySet()) {
            FactorLayerValidationResultVO.FactorLayerItemVO item = crossSectionEngine.evaluate(
                    entry.getKey().factorCode, entry.getKey().factorName,
                    entry.getValue(), layerCount, layerCount);
            if (item.getObservationCount() == null || item.getObservationCount() <= 0) continue;
            FactorLayerValidationResultVO.GroupStabilityVO vo = new FactorLayerValidationResultVO.GroupStabilityVO();
            vo.setFactorCode(entry.getKey().factorCode);
            vo.setFactorName(entry.getKey().factorName);
            vo.setDimensionType(entry.getKey().dimensionType);
            vo.setDimensionName(entry.getKey().dimensionName);
            vo.setGroupCode(entry.getKey().groupCode);
            vo.setGroupName(entry.getKey().groupName);
            vo.setObservationCount(item.getObservationCount());
            vo.setTopLayerReturnPct(item.getTopLayerReturnPct());
            vo.setBottomLayerReturnPct(item.getBottomLayerReturnPct());
            vo.setSpreadPct(item.getSpreadPct());
            vo.setConclusion(item.getConclusion());
            result.add(vo);
        }
        result.sort(Comparator.comparingInt((FactorLayerValidationResultVO.GroupStabilityVO item) ->
                        factorOrder(item.getFactorCode()))
                .thenComparing(item -> dimensionOrder(item.getDimensionType()))
                .thenComparing(item -> item.getObservationCount() == null ? 0 : -item.getObservationCount()));
        Map<String, Integer> groupCounts = new HashMap<>();
        List<FactorLayerValidationResultVO.GroupStabilityVO> limited = new ArrayList<>();
        for (FactorLayerValidationResultVO.GroupStabilityVO item : result) {
            String key = item.getFactorCode() + "|" + item.getDimensionType();
            int count = groupCounts.getOrDefault(key, 0);
            int limit = "INDUSTRY".equals(item.getDimensionType()) ? 8 : 6;
            if (count >= limit) continue;
            groupCounts.put(key, count + 1);
            limited.add(item);
        }
        return limited;
    }
    private int dimensionOrder(String type) {
        if ("MARKET_ENV".equals(type)) return 1;
        if ("INDUSTRY".equals(type)) return 2;
        if ("STYLE".equals(type)) return 3;
        if ("MARKET_CAP".equals(type)) return 4;
        if ("LIQUIDITY".equals(type)) return 5;
        if ("SECURITY_TYPE".equals(type)) return 6;
        return 9;
    }

    private Map<LocalDate, BigDecimal> buildMarketTrendMap(Map<Long, List<QuantDailyQuoteEntity>> quoteMap, int lookback) {
        Map<LocalDate, List<BigDecimal>> dateReturns = new HashMap<>();
        if (quoteMap == null || quoteMap.isEmpty()) return new HashMap<>();
        for (List<QuantDailyQuoteEntity> securityQuotes : quoteMap.values()) {
            if (securityQuotes == null || securityQuotes.size() <= lookback) continue;
            securityQuotes.sort(Comparator.comparing(QuantDailyQuoteEntity::getTradeDate));
            for (int i = lookback; i < securityQuotes.size(); i++) {
                QuantDailyQuoteEntity current = securityQuotes.get(i);
                QuantDailyQuoteEntity previous = securityQuotes.get(i - lookback);
                BigDecimal value = forwardReturn(previous.getClosePrice(), current.getClosePrice());
                if (current.getTradeDate() == null || value == null) continue;
                dateReturns.computeIfAbsent(current.getTradeDate(), key -> new ArrayList<>()).add(value);
            }
        }
        Map<LocalDate, BigDecimal> result = new HashMap<>();
        for (Map.Entry<LocalDate, List<BigDecimal>> entry : dateReturns.entrySet()) {
            if (entry.getValue().size() < 20) continue;
            BigDecimal sum = BigDecimal.ZERO;
            for (BigDecimal value : entry.getValue()) sum = sum.add(value);
            result.put(entry.getKey(), sum.divide(BigDecimal.valueOf(entry.getValue().size()), 6, RoundingMode.HALF_UP));
        }
        return result;
    }

    private String marketEnvironment(BigDecimal averageReturn20) {
        if (averageReturn20 == null) return "行情环境待判断";
        if (averageReturn20.compareTo(new BigDecimal("0.03")) >= 0) return "上涨环境";
        if (averageReturn20.compareTo(new BigDecimal("-0.03")) <= 0) return "下跌环境";
        return "震荡环境";
    }

    private String marketRegime(BigDecimal averageReturn20) {
        if (averageReturn20 == null) return "SIDEWAYS";
        if (averageReturn20.compareTo(new BigDecimal("0.03")) >= 0) return "BULL";
        if (averageReturn20.compareTo(new BigDecimal("-0.03")) <= 0) return "BEAR";
        return "SIDEWAYS";
    }
    private FactorLayerValidationForm normalize(FactorLayerValidationForm form) {
        FactorLayerValidationForm normalized = form == null ? new FactorLayerValidationForm() : form;
        normalized.setSecurityType(normalizeSecurityType(normalized.getSecurityType()));
        if (normalized.getAdjustType() == null || normalized.getAdjustType().trim().isEmpty()) normalized.setAdjustType("forward");
        if (normalized.getLayerCount() == null) normalized.setLayerCount(5);
        if (normalized.getHoldingDays() == null) normalized.setHoldingDays(5);
        if (normalized.getSampleLimit() == null) normalized.setSampleLimit(200);
        if (normalized.getSensitivityEnabled() == null) normalized.setSensitivityEnabled(true);
        if (normalized.getSensitivityStep() == null) normalized.setSensitivityStep(2);
        if (normalized.getWalkForwardEnabled() == null) normalized.setWalkForwardEnabled(true);
        if (normalized.getWalkForwardTrainingDays() == null) normalized.setWalkForwardTrainingDays(504);
        if (normalized.getWalkForwardValidationDays() == null) normalized.setWalkForwardValidationDays(63);
        if (normalized.getWalkForwardStepDays() == null) normalized.setWalkForwardStepDays(21);
        if (normalized.getWalkForwardMaxWindows() == null) normalized.setWalkForwardMaxWindows(12);
        if (normalized.getWalkForwardWeightStep() == null) normalized.setWalkForwardWeightStep(2);
        if (normalized.getRoundTripCostRate() == null) {
            normalized.setRoundTripCostRate(QuantTradingCostDefaults.PROPORTIONAL_ROUND_TRIP_RATE);
        }
        normalized.setLayerCount(Math.max(3, Math.min(10, normalized.getLayerCount())));
        normalized.setHoldingDays(Math.max(1, Math.min(60, normalized.getHoldingDays())));
        Set<Integer> horizons = new LinkedHashSet<>();
        if (normalized.getHorizons() != null) {
            for (Integer horizon : normalized.getHorizons()) {
                if (horizon != null) horizons.add(Math.max(1, Math.min(60, horizon)));
            }
        }
        horizons.add(normalized.getHoldingDays());
        if (horizons.isEmpty()) horizons.addAll(Arrays.asList(5, 10, 20));
        normalized.setHorizons(horizons.stream().sorted().collect(Collectors.toList()));
        if (normalized.getBenchmarkCode() == null || normalized.getBenchmarkCode().trim().isEmpty()) {
            normalized.setBenchmarkCode("000300.SH");
        } else {
            normalized.setBenchmarkCode(normalized.getBenchmarkCode().trim().toUpperCase());
        }
        normalized.setSampleLimit(Math.max(20, Math.min(1000, normalized.getSampleLimit())));
        normalized.setSensitivityStep(Math.max(1, Math.min(10, normalized.getSensitivityStep())));
        normalized.setWalkForwardTrainingDays(Math.max(126, Math.min(1260, normalized.getWalkForwardTrainingDays())));
        normalized.setWalkForwardValidationDays(Math.max(21, Math.min(252, normalized.getWalkForwardValidationDays())));
        normalized.setWalkForwardStepDays(Math.max(5, Math.min(126, normalized.getWalkForwardStepDays())));
        normalized.setWalkForwardMaxWindows(Math.max(1, Math.min(24, normalized.getWalkForwardMaxWindows())));
        normalized.setWalkForwardWeightStep(Math.max(1, Math.min(5, normalized.getWalkForwardWeightStep())));
        if (normalized.getRoundTripCostRate().signum() < 0) normalized.setRoundTripCostRate(BigDecimal.ZERO);
        if (normalized.getRoundTripCostRate().compareTo(new BigDecimal("0.05")) > 0) {
            normalized.setRoundTripCostRate(new BigDecimal("0.05"));
        }
        int maxHorizon = normalized.getHorizons().stream().mapToInt(Integer::intValue).max()
                .orElse(normalized.getHoldingDays());
        if (normalized.getEndDate() == null) normalized.setEndDate(LocalDate.now().minusDays(maxHorizon + 1));
        if (normalized.getStartDate() == null) normalized.setStartDate(normalized.getEndDate().minusYears(4));
        if (normalized.getStartDate().isAfter(normalized.getEndDate())) {
            LocalDate start = normalized.getEndDate();
            normalized.setEndDate(normalized.getStartDate());
            normalized.setStartDate(start);
        }
        return normalized;
    }

    /** 返回不晚于 requested 的最后一个市场交易日。 */
    LocalDate floorTradingDate(List<LocalDate> tradingDates, LocalDate requested) {
        if (tradingDates == null || tradingDates.isEmpty() || requested == null) return null;
        LocalDate result = null;
        for (LocalDate date : tradingDates) {
            if (date != null && !date.isAfter(requested) && (result == null || date.isAfter(result))) {
                result = date;
            }
        }
        return result;
    }

    private String normalizeSecurityType(String securityType) {
        if (securityType == null || securityType.trim().isEmpty()) return "STOCK";
        String normalized = securityType.trim().toUpperCase();
        if ("STOCK".equals(normalized) || "ETF".equals(normalized) || "CONVERTIBLE_BOND".equals(normalized) || "ALL".equals(normalized)) {
            return normalized;
        }
        return "STOCK";
    }
    private List<QuantSecurityEntity> sample(List<QuantSecurityEntity> universe, int limit) {
        if (universe.size() <= limit) return universe;
        List<QuantSecurityEntity> sampled = new ArrayList<>(limit);
        double step = (double) universe.size() / limit;
        for (int i = 0; i < limit; i++) {
            sampled.add(universe.get(Math.min(universe.size() - 1, (int) Math.floor(i * step))));
        }
        return sampled;
    }

    private BigDecimal forwardReturn(BigDecimal close, BigDecimal futureClose) {
        if (close == null || close.signum() <= 0 || futureClose == null || futureClose.signum() < 0) return null;
        return futureClose.divide(close, 8, RoundingMode.HALF_UP).subtract(BigDecimal.ONE);
    }

    private List<FactorLayerValidationResultVO.ParameterSensitivityVO> buildParameterSensitivities(FactorLayerValidationForm base,
                                                                                                     List<ScoreSnapshot> snapshots,
                                                                                                     Map<LocalDate, BigDecimal> benchmarkCloses) {
        if (!Boolean.TRUE.equals(base.getSensitivityEnabled())) return Collections.emptyList();
        Map<String, SensitivityScenario> scenarioMap = new LinkedHashMap<>();
        addSensitivityScenario(scenarioMap, new SensitivityScenario("BASE", "当前口径", base.getHoldingDays(), base.getLayerCount(), base.getSampleLimit()));
        int step = Math.max(1, Math.min(10, base.getSensitivityStep() == null ? 2 : base.getSensitivityStep()));
        addSensitivityScenario(scenarioMap, new SensitivityScenario("HOLDING_DOWN", "持有天数-" + step, Math.max(1, base.getHoldingDays() - step), base.getLayerCount(), base.getSampleLimit()));
        addSensitivityScenario(scenarioMap, new SensitivityScenario("HOLDING_UP", "持有天数+" + step, Math.min(60, base.getHoldingDays() + step), base.getLayerCount(), base.getSampleLimit()));
        addSensitivityScenario(scenarioMap, new SensitivityScenario("LAYER_DOWN", "分层数-1", base.getHoldingDays(), Math.max(3, base.getLayerCount() - 1), base.getSampleLimit()));
        addSensitivityScenario(scenarioMap, new SensitivityScenario("LAYER_UP", "分层数+1", base.getHoldingDays(), Math.min(10, base.getLayerCount() + 1), base.getSampleLimit()));
        int reducedSampleLimit = Math.max(20, (int) Math.floor(base.getSampleLimit() * 0.8));
        addSensitivityScenario(scenarioMap, new SensitivityScenario("SAMPLE_DOWN", "样本缩小20%", base.getHoldingDays(), base.getLayerCount(), reducedSampleLimit));

        List<FactorLayerValidationResultVO.ParameterSensitivityVO> result = new ArrayList<>();
        BigDecimal baseSpread = null;
        for (SensitivityScenario scenario : scenarioMap.values()) {
            FactorLayerValidationResultVO.FactorLayerItemVO item = buildSensitivityTotalItem(
                    base, scenario, snapshots, benchmarkCloses);
            BigDecimal effectiveSpread = sensitivitySpread(item);
            FactorLayerValidationResultVO.ParameterSensitivityVO vo = new FactorLayerValidationResultVO.ParameterSensitivityVO();
            vo.setScenarioCode(scenario.code);
            vo.setScenarioName(scenario.name);
            vo.setHoldingDays(scenario.holdingDays);
            vo.setLayerCount(scenario.layerCount);
            vo.setSampleLimit(scenario.sampleLimit);
            vo.setObservationCount(item.getObservationCount());
            vo.setSpreadPct(effectiveSpread);
            if ("BASE".equals(scenario.code)) {
                baseSpread = effectiveSpread;
                vo.setDeltaFromBasePct(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
                vo.setStableFlag(item.getObservationCount() != null && item.getObservationCount() >= MIN_OBSERVATIONS
                        && effectiveSpread != null);
                vo.setConclusion(vo.getStableFlag() ? "当前验证口径" : "当前口径样本不足，仅观察");
            } else {
                vo.setDeltaFromBasePct(delta(effectiveSpread, baseSpread));
                vo.setStableFlag(stableSensitivity(baseSpread, effectiveSpread, item.getObservationCount()));
                vo.setConclusion(sensitivityConclusion(baseSpread, effectiveSpread,
                        item.getObservationCount(), vo.getDeltaFromBasePct()));
            }
            result.add(vo);
        }
        return result;
    }

    private void addSensitivityScenario(Map<String, SensitivityScenario> scenarioMap, SensitivityScenario scenario) {
        String key = scenario.holdingDays + "_" + scenario.layerCount + "_" + scenario.sampleLimit;
        if (!scenarioMap.containsKey(key)) scenarioMap.put(key, scenario);
    }

    private FactorLayerValidationResultVO.FactorLayerItemVO buildSensitivityTotalItem(FactorLayerValidationForm base,
                                                                                       SensitivityScenario scenario,
                                                                                       List<ScoreSnapshot> snapshots,
                                                                                       Map<LocalDate, BigDecimal> benchmarkCloses) {
        FactorLayerValidationForm scenarioForm = new FactorLayerValidationForm();
        scenarioForm.setSecurityType(base.getSecurityType());
        scenarioForm.setBenchmarkCode(base.getBenchmarkCode());
        scenarioForm.setLayerCount(scenario.layerCount);
        scenarioForm.setRoundTripCostRate(base.getRoundTripCostRate());
        HorizonContext context = buildHorizonContext(sensitivitySnapshots(snapshots, scenario.sampleLimit),
                scenario.holdingDays, scenarioForm, benchmarkCloses, Collections.emptyMap());
        FactorLayerValidationResultVO.FactorLayerItemVO total = findFactor(context.factorItems, "TOTAL");
        if (total != null) return total;
        return crossSectionEngine.evaluate("TOTAL", factorName("TOTAL"), Collections.emptyList(),
                scenario.layerCount, MIN_DAILY_CROSS_SECTION, base.getRoundTripCostRate());
    }

    private List<ScoreSnapshot> sensitivitySnapshots(List<ScoreSnapshot> snapshots, int sampleLimit) {
        if (snapshots == null || snapshots.isEmpty()) return Collections.emptyList();
        List<Long> securityIds = snapshots.stream().map(item -> item.securityId).filter(item -> item != null)
                .distinct().collect(Collectors.toList());
        int safeLimit = Math.max(1, Math.min(sampleLimit, securityIds.size()));
        if (securityIds.size() <= safeLimit) return snapshots;
        Set<Long> selected = new LinkedHashSet<>();
        double step = (double) securityIds.size() / safeLimit;
        for (int index = 0; index < safeLimit; index++) {
            selected.add(securityIds.get(Math.min(securityIds.size() - 1,
                    (int) Math.floor(index * step))));
        }
        return snapshots.stream().filter(item -> selected.contains(item.securityId)).collect(Collectors.toList());
    }

    List<Integer> scoreHorizonDays(FactorLayerValidationForm form) {
        Set<Integer> result = new LinkedHashSet<>();
        if (form.getHorizons() != null) result.addAll(form.getHorizons());
        result.add(form.getHoldingDays());
        if (Boolean.TRUE.equals(form.getSensitivityEnabled())) {
            int step = Math.max(1, Math.min(10,
                    form.getSensitivityStep() == null ? 2 : form.getSensitivityStep()));
            result.add(Math.max(1, form.getHoldingDays() - step));
            result.add(Math.min(60, form.getHoldingDays() + step));
        }
        return result.stream().sorted().collect(Collectors.toList());
    }

    BigDecimal sensitivitySpread(FactorLayerValidationResultVO.FactorLayerItemVO item) {
        if (item == null) return null;
        return item.getNetSpreadPct() == null ? item.getSpreadPct() : item.getNetSpreadPct();
    }

    private BigDecimal delta(BigDecimal value, BigDecimal base) {
        if (value == null || base == null) return null;
        return value.subtract(base).setScale(2, RoundingMode.HALF_UP);
    }

    private boolean stableSensitivity(BigDecimal baseSpread, BigDecimal scenarioSpread, Integer observationCount) {
        if (observationCount == null || observationCount < MIN_OBSERVATIONS || baseSpread == null || scenarioSpread == null) return false;
        if (baseSpread.compareTo(BigDecimal.ZERO) > 0 && scenarioSpread.compareTo(BigDecimal.ZERO) <= 0) return false;
        if (baseSpread.compareTo(BigDecimal.ZERO) <= 0 && scenarioSpread.compareTo(BigDecimal.ZERO) > 0) return false;
        return scenarioSpread.subtract(baseSpread).abs().compareTo(new BigDecimal("2.00")) <= 0;
    }

    private String sensitivityConclusion(BigDecimal baseSpread, BigDecimal scenarioSpread, Integer observationCount, BigDecimal delta) {
        if (observationCount == null || observationCount < MIN_OBSERVATIONS) return "扰动后样本不足，仅观察";
        if (baseSpread == null || scenarioSpread == null) return "缺少高低分组差，不能判断";
        if (baseSpread.compareTo(BigDecimal.ZERO) > 0 && scenarioSpread.compareTo(BigDecimal.ZERO) <= 0) return "扰动后方向反转，存在敏感性风险";
        if (baseSpread.compareTo(BigDecimal.ZERO) <= 0 && scenarioSpread.compareTo(BigDecimal.ZERO) > 0) return "仅扰动后转正，当前口径不稳";
        if (delta != null && delta.abs().compareTo(new BigDecimal("2.00")) > 0) return "扰动后收益差变化较大，建议继续验证";
        return "方向一致，局部参数较稳定";
    }
    List<FactorLayerValidationResultVO.FactorCorrelationVO> buildCorrelationsByDate(
            Map<LocalDate, List<Map<String, Integer>>> rowsByDate) {
        List<FactorLayerValidationResultVO.FactorCorrelationVO> result = new ArrayList<>();
        if (rowsByDate == null || rowsByDate.isEmpty()) return result;
        List<String> codes = Arrays.asList("TREND", "MOMENTUM", "VOLUME", "RISK", "STABILITY", "FUNDAMENTAL");
        for (int i = 0; i < codes.size(); i++) {
            for (int j = i + 1; j < codes.size(); j++) {
                String left = codes.get(i);
                String right = codes.get(j);
                List<CorrelationValue> dailyPearson = new ArrayList<>();
                List<CorrelationValue> dailySpearman = new ArrayList<>();
                for (List<Map<String, Integer>> rows : rowsByDate.values()) {
                    CorrelationValue value = pearson(rows, left, right, 3);
                    CorrelationValue spearman = spearman(rows, left, right, 3);
                    if (value.count >= 3) dailyPearson.add(value);
                    if (spearman.count >= 3) dailySpearman.add(spearman);
                }
                if (dailyPearson.isEmpty() && dailySpearman.isEmpty()) continue;
                int observationCount = dailyPearson.stream().mapToInt(item -> item.count).sum();
                double pearsonAverage = dailyPearson.stream().mapToDouble(item -> item.coefficient)
                        .average().orElse(0D);
                double spearmanAverage = dailySpearman.stream().mapToDouble(item -> item.coefficient)
                        .average().orElse(0D);
                FactorLayerValidationResultVO.FactorCorrelationVO vo = new FactorLayerValidationResultVO.FactorCorrelationVO();
                vo.setFactorA(left);
                vo.setFactorAName(factorName(left));
                vo.setFactorB(right);
                vo.setFactorBName(factorName(right));
                vo.setObservationCount(observationCount);
                vo.setCoefficient(BigDecimal.valueOf(pearsonAverage).setScale(3, RoundingMode.HALF_UP));
                vo.setSpearmanCoefficient(BigDecimal.valueOf(spearmanAverage).setScale(3, RoundingMode.HALF_UP));
                vo.setConclusion(correlationConclusion(pearsonAverage));
                vo.setSpearmanConclusion(correlationConclusion(spearmanAverage));
                result.add(vo);
            }
        }
        result.sort(Comparator.comparing((FactorLayerValidationResultVO.FactorCorrelationVO item) -> item.getSpearmanCoefficient() == null ? item.getCoefficient().abs() : item.getSpearmanCoefficient().abs()).reversed());
        return result;
    }

    private CorrelationValue pearson(List<Map<String, Integer>> rows, String left, String right, int minimumSample) {
        int count = 0;
        double sumX = 0;
        double sumY = 0;
        double sumX2 = 0;
        double sumY2 = 0;
        double sumXY = 0;
        for (Map<String, Integer> row : rows) {
            Integer xValue = row.get(left);
            Integer yValue = row.get(right);
            if (xValue == null || yValue == null) continue;
            double x = xValue;
            double y = yValue;
            count++;
            sumX += x;
            sumY += y;
            sumX2 += x * x;
            sumY2 += y * y;
            sumXY += x * y;
        }
        if (count < minimumSample) return new CorrelationValue(count, 0);
        double numerator = count * sumXY - sumX * sumY;
        double denominator = Math.sqrt((count * sumX2 - sumX * sumX) * (count * sumY2 - sumY * sumY));
        if (denominator == 0) return new CorrelationValue(count, 0);
        return new CorrelationValue(count, numerator / denominator);
    }

    private CorrelationValue spearman(List<Map<String, Integer>> rows, String left, String right, int minimumSample) {
        List<ScorePair> pairs = new ArrayList<>();
        for (Map<String, Integer> row : rows) {
            Integer xValue = row.get(left);
            Integer yValue = row.get(right);
            if (xValue == null || yValue == null) continue;
            pairs.add(new ScorePair(xValue, yValue));
        }
        if (pairs.size() < minimumSample) return new CorrelationValue(pairs.size(), 0);
        double[] xRanks = rank(pairs, true);
        double[] yRanks = rank(pairs, false);
        return pearsonRanks(xRanks, yRanks, pairs.size());
    }

    private double[] rank(List<ScorePair> pairs, boolean useLeft) {
        List<Integer> indexes = new ArrayList<>();
        for (int i = 0; i < pairs.size(); i++) indexes.add(i);
        indexes.sort(Comparator.comparingInt(index -> useLeft ? pairs.get(index).left : pairs.get(index).right));
        double[] ranks = new double[pairs.size()];
        int cursor = 0;
        while (cursor < indexes.size()) {
            int end = cursor + 1;
            int value = useLeft ? pairs.get(indexes.get(cursor)).left : pairs.get(indexes.get(cursor)).right;
            while (end < indexes.size()) {
                int next = useLeft ? pairs.get(indexes.get(end)).left : pairs.get(indexes.get(end)).right;
                if (next != value) break;
                end++;
            }
            double averageRank = (cursor + 1 + end) / 2.0;
            for (int i = cursor; i < end; i++) ranks[indexes.get(i)] = averageRank;
            cursor = end;
        }
        return ranks;
    }

    private CorrelationValue pearsonRanks(double[] left, double[] right, int count) {
        double sumX = 0;
        double sumY = 0;
        double sumX2 = 0;
        double sumY2 = 0;
        double sumXY = 0;
        for (int i = 0; i < count; i++) {
            double x = left[i];
            double y = right[i];
            sumX += x;
            sumY += y;
            sumX2 += x * x;
            sumY2 += y * y;
            sumXY += x * y;
        }
        double numerator = count * sumXY - sumX * sumY;
        double denominator = Math.sqrt((count * sumX2 - sumX * sumX) * (count * sumY2 - sumY * sumY));
        if (denominator == 0) return new CorrelationValue(count, 0);
        return new CorrelationValue(count, numerator / denominator);
    }
    private String correlationConclusion(double coefficient) {
        double abs = Math.abs(coefficient);
        if (abs >= 0.8) return "高度相关，可能重复计分";
        if (abs >= 0.6) return "中高相关，建议观察权重重叠";
        if (abs >= 0.35) return "中等相关";
        return "相关性较低";
    }
    private String overallConclusion(FactorLayerValidationResultVO result) {
        if (result.getTotalObservationCount() == null || result.getTotalObservationCount() < MIN_OBSERVATIONS) {
            return "样本不足，仅观察";
        }
        Map<String, FactorLayerValidationResultVO.FactorLayerItemVO> map = new HashMap<>();
        for (FactorLayerValidationResultVO.FactorLayerItemVO item : result.getFactors()) map.put(item.getFactorCode(), item);
        FactorLayerValidationResultVO.FactorLayerItemVO total = map.get("TOTAL");
        BigDecimal effectiveSpread = total == null ? null
                : total.getNetSpreadPct() == null ? total.getSpreadPct() : total.getNetSpreadPct();
        if (effectiveSpread == null) return "缺少综合评分分层结果";
        FactorLayerValidationResultVO.WalkForwardValidationVO walkForward = result.getWalkForwardValidation();
        if (walkForward != null && "SEARCH_FROZEN".equals(walkForward.getConclusion())) {
            return "全区间与单因子诊断已生成，但数据覆盖门禁已冻结多因子权重搜索，仅可评估当前基线参数";
        }
        if (walkForward != null && "UNSTABLE".equals(walkForward.getConclusion())) {
            return "全区间分层结果已生成，但严格样本外窗口不稳定，不建议据此启用新参数";
        }
        if (walkForward != null && "NEED_MORE_DATA".equals(walkForward.getConclusion())) {
            return "全区间分层结果已生成，但严格样本外窗口不足，仅建议观察";
        }
        if (effectiveSpread.compareTo(BigDecimal.ZERO) > 0 && Boolean.TRUE.equals(result.getParameterSensitivityRisk())) {
            return "综合评分扣费后高分组跑赢低分组，但周边参数存在敏感性风险，仅建议观察";
        }
        if (effectiveSpread.compareTo(BigDecimal.ZERO) > 0) return "综合评分扣费后高分组跑赢低分组，因子组合具备基础分层效果";
        return "综合评分扣费后高分组未跑赢低分组，不建议仅凭当前参数提高买入权重";
    }

    private String conclusion(int count, BigDecimal spreadPct) {
        if (count < MIN_OBSERVATIONS) return "样本不足，仅观察";
        if (spreadPct == null) return "缺少高低分组差";
        if (spreadPct.compareTo(new BigDecimal("0.80")) >= 0) return "高分组明显跑赢，暂可保留";
        if (spreadPct.compareTo(BigDecimal.ZERO) > 0) return "高分组轻微跑赢，继续观察";
        return "高分组未跑赢，需谨慎调参";
    }

    private String trimToDefault(String value, String fallback) {
        if (value == null || value.trim().isEmpty()) return fallback;
        return value.trim();
    }

    private String liquidityBucketCode(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) return "UNKNOWN";
        if (amount.compareTo(new BigDecimal("1000000000")) >= 0) return "HIGH_AMOUNT";
        if (amount.compareTo(new BigDecimal("200000000")) >= 0) return "MID_AMOUNT";
        return "LOW_AMOUNT";
    }

    private String liquidityBucketName(String code) {
        if ("HIGH_AMOUNT".equals(code)) return "高成交额";
        if ("MID_AMOUNT".equals(code)) return "中成交额";
        if ("LOW_AMOUNT".equals(code)) return "低成交额";
        return "成交额未知";
    }

    private String marketCapBucketCode(BigDecimal marketValue) {
        if (marketValue == null || marketValue.signum() <= 0) return "UNKNOWN";
        if (marketValue.compareTo(new BigDecimal("50000000000")) >= 0) return "LARGE_CAP";
        if (marketValue.compareTo(new BigDecimal("10000000000")) >= 0) return "MID_CAP";
        return "SMALL_CAP";
    }

    private String marketCapBucketName(String code) {
        if ("LARGE_CAP".equals(code)) return "大市值（≥500亿）";
        if ("MID_CAP".equals(code)) return "中市值（100亿-500亿）";
        if ("SMALL_CAP".equals(code)) return "小市值（<100亿）";
        return "市值未知";
    }

    private String styleName(String styleTag) {
        if ("ETF".equalsIgnoreCase(styleTag)) return "ETF";
        if ("INDEX".equalsIgnoreCase(styleTag)) return "指数";
        if ("STAR".equalsIgnoreCase(styleTag)) return "科创板";
        if ("CHINEXT".equalsIgnoreCase(styleTag)) return "创业板";
        if ("BSE".equalsIgnoreCase(styleTag)) return "北交所";
        if ("MAIN_BOARD".equalsIgnoreCase(styleTag)) return "主板";
        if ("CONVERTIBLE_BOND".equalsIgnoreCase(styleTag)) return "可转债";
        if ("UNKNOWN_STYLE".equalsIgnoreCase(styleTag)) return "风格待补齐";
        return styleTag;
    }

    private String securityTypeName(String securityType) {
        if ("STOCK".equalsIgnoreCase(securityType)) return "股票";
        if ("ETF".equalsIgnoreCase(securityType)) return "ETF";
        if ("INDEX".equalsIgnoreCase(securityType)) return "指数";
        if ("CONVERTIBLE_BOND".equalsIgnoreCase(securityType)) return "可转债";
        if ("CONCEPT".equalsIgnoreCase(securityType)) return "概念板块";
        return "类型待补齐";
    }

    String fundamentalSegmentCode(String modelCode) {
        if (QuantFundamentalFactorScorer.MODEL_FINANCIAL.equals(modelCode)) {
            return "FUNDAMENTAL_FINANCIAL";
        }
        if (QuantFundamentalFactorScorer.MODEL_ORDINARY.equals(modelCode)) {
            return "FUNDAMENTAL_ORDINARY";
        }
        return null;
    }

    private String factorName(String factorCode) {
        if ("TOTAL".equals(factorCode)) return "综合评分";
        if ("TREND".equals(factorCode)) return "趋势";
        if ("MOMENTUM".equals(factorCode)) return "动量";
        if ("VOLUME".equals(factorCode)) return "量价";
        if ("RISK".equals(factorCode)) return "波动风险";
        if ("STABILITY".equals(factorCode)) return "走势稳定性";
        if ("FUNDAMENTAL".equals(factorCode)) return "基本面";
        if ("FUNDAMENTAL_FINANCIAL".equals(factorCode)) return "金融行业基本面";
        if ("FUNDAMENTAL_ORDINARY".equals(factorCode)) return "普通企业基本面";
        return factorCode;
    }


    private static class HorizonReturn {
        private final LocalDate futureDate;
        private final BigDecimal value;

        private HorizonReturn(LocalDate futureDate, BigDecimal value) {
            this.futureDate = futureDate;
            this.value = value;
        }
    }

    private static class ScoreSnapshot {
        private final Long securityId;
        private final QuantSecurityEntity security;
        private final String industryName;
        private final QuantDailyQuoteEntity quote;
        private final Map<String, Integer> factorScores;
        private final Map<String, Integer> factorMaxScores;
        private final Map<String, BigDecimal> technicalChallengerSignals;
        private final Map<String, Integer> technicalChallengerScores = new LinkedHashMap<>();
        private final String fundamentalModelCode;
        private final Map<Integer, HorizonReturn> horizonReturns;
        private final QuantSecurityMarketCapSnapshotEntity marketCap;

        private ScoreSnapshot(Long securityId, QuantSecurityEntity security, String industryName,
                              QuantDailyQuoteEntity quote,
                              Map<String, Integer> factorScores, Map<String, Integer> factorMaxScores,
                              Map<String, BigDecimal> technicalChallengerSignals,
                              String fundamentalModelCode, Map<Integer, HorizonReturn> horizonReturns,
                              QuantSecurityMarketCapSnapshotEntity marketCap) {
            this.securityId = securityId;
            this.security = security;
            this.industryName = industryName;
            this.quote = quote;
            this.factorScores = factorScores;
            this.factorMaxScores = factorMaxScores;
            this.technicalChallengerSignals = technicalChallengerSignals == null
                    ? Collections.emptyMap() : technicalChallengerSignals;
            this.fundamentalModelCode = fundamentalModelCode;
            this.horizonReturns = horizonReturns;
            this.marketCap = marketCap;
        }
    }

    private static class UniverseAudit {
        private int consideredCount;
        private int eligibleCount;
        private int coveredCount;
        private int inferredCount;
        private int newStockExcludedCount;
        private int stExcludedCount;
        private int notListedExcludedCount;
        private int suspendedExcludedCount;

        private void record(QuantSecurityStatusHistoryService.Evaluation evaluation) {
            if (evaluation == null) return;
            consideredCount++;
            if (evaluation.isHistoryCovered()) coveredCount++; else inferredCount++;
            if (evaluation.isEligible()) {
                eligibleCount++;
                return;
            }
            if ("NEW_STOCK".equals(evaluation.getCode())) newStockExcludedCount++;
            else if ("ST_OR_DELISTING".equals(evaluation.getCode())) stExcludedCount++;
            else if ("NOT_LISTED".equals(evaluation.getCode()) || "NOT_LISTED_YET".equals(evaluation.getCode())) notListedExcludedCount++;
            else if ("SUSPENDED".equals(evaluation.getCode())) suspendedExcludedCount++;
        }

        private BigDecimal coveragePct() {
            if (consideredCount == 0) return BigDecimal.ZERO.setScale(2);
            return BigDecimal.valueOf(coveredCount).multiply(BigDecimal.valueOf(100))
                    .divide(BigDecimal.valueOf(consideredCount), 2, RoundingMode.HALF_UP);
        }

        private String status() {
            BigDecimal coverage = coveragePct();
            if (coverage.compareTo(new BigDecimal("90")) >= 0) return "AVAILABLE";
            if (coverage.signum() > 0) return "PARTIAL";
            return "INFERRED";
        }

        private String note() {
            if ("AVAILABLE".equals(status())) {
                return "历史状态可靠覆盖" + coveragePct() + "%观察值，幸存者偏差控制可用";
            }
            if ("PARTIAL".equals(status())) {
                return "历史状态仅覆盖" + coveragePct() + "%观察值，其余按上市日期和日K存在性推断，仍有幸存者偏差风险";
            }
            return "尚无覆盖验证区间的可靠历史状态，当前按上市日期和日K存在性推断；不使用今天的listed_flag反推过去，但历史ST/退市状态仍可能遗漏";
        }
    }

    private static class ResearchCandidate {
        private final ScoreSnapshot snapshot;
        private final Integer score;

        private ResearchCandidate(ScoreSnapshot snapshot, Integer score) {
            this.snapshot = snapshot;
            this.score = score;
        }
    }

    static class WeightSearchGate {
        private final boolean enabled;
        private final String status;
        private final String note;

        private WeightSearchGate(boolean enabled, String status, String note) {
            this.enabled = enabled;
            this.status = status;
            this.note = note;
        }

        boolean isEnabled() {
            return enabled;
        }

        String getStatus() {
            return status;
        }

        String getNote() {
            return note;
        }
    }

    private static class ForwardLabelAudit {
        private int labelCount;
        private int carriedForwardCount;
        private int writtenOffCount;

        private void record(QuantSecurityStatusHistoryService.ForwardPriceEvaluation evaluation) {
            if (evaluation == null || !evaluation.isAvailable()) return;
            labelCount++;
            if (evaluation.isCarriedForward()) carriedForwardCount++;
            if (evaluation.isWrittenOff()) writtenOffCount++;
        }

        private String note() {
            return "共生成" + labelCount + "个未来收益标签（含参数敏感性扰动周期），其中"
                    + carriedForwardCount + "个因目标日缺行情沿用最近收盘价，"
                    + writtenOffCount + "个因可靠历史状态明确退市且无行情按零值核销";
        }
    }

    private static class TradingCalendarContext {
        private final List<LocalDate> dates;
        private final String status;
        private final String note;

        private TradingCalendarContext(List<LocalDate> dates, String status, String note) {
            this.dates = dates;
            this.status = status;
            this.note = note;
        }
    }

    private static class IndustryHistoryAudit {
        private int coveredCount;
        private int unknownCount;

        private static IndustryHistoryAudit from(List<ScoreSnapshot> snapshots) {
            IndustryHistoryAudit result = new IndustryHistoryAudit();
            for (ScoreSnapshot snapshot : snapshots) {
                if (snapshot.security != null
                        && !"STOCK".equalsIgnoreCase(snapshot.security.getSecurityType())) continue;
                if ("行业待补齐".equals(snapshot.industryName)) result.unknownCount++;
                else result.coveredCount++;
            }
            return result;
        }

        private BigDecimal coveragePct() {
            int total = coveredCount + unknownCount;
            return total == 0 ? BigDecimal.ZERO.setScale(2) : BigDecimal.valueOf(coveredCount * 100D / total)
                    .setScale(2, RoundingMode.HALF_UP);
        }

        private String status() {
            if (coveredCount == 0) return "MISSING";
            return coveragePct().compareTo(new BigDecimal("80")) >= 0 ? "AVAILABLE" : "PARTIAL";
        }

        private String note() {
            if (coveredCount + unknownCount == 0) return "当前验证范围不包含股票行业历史观察";
            if ("AVAILABLE".equals(status())) return "评分日可靠行业历史覆盖充足，行业中性与分散使用历史快照";
            return "评分日可靠行业历史覆盖不足；缺失观察标记为行业待补齐并回退宽基，不使用当前行业倒灌";
        }
    }

    private static class HorizonContext {
        private final int holdingDays;
        private final String benchmarkCode;
        private final List<FactorLayerValidationResultVO.FactorLayerItemVO> factorItems;
        private final List<FactorLayerValidationResultVO.FactorLayerItemVO> fundamentalSegmentValidations;
        private final Map<GroupKey, List<QuantCrossSectionValidationEngine.Point>> groupPoints;
        private final List<QuantWalkForwardValidationEngine.Observation> walkForwardObservations;
        private final List<QuantTechnicalChallengerValidationEngine.Observation> technicalChallengerObservations;
        private final String benchmarkStatus;
        private final String benchmarkNote;
        private final BigDecimal benchmarkCoveragePct;

        private HorizonContext(int holdingDays, String benchmarkCode,
                               List<FactorLayerValidationResultVO.FactorLayerItemVO> factorItems,
                               List<FactorLayerValidationResultVO.FactorLayerItemVO> fundamentalSegmentValidations,
                               Map<GroupKey, List<QuantCrossSectionValidationEngine.Point>> groupPoints,
                               List<QuantWalkForwardValidationEngine.Observation> walkForwardObservations,
                               List<QuantTechnicalChallengerValidationEngine.Observation> technicalChallengerObservations,
                               String benchmarkStatus, String benchmarkNote, BigDecimal benchmarkCoveragePct) {
            this.holdingDays = holdingDays;
            this.benchmarkCode = benchmarkCode;
            this.factorItems = factorItems;
            this.fundamentalSegmentValidations = fundamentalSegmentValidations;
            this.groupPoints = groupPoints;
            this.walkForwardObservations = walkForwardObservations;
            this.technicalChallengerObservations = technicalChallengerObservations;
            this.benchmarkStatus = benchmarkStatus;
            this.benchmarkNote = benchmarkNote;
            this.benchmarkCoveragePct = benchmarkCoveragePct;
        }
    }

    private static class SensitivityScenario {
        private final String code;
        private final String name;
        private final int holdingDays;
        private final int layerCount;
        private final int sampleLimit;

        private SensitivityScenario(String code, String name, int holdingDays, int layerCount, int sampleLimit) {
            this.code = code;
            this.name = name;
            this.holdingDays = holdingDays;
            this.layerCount = layerCount;
            this.sampleLimit = sampleLimit;
        }
    }

    static class GroupKey {
        private final String factorCode;
        private final String factorName;
        private final String dimensionType;
        private final String dimensionName;
        private final String groupCode;
        private final String groupName;

        GroupKey(String factorCode, String factorName,
                 String dimensionType, String dimensionName, String groupCode, String groupName) {
            this.factorCode = factorCode;
            this.factorName = factorName;
            this.dimensionType = dimensionType;
            this.dimensionName = dimensionName;
            this.groupCode = groupCode;
            this.groupName = groupName;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof GroupKey)) return false;
            GroupKey groupKey = (GroupKey) o;
            return java.util.Objects.equals(factorCode, groupKey.factorCode)
                    && java.util.Objects.equals(dimensionType, groupKey.dimensionType)
                    && java.util.Objects.equals(groupCode, groupKey.groupCode);
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(factorCode, dimensionType, groupCode);
        }
    }
    private static class ScorePair {
        private final int left;
        private final int right;

        private ScorePair(int left, int right) {
            this.left = left;
            this.right = right;
        }
    }
    private static class CorrelationValue {
        private final int count;
        private final double coefficient;

        private CorrelationValue(int count, double coefficient) {
            this.count = count;
            this.coefficient = coefficient;
        }
    }
}



