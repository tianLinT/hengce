package net.lab1024.sa.admin.module.business.quant.decision.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantTechnicalChallengerSignalEngineTest {

    @Test
    void shouldBuildContinuousSignalsWithoutProductionScore() {
        QuantDecisionEngine.Metrics metrics = new QuantDecisionEngine.Metrics();
        metrics.setSufficient(true);
        metrics.setClose(new BigDecimal("110"));
        metrics.setMa20(new BigDecimal("100"));
        metrics.setMa60(new BigDecimal("90"));
        metrics.setReturn5(new BigDecimal("-0.03"));
        metrics.setReturn20(new BigDecimal("0.12"));
        metrics.setVolumeRatio(new BigDecimal("1.50"));
        metrics.setAtr14(new BigDecimal("2.20"));
        metrics.setDrawdown20(new BigDecimal("-0.04"));

        Map<String, BigDecimal> signals = new QuantTechnicalChallengerSignalEngine().signals(metrics);

        assertEquals(11, signals.size());
        assertEquals(QuantTechnicalChallengerSignalEngine.baseCodes(),
                new java.util.ArrayList<>(signals.keySet()));
        assertTrue(signals.get(QuantTechnicalChallengerSignalEngine.TREND_DISTANCE).signum() > 0);
        assertEquals(new BigDecimal("-0.1200000000"),
                signals.get(QuantTechnicalChallengerSignalEngine.MEAN_REVERSION_20));
        assertEquals(new BigDecimal("0.1800000000"),
                signals.get(QuantTechnicalChallengerSignalEngine.VOLUME_CONFIRMATION));
        assertEquals(new BigDecimal("-0.0200000000"),
                signals.get(QuantTechnicalChallengerSignalEngine.LOW_VOLATILITY));
        assertEquals(new BigDecimal("0.0300000000"),
                signals.get(QuantTechnicalChallengerSignalEngine.SHORT_REVERSAL_5));
        assertEquals(new BigDecimal("-6.0000000000"),
                signals.get(QuantTechnicalChallengerSignalEngine.RISK_ADJUSTED_REVERSAL_20));
        assertTrue(signals.get(QuantTechnicalChallengerSignalEngine.UPTREND_PULLBACK).signum() > 0);
        assertEquals(new BigDecimal("-0.1600000000"),
                signals.get(QuantTechnicalChallengerSignalEngine.LOW_VOL_REVERSAL_20));
        assertTrue(signals.get(QuantTechnicalChallengerSignalEngine.UPTREND_SHORT_PULLBACK).signum() > 0);
        assertEquals(new BigDecimal("-0.0550000000"),
                signals.get(QuantTechnicalChallengerSignalEngine.BOUNDED_QUALITY_REVERSAL_20));
    }

    @Test
    void shouldReturnNoSignalsWhenTechnicalEvidenceIsInsufficient() {
        QuantDecisionEngine.Metrics metrics = new QuantDecisionEngine.Metrics();
        metrics.setSufficient(false);
        assertTrue(new QuantTechnicalChallengerSignalEngine().signals(metrics).isEmpty());
    }

    @Test
    void shouldKeepDowntrendsInUniverseWithLowPullbackSignal() {
        QuantDecisionEngine.Metrics metrics = new QuantDecisionEngine.Metrics();
        metrics.setSufficient(true);
        metrics.setClose(new BigDecimal("80"));
        metrics.setMa20(new BigDecimal("90"));
        metrics.setMa60(new BigDecimal("100"));
        metrics.setAtr14(new BigDecimal("2"));
        metrics.setReturn5(new BigDecimal("-0.04"));
        metrics.setReturn20(new BigDecimal("-0.12"));
        metrics.setVolumeRatio(BigDecimal.ONE);
        metrics.setDrawdown20(new BigDecimal("-0.15"));

        Map<String, BigDecimal> signals = new QuantTechnicalChallengerSignalEngine().signals(metrics);

        assertEquals(11, signals.size());
        assertTrue(signals.get(QuantTechnicalChallengerSignalEngine.UPTREND_PULLBACK)
                .compareTo(BigDecimal.ONE.negate()) < 0);
        assertTrue(signals.get(QuantTechnicalChallengerSignalEngine.UPTREND_SHORT_PULLBACK)
                .compareTo(BigDecimal.ONE.negate()) < 0);
    }

    @Test
    void shouldBuildCausalPersistentAndQualityScores() {
        QuantTechnicalChallengerSignalEngine engine = new QuantTechnicalChallengerSignalEngine();
        Map<String, Integer> first = baseScores(80, 70, 60, 50);
        Map<String, BigDecimal> state = new java.util.LinkedHashMap<>();

        engine.decorateDerivedScores(first, state);
        assertEquals(80, first.get(QuantTechnicalChallengerSignalEngine.SMOOTHED_LOW_VOL_REVERSAL_20));
        assertEquals(64, first.get(QuantTechnicalChallengerSignalEngine.QUALITY_REVERSAL_20));
        assertEquals(64, first.get(QuantTechnicalChallengerSignalEngine.SMOOTHED_QUALITY_REVERSAL_20));
        assertEquals(70, first.get(QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_QUALITY_CONSENSUS_20));
        assertEquals(70, first.get(QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_QUALITY_STRONG_20));
        assertEquals(70, first.get(QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_BOUNDED_QUALITY_STRONG_20));
        assertEquals(70, first.get(QuantTechnicalChallengerSignalEngine.QUALITY_STRENGTH_70_20));
        assertEquals(70, first.get(QuantTechnicalChallengerSignalEngine.MARKET_REGIME_ADAPTIVE_QUALITY_20));
        assertEquals(-10, first.get(QuantTechnicalChallengerSignalEngine.QUALITY_RESILIENCE_GATE_20));
        assertEquals(56, first.get(QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_DEFENSIVE_QUALITY));
        assertEquals(50, first.get(QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_DEFENSIVE_CONSENSUS));
        assertEquals(75, first.get(QuantTechnicalChallengerSignalEngine.REVERSAL_CORE_BALANCED_20));
        assertEquals(70, first.get(QuantTechnicalChallengerSignalEngine.REVERSAL_CORE_CONSENSUS_20));

        Map<String, Integer> second = baseScores(20, 30, 40, 50);
        engine.decorateDerivedScores(second, state);
        assertEquals(59, second.get(QuantTechnicalChallengerSignalEngine.SMOOTHED_LOW_VOL_REVERSAL_20));
        assertEquals(36, second.get(QuantTechnicalChallengerSignalEngine.QUALITY_REVERSAL_20));
        assertEquals(54, second.get(QuantTechnicalChallengerSignalEngine.SMOOTHED_QUALITY_REVERSAL_20));
        assertEquals(-30, second.get(QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_QUALITY_CONSENSUS_20));
        assertEquals(-40, second.get(QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_QUALITY_STRONG_20));
        assertEquals(-40, second.get(QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_BOUNDED_QUALITY_STRONG_20));
        assertEquals(-50, second.get(QuantTechnicalChallengerSignalEngine.QUALITY_STRENGTH_70_20));
        assertEquals(20, second.get(QuantTechnicalChallengerSignalEngine.MARKET_REGIME_ADAPTIVE_QUALITY_20));
        assertEquals(-40, second.get(QuantTechnicalChallengerSignalEngine.QUALITY_RESILIENCE_GATE_20));
        assertEquals(44, second.get(QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_DEFENSIVE_QUALITY));
        assertEquals(40, second.get(QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_DEFENSIVE_CONSENSUS));
        assertEquals(25, second.get(QuantTechnicalChallengerSignalEngine.REVERSAL_CORE_BALANCED_20));
        assertEquals(20, second.get(QuantTechnicalChallengerSignalEngine.REVERSAL_CORE_CONSENSUS_20));
    }

    private Map<String, Integer> baseScores(int lowVolReversal, int meanReversion,
                                             int lowVolatility, int resilience) {
        Map<String, Integer> scores = new java.util.LinkedHashMap<>();
        scores.put(QuantTechnicalChallengerSignalEngine.LOW_VOL_REVERSAL_20, lowVolReversal);
        scores.put(QuantTechnicalChallengerSignalEngine.MEAN_REVERSION_20, meanReversion);
        scores.put(QuantTechnicalChallengerSignalEngine.LOW_VOLATILITY, lowVolatility);
        scores.put(QuantTechnicalChallengerSignalEngine.DRAWDOWN_RESILIENCE, resilience);
        scores.put(QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_LOW_VOL_REVERSAL_20, lowVolReversal);
        scores.put(QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_QUALITY_REVERSAL_20, meanReversion);
        scores.put(QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_BOUNDED_QUALITY_20, lowVolReversal);
        scores.put(QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_RISK_COMPONENT, lowVolatility);
        scores.put(QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_FUNDAMENTAL_COMPONENT, resilience);
        return scores;
    }
}
