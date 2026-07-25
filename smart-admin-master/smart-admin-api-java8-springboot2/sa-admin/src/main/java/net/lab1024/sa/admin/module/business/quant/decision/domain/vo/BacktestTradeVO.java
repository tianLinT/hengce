package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class BacktestTradeVO {
    private LocalDate buyDate;
    private BigDecimal buyPrice;
    private LocalDate sellDate;
    private BigDecimal sellPrice;
    private BigDecimal quantity;
    private BigDecimal profitAmount;
    private BigDecimal returnPct;
    private String exitReason;
}
