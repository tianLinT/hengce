package net.lab1024.sa.admin.module.business.quant.validation.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class LiveWeeklyComparisonVO {
    private LocalDate weekStart;
    private LocalDate weekEnd;
    private Integer tradeCount = 0;
    private Integer matchedCount = 0;
    private BigDecimal averageExecutionDeviationPct;
    private BigDecimal averageQuantityCompletionPct;
    private BigDecimal actualTurnover = BigDecimal.ZERO;
    private BigDecimal actualTotalFee = BigDecimal.ZERO;
}
