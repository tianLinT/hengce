package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 参数推荐候选的轻量组合回测摘要。 */
@Data
public class QuantFactorRecommendationBacktestVO {
    private String scopeCode;
    private String scopeName;
    private LocalDate startDate;
    private LocalDate endDate;
    private Integer securityCount;
    private Integer sampleDays;
    private BigDecimal totalReturnPct;
    private BigDecimal annualizedReturnPct;
    private BigDecimal maxDrawdownPct;
    /** 权益曲线日胜率：当日总权益高于上一交易日的比例，不等同于单笔交易胜率。 */
    private BigDecimal equityWinRatePct;
    /** 盈亏比代理：复用组合回测 ProfitFactor，即已实现盈利 / 已实现亏损。 */
    private BigDecimal profitLossRatio;
    private Integer tradeCount;
    private BigDecimal benchmarkReturnPct;
    private BigDecimal excessReturnPct;
    private String evaluationNote;
}
