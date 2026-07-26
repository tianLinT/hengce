package net.lab1024.sa.admin.module.business.quant.decision.service;

import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.BacktestForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantLimitPriceLookup;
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

    @Autowired(required = false)
    private QuantLimitPriceLookup limitPriceLookup;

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
        BigDecimal quantity = lotFloor(byRisk.min(byPosition).min(byCash), security.getSecurityType());
        while (quantity.signum() > 0) {
            BigDecimal amount = fillPrice.multiply(quantity);
            BigDecimal fee = buyFee(amount, form, security.getSecurityType());
            if (amount.add(fee).compareTo(cash) <= 0) {
                return accepted(signalDate, quote.getTradeDate(), "BUY", quantity, fillPrice, fee,
                        currentQuantity.signum() == 0 ? "风险预算建仓" : "风险预算分批加仓");
            }
            quantity = reduceOneLot(quantity, security.getSecurityType());
        }
        String reason = capacityAmount.compareTo(fillPrice.multiply(LOT_SIZE)) < 0 ? "已达到单只或总仓位上限"
                : riskCapacity.compareTo(riskPerShare.multiply(LOT_SIZE)) < 0 ? "风险预算不足一手"
                : "可用资金不足一手（含最低佣金）";
        return rejected(signalDate, quote.getTradeDate(), "BUY", reason);
    }

    public Execution sell(QuantSecurityEntity security, QuantDailyQuoteEntity quote, LocalDate signalDate,
                          LocalDate lastBuyDate, BigDecimal requestedQuantity, BigDecimal rawPrice,
                          BacktestForm form, String reason) {
        boolean t0Allowed = "ETF".equalsIgnoreCase(security.getSecurityType()) && Boolean.TRUE.equals(security.getT0AllowedFlag());
        Execution rejected = validateMarket(security, quote, signalDate, "SELL", form, lastBuyDate, t0Allowed);
        if (rejected != null) return rejected;
        BigDecimal quantity = lotFloor(requestedQuantity, security.getSecurityType());
        if (quantity.signum() <= 0) return rejected(signalDate, quote.getTradeDate(), "SELL", "可卖数量不足一手");
        BigDecimal fillPrice = rawPrice.multiply(BigDecimal.ONE.subtract(form.getSlippageRate()));
        BigDecimal amount = fillPrice.multiply(quantity);
        return accepted(signalDate, quote.getTradeDate(), "SELL", quantity, fillPrice,
                sellFee(amount, form, security.getSecurityType()), reason);
    }

    private Execution validateMarket(QuantSecurityEntity security, QuantDailyQuoteEntity quote, LocalDate signalDate,
                                     String side, BacktestForm form, LocalDate lastBuyDate, Boolean t0Allowed) {
        LocalDate orderDate = quote.getTradeDate();
        if (quote.getOpenPrice() == null || quote.getOpenPrice().signum() <= 0 || quote.getHighPrice() == null
                || quote.getLowPrice() == null || quote.getVolume() == null || quote.getVolume() <= 0) {
            return rejected(signalDate, orderDate, side, "停牌或没有有效成交价，订单顺延至下一交易日重新判断");
        }
        if ("SELL".equals(side) && lastBuyDate != null && lastBuyDate.equals(orderDate) && !Boolean.TRUE.equals(t0Allowed)) {
            return rejected(signalDate, orderDate, side, "T+1限制：当日买入数量不可卖出");
        }
        BigDecimal previousClose = quote.getPrevClose();
        if (previousClose != null && previousClose.signum() > 0 && "STOCK".equalsIgnoreCase(security.getSecurityType())) {
            QuantLimitPriceLookup.LimitPrice exact = limitPriceLookup == null ? null
                    : limitPriceLookup.find(security.getSecurityId(), orderDate);
            BigDecimal rate = limitRate(security);
            BigDecimal upper = exact == null ? previousClose.multiply(BigDecimal.ONE.add(rate)).setScale(2, RoundingMode.HALF_UP)
                    : exact.getUpper();
            BigDecimal lower = exact == null ? previousClose.multiply(BigDecimal.ONE.subtract(rate)).setScale(2, RoundingMode.HALF_UP)
                    : exact.getLower();
            if ("BUY".equals(side) && quote.getOpenPrice().compareTo(upper) >= 0 && quote.getLowPrice().compareTo(upper) >= 0) {
                return rejected(signalDate, orderDate, side, "全天封涨停，按保守假设无法买入");
            }
            if ("SELL".equals(side) && quote.getOpenPrice().compareTo(lower) <= 0 && quote.getHighPrice().compareTo(lower) <= 0) {
                return rejected(signalDate, orderDate, side, "全天封跌停，按保守假设无法卖出");
            }
        }
        return null;
    }

    private BigDecimal limitRate(QuantSecurityEntity security) {
        String name = security.getSecurityName() == null ? "" : security.getSecurityName().toUpperCase();
        String code = security.getCode() == null ? "" : security.getCode();
        if (name.contains("ST")) return new BigDecimal("0.05");
        if (code.startsWith("300") || code.startsWith("301") || code.startsWith("688") || code.startsWith("689")) {
            return new BigDecimal("0.20");
        }
        if ("BJ".equalsIgnoreCase(security.getMarket()) || code.startsWith("8") || code.startsWith("4")) {
            return new BigDecimal("0.30");
        }
        return new BigDecimal("0.10");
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

    private BigDecimal lotFloor(BigDecimal quantity, String securityType) {
        if ("STOCK".equalsIgnoreCase(securityType) || "ETF".equalsIgnoreCase(securityType)) {
            return quantity.divide(LOT_SIZE, 0, RoundingMode.DOWN).multiply(LOT_SIZE);
        }
        return quantity.setScale(0, RoundingMode.DOWN);
    }

    private BigDecimal reduceOneLot(BigDecimal quantity, String securityType) {
        return quantity.subtract(("STOCK".equalsIgnoreCase(securityType) || "ETF".equalsIgnoreCase(securityType))
                ? LOT_SIZE : BigDecimal.ONE).max(BigDecimal.ZERO);
    }

    private Execution accepted(LocalDate signalDate, LocalDate orderDate, String side, BigDecimal quantity,
                               BigDecimal price, BigDecimal fee, String reason) {
        Execution result = new Execution();
        result.setAccepted(true); result.setSignalDate(signalDate); result.setOrderDate(orderDate); result.setSide(side);
        result.setQuantity(quantity); result.setPrice(price); result.setFee(fee); result.setReason(reason);
        return result;
    }

    private Execution rejected(LocalDate signalDate, LocalDate orderDate, String side, String reason) {
        Execution result = new Execution();
        result.setAccepted(false); result.setSignalDate(signalDate); result.setOrderDate(orderDate); result.setSide(side);
        result.setQuantity(BigDecimal.ZERO); result.setFee(BigDecimal.ZERO); result.setReason(reason);
        return result;
    }

    @Data
    public static class Execution {
        private boolean accepted;
        private LocalDate signalDate;
        private LocalDate orderDate;
        private String side;
        private BigDecimal quantity;
        private BigDecimal price;
        private BigDecimal fee;
        private String reason;
    }
}
