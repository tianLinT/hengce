package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.form.FactorLayerValidationForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantTechnicalChallengerValidationEngineTest {

    @Test
    void shouldRequireEveryWindowAndEveryHoldoutHorizon() {
        FactorLayerValidationForm form = form();
        Map<Integer, List<QuantTechnicalChallengerValidationEngine.Observation>> horizons = new LinkedHashMap<>();
        for (Integer horizon : Arrays.asList(5, 10, 20)) horizons.put(horizon, observations(900, true));

        FactorLayerValidationResultVO.TechnicalChallengerValidationVO result =
                new QuantTechnicalChallengerValidationEngine().evaluate(horizons, 5, form, 20, true, null);

        assertEquals("READY_FOR_FORWARD", result.getConclusion());
        assertEquals(result.getCompletedWindowCount(), result.getQualifiedWindowCount());
        assertEquals(QuantTechnicalChallengerSignalEngine.LOW_VOLATILITY, result.getSelectedCandidateCode());
        assertEquals(23, result.getCandidateCount());
        assertEquals(23, result.getEvaluatedCandidateCount());
        assertEquals(new BigDecimal("100.00"), result.getMinimumCandidateCoveragePct());
        assertTrue(result.getWindows().stream().allMatch(item -> item.getHorizonResults().size() == 3));
        assertTrue(result.getWindows().stream().allMatch(item -> Boolean.TRUE.equals(item.getSelectedTrainingQualified())));
        assertTrue(result.getWindows().stream().allMatch(item -> item.getTrainingQualifiedCandidateCount() >= 1));
        assertTrue(result.getWindows().stream().allMatch(item -> item.getTrainingCandidateAudits().size() == 23));
        assertTrue(result.getFixedHoldout().getQualified());
        assertTrue(result.getFixedHoldout().getSelectedDevelopmentQualified());
        assertTrue(result.getFixedHoldout().getDevelopmentQualifiedCandidateCount() >= 1);
        assertEquals(23, result.getFixedHoldout().getDevelopmentCandidateAudits().size());
        assertEquals(3, result.getFixedHoldout().getHorizonResults().size());
        assertEquals(3, result.getFixedHoldout().getMarketRegimeResults().size());
        assertTrue(result.getFixedHoldout().getHorizonResults().stream().allMatch(item -> item.getQualified()));
        assertTrue(result.getResearchOnly());
        assertFalse(result.getProductionScoreChanged());
    }

    @Test
    void shouldFreezeBeforeSelectingWhenDataGateFails() {
        FactorLayerValidationResultVO.TechnicalChallengerValidationVO result =
                new QuantTechnicalChallengerValidationEngine().evaluate(
                        new LinkedHashMap<>(), 5, form(), 20, false, "覆盖不足");

        assertEquals("FROZEN", result.getConclusion());
        assertTrue(result.getNote().contains("覆盖不足"));
        assertTrue(result.getWindows().isEmpty());
    }

    @Test
    void shouldRejectNegativeOutOfSampleEvidence() {
        FactorLayerValidationForm form = form();
        Map<Integer, List<QuantTechnicalChallengerValidationEngine.Observation>> horizons = new LinkedHashMap<>();
        for (Integer horizon : Arrays.asList(5, 10, 20)) horizons.put(horizon, observations(900, false));

        FactorLayerValidationResultVO.TechnicalChallengerValidationVO result =
                new QuantTechnicalChallengerValidationEngine().evaluate(horizons, 5, form, 20, true, null);

        assertEquals("UNSTABLE", result.getConclusion());
        assertFalse(result.getFixedHoldout().getQualified());
    }

    @Test
    void shouldStopWhenConfiguredCandidateWasNotDecorated() {
        FactorLayerValidationForm form = form();
        Map<Integer, List<QuantTechnicalChallengerValidationEngine.Observation>> horizons = new LinkedHashMap<>();
        for (Integer horizon : Arrays.asList(5, 10, 20)) {
            List<QuantTechnicalChallengerValidationEngine.Observation> values = observations(900, true);
            values.forEach(item -> item.challengerScores.remove(
                    QuantTechnicalChallengerSignalEngine.SHORT_REVERSAL_5));
            horizons.put(horizon, values);
        }

        FactorLayerValidationResultVO.TechnicalChallengerValidationVO result =
                new QuantTechnicalChallengerValidationEngine().evaluate(horizons, 5, form, 20, true, null);

        assertEquals("INVALID_CANDIDATE_DATA", result.getConclusion());
        assertEquals(22, result.getEvaluatedCandidateCount());
        assertEquals(new BigDecimal("0.00"), result.getMinimumCandidateCoveragePct());
        assertTrue(result.getUnavailableCandidateNames().contains("5日短期反转"));
        assertTrue(result.getWindows().isEmpty());
    }

    @Test
    void shouldProtectRegimeAdaptiveScoreFromWeakRegimeSignals() {
        int bullWeakTrend = QuantTechnicalChallengerValidationEngine.marketRegimeAdaptiveScore(75, 30, "BULL");
        int bullConfirmedTrend = QuantTechnicalChallengerValidationEngine.marketRegimeAdaptiveScore(75, 70, "BULL");
        int bearWeakQuality = QuantTechnicalChallengerValidationEngine.marketRegimeAdaptiveScore(40, 70, "BEAR");
        int bearStrongQuality = QuantTechnicalChallengerValidationEngine.marketRegimeAdaptiveScore(70, 70, "BEAR");

        assertTrue(bullWeakTrend < bullConfirmedTrend);
        assertTrue(bearWeakQuality < bearStrongQuality);
    }

    @Test
    void shouldSelectAgainstWorstTrainingHorizonInsteadOfPrimaryOnly() {
        Map<Integer, List<QuantTechnicalChallengerValidationEngine.Observation>> horizons = new LinkedHashMap<>();
        for (Integer horizon : Arrays.asList(5, 10, 20)) {
            List<QuantTechnicalChallengerValidationEngine.Observation> values = observations(900, true);
            for (QuantTechnicalChallengerValidationEngine.Observation item : values) {
                int preferred = item.securityId.intValue() * 3;
                int noisyPositive = preferred + (item.securityId % 2 == 0 ? 20 : -20);
                item.challengerScores.put(QuantTechnicalChallengerSignalEngine.MEAN_REVERSION_20,
                        horizon == 5 ? noisyPositive : preferred);
                item.challengerScores.put(QuantTechnicalChallengerSignalEngine.LOW_VOLATILITY,
                        horizon == 5 ? preferred : 100 - preferred);
            }
            horizons.put(horizon, values);
        }

        FactorLayerValidationResultVO.TechnicalChallengerValidationVO result =
                new QuantTechnicalChallengerValidationEngine().evaluate(horizons, 5, form(), 20, true, null);

        assertEquals(QuantTechnicalChallengerSignalEngine.MEAN_REVERSION_20,
                result.getSelectedCandidateCode());
        assertTrue(result.getWindows().stream().allMatch(item ->
                QuantTechnicalChallengerSignalEngine.MEAN_REVERSION_20.equals(item.getSelectedCandidateCode())));
    }

    private FactorLayerValidationForm form() {
        FactorLayerValidationForm form = new FactorLayerValidationForm();
        form.setWalkForwardEnabled(true);
        form.setWalkForwardTrainingDays(504);
        form.setWalkForwardValidationDays(63);
        form.setWalkForwardStepDays(21);
        form.setWalkForwardMaxWindows(12);
        form.setLayerCount(5);
        form.setRoundTripCostRate(new BigDecimal("0.003"));
        return form;
    }

    private List<QuantTechnicalChallengerValidationEngine.Observation> observations(int days, boolean positive) {
        List<QuantTechnicalChallengerValidationEngine.Observation> result = new ArrayList<>();
        LocalDate start = LocalDate.of(2022, 1, 3);
        for (int day = 0; day < days; day++) {
            String regime = day % 3 == 0 ? "BULL" : day % 3 == 1 ? "SIDEWAYS" : "BEAR";
            for (int security = 0; security < 30; security++) {
                int preferredScore = security * 3;
                Map<String, Integer> scores = new LinkedHashMap<>();
                int alternativeScore = positive ? 100 - preferredScore : preferredScore;
                scores.put(QuantTechnicalChallengerSignalEngine.TREND_DISTANCE, alternativeScore);
                scores.put(QuantTechnicalChallengerSignalEngine.MEAN_REVERSION_20, positive ? 50 : preferredScore);
                scores.put(QuantTechnicalChallengerSignalEngine.VOLUME_CONFIRMATION, alternativeScore);
                scores.put(QuantTechnicalChallengerSignalEngine.LOW_VOLATILITY, preferredScore);
                scores.put(QuantTechnicalChallengerSignalEngine.DRAWDOWN_RESILIENCE, alternativeScore);
                scores.put(QuantTechnicalChallengerSignalEngine.SHORT_REVERSAL_5, alternativeScore);
                scores.put(QuantTechnicalChallengerSignalEngine.RISK_ADJUSTED_REVERSAL_20, alternativeScore);
                scores.put(QuantTechnicalChallengerSignalEngine.UPTREND_PULLBACK, alternativeScore);
                scores.put(QuantTechnicalChallengerSignalEngine.LOW_VOL_REVERSAL_20, alternativeScore);
                scores.put(QuantTechnicalChallengerSignalEngine.UPTREND_SHORT_PULLBACK, alternativeScore);
                scores.put(QuantTechnicalChallengerSignalEngine.SMOOTHED_LOW_VOL_REVERSAL_20, alternativeScore);
                scores.put(QuantTechnicalChallengerSignalEngine.QUALITY_REVERSAL_20, alternativeScore);
                scores.put(QuantTechnicalChallengerSignalEngine.SMOOTHED_QUALITY_REVERSAL_20, alternativeScore);
                scores.put(QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_LOW_VOL_REVERSAL_20, alternativeScore);
                scores.put(QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_QUALITY_REVERSAL_20, alternativeScore);
                scores.put(QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_QUALITY_CONSENSUS_20, alternativeScore);
                scores.put(QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_QUALITY_STRONG_20, alternativeScore);
                scores.put(QuantTechnicalChallengerSignalEngine.BOUNDED_QUALITY_REVERSAL_20, alternativeScore);
                scores.put(QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_BOUNDED_QUALITY_20, alternativeScore);
                scores.put(QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_BOUNDED_QUALITY_STRONG_20,
                        alternativeScore);
                scores.put(QuantTechnicalChallengerSignalEngine.QUALITY_STRENGTH_70_20, alternativeScore);
                scores.put(QuantTechnicalChallengerSignalEngine.MARKET_REGIME_ADAPTIVE_QUALITY_20,
                        alternativeScore);
                scores.put(QuantTechnicalChallengerSignalEngine.QUALITY_RESILIENCE_GATE_20,
                        alternativeScore);
                BigDecimal relativeReturn = BigDecimal.valueOf((positive ? preferredScore : -preferredScore) / 5000D);
                result.add(new QuantTechnicalChallengerValidationEngine.Observation(
                        start.plusDays(day), (long) security, "行业" + security % 10, true,
                        scores, regime, relativeReturn, relativeReturn, relativeReturn, relativeReturn));
            }
        }
        return result;
    }
}
