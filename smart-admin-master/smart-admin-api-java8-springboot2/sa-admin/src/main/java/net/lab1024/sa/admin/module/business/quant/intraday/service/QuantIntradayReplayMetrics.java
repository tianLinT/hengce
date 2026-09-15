package net.lab1024.sa.admin.module.business.quant.intraday.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.vo.MinuteKlineVO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * 计算分钟回放的可比成本和路径风险指标。
 *
 * <p>费用使用研究阶段的A股基线（双边佣金0.03%，卖出印花税0.10%），
 * 不代表真实券商费率；实际接入前必须由账户配置覆盖。</p>
 */
public final class QuantIntradayReplayMetrics {

    private static final BigDecimal COMMISSION_PCT = new BigDecimal("0.03");
    private static final BigDecimal SELL_STAMP_DUTY_PCT = new BigDecimal("0.10");
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private QuantIntradayReplayMetrics() {
    }

    public static Result calculate(List<MinuteKlineVO> bars, int entryIndex,
                                   BigDecimal rawEntryPrice, BigDecimal fillEntryPrice,
                                   BigDecimal closePrice, int buyFillCount, int sellFillCount) {
        return calculate(bars, entryIndex, rawEntryPrice, fillEntryPrice, closePrice,
                buyFillCount, sellFillCount, FeeProfile.baseline());
    }

    public static Result calculate(List<MinuteKlineVO> bars, int entryIndex,
                                   BigDecimal rawEntryPrice, BigDecimal fillEntryPrice,
                                   BigDecimal closePrice, int buyFillCount, int sellFillCount,
                                   FeeProfile feeProfile) {
        if (bars == null || bars.isEmpty() || entryIndex < 0 || entryIndex >= bars.size()
                || fillEntryPrice == null || fillEntryPrice.signum() <= 0 || closePrice == null) {
            return Result.empty();
        }
        BigDecimal minLow = fillEntryPrice;
        BigDecimal maxHigh = fillEntryPrice;
        for (int i = entryIndex; i < bars.size(); i++) {
            MinuteKlineVO bar = bars.get(i);
            if (bar == null) continue;
            if (bar.getLowPrice() != null && bar.getLowPrice().compareTo(minLow) < 0) minLow = bar.getLowPrice();
            if (bar.getHighPrice() != null && bar.getHighPrice().compareTo(maxHigh) > 0) maxHigh = bar.getHighPrice();
        }
        BigDecimal mae = pct(minLow.subtract(fillEntryPrice), fillEntryPrice);
        BigDecimal mfe = pct(maxHigh.subtract(fillEntryPrice), fillEntryPrice);
        BigDecimal gross = pct(closePrice.subtract(rawEntryPrice == null ? fillEntryPrice : rawEntryPrice),
                rawEntryPrice == null ? fillEntryPrice : rawEntryPrice);
        BigDecimal slippage = rawEntryPrice == null ? BigDecimal.ZERO
                : pct(fillEntryPrice.subtract(rawEntryPrice).abs(), rawEntryPrice);
        FeeProfile profile = feeProfile == null ? FeeProfile.baseline() : feeProfile;
        // Replay does not persist a broker order quantity. Use one board lot as the
        // conservative minimum notional so account minimum commissions are visible
        // without pretending to know the eventual portfolio allocation.
        BigDecimal estimatedNotional = fillEntryPrice.multiply(new BigDecimal("100"));
        BigDecimal fee = profile.feeCostPct(estimatedNotional, buyFillCount, sellFillCount);
        BigDecimal net = pct(closePrice.subtract(fillEntryPrice), fillEntryPrice).subtract(fee);
        return new Result(gross, fee, slippage, mae, mfe, net);
    }

    private static BigDecimal pct(BigDecimal value, BigDecimal base) {
        if (value == null || base == null || base.signum() <= 0) return null;
        return value.multiply(HUNDRED).divide(base, 4, RoundingMode.HALF_UP);
    }

    /** 按交易日收益先取均值，再计算跨日组合净值，避免同日标的重复复利。 */
    public static BigDecimal compoundedReturnPct(List<BigDecimal> dailyReturns) {
        if (dailyReturns == null || dailyReturns.isEmpty()) return null;
        BigDecimal nav = BigDecimal.ONE;
        for (BigDecimal daily : dailyReturns) {
            if (daily != null) nav = nav.multiply(BigDecimal.ONE.add(daily.divide(HUNDRED, 8, RoundingMode.HALF_UP)));
        }
        return nav.subtract(BigDecimal.ONE).multiply(HUNDRED).setScale(4, RoundingMode.HALF_UP);
    }

    /** 返回跨日净值曲线相对峰值的最大回撤（负百分比）。 */
    public static BigDecimal maxDrawdownPct(List<BigDecimal> dailyReturns) {
        if (dailyReturns == null || dailyReturns.isEmpty()) return null;
        BigDecimal nav = BigDecimal.ONE;
        BigDecimal peak = nav;
        BigDecimal worst = BigDecimal.ZERO;
        for (BigDecimal daily : dailyReturns) {
            if (daily == null) continue;
            nav = nav.multiply(BigDecimal.ONE.add(daily.divide(HUNDRED, 8, RoundingMode.HALF_UP)));
            if (nav.compareTo(peak) > 0) peak = nav;
            BigDecimal drawdown = nav.subtract(peak).multiply(HUNDRED)
                    .divide(peak, 4, RoundingMode.HALF_UP);
            if (drawdown.compareTo(worst) < 0) worst = drawdown;
        }
        return worst;
    }

    public static final class Result {
        private final BigDecimal grossReturnPct;
        private final BigDecimal feeCostPct;
        private final BigDecimal slippageCostPct;
        private final BigDecimal maePct;
        private final BigDecimal mfePct;
        private final BigDecimal netReturnPct;

        private Result(BigDecimal grossReturnPct, BigDecimal feeCostPct, BigDecimal slippageCostPct,
                       BigDecimal maePct, BigDecimal mfePct, BigDecimal netReturnPct) {
            this.grossReturnPct = grossReturnPct;
            this.feeCostPct = feeCostPct;
            this.slippageCostPct = slippageCostPct;
            this.maePct = maePct;
            this.mfePct = mfePct;
            this.netReturnPct = netReturnPct;
        }

        public static Result empty() {
            return new Result(null, BigDecimal.ZERO, BigDecimal.ZERO, null, null, null);
        }

        public BigDecimal getGrossReturnPct() { return grossReturnPct; }
        public BigDecimal getFeeCostPct() { return feeCostPct; }
        public BigDecimal getSlippageCostPct() { return slippageCostPct; }
        public BigDecimal getMaePct() { return maePct; }
        public BigDecimal getMfePct() { return mfePct; }
        public BigDecimal getNetReturnPct() { return netReturnPct; }
    }

    /** 回放成本配置使用百分比表达；账户费率通常以小数表达，转换在fromAccount完成。 */
    public static final class FeeProfile {
        private final BigDecimal commissionPct;
        private final BigDecimal stampDutyPct;
        private final BigDecimal transferFeePct;
        private final String source;
        private final BigDecimal minimumCommission;
        private final BigDecimal slippageRatePct;

        private FeeProfile(BigDecimal commissionPct, BigDecimal stampDutyPct,
                           BigDecimal transferFeePct, String source, BigDecimal minimumCommission,
                           BigDecimal slippageRatePct) {
            this.commissionPct = nonNegative(commissionPct);
            this.stampDutyPct = nonNegative(stampDutyPct);
            this.transferFeePct = nonNegative(transferFeePct);
            this.source = source;
            this.minimumCommission = nonNegative(minimumCommission);
            this.slippageRatePct = nonNegative(slippageRatePct);
        }

        public static FeeProfile baseline() {
            return baseline(true);
        }

        public static FeeProfile baseline(boolean stock) {
            return new FeeProfile(COMMISSION_PCT, stock ? SELL_STAMP_DUTY_PCT : BigDecimal.ZERO,
                    BigDecimal.ZERO, "研究基线", BigDecimal.ZERO, null);
        }

        public static FeeProfile fromAccount(BigDecimal commissionRate, BigDecimal stampDutyRate,
                                             BigDecimal transferFeeRate, boolean stock) {
            return fromAccount(commissionRate, stampDutyRate, transferFeeRate, null, stock);
        }

        public static FeeProfile fromAccount(BigDecimal commissionRate, BigDecimal stampDutyRate,
                                             BigDecimal transferFeeRate, BigDecimal minimumCommission,
                                             boolean stock) {
            if (commissionRate == null || commissionRate.signum() < 0) return baseline(stock);
            BigDecimal stamp = stock && stampDutyRate != null ? stampDutyRate.movePointRight(2) : BigDecimal.ZERO;
            BigDecimal transfer = stock && transferFeeRate != null ? transferFeeRate.movePointRight(2) : BigDecimal.ZERO;
            return new FeeProfile(commissionRate.movePointRight(2), stamp, transfer,
                    "当前模拟账户费率", minimumCommission, null);
        }

        public static FeeProfile fromAccount(BigDecimal commissionRate, BigDecimal stampDutyRate,
                                             BigDecimal transferFeeRate, BigDecimal minimumCommission,
                                             BigDecimal slippageRate, boolean stock) {
            if (commissionRate == null || commissionRate.signum() < 0) return baseline(stock);
            BigDecimal stamp = stock && stampDutyRate != null ? stampDutyRate.movePointRight(2) : BigDecimal.ZERO;
            BigDecimal transfer = stock && transferFeeRate != null ? transferFeeRate.movePointRight(2) : BigDecimal.ZERO;
            BigDecimal slippage = slippageRate == null ? null : slippageRate.movePointRight(2);
            return new FeeProfile(commissionRate.movePointRight(2), stamp, transfer,
                    "当前模拟账户费率", minimumCommission, slippage);
        }

        private BigDecimal perBuyFillPct() { return commissionPct.add(transferFeePct); }
        private BigDecimal perSellFillPct() { return commissionPct.add(transferFeePct).add(stampDutyPct); }
        private BigDecimal feeCostPct(BigDecimal notional, int buyFillCount, int sellFillCount) {
            BigDecimal safeNotional = notional == null || notional.signum() <= 0 ? BigDecimal.ONE : notional;
            BigDecimal buy = commissionWithMinimum(commissionPct, safeNotional)
                    .add(transferFeePct).multiply(BigDecimal.valueOf(Math.max(0, buyFillCount)));
            BigDecimal sell = commissionWithMinimum(commissionPct, safeNotional)
                    .add(transferFeePct).add(stampDutyPct).multiply(BigDecimal.valueOf(Math.max(0, sellFillCount)));
            return buy.add(sell);
        }
        private BigDecimal commissionWithMinimum(BigDecimal ratePct, BigDecimal notional) {
            if (minimumCommission.signum() <= 0) return ratePct;
            BigDecimal minimumPct = minimumCommission.multiply(HUNDRED).divide(notional, 8, RoundingMode.HALF_UP);
            return ratePct.max(minimumPct);
        }
        public BigDecimal slippageAmount(BigDecimal price, boolean buy) {
            if (price == null || price.signum() <= 0 || slippageRatePct.signum() <= 0) return null;
            BigDecimal amount = price.multiply(slippageRatePct).divide(HUNDRED, 8, RoundingMode.HALF_UP);
            return (buy ? price.add(amount) : price.subtract(amount)).max(new BigDecimal("0.01"));
        }
        private static BigDecimal nonNegative(BigDecimal value) { return value == null || value.signum() < 0 ? BigDecimal.ZERO : value; }
        public String getSource() { return source; }
    }
}
