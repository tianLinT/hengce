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
    /** 生成研究基线和冻结前向证据的策略版本，晋级时必须与目标版本一致。 */
    private Long strategyVersionId;
    /** 冻结研究基线实际使用的统一因子配置指纹。 */
    private String factorConfigFingerprint;
    private String baselineMethodVersion;
    private String checksumProtocolVersion;
    private String baselineConfigurationChecksum;
    private String baselineEvidenceChecksum;
    /** 本次冻结前向完整结果的SHA-256，人工审核前必须重新校验。 */
    private String evidenceChecksum;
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
