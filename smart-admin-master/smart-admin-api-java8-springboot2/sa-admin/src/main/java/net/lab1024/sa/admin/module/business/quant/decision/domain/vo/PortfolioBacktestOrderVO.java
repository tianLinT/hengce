package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class PortfolioBacktestOrderVO {
    private LocalDate signalDate;
    private LocalDate tradeDate;
    private Long securityId;
    private String symbol;
    private String securityName;
    private String side;
    private String status;
    private BigDecimal requestedQuantity;
    private BigDecimal filledQuantity;
    private BigDecimal fillPrice;
    private BigDecimal amount;
    private BigDecimal fee;
    private Integer score;
    private String reason;
}
