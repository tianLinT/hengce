package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.config.QuantPatternStrategyConfig;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternAnalysisVO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 扩展经典K线形态识别器。
 *
 * <p>负责三重顶底、三角形/楔形、旗形、V型、圆弧和岛形等结构；
 * 缺口与假突破只作为辅助证据，不会单独覆盖主形态。</p>
 */
final class QuantExtendedPatternDetector {

    List<QuantPatternAnalysisVO> detect(List<QuantDailyQuoteEntity> bars, String period,
            double atr, double atrPercent, QuantPatternStrategyConfig config) {
        List<QuantPatternAnalysisVO> candidates = new ArrayList<>();
        List<Pivot> pivots = findPivots(bars, period, atrPercent, config);
        detectTriplePatterns(bars, pivots, period, atr, atrPercent, candidates, config);
        detectLinePatterns(bars, pivots, period, atr, atrPercent, candidates, config);
        detectVReversal(bars, period, atr, atrPercent, candidates);
        detectRoundedReversal(bars, period, atr, atrPercent, candidates);
        detectFlag(bars, period, atr, atrPercent, candidates);
        detectIslandReversal(bars, period, atr, atrPercent, candidates);
        return candidates;
    }

    /** 给最终主形态补充次要候选、量价、缺口和假突破证据。 */
    void decorate(QuantPatternAnalysisVO result, List<QuantDailyQuoteEntity> bars, double atr,
            List<QuantPatternAnalysisVO> candidates, QuantPatternStrategyConfig config) {
        appendSecondaryCandidates(result, candidates);
        appendPatternVolumeEvidence(result, bars, config);
        appendGapEvidence(result, bars, atr, config);
        appendFalseBreakoutEvidence(result, bars, atr);
        appendBreakoutVolumeEvidence(result, bars, config);
    }
    private void detectTriplePatterns(List<QuantDailyQuoteEntity> bars, List<Pivot> pivots, String period,
            double atr, double atrPercent, List<QuantPatternAnalysisVO> candidates, QuantPatternStrategyConfig config) {
        for (int end = 4; end < pivots.size(); end++) {
            Pivot a = pivots.get(end - 4);
            Pivot b = pivots.get(end - 3);
            Pivot c = pivots.get(end - 2);
            Pivot d = pivots.get(end - 1);
            Pivot e = pivots.get(end);
            if (bars.size() - 1 - e.index > recencyLimit(period)) continue;
            String sequence = a.type + b.type + c.type + d.type + e.type;
            if ("HLHLH".equals(sequence)) {
                QuantPatternAnalysisVO candidate = buildTriple(bars, period, atr, atrPercent, a, b, c, d, e, false, config);
                if (candidate != null) candidates.add(candidate);
            } else if ("LHLHL".equals(sequence)) {
                QuantPatternAnalysisVO candidate = buildTriple(bars, period, atr, atrPercent, a, b, c, d, e, true, config);
                if (candidate != null) candidates.add(candidate);
            }
        }
    }

    private QuantPatternAnalysisVO buildTriple(List<QuantDailyQuoteEntity> bars, String period,
            double atr, double atrPercent, Pivot first, Pivot valley1, Pivot middle, Pivot valley2,
            Pivot third, boolean bottom, QuantPatternStrategyConfig config) {
        double leftSpan = Math.max(1D, middle.index - first.index);
        double rightSpan = Math.max(1D, third.index - middle.index);
        double timeSymmetry = Math.min(leftSpan, rightSpan) / Math.max(leftSpan, rightSpan);
        double structureLegRatio = structureLegRatio(first.index, valley1.index, middle.index, valley2.index, third.index);
        if (timeSymmetry < config.getMinStructureTimeSymmetry()
                || structureLegRatio > config.getMaxStructureLegRatio()) return null;
        double extremeAverage = (first.price + middle.price + third.price) / 3D;
        double similarity = maxRelativeDeviation(extremeAverage, first.price, middle.price, third.price);
        double neckline = (valley1.price + valley2.price) / 2D;
        double necklineDifference = relativeDifference(valley1.price, valley2.price);
        double depth = bottom ? neckline / extremeAverage - 1D : extremeAverage / neckline - 1D;
        double minimumDepth = Math.max(0.045D, atrPercent / 100D * 1.35D);
        double minimumLocalDepth = bottom
                ? Math.min(Math.min(valley1.price - first.price, valley1.price - middle.price),
                Math.min(valley2.price - middle.price, valley2.price - third.price)) / Math.max(0.01D, extremeAverage)
                : Math.min(Math.min(first.price - valley1.price, middle.price - valley1.price),
                Math.min(middle.price - valley2.price, third.price - valley2.price)) / Math.max(0.01D, extremeAverage);
        if (similarity > 0.105D || necklineDifference > 0.16D || depth < minimumDepth
                || minimumLocalDepth < minimumDepth * 0.45D) return null;

        int latestIndex = bars.size() - 1;
        double latest = close(bars.get(latestIndex));
        boolean confirmed = bottom ? latest > neckline * 1.005D : latest < neckline * 0.995D;
        double recency = clamp(1D - (latestIndex - third.index) / (double) recencyLimit(period), 0D, 1D);
        double volumeSupport = averageVolume(bars, Math.max(0, third.index - 2), Math.min(latestIndex, third.index + 2))
                < averageVolume(bars, Math.max(0, first.index - 2), Math.min(latestIndex, first.index + 2)) ? 1D : 0.45D;
        int confidence = clamp((int) Math.round(44D + (1D - similarity / 0.105D) * 15D
                + (1D - necklineDifference / 0.16D) * 8D + clamp(depth / 0.18D, 0D, 1D) * 12D
                + recency * 7D + volumeSupport * 5D + (confirmed ? 8D : 0D)), 48, 93);

        String name = bottom ? "三重底" : "三重顶";
        QuantPatternAnalysisVO result = base(period, bottom ? "TRIPLE_BOTTOM" : "TRIPLE_TOP", name,
                bottom ? "BULLISH" : "BEARISH", confirmed, confidence);
        double height = Math.abs(extremeAverage - neckline);
        double target = bottom ? neckline + height : Math.max(0.01D, neckline - height);
        double invalidation = bottom ? Math.min(Math.min(first.price, middle.price), third.price) - atr
                : Math.max(Math.max(first.price, middle.price), third.price) + atr;
        setLevels(result, neckline, invalidation, target, atr);
        result.setSummary(name + (confirmed ? "已越过颈线，观察回踩/反抽是否守住确认位。" : "仍在形成，必须等待收盘越过颈线。"));
        anchor(result, "extreme-1", bottom ? "底1" : "顶1", first, "EXTREME");
        anchor(result, "neckline-1", "颈线点1", valley1, "NECKLINE");
        anchor(result, "extreme-2", bottom ? "底2" : "顶2", middle, "EXTREME");
        anchor(result, "neckline-2", "颈线点2", valley2, "NECKLINE");
        anchor(result, "extreme-3", bottom ? "底3" : "顶3", third, "EXTREME");
        result.getEvidence().add("三次极值最大偏差 " + percent(similarity * 100D) + "，两处颈线价差 " + percent(necklineDifference * 100D)
                + "，时间对称度 " + percent(timeSymmetry * 100D) + "，腿段最大比 " + format(structureLegRatio));
        result.getEvidence().add("形态高度 " + percent(depth * 100D) + (confirmed ? "，收盘已确认" : "，收盘尚未确认"));
        addDirectionalScenarios(result, bars.get(latestIndex), neckline, extremeAverage, target, invalidation, bottom, confirmed);
        return result;
    }

    private void detectLinePatterns(List<QuantDailyQuoteEntity> bars, List<Pivot> pivots, String period,
            double atr, double atrPercent, List<QuantPatternAnalysisVO> candidates, QuantPatternStrategyConfig config) {
        int lookback = "month".equals(period) ? 15 : "week".equals(period) ? 30 : 65;
        int fromIndex = Math.max(0, bars.size() - lookback);
        List<Pivot> highs = new ArrayList<>();
        List<Pivot> lows = new ArrayList<>();
        for (Pivot pivot : pivots) {
            if (pivot.index < fromIndex) continue;
            if ("H".equals(pivot.type)) highs.add(pivot); else lows.add(pivot);
        }
        if (highs.size() < 3 || lows.size() < 3) return;
        highs = tail(highs, 4);
        lows = tail(lows, 4);
        LineFit upperFit = lineFit(highs);
        LineFit lowerFit = lineFit(lows);
        int start = Math.min(highs.get(0).index, lows.get(0).index);
        int end = bars.size() - 1;
        if (end - start < 9) return;
        double upperStart = upperFit.at(start);
        double lowerStart = lowerFit.at(start);
        double upperEnd = upperFit.at(end);
        double lowerEnd = lowerFit.at(end);
        double widthStart = upperStart - lowerStart;
        double widthEnd = upperEnd - lowerEnd;
        double mean = Math.max(0.01D, (upperStart + lowerStart + upperEnd + lowerEnd) / 4D);
        if (widthStart <= 0D || widthEnd <= 0D) return;
        double upperMove = (upperEnd - upperStart) / mean;
        double lowerMove = (lowerEnd - lowerStart) / mean;
        double flatThreshold = Math.max(0.025D, atrPercent / 100D * 0.8D);
        boolean converging = widthEnd < widthStart * 0.78D;
        boolean expanding = widthEnd > widthStart * 1.28D;
        String type = null;
        String name = null;
        String expectedDirection = null;
        if (converging && Math.abs(upperMove) <= flatThreshold && lowerMove > flatThreshold) {
            type = "ASCENDING_TRIANGLE"; name = "上升三角形"; expectedDirection = "BULLISH";
        } else if (converging && Math.abs(lowerMove) <= flatThreshold && upperMove < -flatThreshold) {
            type = "DESCENDING_TRIANGLE"; name = "下降三角形"; expectedDirection = "BEARISH";
        } else if (converging && upperMove < -flatThreshold && lowerMove > flatThreshold) {
            type = "SYMMETRICAL_TRIANGLE"; name = "对称三角形"; expectedDirection = "NEUTRAL";
        } else if (converging && upperMove > flatThreshold && lowerMove > upperMove + 0.012D) {
            type = "RISING_WEDGE"; name = "上升楔形"; expectedDirection = "BEARISH";
        } else if (converging && lowerMove < -flatThreshold && upperMove < lowerMove - 0.012D) {
            type = "FALLING_WEDGE"; name = "下降楔形"; expectedDirection = "BULLISH";
        } else if (expanding && upperMove > flatThreshold && lowerMove < -flatThreshold) {
            type = "BROADENING"; name = "扩散形态（喇叭口）"; expectedDirection = "BEARISH";
        }
        if (type == null) return;

        double latest = close(bars.get(end));
        boolean breakUp = latest > upperEnd * 1.004D;
        boolean breakDown = latest < lowerEnd * 0.996D;
        boolean confirmed = breakUp || breakDown;
        String direction = breakUp ? "BULLISH" : breakDown ? "BEARISH" : expectedDirection;
        double fitQuality = (upperFit.rSquared + lowerFit.rSquared) / 2D;
        double structure = expanding ? clamp(widthEnd / widthStart - 1D, 0D, 1D)
                : clamp(1D - widthEnd / widthStart, 0D, 1D);
        int confidence = clamp((int) Math.round(47D + fitQuality * 18D + structure * 16D
                + (confirmed ? 9D : 0D)), 48, 90);
        QuantPatternAnalysisVO result = base(period, type, name, direction, confirmed, confidence);
        double height = Math.max(widthStart, widthEnd);
        boolean bullish = "BULLISH".equals(direction);
        double confirmation = bullish ? upperEnd : lowerEnd;
        double invalidation = bullish ? lowerEnd - atr : upperEnd + atr;
        double target = bullish ? confirmation + height * 0.62D : Math.max(0.01D, confirmation - height * 0.62D);
        setLevels(result, confirmation, invalidation, target, atr);
        result.setSummary(name + (confirmed ? "已出现收盘突破，仍需成交量和回踩确认。" : "处于边界收敛/扩张阶段，等待收盘选择方向。"));
        anchor(result, "upper-start", "上轨起点", highs.get(0), "RESISTANCE");
        anchor(result, "upper-end", "上轨", highs.get(highs.size() - 1), "RESISTANCE");
        anchor(result, "lower-start", "下轨起点", lows.get(0), "SUPPORT");
        anchor(result, "lower-end", "下轨", lows.get(lows.size() - 1), "SUPPORT");
        result.getEvidence().add("上轨变动 " + percent(upperMove * 100D) + "，下轨变动 " + percent(lowerMove * 100D));
        result.getEvidence().add("边界拟合强度 R²=" + format(fitQuality) + "，末端宽度为初始宽度的 " + percent(widthEnd / widthStart * 100D));
        if ("NEUTRAL".equals(direction)) addNeutralBreakoutScenarios(result, bars.get(end), lowerEnd, upperEnd, height);
        else addDirectionalScenarios(result, bars.get(end), confirmation, (upperEnd + lowerEnd) / 2D, target, invalidation, bullish, confirmed);
        candidates.add(result);
    }

    private void detectVReversal(List<QuantDailyQuoteEntity> bars, String period, double atr,
            double atrPercent, List<QuantPatternAnalysisVO> candidates) {
        int end = bars.size() - 1;
        int start = Math.max(0, end - 48);
        double threshold = Math.max(0.09D, atrPercent / 100D * 3.6D);
        QuantPatternAnalysisVO best = null;
        for (int pivot = start + 6; pivot <= end - 3; pivot++) {
            int preStart = Math.max(start, pivot - 18);
            IndexedValue preHigh = maxClose(bars, preStart, pivot - 2);
            IndexedValue preLow = minClose(bars, preStart, pivot - 2);
            double latest = close(bars.get(end));
            double pivotLow = low(bars.get(pivot));
            double pivotHigh = high(bars.get(pivot));
            double drop = preHigh.value <= 0D ? 0D : 1D - pivotLow / preHigh.value;
            double rebound = pivotLow <= 0D ? 0D : latest / pivotLow - 1D;
            if (drop >= threshold && rebound >= drop * 0.58D && end - pivot <= 20) {
                QuantPatternAnalysisVO candidate = buildV(bars, period, atr, preHigh, pivot, pivotLow, true, drop, rebound);
                if (best == null || candidate.getConfidence() > best.getConfidence()) best = candidate;
            }
            double rise = preLow.value <= 0D ? 0D : pivotHigh / preLow.value - 1D;
            double retreat = pivotHigh <= 0D ? 0D : 1D - latest / pivotHigh;
            if (rise >= threshold && retreat >= rise * 0.58D && end - pivot <= 20) {
                QuantPatternAnalysisVO candidate = buildV(bars, period, atr, preLow, pivot, pivotHigh, false, rise, retreat);
                if (best == null || candidate.getConfidence() > best.getConfidence()) best = candidate;
            }
        }
        if (best != null) candidates.add(best);
    }

    private QuantPatternAnalysisVO buildV(List<QuantDailyQuoteEntity> bars, String period, double atr,
            IndexedValue pre, int pivotIndex, double pivotPrice, boolean bottom, double firstLeg, double secondLeg) {
        int end = bars.size() - 1;
        double latest = close(bars.get(end));
        boolean confirmed = bottom ? latest >= pre.value * 0.995D : latest <= pre.value * 1.005D;
        double recoveryRatio = secondLeg / Math.max(0.0001D, firstLeg);
        double timeRatio = Math.min(pivotIndex - pre.index, end - pivotIndex)
                / (double) Math.max(1, Math.max(pivotIndex - pre.index, end - pivotIndex));
        int confidence = clamp((int) Math.round(49D + clamp(firstLeg / 0.24D, 0D, 1D) * 13D
                + clamp(recoveryRatio, 0D, 1.2D) * 12D + timeRatio * 8D + (confirmed ? 8D : 0D)), 50, 89);
        String name = bottom ? "V型底" : "V型顶";
        QuantPatternAnalysisVO result = base(period, bottom ? "V_BOTTOM" : "V_TOP", name,
                bottom ? "BULLISH" : "BEARISH", confirmed, confidence);
        double confirmation = pre.value;
        double invalidation = bottom ? pivotPrice - atr : pivotPrice + atr;
        double height = Math.abs(pre.value - pivotPrice);
        double target = bottom ? confirmation + height * 0.382D : Math.max(0.01D, confirmation - height * 0.382D);
        setLevels(result, confirmation, invalidation, target, atr);
        result.setSummary(name + "属于快速情绪反转，" + (confirmed ? "已收复起跌/起涨区。" : "尚未收复起跌/起涨区，容错较低。"));
        anchor(result, "v-start", bottom ? "起跌点" : "起涨点", pre.index, bars.get(pre.index).getTradeDate(), pre.value, "EXTREME");
        anchor(result, "v-pivot", bottom ? "尖底" : "尖顶", pivotIndex, bars.get(pivotIndex).getTradeDate(), pivotPrice, "EXTREME");
        anchor(result, "v-latest", "当前", end, bars.get(end).getTradeDate(), latest, "CURRENT");
        result.getEvidence().add("第一段幅度 " + percent(firstLeg * 100D) + "，反向恢复比例 " + percent(recoveryRatio * 100D));
        result.getRisks().add("V型反转缺少横盘换手，追价时应缩小仓位并严格使用失效价");
        addDirectionalScenarios(result, bars.get(end), confirmation, pivotPrice, target, invalidation, bottom, confirmed);
        return result;
    }

    private void detectRoundedReversal(List<QuantDailyQuoteEntity> bars, String period, double atr,
            double atrPercent, List<QuantPatternAnalysisVO> candidates) {
        int length = Math.min(66, bars.size());
        if (length < 45) return;
        int start = bars.size() - length;
        int third = length / 3;
        List<QuantDailyQuoteEntity> left = bars.subList(start, start + third);
        List<QuantDailyQuoteEntity> middle = bars.subList(start + third, start + third * 2);
        List<QuantDailyQuoteEntity> right = bars.subList(start + third * 2, bars.size());
        SimpleRegression leftFit = regression(left);
        SimpleRegression middleFit = regression(middle);
        SimpleRegression rightFit = regression(right);
        double mean = averageClose(bars, start, bars.size() - 1);
        double leftMove = leftFit.slope * left.size() / mean;
        double middleMove = middleFit.slope * middle.size() / mean;
        double rightMove = rightFit.slope * right.size() / mean;
        double leftMean = averageClose(left, 0, left.size() - 1);
        double middleMean = averageClose(middle, 0, middle.size() - 1);
        double rightMean = averageClose(right, 0, right.size() - 1);
        double threshold = Math.max(0.045D, atrPercent / 100D * 1.5D);
        boolean bottom = leftMove < -threshold && Math.abs(middleMove) < threshold
                && rightMove > threshold && middleMean < Math.min(leftMean, rightMean) * 0.96D;
        boolean top = leftMove > threshold && Math.abs(middleMove) < threshold
                && rightMove < -threshold && middleMean > Math.max(leftMean, rightMean) * 1.04D;
        if (!bottom && !top) return;
        IndexedValue extreme = bottom ? minClose(bars, start + third, start + third * 2 - 1)
                : maxClose(bars, start + third, start + third * 2 - 1);
        double edge = (leftMean + rightMean) / 2D;
        double depth = Math.abs(edge - extreme.value);
        int nearCount = 0;
        for (int index = start + third; index < start + third * 2; index++) {
            if (Math.abs(close(bars.get(index)) - extreme.value) <= depth * 0.28D) nearCount++;
        }
        if (nearCount < 4) return;
        int end = bars.size() - 1;
        double latest = close(bars.get(end));
        boolean confirmed = bottom ? latest > leftMean * 1.005D : latest < leftMean * 0.995D;
        int confidence = clamp((int) Math.round(49D + clamp(depth / mean / 0.18D, 0D, 1D) * 14D
                + clamp(nearCount / 10D, 0D, 1D) * 10D + (leftFit.rSquared + rightFit.rSquared) * 6D
                + (confirmed ? 8D : 0D)), 50, 87);
        String name = bottom ? "圆弧底" : "圆弧顶";
        QuantPatternAnalysisVO result = base(period, bottom ? "ROUNDED_BOTTOM" : "ROUNDED_TOP", name,
                bottom ? "BULLISH" : "BEARISH", confirmed, confidence);
        double confirmation = leftMean;
        double invalidation = bottom ? extreme.value - atr : extreme.value + atr;
        double target = bottom ? confirmation + depth : Math.max(0.01D, confirmation - depth);
        setLevels(result, confirmation, invalidation, target, atr);
        result.setSummary(name + "呈缓慢拐弯结构，" + (confirmed ? "边缘价格已经确认。" : "仍需突破左侧边缘并配合放量。"));
        anchor(result, "arc-left", "左沿", start + third / 2, bars.get(start + third / 2).getTradeDate(), leftMean, "EDGE");
        anchor(result, "arc-center", bottom ? "弧底" : "弧顶", extreme.index, bars.get(extreme.index).getTradeDate(), extreme.value, "EXTREME");
        anchor(result, "arc-right", "右沿", end - third / 2, bars.get(end - third / 2).getTradeDate(), rightMean, "EDGE");
        result.getEvidence().add("左/中/右分段走势 " + percent(leftMove * 100D) + " / " + percent(middleMove * 100D) + " / " + percent(rightMove * 100D));
        result.getEvidence().add("中部有 " + nearCount + " 根K线靠近弧形极值，区别于单点V型反转");
        addDirectionalScenarios(result, bars.get(end), confirmation, extreme.value, target, invalidation, bottom, confirmed);
        candidates.add(result);
    }

    private void detectFlag(List<QuantDailyQuoteEntity> bars, String period, double atr,
            double atrPercent, List<QuantPatternAnalysisVO> candidates) {
        int end = bars.size() - 1;
        QuantPatternAnalysisVO best = null;
        for (int consolidationLength = 8; consolidationLength <= 16; consolidationLength++) {
            for (int impulseLength = 5; impulseLength <= 11; impulseLength++) {
                int impulseStart = end - consolidationLength - impulseLength;
                int impulseEnd = end - consolidationLength;
                int flagStart = impulseEnd + 1;
                int flagEnd = end - 1;
                if (impulseStart < 0 || flagStart >= flagEnd) continue;
                double startPrice = close(bars.get(impulseStart));
                double poleEnd = close(bars.get(impulseEnd));
                double impulse = poleEnd / startPrice - 1D;
                double threshold = Math.max(0.085D, atrPercent / 100D * 3.2D);
                if (Math.abs(impulse) < threshold) continue;
                boolean bullish = impulse > 0D;
                List<QuantDailyQuoteEntity> flagBars = bars.subList(flagStart, flagEnd + 1);
                SimpleRegression fit = regression(flagBars);
                double flagMove = fit.slope * flagBars.size() / poleEnd;
                Range flagRange = range(bars, flagStart, flagEnd);
                double flagWidth = (flagRange.high - flagRange.low) / poleEnd;
                boolean slopeOk = bullish ? flagMove <= 0.018D && flagMove > -Math.abs(impulse) * 0.55D
                        : flagMove >= -0.018D && flagMove < Math.abs(impulse) * 0.55D;
                if (!slopeOk || flagWidth > Math.abs(impulse) * 0.58D) continue;
                double impulseVolume = averageVolume(bars, impulseStart, impulseEnd);
                double flagVolume = averageVolume(bars, flagStart, flagEnd);
                double latest = close(bars.get(end));
                boolean confirmed = bullish ? latest > flagRange.high * 1.004D : latest < flagRange.low * 0.996D;
                int confidence = clamp((int) Math.round(48D + clamp(Math.abs(impulse) / 0.22D, 0D, 1D) * 15D
                        + clamp(1D - flagWidth / Math.abs(impulse), 0D, 1D) * 12D
                        + (flagVolume > 0D && impulseVolume > 0D && flagVolume < impulseVolume * 0.9D ? 7D : 2D)
                        + (confirmed ? 9D : 0D)), 50, 89);
                String name = bullish ? "上升旗形" : "下降旗形";
                QuantPatternAnalysisVO result = base(period, bullish ? "BULL_FLAG" : "BEAR_FLAG", name,
                        bullish ? "BULLISH" : "BEARISH", confirmed, confidence);
                double confirmation = bullish ? flagRange.high : flagRange.low;
                double invalidation = bullish ? flagRange.low - atr : flagRange.high + atr;
                double poleHeight = Math.abs(poleEnd - startPrice);
                double target = bullish ? confirmation + poleHeight : Math.max(0.01D, confirmation - poleHeight);
                setLevels(result, confirmation, invalidation, target, atr);
                result.setSummary(name + "由快速旗杆和反向小幅整理组成，" + (confirmed ? "已突破旗面。" : "等待突破旗面边界。"));
                anchor(result, "pole-start", "旗杆起点", impulseStart, bars.get(impulseStart).getTradeDate(), startPrice, "POLE");
                anchor(result, "pole-end", "旗杆终点", impulseEnd, bars.get(impulseEnd).getTradeDate(), poleEnd, "POLE");
                anchor(result, "flag-high", "旗面上沿", flagRange.highIndex, bars.get(flagRange.highIndex).getTradeDate(), flagRange.high, "RESISTANCE");
                anchor(result, "flag-low", "旗面下沿", flagRange.lowIndex, bars.get(flagRange.lowIndex).getTradeDate(), flagRange.low, "SUPPORT");
                result.getEvidence().add("旗杆幅度 " + percent(impulse * 100D) + "，旗面宽度 " + percent(flagWidth * 100D));
                result.getEvidence().add(flagVolume < impulseVolume * 0.9D ? "整理期成交量较旗杆期收缩" : "整理期缩量不明显，确认度受限");
                addDirectionalScenarios(result, bars.get(end), confirmation, (flagRange.high + flagRange.low) / 2D,
                        target, invalidation, bullish, confirmed);
                if (best == null || result.getConfidence() > best.getConfidence()) best = result;
            }
        }
        if (best != null) candidates.add(best);
    }

    private void detectIslandReversal(List<QuantDailyQuoteEntity> bars, String period, double atr,
            double atrPercent, List<QuantPatternAnalysisVO> candidates) {
        int end = bars.size() - 1;
        int start = Math.max(1, end - 45);
        double buffer = Math.max(atr * 0.12D, close(bars.get(end)) * 0.0015D);
        for (int firstGap = start; firstGap <= end - 2; firstGap++) {
            boolean gapUp = low(bars.get(firstGap)) > high(bars.get(firstGap - 1)) + buffer;
            boolean gapDown = high(bars.get(firstGap)) < low(bars.get(firstGap - 1)) - buffer;
            for (int secondGap = firstGap + 1; secondGap <= Math.min(end, firstGap + 8); secondGap++) {
                boolean exitDown = high(bars.get(secondGap)) < low(bars.get(secondGap - 1)) - buffer;
                boolean exitUp = low(bars.get(secondGap)) > high(bars.get(secondGap - 1)) + buffer;
                if ((gapUp && exitDown) || (gapDown && exitUp)) {
                    boolean bottom = gapDown && exitUp;
                    QuantPatternAnalysisVO result = buildIsland(bars, period, atr, firstGap, secondGap, bottom);
                    candidates.add(result);
                }
            }
        }
    }

    private QuantPatternAnalysisVO buildIsland(List<QuantDailyQuoteEntity> bars, String period, double atr,
            int firstGap, int secondGap, boolean bottom) {
        int end = bars.size() - 1;
        Range island = range(bars, firstGap, secondGap - 1);
        double confirmation = bottom ? high(bars.get(secondGap - 1)) : low(bars.get(secondGap - 1));
        double invalidation = bottom ? island.low - atr : island.high + atr;
        double height = island.high - island.low;
        double target = bottom ? confirmation + Math.max(height, atr * 2D)
                : Math.max(0.01D, confirmation - Math.max(height, atr * 2D));
        int confidence = clamp(68 + (end - secondGap <= 5 ? 8 : 2), 60, 88);
        String name = bottom ? "岛形底" : "岛形顶";
        QuantPatternAnalysisVO result = base(period, bottom ? "ISLAND_BOTTOM" : "ISLAND_TOP", name,
                bottom ? "BULLISH" : "BEARISH", true, confidence);
        setLevels(result, confirmation, invalidation, target, atr);
        result.setSummary(name + "由两个方向相反且未回补的缺口隔离形成，属于强反转信号。" );
        anchor(result, "island-entry", "进入缺口", firstGap, bars.get(firstGap).getTradeDate(), close(bars.get(firstGap)), "GAP");
        anchor(result, "island-extreme", bottom ? "岛底" : "岛顶", bottom ? island.lowIndex : island.highIndex,
                bars.get(bottom ? island.lowIndex : island.highIndex).getTradeDate(), bottom ? island.low : island.high, "EXTREME");
        anchor(result, "island-exit", "离开缺口", secondGap, bars.get(secondGap).getTradeDate(), close(bars.get(secondGap)), "GAP");
        result.getEvidence().add("岛形区间持续 " + (secondGap - firstGap) + " 个周期，左右缺口方向相反");
        result.getRisks().add("缺口一旦快速回补，岛形反转有效性将明显下降");
        addDirectionalScenarios(result, bars.get(end), confirmation, (island.high + island.low) / 2D,
                target, invalidation, bottom, true);
        return result;
    }

    private void appendSecondaryCandidates(QuantPatternAnalysisVO result, List<QuantPatternAnalysisVO> candidates) {
        List<QuantPatternAnalysisVO> sorted = new ArrayList<>(candidates);
        sorted.sort(Comparator.comparing(QuantPatternAnalysisVO::getConfidence).reversed());
        Set<String> names = new LinkedHashSet<>();
        for (QuantPatternAnalysisVO candidate : sorted) {
            if (candidate.getPatternType().equals(result.getPatternType())) continue;
            names.add(candidate.getPatternName() + "(" + candidate.getConfidence() + ")");
            if (names.size() >= 3) break;
        }
        if (!names.isEmpty()) result.getEvidence().add("次要形态候选：" + String.join("、", names));
    }

    private void appendGapEvidence(QuantPatternAnalysisVO result, List<QuantDailyQuoteEntity> bars, double atr,
            QuantPatternStrategyConfig config) {
        List<String> gaps = new ArrayList<>();
        int start = Math.max(1, bars.size() - 80);
        int structureEnd = lastAnchorIndex(result);
        double confirmation = result.getConfirmationPrice() == null ? 0D : result.getConfirmationPrice().doubleValue();
        boolean bullish = "BULLISH".equals(result.getDirection());
        boolean bearish = "BEARISH".equals(result.getDirection());
        boolean breakoutAwarded = false;
        boolean exhaustionPenalized = false;
        for (int index = start; index < bars.size(); index++) {
            QuantDailyQuoteEntity previous = bars.get(index - 1);
            QuantDailyQuoteEntity current = bars.get(index);
            double threshold = Math.max(atr * 0.18D, close(previous) * 0.002D);
            boolean up = low(current) > high(previous) + threshold;
            boolean down = high(current) < low(previous) - threshold;
            if (!up && !down) continue;
            double gapSize = up ? low(current) - high(previous) : low(previous) - high(current);
            String type = classifyGap(bars, index, up);
            boolean filled = isGapFilled(bars, index, up, up ? high(previous) : low(previous));
            gaps.add(current.getTradeDate() + " " + type + "（" + (up ? "向上" : "向下") + " "
                    + percent(gapSize / close(previous) * 100D) + (filled ? "，已回补" : "，未回补") + "）");

            double gapReference = up ? low(current) : high(current);
            boolean nearConfirmation = confirmation > 0D
                    && Math.abs(gapReference - confirmation) <= Math.max(atr * 1.5D, confirmation * 0.025D);
            boolean aligned = (bullish && up) || (bearish && down);
            boolean linked = index >= Math.max(1, structureEnd - 1) && nearConfirmation && aligned;
            if (!linked) continue;
            if (filled && type.contains("突破缺口")) {
                addEvidenceOnce(result, "确认边界附近的突破缺口已经回补，本次不计入缺口加分");
            } else if (!filled && type.contains("突破缺口") && !breakoutAwarded) {
                adjustConfidence(result, config.getGapBreakoutBonus());
                result.getEvidence().add("确认边界附近出现方向一致且未回补的突破缺口，形态强度 +"
                        + config.getGapBreakoutBonus());
                breakoutAwarded = true;
            }
            if (!filled && type.contains("衰竭缺口") && !exhaustionPenalized) {
                adjustConfidence(result, -config.getGapExhaustionPenalty());
                result.getRisks().add("确认区域附近出现衰竭缺口候选，追涨/杀跌风险上升，形态强度 -"
                        + config.getGapExhaustionPenalty());
                exhaustionPenalized = true;
            }
        }
        int from = Math.max(0, gaps.size() - 3);
        for (int index = from; index < gaps.size(); index++) result.getEvidence().add("缺口信号：" + gaps.get(index));
    }
    private String classifyGap(List<QuantDailyQuoteEntity> bars, int index, boolean up) {
        int lookbackStart = Math.max(0, index - 20);
        Range prior = range(bars, lookbackStart, index - 1);
        double priorReturn = close(bars.get(index - 1)) / close(bars.get(lookbackStart)) - 1D;
        double volumeRatio = averageVolume(bars, Math.max(0, index - 3), index)
                / Math.max(1D, averageVolume(bars, Math.max(0, index - 20), index - 1));
        boolean beyondRange = up ? close(bars.get(index)) > prior.high : close(bars.get(index)) < prior.low;
        boolean extendedTrend = up ? priorReturn > 0.15D : priorReturn < -0.15D;
        if (extendedTrend && volumeRatio > 1.45D) return "衰竭缺口候选";
        if (beyondRange && volumeRatio > 1.2D) return "突破缺口候选";
        if ((up && priorReturn > 0.07D) || (!up && priorReturn < -0.07D)) return "持续缺口候选";
        return "普通缺口";
    }

    private boolean isGapFilled(List<QuantDailyQuoteEntity> bars, int gapIndex, boolean up, double boundary) {
        for (int index = gapIndex + 1; index < bars.size(); index++) {
            if (up && low(bars.get(index)) <= boundary) return true;
            if (!up && high(bars.get(index)) >= boundary) return true;
        }
        return false;
    }

    private void appendFalseBreakoutEvidence(QuantPatternAnalysisVO result, List<QuantDailyQuoteEntity> bars, double atr) {
        if (bars.size() < 35) return;
        int end = bars.size() - 1;
        Range prior = range(bars, end - 32, end - 2);
        QuantDailyQuoteEntity probe = bars.get(end - 1);
        QuantDailyQuoteEntity latest = bars.get(end);
        if (high(probe) > prior.high + atr * 0.2D && close(latest) < prior.high) {
            result.getEvidence().add("假突破警报：上一周期刺破压力后，最新收盘重新回到压力下方");
            result.getRisks().add("存在向上假突破/诱多特征，不能仅凭盘中刺破追涨");
        }
        if (low(probe) < prior.low - atr * 0.2D && close(latest) > prior.low) {
            result.getEvidence().add("假突破警报：上一周期刺破支撑后，最新收盘重新回到支撑上方");
            result.getRisks().add("存在向下假突破/诱空特征，应等待收盘和成交量二次确认");
        }
    }

    private void appendPatternVolumeEvidence(QuantPatternAnalysisVO result,
            List<QuantDailyQuoteEntity> bars, QuantPatternStrategyConfig config) {
        String type = result.getPatternType();
        int firstIndex;
        int laterIndex;
        if ("HEAD_SHOULDERS_TOP".equals(type) || "INVERSE_HEAD_SHOULDERS".equals(type)) {
            firstIndex = anchorIndex(result, "head");
            laterIndex = anchorIndex(result, "right-shoulder");
        } else if ("DOUBLE_TOP".equals(type) || "DOUBLE_BOTTOM".equals(type)) {
            firstIndex = anchorIndex(result, "first");
            laterIndex = anchorIndex(result, "second");
        } else if ("TRIPLE_TOP".equals(type) || "TRIPLE_BOTTOM".equals(type)) {
            firstIndex = anchorIndex(result, "extreme-1");
            int secondIndex = anchorIndex(result, "extreme-2");
            int thirdIndex = anchorIndex(result, "extreme-3");
            laterIndex = secondIndex >= 0 && thirdIndex >= 0 ? Math.max(secondIndex, thirdIndex) : -1;
        } else {
            return;
        }
        if (firstIndex < 0 || laterIndex < 0) return;
        double firstVolume = averageVolume(bars, firstIndex - 2, firstIndex + 2);
        double laterVolume;
        if ("TRIPLE_TOP".equals(type) || "TRIPLE_BOTTOM".equals(type)) {
            int secondIndex = anchorIndex(result, "extreme-2");
            int thirdIndex = anchorIndex(result, "extreme-3");
            double secondVolume = averageVolume(bars, secondIndex - 2, secondIndex + 2);
            double thirdVolume = averageVolume(bars, thirdIndex - 2, thirdIndex + 2);
            laterVolume = secondVolume > 0D && thirdVolume > 0D ? (secondVolume + thirdVolume) / 2D : 0D;
        } else {
            laterVolume = averageVolume(bars, laterIndex - 2, laterIndex + 2);
        }
        if (firstVolume <= 0D || laterVolume <= 0D) {
            addEvidenceOnce(result, "形态关键点成交量数据缺失，本次内部缩量特征不参与评分");
            return;
        }
        double ratio = laterVolume / firstVolume;
        if (ratio <= config.getStructureVolumeRatioMax()) {
            adjustConfidence(result, config.getVolumeEvidenceBonus());
            result.getEvidence().add("形态后续关键点成交量为前一关键点的 " + percent(ratio * 100D)
                    + "，符合缩量特征，形态强度 +" + config.getVolumeEvidenceBonus());
        } else {
            adjustConfidence(result, -config.getVolumeRiskPenalty());
            result.getRisks().add("形态后续关键点未缩量（成交量比 " + format(ratio)
                    + "），形态强度 -" + config.getVolumeRiskPenalty());
        }
    }

    private void appendBreakoutVolumeEvidence(QuantPatternAnalysisVO result, List<QuantDailyQuoteEntity> bars,
            QuantPatternStrategyConfig config) {
        if (!"CONFIRMED".equals(result.getPhase()) || bars.size() < 22
                || result.getBarsSinceConfirmation() == null) return;
        int end = bars.size() - 1;
        int confirmationIndex = Math.max(1, end - result.getBarsSinceConfirmation());
        double baseline = averageVolume(bars, confirmationIndex - 20, confirmationIndex - 1);
        double breakoutVolume = volume(bars.get(confirmationIndex));
        if (baseline <= 0D || breakoutVolume <= 0D) {
            addEvidenceOnce(result, "突破位置成交量数据缺失，本次突破量价评分不加分也不扣分");
            return;
        }
        double ratio = breakoutVolume / baseline;
        result.getEvidence().add("突破确认量比 " + format(ratio) + "（确认K线成交量/此前20周期均量）");
        if ("BULLISH".equals(result.getDirection())) {
            if (ratio < config.getUpVolumeRatioMin()) {
                adjustConfidence(result, -config.getVolumeRiskPenalty());
                result.getRisks().add("向上突破量比低于 " + format(config.getUpVolumeRatioMin())
                        + "，形态强度 -" + config.getVolumeRiskPenalty());
            } else if (ratio > config.getUpVolumeRatioMax()) {
                adjustConfidence(result, -config.getVolumeRiskPenalty());
                result.getRisks().add("向上突破量比超过 " + format(config.getUpVolumeRatioMax())
                        + "，存在脉冲诱多或短期透支风险，形态强度 -" + config.getVolumeRiskPenalty());
            } else {
                adjustConfidence(result, config.getVolumeEvidenceBonus());
                result.getEvidence().add("向上突破量比位于有效区间，形态强度 +" + config.getVolumeEvidenceBonus());
            }
        } else if ("BEARISH".equals(result.getDirection())) {
            result.getEvidence().add("向下破位不强制要求放量，当前量比仅作为风险证据，不参与硬性否决");
        }
    }

    private int anchorIndex(QuantPatternAnalysisVO result, String key) {
        for (QuantPatternAnalysisVO.Anchor anchor : result.getAnchors()) {
            if (key.equals(anchor.getKey()) && anchor.getBarIndex() != null) return anchor.getBarIndex();
        }
        return -1;
    }

    private int lastAnchorIndex(QuantPatternAnalysisVO result) {
        int resultIndex = -1;
        for (QuantPatternAnalysisVO.Anchor anchor : result.getAnchors()) {
            if (anchor.getBarIndex() != null) resultIndex = Math.max(resultIndex, anchor.getBarIndex());
        }
        return resultIndex;
    }

    private void adjustConfidence(QuantPatternAnalysisVO result, int delta) {
        int current = result.getConfidence() == null ? 0 : result.getConfidence();
        result.setConfidence(clamp(current + delta, 0, 100));
    }

    private void addEvidenceOnce(QuantPatternAnalysisVO result, String evidence) {
        if (!result.getEvidence().contains(evidence)) result.getEvidence().add(evidence);
    }
    private List<Pivot> findPivots(List<QuantDailyQuoteEntity> bars, String period, double atrPercent,
            QuantPatternStrategyConfig config) {
        int window = Math.max(1, config.swingWindow(period));
        List<Pivot> raw = new ArrayList<>();
        for (int index = window; index < bars.size() - window; index++) {
            boolean localHigh = true;
            boolean localLow = true;
            for (int offset = -window; offset <= window; offset++) {
                if (offset == 0) continue;
                localHigh &= high(bars.get(index)) >= high(bars.get(index + offset));
                localLow &= low(bars.get(index)) <= low(bars.get(index + offset));
            }
            if (localHigh && !localLow) raw.add(new Pivot("H", index, bars.get(index).getTradeDate(), high(bars.get(index))));
            if (localLow && !localHigh) raw.add(new Pivot("L", index, bars.get(index).getTradeDate(), low(bars.get(index))));
        }
        double minimumMove = Math.max(config.minSwingPct(period),
                atrPercent / 100D * config.getMinSwingAtrMultiplier());
        List<Pivot> filtered = new ArrayList<>();
        for (Pivot pivot : raw) {
            if (filtered.isEmpty()) { filtered.add(pivot); continue; }
            Pivot previous = filtered.get(filtered.size() - 1);
            if (previous.type.equals(pivot.type)) {
                boolean extreme = "H".equals(pivot.type) ? pivot.price > previous.price : pivot.price < previous.price;
                if (extreme) filtered.set(filtered.size() - 1, pivot);
            } else if (relativeDifference(previous.price, pivot.price) >= minimumMove) filtered.add(pivot);
        }
        int from = Math.max(0, filtered.size() - 24);
        return new ArrayList<>(filtered.subList(from, filtered.size()));
    }

    private void addDirectionalScenarios(QuantPatternAnalysisVO result, QuantDailyQuoteEntity latestBar,
            double confirmation, double consolidation, double target, double invalidation,
            boolean bullish, boolean confirmed) {
        int mainWeight = clamp(result.getConfidence() - (confirmed ? 14 : 22), 35, 70);
        int invalidWeight = confirmed ? 12 : 18;
        int alternateWeight = 100 - mainWeight - invalidWeight;
        QuantPatternAnalysisVO.Scenario main = scenario("MAIN", "主情景", bullish ? "BULLISH" : "BEARISH",
                "#f4c20d", mainWeight, (bullish ? "收盘站上" : "收盘跌破") + format(confirmation),
                (bullish ? "重新跌回" : "重新站回") + format(confirmation));
        point(main, "当前", latestBar.getTradeDate(), 0, close(latestBar));
        point(main, "确认", null, 3, confirmation);
        point(main, "回踩/反抽", null, 8, confirmation + (bullish ? 1D : -1D) * Math.abs(confirmation - consolidation) * 0.16D);
        point(main, "目标区", null, 16, target);
        result.getScenarios().add(main);
        QuantPatternAnalysisVO.Scenario alternate = scenario("ALTERNATE", "备选整理", "NEUTRAL", "#29b6f6",
                alternateWeight, "确认价附近反复但未形成有效突破", "收盘远离整理区间");
        point(alternate, "当前", latestBar.getTradeDate(), 0, close(latestBar));
        point(alternate, "整理", null, 6, consolidation);
        point(alternate, "确认位", null, 13, confirmation);
        result.getScenarios().add(alternate);
        QuantPatternAnalysisVO.Scenario invalid = scenario("INVALID", "形态失效",
                bullish ? "BEARISH" : "BULLISH", "#ff4d4f", invalidWeight,
                (bullish ? "跌破" : "突破") + format(invalidation), "重新回到有效方向");
        point(invalid, "当前", latestBar.getTradeDate(), 0, close(latestBar));
        point(invalid, "失效位", null, 6, invalidation);
        result.getScenarios().add(invalid);
    }

    private void addNeutralBreakoutScenarios(QuantPatternAnalysisVO result, QuantDailyQuoteEntity latestBar,
            double support, double resistance, double height) {
        double current = close(latestBar);
        QuantPatternAnalysisVO.Scenario up = scenario("MAIN", "向上突破", "BULLISH", "#f4c20d", 38,
                "收盘站上" + format(resistance) + "并放量", "重新跌回压力位下方");
        point(up, "当前", latestBar.getTradeDate(), 0, current);
        point(up, "上轨", null, 5, resistance);
        point(up, "上方目标", null, 15, resistance + height * 0.62D);
        result.getScenarios().add(up);
        QuantPatternAnalysisVO.Scenario inside = scenario("ALTERNATE", "继续收敛", "NEUTRAL", "#29b6f6", 34,
                "价格继续位于上下轨之间", "收盘有效突破任一边界");
        point(inside, "当前", latestBar.getTradeDate(), 0, current);
        point(inside, "中轴", null, 7, (support + resistance) / 2D);
        point(inside, "收敛末端", null, 13, (support + resistance) / 2D);
        result.getScenarios().add(inside);
        QuantPatternAnalysisVO.Scenario down = scenario("INVALID", "向下突破", "BEARISH", "#ff4d4f", 28,
                "收盘跌破" + format(support), "重新站回支撑上方");
        point(down, "当前", latestBar.getTradeDate(), 0, current);
        point(down, "下轨", null, 5, support);
        point(down, "下方目标", null, 15, Math.max(0.01D, support - height * 0.62D));
        result.getScenarios().add(down);
    }

    private QuantPatternAnalysisVO base(String period, String type, String name, String direction,
            boolean confirmed, int confidence) {
        QuantPatternAnalysisVO result = new QuantPatternAnalysisVO();
        result.setPeriod(period);
        result.setStatus("DETECTED");
        result.setPatternType(type);
        result.setPatternName(name);
        result.setDirection(direction);
        result.setPhase(confirmed ? "CONFIRMED" : "FORMING");
        result.setConfidence(confidence);
        return result;
    }

    private void setLevels(QuantPatternAnalysisVO result, double confirmation, double invalidation,
            double target, double atr) {
        result.setConfirmationPrice(decimal(confirmation));
        result.setInvalidationPrice(decimal(Math.max(0.01D, invalidation)));
        result.setTargetPriceLow(decimal(Math.max(0.01D, target - atr * 0.75D)));
        result.setTargetPriceHigh(decimal(Math.max(0.01D, target + atr * 0.75D)));
    }

    private void anchor(QuantPatternAnalysisVO result, String key, String label, Pivot pivot, String role) {
        anchor(result, key, label, pivot.index, pivot.date, pivot.price, role);
    }

    private void anchor(QuantPatternAnalysisVO result, String key, String label, int index,
            LocalDate date, double price, String role) {
        QuantPatternAnalysisVO.Anchor anchor = new QuantPatternAnalysisVO.Anchor();
        anchor.setKey(key); anchor.setLabel(label); anchor.setBarIndex(index); anchor.setTradeDate(date);
        anchor.setPrice(decimal(price)); anchor.setRole(role); result.getAnchors().add(anchor);
    }

    private QuantPatternAnalysisVO.Scenario scenario(String code, String name, String direction, String color,
            int weight, String trigger, String invalid) {
        QuantPatternAnalysisVO.Scenario result = new QuantPatternAnalysisVO.Scenario();
        result.setCode(code); result.setName(name); result.setDirection(direction); result.setColor(color);
        result.setWeight(weight); result.setTrigger(trigger); result.setInvalidCondition(invalid);
        return result;
    }

    private void point(QuantPatternAnalysisVO.Scenario scenario, String label, LocalDate date,
            int futureBars, double price) {
        QuantPatternAnalysisVO.ScenarioPoint point = new QuantPatternAnalysisVO.ScenarioPoint();
        point.setLabel(label); point.setTradeDate(date); point.setFutureBars(futureBars); point.setPrice(decimal(price));
        scenario.getPoints().add(point);
    }

    private LineFit lineFit(List<Pivot> values) {
        double xMean = values.stream().mapToDouble(item -> item.index).average().orElse(0D);
        double yMean = values.stream().mapToDouble(item -> item.price).average().orElse(0D);
        double covariance = 0D, varianceX = 0D, varianceY = 0D;
        for (Pivot value : values) {
            double x = value.index - xMean;
            double y = value.price - yMean;
            covariance += x * y; varianceX += x * x; varianceY += y * y;
        }
        double slope = varianceX == 0D ? 0D : covariance / varianceX;
        double intercept = yMean - slope * xMean;
        double rSquared = varianceX == 0D || varianceY == 0D ? 0D : covariance * covariance / varianceX / varianceY;
        return new LineFit(slope, intercept, clamp(rSquared, 0D, 1D));
    }

    private SimpleRegression regression(List<QuantDailyQuoteEntity> bars) {
        double xMean = (bars.size() - 1D) / 2D;
        double yMean = bars.stream().mapToDouble(this::close).average().orElse(0D);
        double covariance = 0D, varianceX = 0D, varianceY = 0D;
        for (int index = 0; index < bars.size(); index++) {
            double x = index - xMean;
            double y = close(bars.get(index)) - yMean;
            covariance += x * y; varianceX += x * x; varianceY += y * y;
        }
        double slope = varianceX == 0D ? 0D : covariance / varianceX;
        double rSquared = varianceX == 0D || varianceY == 0D ? 0D : covariance * covariance / varianceX / varianceY;
        return new SimpleRegression(slope, clamp(rSquared, 0D, 1D));
    }

    private Range range(List<QuantDailyQuoteEntity> bars, int start, int end) {
        start = Math.max(0, start); end = Math.min(bars.size() - 1, end);
        double low = Double.MAX_VALUE, high = -Double.MAX_VALUE;
        int lowIndex = start, highIndex = start;
        for (int index = start; index <= end; index++) {
            if (low(bars.get(index)) < low) { low = low(bars.get(index)); lowIndex = index; }
            if (high(bars.get(index)) > high) { high = high(bars.get(index)); highIndex = index; }
        }
        return new Range(low, high, lowIndex, highIndex);
    }

    private IndexedValue maxClose(List<QuantDailyQuoteEntity> bars, int start, int end) {
        IndexedValue result = new IndexedValue(start, close(bars.get(start)));
        for (int index = start + 1; index <= end; index++) if (close(bars.get(index)) > result.value) result = new IndexedValue(index, close(bars.get(index)));
        return result;
    }

    private IndexedValue minClose(List<QuantDailyQuoteEntity> bars, int start, int end) {
        IndexedValue result = new IndexedValue(start, close(bars.get(start)));
        for (int index = start + 1; index <= end; index++) if (close(bars.get(index)) < result.value) result = new IndexedValue(index, close(bars.get(index)));
        return result;
    }

    private double averageClose(List<QuantDailyQuoteEntity> bars, int start, int end) {
        double sum = 0D;
        for (int index = start; index <= end; index++) sum += close(bars.get(index));
        return sum / Math.max(1, end - start + 1);
    }

    private double averageVolume(List<QuantDailyQuoteEntity> bars, int start, int end) {
        double sum = 0D; int count = 0;
        for (int index = Math.max(0, start); index <= Math.min(bars.size() - 1, end); index++) {
            if (volume(bars.get(index)) > 0L) { sum += volume(bars.get(index)); count++; }
        }
        return count == 0 ? 0D : sum / count;
    }

    private <T> List<T> tail(List<T> values, int count) {
        return new ArrayList<>(values.subList(Math.max(0, values.size() - count), values.size()));
    }

    private int recencyLimit(String period) { return "month".equals(period) ? 10 : "week".equals(period) ? 20 : 45; }
    private double maxRelativeDeviation(double average, double... values) {
        double result = 0D;
        for (double value : values) result = Math.max(result, Math.abs(value - average) / Math.max(0.01D, average));
        return result;
    }
    private double structureLegRatio(int... indexes) {
        int minimum = Integer.MAX_VALUE;
        int maximum = 0;
        for (int index = 1; index < indexes.length; index++) {
            int length = indexes[index] - indexes[index - 1];
            if (length <= 0) return Double.POSITIVE_INFINITY;
            minimum = Math.min(minimum, length);
            maximum = Math.max(maximum, length);
        }
        return minimum == Integer.MAX_VALUE ? Double.POSITIVE_INFINITY : maximum / (double) minimum;
    }
    private double relativeDifference(double first, double second) { return Math.abs(first - second) / Math.max(0.01D, (Math.abs(first) + Math.abs(second)) / 2D); }
    private double open(QuantDailyQuoteEntity bar) { return bar.getOpenPrice().doubleValue(); }
    private double high(QuantDailyQuoteEntity bar) { return bar.getHighPrice().doubleValue(); }
    private double low(QuantDailyQuoteEntity bar) { return bar.getLowPrice().doubleValue(); }
    private double close(QuantDailyQuoteEntity bar) { return bar.getClosePrice().doubleValue(); }
    private long volume(QuantDailyQuoteEntity bar) { return bar.getVolume() == null ? 0L : bar.getVolume(); }
    private BigDecimal decimal(double value) { return BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP); }
    private String format(double value) { return decimal(value).stripTrailingZeros().toPlainString(); }
    private String percent(double value) { return format(value) + "%"; }
    private int clamp(int value, int minimum, int maximum) { return Math.max(minimum, Math.min(maximum, value)); }
    private double clamp(double value, double minimum, double maximum) { return Math.max(minimum, Math.min(maximum, value)); }

    private static final class Pivot {
        private final String type; private final int index; private final LocalDate date; private final double price;
        private Pivot(String type, int index, LocalDate date, double price) { this.type = type; this.index = index; this.date = date; this.price = price; }
    }
    private static final class LineFit {
        private final double slope; private final double intercept; private final double rSquared;
        private LineFit(double slope, double intercept, double rSquared) { this.slope = slope; this.intercept = intercept; this.rSquared = rSquared; }
        private double at(int index) { return intercept + slope * index; }
    }
    private static final class SimpleRegression {
        private final double slope; private final double rSquared;
        private SimpleRegression(double slope, double rSquared) { this.slope = slope; this.rSquared = rSquared; }
    }
    private static final class Range {
        private final double low; private final double high; private final int lowIndex; private final int highIndex;
        private Range(double low, double high, int lowIndex, int highIndex) { this.low = low; this.high = high; this.lowIndex = lowIndex; this.highIndex = highIndex; }
    }
    private static final class IndexedValue {
        private final int index; private final double value;
        private IndexedValue(int index, double value) { this.index = index; this.value = value; }
    }
}
