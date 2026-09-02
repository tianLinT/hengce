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
}