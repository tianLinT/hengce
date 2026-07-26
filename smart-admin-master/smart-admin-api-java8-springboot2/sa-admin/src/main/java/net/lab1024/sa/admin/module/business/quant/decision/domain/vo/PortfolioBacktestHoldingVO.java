package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class PortfolioBacktestHoldingVO {
    private LocalDate tradeDate;
    private Long securityId;
    private String symbol;
    private String securityName;
    private BigDecimal quantity;
    private BigDecimal averageCost;
    private BigDecimal closePrice;
    private BigDecimal marketValue;
    private BigDecimal unrealizedProfit;
    private BigDecimal positionPct;
}
