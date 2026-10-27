package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.config.QuantPatternStrategyConfig;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.QuantPatternBacktestForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternAnalysisVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternBacktestEventVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternBacktestResultVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantPatternBacktestEngineTest {

    @Test
    void shouldUseOnlyVisiblePrefixAndEnterOnNextBar() {
        List<QuantDailyQuoteEntity> risingFuture = bars(120, 100D);
        List<QuantDailyQuoteEntity> fallingFuture = bars(120, 100D);
        for (int index = 70; index < 120; index++) {
            setPrice(risingFuture.get(index), 101D + (index - 70));
            setPrice(fallingFuture.get(index), 99D - (index - 70) * 0.5D);
        }
        QuantPatternStrategyConfig config = testConfig();
        QuantPatternBacktestForm form = form(risingFuture, 20, 10, 10, 5);
        QuantPatternBacktestEngine engine = new QuantPatternBacktestEngine(
                (visible, period, ignored) -> visible.size() == 70
                        ? confirmed(visible, "TEST-ONE", "BULLISH", 110D, 90D)
                        : regime(visible));

        QuantPatternBacktestResultVO rising = engine.run(risingFuture, risingFuture, form, config);
        QuantPatternBacktestResultVO falling = engine.run(fallingFuture, fallingFuture, form, config);

        assertEquals(1, rising.getEvents().size());
        assertEquals(1, falling.getEvents().size());
        QuantPatternBacktestEventVO event = rising.getEvents().get(0);
        assertEquals(risingFuture.get(69).getTradeDate(), event.getConfirmationDate());
        assertEquals(risingFuture.get(70).getTradeDate(), event.getEntryDate());
        assertEquals(0, rising.getEvents().get(0).getConfirmationDate()
                .compareTo(falling.getEvents().get(0).getConfirmationDate()));
        assertEquals("TARGET_HIT", rising.getEvents().get(0).getOutcome());
        assertEquals("INVALIDATED", falling.getEvents().get(0).getOutcome());
    }

    @Test
    void shouldBuildRollingOutOfSampleWindowsFromCompletedEvents() {
        List<QuantDailyQuoteEntity> source = bars(150, 100D);
        for (int index = 60; index < source.size(); index++) {
            setPrice(source.get(index), 100D + (index - 60) * 0.4D);
        }
        QuantPatternStrategyConfig config = testConfig();
        config.setBacktestMinWindowSamples(1);
        QuantPatternBacktestForm form = form(source, 20, 10, 10, 6);
        QuantPatternBacktestEngine engine = new QuantPatternBacktestEngine((visible, period, ignored) -> {
            if (visible.size() >= 65 && visible.size() % 5 == 0) {
                double latest = visible.get(visible.size() - 1).getClosePrice().doubleValue();
                return confirmed(visible, "TEST-" + visible.size(), "BULLISH", latest + 0.2D, latest - 5D);
            }
            return regime(visible);
        });

        QuantPatternBacktestResultVO result = engine.run(source, source, form, config);

        assertTrue(result.getSampleCount() >= 10);
        assertTrue(result.getWindowCount() >= 3);
        assertEquals(result.getWindowCount(), result.getQualifiedWindowCount());
        assertEquals("READY_FOR_CONFIG_REVIEW", result.getConclusion());
        assertTrue(result.getWindows().stream().allMatch(item -> item.getValidationSampleCount() >= 1));
    }

    @Test
    void shouldNotTreatMissingNextBarAsResolvedSample() {
        List<QuantDailyQuoteEntity> source = bars(70, 100D);
        QuantPatternStrategyConfig config = testConfig();
        QuantPatternBacktestForm form = form(source, 20, 10, 10, 3);
        form.setStartDate(source.get(69).getTradeDate());
        form.setEndDate(source.get(69).getTradeDate());
        QuantPatternBacktestEngine engine = new QuantPatternBacktestEngine(
                (visible, period, ignored) -> confirmed(visible, "LAST", "BULLISH", 110D, 90D));

        QuantPatternBacktestResultVO result = engine.run(source, source, form, config);

        assertEquals(0, result.getSampleCount());
        assertEquals(1, result.getUnresolvedCount());
        assertEquals("NO_NEXT_BAR", result.getEvents().get(0).getOutcome());
        assertEquals("NO_SIGNAL", result.getConclusion());
    }

    @Test
    void shouldUseIntradayExtremesForTargetAndStopAndPreferStopWhenAmbiguous() {
        List<QuantDailyQuoteEntity> source = bars(75, 100D);
        QuantPatternStrategyConfig config = testConfig();
        QuantPatternBacktestForm form = form(source, 20, 10, 10, 3);
        form.setStartDate(source.get(69).getTradeDate());
        form.setEndDate(source.get(74).getTradeDate());
        QuantPatternBacktestEngine engine = new QuantPatternBacktestEngine(
                (visible, period, ignored) -> visible.size() == 70
                        ? confirmed(visible, "INTRADAY", "BULLISH", 105D, 95D)
                        : regime(visible));

        source.get(70).setHighPrice(BigDecimal.valueOf(106D));
        source.get(70).setLowPrice(BigDecimal.valueOf(99D));
        source.get(70).setClosePrice(BigDecimal.valueOf(100D));
        QuantPatternBacktestResultVO targetResult = engine.run(source, source, form, config);
        QuantPatternBacktestEventVO targetEvent = targetResult.getEvents().get(0);
        assertEquals("TARGET_HIT", targetEvent.getOutcome());
        assertEquals(BigDecimal.valueOf(105D).setScale(4), targetEvent.getExitPrice());

        source.get(70).setHighPrice(BigDecimal.valueOf(106D));
        source.get(70).setLowPrice(BigDecimal.valueOf(94D));
        QuantPatternBacktestResultVO ambiguousResult = engine.run(source, source, form, config);
        QuantPatternBacktestEventVO ambiguousEvent = ambiguousResult.getEvents().get(0);
        assertEquals("INVALIDATED", ambiguousEvent.getOutcome());
        assertEquals(BigDecimal.valueOf(95D).setScale(4), ambiguousEvent.getExitPrice());
        assertEquals(ambiguousEvent.getExitDate(), ambiguousEvent.getTargetReachedDate());
        assertEquals(ambiguousEvent.getExitDate(), ambiguousEvent.getInvalidationDate());
    }

    private QuantPatternStrategyConfig testConfig() {
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        config.setHigherPeriodFilterEnabled(false);
        config.setBacktestMinHitRatePct(40D);
        config.setBacktestMinAverageReturnPct(-0.01D);
        config.setBacktestMaxDrawdownPct(20D);
        config.setBacktestMaxFalseBreakoutPct(40D);
        return config;
    }

    private QuantPatternBacktestForm form(List<QuantDailyQuoteEntity> bars,
            int training, int validation, int step, int windows) {
        QuantPatternBacktestForm form = new QuantPatternBacktestForm();
        form.setSecurityId(1L);
        form.setPeriod("day");
        form.setAdjustType("forward");
        form.setStartDate(bars.get(59).getTradeDate());
        form.setEndDate(bars.get(bars.size() - 1).getTradeDate());
        form.setForwardBars(20);
        form.setMinConfidence(55);
        form.setTrainingBars(training);
        form.setValidationBars(validation);
        form.setStepBars(step);
        form.setMaxWindows(windows);
        return form;
    }

    private QuantPatternAnalysisVO confirmed(List<QuantDailyQuoteEntity> visible,
            String type, String direction, double target, double invalidation) {
        QuantPatternAnalysisVO result = new QuantPatternAnalysisVO();
        result.setStatus("DETECTED");
        result.setPatternType(type);
        result.setPatternName("测试形态");
        result.setDirection(direction);
        result.setPhase("CONFIRMED");
        result.setSignalState("CONFIRMED");
        result.setConfigVersion("TEST-CONFIG");
        result.setConfidence(70);
        result.setConfirmationPrice(BigDecimal.valueOf(100D));
        result.setFirstTargetPrice(BigDecimal.valueOf(target));
        result.setHardInvalidationPrice(BigDecimal.valueOf(invalidation));
        result.setMarketRegime("RANGE");
        QuantPatternAnalysisVO.Anchor first = new QuantPatternAnalysisVO.Anchor();
        first.setTradeDate(visible.get(Math.max(0, visible.size() - 5)).getTradeDate());
        first.setBarIndex(Math.max(0, visible.size() - 5));
        QuantPatternAnalysisVO.Anchor last = new QuantPatternAnalysisVO.Anchor();
        last.setTradeDate(visible.get(visible.size() - 1).getTradeDate());
        last.setBarIndex(visible.size() - 1);
        result.getAnchors().add(first);
        result.getAnchors().add(last);
        return result;
    }

    private QuantPatternAnalysisVO regime(List<QuantDailyQuoteEntity> visible) {
        QuantPatternAnalysisVO result = new QuantPatternAnalysisVO();
        result.setStatus("REGIME_ONLY");
        result.setPatternType("RANGE");
        result.setPatternName("震荡");
        result.setDirection("NEUTRAL");
        result.setPhase("WATCH");
        result.setSignalState("WATCH");
        result.setConfigVersion("TEST-CONFIG");
        result.setConfidence(50);
        result.setLatestTradeDate(visible.get(visible.size() - 1).getTradeDate());
        return result;
    }

    private List<QuantDailyQuoteEntity> bars(int size, double close) {
        List<QuantDailyQuoteEntity> result = new ArrayList<>();
        for (int index = 0; index < size; index++) {
            QuantDailyQuoteEntity bar = new QuantDailyQuoteEntity();
            bar.setTradeDate(LocalDate.of(2025, 1, 1).plusDays(index));
            setPrice(bar, close);
            bar.setVolume(1_000_000L);
            bar.setAmount(BigDecimal.valueOf(close * 1_000_000D));
            result.add(bar);
        }
        return result;
    }

    private void setPrice(QuantDailyQuoteEntity bar, double close) {
        bar.setOpenPrice(BigDecimal.valueOf(close));
        bar.setHighPrice(BigDecimal.valueOf(close + 0.5D));
        bar.setLowPrice(BigDecimal.valueOf(close - 0.5D));
        bar.setClosePrice(BigDecimal.valueOf(close));
        bar.setPrevClose(BigDecimal.valueOf(close));
    }
}
