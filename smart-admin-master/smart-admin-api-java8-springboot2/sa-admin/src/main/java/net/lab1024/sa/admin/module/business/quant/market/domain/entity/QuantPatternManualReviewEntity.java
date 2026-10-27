package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** K线形态人工复核留痕。 */
@Data
@TableName("t_quant_pattern_manual_review")
public class QuantPatternManualReviewEntity {

    @TableId(type = IdType.AUTO)
    private Long reviewId;
    private Long employeeId;
    /** MANUAL or AUTO_STRATIFIED_SAMPLE. */
    private String reviewSource;
    private Long sampleTaskId;
    private String sampleStrata;
    private Long securityId;
    private String symbol;
    private String securityName;
    private String securityType;
    private String period;
    private String adjustType;
    private LocalDate analysisDate;
    private String patternType;
    private String patternName;
    private String direction;
    private String signalState;
    private Integer confidence;
    private String reviewConclusion;
    private String reviewConclusionLabel;
    private String reliabilityStatus;
    private String reliabilityLabel;
    private Integer reliabilitySampleCount;
    private BigDecimal reliabilityHitRatePct;
    private BigDecimal reliabilityAverageReturnPct;
    private BigDecimal reliabilityFalseBreakoutRatePct;
    private BigDecimal riskRewardRatio;
    private String factorAlignmentStatus;
    private Integer factorScore;
    private String higherPeriodStatus;
    private String marketRegime;
    private LocalDate forward5Date;
    private BigDecimal forward5ReturnPct;
    private BigDecimal forward5DirectionReturnPct;
    private Boolean forward5MaturedFlag;
    private LocalDate forward10Date;
    private BigDecimal forward10ReturnPct;
    private BigDecimal forward10DirectionReturnPct;
    private Boolean forward10MaturedFlag;
    private LocalDate forward20Date;
    private BigDecimal forward20ReturnPct;
    private BigDecimal forward20DirectionReturnPct;
    private Boolean forward20MaturedFlag;
    private LocalDateTime forwardUpdateTime;
    private String reviewNote;
    private String snapshotJson;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
