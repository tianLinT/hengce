package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.config.QuantPatternStrategyConfig;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternAnalysisVO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 基于摆动高低点、ATR、成交量和趋势状态的K线形态研判引擎。
 *
 * <p>引擎只读取传入K线，不访问未来数据；输出为条件化情景而非确定价格预测。</p>
 */
public class QuantPatternAnalysisEngine {

    private static final int MIN_BARS = 60;

    private final QuantExtendedPatternDetector extendedPatternDetector = new QuantExtendedPatternDetector();
    private final QuantPatternSignalValidator signalValidator = new QuantPatternSignalValidator();
    private final QuantPatternCandidateResolver candidateResolver = new QuantPatternCandidateResolver();
    private final QuantPatternTargetAdjuster targetAdjuster = new QuantPatternTargetAdjuster();
    private final QuantPatternMarketRegimeEvaluator marketRegimeEvaluator = new QuantPatternMarketRegimeEvaluator();

    /** 使用默认参数对K线进行研判，主要供单元测试和非Spring调用。 */
    public QuantPatternAnalysisVO analyze(List<QuantDailyQuoteEntity> source, String period) {
        return analyze(source, period, new QuantPatternStrategyConfig());
    }

    /** 对已按分析周期聚合并按日期升序排列的K线进行研判。 */
    public QuantPatternAnalysisVO analyze(List<QuantDailyQuoteEntity> source, String period,
            QuantPatternStrategyConfig config) {
        List<QuantDailyQuoteEntity> bars = validBars(source);
        if (bars.size() < MIN_BARS) {
            QuantPatternAnalysisVO result = insufficient(period, bars);
            signalValidator.validate(result, bars, 0D, config);
            return result;
        }
        double atr = averageTrueRange(bars, 14);
        double latestPrice = close(bars.get(bars.size() - 1));
        double atrPercent = latestPrice > 0 ? atr / latestPrice * 100D : 0D;
        List<Swing> swings = findSwings(bars, period, atrPercent, config);
        List<QuantPatternAnalysisVO> candidates = new ArrayList<>();
        detectHeadShoulders(bars, swings, period, atr, atrPercent, candidates, config);
        detectDoublePatterns(bars, swings, period, atr, atrPercent, candidates, config);
        candidates.addAll(extendedPatternDetector.detect(bars, period, atr, atrPercent, config));
        for (QuantPatternAnalysisVO candidate : candidates) {
            targetAdjuster.adjust(candidate, bars, atr, config);
            marketRegimeEvaluator.evaluate(candidate, bars, atr, config);
            signalValidator.validate(candidate, bars, atr, config);
        }
        candidates = candidateResolver.resolve(candidates, config);

        QuantPatternAnalysisVO result;
        if (candidates.isEmpty()) {
            result = buildRegimeAnalysis(bars, period, atr, atrPercent);
        } else {
            result = candidates.get(0);
        }
        if (candidates.isEmpty()) {
            targetAdjuster.adjust(result, bars, atr, config);
            marketRegimeEvaluator.evaluate(result, bars, atr, config);
            signalValidator.validate(result, bars, atr, config);
        }
        result.setLatestTradeDate(bars.get(bars.size() - 1).getTradeDate());
        result.setLatestPrice(decimal(latestPrice));
        result.setAtrPercent(decimal(atrPercent));
        result.setSampleSize(bars.size());
        extendedPatternDetector.decorate(result, bars, atr, candidates, config);
        addCommonRiskNotes(result, bars, period);
        calculateRiskReward(result, latestPrice);
        return result;
    }

    private void detectHeadShoulders(List<QuantDailyQuoteEntity> bars, List<Swing> swings, String period,
            double atr, double atrPercent, List<QuantPatternAnalysisVO> candidates, QuantPatternStrategyConfig config) {
        int maxRecency = recencyLimit(period);
        for (int end = 4; end < swings.size(); end++) {
            Swing a = swings.get(end - 4);
            Swing b = swings.get(end - 3);
            Swing c = swings.get(end - 2);
            Swing d = swings.get(end - 1);
            Swing e = swings.get(end);
            if (bars.size() - 1 - e.index > maxRecency) continue;
            if (types(a, b, c, d, e, "HLHLH")) {
                QuantPatternAnalysisVO result = buildHeadShoulders(bars, period, atr, atrPercent, a, b, c, d, e, false, config);
                if (result != null) candidates.add(result);
            }
            if (types(a, b, c, d, e, "LHLHL")) {
                QuantPatternAnalysisVO result = buildHeadShoulders(bars, period, atr, atrPercent, a, b, c, d, e, true, config);
                if (result != null) candidates.add(result);
            }
        }
    }

    private QuantPatternAnalysisVO buildHeadShoulders(List<QuantDailyQuoteEntity> bars, String period,
            double atr, double atrPercent, Swing left, Swing neck1, Swing head, Swing neck2, Swing right,
            boolean inverse, QuantPatternStrategyConfig config) {
        double shoulders = (left.price + right.price) / 2D;
        double shoulderDifference = relativeDifference(left.price, right.price);
        double necklineDifference = relativeDifference(neck1.price, neck2.price);
        double prominence = inverse ? shoulders / head.price - 1D : head.price / shoulders - 1D;
        double minimumProminence = Math.max(0.035D, atrPercent / 100D * 1.15D);
        if (shoulderDifference > 0.16D || necklineDifference > 0.18D || prominence < minimumProminence) return null;

        double leftSpan = Math.max(1D, head.index - left.index);
        double rightSpan = Math.max(1D, right.index - head.index);
        double timeSymmetry = Math.min(leftSpan, rightSpan) / Math.max(leftSpan, rightSpan);
        double structureLegRatio = structureLegRatio(left.index, neck1.index, head.index, neck2.index, right.index);
        if (timeSymmetry < config.getMinStructureTimeSymmetry()
                || structureLegRatio > config.getMaxStructureLegRatio()) return null;

        int latestIndex = bars.size() - 1;
        double neckline = projectedLinePrice(neck1, neck2, latestIndex);
        double latest = close(bars.get(latestIndex));
        boolean confirmed = inverse ? latest > neckline * 1.005D : latest < neckline * 0.995D;
        double symmetryScore = clamp(1D - shoulderDifference / 0.16D, 0D, 1D);
        double necklineScore = clamp(1D - necklineDifference / 0.18D, 0D, 1D);
        double prominenceScore = clamp(prominence / 0.16D, 0D, 1D);
        double volumeScore = volumeContraction(bars, head.index, right.index) ? 1D : 0.45D;
        double recencyScore = clamp(1D - (latestIndex - right.index) / (double) recencyLimit(period), 0D, 1D);
        int confidence = (int) Math.round(35D + symmetryScore * 14D + necklineScore * 10D
                + prominenceScore * 13D + timeSymmetry * 8D + volumeScore * 7D + recencyScore * 6D
                + (confirmed ? 7D : 0D));
        confidence = clamp(confidence, 45, 94);

        QuantPatternAnalysisVO result = baseResult(period, "DETECTED",
                inverse ? "INVERSE_HEAD_SHOULDERS" : "HEAD_SHOULDERS_TOP",
                inverse ? "头肩底" : "头肩顶", inverse ? "BULLISH" : "BEARISH",
                confirmed ? "CONFIRMED" : "FORMING", confidence);
        double height = Math.abs(head.price - neckline);
        double target = inverse ? neckline + height : Math.max(0.01D, neckline - height);
        double invalidation = inverse ? Math.min(right.price - atr, head.price + atr) : Math.max(right.price + atr, head.price - atr);
        result.setConfirmationPrice(decimal(neckline));
        result.setInvalidationPrice(decimal(invalidation));
        result.setTargetPriceLow(decimal(Math.max(0.01D, target - atr * 0.75D)));
        result.setTargetPriceHigh(decimal(target + atr * 0.75D));
        result.setSummary((confirmed ? "形态已确认，" : "形态仍在形成，")
                + (inverse ? "需观察颈线突破后的回踩承接。" : "需观察颈线跌破后的反抽压力。"));

        addAnchor(result, "left-shoulder", "左肩", left, "SHOULDER");
        addAnchor(result, "neckline-1", "颈线点1", neck1, "NECKLINE");
        addAnchor(result, "head", "头部", head, "HEAD");
        addAnchor(result, "neckline-2", "颈线点2", neck2, "NECKLINE");
        addAnchor(result, "right-shoulder", "右肩", right, "SHOULDER");
        result.getEvidence().add("左右肩价差 " + percent(shoulderDifference * 100D) + "，时间对称度 " + percent(timeSymmetry * 100D) + "，腿段最大比 " + format(structureLegRatio));
        result.getEvidence().add("头部相对肩部突出 " + percent(prominence * 100D) + "，ATR波动率 " + percent(atrPercent));
        result.getEvidence().add(volumeContraction(bars, head.index, right.index) ? "右肩成交量低于头部，量价结构支持形态" : "右肩成交量未明显收缩，形态确认度受限");
        result.getEvidence().add(confirmed ? "最新收盘已经越过颈线确认缓冲" : "最新收盘尚未有效越过颈线，当前只能观察");
        addDirectionalScenarios(result, bars.get(latestIndex), neckline, shoulders, target, invalidation, inverse, confirmed);
        return result;
    }

    private void detectDoublePatterns(List<QuantDailyQuoteEntity> bars, List<Swing> swings, String period,
            double atr, double atrPercent, List<QuantPatternAnalysisVO> candidates, QuantPatternStrategyConfig config) {
        int maxRecency = recencyLimit(period);
        for (int end = 2; end < swings.size(); end++) {
            Swing first = swings.get(end - 2);
            Swing middle = swings.get(end - 1);
            Swing second = swings.get(end);
            if (bars.size() - 1 - second.index > maxRecency) continue;
            if (types(first, middle, second, "HLH")) {
                QuantPatternAnalysisVO result = buildDoublePattern(bars, period, atr, atrPercent, first, middle, second, false, config);
                if (result != null) candidates.add(result);
            }
            if (types(first, middle, second, "LHL")) {
                QuantPatternAnalysisVO result = buildDoublePattern(bars, period, atr, atrPercent, first, middle, second, true, config);
                if (result != null) candidates.add(result);
            }
        }
    }

    private QuantPatternAnalysisVO buildDoublePattern(List<QuantDailyQuoteEntity> bars, String period,
            double atr, double atrPercent, Swing first, Swing middle, Swing second, boolean bottom,
            QuantPatternStrategyConfig config) {
        double similarity = relativeDifference(first.price, second.price);
        double leftSpan = Math.max(1D, middle.index - first.index);
        double rightSpan = Math.max(1D, second.index - middle.index);
        double timeSymmetry = Math.min(leftSpan, rightSpan) / Math.max(leftSpan, rightSpan);
        if (timeSymmetry < config.getMinStructureTimeSymmetry()) return null;
        double peaks = (first.price + second.price) / 2D;
        double depth = bottom ? middle.price / peaks - 1D : peaks / middle.price - 1D;
        double minimumDepth = Math.max(0.035D, atrPercent / 100D * 1.35D);
        if (similarity > 0.10D || depth < minimumDepth) return null;
        int latestIndex = bars.size() - 1;
        double latest = close(bars.get(latestIndex));
        double neckline = middle.price;
        boolean confirmed = bottom ? latest > neckline * 1.005D : latest < neckline * 0.995D;
        double recencyScore = clamp(1D - (latestIndex - second.index) / (double) recencyLimit(period), 0D, 1D);
        int confidence = (int) Math.round(42D + clamp(1D - similarity / 0.10D, 0D, 1D) * 18D
                + clamp(depth / 0.18D, 0D, 1D) * 16D + recencyScore * 10D + (confirmed ? 9D : 0D));
        confidence = clamp(confidence, 45, 91);
        String name = bottom ? "双底" : "双顶";
        QuantPatternAnalysisVO result = baseResult(period, "DETECTED", bottom ? "DOUBLE_BOTTOM" : "DOUBLE_TOP",
                name, bottom ? "BULLISH" : "BEARISH", confirmed ? "CONFIRMED" : "FORMING", confidence);
        double height = Math.abs(peaks - neckline);
        double target = bottom ? neckline + height : Math.max(0.01D, neckline - height);
        double invalidation = bottom ? Math.min(first.price, second.price) - atr : Math.max(first.price, second.price) + atr;
        result.setConfirmationPrice(decimal(neckline));
        result.setInvalidationPrice(decimal(invalidation));
        result.setTargetPriceLow(decimal(Math.max(0.01D, target - atr * 0.75D)));
        result.setTargetPriceHigh(decimal(target + atr * 0.75D));
        result.setSummary(name + (confirmed ? "已经越过颈线，进入确认后的目标观察阶段。" : "尚未越过颈线，需等待收盘确认。"));
        addAnchor(result, "first", bottom ? "左底" : "左顶", first, "EXTREME");
        addAnchor(result, "neckline", "颈线", middle, "NECKLINE");
        addAnchor(result, "second", bottom ? "右底" : "右顶", second, "EXTREME");
        result.getEvidence().add("两次极值价差 " + percent(similarity * 100D) + "，形态高度 " + percent(depth * 100D)
                + "，时间对称度 " + percent(timeSymmetry * 100D));
        result.getEvidence().add(confirmed ? "最新收盘已越过颈线确认缓冲" : "颈线尚未确认，提前交易容易遭遇假突破");
        addDirectionalScenarios(result, bars.get(latestIndex), neckline, peaks, target, invalidation, bottom, confirmed);
        return result;
    }

    private QuantPatternAnalysisVO buildRegimeAnalysis(List<QuantDailyQuoteEntity> bars, String period,
            double atr, double atrPercent) {
        int end = bars.size();
        int start = Math.max(0, end - 80);
        List<QuantDailyQuoteEntity> sample = bars.subList(start, end);
        Regression regression = regression(sample);
        double latest = close(sample.get(sample.size() - 1));
        double ma20 = averageClose(sample, 20);
        double ma60 = averageClose(sample, Math.min(60, sample.size()));
        Range range = recentRange(sample, Math.min(45, sample.size()));
        double normalizedMove = regression.mean == 0D ? 0D : regression.slope * 60D / regression.mean;
        boolean bullish = normalizedMove > 0.06D && ma20 > ma60;
        boolean bearish = normalizedMove < -0.06D && ma20 < ma60;
        String type = bullish ? "UPTREND" : bearish ? "DOWNTREND" : "RANGE";
        String name = bullish ? "上升趋势" : bearish ? "下降趋势" : "震荡区间";
        String direction = bullish ? "BULLISH" : bearish ? "BEARISH" : "NEUTRAL";
        int confidence = clamp((int) Math.round(48D + regression.rSquared * 24D + Math.min(10D, Math.abs(normalizedMove) * 50D)), 45, 82);
        QuantPatternAnalysisVO result = baseResult(period, "REGIME_ONLY", type, name, direction, "WATCH", confidence);
        result.setSummary("未识别到满足对称度和确认条件的经典形态，当前按" + name + "提供条件化情景。" );
        result.getEvidence().add("近60周期归一化趋势 " + percent(normalizedMove * 100D) + "，拟合强度 R²=" + decimal(regression.rSquared));
        result.getEvidence().add("MA20=" + format(ma20) + "，MA60=" + format(ma60));
        result.getEvidence().add("区间支撑约 " + format(range.low) + "，压力约 " + format(range.high));

        if (bullish) {
            double target = range.high + (range.high - range.low) * 0.382D;
            result.setConfirmationPrice(decimal(range.high));
            result.setInvalidationPrice(decimal(Math.min(ma60, range.low + atr)));
            result.setTargetPriceLow(decimal(target - atr));
            result.setTargetPriceHigh(decimal(target + atr));
            addRegimeScenarios(result, bars.get(end - 1), range, target, true);
        } else if (bearish) {
            double target = Math.max(0.01D, range.low - (range.high - range.low) * 0.382D);
            result.setConfirmationPrice(decimal(range.low));
            result.setInvalidationPrice(decimal(Math.max(ma60, range.high - atr)));
            result.setTargetPriceLow(decimal(Math.max(0.01D, target - atr)));
            result.setTargetPriceHigh(decimal(target + atr));
            addRegimeScenarios(result, bars.get(end - 1), range, target, false);
        } else {
            result.setConfirmationPrice(decimal(latest >= (range.high + range.low) / 2D ? range.high : range.low));
            result.setInvalidationPrice(decimal(latest >= (range.high + range.low) / 2D ? range.low : range.high));
            result.setTargetPriceLow(decimal(range.low));
            result.setTargetPriceHigh(decimal(range.high));
            addRangeScenarios(result, bars.get(end - 1), range);
        }
        addAnchor(result, "support", "支撑", range.lowIndex + start, bars.get(range.lowIndex + start).getTradeDate(), range.low, "SUPPORT");
        addAnchor(result, "resistance", "压力", range.highIndex + start, bars.get(range.highIndex + start).getTradeDate(), range.high, "RESISTANCE");
        return result;
    }

    private void addDirectionalScenarios(QuantPatternAnalysisVO result, QuantDailyQuoteEntity latestBar,
            double neckline, double shoulder, double target, double invalidation, boolean bullish, boolean confirmed) {
        int mainWeight = clamp(result.getConfidence() - (confirmed ? 14 : 22), 35, 70);
        int invalidWeight = confirmed ? 12 : 18;
        int alternateWeight = 100 - mainWeight - invalidWeight;
        String action = bullish ? "收盘有效站上" : "收盘有效跌破";
        String reverseAction = bullish ? "重新跌回" : "重新站回";
        QuantPatternAnalysisVO.Scenario main = scenario("MAIN", "主情景", bullish ? "BULLISH" : "BEARISH", "#f4c20d", mainWeight,
                action + format(neckline), reverseAction + format(neckline));
        addPoint(main, "当前", latestBar.getTradeDate(), null, 0, close(latestBar));
        addPoint(main, "确认", null, null, 3, neckline);
        addPoint(main, "回踩/反抽", null, null, 7, neckline + (bullish ? 1 : -1) * Math.abs(shoulder - neckline) * 0.18D);
        addPoint(main, "T+5观察", null, null, 5, interpolate(neckline, target, 0.25D));
        addPoint(main, "T+10观察", null, null, 10, interpolate(neckline, target, 0.65D));
        addPoint(main, "目标区", null, null, 15, target);
        addPoint(main, "T+20观察", null, null, 20, target);
        result.getScenarios().add(main);

        QuantPatternAnalysisVO.Scenario alternate = scenario("ALTERNATE", "备选震荡", "NEUTRAL", "#29b6f6", alternateWeight,
                "颈线附近未形成有效突破", "收盘远离整理区间");
        addPoint(alternate, "当前", latestBar.getTradeDate(), null, 0, close(latestBar));
        addPoint(alternate, "肩部", null, null, 5, shoulder);
        addPoint(alternate, "颈线", null, null, 11, neckline);
        addPoint(alternate, "T+20观察", null, null, 20, neckline);
        result.getScenarios().add(alternate);

        QuantPatternAnalysisVO.Scenario invalid = scenario("INVALID", "形态失效", bullish ? "BEARISH" : "BULLISH", "#ff4d4f", invalidWeight,
                (bullish ? "跌破" : "突破") + format(invalidation), "重新回到颈线有效方向");
        addPoint(invalid, "当前", latestBar.getTradeDate(), null, 0, close(latestBar));
        addPoint(invalid, "失效位", null, null, 5, invalidation);
        addPoint(invalid, "T+10风险", null, null, 10, invalidation);
        addPoint(invalid, "T+20风险", null, null, 20, invalidation);
        result.getScenarios().add(invalid);
    }

    private void addRegimeScenarios(QuantPatternAnalysisVO result, QuantDailyQuoteEntity latestBar, Range range,
            double target, boolean bullish) {
        double current = close(latestBar);
        QuantPatternAnalysisVO.Scenario main = scenario("MAIN", "趋势延续", bullish ? "BULLISH" : "BEARISH", "#f4c20d", 55,
                bullish ? "放量突破压力" : "放量跌破支撑", bullish ? "跌破MA60或支撑" : "站回MA60或压力");
        addPoint(main, "当前", latestBar.getTradeDate(), null, 0, current);
        addPoint(main, "突破确认", null, null, 4, bullish ? range.high : range.low);
        addPoint(main, "T+5观察", null, null, 5, interpolate(current, target, 0.25D));
        addPoint(main, "T+10观察", null, null, 10, interpolate(current, target, 0.65D));
        addPoint(main, "目标区", null, null, 14, target);
        addPoint(main, "T+20观察", null, null, 20, target);
        result.getScenarios().add(main);
        QuantPatternAnalysisVO.Scenario pullback = scenario("ALTERNATE", bullish ? "回踩整理" : "反抽整理", "NEUTRAL", "#29b6f6", 30,
                "突破前先回测趋势支撑", "区间反向破坏");
        addPoint(pullback, "当前", latestBar.getTradeDate(), null, 0, current);
        addPoint(pullback, bullish ? "回踩" : "反抽", null, null, 5, bullish ? range.low + (range.high - range.low) * 0.38D : range.high - (range.high - range.low) * 0.38D);
        addPoint(pullback, "再测试", null, null, 11, bullish ? range.high : range.low);
        addPoint(pullback, "T+20观察", null, null, 20, bullish ? range.high : range.low);
        result.getScenarios().add(pullback);
        QuantPatternAnalysisVO.Scenario invalid = scenario("INVALID", "趋势失效", bullish ? "BEARISH" : "BULLISH", "#ff4d4f", 15,
                bullish ? "有效跌破支撑" : "有效突破压力", "重新回到原趋势");
        addPoint(invalid, "当前", latestBar.getTradeDate(), null, 0, current);
        addPoint(invalid, "失效", null, null, 6, bullish ? range.low : range.high);
        addPoint(invalid, "T+10风险", null, null, 10, bullish ? range.low : range.high);
        addPoint(invalid, "T+20风险", null, null, 20, bullish ? range.low : range.high);
        result.getScenarios().add(invalid);
    }

    private void addRangeScenarios(QuantPatternAnalysisVO result, QuantDailyQuoteEntity latestBar, Range range) {
        double current = close(latestBar);
        QuantPatternAnalysisVO.Scenario up = scenario("MAIN", "向上突破", "BULLISH", "#f4c20d", 40,
                "收盘突破压力并放量", "重新跌回压力位下方");
        addPoint(up, "当前", latestBar.getTradeDate(), null, 0, current);
        addPoint(up, "压力", null, null, 5, range.high);
        addPoint(up, "T+10观察", null, null, 10, interpolate(range.high, range.high + (range.high - range.low) * 0.5D, 0.55D));
        addPoint(up, "上方目标", null, null, 14, range.high + (range.high - range.low) * 0.5D);
        addPoint(up, "T+20观察", null, null, 20, range.high + (range.high - range.low) * 0.5D);
        result.getScenarios().add(up);
        QuantPatternAnalysisVO.Scenario oscillation = scenario("ALTERNATE", "区间延续", "NEUTRAL", "#29b6f6", 40,
                "量能没有突破性变化", "收盘脱离区间");
        addPoint(oscillation, "当前", latestBar.getTradeDate(), null, 0, current);
        addPoint(oscillation, "支撑", null, null, 5, range.low);
        addPoint(oscillation, "压力", null, null, 11, range.high);
        addPoint(oscillation, "T+20观察", null, null, 20, range.high);
        result.getScenarios().add(oscillation);
        QuantPatternAnalysisVO.Scenario down = scenario("INVALID", "向下破位", "BEARISH", "#ff4d4f", 20,
                "收盘跌破支撑并放量", "重新站回支撑位");
        addPoint(down, "当前", latestBar.getTradeDate(), null, 0, current);
        addPoint(down, "支撑", null, null, 5, range.low);
        addPoint(down, "下方目标", null, null, 14, Math.max(0.01D, range.low - (range.high - range.low) * 0.5D));
        addPoint(down, "T+20风险", null, null, 20, Math.max(0.01D, range.low - (range.high - range.low) * 0.5D));
        result.getScenarios().add(down);
    }

    private double interpolate(double start, double end, double ratio) {
        return start + (end - start) * Math.max(0D, Math.min(1D, ratio));
    }

    private List<Swing> findSwings(List<QuantDailyQuoteEntity> bars, String period, double atrPercent,
            QuantPatternStrategyConfig config) {
        int window = Math.max(1, config.swingWindow(period));
        List<Swing> candidates = new ArrayList<>();
        for (int index = window; index < bars.size() - window; index++) {
            double high = high(bars.get(index));
            double low = low(bars.get(index));
            boolean localHigh = true;
            boolean localLow = true;
            for (int offset = -window; offset <= window; offset++) {
                if (offset == 0) continue;
                localHigh &= high >= high(bars.get(index + offset));
                localLow &= low <= low(bars.get(index + offset));
            }
            if (localHigh && !localLow) candidates.add(new Swing("H", index, bars.get(index).getTradeDate(), high));
            if (localLow && !localHigh) candidates.add(new Swing("L", index, bars.get(index).getTradeDate(), low));
        }
        double minimumMove = Math.max(config.minSwingPct(period),
                atrPercent / 100D * config.getMinSwingAtrMultiplier());
        List<Swing> filtered = new ArrayList<>();
        for (Swing candidate : candidates) {
            if (filtered.isEmpty()) {
                filtered.add(candidate);
                continue;
            }
            Swing previous = filtered.get(filtered.size() - 1);
            if (previous.type.equals(candidate.type)) {
                boolean moreExtreme = "H".equals(candidate.type) ? candidate.price > previous.price : candidate.price < previous.price;
                if (moreExtreme) filtered.set(filtered.size() - 1, candidate);
                continue;
            }
            if (relativeDifference(previous.price, candidate.price) >= minimumMove) filtered.add(candidate);
        }
        int from = Math.max(0, filtered.size() - 18);
        return new ArrayList<>(filtered.subList(from, filtered.size()));
    }

    private List<QuantDailyQuoteEntity> validBars(List<QuantDailyQuoteEntity> source) {
        List<QuantDailyQuoteEntity> result = new ArrayList<>();
        if (source == null) return result;
        for (QuantDailyQuoteEntity bar : source) {
            if (bar != null && bar.getTradeDate() != null && positive(bar.getOpenPrice()) && positive(bar.getHighPrice())
                    && positive(bar.getLowPrice()) && positive(bar.getClosePrice())) result.add(bar);
        }
        result.sort(Comparator.comparing(QuantDailyQuoteEntity::getTradeDate));
        return result;
    }

    private double averageTrueRange(List<QuantDailyQuoteEntity> bars, int period) {
        int start = Math.max(1, bars.size() - period);
        double sum = 0D;
        int count = 0;
        for (int index = start; index < bars.size(); index++) {
            double previousClose = close(bars.get(index - 1));
            double trueRange = Math.max(high(bars.get(index)) - low(bars.get(index)),
                    Math.max(Math.abs(high(bars.get(index)) - previousClose), Math.abs(low(bars.get(index)) - previousClose)));
            sum += trueRange;
            count++;
        }
        return count == 0 ? 0D : sum / count;
    }

    private Regression regression(List<QuantDailyQuoteEntity> bars) {
        int size = bars.size();
        double xMean = (size - 1D) / 2D;
        double yMean = bars.stream().mapToDouble(this::close).average().orElse(0D);
        double covariance = 0D;
        double varianceX = 0D;
        double varianceY = 0D;
        for (int index = 0; index < size; index++) {
            double x = index - xMean;
            double y = close(bars.get(index)) - yMean;
            covariance += x * y;
            varianceX += x * x;
            varianceY += y * y;
        }
        double slope = varianceX == 0D ? 0D : covariance / varianceX;
        double rSquared = varianceX == 0D || varianceY == 0D ? 0D : covariance * covariance / varianceX / varianceY;
        return new Regression(slope, clamp(rSquared, 0D, 1D), yMean);
    }

    private Range recentRange(List<QuantDailyQuoteEntity> bars, int period) {
        int start = Math.max(0, bars.size() - period);
        double low = Double.MAX_VALUE;
        double high = -Double.MAX_VALUE;
        int lowIndex = start;
        int highIndex = start;
        for (int index = start; index < bars.size(); index++) {
            if (low(bars.get(index)) < low) { low = low(bars.get(index)); lowIndex = index; }
            if (high(bars.get(index)) > high) { high = high(bars.get(index)); highIndex = index; }
        }
        return new Range(low, high, lowIndex, highIndex);
    }

    private double averageClose(List<QuantDailyQuoteEntity> bars, int period) {
        int start = Math.max(0, bars.size() - period);
        return bars.subList(start, bars.size()).stream().mapToDouble(this::close).average().orElse(0D);
    }

    private boolean volumeContraction(List<QuantDailyQuoteEntity> bars, int headIndex, int rightIndex) {
        long headVolume = volume(bars.get(headIndex));
        long rightVolume = volume(bars.get(rightIndex));
        return headVolume > 0L && rightVolume > 0L && rightVolume < headVolume * 0.9D;
    }

    private double projectedLinePrice(Swing first, Swing second, int targetIndex) {
        if (second.index == first.index) return (first.price + second.price) / 2D;
        return first.price + (second.price - first.price) * (targetIndex - first.index) / (double) (second.index - first.index);
    }

    private QuantPatternAnalysisVO insufficient(String period, List<QuantDailyQuoteEntity> bars) {
        QuantPatternAnalysisVO result = baseResult(period, "INSUFFICIENT_DATA", "NONE", "数据不足", "NEUTRAL", "WATCH", 0);
        result.setSampleSize(bars.size());
        result.setSummary("有效K线不足" + MIN_BARS + "根，无法形成可靠的摆动高低点和形态判断。");
        result.getRisks().add("请先同步更完整的历史日K数据");
        if (!bars.isEmpty()) {
            QuantDailyQuoteEntity latest = bars.get(bars.size() - 1);
            result.setLatestTradeDate(latest.getTradeDate());
            result.setLatestPrice(latest.getClosePrice());
        }
        return result;
    }

    private QuantPatternAnalysisVO baseResult(String period, String status, String type, String name,
            String direction, String phase, int confidence) {
        QuantPatternAnalysisVO result = new QuantPatternAnalysisVO();
        result.setPeriod(period);
        result.setStatus(status);
        result.setPatternType(type);
        result.setPatternName(name);
        result.setDirection(direction);
        result.setPhase(phase);
        result.setConfidence(confidence);
        return result;
    }

    private void addCommonRiskNotes(QuantPatternAnalysisVO result, List<QuantDailyQuoteEntity> bars, String period) {
        result.getRisks().add("目标区间按ATR给出，不代表价格一定到达");
        result.getRisks().add("公告、停复牌、除权和极端行情可能使形态立即失效");
        if (!"day".equals(period)) result.getRisks().add("周线/月线由日K聚合，当前周期尚未结束时形态可能继续变化");
        long latestVolume = volume(bars.get(bars.size() - 1));
        if (latestVolume <= 0L) result.getRisks().add("最新K线缺少成交量，量价确认项未生效");
    }

    private void calculateRiskReward(QuantPatternAnalysisVO result, double latestPrice) {
        if (result.getInvalidationPrice() == null || result.getTargetPriceLow() == null || result.getTargetPriceHigh() == null) return;
        double invalidation = result.getInvalidationPrice().doubleValue();
        double target = result.getFirstTargetPrice() == null
                ? (result.getTargetPriceLow().doubleValue() + result.getTargetPriceHigh().doubleValue()) / 2D
                : result.getFirstTargetPrice().doubleValue();
        double risk = Math.abs(latestPrice - invalidation);
        double reward = Math.abs(target - latestPrice);
        if (risk > 0D) result.setRiskRewardRatio(decimal(reward / risk));
    }

    private void addAnchor(QuantPatternAnalysisVO result, String key, String label, Swing swing, String role) {
        addAnchor(result, key, label, swing.index, swing.date, swing.price, role);
    }

    private void addAnchor(QuantPatternAnalysisVO result, String key, String label, int index,
            LocalDate date, double price, String role) {
        QuantPatternAnalysisVO.Anchor anchor = new QuantPatternAnalysisVO.Anchor();
        anchor.setKey(key);
        anchor.setLabel(label);
        anchor.setBarIndex(index);
        anchor.setTradeDate(date);
        anchor.setPrice(decimal(price));
        anchor.setRole(role);
        result.getAnchors().add(anchor);
    }

    private QuantPatternAnalysisVO.Scenario scenario(String code, String name, String direction, String color,
            int weight, String trigger, String invalidCondition) {
        QuantPatternAnalysisVO.Scenario scenario = new QuantPatternAnalysisVO.Scenario();
        scenario.setCode(code);
        scenario.setName(name);
        scenario.setDirection(direction);
        scenario.setColor(color);
        scenario.setWeight(weight);
        scenario.setTrigger(trigger);
        scenario.setInvalidCondition(invalidCondition);
        return scenario;
    }

    private void addPoint(QuantPatternAnalysisVO.Scenario scenario, String label, LocalDate date,
            Integer index, Integer futureBars, double price) {
        QuantPatternAnalysisVO.ScenarioPoint point = new QuantPatternAnalysisVO.ScenarioPoint();
        point.setLabel(label);
        point.setTradeDate(date);
        point.setBarIndex(index);
        point.setFutureBars(futureBars);
        point.setPrice(decimal(price));
        scenario.getPoints().add(point);
    }

    private boolean types(Swing a, Swing b, Swing c, String expected) {
        return (a.type + b.type + c.type).equals(expected);
    }

    private boolean types(Swing a, Swing b, Swing c, Swing d, Swing e, String expected) {
        return (a.type + b.type + c.type + d.type + e.type).equals(expected);
    }

    private int recencyLimit(String period) {
        return "month".equals(period) ? 10 : "week".equals(period) ? 20 : 45;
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
    private double relativeDifference(double first, double second) {
        double average = (Math.abs(first) + Math.abs(second)) / 2D;
        return average == 0D ? 0D : Math.abs(first - second) / average;
    }

    private boolean positive(BigDecimal value) {
        return value != null && value.compareTo(BigDecimal.ZERO) > 0;
    }

    private double open(QuantDailyQuoteEntity bar) { return bar.getOpenPrice().doubleValue(); }
    private double high(QuantDailyQuoteEntity bar) { return bar.getHighPrice().doubleValue(); }
    private double low(QuantDailyQuoteEntity bar) { return bar.getLowPrice().doubleValue(); }
    private double close(QuantDailyQuoteEntity bar) { return bar.getClosePrice().doubleValue(); }
    private long volume(QuantDailyQuoteEntity bar) { return bar.getVolume() == null ? 0L : bar.getVolume(); }
    private String format(double value) { return decimal(value).stripTrailingZeros().toPlainString(); }
    private String percent(double value) { return decimal(value).stripTrailingZeros().toPlainString() + "%"; }
    private BigDecimal decimal(double value) { return BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP); }
    private int clamp(int value, int minimum, int maximum) { return Math.max(minimum, Math.min(maximum, value)); }
    private double clamp(double value, double minimum, double maximum) { return Math.max(minimum, Math.min(maximum, value)); }

    private static class Swing {
        private final String type;
        private final int index;
        private final LocalDate date;
        private final double price;
        private Swing(String type, int index, LocalDate date, double price) {
            this.type = type;
            this.index = index;
            this.date = date;
            this.price = price;
        }
    }

    private static class Regression {
        private final double slope;
        private final double rSquared;
        private final double mean;
        private Regression(double slope, double rSquared, double mean) {
            this.slope = slope;
            this.rSquared = rSquared;
            this.mean = mean;
        }
    }

    private static class Range {
        private final double low;
        private final double high;
        private final int lowIndex;
        private final int highIndex;
        private Range(double low, double high, int lowIndex, int highIndex) {
            this.low = low;
            this.high = high;
            this.lowIndex = lowIndex;
            this.highIndex = highIndex;
        }
    }
}
