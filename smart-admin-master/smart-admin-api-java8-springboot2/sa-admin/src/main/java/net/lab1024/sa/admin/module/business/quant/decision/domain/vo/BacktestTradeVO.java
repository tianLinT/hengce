package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class BacktestTradeVO {
    private LocalDate buyDate;
    private LocalDate signalDate;
    private BigDecimal buyPrice;
    private LocalDate sellDate;
    private BigDecimal sellPrice;
    private BigDecimal quantity;
    private BigDecimal buyFee;
    private BigDecimal sellFee;
    private BigDecimal totalFee;
    private BigDecimal costBasis;
    private BigDecimal stopLoss;
    private BigDecimal plannedRiskAmount;
    private Integer holdingDays;
    private BigDecimal profitAmount;
    private BigDecimal returnPct;
    private String exitReason;
}
