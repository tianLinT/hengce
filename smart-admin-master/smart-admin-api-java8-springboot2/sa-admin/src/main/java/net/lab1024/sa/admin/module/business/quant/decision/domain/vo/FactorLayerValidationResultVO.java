package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantFinancialDataAuditVO;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 因子分层收益验证结果。
 */
@Data
public class FactorLayerValidationResultVO {
    /** 横截面验证协议版本；不同版本的历史结果不可直接混算。 */
    private String methodVersion;
    private String methodName;
    private String securityType;
    private Long strategyVersionId;
    private String strategyVersionName;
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
    private String costAssumptionNote;
    private Integer listedStockCount;
    private Integer financialCoveredStockCount;
    private BigDecimal financialCoveragePct;
    private BigDecimal minimumFinancialCoveragePct;
    private Boolean fundamentalWeightSearchEnabled;
    private String fundamentalWeightSearchNote;
    private QuantFinancialDataAuditVO financialDataAudit;
    private String conclusion;
    private String note;
    /** 多持有周期验证结果，默认包含 5、10、20 个交易日。 */
    private List<HorizonValidationVO> horizonResults = new ArrayList<>();
    private List<FactorLayerItemVO> factors = new ArrayList<>();
    /** 基本面总因子之外，金融行业与普通企业两套口径的独立诊断结果。 */
    private List<FactorLayerItemVO> fundamentalSegmentValidations = new ArrayList<>();
    private List<FactorCorrelationVO> correlations = new ArrayList<>();
    /** 按行业、风格、流动性代理分组观察综合评分分层是否稳定。 */
    private List<GroupStabilityVO> groupStabilities = new ArrayList<>();
    /** 当前验证口径附近的小扰动结果，用于识别是否只对单一参数有效。 */
    private List<ParameterSensitivityVO> parameterSensitivities = new ArrayList<>();
    /** 只要周边关键场景方向反转或样本不足，即提示存在参数敏感性风险。 */
    private Boolean parameterSensitivityRisk = false;
    /** 严格按训练、标签隔离和样本外窗口滚动的验证结果。 */
    private WalkForwardValidationVO walkForwardValidation;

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
        /** READY_FOR_FORWARD / UNSTABLE / NEED_MORE_DATA / DISABLED。 */
        private String conclusion;
        private String conclusionLabel;
        private String note;
        private FixedHoldoutValidationVO fixedHoldoutValidation;
        private List<WalkForwardWindowVO> windows = new ArrayList<>();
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
