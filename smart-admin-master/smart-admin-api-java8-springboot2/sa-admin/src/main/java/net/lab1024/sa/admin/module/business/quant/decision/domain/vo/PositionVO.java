package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
public class PositionVO {
    private Long positionId;
    private Long securityId;
    private String symbol;
    private String securityName;
    private String securityType;
    private String market;
    private BigDecimal quantity;
    private BigDecimal availableQuantity;
    private BigDecimal costPrice;
    private BigDecimal positionAmount;
    private LocalDate firstBuyDate;
    private String remark;
    private BigDecimal currentPrice;
    private BigDecimal marketValue;
    private BigDecimal profitAmount;
    private BigDecimal profitPct;
    private BigDecimal positionPct;
    private LocalDateTime quoteTime;
    private Boolean delayedFlag;
}
