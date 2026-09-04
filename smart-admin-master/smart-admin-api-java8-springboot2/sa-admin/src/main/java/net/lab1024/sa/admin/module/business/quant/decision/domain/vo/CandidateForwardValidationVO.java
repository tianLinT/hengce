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
    private BigDecimal averageIndustryConcentrationPct;
    private BigDecimal maximumIndustryConcentrationPct;
    private String conclusion;
    private String note;
    private LocalDateTime generatedTime;
    private List<HorizonSummaryVO> horizons = new ArrayList<>();
    private List<DailyTrendVO> dailyTrends = new ArrayList<>();
    private List<NamedCountVO> invalidationReasons = new ArrayList<>();
    private List<NamedCountVO> topIndustries = new ArrayList<>();
    private ChallengerSummaryVO challenger = new ChallengerSummaryVO();
    private DriftSummaryVO drift = new DriftSummaryVO();

    @Data
    public static class HorizonSummaryVO {
        private Integer holdingDays;
        private Integer sampleCount;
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
    public static class ChallengerSummaryVO {
        private Boolean available = false;
        private String modelVersion;
        private Integer sampleCount = 0;
        private BigDecimal directionHitRatePct;
        private BigDecimal averagePredictionPct;
        private BigDecimal averageActualExcessPct;
        private String note;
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
