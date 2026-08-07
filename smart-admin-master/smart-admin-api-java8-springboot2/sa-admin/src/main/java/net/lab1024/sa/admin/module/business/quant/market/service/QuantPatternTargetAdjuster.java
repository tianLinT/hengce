package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.config.QuantPatternStrategyConfig;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternAnalysisVO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 在保留形态理论目标区间的前提下，使用形态形成前的重复支撑/压力生成保守第一目标位。
 */
class QuantPatternTargetAdjuster {

    void adjust(QuantPatternAnalysisVO result, List<QuantDailyQuoteEntity> bars, double atr,
            QuantPatternStrategyConfig config) {
        if (result.getTargetPriceLow() == null || result.getTargetPriceHigh() == null) return;
        result.setTheoreticalTargetPriceLow(result.getTargetPriceLow());
        result.setTheoreticalTargetPriceHigh(result.getTargetPriceHigh());

        boolean bullish = "BULLISH".equals(result.getDirection());
        boolean bearish = "BEARISH".equals(result.getDirection());
        double fallback = bullish ? result.getTargetPriceLow().doubleValue()
                : result.getTargetPriceHigh().doubleValue();
        result.setFirstTargetPrice(decimal(fallback));
        result.setTargetAdjustmentReason("未发现位于当前价与理论目标区间之间的重复关键位，第一目标采用理论目标区间近端");

        if (!"DETECTED".equals(result.getStatus()) || (!bullish && !bearish) || bars.size() < 5) return;
        int firstAnchor = result.getAnchors().stream()
                .filter(item -> item.getBarIndex() != null)
                .mapToInt(QuantPatternAnalysisVO.Anchor::getBarIndex)
                .min().orElse(0);
        int end = Math.min(firstAnchor, bars.size());
        int start = Math.max(0, end - Math.max(10, config.getTargetLevelLookback()));
        if (end - start < 5) {
            result.getEvidence().add("形态前历史不足，第一目标暂采用理论目标区间近端");
            return;
        }

        double latest = close(bars.get(bars.size() - 1));
        double confirmation = result.getConfirmationPrice() == null
                ? latest : result.getConfirmationPrice().doubleValue();
        double reference = bullish ? Math.max(latest, confirmation) : Math.min(latest, confirmation);
        double theoreticalBoundary = bullish ? result.getTargetPriceLow().doubleValue()
                : result.getTargetPriceHigh().doubleValue();
        List<Double> levels = localLevels(bars, start, end, bullish);
        Level selected = levels.stream()
                .map(level -> new Level(level, touchCount(levels, level, atr, config)))
                .filter(level -> level.touches >= Math.max(2, config.getTargetLevelMinTouches()))
                .filter(level -> isBetween(level.price, reference, theoreticalBoundary, atr, config, bullish))
                .min(bullish ? Comparator.comparingDouble(level -> level.price)
                        : (left, right) -> Double.compare(right.price, left.price))
                .orElse(null);
        if (selected == null) {
            result.getEvidence().add("未发现可截断理论目标的重复历史" + (bullish ? "压力" : "支撑") + "位");
            return;
        }

        result.setFirstTargetPrice(decimal(selected.price));
        String reason = "形态前历史" + (bullish ? "压力" : "支撑") + "约 "
                + format(selected.price) + "，在容差范围内触碰 " + selected.touches
                + " 次，先于理论目标区间";
        result.setTargetAdjustmentReason(reason);
        result.getEvidence().add("第一目标已按" + reason + "进行保守截断，理论目标区间仍保留");
        updateScenarioTarget(result, selected.price, bullish);
    }

    private List<Double> localLevels(List<QuantDailyQuoteEntity> bars, int start, int end, boolean resistance) {
        List<Double> levels = new ArrayList<>();
        int window = 2;
        for (int index = start + window; index < end - window; index++) {
            double value = resistance ? high(bars.get(index)) : low(bars.get(index));
            boolean extreme = true;
            for (int offset = -window; offset <= window; offset++) {
                if (offset == 0) continue;
                double other = resistance ? high(bars.get(index + offset)) : low(bars.get(index + offset));
                if (resistance ? value < other : value > other) {
                    extreme = false;
                    break;
                }
            }
            if (extreme && value > 0D) levels.add(value);
        }
        return levels;
    }

    private int touchCount(List<Double> levels, double price, double atr, QuantPatternStrategyConfig config) {
        double tolerance = Math.max(price * config.getTargetLevelTolerancePct(),
                Math.max(0D, atr) * config.getTargetLevelToleranceAtr());
        int touches = 0;
        for (Double level : levels) {
            if (Math.abs(level - price) <= tolerance) touches++;
        }
        return touches;
    }

    private boolean isBetween(double price, double reference, double theoreticalBoundary, double atr,
            QuantPatternStrategyConfig config, boolean bullish) {
        double tolerance = Math.max(Math.abs(price) * config.getTargetLevelTolerancePct(),
                Math.max(0D, atr) * config.getTargetLevelToleranceAtr());
        return bullish ? price > reference + tolerance && price < theoreticalBoundary - tolerance
                : price < reference - tolerance && price > theoreticalBoundary + tolerance;
    }

    private void updateScenarioTarget(QuantPatternAnalysisVO result, double price, boolean bullish) {
        for (QuantPatternAnalysisVO.Scenario scenario : result.getScenarios()) {
            if (!"MAIN".equals(scenario.getCode())) continue;
            for (QuantPatternAnalysisVO.ScenarioPoint point : scenario.getPoints()) {
                if (point.getLabel() != null && point.getLabel().contains("目标")) {
                    point.setLabel("第一目标（历史" + (bullish ? "压力" : "支撑") + "）");
                    point.setPrice(decimal(price));
                }
            }
        }
    }

    private double close(QuantDailyQuoteEntity bar) { return bar.getClosePrice().doubleValue(); }
    private double high(QuantDailyQuoteEntity bar) { return bar.getHighPrice().doubleValue(); }
    private double low(QuantDailyQuoteEntity bar) { return bar.getLowPrice().doubleValue(); }
    private BigDecimal decimal(double value) {
        return BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP);
    }
    private String format(double value) { return decimal(value).stripTrailingZeros().toPlainString(); }

    private static class Level {
        private final double price;
        private final int touches;

        private Level(double price, int touches) {
            this.price = price;
            this.touches = touches;
        }
    }
}