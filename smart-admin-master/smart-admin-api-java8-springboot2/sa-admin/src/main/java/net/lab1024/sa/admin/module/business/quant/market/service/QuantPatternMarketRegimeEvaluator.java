package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.config.QuantPatternStrategyConfig;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternAnalysisVO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * 仅使用本次请求中已可见的K线判断趋势、震荡、波动率和流动性环境。
 */
class QuantPatternMarketRegimeEvaluator {

    void evaluate(QuantPatternAnalysisVO result, List<QuantDailyQuoteEntity> bars, double atr,
            QuantPatternStrategyConfig config) {
        if (!config.isMarketRegimeFilterEnabled() || bars.isEmpty()) {
            result.setMarketRegime("DISABLED");
            result.setMarketRegimeAdjustment(0);
            return;
        }
        int end = bars.size();
        int start = Math.max(0, end - Math.max(10, config.getMarketRegimeLookback()));
        double slope = normalizedSlope(bars, start, end - 1);
        double shortAverage = averageClose(bars, Math.max(start, end - 10), end);
        double longAverage = averageClose(bars, start, end);
        double threshold = Math.max(0D, config.getMarketTrendSlopePct());
        String regime = slope >= threshold && shortAverage > longAverage ? "UPTREND"
                : slope <= -threshold && shortAverage < longAverage ? "DOWNTREND" : "RANGE";
        result.setMarketRegime(regime);

        double latest = close(bars.get(end - 1));
        double atrPercent = latest <= 0D ? 0D : atr / latest * 100D;
        boolean highVolatility = atrPercent >= config.getHighVolatilityAtrPct();
        result.setHighVolatilityFlag(highVolatility);

        Double averageAmount = averagePositiveAmount(bars, start, end);
        Boolean lowLiquidity = averageAmount == null ? null
                : averageAmount < config.minAverageAmount(result.getPeriod());
        result.setLowLiquidityFlag(lowLiquidity);

        int adjustment = 0;
        if ("DETECTED".equals(result.getStatus())) {
            boolean aligned = ("UPTREND".equals(regime) && "BULLISH".equals(result.getDirection()))
                    || ("DOWNTREND".equals(regime) && "BEARISH".equals(result.getDirection()));
            boolean conflict = ("UPTREND".equals(regime) && "BEARISH".equals(result.getDirection()))
                    || ("DOWNTREND".equals(regime) && "BULLISH".equals(result.getDirection()));
            if (aligned) {
                adjustment += config.getMarketAlignmentBonus();
                result.getEvidence().add("形态方向与当前趋势环境一致，参考强度上调 "
                        + config.getMarketAlignmentBonus() + " 分");
            } else if (conflict) {
                adjustment -= config.getMarketConflictPenalty();
                result.getRisks().add("形态方向与当前趋势环境相反，参考强度下调 "
                        + config.getMarketConflictPenalty() + " 分");
            } else if ("RANGE".equals(regime)) {
                result.getEvidence().add("当前为震荡环境，突破确认额外增加 "
                        + Math.max(0, config.getRangeExtraConfirmationBars()) + " 根收盘K线");
            }
            if (highVolatility) {
                adjustment -= config.getHighVolatilityPenalty();
                result.getRisks().add("ATR波动率 " + format(atrPercent) + "% 达到高波动阈值，参考强度下调 "
                        + config.getHighVolatilityPenalty() + " 分");
            }
            if (Boolean.TRUE.equals(lowLiquidity)) {
                adjustment -= config.getLowLiquidityPenalty();
                result.getRisks().add("平均成交额低于当前周期流动性阈值，参考强度下调 "
                        + config.getLowLiquidityPenalty() + " 分");
            } else if (lowLiquidity == null) {
                result.getEvidence().add("成交额数据不足，未执行低流动性扣分");
            }
            result.setConfidence(clamp(result.getConfidence() + adjustment, 0, 100));
        }
        result.setMarketRegimeAdjustment(adjustment);
        result.getEvidence().add("市场环境 " + regimeName(regime) + "，近 "
                + (end - start) + " 周期归一化趋势 " + format(slope * 100D) + "%");
    }

    private double normalizedSlope(List<QuantDailyQuoteEntity> bars, int start, int end) {
        int size = end - start + 1;
        double xMean = (size - 1D) / 2D;
        double yMean = averageClose(bars, start, end + 1);
        if (yMean == 0D) return 0D;
        double covariance = 0D;
        double variance = 0D;
        for (int offset = 0; offset < size; offset++) {
            double x = offset - xMean;
            covariance += x * (close(bars.get(start + offset)) - yMean);
            variance += x * x;
        }
        double slope = variance == 0D ? 0D : covariance / variance;
        return slope * size / yMean;
    }

    private double averageClose(List<QuantDailyQuoteEntity> bars, int start, int end) {
        double total = 0D;
        for (int index = start; index < end; index++) total += close(bars.get(index));
        return end <= start ? 0D : total / (end - start);
    }

    private Double averagePositiveAmount(List<QuantDailyQuoteEntity> bars, int start, int end) {
        double total = 0D;
        int count = 0;
        for (int index = start; index < end; index++) {
            BigDecimal amount = bars.get(index).getAmount();
            if (amount != null && amount.signum() > 0) {
                total += amount.doubleValue();
                count++;
            }
        }
        return count == 0 ? null : total / count;
    }

    private String regimeName(String regime) {
        return "UPTREND".equals(regime) ? "上升趋势"
                : "DOWNTREND".equals(regime) ? "下降趋势" : "震荡";
    }

    private int clamp(int value, int low, int high) { return Math.max(low, Math.min(high, value)); }
    private double close(QuantDailyQuoteEntity bar) { return bar.getClosePrice().doubleValue(); }
    private String format(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }
}