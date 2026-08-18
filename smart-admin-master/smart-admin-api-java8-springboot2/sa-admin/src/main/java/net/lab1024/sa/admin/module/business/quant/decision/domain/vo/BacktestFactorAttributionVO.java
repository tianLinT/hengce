package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 单股回测因子收益归因。
 *
 * <p>基础版按入场时各因子得分占比分摊每笔交易盈亏，用于识别哪些因子更容易把策略带入盈利或亏损交易。</p>
 */
@Data
public class BacktestFactorAttributionVO {
    private String factorCode;
    private String factorName;
    private Integer tradeCount;
    private BigDecimal avgEntryScore;
    private BigDecimal profitAmount;
    private BigDecimal profitPct;
    private BigDecimal contributionPct;
    private String conclusion;
}