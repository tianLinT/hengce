package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;
import java.math.BigDecimal;

@Data
public class BatchBacktestItemVO {
    private Long securityId;
    private String symbol;
    private String securityName;
    private String securityType;
    private BigDecimal strategyReturnPct;
    private BigDecimal benchmarkReturnPct;
    private BigDecimal excessReturnPct;
    private BigDecimal maxDrawdownPct;
    private BigDecimal winRatePct;
    private Integer tradeCount;
    private Boolean profitable;
    private Boolean outperform;
}
