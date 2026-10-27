package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantFinancialMetricEntity;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantFinancialMetricService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class QuantDecisionEngineTest {

    private final QuantDecisionEngine engine = new QuantDecisionEngine();

    @Test
    void shouldScoreCompleteUptrend() {
        QuantDecisionEngine.Metrics metrics = engine.evaluate(uptrendQuotes(80), 79, defaultConfig());

        assertTrue(metrics.isSufficient());
        assertTrue(metrics.getScore() >= 75);
        assertEquals(5, metrics.getFactors().size());
        assertEquals(100, metrics.getFactors().stream().mapToInt(item -> item.getMaxScore()).sum());
    }

    @Test
    void shouldExposeIndependentTechnicalScoresWhenProductionWeightIsZero() {
        QuantFactorConfigEntity config = defaultConfig();
        config.setTrendWeight(45);
        config.setVolumeWeight(0);

        QuantDecisionEngine.Metrics metrics = engine.evaluate(uptrendQuotes(80), 79, config);

        assertTrue(metrics.isSufficient());
        assertTrue(metrics.getRawFactorScores().containsKey("VOLUME"));
        assertEquals(15, metrics.getRawFactorMaxScores().get("VOLUME").intValue());
        assertTrue(metrics.getFactors().stream().anyMatch(item -> "VOLUME".equals(item.getFactorCode())
                && item.getScore() == 0 && item.getMaxScore() == 0));
    }

    @Test
    void changingProductionWeightsMustNotChangeIndependentTechnicalScores() {
        QuantFactorConfigEntity firstConfig = defaultConfig();
        QuantFactorConfigEntity secondConfig = defaultConfig();
        secondConfig.setTrendWeight(0);
        secondConfig.setMomentumWeight(5);
        secondConfig.setVolumeWeight(5);
        secondConfig.setRiskWeight(75);
        secondConfig.setStabilityWeight(15);

        QuantDecisionEngine.Metrics first = engine.evaluate(uptrendQuotes(80), 79, firstConfig);
        QuantDecisionEngine.Metrics second = engine.evaluate(uptrendQuotes(80), 79, secondConfig);

        assertEquals(first.getRawFactorScores(), second.getRawFactorScores());
        assertEquals(first.getRawFactorMaxScores(), second.getRawFactorMaxScores());
        assertEquals(0, second.getFactors().stream()
                .filter(item -> "TREND".equals(item.getFactorCode()))
                .findFirst().orElseThrow(AssertionError::new).getMaxScore().intValue());
        assertEquals(second.getScore(), second.getFactors().stream().mapToInt(item -> item.getScore()).sum());
    }

    @Test
    void evaluationAtIndexShouldIgnoreFutureQuotes() {
        List<QuantDailyQuoteEntity> quotes = uptrendQuotes(80);
        int originalScore = engine.evaluate(quotes, 60, defaultConfig()).getScore();
        for (int i = 61; i < quotes.size(); i++) {
            quotes.get(i).setClosePrice(BigDecimal.ONE);
            quotes.get(i).setHighPrice(BigDecimal.ONE);
            quotes.get(i).setLowPrice(BigDecimal.ONE);
            quotes.get(i).setVolume(1L);
        }

        assertEquals(originalScore, engine.evaluate(quotes, 60, defaultConfig()).getScore());
    }

    @Test
    void shouldRejectOutOfOrderOrDuplicateQuoteDates() {
        List<QuantDailyQuoteEntity> outOfOrder = uptrendQuotes(80);
        QuantDailyQuoteEntity first = outOfOrder.get(70);
        outOfOrder.set(70, outOfOrder.get(71));
        outOfOrder.set(71, first);
        assertFalse(engine.evaluate(outOfOrder, 79, defaultConfig()).isSufficient());

        List<QuantDailyQuoteEntity> duplicateDate = uptrendQuotes(80);
        duplicateDate.get(71).setTradeDate(duplicateDate.get(70).getTradeDate());
        assertFalse(engine.evaluate(duplicateDate, 79, defaultConfig()).isSufficient());
    }

    @Test
    void shouldRejectMissingRiskEvidenceInsteadOfAwardingLowRiskScore() {
        List<QuantDailyQuoteEntity> quotes = uptrendQuotes(80);
        quotes.get(79).setHighPrice(null);

        QuantDecisionEngine.Metrics metrics = engine.evaluate(quotes, 79, defaultConfig());

        assertFalse(metrics.isSufficient());
        assertEquals(0, metrics.getScore());
        assertTrue(metrics.getFactors().isEmpty());
    }

    @Test
    void shouldRejectSuspendedOrInvalidLatestQuote() {
        List<QuantDailyQuoteEntity> suspended = uptrendQuotes(80);
        suspended.get(79).setVolume(0L);
        assertFalse(engine.evaluate(suspended, 79, defaultConfig()).isSufficient());

        List<QuantDailyQuoteEntity> invalid = uptrendQuotes(80);
        invalid.get(79).setLowPrice(invalid.get(79).getHighPrice().add(BigDecimal.ONE));
        assertFalse(engine.evaluate(invalid, 79, defaultConfig()).isSufficient());
    }

    @Test
    void shouldRejectInvalidEvidenceInsideIndicatorLookbackWindows() {
        List<QuantDailyQuoteEntity> invalidClose = uptrendQuotes(80);
        invalidClose.get(25).setClosePrice(BigDecimal.ZERO);
        assertFalse(engine.evaluate(invalidClose, 79, defaultConfig()).isSufficient());

        List<QuantDailyQuoteEntity> invalidVolume = uptrendQuotes(80);
        invalidVolume.get(65).setVolume(-1L);
        assertFalse(engine.evaluate(invalidVolume, 79, defaultConfig()).isSufficient());

        List<QuantDailyQuoteEntity> invalidRange = uptrendQuotes(80);
        invalidRange.get(70).setLowPrice(invalidRange.get(70).getHighPrice().add(BigDecimal.ONE));
        assertFalse(engine.evaluate(invalidRange, 79, defaultConfig()).isSufficient());

        List<QuantDailyQuoteEntity> invalidDrawdownRange = uptrendQuotes(80);
        invalidDrawdownRange.get(61).setHighPrice(null);
        assertFalse(engine.evaluate(invalidDrawdownRange, 79, defaultConfig()).isSufficient());

        List<QuantDailyQuoteEntity> missingQuote = uptrendQuotes(80);
        missingQuote.set(30, null);
        assertFalse(engine.evaluate(missingQuote, 79, defaultConfig()).isSufficient());
    }

    @Test
    void momentumRsiBandsMustNotReverseAtOversoldBoundary() {
        int belowThirty = ReflectionTestUtils.invokeMethod(engine, "momentumScore",
                new BigDecimal("29.99"), new BigDecimal("-0.06"));
        int thirty = ReflectionTestUtils.invokeMethod(engine, "momentumScore",
                new BigDecimal("30.00"), new BigDecimal("-0.06"));
        int forty = ReflectionTestUtils.invokeMethod(engine, "momentumScore",
                new BigDecimal("40.00"), new BigDecimal("-0.06"));

        assertEquals(2, belowThirty);
        assertEquals(4, thirty);
        assertEquals(7, forty);
        assertTrue(belowThirty <= thirty && thirty <= forty);
    }

    @Test
    void mildFivePercentDeclineMustUseSameMomentumBandAtBoundary() {
        int justAboveBoundary = ReflectionTestUtils.invokeMethod(engine, "momentumScore",
                new BigDecimal("50"), new BigDecimal("-0.0499"));
        int exactBoundary = ReflectionTestUtils.invokeMethod(engine, "momentumScore",
                new BigDecimal("50"), new BigDecimal("-0.05"));

        assertEquals(justAboveBoundary, exactBoundary);
    }

    @Test
    void expandingVolumeMustRewardRisingPriceAndPenalizeSelloff() {
        int rising = ReflectionTestUtils.invokeMethod(engine, "volumeScore",
                new BigDecimal("1.50"), new BigDecimal("0.08"));
        int falling = ReflectionTestUtils.invokeMethod(engine, "volumeScore",
                new BigDecimal("1.50"), new BigDecimal("-0.08"));
        int panic = ReflectionTestUtils.invokeMethod(engine, "volumeScore",
                new BigDecimal("2.50"), new BigDecimal("-0.08"));

        assertEquals(15, rising);
        assertEquals(3, falling);
        assertEquals(1, panic);
    }

    @Test
    void shouldAddVisibleFinancialReportToSixFactorScore() {
        QuantDecisionEngine financialEngine = new QuantDecisionEngine();
        QuantFinancialMetricService metricService = mock(QuantFinancialMetricService.class);
        ReflectionTestUtils.setField(financialEngine, "financialMetricService", metricService);
        List<QuantDailyQuoteEntity> quotes = uptrendQuotes(80);
        quotes.forEach(item -> item.setSecurityId(1L));
        QuantFinancialMetricEntity metric = financialMetric();
        when(metricService.findLatestAvailable(1L, quotes.get(79).getTradeDate())).thenReturn(metric);

        QuantDecisionEngine.Metrics metrics = financialEngine.evaluate(quotes, 79, fundamentalConfig(), "STOCK");

        assertTrue(metrics.isFundamentalAvailable());
        assertEquals(6, metrics.getFactors().size());
        assertEquals(100, metrics.getFactors().stream().mapToInt(item -> item.getMaxScore()).sum());
        assertTrue(metrics.getRawFactorScores().containsKey("FUNDAMENTAL"));
        assertEquals(100, metrics.getRawFactorMaxScores().get("FUNDAMENTAL").intValue());
        assertTrue(metrics.getFactors().stream().anyMatch(item -> "FUNDAMENTAL".equals(item.getFactorCode()) && item.getScore() > 0));
    }

    @Test
    void shouldRedistributeFundamentalWeightWhenReportIsUnavailable() {
        QuantDecisionEngine financialEngine = new QuantDecisionEngine();
        QuantFinancialMetricService metricService = mock(QuantFinancialMetricService.class);
        ReflectionTestUtils.setField(financialEngine, "financialMetricService", metricService);
        List<QuantDailyQuoteEntity> quotes = uptrendQuotes(80);
        quotes.forEach(item -> item.setSecurityId(1L));

        QuantDecisionEngine.Metrics metrics = financialEngine.evaluate(quotes, 79, fundamentalConfig(), "STOCK");

        assertEquals(6, metrics.getFactors().size());
        assertEquals(100, metrics.getFactors().stream().mapToInt(item -> item.getMaxScore()).sum());
        assertTrue(metrics.getFactors().stream().anyMatch(item -> "FUNDAMENTAL".equals(item.getFactorCode()) && item.getMaxScore() == 0));
    }

    @Test
    void actionShouldDependOnCurrentHolding() {
        QuantDecisionService service = new QuantDecisionService();

        assertEquals("BUY", service.resolveAction(80, false, BigDecimal.ZERO, BigDecimal.TEN));
        assertEquals("ADD", service.resolveAction(80, true, new BigDecimal("5"), BigDecimal.TEN));
        assertEquals("HOLD", service.resolveAction(80, true, BigDecimal.TEN, BigDecimal.TEN));
        assertEquals("REDUCE", service.resolveAction(50, true, new BigDecimal("5"), BigDecimal.TEN));
        assertEquals("SELL", service.resolveAction(30, true, new BigDecimal("5"), BigDecimal.TEN));
        assertEquals("WAIT", service.resolveAction(60, false, BigDecimal.ZERO, BigDecimal.TEN));
    }

    private List<QuantDailyQuoteEntity> uptrendQuotes(int size) {
        List<QuantDailyQuoteEntity> result = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            BigDecimal close = BigDecimal.TEN.add(BigDecimal.valueOf(i).multiply(new BigDecimal("0.10")));
            QuantDailyQuoteEntity quote = new QuantDailyQuoteEntity();
            quote.setTradeDate(LocalDate.of(2025, 1, 1).plusDays(i));
            quote.setOpenPrice(close.subtract(new BigDecimal("0.05")));
            quote.setHighPrice(close.add(new BigDecimal("0.20")));
            quote.setLowPrice(close.subtract(new BigDecimal("0.20")));
            quote.setClosePrice(close);
            quote.setVolume(100000L + i * 1000L);
            result.add(quote);
        }
        return result;
    }

    private QuantFactorConfigEntity defaultConfig() {
        QuantFactorConfigEntity config = new QuantFactorConfigEntity();
        config.setTrendWeight(30);
        config.setMomentumWeight(20);
        config.setVolumeWeight(15);
        config.setRiskWeight(20);
        config.setStabilityWeight(15);
        return config;
    }

    private QuantFactorConfigEntity fundamentalConfig() {
        QuantFactorConfigEntity config = new QuantFactorConfigEntity();
        config.setTrendWeight(24);
        config.setMomentumWeight(16);
        config.setVolumeWeight(12);
        config.setRiskWeight(16);
        config.setStabilityWeight(12);
        config.setFundamentalWeight(20);
        return config;
    }

    private QuantFinancialMetricEntity financialMetric() {
        QuantFinancialMetricEntity metric = new QuantFinancialMetricEntity();
        metric.setReportDate(LocalDate.of(2024, 12, 31));
        metric.setDisclosureDate(LocalDate.of(2025, 2, 20));
        metric.setIndustryName("制造业");
        metric.setRoePct(new BigDecimal("18"));
        metric.setRevenueGrowthPct(new BigDecimal("20"));
        metric.setNetProfitGrowthPct(new BigDecimal("25"));
        metric.setOperatingCashRevenueRatio(new BigDecimal("0.90"));
        return metric;
    }
}
