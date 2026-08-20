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
    /** 行业内 0-100 分位；行业缺失或样本不足时为空。 */
    private BigDecimal industryPercentile;
    /** 风格内 0-100 分位；风格缺失或样本不足时为空。 */
    private BigDecimal stylePercentile;
    /** MARKET_STOCK / MARKET_ETF / MARKET_ALL。 */
    private String scopeType;
    private String scopeName;
    private Integer sampleCount;
    private String industryScopeName;
    private Integer industrySampleCount;
    private String styleScopeName;
    private Integer styleSampleCount;
    private String note;
}