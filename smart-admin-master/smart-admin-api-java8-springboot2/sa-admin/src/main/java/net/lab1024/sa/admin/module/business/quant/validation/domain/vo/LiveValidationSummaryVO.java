package net.lab1024.sa.admin.module.business.quant.validation.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Data
public class LiveValidationSummaryVO {
    private Integer tradeCount = 0;
    private Integer matchedCount = 0;
    private Integer unmatchedCount = 0;
    private BigDecimal matchRatePct = BigDecimal.ZERO;
    private BigDecimal averageExecutionDeviationPct;
    private BigDecimal averageQuantityCompletionPct;
    private BigDecimal averageFeeRateDeviationPct;
    private BigDecimal actualTurnover = BigDecimal.ZERO;
    private BigDecimal actualTotalFee = BigDecimal.ZERO;
    private BigDecimal plannedCapitalLimit = BigDecimal.ZERO;
    private BigDecimal netCashOutflow = BigDecimal.ZERO;
    private Integer daysAtCurrentStage = 0;
    private LocalDate earliestStageReviewDate;
    private Boolean stageReviewReady = false;
    private List<String> warnings = new ArrayList<>();
}
