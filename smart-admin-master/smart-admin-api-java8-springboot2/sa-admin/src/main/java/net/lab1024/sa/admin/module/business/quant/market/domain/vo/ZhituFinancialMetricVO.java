package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class ZhituFinancialMetricVO {
    private LocalDate reportDate;
    private LocalDate disclosureDate;
    private BigDecimal roePct;
    private BigDecimal revenueGrowthPct;
    private BigDecimal netProfitGrowthPct;
    private BigDecimal grossMarginPct;
    private BigDecimal netMarginPct;
    private BigDecimal debtRatioPct;
    private BigDecimal operatingCashRevenueRatio;
}
