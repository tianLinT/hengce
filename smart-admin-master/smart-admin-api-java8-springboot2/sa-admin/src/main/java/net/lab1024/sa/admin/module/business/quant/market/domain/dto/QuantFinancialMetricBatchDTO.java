package net.lab1024.sa.admin.module.business.quant.market.domain.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** 指定报告期的全市场标准财务指标批次。 */
@Data
public class QuantFinancialMetricBatchDTO {
    private String provider;
    private String source;
    private LocalDate reportDate;
    private LocalDateTime dataTime;
    private Integer itemCount;
    private List<String> warnings = new ArrayList<>();
    private List<MetricItem> items = new ArrayList<>();

    @Data
    public static class MetricItem {
        private String code;
        private String name;
        private LocalDate reportDate;
        private BigDecimal roePct;
        private BigDecimal revenueGrowthPct;
        private BigDecimal netProfitGrowthPct;
        private BigDecimal grossMarginPct;
        private BigDecimal netMarginPct;
        private BigDecimal debtRatioPct;
        private BigDecimal operatingCashRevenueRatio;
        private String industryName;
    }
}
