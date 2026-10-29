package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class CandidateForwardValidationVO {
    private Boolean storageAvailable = true;
    private String securityType;
    private Integer lookbackDays;
    private LocalDate startDate;
    private LocalDate endDate;
    private Integer snapshotDays = 0;
    private Integer selectedCount = 0;
    /** 当前统计限定的最新正式策略版本。 */
    private Long strategyVersionId;
    private Integer excludedOtherVersionCount = 0;
    /** 当前统计限定的正式候选配置指纹。 */
    private String factorConfigFingerprint;
    private Integer excludedOtherConfigCount = 0;
    private BigDecimal averageIndustryConcentrationPct;
    private BigDecimal maximumIndustryConcentrationPct;
    private String conclusion;
    private String note;
    private LocalDateTime generatedTime;
    private List<HorizonSummaryVO> horizons = new ArrayList<>();
    private List<DailyTrendVO> dailyTrends = new ArrayList<>();
    private List<NamedCountVO> invalidationReasons = new ArrayList<>();
    private List<NamedCountVO> topIndustries = new ArrayList<>();
    private TwoWeekTrialVO twoWeekTrial = new TwoWeekTrialVO();
    private TwoWeekTrialVO latestCompletedTwoWeekTrial = new TwoWeekTrialVO();
    private ChallengerSummaryVO challenger = new ChallengerSummaryVO();
    private DriftSummaryVO drift = new DriftSummaryVO();
    private ManualReviewOutcomeVO manualReviewOutcome = new ManualReviewOutcomeVO();
    private RecommendationAttributionVO attribution = new RecommendationAttributionVO();

    @Data
    public static class HorizonSummaryVO {
        private Integer holdingDays;
        private Integer sampleCount;
        private Integer pendingCount;
        private BigDecimal maturityPct;
        private Integer minimumSampleCount;
        private Integer remainingToMinimumCount;
        private Boolean sampleQualified;
        private BigDecimal hitRatePct;
        private BigDecimal averageReturnPct;
        private BigDecimal averageBenchmarkPct;
        private BigDecimal averageExcessPct;
        private BigDecimal industryBenchmarkRatePct;
        private String evidenceStatus;
    }

    @Data
    public static class DailyTrendVO {
        private LocalDate quoteDate;
        private Integer sampleCount;
        private BigDecimal forward5HitRatePct;
        private BigDecimal forward5AverageExcessPct;
        private BigDecimal forward10HitRatePct;
        private BigDecimal forward10AverageExcessPct;
        private BigDecimal forward20HitRatePct;
        private BigDecimal forward20AverageExcessPct;
        private BigDecimal industryConcentrationPct;
    }

    @Data
    public static class NamedCountVO {
        private String name;
        private Integer count;
        private BigDecimal ratioPct;
    }

    @Data
    public static class ManualReviewOutcomeVO {
        private Boolean storageAvailable = true;
        private Integer reviewedCount = 0;
        /** INSUFFICIENT / POSITIVE / WATCH / NEGATIVE。 */
        private String outcomeStatus = "INSUFFICIENT";
        private String outcomeStatusLabel = "样本不足";
        private Integer evaluationHorizonDays;
        private BigDecimal reviewedVsSkippedExcessDiffPct;
        private String note;
        private List<ManualReviewStatusOutcomeVO> statuses = new ArrayList<>();
        private List<ManualReviewExceptionVO> exceptions = new ArrayList<>();
    }

    @Data
    public static class ManualReviewStatusOutcomeVO {
        private String reviewStatus;
        private String reviewStatusLabel;
        private Integer reviewedCount = 0;
        private Integer forward5SampleCount = 0;
        private BigDecimal forward5HitRatePct;
        private BigDecimal forward5AverageExcessPct;
        private Integer forward10SampleCount = 0;
        private BigDecimal forward10HitRatePct;
        private BigDecimal forward10AverageExcessPct;
        private Integer forward20SampleCount = 0;
        private BigDecimal forward20HitRatePct;
        private BigDecimal forward20AverageExcessPct;
    }

    @Data
    public static class ManualReviewExceptionVO {
        private LocalDate quoteDate;
        private Long securityId;
        private String securityType;
        private String symbol;
        private String securityName;
        private String industryName;
        private Integer rankNo;
        private BigDecimal recommendationScore;
        private String reviewStatus;
        private String reviewStatusLabel;
        private Integer horizonDays;
        private BigDecimal excessPct;
        private String exceptionType;
        private String note;
    }

    /** 按自然周、自然月自动汇总正式推荐结果，复盘统计不反向修改历史推荐。 */
    @Data
    public static class RecommendationAttributionVO {
        private Boolean manualReviewAvailable = true;
        private String note;
        private List<AttributionPeriodVO> weekly = new ArrayList<>();
        private List<AttributionPeriodVO> monthly = new ArrayList<>();
    }

    @Data
    public static class AttributionPeriodVO {
        /** WEEK / MONTH。 */
        private String periodType;
        private String periodKey;
        private String periodLabel;
        private LocalDate startDate;
        private LocalDate endDate;
        /** 同一周期统一采用可用的最长成熟周期，避免混用T+5/T+10/T+20。 */
        private Integer evaluationHorizonDays;
        private Integer selectedCount = 0;
        private Integer maturedCount = 0;
        private BigDecimal maturityPct;
        /** 超额收益大于0.5%的正式推荐。 */
        private Integer effectiveCount = 0;
        /** 超额收益小于等于-0.5%的正式推荐。 */
        private Integer weakSelectedCount = 0;
        /** 人工标为暂不考虑或继续观察，随后超额收益大于0.5%的候选。 */
        private Integer missedStrongCount = 0;
        private BigDecimal hitRatePct;
        private BigDecimal averageExcessPct;
        private String conclusion;
        private List<NamedCountVO> effectiveIndustries = new ArrayList<>();
        private List<NamedCountVO> weakIndustries = new ArrayList<>();
        private List<NamedCountVO> weakReasons = new ArrayList<>();
    }

    @Data
    public static class ChallengerSummaryVO {
        private Boolean available = false;
        private String modelVersion;
        private Integer sampleCount = 0;
        private BigDecimal directionHitRatePct;
        private BigDecimal averagePredictionPct;
        private BigDecimal averageActualExcessPct;
        private String note;
    }

    /** 最近正式快照中按行业去重选出的10交易日只读观察篮子。 */
    @Data
    public static class TwoWeekTrialVO {
        private LocalDate snapshotDate;
        private Integer holdingTradingDays = 10;
        private Integer selectedCount = 0;
        private Integer industryCount = 0;
        private Integer maturedCount = 0;
        private BigDecimal maturityPct = BigDecimal.ZERO;
        /** EMPTY / OBSERVING / PARTIAL / COMPLETED。 */
        private String status = "EMPTY";
        private BigDecimal hitRatePct;
        private BigDecimal averageReturnPct;
        private BigDecimal averageBenchmarkPct;
        private BigDecimal averageExcessPct;
        private String note;
        private List<TwoWeekPositionVO> positions = new ArrayList<>();
    }

    @Data
    public static class TwoWeekPositionVO {
        private Long securityId;
        private String symbol;
        private String securityName;
        private String industryName;
        private Integer rankNo;
        private BigDecimal entryClose;
        private BigDecimal recommendationScore;
        private LocalDate outcomeTradeDate;
        private BigDecimal returnPct;
        private BigDecimal benchmarkPct;
        private BigDecimal excessPct;
        private String benchmarkType;
        /** OBSERVING / MATURED。 */
        private String status;
    }

    @Data
    public static class DriftSummaryVO {
        /** STABLE / WATCH / ALERT / INSUFFICIENT。 */
        private String status = "INSUFFICIENT";
        private String statusLabel;
        private Integer recentWindowDays = 0;
        private Integer baselineWindowDays = 0;
        private LocalDate baselineStartDate;
        private LocalDate baselineEndDate;
        private LocalDate recentStartDate;
        private LocalDate recentEndDate;
        private BigDecimal baselineAverageScore;
        private BigDecimal recentAverageScore;
        /** 推荐分均值变化，单位为分。 */
        private BigDecimal recommendationScoreShift;
        /** 推荐分均值变化相对基线标准差的倍数。 */
        private BigDecimal scoreStandardizedShift;
        /** 基线与近期行业占比分布的总变差距离，0-100%。 */
        private BigDecimal industryDistributionShiftPct;
        private Integer factorCoveredCount = 0;
        private Integer factorMissingCount = 0;
        private String note;
        private List<FactorDriftVO> factors = new ArrayList<>();
    }

    @Data
    public static class FactorDriftVO {
        private String factorCode;
        private String factorName;
        private Integer baselineSampleCount;
        private Integer recentSampleCount;
        /** 可用于计算5日RankIC的成熟样本数。 */
        private Integer baselineOutcomeSampleCount;
        private Integer recentOutcomeSampleCount;
        private BigDecimal baselineAverageScorePct;
        private BigDecimal recentAverageScorePct;
        private BigDecimal averageScoreShiftPct;
        /** 因子暴露与5日真实超额收益的横截面秩相关。 */
        private BigDecimal baselineOutcomeRankIc;
        private BigDecimal recentOutcomeRankIc;
        private BigDecimal outcomeRankIcChange;
        /** STABLE / WATCH / ALERT / INSUFFICIENT。 */
        private String status;
        private String note;
    }
}
