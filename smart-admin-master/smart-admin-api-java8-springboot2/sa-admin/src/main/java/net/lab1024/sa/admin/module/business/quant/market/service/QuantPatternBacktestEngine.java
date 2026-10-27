package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.config.QuantPatternStrategyConfig;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.QuantPatternBacktestForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternAnalysisVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternBacktestEventVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternBacktestWindowVO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 逐历史观察日使用K线前缀重新运行形态引擎，确认信号最早从下一根K线开始评价。
 */
class QuantPatternBacktestEngine {

    interface PatternAnalyzer {
        QuantPatternAnalysisVO analyze(List<QuantDailyQuoteEntity> visibleBars, String period,
                QuantPatternStrategyConfig config);
    }

    private final PatternAnalyzer analyzer;
    private final QuantPatternHigherPeriodEvaluator higherPeriodEvaluator =
            new QuantPatternHigherPeriodEvaluator();

    QuantPatternBacktestEngine() {
        QuantPatternAnalysisEngine engine = new QuantPatternAnalysisEngine();
        this.analyzer = engine::analyze;
    }

    QuantPatternBacktestEngine(PatternAnalyzer analyzer) {
        this.analyzer = analyzer;
    }

    QuantPatternBacktestResultVO run(List<QuantDailyQuoteEntity> periodBars,
            List<QuantDailyQuoteEntity> dailyBars, QuantPatternBacktestForm form,
            QuantPatternStrategyConfig config) {
        QuantPatternBacktestResultVO result = baseResult(periodBars, form, config);
        if (periodBars == null || periodBars.size() < 60) {
            result.setConclusion("NEED_MORE_DATA");
            result.setConclusionLabel("历史数据不足");
            result.setDescription("形态回测至少需要60根当前周期K线");
            return result;
        }

        int startIndex = Math.max(59, firstIndexOnOrAfter(periodBars, form.getStartDate()));
        int endIndex = lastIndexOnOrBefore(periodBars, form.getEndDate());
        if (startIndex > endIndex) {
            result.setConclusion("NEED_MORE_DATA");
            result.setConclusionLabel("区间不可用");
            result.setDescription("所选日期范围内没有满足历史预热要求的K线");
            return result;
        }

        Map<String, LocalDate> firstSeen = new HashMap<>();
        Set<String> emitted = new HashSet<>();
        int sequence = 1;
        for (int index = startIndex; index <= endIndex; index++) {
            List<QuantDailyQuoteEntity> visible = new ArrayList<>(periodBars.subList(0, index + 1));
            QuantPatternAnalysisVO analysis = analyzer.analyze(visible, form.getPeriod(), config);
            applyHigherPeriod(analysis, dailyBars, periodBars.get(index).getTradeDate(),
                    form.getPeriod(), config);
            if (!"DETECTED".equals(analysis.getStatus())) continue;
            if (!"BULLISH".equals(analysis.getDirection())
                    && !"BEARISH".equals(analysis.getDirection())) continue;
            String patternKey = patternKey(analysis);
            LocalDate observationDate = periodBars.get(index).getTradeDate();
            firstSeen.putIfAbsent(patternKey, observationDate);
            if (!"CONFIRMED".equals(analysis.getSignalState())) continue;
            if (analysis.getConfidence() == null
                    || analysis.getConfidence() < value(form.getMinConfidence(), 55)) continue;
            if (!emitted.add(patternKey)) continue;

            QuantPatternBacktestEventVO event = evaluateEvent(analysis, periodBars, index,
                    endIndex, value(form.getForwardBars(), 20));
            event.setSequenceNo(sequence++);
            event.setPatternKey(patternKey);
            event.setFirstSignalDate(firstSeen.get(patternKey));
            result.getEvents().add(event);
        }

        summarize(result);
        buildWindows(result, periodBars, startIndex, endIndex, form, config);
        conclude(result);
        return result;
    }

    private QuantPatternBacktestResultVO baseResult(List<QuantDailyQuoteEntity> bars,
            QuantPatternBacktestForm form, QuantPatternStrategyConfig config) {
        QuantPatternBacktestResultVO result = new QuantPatternBacktestResultVO();
        result.setSecurityId(form.getSecurityId());
        result.setPeriod(form.getPeriod());
        result.setAdjustType(form.getAdjustType());
        result.setConfigVersion(config.getVersion());
        result.setStartDate(form.getStartDate());
        result.setEndDate(form.getEndDate());
        result.setForwardBars(value(form.getForwardBars(), 20));
        result.setMinConfidence(value(form.getMinConfidence(), 55));
        if (bars != null && !bars.isEmpty()) {
            result.setDataCutoffDate(bars.get(bars.size() - 1).getTradeDate());
        }
        result.setPointInTimeNote("每个观察日只向形态引擎传入当日及以前K线；确认后最早使用下一根K线开盘价评价；方向收益仅用于形态验证，不代表A股可直接做空");
        return result;
    }

    private void applyHigherPeriod(QuantPatternAnalysisVO analysis,
            List<QuantDailyQuoteEntity> dailyBars, LocalDate observationDate,
            String period, QuantPatternStrategyConfig config) {
        String higherPeriod = QuantPatternAnalysisService.higherPeriod(period);
        if (higherPeriod == null) {
            higherPeriodEvaluator.evaluate(analysis, new ArrayList<>(), null, config);
            return;
        }
        List<QuantDailyQuoteEntity> visibleDaily = new ArrayList<>();
        if (dailyBars != null) {
            for (QuantDailyQuoteEntity bar : dailyBars) {
                if (bar.getTradeDate() != null && !bar.getTradeDate().isAfter(observationDate)) {
                    visibleDaily.add(bar);
                }
            }
        }
        higherPeriodEvaluator.evaluate(analysis,
                QuantPatternAnalysisService.completedHigherPeriodBars(visibleDaily, higherPeriod),
                higherPeriod, config);
    }

    private QuantPatternBacktestEventVO evaluateEvent(QuantPatternAnalysisVO analysis,
            List<QuantDailyQuoteEntity> bars, int confirmationIndex, int endIndex, int forwardBars) {
        QuantPatternBacktestEventVO event = new QuantPatternBacktestEventVO();
        event.setPatternType(analysis.getPatternType());
        event.setPatternName(analysis.getPatternName());
        event.setDirection(analysis.getDirection());
        event.setConfigVersion(analysis.getConfigVersion());
        event.setConfirmationDate(bars.get(confirmationIndex).getTradeDate());
        event.setConfidence(analysis.getConfidence());
        event.setConfirmationPrice(analysis.getConfirmationPrice());
        event.setFirstTargetPrice(analysis.getFirstTargetPrice());
        event.setHardInvalidationPrice(analysis.getHardInvalidationPrice() == null
                ? analysis.getInvalidationPrice() : analysis.getHardInvalidationPrice());
        event.setMarketRegime(analysis.getMarketRegime());
        event.setHigherPeriodStatus(analysis.getHigherPeriodStatus());

        int entryIndex = confirmationIndex + 1;
        if (entryIndex > endIndex || entryIndex >= bars.size()) {
            event.setOutcome("NO_NEXT_BAR");
            event.setHoldingBars(0);
            return event;
        }
        QuantDailyQuoteEntity entryBar = bars.get(entryIndex);
        double entry = price(entryBar.getOpenPrice(), entryBar.getClosePrice());
        event.setEntryDate(entryBar.getTradeDate());
        event.setEntryPrice(decimal(entry));

        boolean bullish = "BULLISH".equals(analysis.getDirection());
        Double target = target(analysis, bullish);
        Double invalidation = event.getHardInvalidationPrice() == null
                ? null : event.getHardInvalidationPrice().doubleValue();
        int lastIndex = Math.min(endIndex, entryIndex + Math.max(1, forwardBars) - 1);
        int exitIndex = lastIndex;
        double exitPrice = bars.get(lastIndex).getClosePrice().doubleValue();
        String outcome = "HORIZON";
        boolean sameBarConflict = false;
        boolean targetAlreadyReached = target != null && (bullish ? entry >= target : entry <= target);
        if (targetAlreadyReached) {
            // A gap can cross the target before the first executable bar price.
            // Count the signal as completed without inventing a negative return.
            exitIndex = entryIndex;
            exitPrice = entry;
            outcome = "TARGET_HIT";
        } else {
            for (int index = entryIndex; index <= lastIndex; index++) {
                QuantDailyQuoteEntity bar = bars.get(index);
                double high = price(bar.getHighPrice(), bar.getClosePrice());
                double low = price(bar.getLowPrice(), bar.getClosePrice());
                boolean targetTouched = target != null && (bullish ? high >= target : low <= target);
                boolean invalidationTouched = invalidation != null && (bullish ? low <= invalidation : high >= invalidation);
                // When both levels are touched inside one daily bar, use the stop first
                // because OHLC data cannot establish the intraday order.
                if (invalidationTouched) {
                    sameBarConflict = targetTouched;
                    exitIndex = index;
                    exitPrice = invalidation;
                    outcome = "INVALIDATED";
                    break;
                }
                if (targetTouched) {
                    exitIndex = index;
                    exitPrice = target;
                    outcome = "TARGET_HIT";
                    break;
                }
            }
        }
        event.setExitDate(bars.get(exitIndex).getTradeDate());
        event.setExitPrice(decimal(exitPrice));
        event.setOutcome(outcome);
        if ("TARGET_HIT".equals(outcome)) event.setTargetReachedDate(event.getExitDate());
        if ("INVALIDATED".equals(outcome)) event.setInvalidationDate(event.getExitDate());
        if (sameBarConflict) event.setTargetReachedDate(event.getExitDate());
        event.setHoldingBars(exitIndex - entryIndex + 1);
        double directionReturn = bullish ? (exitPrice - entry) / entry * 100D
                : (entry - exitPrice) / entry * 100D;
        event.setDirectionReturnPct(decimal(directionReturn));
        return event;
    }

    private Double target(QuantPatternAnalysisVO analysis, boolean bullish) {
        if (analysis.getFirstTargetPrice() != null) return analysis.getFirstTargetPrice().doubleValue();
        BigDecimal fallback = bullish ? analysis.getTargetPriceLow() : analysis.getTargetPriceHigh();
        return fallback == null ? null : fallback.doubleValue();
    }

    private void summarize(QuantPatternBacktestResultVO result) {
        EventStats stats = stats(result.getEvents());
        result.setSampleCount(stats.sampleCount);
        result.setTargetHitCount(stats.targetHitCount);
        result.setInvalidatedCount(stats.invalidatedCount);
        result.setHorizonCount(stats.horizonCount);
        result.setUnresolvedCount(stats.unresolvedCount);
        result.setHitRatePct(decimal(stats.hitRatePct));
        result.setAverageDirectionReturnPct(decimal(stats.averageReturnPct));
        result.setPayoffRatio(decimal(stats.payoffRatio));
        result.setMaxDrawdownPct(decimal(stats.maxDrawdownPct));
        result.setFalseBreakoutRatePct(decimal(stats.falseBreakoutRatePct));
    }

    private void buildWindows(QuantPatternBacktestResultVO result,
            List<QuantDailyQuoteEntity> bars, int startIndex, int endIndex,
            QuantPatternBacktestForm form, QuantPatternStrategyConfig config) {
        int trainingBars = value(form.getTrainingBars(), 60);
        int validationBars = value(form.getValidationBars(), 20);
        int stepBars = value(form.getStepBars(), 20);
        int maxWindows = value(form.getMaxWindows(), 6);
        int sequence = 1;
        for (int trainStart = startIndex;
                trainStart + trainingBars + validationBars - 1 <= endIndex && sequence <= maxWindows;
                trainStart += stepBars) {
            int trainEnd = trainStart + trainingBars - 1;
            int validationStart = trainEnd + 1;
            int validationEnd = validationStart + validationBars - 1;
            LocalDate trainStartDate = bars.get(trainStart).getTradeDate();
            LocalDate trainEndDate = bars.get(trainEnd).getTradeDate();
            LocalDate validationStartDate = bars.get(validationStart).getTradeDate();
            LocalDate validationEndDate = bars.get(validationEnd).getTradeDate();

            List<QuantPatternBacktestEventVO> training = eventsWithin(result.getEvents(),
                    trainStartDate, trainEndDate);
            List<QuantPatternBacktestEventVO> validation = eventsWithin(result.getEvents(),
                    validationStartDate, validationEndDate);
            EventStats trainingStats = stats(training);
            EventStats validationStats = stats(validation);

            QuantPatternBacktestWindowVO window = new QuantPatternBacktestWindowVO();
            window.setSequenceNo(sequence++);
            window.setTrainingStartDate(trainStartDate);
            window.setTrainingEndDate(trainEndDate);
            window.setValidationStartDate(validationStartDate);
            window.setValidationEndDate(validationEndDate);
            window.setTrainingSampleCount(trainingStats.sampleCount);
            window.setValidationSampleCount(validationStats.sampleCount);
            window.setTrainingHitRatePct(decimal(trainingStats.hitRatePct));
            window.setValidationHitRatePct(decimal(validationStats.hitRatePct));
            window.setValidationAverageReturnPct(decimal(validationStats.averageReturnPct));
            window.setValidationMaxDrawdownPct(decimal(validationStats.maxDrawdownPct));
            window.setValidationFalseBreakoutRatePct(decimal(validationStats.falseBreakoutRatePct));
            qualify(window, validationStats, config);
            result.getWindows().add(window);
        }
        result.setWindowCount(result.getWindows().size());
        result.setQualifiedWindowCount((int) result.getWindows().stream()
                .filter(item -> Boolean.TRUE.equals(item.getQualified())).count());
    }

    private List<QuantPatternBacktestEventVO> eventsWithin(
            List<QuantPatternBacktestEventVO> source, LocalDate start, LocalDate end) {
        List<QuantPatternBacktestEventVO> result = new ArrayList<>();
        for (QuantPatternBacktestEventVO event : source) {
            if (event.getConfirmationDate() == null || event.getExitDate() == null) continue;
            if (!event.getConfirmationDate().isBefore(start)
                    && !event.getConfirmationDate().isAfter(end)
                    && !event.getExitDate().isAfter(end)) {
                result.add(event);
            }
        }
        return result;
    }

    private void qualify(QuantPatternBacktestWindowVO window, EventStats stats,
            QuantPatternStrategyConfig config) {
        if (stats.sampleCount < config.getBacktestMinWindowSamples()) {
            window.getQualificationNotes().add("样本数少于" + config.getBacktestMinWindowSamples());
        }
        if (stats.hitRatePct < config.getBacktestMinHitRatePct()) {
            window.getQualificationNotes().add("目标命中率低于" + format(config.getBacktestMinHitRatePct()) + "%");
        }
        if (stats.averageReturnPct <= config.getBacktestMinAverageReturnPct()) {
            window.getQualificationNotes().add("平均方向收益未达到正值门槛");
        }
        if (stats.maxDrawdownPct > config.getBacktestMaxDrawdownPct()) {
            window.getQualificationNotes().add("事件序列回撤超过" + format(config.getBacktestMaxDrawdownPct()) + "%");
        }
        if (stats.falseBreakoutRatePct > config.getBacktestMaxFalseBreakoutPct()) {
            window.getQualificationNotes().add("硬失效率超过" + format(config.getBacktestMaxFalseBreakoutPct()) + "%");
        }
        window.setQualified(window.getQualificationNotes().isEmpty());
    }

    private void conclude(QuantPatternBacktestResultVO result) {
        if (result.getSampleCount() == null || result.getSampleCount() == 0) {
            result.setConclusion("NO_SIGNAL");
            result.setConclusionLabel("没有合格确认样本");
            result.setDescription("当前区间和最低形态强度下没有产生可评价的已确认形态");
            return;
        }
        if (result.getWindowCount() == null || result.getWindowCount() < 3) {
            result.setConclusion("NEED_MORE_DATA");
            result.setConclusionLabel("滚动窗口不足");
            result.setDescription("已生成事件统计，但不足3个完整训练/样本外窗口，不能据此发布参数");
            return;
        }
        int required = Math.max(1, (int) Math.ceil(result.getWindowCount() * 0.6D));
        if (result.getQualifiedWindowCount() < required) {
            result.setConclusion("UNSTABLE");
            result.setConclusionLabel("样本外表现不稳定");
            result.setDescription("通过窗口少于总窗口的60%，当前参数只能继续观察，不能发布");
            return;
        }
        result.setConclusion("READY_FOR_CONFIG_REVIEW");
        result.setConclusionLabel("可进入参数复核");
        result.setDescription("固定参数在多数样本外窗口达到门槛，可进入人工复核；仍不代表收益承诺或可直接启用");
    }

    private EventStats stats(List<QuantPatternBacktestEventVO> events) {
        EventStats result = new EventStats();
        double positiveTotal = 0D;
        double negativeTotal = 0D;
        int positiveCount = 0;
        int negativeCount = 0;
        double returnTotal = 0D;
        double equity = 1D;
        double peak = 1D;
        for (QuantPatternBacktestEventVO event : events) {
            if ("NO_NEXT_BAR".equals(event.getOutcome()) || event.getDirectionReturnPct() == null) {
                result.unresolvedCount++;
                continue;
            }
            result.sampleCount++;
            if ("TARGET_HIT".equals(event.getOutcome())) result.targetHitCount++;
            else if ("INVALIDATED".equals(event.getOutcome())) result.invalidatedCount++;
            else result.horizonCount++;
            double value = event.getDirectionReturnPct().doubleValue();
            returnTotal += value;
            if (value > 0D) {
                positiveTotal += value;
                positiveCount++;
            } else if (value < 0D) {
                negativeTotal += Math.abs(value);
                negativeCount++;
            }
            equity *= Math.max(0.01D, 1D + value / 100D);
            peak = Math.max(peak, equity);
            result.maxDrawdownPct = Math.max(result.maxDrawdownPct,
                    peak == 0D ? 0D : (peak - equity) / peak * 100D);
        }
        if (result.sampleCount > 0) {
            result.hitRatePct = result.targetHitCount * 100D / result.sampleCount;
            result.averageReturnPct = returnTotal / result.sampleCount;
            result.falseBreakoutRatePct = result.invalidatedCount * 100D / result.sampleCount;
        }
        double averagePositive = positiveCount == 0 ? 0D : positiveTotal / positiveCount;
        double averageNegative = negativeCount == 0 ? 0D : negativeTotal / negativeCount;
        result.payoffRatio = averageNegative == 0D ? (averagePositive > 0D ? 99D : 0D)
                : averagePositive / averageNegative;
        return result;
    }

    private String patternKey(QuantPatternAnalysisVO analysis) {
        LocalDate first = null;
        LocalDate last = null;
        for (QuantPatternAnalysisVO.Anchor anchor : analysis.getAnchors()) {
            if (anchor.getTradeDate() == null) continue;
            if (first == null || anchor.getTradeDate().isBefore(first)) first = anchor.getTradeDate();
            if (last == null || anchor.getTradeDate().isAfter(last)) last = anchor.getTradeDate();
        }
        return analysis.getPatternType() + "|" + (first == null ? "NA" : first)
                + "|" + (last == null ? "NA" : last);
    }

    private int firstIndexOnOrAfter(List<QuantDailyQuoteEntity> bars, LocalDate date) {
        if (date == null) return 0;
        for (int index = 0; index < bars.size(); index++) {
            if (!bars.get(index).getTradeDate().isBefore(date)) return index;
        }
        return bars.size();
    }

    private int lastIndexOnOrBefore(List<QuantDailyQuoteEntity> bars, LocalDate date) {
        if (date == null) return bars.size() - 1;
        for (int index = bars.size() - 1; index >= 0; index--) {
            if (!bars.get(index).getTradeDate().isAfter(date)) return index;
        }
        return -1;
    }

    private double price(BigDecimal preferred, BigDecimal fallback) {
        if (preferred != null && preferred.signum() > 0) return preferred.doubleValue();
        return fallback == null ? 0.01D : Math.max(0.01D, fallback.doubleValue());
    }

    private int value(Integer value, int fallback) { return value == null ? fallback : value; }
    private BigDecimal decimal(double value) {
        if (!Double.isFinite(value)) return BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);
        return BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP);
    }
    private String format(double value) {
        return decimal(value).stripTrailingZeros().toPlainString();
    }

    private static class EventStats {
        private int sampleCount;
        private int targetHitCount;
        private int invalidatedCount;
        private int horizonCount;
        private int unresolvedCount;
        private double hitRatePct;
        private double averageReturnPct;
        private double payoffRatio;
        private double maxDrawdownPct;
        private double falseBreakoutRatePct;
    }
}
