package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.config.QuantPatternStrategyConfig;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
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
    void shouldExposeMacdAndVolumeEvidenceWithoutChangingFormalScore() {
        List<QuantDailyQuoteEntity> bars = new ArrayList<>();
        for (int index = 0; index < 70; index++) {
            QuantDailyQuoteEntity bar = bar(index, 50D + index * 0.6D);
            bar.setVolume(100_000L);
            bars.add(bar);
        }
        bars.get(bars.size() - 1).setVolume(180_000L);
        QuantPatternAnalysisVO result = new QuantPatternAnalysisVO();
        result.setDirection("BULLISH");

        QuantPatternAnalysisService.applyMomentumEvidence(result, bars);

        assertNotNull(result.getMacdDif());
        assertNotNull(result.getMacdDea());
        assertNotNull(result.getMacdHistogram());
        assertEquals("ALIGNED", result.getMomentumStatus());
        assertEquals("CONFIRMED", result.getVolumeConfirmationStatus());
        assertTrue(result.getMomentumNote().contains("MACD DIF"));
    }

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
    void shouldKeepForwardPathForConceptAfterHistoricalPatternCompletes() {
        List<QuantDailyQuoteEntity> bars = new ArrayList<>();
        for (int index = 0; index < 120; index++) {
            double close = 100D + index * 0.12D + Math.sin(index / 5D) * 1.8D;
            bars.add(bar(index, close));
        }
        QuantPatternAnalysisVO result = new QuantPatternAnalysisVO();
        result.setStatus("DETECTED");
        result.setPatternType("TRIPLE_TOP");
        result.setPatternName("三重顶");
        result.setSignalState("TARGET_REACHED");
        QuantSecurityEntity security = new QuantSecurityEntity();
        security.setSecurityType("CONCEPT");

        QuantPatternAnalysisService.ensureConceptForwardScenarios(result, bars, security);

        assertEquals(3, result.getScenarios().size());
        assertTrue(result.getScenarios().stream().allMatch(item -> item.getPoints().stream()
                .anyMatch(point -> point.getFutureBars() != null && point.getFutureBars() == 5)));
        assertTrue(result.getScenarios().stream().allMatch(item -> item.getPoints().stream()
                .anyMatch(point -> point.getFutureBars() != null && point.getFutureBars() == 10)));
        assertTrue(result.getScenarios().stream().allMatch(item -> item.getPoints().stream()
                .anyMatch(point -> point.getFutureBars() != null && point.getFutureBars() == 20)));
        assertTrue(result.getEvidence().stream().anyMatch(item -> item.contains("当前区间条件路径")));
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
        assertEquals("BREAKOUT_PENDING", result.getPhase());
        assertEquals(3, result.getRequiredConfirmationBars());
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

        assertEquals("PATTERN-P1-20260807.2", result.getConfigVersion());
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

    @Test
    void shouldMarkTargetReachedAndRemoveHistoricalScenarios() {
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        List<QuantDailyQuoteEntity> bars = interpolate(Arrays.asList(
                point(0, 80), point(20, 90), point(30, 102), point(58, 119), point(59, 120)));
        QuantPatternAnalysisVO result = directionalCandidate("BULLISH", 100D, 85D, 20);
        result.setPeriod("day");
        result.setPatternType("DOUBLE_BOTTOM");
        result.setTargetPriceLow(BigDecimal.valueOf(118D));
        result.setTargetPriceHigh(BigDecimal.valueOf(122D));
        addMainScenario(result, 120D, 100D, 120D);

        new QuantPatternSignalValidator().validate(result, bars, 1D, config);

        assertEquals("TARGET_REACHED", result.getSignalState());
        assertNotNull(result.getBarsSinceTargetReached());
        assertTrue(result.getScenarios().isEmpty());
        assertTrue(result.getSummary().contains("目标区已经到达"));
    }

    @Test
    void shouldMarkOvershotIslandAsCompletedLifecycle() {
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        config.setTargetExhaustionBarsDay(200);
        List<QuantDailyQuoteEntity> bars = interpolate(Arrays.asList(
                point(0, 700), point(30, 950), point(40, 850), point(60, 700), point(119, 385)));
        QuantPatternAnalysisVO result = directionalCandidate("BEARISH", 880D, 1032D, 30);
        result.setPeriod("day");
        result.setPatternType("ISLAND_TOP");
        result.setPatternName("岛形顶");
        result.setTargetPriceLow(BigDecimal.valueOf(690D));
        result.setTargetPriceHigh(BigDecimal.valueOf(768D));
        addMainScenario(result, 385D, 880D, 729D);

        new QuantPatternSignalValidator().validate(result, bars, 20D, config);

        assertEquals("TARGET_OVERSHOT", result.getSignalState());
        assertTrue(result.getScenarios().isEmpty());
        assertTrue(result.getSummary().contains("明显超越"));
        assertTrue(result.getRisks().stream().anyMatch(item -> item.contains("不再沿用历史确认位")));
    }

    @Test
    void shouldMarkOldCompletedPatternAsExhausted() {
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        config.setTargetExhaustionBarsDay(5);
        List<QuantDailyQuoteEntity> bars = interpolate(Arrays.asList(
                point(0, 700), point(30, 950), point(40, 850), point(60, 700), point(119, 385)));
        QuantPatternAnalysisVO result = directionalCandidate("BEARISH", 880D, 1032D, 30);
        result.setPeriod("day");
        result.setPatternType("ISLAND_TOP");
        result.setTargetPriceLow(BigDecimal.valueOf(690D));
        result.setTargetPriceHigh(BigDecimal.valueOf(768D));

        new QuantPatternSignalValidator().validate(result, bars, 20D, config);

        assertEquals("EXHAUSTED", result.getSignalState());
        assertTrue(result.getBarsSinceTargetReached() > config.getTargetExhaustionBarsDay());
    }

    @Test
    void shouldMarkConfirmedPatternAsStaleWhenTargetNeverArrives() {
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        config.setStaleBarsDay(5);
        List<QuantDailyQuoteEntity> bars = new ArrayList<>();
        for (int index = 0; index < 41; index++) bars.add(bar(index, 99D));
        for (int index = 41; index < 60; index++) bars.add(bar(index, 105D));
        QuantPatternAnalysisVO result = directionalCandidate("BULLISH", 100D, 90D, 40);
        result.setPeriod("day");
        result.setPatternType("ASCENDING_TRIANGLE");
        result.setTargetPriceLow(BigDecimal.valueOf(190D));
        result.setTargetPriceHigh(BigDecimal.valueOf(200D));

        new QuantPatternSignalValidator().validate(result, bars, 1D, config);

        assertEquals("STALE", result.getSignalState());
        assertTrue(result.getSummary().contains("信号已过期"));
    }

    @Test
    void shouldSuppressMainScenarioWhenFirstFuturePointIsTooFar() {
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        config.setStaleBarsDay(100);
        List<QuantDailyQuoteEntity> bars = new ArrayList<>();
        for (int index = 0; index < 58; index++) bars.add(bar(index, 99D));
        bars.add(bar(58, 105D));
        bars.add(bar(59, 105D));
        QuantPatternAnalysisVO result = directionalCandidate("BULLISH", 100D, 90D, 20);
        result.setPeriod("day");
        result.setPatternType("ASCENDING_TRIANGLE");
        result.setTargetPriceLow(BigDecimal.valueOf(190D));
        result.setTargetPriceHigh(BigDecimal.valueOf(200D));
        addMainScenario(result, 105D, 130D, 190D);

        new QuantPatternSignalValidator().validate(result, bars, 1D, config);

        assertEquals("CONFIRMED", result.getSignalState());
        assertTrue(result.getScenarios().isEmpty());
        assertTrue(result.getEvidence().stream().anyMatch(item -> item.contains("超过 6 倍ATR")));
    }

    @Test
    void shouldRejectSeverelyDistortedDoubleBottom() {
        List<QuantDailyQuoteEntity> bars = interpolate(Arrays.asList(
                point(0, 120), point(20, 90), point(22, 112), point(80, 91), point(119, 118)));

        QuantPatternAnalysisVO result = engine.analyze(bars, "day");

        assertFalse("DOUBLE_BOTTOM".equals(result.getPatternType()));
    }

    private void addMainScenario(QuantPatternAnalysisVO result, double current, double firstFuture, double target) {
        QuantPatternAnalysisVO.Scenario scenario = new QuantPatternAnalysisVO.Scenario();
        scenario.setCode("MAIN");
        scenario.setName("主情景");
        scenario.setWeight(60);
        scenario.getPoints().add(scenarioPoint("当前", 0, current));
        scenario.getPoints().add(scenarioPoint("确认", 3, firstFuture));
        scenario.getPoints().add(scenarioPoint("目标区", 15, target));
        result.getScenarios().add(scenario);
    }

    private QuantPatternAnalysisVO.ScenarioPoint scenarioPoint(String label, int futureBars, double price) {
        QuantPatternAnalysisVO.ScenarioPoint point = new QuantPatternAnalysisVO.ScenarioPoint();
        point.setLabel(label);
        point.setFutureBars(futureBars);
        point.setPrice(BigDecimal.valueOf(price));
        return point;
    }
    @Test
    void shouldRespectConfiguredSwingAmplitudeBoundary() {
        List<QuantDailyQuoteEntity> bars = interpolate(Arrays.asList(
                point(0, 120), point(20, 90), point(40, 110), point(60, 91), point(100, 120)));
        QuantPatternAnalysisVO defaultResult = engine.analyze(bars, "day");
        QuantPatternStrategyConfig restrictive = new QuantPatternStrategyConfig();
        restrictive.setSwingWindowDay(4);
        restrictive.setMinSwingPctDay(0.30D);

        QuantPatternAnalysisVO filteredResult = engine.analyze(bars, "day", restrictive);

        assertEquals(4, restrictive.swingWindow("day"));
        assertEquals(0.30D, restrictive.minSwingPct("day"), 0.0001D);
        assertEquals("DOUBLE_BOTTOM", defaultResult.getPatternType());
        assertFalse("DOUBLE_BOTTOM".equals(filteredResult.getPatternType()));
    }

    @Test
    void shouldMergeSameDirectionOverlappingCandidates() {
        QuantPatternAnalysisVO primary = overlapCandidate("HEAD_SHOULDERS_TOP", "头肩顶", "BEARISH", 70, 20, 60);
        QuantPatternAnalysisVO nested = overlapCandidate("DOUBLE_TOP", "双顶", "BEARISH", 78, 25, 55);

        List<QuantPatternAnalysisVO> resolved = new QuantPatternCandidateResolver().resolve(
                Arrays.asList(nested, primary), new QuantPatternStrategyConfig());

        assertEquals(1, resolved.size());
        assertEquals("HEAD_SHOULDERS_TOP", resolved.get(0).getPatternType());
        assertTrue(resolved.get(0).getEvidence().stream().anyMatch(item -> item.contains("重叠裁决")));
    }

    @Test
    void shouldSuppressWeakerOppositeDirectionOverlap() {
        QuantPatternAnalysisVO bearish = overlapCandidate("HEAD_SHOULDERS_TOP", "头肩顶", "BEARISH", 72, 20, 60);
        QuantPatternAnalysisVO bullish = overlapCandidate("DOUBLE_BOTTOM", "双底", "BULLISH", 75, 24, 58);

        List<QuantPatternAnalysisVO> resolved = new QuantPatternCandidateResolver().resolve(
                Arrays.asList(bearish, bullish), new QuantPatternStrategyConfig());

        assertEquals(1, resolved.size());
        assertEquals("HEAD_SHOULDERS_TOP", resolved.get(0).getPatternType());
        assertTrue(resolved.get(0).getRisks().stream()
                .anyMatch(risk -> risk.contains("反向重叠裁决") && risk.contains("双底")));
        assertTrue(resolved.get(0).getEvidence().stream()
                .anyMatch(item -> item.contains("重叠裁决保留")));
    }

    private QuantPatternAnalysisVO overlapCandidate(String type, String name, String direction,
            int confidence, int start, int end) {
        QuantPatternAnalysisVO result = new QuantPatternAnalysisVO();
        result.setPatternType(type);
        result.setPatternName(name);
        result.setDirection(direction);
        result.setSignalState("CONFIRMED");
        result.setConfidence(confidence);
        QuantPatternAnalysisVO.Anchor first = new QuantPatternAnalysisVO.Anchor();
        first.setBarIndex(start);
        QuantPatternAnalysisVO.Anchor last = new QuantPatternAnalysisVO.Anchor();
        last.setBarIndex(end);
        result.getAnchors().add(first);
        result.getAnchors().add(last);
        return result;
    }
    @Test
    void shouldScorePatternVolumeContraction() {
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        List<QuantDailyQuoteEntity> bars = new ArrayList<>();
        for (int index = 0; index < 60; index++) bars.add(bar(index, 100D));
        setVolumeWindow(bars, 20, 2_000_000L);
        setVolumeWindow(bars, 40, 1_000_000L);
        QuantPatternAnalysisVO result = scoringCandidate("DOUBLE_BOTTOM", "BULLISH", 60, 20, 40);

        new QuantExtendedPatternDetector().decorate(result, bars, 1D, Arrays.asList(result), config);

        assertEquals(64, result.getConfidence());
        assertTrue(result.getEvidence().stream().anyMatch(item -> item.contains("符合缩量特征")));
    }

    @Test
    void shouldNotScoreMissingPatternVolume() {
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        List<QuantDailyQuoteEntity> bars = new ArrayList<>();
        for (int index = 0; index < 60; index++) {
            QuantDailyQuoteEntity item = bar(index, 100D);
            item.setVolume(0L);
            bars.add(item);
        }
        QuantPatternAnalysisVO result = scoringCandidate("DOUBLE_BOTTOM", "BULLISH", 60, 20, 40);

        new QuantExtendedPatternDetector().decorate(result, bars, 1D, Arrays.asList(result), config);

        assertEquals(60, result.getConfidence());
        assertTrue(result.getEvidence().stream().anyMatch(item -> item.contains("成交量数据缺失")));
    }

    @Test
    void shouldApplyBullishBreakoutVolumeBoundsAndKeepBearishVolumeAdvisory() {
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        List<QuantDailyQuoteEntity> normalBars = flatBarsWithLastVolume(2_400_000L);
        QuantPatternAnalysisVO normal = confirmedScoringCandidate("BULLISH", 60);
        new QuantExtendedPatternDetector().decorate(normal, normalBars, 1D, Arrays.asList(normal), config);
        assertEquals(64, normal.getConfidence());

        List<QuantDailyQuoteEntity> lowBars = flatBarsWithLastVolume(600_000L);
        QuantPatternAnalysisVO low = confirmedScoringCandidate("BULLISH", 60);
        new QuantExtendedPatternDetector().decorate(low, lowBars, 1D, Arrays.asList(low), config);
        assertEquals(54, low.getConfidence());
        assertTrue(low.getRisks().stream().anyMatch(item -> item.contains("量比低于")));

        List<QuantDailyQuoteEntity> highBars = flatBarsWithLastVolume(4_800_000L);
        QuantPatternAnalysisVO high = confirmedScoringCandidate("BULLISH", 60);
        new QuantExtendedPatternDetector().decorate(high, highBars, 1D, Arrays.asList(high), config);
        assertEquals(54, high.getConfidence());
        assertTrue(high.getRisks().stream().anyMatch(item -> item.contains("脉冲诱多")));

        QuantPatternAnalysisVO bearish = confirmedScoringCandidate("BEARISH", 60);
        new QuantExtendedPatternDetector().decorate(bearish, lowBars, 1D, Arrays.asList(bearish), config);
        assertEquals(60, bearish.getConfidence());
        assertTrue(bearish.getEvidence().stream().anyMatch(item -> item.contains("不强制要求放量")));
    }

    @Test
    void shouldAwardUnfilledBreakoutGapAndCancelAwardAfterFill() {
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        List<QuantDailyQuoteEntity> unfilledBars = gapBars(false, false);
        QuantPatternAnalysisVO unfilled = scoringCandidate("ASCENDING_TRIANGLE", "BULLISH", 60, 30, 55);
        unfilled.setConfirmationPrice(BigDecimal.valueOf(101D));
        new QuantExtendedPatternDetector().decorate(unfilled, unfilledBars, 1D, Arrays.asList(unfilled), config);
        assertEquals(64, unfilled.getConfidence());
        assertTrue(unfilled.getEvidence().stream().anyMatch(item -> item.contains("未回补的突破缺口")));

        List<QuantDailyQuoteEntity> filledBars = gapBars(true, false);
        QuantPatternAnalysisVO filled = scoringCandidate("ASCENDING_TRIANGLE", "BULLISH", 60, 30, 55);
        filled.setConfirmationPrice(BigDecimal.valueOf(101D));
        new QuantExtendedPatternDetector().decorate(filled, filledBars, 1D, Arrays.asList(filled), config);
        assertEquals(60, filled.getConfidence());
        assertTrue(filled.getEvidence().stream().anyMatch(item -> item.contains("已经回补")));
    }

    @Test
    void shouldKeepContinuationGapAsEvidenceOnly() {
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        List<QuantDailyQuoteEntity> bars = new ArrayList<>();
        for (int index = 0; index < 58; index++) bars.add(bar(index, 70D + index * 0.5D));
        bars.add(bar(LocalDate.of(2026, 1, 1).plusDays(58), 103D, 104D, 102D, 103D, 1_200_000L));
        bars.add(bar(LocalDate.of(2026, 1, 1).plusDays(59), 103D, 104.5D, 102.5D, 104D, 1_200_000L));
        QuantPatternAnalysisVO result = scoringCandidate("ASCENDING_TRIANGLE", "BULLISH", 60, 30, 55);
        result.setConfirmationPrice(BigDecimal.valueOf(101D));

        new QuantExtendedPatternDetector().decorate(result, bars, 1D, Arrays.asList(result), config);

        assertEquals(60, result.getConfidence());
        assertTrue(result.getEvidence().stream().anyMatch(item -> item.contains("持续缺口候选")));
    }
    @Test
    void shouldPenalizeUnfilledExhaustionGap() {
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        List<QuantDailyQuoteEntity> bars = gapBars(false, true);
        QuantPatternAnalysisVO result = scoringCandidate("ASCENDING_TRIANGLE", "BULLISH", 60, 30, 55);
        result.setConfirmationPrice(BigDecimal.valueOf(101D));

        new QuantExtendedPatternDetector().decorate(result, bars, 1D, Arrays.asList(result), config);

        assertEquals(52, result.getConfidence());
        assertTrue(result.getRisks().stream().anyMatch(item -> item.contains("衰竭缺口候选")));
    }

    private QuantPatternAnalysisVO scoringCandidate(String type, String direction, int confidence,
            int firstIndex, int secondIndex) {
        QuantPatternAnalysisVO result = new QuantPatternAnalysisVO();
        result.setStatus("DETECTED");
        result.setPatternType(type);
        result.setPatternName("测试形态");
        result.setDirection(direction);
        result.setPhase("FORMING");
        result.setSignalState("FORMING");
        result.setConfidence(confidence);
        QuantPatternAnalysisVO.Anchor first = new QuantPatternAnalysisVO.Anchor();
        first.setKey("DOUBLE_BOTTOM".equals(type) ? "first" : "start");
        first.setBarIndex(firstIndex);
        QuantPatternAnalysisVO.Anchor second = new QuantPatternAnalysisVO.Anchor();
        second.setKey("DOUBLE_BOTTOM".equals(type) ? "second" : "end");
        second.setBarIndex(secondIndex);
        result.getAnchors().add(first);
        result.getAnchors().add(second);
        return result;
    }

    private QuantPatternAnalysisVO confirmedScoringCandidate(String direction, int confidence) {
        QuantPatternAnalysisVO result = scoringCandidate("ASCENDING_TRIANGLE", direction, confidence, 20, 40);
        result.setPhase("CONFIRMED");
        result.setSignalState("CONFIRMED");
        result.setBarsSinceConfirmation(0);
        return result;
    }

    private List<QuantDailyQuoteEntity> flatBarsWithLastVolume(long lastVolume) {
        List<QuantDailyQuoteEntity> bars = new ArrayList<>();
        for (int index = 0; index < 60; index++) bars.add(bar(index, 100D));
        bars.get(59).setVolume(lastVolume);
        return bars;
    }

    private List<QuantDailyQuoteEntity> gapBars(boolean filled, boolean exhaustion) {
        List<QuantDailyQuoteEntity> bars = new ArrayList<>();
        for (int index = 0; index < 58; index++) {
            double close = exhaustion ? 40D + index : 100D;
            bars.add(bar(index, close));
        }
        bars.add(bar(LocalDate.of(2026, 1, 1).plusDays(58), 103D, 104D, 102D, 103D,
                exhaustion ? 4_800_000L : 2_400_000L));
        bars.add(filled
                ? bar(LocalDate.of(2026, 1, 1).plusDays(59), 101D, 102D, 100D, 101D, 1_200_000L)
                : bar(LocalDate.of(2026, 1, 1).plusDays(59), 103D, 104.5D, 102.5D, 104D, 1_200_000L));
        return bars;
    }

    @Test
    void shouldTruncateBullishFirstTargetAtRepeatedHistoricalResistance() {
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        List<QuantDailyQuoteEntity> bars = new ArrayList<>();
        for (int index = 0; index < 60; index++) bars.add(bar(index, index == 59 ? 110D : 100D));
        for (int index : Arrays.asList(5, 15, 25)) {
            bars.get(index).setHighPrice(BigDecimal.valueOf(116D));
        }
        QuantPatternAnalysisVO result = scoringCandidate("ASCENDING_TRIANGLE", "BULLISH", 70, 30, 45);
        result.setPeriod("day");
        result.setConfirmationPrice(BigDecimal.valueOf(105D));
        result.setTargetPriceLow(BigDecimal.valueOf(130D));
        result.setTargetPriceHigh(BigDecimal.valueOf(140D));

        new QuantPatternTargetAdjuster().adjust(result, bars, 2D, config);

        assertEquals(0, BigDecimal.valueOf(116D).compareTo(result.getFirstTargetPrice()));
        assertEquals(0, BigDecimal.valueOf(130D).compareTo(result.getTheoreticalTargetPriceLow()));
        assertEquals(0, BigDecimal.valueOf(140D).compareTo(result.getTheoreticalTargetPriceHigh()));
        assertTrue(result.getTargetAdjustmentReason().contains("触碰 3 次"));
    }

    @Test
    void shouldTruncateBearishFirstTargetAtRepeatedHistoricalSupport() {
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        List<QuantDailyQuoteEntity> bars = new ArrayList<>();
        for (int index = 0; index < 60; index++) bars.add(bar(index, index == 59 ? 90D : 100D));
        for (int index : Arrays.asList(5, 15, 25)) {
            bars.get(index).setLowPrice(BigDecimal.valueOf(84D));
        }
        QuantPatternAnalysisVO result = scoringCandidate("DESCENDING_TRIANGLE", "BEARISH", 70, 30, 45);
        result.setPeriod("day");
        result.setConfirmationPrice(BigDecimal.valueOf(95D));
        result.setTargetPriceLow(BigDecimal.valueOf(60D));
        result.setTargetPriceHigh(BigDecimal.valueOf(70D));

        new QuantPatternTargetAdjuster().adjust(result, bars, 2D, config);

        assertEquals(0, BigDecimal.valueOf(84D).compareTo(result.getFirstTargetPrice()));
        assertTrue(result.getTargetAdjustmentReason().contains("历史支撑"));
    }

    @Test
    void shouldRequireOneMoreConfirmationBarInRangeMarket() {
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        List<QuantDailyQuoteEntity> bars = new ArrayList<>();
        for (int index = 0; index < 58; index++) bars.add(bar(index, 100D));
        bars.add(bar(58, 102D));
        bars.add(bar(59, 102D));
        QuantPatternAnalysisVO result = confirmedScoringCandidate("BULLISH", 70);
        result.setPeriod("day");
        result.setConfirmationPrice(BigDecimal.valueOf(100D));
        result.setInvalidationPrice(BigDecimal.valueOf(90D));

        new QuantPatternMarketRegimeEvaluator().evaluate(result, bars, 1D, config);
        new QuantPatternSignalValidator().validate(result, bars, 1D, config);

        assertEquals("RANGE", result.getMarketRegime());
        assertEquals(3, result.getRequiredConfirmationBars());
        assertEquals(2, result.getConfirmedBars());
        assertEquals("BREAKOUT_PENDING", result.getSignalState());
    }

    @Test
    void shouldRewardTrendAlignmentAndPenalizeCounterTrendPattern() {
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        List<QuantDailyQuoteEntity> bars = new ArrayList<>();
        for (int index = 0; index < 60; index++) bars.add(bar(index, 50D + index * 0.3D));
        QuantPatternAnalysisVO aligned = scoringCandidate("ASCENDING_TRIANGLE", "BULLISH", 60, 20, 40);
        aligned.setPeriod("day");
        QuantPatternAnalysisVO conflict = scoringCandidate("HEAD_SHOULDERS_TOP", "BEARISH", 60, 20, 40);
        conflict.setPeriod("day");

        QuantPatternMarketRegimeEvaluator evaluator = new QuantPatternMarketRegimeEvaluator();
        evaluator.evaluate(aligned, bars, 1D, config);
        evaluator.evaluate(conflict, bars, 1D, config);

        assertEquals("UPTREND", aligned.getMarketRegime());
        assertEquals(65, aligned.getConfidence());
        assertEquals(5, aligned.getMarketRegimeAdjustment());
        assertEquals(50, conflict.getConfidence());
        assertEquals(-10, conflict.getMarketRegimeAdjustment());
    }

    @Test
    void shouldPenalizeHighVolatilityAndLowLiquidityButNotMissingAmount() {
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        List<QuantDailyQuoteEntity> lowAmountBars = new ArrayList<>();
        for (int index = 0; index < 60; index++) {
            QuantDailyQuoteEntity item = bar(index, 100D);
            item.setAmount(BigDecimal.valueOf(1_000_000D));
            lowAmountBars.add(item);
        }
        QuantPatternAnalysisVO risky = scoringCandidate("ASCENDING_TRIANGLE", "BULLISH", 60, 20, 40);
        risky.setPeriod("day");

        new QuantPatternMarketRegimeEvaluator().evaluate(risky, lowAmountBars, 5D, config);

        assertEquals(46, risky.getConfidence());
        assertTrue(risky.getHighVolatilityFlag());
        assertTrue(risky.getLowLiquidityFlag());

        for (QuantDailyQuoteEntity item : lowAmountBars) item.setAmount(null);
        QuantPatternAnalysisVO missing = scoringCandidate("ASCENDING_TRIANGLE", "BULLISH", 60, 20, 40);
        missing.setPeriod("day");
        new QuantPatternMarketRegimeEvaluator().evaluate(missing, lowAmountBars, 1D, config);
        assertEquals(60, missing.getConfidence());
        assertEquals(null, missing.getLowLiquidityFlag());
        assertTrue(missing.getEvidence().stream().anyMatch(item -> item.contains("成交额数据不足")));
    }

    @Test
    void shouldEvaluateOnlyBarsVisibleAtTheDecisionTime() {
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        List<QuantDailyQuoteEntity> bullishFuture = new ArrayList<>();
        List<QuantDailyQuoteEntity> bearishFuture = new ArrayList<>();
        for (int index = 0; index < 60; index++) {
            QuantDailyQuoteEntity visible = bar(index, 50D + index * 0.3D);
            bullishFuture.add(visible);
            bearishFuture.add(bar(index, 50D + index * 0.3D));
        }
        for (int index = 60; index < 90; index++) {
            bullishFuture.add(bar(index, 68D + (index - 60) * 0.2D));
            bearishFuture.add(bar(index, 68D - (index - 60) * 0.8D));
        }
        QuantPatternAnalysisVO left = scoringCandidate("ASCENDING_TRIANGLE", "BULLISH", 60, 20, 40);
        left.setPeriod("day");
        QuantPatternAnalysisVO right = scoringCandidate("ASCENDING_TRIANGLE", "BULLISH", 60, 20, 40);
        right.setPeriod("day");

        QuantPatternMarketRegimeEvaluator evaluator = new QuantPatternMarketRegimeEvaluator();
        evaluator.evaluate(left, bullishFuture.subList(0, 60), 1D, config);
        evaluator.evaluate(right, bearishFuture.subList(0, 60), 1D, config);

        assertEquals("UPTREND", left.getMarketRegime());
        assertEquals(left.getMarketRegime(), right.getMarketRegime());
        assertEquals(left.getMarketRegimeAdjustment(), right.getMarketRegimeAdjustment());
    }
    @Test
    void shouldApplyHigherPeriodAlignmentAndConflictWithoutHardRejection() {
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        List<QuantDailyQuoteEntity> weeklyBars = new ArrayList<>();
        for (int index = 0; index < 20; index++) weeklyBars.add(bar(index, 50D + index * 0.8D));
        QuantPatternAnalysisVO aligned = scoringCandidate("DOUBLE_BOTTOM", "BULLISH", 60, 5, 15);
        QuantPatternAnalysisVO conflict = scoringCandidate("HEAD_SHOULDERS_TOP", "BEARISH", 60, 5, 15);

        QuantPatternHigherPeriodEvaluator evaluator = new QuantPatternHigherPeriodEvaluator();
        evaluator.evaluate(aligned, weeklyBars, "week", config);
        evaluator.evaluate(conflict, weeklyBars, "week", config);

        assertEquals("ALIGNED", aligned.getHigherPeriodStatus());
        assertEquals(64, aligned.getConfidence());
        assertEquals("CONFLICT", conflict.getHigherPeriodStatus());
        assertEquals(52, conflict.getConfidence());
        assertFalse("INVALIDATED".equals(conflict.getSignalState()));
    }

    @Test
    void shouldExcludeIncompleteWeeklyBarFromHigherPeriodConfirmation() {
        List<QuantDailyQuoteEntity> source = new ArrayList<>();
        LocalDate firstMonday = LocalDate.of(2026, 7, 27);
        for (int offset = 0; offset < 5; offset++) {
            source.add(bar(firstMonday.plusDays(offset), 100D, 101D, 99D, 100D + offset, 1_000_000L));
        }
        LocalDate secondMonday = LocalDate.of(2026, 8, 3);
        for (int offset = 0; offset < 4; offset++) {
            source.add(bar(secondMonday.plusDays(offset), 104D, 105D, 103D, 104D + offset, 1_000_000L));
        }

        List<QuantDailyQuoteEntity> beforeFriday =
                QuantPatternAnalysisService.completedHigherPeriodBars(source, "week");

        assertEquals(1, beforeFriday.size());
        assertEquals(LocalDate.of(2026, 7, 31), beforeFriday.get(0).getTradeDate());

        source.add(bar(LocalDate.of(2026, 8, 7), 108D, 109D, 107D, 108D, 1_000_000L));
        List<QuantDailyQuoteEntity> afterFriday =
                QuantPatternAnalysisService.completedHigherPeriodBars(source, "week");
        assertEquals(2, afterFriday.size());
        assertEquals(LocalDate.of(2026, 8, 7), afterFriday.get(1).getTradeDate());
    }

    @Test
    void shouldTreatLastWeekdayOfMonthAsCompletedMonthlyBar() {
        assertTrue(QuantPatternAnalysisService.isCompletedHigherPeriod(LocalDate.of(2026, 1, 30), "month"));
        assertFalse(QuantPatternAnalysisService.isCompletedHigherPeriod(LocalDate.of(2026, 1, 29), "month"));
    }

    @Test
    void shouldBuildReadyPatternReviewChecklistWhenAllChecksPass() {
        QuantPatternAnalysisVO result = reviewCandidate();
        result.setSignalState("CONFIRMED");
        result.setRiskRewardRatio(new BigDecimal("1.80"));
        result.setFactorAlignmentStatus("FACTOR_ALIGNED");
        result.setFactorAlignmentNote("日线多因子方向与形态方向同向");
        result.setHigherPeriodStatus("ALIGNED");
        result.getPatternReliability().setReliabilityStatus("TRUSTED");
        result.getPatternReliability().setReliabilityNote("同类历史样本表现达到观察标准");
        result.setHighVolatilityFlag(false);
        result.setLowLiquidityFlag(false);

        QuantPatternAnalysisService.applyReviewChecklist(result);

        assertEquals("READY", result.getReviewConclusion());
        assertEquals(6, result.getReviewChecklist().size());
        assertTrue(result.getReviewChecklist().stream().allMatch(item -> "PASS".equals(item.getStatus())));
    }

    @Test
    void shouldDowngradePatternReviewChecklistWhenHardRiskExists() {
        QuantPatternAnalysisVO result = reviewCandidate();
        result.setSignalState("CONFIRMED");
        result.setRiskRewardRatio(new BigDecimal("0.70"));
        result.setFactorAlignmentStatus("FACTOR_CONFLICT");
        result.setFactorAlignmentNote("日线多因子方向与形态方向冲突");
        result.setHigherPeriodStatus("CONFLICT");
        result.getPatternReliability().setReliabilityStatus("RISKY");
        result.getPatternReliability().setReliabilityNote("同类形态历史硬失效率偏高");
        result.setLowLiquidityFlag(true);

        QuantPatternAnalysisService.applyReviewChecklist(result);

        assertEquals("RISK", result.getReviewConclusion());
        assertTrue(result.getReviewChecklist().stream()
                .anyMatch(item -> "RISK_REWARD".equals(item.getCode()) && "RISK".equals(item.getStatus())));
        assertTrue(result.getReviewChecklist().stream()
                .anyMatch(item -> "HISTORY_SAMPLE".equals(item.getCode()) && "RISK".equals(item.getStatus())));
    }

    private QuantPatternAnalysisVO reviewCandidate() {
        QuantPatternAnalysisVO result = new QuantPatternAnalysisVO();
        result.setStatus("DETECTED");
        result.setPatternType("DOUBLE_BOTTOM");
        result.setPatternName("双底");
        result.setDirection("BULLISH");
        result.setPhase("CONFIRMED");
        return result;
    }

    private void setVolumeWindow(List<QuantDailyQuoteEntity> bars, int center, long volume) {
        for (int index = center - 2; index <= center + 2; index++) bars.get(index).setVolume(volume);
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
