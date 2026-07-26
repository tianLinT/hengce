package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class PortfolioBacktestPointVO {
    private LocalDate tradeDate;
    private BigDecimal cash;
    private BigDecimal marketValue;
    private BigDecimal totalEquity;
    private BigDecimal positionPct;
    private Integer positionCount;
    private BigDecimal benchmarkEquity;
}
