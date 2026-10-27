package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Frozen, research-only forward checkpoint for the historical challenger champion. */
@Data
public class ResearchChampionForwardResultVO {

    private String protocolVersion;
    private Long baselineValidationRunId;
    private String baselineMethodVersion;
    private Boolean researchOnly = true;
    private Boolean productionScoreChanged = false;
    private String securityType;
    private LocalDate baselineEndDate;
    private LocalDate observationStartDate;
    private LocalDate observationEndDate;
    private Integer sampleSecurityCount;
    private Integer observedTradingDayCount;
    private Integer labelMaturityTradingDays;
    private String candidateCode;
    private String candidateName;
    private Integer topKCount;
    private Integer topKIndustryCap;
    private String confidenceGateCode;
    private String confidenceGateName;
    private BigDecimal confidenceThreshold;
    private Integer availableDateCount;
    private Integer retainedDateCount;
    private BigDecimal retainedDatePct;
    private Integer checkpointTradingDays;
    private String checkpointStatus;
    private String checkpointStatusLabel;
    private Boolean allHorizonsQualified;
    private String conclusion;
    private String note;
    private LocalDateTime generatedTime;
    private List<FactorLayerValidationResultVO.TechnicalChallengerSegmentVO> horizonResults = new ArrayList<>();
    private ResearchPortfolioObservationVO portfolioObservation;
}
