package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.config.QuantPatternStrategyConfig;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternAnalysisVO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 统一校验形态的前置趋势、突破确认、假突破与失效状态。 */
final class QuantPatternSignalValidator {

    private static final Set<String> REVERSAL_PATTERNS = new HashSet<>(Arrays.asList(
            "HEAD_SHOULDERS_TOP", "INVERSE_HEAD_SHOULDERS", "DOUBLE_TOP", "DOUBLE_BOTTOM",
            "TRIPLE_TOP", "TRIPLE_BOTTOM", "ROUNDED_TOP", "ROUNDED_BOTTOM", "V_TOP", "V_BOTTOM",
            "ISLAND_TOP", "ISLAND_BOTTOM"));

    void validate(QuantPatternAnalysisVO result, List<QuantDailyQuoteEntity> bars, double atr,
            QuantPatternStrategyConfig config) {
        result.setConfigVersion(config.getVersion());
        if (!"DETECTED".equals(result.getStatus()) || result.getConfirmationPrice() == null || bars.isEmpty()) {
            result.setSignalState(result.getPhase());
            return;
        }
        validatePreTrend(result, bars, config);
        validateSignalState(result, bars, atr, config);
    }

    private void validatePreTrend(QuantPatternAnalysisVO result, List<QuantDailyQuoteEntity> bars,
            QuantPatternStrategyConfig config) {
        if (!REVERSAL_PATTERNS.contains(result.getPatternType())) {
            result.setPreTrendStatus("NOT_REQUIRED");
            return;
        }
        int firstAnchor = result.getAnchors().stream()
                .filter(item -> item.getBarIndex() != null)
                .mapToInt(QuantPatternAnalysisVO.Anchor::getBarIndex)
                .min().orElse(0);
        int lookback = Math.max(5, config.getPreTrendLookback());
        int start = firstAnchor - lookback;
        if (start < 0 || firstAnchor <= start + 2) {
            result.setPreTrendStatus("INSUFFICIENT");
            result.setPreTrendSlopePct(null);
            result.getEvidence().add("前置趋势证据不足：形态首个关键点前不足" + lookback + "根K线");
            result.setConfidence(Math.max(0, result.getConfidence() - Math.max(4, config.getPreTrendPenalty() / 2)));
            return;
        }
        double slopePct = normalizedSlope(bars, start, firstAnchor - 1);
        boolean expectedUp = "BEARISH".equals(result.getDirection());
        boolean matched = expectedUp ? slopePct >= config.getPreTrendMinSlopePct()
                : slopePct <= -config.getPreTrendMinSlopePct();
        result.setPreTrendSlopePct(decimal(slopePct * 100D));
        result.setPreTrendStatus(matched ? "MATCHED" : "MISMATCHED");
        result.getEvidence().add("前置" + lookback + "周期归一化趋势 " + format(slopePct * 100D) + "%（"
                + (matched ? "方向匹配" : "方向不匹配") + "）");
        if (!matched) {
            result.setConfidence(Math.max(0, result.getConfidence() - config.getPreTrendPenalty()));
            result.getRisks().add("形态出现位置与经典反转形态要求的前置趋势不一致，信号已降级");
        }
    }

    private void validateSignalState(QuantPatternAnalysisVO result, List<QuantDailyQuoteEntity> bars, double atr,
            QuantPatternStrategyConfig config) {
        boolean bullish = "BULLISH".equals(result.getDirection());
        boolean bearish = "BEARISH".equals(result.getDirection());
        boolean legacyConfirmed = "CONFIRMED".equals(result.getPhase());
        if (!bullish && !bearish) {
            result.setSignalState("FORMING");
            result.setPhase("FORMING");
            return;
        }
        double confirmation = result.getConfirmationPrice().doubleValue();
        double buffer = Math.max(Math.abs(confirmation) * config.getBreakoutMinPct(), atr * config.getBreakoutAtrMultiplier());
        double boundary = confirmation + (bullish ? buffer : -buffer);
        double softBoundary = confirmation + (bullish ? -1D : 1D) * atr * config.getSoftFailureAtrMultiplier();
        result.setBreakoutBoundaryPrice(decimal(boundary));
        result.setBreakoutBufferPrice(decimal(buffer));
        result.setRequiredConfirmationBars(Math.max(1, config.getConfirmationBars()));
        result.setSoftInvalidationPrice(decimal(Math.max(0.01D, softBoundary)));
        result.setHardInvalidationPrice(result.getInvalidationPrice());

        int required = Math.max(1, config.getConfirmationBars());
        int stable = countTrailingCloses(bars, boundary, bullish);
        result.setConfirmedBars(Math.min(stable, required));
        double latest = close(bars.get(bars.size() - 1));
        boolean hardInvalidated = result.getHardInvalidationPrice() != null
                && (bullish ? latest <= result.getHardInvalidationPrice().doubleValue()
                : latest >= result.getHardInvalidationPrice().doubleValue());
        boolean falseBreakout = crossedBoundaryRecently(bars, boundary, bullish, required + 4)
                && (bullish ? latest < softBoundary : latest > softBoundary);
        boolean pending = bullish ? latest > confirmation : latest < confirmation;

        String state;
        if (hardInvalidated) state = "INVALIDATED";
        else if (falseBreakout) state = "FALSE_BREAKOUT";
        else if (stable >= required) state = "CONFIRMED";
        else if (pending) state = "BREAKOUT_PENDING";
        else state = "FORMING";
        result.setSignalState(state);
        result.setPhase(state);
        removeLegacyConfirmationEvidence(result);
        if (legacyConfirmed && !"CONFIRMED".equals(state)) {
            result.setConfidence(Math.max(0, result.getConfidence() - 7));
        }
        updateSummary(result, state, required);
        result.getEvidence().add("有效突破边界 " + format(boundary) + "（缓冲 " + format(buffer)
                + "，取最低百分比与ATR缓冲较大值）");
        result.getEvidence().add("连续收盘确认 " + Math.min(stable, required) + "/" + required + " 根");
        if ("BREAKOUT_PENDING".equals(state)) result.getRisks().add("价格已越过确认位，但尚未满足ATR缓冲和连续收盘条件");
        if ("FALSE_BREAKOUT".equals(state)) result.getRisks().add("突破后重新回到软失效边界内，当前按假突破处理");
        if ("INVALIDATED".equals(state)) {
            result.getRisks().add("最新收盘已经触及硬失效位，原形态信号作废");
            demoteMainScenario(result);
        }
    }

    private void removeLegacyConfirmationEvidence(QuantPatternAnalysisVO result) {
        result.getEvidence().removeIf(item -> item.contains("收盘已确认")
                || item.contains("收盘已经越过颈线确认缓冲")
                || item.contains("收盘已越过颈线确认缓冲"));
    }

    private void updateSummary(QuantPatternAnalysisVO result, String state, int required) {
        String name = result.getPatternName() == null ? "当前形态" : result.getPatternName();
        if ("CONFIRMED".equals(state)) {
            result.setSummary(name + "已满足ATR突破缓冲及连续" + required + "根收盘确认，后续仍需观察回踩/反抽。");
        } else if ("BREAKOUT_PENDING".equals(state)) {
            result.setSummary(name + "已越过基础确认位，但尚未满足ATR缓冲或连续收盘条件，暂不按确认信号处理。");
        } else if ("FALSE_BREAKOUT".equals(state)) {
            result.setSummary(name + "突破后重新回到软失效边界内，当前按假突破观察。");
        } else if ("INVALIDATED".equals(state)) {
            result.setSummary(name + "已经触及硬失效条件，原主情景作废，需等待新的结构形成。");
        } else {
            result.setSummary(name + "仍在形成，需等待收盘有效越过突破边界并连续站稳。");
        }
    }

    private int countTrailingCloses(List<QuantDailyQuoteEntity> bars, double boundary, boolean bullish) {
        int count = 0;
        for (int index = bars.size() - 1; index >= 0; index--) {
            double value = close(bars.get(index));
            if (bullish ? value > boundary : value < boundary) count++;
            else break;
        }
        return count;
    }

    private boolean crossedBoundaryRecently(List<QuantDailyQuoteEntity> bars, double boundary, boolean bullish, int lookback) {
        int start = Math.max(0, bars.size() - Math.max(2, lookback));
        for (int index = start; index < bars.size() - 1; index++) {
            double value = close(bars.get(index));
            if (bullish ? value > boundary : value < boundary) return true;
        }
        return false;
    }

    private double normalizedSlope(List<QuantDailyQuoteEntity> bars, int start, int end) {
        int size = end - start + 1;
        double xMean = (size - 1D) / 2D;
        double yMean = 0D;
        for (int index = start; index <= end; index++) yMean += close(bars.get(index));
        yMean /= size;
        double covariance = 0D;
        double variance = 0D;
        for (int offset = 0; offset < size; offset++) {
            double x = offset - xMean;
            covariance += x * (close(bars.get(start + offset)) - yMean);
            variance += x * x;
        }
        double slope = variance == 0D ? 0D : covariance / variance;
        return yMean == 0D ? 0D : slope * size / yMean;
    }

    private void demoteMainScenario(QuantPatternAnalysisVO result) {
        for (QuantPatternAnalysisVO.Scenario scenario : result.getScenarios()) {
            if ("MAIN".equals(scenario.getCode())) scenario.setWeight(Math.min(10, scenario.getWeight()));
            if ("INVALID".equals(scenario.getCode())) scenario.setWeight(Math.max(70, scenario.getWeight()));
        }
    }

    private double close(QuantDailyQuoteEntity bar) { return bar.getClosePrice().doubleValue(); }
    private BigDecimal decimal(double value) { return BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP); }
    private String format(double value) { return decimal(value).stripTrailingZeros().toPlainString(); }
}
