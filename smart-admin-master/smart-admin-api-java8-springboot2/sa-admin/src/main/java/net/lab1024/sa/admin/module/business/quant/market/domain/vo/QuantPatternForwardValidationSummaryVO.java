package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** K线形态已落库验证事件的前向样本池统计。 */
@Data
public class QuantPatternForwardValidationSummaryVO {

    private Long securityId;
    private String period;
    private String adjustType;
    private Integer runCount = 0;
    private Integer sampleCount = 0;
    private Integer unresolvedCount = 0;
    private Integer duplicateExcludedCount = 0;
    private BigDecimal hitRatePct = BigDecimal.ZERO;
    private BigDecimal averageDirectionReturnPct = BigDecimal.ZERO;
    private BigDecimal falseBreakoutRatePct = BigDecimal.ZERO;
    private LocalDateTime lastRunTime;
    private String conclusion;
    private String conclusionLabel;
    private String note;
    private List<RecentRun> recentRuns = new ArrayList<>();
    private List<RegimeStat> regimeStats = new ArrayList<>();
    private List<PatternRegimeStat> patternRegimeStats = new ArrayList<>();
    private List<PatternRegimeStat> riskPatternRegimeStats = new ArrayList<>();
    private List<FailureReasonStat> failureReasonStats = new ArrayList<>();
    private List<TimeSegmentStat> timeSegmentStats = new ArrayList<>();

    @Data
    public static class RecentRun {
        private Long runId;
        private String symbol;
        private String securityName;
        private String period;
        private String configVersion;
        private LocalDate startDate;
        private LocalDate endDate;
        private Integer sampleCount;
        private BigDecimal hitRatePct;
        private BigDecimal averageDirectionReturnPct;
        private BigDecimal falseBreakoutRatePct;
        private String conclusionLabel;
        private LocalDateTime createTime;
    }

    @Data
    public static class RegimeStat {
        private String marketRegime;
        private String marketRegimeLabel;
        private Integer sampleCount = 0;
        private Integer targetHitCount = 0;
        private Integer invalidatedCount = 0;
        private Integer horizonCount = 0;
        private BigDecimal hitRatePct = BigDecimal.ZERO;
        private BigDecimal averageDirectionReturnPct = BigDecimal.ZERO;
        private BigDecimal falseBreakoutRatePct = BigDecimal.ZERO;
        private Integer averageConfidence = 0;
        private LocalDate lastConfirmationDate;
        private String conclusion;
    }

    @Data
    public static class PatternRegimeStat extends RegimeStat {
        private String patternType;
        private String patternName;
        private String direction;
    }

    @Data
    public static class FailureReasonStat {
        private String reasonCode;
        private String reasonLabel;
        private Integer count = 0;
        private BigDecimal sharePct = BigDecimal.ZERO;
        private BigDecimal averageDirectionReturnPct = BigDecimal.ZERO;
        private LocalDate lastConfirmationDate;
    }

    @Data
    public static class TimeSegmentStat extends RegimeStat {
        private Integer segmentNo;
        private String segmentLabel;
        private LocalDate startDate;
        private LocalDate endDate;
    }
}
