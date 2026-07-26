package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class BacktestOrderVO {
    private LocalDate signalDate;
    private LocalDate orderDate;
    private String side;
    private String status;
    private BigDecimal requestedQuantity;
    private BigDecimal filledQuantity;
    private BigDecimal fillPrice;
    private BigDecimal fee;
    private String reason;
}
