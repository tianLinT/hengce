package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 因子横向分位。
 */
@Data
public class QuantFactorPercentileVO {
    private String factorCode;
    private String factorName;
    private Integer score;
    private Integer maxScore;
    /** 0-100，越高表示在同类标的中越靠前。 */
    private BigDecimal marketPercentile;
    /** MARKET_STOCK / MARKET_ETF / MARKET_ALL。 */
    private String scopeType;
    private String scopeName;
    private Integer sampleCount;
    private String note;
}