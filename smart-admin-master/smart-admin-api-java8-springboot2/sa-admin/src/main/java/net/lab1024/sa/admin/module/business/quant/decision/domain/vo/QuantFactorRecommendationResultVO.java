package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantFinancialDataAuditVO;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** 因子参数推荐结果。 */
@Data
public class QuantFactorRecommendationResultVO {
    private Long recommendationRunId;
    private LocalDateTime generatedTime;
    private String evidenceSummary;
    private String activeVersionName;
    private LocalDate dataCutoffDate;
    private LocalDate trainingStartDate;
    private LocalDate trainingEndDate;
    private String methodVersion;
    private String codeVersion;
    private Boolean observationOnly = true;
    /** BLOCKED / READY_FOR_VALIDATION。 */
    private String readinessStatus;
    private String readinessLabel;
    private Boolean recommendationAvailable = false;
    private Integer listedStockCount = 0;
    private Integer financialCoveredStockCount = 0;
    private BigDecimal financialCoveragePct = BigDecimal.ZERO;
    private BigDecimal minimumFinancialCoveragePct = new BigDecimal("70.00");
    private Boolean fundamentalWeightSearchEnabled = false;
    private String fundamentalWeightSearchNote;
    private QuantFinancialDataAuditVO financialDataAudit;
    private Integer availableFactorEvidenceCount = 0;
    private Integer negativeFactorCount = 0;
    private List<String> negativeFactorCodes = new ArrayList<>();
    private Boolean trainingQualified = false;
    private String trainingStatus;
    private Boolean fixedHoldoutQualified = false;
    private String fixedHoldoutStatus;
    private String walkForwardConclusion;
    private Boolean walkForwardQualified = false;
    private Integer walkForwardWindowCount = 0;
    private Integer walkForwardQualifiedWindowCount = 0;
    private List<String> blockingReasons = new ArrayList<>();
    private List<String> readinessWarnings = new ArrayList<>();
    private List<String> nextActions = new ArrayList<>();
    private List<QuantFactorRecommendationVO> recommendations = new ArrayList<>();
}
