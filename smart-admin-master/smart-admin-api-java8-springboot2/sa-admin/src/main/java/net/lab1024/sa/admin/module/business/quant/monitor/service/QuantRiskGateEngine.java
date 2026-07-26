package net.lab1024.sa.admin.module.business.quant.monitor.service;

import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.vo.QuantRiskGateResult;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Component
public class QuantRiskGateEngine {

    public QuantRiskGateResult evaluate(Input input) {
        QuantRiskGateResult result = new QuantRiskGateResult();
        if (input.isPolicyEnabled()) {
            evaluateData(input, result);
            if (input.getConsecutiveTaskFailures() >= input.getTaskFailureThreshold()) {
                result.block("TASK_FAILURE", "TASK", "CRITICAL",
                        "日K同步任务已连续失败" + input.getConsecutiveTaskFailures() + "次，达到暂停阈值");
            }
            if (input.isAccountPresent()) {
                if (!"ACTIVE".equals(input.getAccountStatus())) {
                    result.block("ACCOUNT_PAUSED", "ACCOUNT", "CRITICAL", "模拟账户不是启用状态，暂停新增买入");
                }
                if (input.getDailyReturnPct().compareTo(input.getMaxDailyLossPct().negate()) <= 0) {
                    result.block("DAILY_LOSS", "ACCOUNT", "CRITICAL",
                            "模拟账户单日收益" + input.getDailyReturnPct().stripTrailingZeros().toPlainString()
                                    + "%已触及-" + input.getMaxDailyLossPct().stripTrailingZeros().toPlainString() + "%限制");
                }
                if (input.getDrawdownPct().compareTo(input.getMaxDrawdownPct()) >= 0) {
                    result.block("MAX_DRAWDOWN", "ACCOUNT", "CRITICAL",
                            "模拟账户最大回撤" + input.getDrawdownPct().stripTrailingZeros().toPlainString()
                                    + "%已达到" + input.getMaxDrawdownPct().stripTrailingZeros().toPlainString() + "%限制");
                }
                if (input.getConsecutiveLosses() >= input.getMaxConsecutiveLosses()) {
                    result.block("CONSECUTIVE_LOSSES", "ACCOUNT", "WARNING",
                            "模拟账户已连续亏损" + input.getConsecutiveLosses() + "笔，达到暂停阈值");
                }
            }
        }
        if ("PAUSED".equals(input.getStrategyState()) || "RETIRED".equals(input.getStrategyState())) {
            result.block("STRATEGY_" + input.getStrategyState(), "STRATEGY", "CRITICAL",
                    "策略状态为" + ("PAUSED".equals(input.getStrategyState()) ? "已暂停" : "已停用") + "，禁止新增买入");
        }
        return result;
    }

    private void evaluateData(Input input, QuantRiskGateResult result) {
        if (!input.isQuoteDataPresent() || input.getExpectedTradeDateText() == null) {
            result.block("DATA_NOT_READY", "DATA", "CRITICAL", "尚无可确认新鲜度的前复权日K或交易日历数据");
        } else if (input.getStaleTradingDays() > input.getMaxStaleTradingDays()) {
            result.block("DATA_STALE", "DATA", "CRITICAL",
                    "最新日K落后预期交易日" + input.getStaleTradingDays() + "个交易日，超过" + input.getMaxStaleTradingDays() + "日限制");
        }
        if (input.getQualityTotalCount() == 0) {
            result.block("QUALITY_NOT_CHECKED", "DATA", "CRITICAL", "尚未生成A股及ETF数据质量检查结果");
        } else if (input.getCompleteRatioPct().compareTo(input.getMinCompleteRatioPct()) < 0) {
            result.block("QUALITY_INCOMPLETE", "DATA", "WARNING",
                    "数据完整率" + input.getCompleteRatioPct().stripTrailingZeros().toPlainString()
                            + "%低于" + input.getMinCompleteRatioPct().stripTrailingZeros().toPlainString() + "%要求");
        }
    }

    @Data
    public static class Input {
        private boolean policyEnabled = true;
        private boolean quoteDataPresent;
        private String expectedTradeDateText;
        private int staleTradingDays;
        private int maxStaleTradingDays = 1;
        private int qualityTotalCount;
        private BigDecimal completeRatioPct = BigDecimal.ZERO;
        private BigDecimal minCompleteRatioPct = new BigDecimal("90");
        private int consecutiveTaskFailures;
        private int taskFailureThreshold = 3;
        private boolean accountPresent;
        private String accountStatus = "ACTIVE";
        private BigDecimal dailyReturnPct = BigDecimal.ZERO;
        private BigDecimal maxDailyLossPct = new BigDecimal("3");
        private BigDecimal drawdownPct = BigDecimal.ZERO;
        private BigDecimal maxDrawdownPct = new BigDecimal("15");
        private int consecutiveLosses;
        private int maxConsecutiveLosses = 5;
        private String strategyState;
    }
}
