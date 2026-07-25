package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class BacktestPointVO {
    private LocalDate tradeDate;
    private BigDecimal strategyEquity;
    private BigDecimal benchmarkEquity;
}
