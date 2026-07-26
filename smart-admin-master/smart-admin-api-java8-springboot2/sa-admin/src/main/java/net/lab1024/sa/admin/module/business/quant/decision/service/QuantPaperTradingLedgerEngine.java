package net.lab1024.sa.admin.module.business.quant.decision.service;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Deterministic cash and FIFO-lot mutations for paper trading. */
public class QuantPaperTradingLedgerEngine {

    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");

    public BuyMutation buy(AccountState account, PositionState position, BigDecimal quantity,
                           BigDecimal price, BigDecimal fee) {
        requirePositive(quantity, "买入数量"); requirePositive(price, "买入价格");
        BigDecimal amount = money(price.multiply(quantity));
        BigDecimal total = money(amount.add(value(fee)));
        if (total.compareTo(account.availableCash) > 0) throw new IllegalArgumentException("可用资金不足");
        if (position.quantity.signum() == 0 && account.positionCount >= account.maxPositions) {
            throw new IllegalArgumentException("已达到最大持仓数");
        }
        BigDecimal projectedMarket = account.marketValue.add(amount);
        BigDecimal totalCap = account.totalEquity.multiply(account.maxTotalPositionPct).divide(ONE_HUNDRED, 8, RoundingMode.DOWN);
        if (projectedMarket.compareTo(totalCap) > 0) throw new IllegalArgumentException("买入后将超过总仓位上限");
        BigDecimal singleCap = account.totalEquity.multiply(account.maxSinglePositionPct).divide(ONE_HUNDRED, 8, RoundingMode.DOWN);
        if (position.marketValue.add(amount).compareTo(singleCap) > 0) throw new IllegalArgumentException("买入后将超过单只仓位上限");
        return new BuyMutation(account.availableCash.subtract(total), amount, total,
                amount.add(value(fee)).divide(quantity, 6, RoundingMode.HALF_UP));
    }

    public SellMutation sell(List<LotState> lots, BigDecimal requestedQuantity, LocalDate tradeDate,
                             boolean t0Allowed, BigDecimal price, BigDecimal fee) {
        requirePositive(requestedQuantity, "卖出数量"); requirePositive(price, "卖出价格");
        List<LotState> ordered = new ArrayList<>(lots);
        ordered.sort(Comparator.comparing(LotState::getBuyDate).thenComparing(LotState::getLotId));
        BigDecimal eligible = ordered.stream().filter(lot -> t0Allowed || lot.buyDate.isBefore(tradeDate))
                .map(LotState::getRemainingQuantity).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (eligible.signum() <= 0) throw new IllegalArgumentException("T+1限制：当日买入数量不可卖出");
        BigDecimal filled = requestedQuantity.min(eligible);
        BigDecimal remaining = filled;
        BigDecimal cost = BigDecimal.ZERO;
        List<LotAllocation> allocations = new ArrayList<>();
        for (LotState lot : ordered) {
            if (remaining.signum() <= 0) break;
            if (!t0Allowed && !lot.buyDate.isBefore(tradeDate)) continue;
            BigDecimal allocated = lot.remainingQuantity.min(remaining);
            if (allocated.signum() <= 0) continue;
            allocations.add(new LotAllocation(lot.lotId, allocated));
            cost = cost.add(lot.unitCost.multiply(allocated));
            remaining = remaining.subtract(allocated);
        }
        BigDecimal amount = money(price.multiply(filled));
        BigDecimal proceeds = money(amount.subtract(value(fee)));
        BigDecimal realized = money(proceeds.subtract(cost));
        return new SellMutation(filled, filled.compareTo(requestedQuantity) < 0, amount, proceeds, realized, allocations);
    }

    public BigDecimal rebuildCash(BigDecimal initialCash, List<BigDecimal> changes) {
        BigDecimal result = value(initialCash);
        for (BigDecimal change : changes) result = result.add(value(change));
        return money(result);
    }

    private void requirePositive(BigDecimal value, String name) {
        if (value == null || value.signum() <= 0) throw new IllegalArgumentException(name + "必须大于0");
    }
    private BigDecimal value(BigDecimal value) { return value == null ? BigDecimal.ZERO : value; }
    private BigDecimal money(BigDecimal value) { return value.setScale(2, RoundingMode.HALF_UP); }

    @Data @AllArgsConstructor
    public static class AccountState {
        private BigDecimal availableCash;
        private BigDecimal marketValue;
        private BigDecimal totalEquity;
        private BigDecimal maxTotalPositionPct;
        private BigDecimal maxSinglePositionPct;
        private Integer maxPositions;
        private Integer positionCount;
    }

    @Data @AllArgsConstructor
    public static class PositionState {
        private BigDecimal quantity;
        private BigDecimal marketValue;
    }

    @Data @AllArgsConstructor
    public static class LotState {
        private Long lotId;
        private LocalDate buyDate;
        private BigDecimal remainingQuantity;
        private BigDecimal unitCost;
    }

    @Data @AllArgsConstructor
    public static class LotAllocation {
        private Long lotId;
        private BigDecimal quantity;
    }

    @Data @AllArgsConstructor
    public static class BuyMutation {
        private BigDecimal cashAfter;
        private BigDecimal amount;
        private BigDecimal totalCashOut;
        private BigDecimal unitCost;
    }

    @Data @AllArgsConstructor
    public static class SellMutation {
        private BigDecimal filledQuantity;
        private boolean partial;
        private BigDecimal amount;
        private BigDecimal netProceeds;
        private BigDecimal realizedProfit;
        private List<LotAllocation> allocations;
    }
}
