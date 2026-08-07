package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.config.QuantPatternStrategyConfig;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternAnalysisVO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * 使用已经完成的大周期K线校验当前形态方向，不硬否决可能处于早期的反转形态。
 */
class QuantPatternHigherPeriodEvaluator {

    void evaluate(QuantPatternAnalysisVO result, List<QuantDailyQuoteEntity> completedBars,
            String higherPeriod, QuantPatternStrategyConfig config) {
        result.setHigherPeriod(higherPeriod);
        result.setHigherPeriodAdjustment(0);
        if (higherPeriod == null) {
            result.setHigherPeriodStatus("NOT_APPLICABLE");
            return;
        }
        if (!config.isHigherPeriodFilterEnabled()) {
            result.setHigherPeriodStatus("DISABLED");
            return;
        }
        int minimum = Math.max(8, Math.min(20, config.getHigherPeriodLookback()));
        if (completedBars == null || completedBars.size() < minimum) {
            result.setHigherPeriodStatus("INSUFFICIENT");
            result.getEvidence().add(higherPeriodName(higherPeriod) + "已完成K线不足 " + minimum
                    + " 根，未执行跨周期加减分");
            return;
        }

        int end = completedBars.size();
        int start = Math.max(0, end - Math.max(minimum, config.getHigherPeriodLookback()));
        double slope = normalizedSlope(completedBars, start, end - 1);
        double shortAverage = averageClose(completedBars, Math.max(start, end - 5), end);
        double longAverage = averageClose(completedBars, start, end);
        double threshold = Math.max(0D, config.getHigherPeriodTrendSlopePct());
        String trend = slope >= threshold && shortAverage > longAverage ? "UPTREND"
                : slope <= -threshold && shortAverage < longAverage ? "DOWNTREND" : "RANGE";
        result.setHigherPeriodTrend(trend);
        result.setHigherPeriodLatestTradeDate(completedBars.get(end - 1).getTradeDate());

        boolean aligned = ("UPTREND".equals(trend) && "BULLISH".equals(result.getDirection()))
                || ("DOWNTREND".equals(trend) && "BEARISH".equals(result.getDirection()));
        boolean conflict = ("UPTREND".equals(trend) && "BEARISH".equals(result.getDirection()))
                || ("DOWNTREND".equals(trend) && "BULLISH".equals(result.getDirection()));
        int adjustment = 0;
        if ("DETECTED".equals(result.getStatus()) && aligned) {
            adjustment = config.getHigherPeriodAlignmentBonus();
            result.setHigherPeriodStatus("ALIGNED");
            result.getEvidence().add(higherPeriodName(higherPeriod) + "趋势与当前形态同向，参考强度上调 "
                    + adjustment + " 分");
        } else if ("DETECTED".equals(result.getStatus()) && conflict) {
            adjustment = -config.getHigherPeriodConflictPenalty();
            result.setHigherPeriodStatus("CONFLICT");
            result.getRisks().add(higherPeriodName(higherPeriod)
                    + "趋势与当前形态冲突，参考强度降权但未硬否决早期反转");
        } else {
            result.setHigherPeriodStatus("NEUTRAL");
            result.getEvidence().add(higherPeriodName(higherPeriod) + "当前为震荡或无方向共振，不执行加减分");
        }
        result.setHigherPeriodAdjustment(adjustment);
        if ("DETECTED".equals(result.getStatus())) {
            result.setConfidence(clamp(result.getConfidence() + adjustment, 0, 100));
        }
        result.getEvidence().add(higherPeriodName(higherPeriod) + "截至 "
                + result.getHigherPeriodLatestTradeDate() + " 的已完成K线趋势为 "
                + trendName(trend) + "（归一化斜率 " + format(slope * 100D) + "%）");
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

    private String higherPeriodName(String period) { return "week".equals(period) ? "周线" : "月线"; }
    private String trendName(String trend) {
        return "UPTREND".equals(trend) ? "上升"
                : "DOWNTREND".equals(trend) ? "下降" : "震荡";
    }
    private int clamp(int value, int low, int high) { return Math.max(low, Math.min(high, value)); }
    private double close(QuantDailyQuoteEntity bar) { return bar.getClosePrice().doubleValue(); }
    private String format(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }
}