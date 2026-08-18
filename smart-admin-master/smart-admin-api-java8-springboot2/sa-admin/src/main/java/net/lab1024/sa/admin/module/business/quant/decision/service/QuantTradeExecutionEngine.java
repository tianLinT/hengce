package net.lab1024.sa.admin.module.business.quant.decision.service;

import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.BacktestForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantMarketRuleService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

/** Deterministic, conservative daily-bar execution rules shared by all backtests. */
@Component
public class QuantTradeExecutionEngine {

    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");
    private static final BigDecimal LOT_SIZE = new BigDecimal("100");

    private QuantMarketRuleService marketRuleService = new QuantMarketRuleService();

    @Autowired(required = false)
    public void setMarketRuleService(QuantMarketRuleService marketRuleService) {
        if (marketRuleService != null) this.marketRuleService = marketRuleService;
    }

    public Execution buy(QuantSecurityEntity security, QuantDailyQuoteEntity quote, LocalDate signalDate,
                         BigDecimal cash, BigDecimal currentQuantity, BigDecimal positionCost,
                         BigDecimal stopLoss, BacktestForm form) {
        Execution rejected = validateMarket(security, quote, signalDate, "BUY", form, null, null);
        if (rejected != null) return rejected;

        BigDecimal rawPrice = quote.getOpenPrice();
        BigDecimal fillPrice = rawPrice.multiply(BigDecimal.ONE.add(form.getSlippageRate()));
        BigDecimal currentMarketValue = fillPrice.multiply(currentQuantity);
        BigDecimal positionCapPct = form.getMaxSinglePositionPct().min(form.getMaxTotalPositionPct());
        BigDecimal positionCap = form.getInitialCapital().multiply(positionCapPct).divide(ONE_HUNDRED, 8, RoundingMode.DOWN);
        BigDecimal capacityAmount = positionCap.subtract(currentMarketValue).max(BigDecimal.ZERO);

        BigDecimal riskPerShare = fillPrice.subtract(stopLoss).max(BigDecimal.ZERO);
        BigDecimal riskCapacity = form.getInitialCapital().multiply(form.getRiskBudgetPct()).divide(ONE_HUNDRED, 8, RoundingMode.DOWN);
        if (currentQuantity.signum() > 0 && riskPerShare.signum() > 0) {
            riskCapacity = riskCapacity.subtract(riskPerShare.multiply(currentQuantity)).max(BigDecimal.ZERO);
        }
        BigDecimal byRisk = riskPerShare.signum() == 0 ? BigDecimal.ZERO : riskCapacity.divide(riskPerShare, 0, RoundingMode.DOWN);
        BigDecimal byPosition = capacityAmount.divide(fillPrice, 0, RoundingMode.DOWN);
        BigDecimal byCash = cash.divide(fillPrice, 0, RoundingMode.DOWN);
        BigDecimal byLiquidity = liquidityCapacity(quote, fillPrice, form);
        BigDecimal quantity = lotFloor(byRisk.min(byPosition).min(byCash).min(byLiquidity), security);
        while (quantity.signum() > 0) {
            BigDecimal amount = fillPrice.multiply(quantity);
            BigDecimal fee = buyFee(amount, form, security.getSecurityType());
            if (amount.add(fee).compareTo(cash) <= 0) {
                boolean partial = byLiquidity.compareTo(byRisk.min(byPosition).min(byCash)) < 0;
                String reason = currentQuantity.signum() == 0 ? "风险预算建仓" : "风险预算分批加仓";
                if (partial) reason = reason + "；受当日成交额限制缩量成交";
                return accepted(signalDate, quote.getTradeDate(), "BUY", quantity, fillPrice, fee, reason, partial);
            }
            quantity = reduceOneLot(quantity, security);
        }
        String reason = liquidityCapacity(quote, fillPrice, form).compareTo(LOT_SIZE) < 0 ? "当日成交额不足，按最大成交参与率无法成交一手"
                : capacityAmount.compareTo(fillPrice.multiply(LOT_SIZE)) < 0 ? "已达到单只或总仓位上限"
                : riskCapacity.compareTo(riskPerShare.multiply(LOT_SIZE)) < 0 ? "风险预算不足一手"
                : "可用资金不足一手（含最低佣金）";
        return rejected(signalDate, quote.getTradeDate(), "BUY", reason);
    }

    public Execution sell(QuantSecurityEntity security, QuantDailyQuoteEntity quote, LocalDate signalDate,
                          LocalDate lastBuyDate, BigDecimal requestedQuantity, BigDecimal rawPrice,
                          BacktestForm form, String reason) {
        boolean t0Allowed = marketRuleService.isT0Allowed(security);
        Execution rejected = validateMarket(security, quote, signalDate, "SELL", form, lastBuyDate, t0Allowed);
        if (rejected != null) return rejected;
        BigDecimal requested = lotFloor(requestedQuantity, security);
        if (requested.signum() <= 0) return rejected(signalDate, quote.getTradeDate(), "SELL", "可卖数量不足一手");
        BigDecimal fillPrice = rawPrice.multiply(BigDecimal.ONE.subtract(form.getSlippageRate()));
        BigDecimal byLiquidity = lotFloor(liquidityCapacity(quote, fillPrice, form), security);
        if (byLiquidity.signum() <= 0) return rejected(signalDate, quote.getTradeDate(), "SELL", "当日成交额不足，按最大成交参与率无法卖出一手");
        BigDecimal quantity = requested.min(byLiquidity);
        boolean partial = quantity.compareTo(requested) < 0;
        BigDecimal amount = fillPrice.multiply(quantity);
        String executionReason = partial ? reason + "；受当日成交额限制部分成交" : reason;
        return accepted(signalDate, quote.getTradeDate(), "SELL", quantity, fillPrice,
                sellFee(amount, form, security.getSecurityType()), executionReason, partial);
    }

    private Execution validateMarket(QuantSecurityEntity security, QuantDailyQuoteEntity quote, LocalDate signalDate,
                                     String side, BacktestForm form, LocalDate lastBuyDate, Boolean t0Allowed) {
        LocalDate orderDate = quote == null ? null : quote.getTradeDate();
        if (marketRuleService.isSuspendedLike(quote)) {
            return rejected(signalDate, orderDate, side, "停牌或没有有效成交价，订单顺延至下一交易日重新判断");
        }
        if ("SELL".equals(side) && lastBuyDate != null && lastBuyDate.equals(orderDate) && !Boolean.TRUE.equals(t0Allowed)) {
            return rejected(signalDate, orderDate, side, "T+1限制：当日买入数量不可卖出");
        }
        if ("BUY".equals(side) && marketRuleService.lockedLimitUp(security, quote)) {
            return rejected(signalDate, orderDate, side, "全天封涨停，按保守假设无法买入");
        }
        if ("SELL".equals(side) && marketRuleService.lockedLimitDown(security, quote)) {
            return rejected(signalDate, orderDate, side, "全天封跌停，按保守假设无法卖出");
        }
        return null;
    }

    public BigDecimal buyFee(BigDecimal amount, BacktestForm form, String securityType) {
        return commission(amount, form).add(transferFee(amount, form, securityType));
    }

    public BigDecimal sellFee(BigDecimal amount, BacktestForm form, String securityType) {
        BigDecimal fee = commission(amount, form).add(transferFee(amount, form, securityType));
        return "STOCK".equalsIgnoreCase(securityType) ? fee.add(amount.multiply(form.getStampDutyRate())) : fee;
    }

    private BigDecimal commission(BigDecimal amount, BacktestForm form) {
        if (amount.signum() <= 0) return BigDecimal.ZERO;
        return amount.multiply(form.getCommissionRate()).max(form.getMinimumCommission());
    }

    private BigDecimal transferFee(BigDecimal amount, BacktestForm form, String securityType) {
        return "STOCK".equalsIgnoreCase(securityType) ? amount.multiply(form.getTransferFeeRate()) : BigDecimal.ZERO;
    }

    private BigDecimal liquidityCapacity(QuantDailyQuoteEntity quote, BigDecimal fillPrice, BacktestForm form) {
        if (quote == null || !positive(fillPrice)) return BigDecimal.ZERO;
        BigDecimal participationPct = form.getMaxParticipationPct() == null ? new BigDecimal("5") : form.getMaxParticipationPct();
        if (participationPct.compareTo(BigDecimal.ZERO) <= 0) return BigDecimal.ZERO;
        BigDecimal tradableAmount = quote.getAmount();
        if (!positive(tradableAmount) && quote.getVolume() != null && quote.getVolume() > 0) {
            BigDecimal referencePrice = positive(quote.getClosePrice()) ? quote.getClosePrice() : quote.getOpenPrice();
            if (positive(referencePrice)) tradableAmount = referencePrice.multiply(BigDecimal.valueOf(quote.getVolume()));
        }
        if (!positive(tradableAmount)) return BigDecimal.ZERO;
        BigDecimal maxAmount = tradableAmount.multiply(participationPct).divide(ONE_HUNDRED, 8, RoundingMode.DOWN);
        return maxAmount.divide(fillPrice, 0, RoundingMode.DOWN);
    }

    private BigDecimal lotFloor(BigDecimal quantity, QuantSecurityEntity security) {
        if (marketRuleService.isBoardLotSecurity(security)) {
            return quantity.divide(LOT_SIZE, 0, RoundingMode.DOWN).multiply(LOT_SIZE);
        }
        return quantity.setScale(0, RoundingMode.DOWN);
    }

    private BigDecimal reduceOneLot(BigDecimal quantity, QuantSecurityEntity security) {
        return quantity.subtract(marketRuleService.isBoardLotSecurity(security) ? LOT_SIZE : BigDecimal.ONE).max(BigDecimal.ZERO);
    }

    private Execution accepted(LocalDate signalDate, LocalDate orderDate, String side, BigDecimal quantity,
                               BigDecimal price, BigDecimal fee, String reason) {
        return accepted(signalDate, orderDate, side, quantity, price, fee, reason, false);
    }

    private Execution accepted(LocalDate signalDate, LocalDate orderDate, String side, BigDecimal quantity,
                               BigDecimal price, BigDecimal fee, String reason, boolean partial) {
        Execution result = new Execution();
        result.setAccepted(true); result.setSignalDate(signalDate); result.setOrderDate(orderDate); result.setSide(side);
        result.setQuantity(quantity); result.setPrice(price); result.setFee(fee); result.setReason(reason); result.setPartial(partial);
        return result;
    }

    private Execution rejected(LocalDate signalDate, LocalDate orderDate, String side, String reason) {
        Execution result = new Execution();
        result.setAccepted(false); result.setSignalDate(signalDate); result.setOrderDate(orderDate); result.setSide(side);
        result.setQuantity(BigDecimal.ZERO); result.setFee(BigDecimal.ZERO); result.setReason(reason);
        return result;
    }

    private boolean positive(BigDecimal value) {
        return value != null && value.signum() > 0;
    }

    @Data
    public static class Execution {
        private boolean accepted;
        private boolean partial;
        private LocalDate signalDate;
        private LocalDate orderDate;
        private String side;
        private BigDecimal quantity;
        private BigDecimal price;
        private BigDecimal fee;
        private String reason;
    }
}