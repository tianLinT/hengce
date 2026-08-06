package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.config.QuantPatternStrategyConfig;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternAnalysisVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantPatternAnalysisEngineTest {

    private final QuantPatternAnalysisEngine engine = new QuantPatternAnalysisEngine();

    @Test
    void shouldDetectConfirmedHeadShouldersTop() {
        List<QuantDailyQuoteEntity> bars = interpolate(Arrays.asList(
                point(0, 100), point(15, 98), point(25, 110), point(38, 95),
                point(55, 125), point(72, 96), point(88, 109), point(119, 90)));
        bars.get(55).setVolume(2_000_000L);
        bars.get(88).setVolume(900_000L);

        QuantPatternAnalysisVO result = engine.analyze(bars, "day");

        assertEquals("HEAD_SHOULDERS_TOP", result.getPatternType());
        assertEquals("CONFIRMED", result.getPhase());
        assertEquals("BEARISH", result.getDirection());
        assertEquals("MATCHED", result.getPreTrendStatus());
        assertTrue(result.getConfidence() >= 60);
        assertEquals(5, result.getAnchors().size());
        assertEquals(3, result.getScenarios().size());
        assertNotNull(result.getConfirmationPrice());
        assertNotNull(result.getInvalidationPrice());
        assertNotNull(result.getRiskRewardRatio());
    }

    @Test
    void shouldFallbackToRegimeInsteadOfInventingClassicPattern() {
        List<QuantDailyQuoteEntity> bars = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            bars.add(bar(index, 50D + index * 0.22D + Math.sin(index / 5D) * 0.25D));
        }

        QuantPatternAnalysisVO result = engine.analyze(bars, "day");

        assertEquals("REGIME_ONLY", result.getStatus());
        assertEquals("UPTREND", result.getPatternType());
        assertFalse(result.getScenarios().isEmpty());
        assertTrue(result.getSummary().contains("未识别到"));
    }

    @Test
    void shouldDetectConfirmedTripleTop() {
        List<QuantDailyQuoteEntity> bars = interpolate(Arrays.asList(
                point(0, 90), point(12, 100), point(24, 88), point(36, 101),
                point(48, 89), point(60, 99.5), point(82, 82), point(100, 80)));

        QuantPatternAnalysisVO result = engine.analyze(bars, "day");

        assertEquals("TRIPLE_TOP", result.getPatternType());
        assertEquals("CONFIRMED", result.getPhase());
        assertEquals("BEARISH", result.getDirection());
        assertEquals(5, result.getAnchors().size());
    }

    @Test
    void shouldDetectVBottom() {
        List<QuantDailyQuoteEntity> bars = interpolate(Arrays.asList(
                point(0, 100), point(35, 105), point(45, 65), point(58, 104), point(64, 110)));
        for (QuantDailyQuoteEntity bar : bars) {
            double close = bar.getClosePrice().doubleValue();
            bar.setHighPrice(BigDecimal.valueOf(close + 2D));
            bar.setLowPrice(BigDecimal.valueOf(close - 2D));
        }

        QuantPatternAnalysisVO result = engine.analyze(bars, "day");

        assertEquals("V_BOTTOM", result.getPatternType());
        assertEquals("BULLISH", result.getDirection());
        assertTrue(result.getRisks().stream().anyMatch(item -> item.contains("V型")));
    }

    @Test
    void shouldDetectSymmetricalTriangle() {
        List<QuantDailyQuoteEntity> bars = interpolate(Arrays.asList(
                point(0, 100), point(20, 115), point(30, 88), point(40, 111), point(50, 92),
                point(60, 107), point(70, 96), point(80, 104), point(90, 99), point(100, 102)));

        QuantPatternAnalysisVO result = engine.analyze(bars, "day");

        assertEquals("SYMMETRICAL_TRIANGLE", result.getPatternType());
        assertEquals("BULLISH", result.getDirection());
        assertEquals("CONFIRMED", result.getPhase());
        assertEquals(3, result.getScenarios().size());
    }

    @Test
    void shouldAppendGapAsSupportingEvidence() {
        List<QuantDailyQuoteEntity> bars = new ArrayList<>();
        for (int index = 0; index < 100; index++) bars.add(bar(index, 50D + index * 0.08D));
        bars.set(90, bar(LocalDate.of(2026, 1, 1).plusDays(90), 68, 70, 67, 69, 2_500_000L));

        QuantPatternAnalysisVO result = engine.analyze(bars, "day");

        assertTrue(result.getEvidence().stream().anyMatch(item -> item.contains("缺口信号")));
    }

    @Test
    void shouldRejectInsufficientData() {
        QuantPatternAnalysisVO result = engine.analyze(interpolate(Arrays.asList(point(0, 10), point(30, 12))), "day");

        assertEquals("INSUFFICIENT_DATA", result.getStatus());
        assertEquals(0, result.getConfidence());
    }

    @Test
    void shouldExposeConfigurationAndAtrConfirmationDetails() {
        List<QuantDailyQuoteEntity> bars = interpolate(Arrays.asList(
                point(0, 100), point(15, 98), point(25, 110), point(38, 95),
                point(55, 125), point(72, 96), point(88, 109), point(119, 90)));

        QuantPatternAnalysisVO result = engine.analyze(bars, "day");

        assertEquals("PATTERN-P0-20260806", result.getConfigVersion());
        assertEquals("CONFIRMED", result.getSignalState());
        assertEquals(2, result.getRequiredConfirmationBars());
        assertEquals(2, result.getConfirmedBars());
        assertNotNull(result.getBreakoutBoundaryPrice());
        assertNotNull(result.getBreakoutBufferPrice());
        assertNotNull(result.getSoftInvalidationPrice());
        assertNotNull(result.getHardInvalidationPrice());
    }

    @Test
    void shouldRequireConsecutiveClosesBeforeConfirmation() {
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        config.setConfirmationBars(2);
        List<QuantDailyQuoteEntity> bars = new ArrayList<>();
        for (int index = 0; index < 60; index++) bars.add(bar(index, 100D));
        bars.set(59, bar(59, 101D));
        QuantPatternAnalysisVO result = directionalCandidate("BULLISH", 100D, 90D, 20);

        new QuantPatternSignalValidator().validate(result, bars, 1D, config);

        assertEquals("BREAKOUT_PENDING", result.getSignalState());
        assertEquals(1, result.getConfirmedBars());
    }

    @Test
    void shouldIgnoreIntradayWickWithoutCloseBreakout() {
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        List<QuantDailyQuoteEntity> bars = new ArrayList<>();
        for (int index = 0; index < 60; index++) bars.add(bar(index, 99D));
        QuantDailyQuoteEntity wick = bar(59, 99.8D);
        wick.setHighPrice(BigDecimal.valueOf(102D));
        bars.set(59, wick);
        QuantPatternAnalysisVO result = directionalCandidate("BULLISH", 100D, 90D, 20);

        new QuantPatternSignalValidator().validate(result, bars, 1D, config);

        assertEquals("FORMING", result.getSignalState());
        assertEquals(0, result.getConfirmedBars());
    }

    @Test
    void shouldMarkBreakoutThatReturnsInsideAsFalseBreakout() {
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        List<QuantDailyQuoteEntity> bars = new ArrayList<>();
        for (int index = 0; index < 56; index++) bars.add(bar(index, 99D));
        bars.add(bar(56, 101D));
        bars.add(bar(57, 101.2D));
        bars.add(bar(58, 100.2D));
        bars.add(bar(59, 99.5D));
        QuantPatternAnalysisVO result = directionalCandidate("BULLISH", 100D, 90D, 20);

        new QuantPatternSignalValidator().validate(result, bars, 1D, config);

        assertEquals("FALSE_BREAKOUT", result.getSignalState());
    }

    @Test
    void shouldMarkInsufficientPreTrendHistory() {
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        List<QuantDailyQuoteEntity> bars = new ArrayList<>();
        for (int index = 0; index < 60; index++) bars.add(bar(index, 100D));
        QuantPatternAnalysisVO result = directionalCandidate("BULLISH", 110D, 90D, 10);

        new QuantPatternSignalValidator().validate(result, bars, 1D, config);

        assertEquals("INSUFFICIENT", result.getPreTrendStatus());
        assertTrue(result.getEvidence().stream().anyMatch(item -> item.contains("前置趋势证据不足")));
    }

    @Test
    void shouldMarkHardInvalidationAndDemoteMainScenario() {
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        List<QuantDailyQuoteEntity> bars = new ArrayList<>();
        for (int index = 0; index < 59; index++) bars.add(bar(index, 100D));
        bars.add(bar(59, 89D));
        QuantPatternAnalysisVO result = directionalCandidate("BULLISH", 110D, 90D, 25);

        new QuantPatternSignalValidator().validate(result, bars, 1D, config);

        assertEquals("INVALIDATED", result.getSignalState());
        assertEquals(0, result.getHardInvalidationPrice().compareTo(BigDecimal.valueOf(90D)));
        assertTrue(result.getSummary().contains("主情景作废"));
    }

    @Test
    void shouldDowngradeReversalWhenPreTrendDirectionIsWrong() {
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        List<QuantDailyQuoteEntity> bars = new ArrayList<>();
        for (int index = 0; index < 60; index++) bars.add(bar(index, 120D - index * 0.3D));
        QuantPatternAnalysisVO result = directionalCandidate("BEARISH", 105D, 130D, 30);
        result.setPatternType("DOUBLE_TOP");
        int original = result.getConfidence();

        new QuantPatternSignalValidator().validate(result, bars, 1D, config);

        assertEquals("MISMATCHED", result.getPreTrendStatus());
        assertEquals(original - config.getPreTrendPenalty(), result.getConfidence());
    }

    @Test
    void shouldAggregateDailyBarsByWeek() {
        List<QuantDailyQuoteEntity> bars = Arrays.asList(
                bar(LocalDate.of(2026, 8, 3), 10, 12, 9, 11, 100),
                bar(LocalDate.of(2026, 8, 4), 11, 13, 10, 12, 200),
                bar(LocalDate.of(2026, 8, 10), 12, 14, 11, 13, 300));

        List<QuantDailyQuoteEntity> weekly = QuantPatternAnalysisService.aggregate(bars, "week");

        assertEquals(2, weekly.size());
        assertEquals(0, weekly.get(0).getOpenPrice().compareTo(new BigDecimal("10")));
        assertEquals(0, weekly.get(0).getHighPrice().compareTo(new BigDecimal("13")));
        assertEquals(0, weekly.get(0).getLowPrice().compareTo(new BigDecimal("9")));
        assertEquals(0, weekly.get(0).getClosePrice().compareTo(new BigDecimal("12")));
        assertEquals(300L, weekly.get(0).getVolume());
    }

    private QuantPatternAnalysisVO directionalCandidate(String direction, double confirmation,
            double hardInvalidation, int firstAnchorIndex) {
        QuantPatternAnalysisVO result = new QuantPatternAnalysisVO();
        result.setStatus("DETECTED");
        result.setPatternType("DOUBLE_BOTTOM");
        result.setPatternName("测试形态");
        result.setDirection(direction);
        result.setPhase("FORMING");
        result.setConfidence(70);
        result.setConfirmationPrice(BigDecimal.valueOf(confirmation));
        result.setInvalidationPrice(BigDecimal.valueOf(hardInvalidation));
        QuantPatternAnalysisVO.Anchor anchor = new QuantPatternAnalysisVO.Anchor();
        anchor.setBarIndex(firstAnchorIndex);
        result.getAnchors().add(anchor);
        return result;
    }

    private List<QuantDailyQuoteEntity> interpolate(List<double[]> anchors) {
        int size = (int) anchors.get(anchors.size() - 1)[0] + 1;
        List<QuantDailyQuoteEntity> bars = new ArrayList<>();
        int segment = 0;
        for (int index = 0; index < size; index++) {
            while (segment < anchors.size() - 2 && index > anchors.get(segment + 1)[0]) segment++;
            double[] left = anchors.get(segment);
            double[] right = anchors.get(Math.min(segment + 1, anchors.size() - 1));
            double ratio = right[0] == left[0] ? 0D : (index - left[0]) / (right[0] - left[0]);
            double close = left[1] + (right[1] - left[1]) * ratio;
            bars.add(bar(index, close));
        }
        return bars;
    }

    private double[] point(int index, double price) {
        return new double[]{index, price};
    }

    private QuantDailyQuoteEntity bar(int index, double close) {
        QuantDailyQuoteEntity bar = bar(LocalDate.of(2026, 1, 1).plusDays(index), close, close + 0.8D, close - 0.8D, close, 1_200_000L);
        bar.setPrevClose(BigDecimal.valueOf(close));
        return bar;
    }

    private QuantDailyQuoteEntity bar(LocalDate date, double open, double high, double low, double close, long volume) {
        QuantDailyQuoteEntity bar = new QuantDailyQuoteEntity();
        bar.setTradeDate(date);
        bar.setOpenPrice(BigDecimal.valueOf(open));
        bar.setHighPrice(BigDecimal.valueOf(high));
        bar.setLowPrice(BigDecimal.valueOf(low));
        bar.setClosePrice(BigDecimal.valueOf(close));
        bar.setPrevClose(BigDecimal.valueOf(open));
        bar.setVolume(volume);
        bar.setAmount(BigDecimal.valueOf(close * volume));
        return bar;
    }
}
