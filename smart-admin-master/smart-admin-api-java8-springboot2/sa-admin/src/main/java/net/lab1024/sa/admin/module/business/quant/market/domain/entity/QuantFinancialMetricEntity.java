package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("t_quant_financial_metric")
public class QuantFinancialMetricEntity {

    @TableId(type = IdType.AUTO)
    private Long financialMetricId;
    private Long securityId;
    private LocalDate reportDate;
    private LocalDate disclosureDate;
    private BigDecimal roePct;
    private BigDecimal revenueGrowthPct;
    private BigDecimal netProfitGrowthPct;
    private BigDecimal grossMarginPct;
    private BigDecimal netMarginPct;
    private BigDecimal debtRatioPct;
    private BigDecimal operatingCashRevenueRatio;
    private String industryName;
    private String provider;
    private LocalDateTime sourceFetchedAt;
    private LocalDateTime updateTime;
}
