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
        return metric;
    }
}
