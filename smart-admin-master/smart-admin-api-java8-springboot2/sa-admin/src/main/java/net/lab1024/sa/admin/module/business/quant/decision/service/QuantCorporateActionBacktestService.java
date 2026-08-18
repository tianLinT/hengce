package net.lab1024.sa.admin.module.business.quant.decision.service;

import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantCorporateActionEntity;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

/**
 * 回测企业行为调整器。
 *
 * <p>注意：该服务只适用于不复权价格序列。前复权价格已经把分红送转造成的价格缺口折算进历史价格，
 * 如果再叠加现金分红和股数调整，会把收益重复计算。</p>
 */
@Component
public class QuantCorporateActionBacktestService {

    private static final BigDecimal ONE = BigDecimal.ONE;
    private static final BigDecimal ZERO = BigDecimal.ZERO;

    public boolean enabledForAdjustType(String adjustType) {
        return "none".equalsIgnoreCase(adjustType);
    }

    public Adjustment apply(LocalDate tradeDate, BigDecimal quantity, BigDecimal positionCost, BigDecimal averagePrice,
                            BigDecimal stopLoss, BigDecimal targetPrice, BigDecimal cash,
                            List<QuantCorporateActionEntity> actions) {
        Adjustment result = new Adjustment(quantity, positionCost, averagePrice, stopLoss, targetPrice);
        if (tradeDate == null || actions == null || actions.isEmpty() || quantity == null || quantity.signum() <= 0) return result;
        BigDecimal currentQuantity = quantity;
        BigDecimal currentCost = positionCost == null ? ZERO : positionCost;
        BigDecimal currentStop = stopLoss;
        BigDecimal currentTarget = targetPrice;
        BigDecimal cashDelta = ZERO;
        BigDecimal shareDelta = ZERO;
        int actionCount = 0;
        StringBuilder note = new StringBuilder();

        for (QuantCorporateActionEntity action : actions) {
            if (action == null || action.getExDate() == null || !tradeDate.equals(action.getExDate())) continue;
            actionCount++;
            BigDecimal beforeQuantity = currentQuantity;

            BigDecimal dividend = nonNegative(action.getCashDividendPerShare());
            if (dividend.signum() > 0) {
                BigDecimal dividendCash = beforeQuantity.multiply(dividend);
                cashDelta = cashDelta.add(dividendCash);
                append(note, "现金分红+" + money(dividendCash) + "元");
            }

            BigDecimal factor = ONE
                    .add(nonNegative(action.getBonusShareRatio()))
                    .add(nonNegative(action.getTransferShareRatio()));
            BigDecimal splitRatio = positive(action.getSplitRatio()) ? action.getSplitRatio() : ONE;
            factor = factor.multiply(splitRatio);
            if (factor.compareTo(ZERO) > 0 && factor.compareTo(ONE) != 0) {
                currentQuantity = wholeShare(currentQuantity.multiply(factor));
                BigDecimal delta = currentQuantity.subtract(beforeQuantity);
                shareDelta = shareDelta.add(delta);
                if (currentQuantity.signum() > 0) {
                    if (currentCost.signum() > 0) averagePrice = currentCost.divide(currentQuantity, 8, RoundingMode.HALF_UP);
                    currentStop = scalePrice(currentStop, factor);
                    currentTarget = scalePrice(currentTarget, factor);
                }
                append(note, "股数调整" + signed(delta) + "股");
            }

            BigDecimal rightsRatio = nonNegative(action.getRightsIssueRatio());
            BigDecimal rightsPrice = action.getRightsIssuePrice();
            if (rightsRatio.signum() > 0 && positive(rightsPrice)) {
                BigDecimal rightsShares = wholeShare(beforeQuantity.multiply(rightsRatio));
                BigDecimal requiredCash = rightsShares.multiply(rightsPrice);
                BigDecimal availableCash = cash == null ? ZERO : cash.add(cashDelta);
                if (rightsShares.signum() > 0 && availableCash.compareTo(requiredCash) >= 0) {
                    currentQuantity = currentQuantity.add(rightsShares);
                    currentCost = currentCost.add(requiredCash);
                    cashDelta = cashDelta.subtract(requiredCash);
                    shareDelta = shareDelta.add(rightsShares);
                    if (currentQuantity.signum() > 0) averagePrice = currentCost.divide(currentQuantity, 8, RoundingMode.HALF_UP);
                    append(note, "配股-" + money(requiredCash) + "元/股数+" + rightsShares.stripTrailingZeros().toPlainString());
                } else if (rightsShares.signum() > 0) {
                    append(note, "配股现金不足未参与");
                }
            }
        }

        if (actionCount == 0) return result;
        result.setApplied(true);
        result.setActionCount(actionCount);
        result.setCashDelta(cashDelta);
        result.setShareDelta(shareDelta);
        result.setQuantity(currentQuantity);
        result.setPositionCost(currentCost);
        result.setAveragePrice(currentQuantity.signum() > 0 && currentCost.signum() > 0 ? currentCost.divide(currentQuantity, 8, RoundingMode.HALF_UP) : averagePrice);
        result.setStopLoss(currentStop);
        result.setTargetPrice(currentTarget);
        result.setNote(note.toString());
        return result;
    }

    private BigDecimal scalePrice(BigDecimal price, BigDecimal factor) {
        if (price == null || factor == null || factor.signum() <= 0 || factor.compareTo(ONE) == 0) return price;
        return price.divide(factor, 8, RoundingMode.HALF_UP);
    }

    private BigDecimal wholeShare(BigDecimal value) {
        return value == null ? ZERO : value.max(ZERO).setScale(0, RoundingMode.DOWN);
    }

    private BigDecimal nonNegative(BigDecimal value) {
        return value == null ? ZERO : value.max(ZERO);
    }

    private boolean positive(BigDecimal value) {
        return value != null && value.signum() > 0;
    }

    private String money(BigDecimal value) {
        return value == null ? "0.00" : value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private String signed(BigDecimal value) {
        if (value == null) return "+0";
        return (value.signum() >= 0 ? "+" : "") + value.stripTrailingZeros().toPlainString();
    }

    private void append(StringBuilder builder, String text) {
        if (builder.length() > 0) builder.append("；");
        builder.append(text);
    }

    @Data
    public static class Adjustment {
        private boolean applied;
        private int actionCount;
        private BigDecimal cashDelta = ZERO;
        private BigDecimal shareDelta = ZERO;
        private BigDecimal quantity;
        private BigDecimal positionCost;
        private BigDecimal averagePrice;
        private BigDecimal stopLoss;
        private BigDecimal targetPrice;
        private String note;

        private Adjustment(BigDecimal quantity, BigDecimal positionCost, BigDecimal averagePrice,
                           BigDecimal stopLoss, BigDecimal targetPrice) {
            this.quantity = quantity == null ? ZERO : quantity;
            this.positionCost = positionCost == null ? ZERO : positionCost;
            this.averagePrice = averagePrice == null ? ZERO : averagePrice;
            this.stopLoss = stopLoss;
            this.targetPrice = targetPrice;
        }
    }
}