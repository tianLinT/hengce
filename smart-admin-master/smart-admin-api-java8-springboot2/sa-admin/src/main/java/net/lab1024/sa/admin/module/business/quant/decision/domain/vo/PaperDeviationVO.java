package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;

@Data
public class PaperDeviationVO {
    private Integer orderCount;
    private Integer filledOrderCount;
    private BigDecimal fillRatePct;
    private Integer completedSellCount;
    private BigDecimal paperReturnPct;
    private BigDecimal paperMaxDrawdownPct;
    private BigDecimal configuredSlippagePct;
    private BigDecimal rollingAverageReturnPct;
    private BigDecimal rollingAverageMaxDrawdownPct;
    private String comparisonNote;
}
