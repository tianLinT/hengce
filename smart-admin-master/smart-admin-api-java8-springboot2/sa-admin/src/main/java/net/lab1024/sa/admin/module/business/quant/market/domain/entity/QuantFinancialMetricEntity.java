package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 证券财务指标实体，按报告期保存基本面因子及其数据来源。
 */
@Data
@TableName("t_quant_financial_metric")
public class QuantFinancialMetricEntity {

    /**
     * 财务指标记录主键。
     */
    @TableId(type = IdType.AUTO)
    private Long financialMetricId;
    /**
     * 证券主键。
     */
    private Long securityId;
    /**
     * 财务报告期截止日期。
     */
    private LocalDate reportDate;
    /**
     * 财务报告披露日期。
     */
    private LocalDate disclosureDate;
    /**
     * 净资产收益率，单位为百分比。
     */
    private BigDecimal roePct;
    /**
     * 营业收入同比增长率，单位为百分比。
     */
    private BigDecimal revenueGrowthPct;
    /**
     * 归母净利润同比增长率，单位为百分比。
     */
    private BigDecimal netProfitGrowthPct;
    /**
     * 销售毛利率，单位为百分比。
     */
    private BigDecimal grossMarginPct;
    /**
     * 销售净利率，单位为百分比。
     */
    private BigDecimal netMarginPct;
    /**
     * 资产负债率，单位为百分比。
     */
    private BigDecimal debtRatioPct;
    /**
     * 经营活动现金流量净额与营业收入的比值。
     */
    private BigDecimal operatingCashRevenueRatio;
    /**
     * 指标所属证券的行业名称。
     */
    private String industryName;
    /**
     * 外部数据提供方代码。
     */
    private String provider;
    /**
     * 该批指标从数据源获取的时间。
     */
    private LocalDateTime sourceFetchedAt;
    /**
     * 记录最后更新时间。
     */
    private LocalDateTime updateTime;
}
