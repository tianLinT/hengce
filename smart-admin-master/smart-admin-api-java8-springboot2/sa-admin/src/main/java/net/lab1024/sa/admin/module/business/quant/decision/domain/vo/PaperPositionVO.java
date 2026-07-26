package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class PaperPositionVO {
    private Long securityId;
    private String symbol;
    private String securityName;
    private BigDecimal quantity;
    private BigDecimal availableQuantity;
    private BigDecimal averageCost;
    private BigDecimal latestPrice;
    private BigDecimal marketValue;
    private BigDecimal unrealizedProfit;
    private BigDecimal positionPct;
    private LocalDate latestBuyDate;
}
