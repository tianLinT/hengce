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
        double latestClose = close(bars.get(bars.size() - 1));
        double atrPercent = latestClose > 0D ? atr / latestClose * 100D : 0D;
        double breakoutAtrMultiplier = config.breakoutAtrMultiplier(result.getPeriod(), atrPercent);
        double buffer = Math.max(Math.abs(confirmation) * config.getBreakoutMinPct(),
                atr * breakoutAtrMultiplier);
        double boundary = confirmation + (bullish ? buffer : -buffer);
        double softBoundary = confirmation + (bullish ? -1D : 1D) * atr * config.getSoftFailureAtrMultiplier();
        result.setBreakoutBoundaryPrice(decimal(boundary));
        result.setBreakoutBufferPrice(decimal(buffer));
        int required = config.confirmationBars(result.getPeriod(), atrPercent);
        if (config.isMarketRegimeFilterEnabled() && "RANGE".equals(result.getMarketRegime())) {
            required += Math.max(0, config.getRangeExtraConfirmationBars());
        }
        result.setRequiredConfirmationBars(required);
        result.setSoftInvalidationPrice(decimal(Math.max(0.01D, softBoundary)));
        result.setHardInvalidationPrice(result.getInvalidationPrice());

        int stable = countTrailingCloses(bars, boundary, bullish);
        result.setConfirmedBars(Math.min(stable, required));
        int confirmationIndex = activeConfirmationIndex(result, bars, stable, required);
        if (confirmationIndex >= 0) {
            result.setBarsSinceConfirmation(bars.size() - 1 - confirmationIndex);
        }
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
        else if (stable >= required) {
            String lifecycleState = resolveLifecycleState(result, bars, atr, config, bullish, confirmationIndex);
            state = lifecycleState == null ? "CONFIRMED" : lifecycleState;
        } else if (pending) state = "BREAKOUT_PENDING";
        else state = "FORMING";
        result.setSignalState(state);
        result.setPhase(state);
        removeLegacyConfirmationEvidence(result);
        if (legacyConfirmed && isDowngradedState(state)) {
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
        } else if (isCompletedState(state)) {
            retireCompletedScenarios(result, state);
        } else {
            sanitizeScenarioPaths(result, latest, atr, config);
        }
    }

    private String resolveLifecycleState(QuantPatternAnalysisVO result, List<QuantDailyQuoteEntity> bars,
            double atr, QuantPatternStrategyConfig config, boolean bullish, int confirmationIndex) {
        if (confirmationIndex < 0) return null;
        int end = bars.size() - 1;
        int firstTargetIndex = firstTargetIndex(result, bars, bullish, confirmationIndex);
        if (firstTargetIndex >= 0) {
            int age = end - firstTargetIndex;
            result.setBarsSinceTargetReached(age);
            boolean overshot = targetOvershot(result, close(bars.get(end)), atr, config, bullish);
            if (age > Math.max(1, config.targetExhaustionBars(result.getPeriod()))) {
                result.getEvidence().add("形态目标在 " + age + " 个周期前已完成" + (overshot ? "，当前仍处于目标区外侧" : ""));
                return "EXHAUSTED";
            }
            result.getEvidence().add(overshot ? "当前价格已经明显超越理论目标区" : "当前价格已经进入或越过理论目标区");
            return overshot ? "TARGET_OVERSHOT" : "TARGET_REACHED";
        }
        Integer age = result.getBarsSinceConfirmation();
        if (age != null && age > Math.max(1, config.staleBars(result.getPeriod()))) {
            result.getEvidence().add("形态确认后已经经过 " + age + " 个周期仍未到达目标，当前信号已过期");
            return "STALE";
        }
        return null;
    }

    private int activeConfirmationIndex(QuantPatternAnalysisVO result, List<QuantDailyQuoteEntity> bars,
            int trailingStable, int required) {
        if (trailingStable < required) return -1;
        int firstStable = bars.size() - trailingStable;
        int firstAfterStructure = lastAnchorIndex(result) + 1;
        int index = Math.max(firstStable, Math.max(0, firstAfterStructure));
        return bars.size() - index >= required ? index : -1;
    }

    private int lastAnchorIndex(QuantPatternAnalysisVO result) {
        return result.getAnchors().stream()
                .filter(item -> item.getBarIndex() != null)
                .mapToInt(QuantPatternAnalysisVO.Anchor::getBarIndex)
                .max().orElse(-1);
    }

    private int firstTargetIndex(QuantPatternAnalysisVO result, List<QuantDailyQuoteEntity> bars,
            boolean bullish, int confirmationIndex) {
        if (result.getTargetPriceLow() == null || result.getTargetPriceHigh() == null) return -1;
        double targetBoundary = bullish ? result.getTargetPriceLow().doubleValue() : result.getTargetPriceHigh().doubleValue();
        for (int index = Math.max(0, confirmationIndex); index < bars.size(); index++) {
            double value = close(bars.get(index));
            if (bullish ? value >= targetBoundary : value <= targetBoundary) return index;
        }
        return -1;
    }

    private boolean targetOvershot(QuantPatternAnalysisVO result, double latest, double atr,
            QuantPatternStrategyConfig config, boolean bullish) {
        double low = result.getTargetPriceLow().doubleValue();
        double high = result.getTargetPriceHigh().doubleValue();
        double buffer = Math.max(Math.max(0D, atr) * config.getTargetOvershootAtrMultiplier(), Math.abs(high - low) * 0.5D);
        return bullish ? latest > high + buffer : latest < Math.max(0.01D, low - buffer);
    }

    private boolean isCompletedState(String state) {
        return "TARGET_REACHED".equals(state) || "TARGET_OVERSHOT".equals(state)
                || "EXHAUSTED".equals(state) || "STALE".equals(state);
    }

    private boolean isDowngradedState(String state) {
        return "FORMING".equals(state) || "BREAKOUT_PENDING".equals(state)
                || "FALSE_BREAKOUT".equals(state) || "INVALIDATED".equals(state) || "STALE".equals(state);
    }

    private void retireCompletedScenarios(QuantPatternAnalysisVO result, String state) {
        result.getScenarios().clear();
        if ("STALE".equals(state)) {
            result.getRisks().add("旧形态已经超过有效观察周期，不再绘制其未来价格路径");
        } else {
            result.getRisks().add("原形态目标已经完成，不再沿用历史确认位生成未来价格路径");
        }
    }

    private void sanitizeScenarioPaths(QuantPatternAnalysisVO result, double current, double atr,
            QuantPatternStrategyConfig config) {
        if (atr <= 0D || result.getScenarios().isEmpty()) return;
        double maximumDistance = atr * Math.max(1D, config.getMaxScenarioFirstStepAtr());
        boolean removed = result.getScenarios().removeIf(item -> "MAIN".equals(item.getCode())
                && firstFuturePointTooFar(item, current, maximumDistance));
        if (removed) {
            result.getEvidence().add("主情景首个未来节点距当前价超过 "
                    + format(config.getMaxScenarioFirstStepAtr()) + " 倍ATR，已停止绘制异常路径");
            result.getRisks().add("当前价格已远离原确认区域，请等待新结构，勿把历史确认位当作价格预测");
        }
    }

    private boolean firstFuturePointTooFar(QuantPatternAnalysisVO.Scenario scenario,
            double current, double maximumDistance) {
        for (QuantPatternAnalysisVO.ScenarioPoint point : scenario.getPoints()) {
            if (point.getFutureBars() == null || point.getFutureBars() <= 0 || point.getPrice() == null) continue;
            return Math.abs(point.getPrice().doubleValue() - current) > maximumDistance;
        }
        return false;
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
        } else if ("TARGET_REACHED".equals(state)) {
            result.setSummary(name + "的理论目标区已经到达，历史方向信号已完成，不再沿用原路径推演。");
        } else if ("TARGET_OVERSHOT".equals(state)) {
            result.setSummary(name + "的理论目标区已经被明显超越，原形态不再代表当前未来走势，应等待新结构。");
        } else if ("EXHAUSTED".equals(state)) {
            result.setSummary(name + "的目标已完成且经过较长时间，当前标记为形态耗尽，仅保留历史研判结论。");
        } else if ("STALE".equals(state)) {
            result.setSummary(name + "确认后长期未到达目标，当前信号已过期，需要重新识别近期结构。");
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
