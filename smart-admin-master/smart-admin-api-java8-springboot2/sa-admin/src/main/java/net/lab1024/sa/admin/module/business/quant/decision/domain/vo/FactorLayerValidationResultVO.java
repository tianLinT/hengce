package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantFinancialDataAuditVO;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 因子分层收益验证结果。
 */
@Data
public class FactorLayerValidationResultVO {
    /** 研究证据校验协议；用于阻止配置或结果JSON被修改后继续晋级。 */
    private String checksumProtocolVersion;
    /** 验证请求与冻结挑战者配置的SHA-256。 */
    private String configurationChecksum;
    /** 验证当时实际六因子权重、交易阈值及退出参数的SHA-256。 */
    private String strategyConfigurationChecksum;
    /** 除本字段外完整验证结果的SHA-256。 */
    private String evidenceChecksum;
    /** 横截面验证协议版本；不同版本的历史结果不可直接混算。 */
    private String methodVersion;
    private String methodName;
    private String securityType;
    private Long strategyVersionId;
    private String strategyVersionName;
    /** 与正式候选和组合回测共用算法生成的配置指纹。 */
    private String factorConfigFingerprint;
    /** 本批全部诊断、敏感性、Walk-forward、消融和挑战者共用的版本化运行上下文。 */
    private ExperimentContextVO experimentContext;
    private LocalDate startDate;
    private LocalDate endDate;
    private String adjustType;
    private Integer sampleSecurityCount;
    /** 验证区间内实际存在日K的历史候选标的数，不限定今天仍上市。 */
    private Integer historicalUniverseCandidateCount;
    /** 通过上市期、新股、ST/退市和停牌过滤的评分日观察数。 */
    private Integer historicalEligibleObservationCount;
    /** 有可靠状态有效期记录覆盖的观察比例。 */
    private BigDecimal historicalStatusCoveragePct;
    /** AVAILABLE/PARTIAL/INFERRED，INFERRED 表示历史状态主要依赖上市日期和行情存在性推断。 */
    private String historicalUniverseStatus;
    /** 股票权重搜索是否要求验证区间内的全市场状态连续覆盖。 */
    private Boolean historicalContinuousCoverageRequired;
    /** 从上市日或验证起点连续覆盖到验证结束日的股票比例。 */
    private BigDecimal historicalContinuousCoveragePct;
    private LocalDate historicalContinuousCoverageStartDate;
    private LocalDate historicalContinuousCoverageEndDate;
    private Integer historicalContinuousCoveredStockCount;
    private Integer historicalContinuousRequiredStockCount;
    /** AVAILABLE/PARTIAL/UNAVAILABLE/NOT_REQUIRED。 */
    private String historicalContinuousCoverageStatus;
    /** 数据库分批诊断失败时即使当前比例达到门槛，也不得放行搜索。 */
    private Boolean historicalContinuousCoveragePartialResult;
    private String historicalContinuousCoverageNote;
    private Integer inferredStatusObservationCount;
    private Integer newStockExcludedCount;
    private Integer stOrDelistingExcludedCount;
    private Integer notListedExcludedCount;
    private Integer suspendedExcludedCount;
    private String survivorBiasNote;
    /** 股票评分观察中有可靠评分日行业历史的数量与覆盖率。 */
    private Integer historicalIndustryCoveredObservationCount;
    private Integer historicalIndustryUnknownObservationCount;
    private BigDecimal historicalIndustryCoveragePct;
    private String historicalIndustryStatus;
    private String historicalIndustryNote;
    /** 已成功生成的股票-周期未来收益标签数，包含启用的敏感性扰动周期。 */
    private Integer forwardLabelCount;
    /** 目标市场交易日缺少行情，使用目标日前最近收盘价估值的标签数。 */
    private Integer forwardPriceCarriedCount;
    /** 可靠历史状态明确退市且目标日无行情，按零值核销的标签数。 */
    private Integer delistingWrittenOffCount;
    private String forwardLabelAuditNote;
    /** OFFICIAL_WITH_QUOTE_REPAIR / QUOTE_RECOVERED。 */
    private String tradingCalendarStatus;
    private String tradingCalendarNote;
    private Integer holdingDays;
    private Integer layerCount;
    private Integer totalObservationCount;
    private String benchmarkCode;
    private String benchmarkStatus;
    private String benchmarkNote;
    /** 所有周期共用最大预测周期完整标签，尾部不足的评分日不会进入验证。 */
    private Integer labelEmbargoTradingDays;
    private String leakageControlNote;
    private BigDecimal roundTripCostRate;
    private String costModelCode;
    private Boolean portfolioDefaultCostAligned;
    private String costAssumptionNote;
    private Integer listedStockCount;
    private Integer financialCoveredStockCount;
    private BigDecimal financialCoveragePct;
    private BigDecimal minimumFinancialCoveragePct;
    private Boolean fundamentalWeightSearchEnabled;
    private String fundamentalWeightSearchNote;
    /** 验证区间全部评分观察中，具备点时基本面分数的比例。 */
    private BigDecimal historicalFundamentalCoveragePct;
    /** AVAILABLE / PARTIAL / NOT_REQUIRED。 */
    private String historicalFundamentalCoverageStatus;
    private QuantFinancialDataAuditVO financialDataAudit;
    private String conclusion;
    private String note;
    /** 多持有周期验证结果，默认包含 5、10、20 个交易日。 */
    private List<HorizonValidationVO> horizonResults = new ArrayList<>();
    /** 5/10/20日证据的逐因子方向一致性审计，不直接修改权重。 */
    private List<FactorDirectionAuditVO> factorDirectionAudits = new ArrayList<>();
    /** 逐因子标准化分数覆盖、区分度、边界饱和与越界审计。 */
    private List<FactorScoreDistributionAuditVO> factorScoreDistributionAudits = new ArrayList<>();
    /** 最新评分日的高分样本，用于与正式候选快照做同证券、同日期直接对照。 */
    private List<ScoringConsistencySampleVO> scoringConsistencySamples = new ArrayList<>();
    private List<FactorLayerItemVO> factors = new ArrayList<>();
    /** 基本面总因子之外，金融行业与普通企业两套口径的独立诊断结果。 */
    private List<FactorLayerItemVO> fundamentalSegmentValidations = new ArrayList<>();
    private List<FactorCorrelationVO> correlations = new ArrayList<>();
    /** 按行业、风格、流动性代理分组观察综合评分分层是否稳定。 */
    private List<GroupStabilityVO> groupStabilities = new ArrayList<>();
    /** 按行业、风格、流动性代理和标的类型拆分六因子表现，不自动改权重。 */
    private List<GroupStabilityVO> factorGroupStabilities = new ArrayList<>();
    /** 当前验证口径附近的小扰动结果，用于识别是否只对单一参数有效。 */
    private List<ParameterSensitivityVO> parameterSensitivities = new ArrayList<>();
    /** 只要周边关键场景方向反转或样本不足，即提示存在参数敏感性风险。 */
    private Boolean parameterSensitivityRisk = false;
    /** 严格按训练、标签隔离和样本外窗口滚动的验证结果。 */
    private WalkForwardValidationVO walkForwardValidation;
    /** 连续值技术信号的独立挑战者验证；只作研究，不改变生产评分。 */
    private TechnicalChallengerValidationVO technicalChallengerValidation;

    @Data
    public static class FactorLayerItemVO {
        private String factorCode;
        private String factorName;
        private Integer observationCount;
        private Integer validDateCount;
        private BigDecimal topLayerReturnPct;
        private BigDecimal bottomLayerReturnPct;
        private BigDecimal spreadPct;
        /** 单组往返成本百分比。 */
        private BigDecimal transactionCostPct;
        /** 高分组相对收益扣除单组往返成本。 */
        private BigDecimal topLayerNetReturnPct;
        /** 低分组收益加上另一组成本，用于与高分组净收益形成可相减口径。 */
        private BigDecimal bottomLayerCostAdjustedReturnPct;
        /** 毛高低差扣除高、低两组往返成本。 */
        private BigDecimal netSpreadPct;
        /** 每日横截面因子秩与未来相对收益秩的相关系数均值。 */
        private BigDecimal rankIcMean;
        private BigDecimal rankIcStd;
        /** 未年化 ICIR = RankIC均值 / RankIC标准差。 */
        private BigDecimal icir;
        private BigDecimal positiveIcRatePct;
        /** 相邻分层收益方向正确的比例。 */
        private BigDecimal monotonicityPct;
        private Integer topKCount;
        private Integer topKValidDateCount;
        private BigDecimal topKGrossReturnPct;
        private BigDecimal topKNetReturnPct;
        private BigDecimal topKTurnoverPct;
        private BigDecimal topKTransactionCostPct;
        private String returnMetricName;
        private String conclusion;
        /** 每个有效交易日的横截面 RankIC，按日期升序。 */
        private List<DailyRankIcVO> dailyRankIcs = new ArrayList<>();
        /** 最近 60/120/252 个有效交易日的滚动汇总。 */
        private List<RankIcWindowVO> rankIcWindows = new ArrayList<>();
        private List<LayerBucketVO> layers = new ArrayList<>();
    }

    @Data
    public static class DailyRankIcVO {
        private LocalDate tradeDate;
        private Integer sampleCount;
        private BigDecimal rankIc;
    }

    @Data
    public static class RankIcWindowVO {
        private Integer windowDays;
        private Integer validDateCount;
        private BigDecimal rankIcMean;
        private BigDecimal rankIcStd;
        private BigDecimal icir;
        private BigDecimal positiveIcRatePct;
    }

    @Data
    public static class FactorDirectionAuditVO {
        private String factorCode;
        private String factorName;
        /** 同时具备足够交易日、观察数、RankIC和净高低差的持有周期数。 */
        private Integer evidenceHorizonCount;
        private Integer positiveHorizonCount;
        private Integer negativeHorizonCount;
        private Integer mixedHorizonCount;
        /** 具备足够样本的最近60个交易日窗口数。 */
        private Integer recentWindowCount;
        private Integer recentNegativeWindowCount;
        /** 具备足够样本的长期252个交易日窗口数。 */
        private Integer longTermWindowCount;
        private BigDecimal recentRankIcMean;
        private BigDecimal longTermRankIcMean;
        /** POSITIVE / NEUTRAL / NEGATIVE / INSUFFICIENT。 */
        private String recentDirection;
        /** POSITIVE / NEUTRAL / NEGATIVE / INSUFFICIENT。 */
        private String longTermDirection;
        /** CONSISTENT_POSITIVE / CONSISTENT_NEGATIVE / DIVERGED / WEAK / INSUFFICIENT。 */
        private String directionConsistency;
        /** POSITIVE / INEFFECTIVE / REVERSED / INSUFFICIENT。 */
        private String diagnosticStatus;
        /** CONSISTENT_POSITIVE / MIXED / NEGATIVE / INSUFFICIENT。 */
        private String status;
        /** 只有跨周期方向一致为正且近期窗口无负向证据时才允许进入升权验证。 */
        private Boolean weightIncreaseAllowed;
        /** 可从毛高低差和成本完整复算简单反向收益的预测周期数。 */
        private Integer reversalEvaluatedHorizonCount;
        /** 简单反向后RankIC与扣费净高低差同时为正的预测周期数。 */
        private Integer reversalQualifiedHorizonCount;
        /** CONSISTENT_ECONOMIC / PARTIAL / NOT_ECONOMIC / NOT_EVALUATED。 */
        private String reversalStatus;
        private String reversalConclusion;
        private String conclusion;
    }

    @Data
    public static class FactorScoreDistributionAuditVO {
        private String factorCode;
        private String factorName;
        private Integer totalObservationCount;
        private Integer availableObservationCount;
        private Integer missingObservationCount;
        private Integer invalidRangeCount;
        private BigDecimal coveragePct;
        private Integer distinctScoreCount;
        private BigDecimal meanScorePct;
        private BigDecimal standardDeviationPct;
        private BigDecimal p05ScorePct;
        private BigDecimal medianScorePct;
        private BigDecimal p95ScorePct;
        /** 归一化分数位于0至5或95至100区间的比例。 */
        private BigDecimal boundaryRatePct;
        /** HEALTHY / LOW_VARIANCE / SATURATED / LOW_COVERAGE / INVALID_RANGE / INSUFFICIENT。 */
        private String status;
        private String conclusion;
    }

    @Data
    public static class ScoringConsistencySampleVO {
        private Long securityId;
        private String symbol;
        private String securityName;
        private LocalDate scoreDate;
        private Long strategyVersionId;
        private String factorConfigFingerprint;
        private Integer totalScore;
        private Map<String, Integer> normalizedFactorScores = new LinkedHashMap<>();
    }

    @Data
    public static class ExperimentContextVO {
        private String protocolVersion;
        private String methodVersion;
        private Long strategyVersionId;
        private String strategyVersionName;
        private String factorConfigFingerprint;
        /** 页面提交的原始区间；可能晚于本地最后可用交易日。 */
        private LocalDate requestedStartDate;
        private LocalDate requestedEndDate;
        /** 本次研究真正使用的评分区间。 */
        private LocalDate effectiveStartDate;
        private LocalDate effectiveEndDate;
        private LocalDate dataCutoffDate;
        private java.time.LocalDateTime executionStartedTime;
        private java.time.LocalDateTime executionCompletedTime;
        private Long executionDurationMillis;
        /** 兼容旧批次字段，值与 executionCompletedTime 相同。 */
        private java.time.LocalDateTime generatedTime;
        private List<String> experimentTypes = new ArrayList<>();
        private Map<String, Object> parameterSnapshot = new LinkedHashMap<>();
    }

    @Data
    public static class HorizonValidationVO {
        private Integer holdingDays;
        private Integer observationCount;
        private Integer validDateCount;
        private String returnMetricName;
        private String benchmarkCode;
        private String benchmarkStatus;
        private BigDecimal benchmarkCoveragePct;
        private Integer topKCount;
        private Integer topKValidDateCount;
        private BigDecimal topKGrossReturnPct;
        private BigDecimal topKNetReturnPct;
        private BigDecimal topKTurnoverPct;
        private BigDecimal topKTransactionCostPct;
        private String conclusion;
        private List<FactorLayerItemVO> factors = new ArrayList<>();
        private List<FactorLayerItemVO> fundamentalSegmentValidations = new ArrayList<>();
    }


    @Data
    public static class GroupStabilityVO {
        private String factorCode;
        private String factorName;
        private String dimensionType;
        private String dimensionName;
        private String groupCode;
        private String groupName;
        private Integer observationCount;
        private BigDecimal topLayerReturnPct;
        private BigDecimal bottomLayerReturnPct;
        private BigDecimal spreadPct;
        private String conclusion;
    }

    @Data
    public static class ParameterSensitivityVO {
        private String scenarioCode;
        private String scenarioName;
        private Integer holdingDays;
        private Integer layerCount;
        private Integer sampleLimit;
        private Integer observationCount;
        private BigDecimal spreadPct;
        private BigDecimal deltaFromBasePct;
        private Boolean stableFlag;
        private String conclusion;
    }

    @Data
    public static class WalkForwardValidationVO {
        private String methodVersion;
        private String searchMethodVersion;
        private Integer trainingTradingDays;
        private Integer labelEmbargoTradingDays;
        private Integer validationTradingDays;
        private Integer stepTradingDays;
        private Integer parameterCandidateCount;
        private Integer coarseCandidateCount;
        private Integer fineCandidateCount;
        private Integer maximumWeightDrift;
        /** 数据覆盖门禁是否允许搜索区别于当前配置的新权重。 */
        private Boolean weightSearchEnabled;
        /** AVAILABLE / FROZEN_FINANCIAL / FROZEN_HISTORY / FROZEN_MULTIPLE。 */
        private String weightSearchStatus;
        private String weightSearchNote;
        private Integer windowCount;
        private Integer completedWindowCount;
        private Integer qualifiedWindowCount;
        private Integer failedWindowCount;
        private Integer parameterChangeCount;
        private BigDecimal parameterChangeRatePct;
        private BigDecimal averageNetSpreadPct;
        private BigDecimal averageNetTopKReturnPct;
        private BigDecimal averageRankIc;
        private BigDecimal averageTurnoverPct;
        private BigDecimal averageMaxDrawdownPct;
        private BigDecimal averageIndustryConcentrationPct;
        /** READY_FOR_FORWARD / UNSTABLE / NEED_MORE_DATA / SEARCH_FROZEN / DISABLED。 */
        private String conclusion;
        private String conclusionLabel;
        private String note;
        private FixedHoldoutValidationVO fixedHoldoutValidation;
        private List<WalkForwardWindowVO> windows = new ArrayList<>();
        /** 只在开发区逐个移除因子的研究诊断，不读取最终固定留出标签。 */
        private List<FactorAblationVO> factorAblations = new ArrayList<>();
    }

    @Data
    public static class FactorAblationVO {
        private String factorCode;
        private String factorName;
        private Integer removedWeight;
        private LocalDate evaluationStartDate;
        private LocalDate evaluationEndDate;
        private Integer validDateCount;
        private BigDecimal baselineNetSpreadPct;
        private BigDecimal ablationNetSpreadPct;
        private BigDecimal baselineNetTopKReturnPct;
        private BigDecimal ablationNetTopKReturnPct;
        private BigDecimal baselineRankIc;
        private BigDecimal ablationRankIc;
        private BigDecimal baselineTurnoverPct;
        private BigDecimal ablationTurnoverPct;
        private BigDecimal baselineMaxDrawdownPct;
        private BigDecimal ablationMaxDrawdownPct;
        private BigDecimal baselineIndustryConcentrationPct;
        private BigDecimal ablationIndustryConcentrationPct;
        /** 消融目标值减去完整六因子基线目标值。 */
        private BigDecimal objectiveDelta;
        /** 完整基线与消融组合每日Top-10的平均重合率。 */
        private BigDecimal topKOverlapPct;
        /** REMOVAL_HURTS / REMOVAL_IMPROVES / NEUTRAL / INSUFFICIENT。 */
        private String status;
        private String conclusion;
    }

    @Data
    public static class TechnicalChallengerValidationVO {
        private String methodVersion;
        private Boolean researchOnly = true;
        private Boolean productionScoreChanged = false;
        private Integer candidateCount;
        private Integer evaluatedCandidateCount;
        /** Pre-registered score formula and Top-N construction combinations. */
        private Integer portfolioConfigurationCount;
        private Integer evaluatedPortfolioConfigurationCount;
        private BigDecimal minimumCandidateCoveragePct;
        private List<String> unavailableCandidateNames = new ArrayList<>();
        private Integer trainingTradingDays;
        private Integer labelEmbargoTradingDays;
        private Integer validationTradingDays;
        private Integer fixedHoldoutTradingDays;
        private Integer completedWindowCount;
        private Integer qualifiedWindowCount;
        private String selectedCandidateCode;
        private String selectedCandidateName;
        private Integer selectedTopKCount;
        private Integer selectedTopKIndustryCap;
        private String selectedConfidenceGateCode;
        private String selectedConfidenceGateName;
        private BigDecimal selectedConfidenceThreshold;
        private BigDecimal selectedConfidenceRetainedDatePct;
        /** 训练、标签隔离、滚动样本外和最终固定留出的统一边界审计。 */
        private TechnicalChallengerPartitionAuditVO partitionAudit;
        /** 固定留出区内生产综合分与研究挑战者的同期排名对照。 */
        private ChampionChallengerComparisonVO fixedHoldoutComparison;
        /** READY_FOR_FORWARD / UNSTABLE / NEED_MORE_DATA / INVALID_CANDIDATE_DATA / FROZEN / DISABLED。 */
        private String conclusion;
        private String conclusionLabel;
        private String note;
        private List<TechnicalChallengerWindowVO> windows = new ArrayList<>();
        private TechnicalChallengerHoldoutVO fixedHoldout;
    }

    @Data
    public static class TechnicalChallengerPartitionAuditVO {
        private String protocolVersion;
        private LocalDate developmentStartDate;
        private LocalDate developmentEndDate;
        private Integer developmentTradingDays;
        private Integer rollingWindowCount;
        private Integer trainingTradingDays;
        private Integer embargoTradingDays;
        private Integer validationTradingDays;
        private LocalDate finalEmbargoStartDate;
        private LocalDate finalEmbargoEndDate;
        private Integer finalEmbargoTradingDays;
        private LocalDate fixedHoldoutStartDate;
        private LocalDate fixedHoldoutEndDate;
        private Integer fixedHoldoutTradingDays;
        /** BOUND / INSUFFICIENT_DATA。 */
        private String status;
        private Boolean holdoutExcludedFromSelection;
        private String note;
    }

    @Data
    public static class ChampionChallengerComparisonVO {
        /** 生产综合分口径名称。 */
        private String championName;
        private String challengerName;
        private Integer comparableDateCount;
        private Integer topKCount;
        /** 同日同池Top-N证券的平均交集比例。 */
        private BigDecimal averageTopKOverlapPct;
        /** 同日同池完整横截面名次的平均Spearman相关系数。 */
        private BigDecimal averageRankCorrelation;
        /** 两套Top-N行业权重的平均总变差距离，越低越接近。 */
        private BigDecimal averageIndustryDistributionDistancePct;
        private BigDecimal averageChampionIndustryCount;
        private BigDecimal averageChallengerIndustryCount;
        /** 固定留出区内按 T+5/T+10/T+20 同期、同池、同门禁形成的组合指标。 */
        private List<ChampionChallengerHorizonComparisonVO> horizonResults = new ArrayList<>();
        /** AVAILABLE / NO_CHAMPION_SCORE / INSUFFICIENT_DATA。 */
        private String status;
        private String note;
    }

    @Data
    public static class ChampionChallengerHorizonComparisonVO {
        private Integer holdingDays;
        private Integer comparableDateCount;
        private BigDecimal championNetTopKReturnPct;
        private BigDecimal challengerNetTopKReturnPct;
        /** 挑战者减冠军；仅作同期研究对照，不作为自动启用条件。 */
        private BigDecimal netTopKReturnDifferencePct;
        private BigDecimal championTurnoverPct;
        private BigDecimal challengerTurnoverPct;
        private BigDecimal championMaxDrawdownPct;
        private BigDecimal challengerMaxDrawdownPct;
        private BigDecimal championIndustryConcentrationPct;
        private BigDecimal challengerIndustryConcentrationPct;
        /** AVAILABLE / INSUFFICIENT_DATA。 */
        private String status;
    }

    @Data
    public static class TechnicalChallengerWindowVO {
        private Integer sequenceNo;
        private LocalDate trainingStartDate;
        private LocalDate trainingEndDate;
        private LocalDate embargoStartDate;
        private LocalDate embargoEndDate;
        private LocalDate validationStartDate;
        private LocalDate validationEndDate;
        private String selectedCandidateCode;
        private String selectedCandidateName;
        private Integer selectedTopKCount;
        private Integer selectedTopKIndustryCap;
        private String selectedConfidenceGateCode;
        private String selectedConfidenceGateName;
        private BigDecimal selectedConfidenceThreshold;
        private BigDecimal selectedConfidenceRetainedDatePct;
        private Integer trainingQualifiedCandidateCount;
        private Integer selectedTrainingQualifiedHorizonCount;
        private Boolean selectedTrainingQualified;
        private Integer selectedTrainingStabilitySliceCount;
        private Integer selectedTrainingQualifiedStabilitySliceCount;
        private Integer selectedTrainingStabilityQualifiedHorizonCount;
        private Integer selectedTrainingStabilityTotalHorizonCount;
        private Boolean selectedTrainingStabilityQualified;
        /** Selected candidate evidence for each causal training-time slice. */
        private List<TechnicalChallengerStabilitySliceVO> selectedTrainingStabilitySlices = new ArrayList<>();
        private List<TechnicalChallengerCandidateAuditVO> trainingCandidateAudits = new ArrayList<>();
        private List<TechnicalChallengerConfidenceGateAuditVO> confidenceGateAudits = new ArrayList<>();
        private Integer validationValidDateCount;
        private BigDecimal validationNetSpreadPct;
        private BigDecimal validationNetTopKReturnPct;
        private BigDecimal validationRankIc;
        private BigDecimal validationTurnoverPct;
        private Boolean qualified;
        private List<String> failureReasons = new ArrayList<>();
        private List<TechnicalChallengerSegmentVO> horizonResults = new ArrayList<>();
    }

    @Data
    public static class TechnicalChallengerHoldoutVO {
        private LocalDate developmentEndDate;
        private LocalDate embargoStartDate;
        private LocalDate embargoEndDate;
        private LocalDate holdoutStartDate;
        private LocalDate holdoutEndDate;
        private String selectedCandidateCode;
        private String selectedCandidateName;
        private Integer selectedTopKCount;
        private Integer selectedTopKIndustryCap;
        private String selectedConfidenceGateCode;
        private String selectedConfidenceGateName;
        private BigDecimal selectedConfidenceThreshold;
        private BigDecimal selectedConfidenceRetainedDatePct;
        private Integer developmentQualifiedCandidateCount;
        private Integer selectedDevelopmentQualifiedHorizonCount;
        private Boolean selectedDevelopmentQualified;
        private Integer selectedDevelopmentStabilitySliceCount;
        private Integer selectedDevelopmentQualifiedStabilitySliceCount;
        private Integer selectedDevelopmentStabilityQualifiedHorizonCount;
        private Integer selectedDevelopmentStabilityTotalHorizonCount;
        private Boolean selectedDevelopmentStabilityQualified;
        private List<TechnicalChallengerCandidateAuditVO> developmentCandidateAudits = new ArrayList<>();
        private List<TechnicalChallengerConfidenceGateAuditVO> confidenceGateAudits = new ArrayList<>();
        private Boolean qualified;
        private String status;
        private List<String> failureReasons = new ArrayList<>();
        private List<TechnicalChallengerSegmentVO> horizonResults = new ArrayList<>();
        private List<TechnicalChallengerSegmentVO> marketRegimeResults = new ArrayList<>();
    }

    @Data
    public static class TechnicalChallengerCandidateAuditVO {
        private String candidateCode;
        private String candidateName;
        private Integer topKCount;
        private Integer topKIndustryCap;
        private Integer qualifiedHorizonCount;
        private Boolean fullRangeQualified;
        private Integer stabilitySliceCount;
        private Integer qualifiedStabilitySliceCount;
        private Integer stabilityQualifiedHorizonCount;
        private Integer stabilityTotalHorizonCount;
        private Boolean stabilityQualified;
        private BigDecimal stabilityRobustObjective;
        private Boolean fullyQualified;
        /** Minimum objective across T+5/T+10/T+20 in this training/development range. */
        private BigDecimal robustObjective;
        /** Per-horizon training/development evidence; never contains fixed-holdout labels. */
        private List<TechnicalChallengerSegmentVO> horizonResults = new ArrayList<>();
        /** Detailed training/development slices; never contains fixed-holdout labels. */
        private List<TechnicalChallengerStabilitySliceVO> stabilitySlices = new ArrayList<>();
    }

    @Data
    public static class TechnicalChallengerConfidenceGateAuditVO {
        private String gateCode;
        private String gateName;
        private BigDecimal targetRetainedDatePct;
        private BigDecimal confidenceThreshold;
        private Integer availableDateCount;
        private Integer retainedDateCount;
        private BigDecimal retainedDatePct;
        private Integer qualifiedHorizonCount;
        private Boolean fullRangeQualified;
        private Integer qualifiedStabilitySliceCount;
        private Integer stabilityQualifiedHorizonCount;
        private Integer stabilityTotalHorizonCount;
        private Boolean stabilityQualified;
        private BigDecimal stabilityRobustObjective;
        private BigDecimal robustObjective;
        private Boolean fullyQualified;
        private List<TechnicalChallengerSegmentVO> horizonResults = new ArrayList<>();
        private List<TechnicalChallengerStabilitySliceVO> stabilitySlices = new ArrayList<>();
    }

    @Data
    public static class TechnicalChallengerStabilitySliceVO {
        private Integer sequenceNo;
        private LocalDate startDate;
        private LocalDate endDate;
        private Integer qualifiedHorizonCount;
        private Integer totalHorizonCount;
        private Boolean qualified;
        private BigDecimal robustObjective;
        private List<TechnicalChallengerSegmentVO> horizonResults = new ArrayList<>();
    }

    @Data
    public static class TechnicalChallengerSegmentVO {
        /** WALK_FORWARD_HORIZON / HORIZON / MARKET_REGIME。 */
        private String dimensionType;
        private String dimensionCode;
        private String dimensionName;
        private Integer holdingDays;
        private Integer topKCount;
        private Integer topKIndustryCap;
        private Integer validDateCount;
        private BigDecimal netSpreadPct;
        private BigDecimal netTopKReturnPct;
        private BigDecimal rankIc;
        private BigDecimal turnoverPct;
        private Boolean qualified;
        private List<String> failureReasons = new ArrayList<>();
    }

    @Data
    public static class FixedHoldoutValidationVO {
        private Integer requiredTradingDays;
        private Integer actualTradingDays;
        private LocalDate developmentEndDate;
        private LocalDate embargoStartDate;
        private LocalDate embargoEndDate;
        private LocalDate holdoutStartDate;
        private LocalDate holdoutEndDate;
        private Integer developmentValidDateCount;
        private Integer holdoutValidDateCount;
        private String selectedParameterCode;
        private String selectedParameterName;
        private String selectedWeightSignature;
        private BigDecimal developmentObjectiveScore;
        private BigDecimal developmentNetSpreadPct;
        private BigDecimal developmentNetTopKReturnPct;
        private BigDecimal developmentRankIc;
        private BigDecimal developmentTurnoverPct;
        private BigDecimal developmentMaxDrawdownPct;
        private BigDecimal developmentIndustryConcentrationPct;
        private Boolean developmentQualified;
        /** COMPLETED / FAILED / INSUFFICIENT_DATA。 */
        private String developmentStatus;
        private List<String> developmentFailureReasons = new ArrayList<>();
        private BigDecimal holdoutNetSpreadPct;
        private BigDecimal holdoutNetTopKReturnPct;
        private BigDecimal holdoutRankIc;
        private BigDecimal holdoutTurnoverPct;
        private BigDecimal holdoutMaxDrawdownPct;
        private BigDecimal holdoutIndustryConcentrationPct;
        private Boolean qualified;
        /** COMPLETED / FAILED / INSUFFICIENT_DATA。 */
        private String status;
        private String statusLabel;
        private List<String> failureReasons = new ArrayList<>();
        private List<FixedHoldoutHorizonVO> horizonResults = new ArrayList<>();
    }

    @Data
    public static class FixedHoldoutHorizonVO {
        private Integer holdingDays;
        private Integer validDateCount;
        private BigDecimal netSpreadPct;
        private BigDecimal netTopKReturnPct;
        private BigDecimal rankIc;
        private BigDecimal turnoverPct;
        private BigDecimal maxDrawdownPct;
        private BigDecimal industryConcentrationPct;
        private Boolean qualified;
        /** COMPLETED / FAILED / INSUFFICIENT_DATA。 */
        private String status;
        private List<String> failureReasons = new ArrayList<>();
    }

    @Data
    public static class WalkForwardWindowVO {
        private Integer sequenceNo;
        private LocalDate trainingStartDate;
        private LocalDate trainingEndDate;
        private LocalDate embargoStartDate;
        private LocalDate embargoEndDate;
        private LocalDate validationStartDate;
        private LocalDate validationEndDate;
        private Integer trainingValidDateCount;
        private Integer validationValidDateCount;
        private String selectedParameterCode;
        private String selectedParameterName;
        private String selectedWeightSignature;
        private BigDecimal trainingObjectiveScore;
        private BigDecimal trainingNetTopKReturnPct;
        private BigDecimal validationNetSpreadPct;
        private BigDecimal validationNetTopKReturnPct;
        private BigDecimal validationRankIc;
        private BigDecimal validationTurnoverPct;
        private BigDecimal validationMaxDrawdownPct;
        private BigDecimal validationIndustryConcentrationPct;
        private Boolean parameterChanged;
        private Boolean qualified;
        /** COMPLETED / FAILED / INSUFFICIENT_DATA。 */
        private String status;
        private List<String> failureReasons = new ArrayList<>();
    }

    @Data
    public static class FactorCorrelationVO {
        private String factorA;
        private String factorAName;
        private String factorB;
        private String factorBName;
        private Integer observationCount;
        /** Pearson 线性相关系数，容易受极端值影响。 */
        private BigDecimal coefficient;
        /** Spearman 秩相关系数，更关注排序关系，能降低极端值影响。 */
        private BigDecimal spearmanCoefficient;
        private String conclusion;
        private String spearmanConclusion;
    }

    @Data
    public static class LayerBucketVO {
        /** 1 为最高分组。 */
        private Integer layerNo;
        private String layerName;
        private Integer sampleCount;
        private BigDecimal avgScore;
        /** 原始个股未来收益，仅用于对照。 */
        private BigDecimal avgForwardReturnPct;
        /** 正式分层使用的相对收益。 */
        private BigDecimal avgRelativeReturnPct;
        private BigDecimal avgIndustryExcessReturnPct;
        private BigDecimal avgBenchmarkExcessReturnPct;
    }
}
