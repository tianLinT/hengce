package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.form.FactorLayerValidationForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchChampionForwardResultVO;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantTechnicalChallengerValidationEngineTest {

    @Test
    void frozenPortfolioScoreMustUseSameAdaptiveCandidateRuleAsValidation() {
        QuantTechnicalChallengerValidationEngine engine = new QuantTechnicalChallengerValidationEngine();
        Map<String, Integer> scores = new LinkedHashMap<>();
        scores.put(QuantTechnicalChallengerSignalEngine.MARKET_REGIME_ADAPTIVE_QUALITY_20, 80);
        scores.put(QuantTechnicalChallengerSignalEngine.TREND_DISTANCE, 20);
        scores.put(QuantTechnicalChallengerSignalEngine.REVERSAL_CORE_CONSENSUS_20, 80);

        assertEquals(29, engine.candidateScore(scores, "BULL",
                QuantTechnicalChallengerSignalEngine.MARKET_REGIME_ADAPTIVE_QUALITY_20));
        assertEquals(80, engine.candidateScore(scores, "BULL",
                QuantTechnicalChallengerSignalEngine.REVERSAL_CORE_CONSENSUS_20));
    }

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
        assertEquals(27, result.getCandidateCount());
        assertEquals(27, result.getEvaluatedCandidateCount());
        assertEquals(81, result.getPortfolioConfigurationCount());
        assertEquals(81, result.getEvaluatedPortfolioConfigurationCount());
        assertEquals(new BigDecimal("100.00"), result.getMinimumCandidateCoveragePct());
        assertEquals(Integer.valueOf(10), result.getSelectedTopKCount());
        assertEquals(Integer.valueOf(2), result.getSelectedTopKIndustryCap());
        assertNotNull(result.getSelectedConfidenceGateCode());
        assertTrue(result.getSelectedConfidenceRetainedDatePct().compareTo(new BigDecimal("50")) >= 0);
        assertTrue(result.getWindows().stream().allMatch(item -> item.getHorizonResults().size() == 3));
        assertTrue(result.getWindows().stream().allMatch(item -> Boolean.TRUE.equals(item.getSelectedTrainingQualified())));
        assertTrue(result.getWindows().stream().allMatch(item -> Boolean.TRUE.equals(item.getSelectedTrainingStabilityQualified())));
        assertTrue(result.getWindows().stream().allMatch(item -> item.getSelectedTrainingQualifiedStabilitySliceCount() == 3));
        assertTrue(result.getWindows().stream().allMatch(item -> item.getSelectedTrainingStabilityQualifiedHorizonCount() == 9));
        assertTrue(result.getWindows().stream().allMatch(item -> item.getSelectedTrainingStabilitySlices().size() == 3));
        assertTrue(result.getWindows().stream().flatMap(item -> item.getSelectedTrainingStabilitySlices().stream())
                .allMatch(item -> item.getHorizonResults().size() == 3));
        assertTrue(result.getWindows().stream().allMatch(item -> item.getTrainingQualifiedCandidateCount() >= 1));
        assertTrue(result.getWindows().stream().allMatch(item -> item.getTrainingCandidateAudits().size() == 81));
        assertTrue(result.getWindows().stream().allMatch(item -> item.getConfidenceGateAudits().size() == 3));
        assertTrue(result.getWindows().stream().flatMap(item -> item.getConfidenceGateAudits().stream())
                .allMatch(item -> item.getRetainedDateCount() <= item.getAvailableDateCount()));
        assertTrue(result.getWindows().stream().flatMap(item -> item.getTrainingCandidateAudits().stream())
                .allMatch(item -> item.getHorizonResults().isEmpty()));
        assertTrue(result.getFixedHoldout().getQualified());
        assertTrue(result.getFixedHoldout().getSelectedDevelopmentQualified());
        assertTrue(result.getFixedHoldout().getSelectedDevelopmentStabilityQualified());
        assertEquals(3, result.getFixedHoldout().getSelectedDevelopmentQualifiedStabilitySliceCount());
        assertEquals(9, result.getFixedHoldout().getSelectedDevelopmentStabilityQualifiedHorizonCount());
        assertTrue(result.getFixedHoldout().getDevelopmentQualifiedCandidateCount() >= 1);
        assertEquals(81, result.getFixedHoldout().getDevelopmentCandidateAudits().size());
        assertEquals(3, result.getFixedHoldout().getConfidenceGateAudits().size());
        assertTrue(result.getFixedHoldout().getConfidenceGateAudits().stream()
                .anyMatch(item -> "ALL_DATES".equals(item.getGateCode())
                        && new BigDecimal("100").compareTo(item.getTargetRetainedDatePct()) == 0));
        assertTrue(result.getFixedHoldout().getConfidenceGateAudits().stream()
                .anyMatch(item -> "TOP_75_CONFIDENCE".equals(item.getGateCode())
                        && item.getConfidenceThreshold() != null));
        assertTrue(result.getFixedHoldout().getConfidenceGateAudits().stream()
                .anyMatch(item -> "TOP_50_CONFIDENCE".equals(item.getGateCode())
                        && item.getConfidenceThreshold() != null));
        assertEquals(3, result.getFixedHoldout().getDevelopmentCandidateAudits().stream()
                .filter(item -> QuantTechnicalChallengerSignalEngine.LOW_VOLATILITY.equals(item.getCandidateCode()))
                .count());
        assertTrue(result.getFixedHoldout().getDevelopmentCandidateAudits().stream()
                .allMatch(item -> Arrays.asList(10, 20, 30).contains(item.getTopKCount())));
        assertTrue(result.getFixedHoldout().getDevelopmentCandidateAudits().stream()
                .allMatch(item -> item.getHorizonResults().size() == 3));
        assertTrue(result.getFixedHoldout().getDevelopmentCandidateAudits().stream()
                .flatMap(item -> item.getHorizonResults().stream())
                .allMatch(item -> "TRAINING_HORIZON".equals(item.getDimensionType())));
        assertTrue(result.getFixedHoldout().getDevelopmentCandidateAudits().stream()
                .allMatch(item -> item.getStabilitySlices().size() == 3));
        assertTrue(result.getFixedHoldout().getDevelopmentCandidateAudits().stream()
                .flatMap(item -> item.getStabilitySlices().stream())
                .flatMap(item -> item.getHorizonResults().stream())
                .allMatch(item -> "TRAINING_STABILITY_HORIZON".equals(item.getDimensionType())));
        assertEquals(3, result.getFixedHoldout().getHorizonResults().size());
        assertEquals(3, result.getFixedHoldout().getMarketRegimeResults().size());
        assertTrue(result.getFixedHoldout().getHorizonResults().stream().allMatch(item -> item.getQualified()));
        assertNotNull(result.getPartitionAudit());
        assertEquals("BOUND", result.getPartitionAudit().getStatus());
        assertTrue(result.getPartitionAudit().getHoldoutExcludedFromSelection());
        assertEquals(Integer.valueOf(126), result.getPartitionAudit().getFixedHoldoutTradingDays());
        assertNotNull(result.getFixedHoldoutComparison());
        assertEquals("AVAILABLE", result.getFixedHoldoutComparison().getStatus());
        assertTrue(result.getFixedHoldoutComparison().getComparableDateCount() > 0);
        assertNotNull(result.getFixedHoldoutComparison().getAverageTopKOverlapPct());
        assertNotNull(result.getFixedHoldoutComparison().getAverageRankCorrelation());
        assertNotNull(result.getFixedHoldoutComparison().getAverageIndustryDistributionDistancePct());
        assertEquals(3, result.getFixedHoldoutComparison().getHorizonResults().size());
        assertTrue(result.getFixedHoldoutComparison().getHorizonResults().stream()
                .allMatch(item -> "AVAILABLE".equals(item.getStatus())
                        && item.getComparableDateCount() > 0
                        && item.getChampionNetTopKReturnPct() != null
                        && item.getChallengerNetTopKReturnPct() != null
                        && item.getNetTopKReturnDifferencePct() != null
                        && item.getChampionTurnoverPct() != null
                        && item.getChallengerTurnoverPct() != null
                        && item.getChampionMaxDrawdownPct() != null
                        && item.getChallengerMaxDrawdownPct() != null
                        && item.getChampionIndustryConcentrationPct() != null
                        && item.getChallengerIndustryConcentrationPct() != null));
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
        assertEquals(26, result.getEvaluatedCandidateCount());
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

    @Test
    void shouldRejectCandidateThatOnlyPassesAfterAveragingUnstableTrainingSlices() {
        Map<Integer, List<QuantTechnicalChallengerValidationEngine.Observation>> horizons = new LinkedHashMap<>();
        for (Integer horizon : Arrays.asList(5, 10, 20)) {
            List<QuantTechnicalChallengerValidationEngine.Observation> values = new ArrayList<>();
            for (QuantTechnicalChallengerValidationEngine.Observation item : observations(900, true)) {
                Map<String, Integer> scores = new LinkedHashMap<>(item.challengerScores);
                int preferred = item.securityId.intValue() * 3;
                int day = (int) java.time.temporal.ChronoUnit.DAYS.between(
                        LocalDate.of(2022, 1, 3), item.scoreDate);
                scores.put(QuantTechnicalChallengerSignalEngine.LOW_VOLATILITY,
                        day < 251 ? 100 - preferred : preferred);
                BigDecimal amplified = item.relativeReturn.multiply(new BigDecimal("4"));
                values.add(new QuantTechnicalChallengerValidationEngine.Observation(
                        item.scoreDate, item.securityId, item.industryName,
                        item.industryDiversificationEnabled, scores, item.marketRegime,
                        amplified, amplified, amplified, amplified));
            }
            horizons.put(horizon, values);
        }

        FactorLayerValidationResultVO.TechnicalChallengerValidationVO result =
                new QuantTechnicalChallengerValidationEngine().evaluate(horizons, 5, form(), 20, true, null);
        FactorLayerValidationResultVO.TechnicalChallengerCandidateAuditVO audit =
                result.getFixedHoldout().getDevelopmentCandidateAudits().stream()
                        .filter(item -> QuantTechnicalChallengerSignalEngine.LOW_VOLATILITY
                                .equals(item.getCandidateCode()))
                        .findFirst().orElseThrow(AssertionError::new);

        assertTrue(audit.getFullRangeQualified());
        assertFalse(audit.getStabilityQualified());
        assertEquals(2, audit.getQualifiedStabilitySliceCount());
        assertEquals(6, audit.getStabilityQualifiedHorizonCount());
        assertEquals(3, audit.getStabilitySlices().size());
        assertFalse(audit.getStabilitySlices().get(0).getQualified());
        assertTrue(audit.getStabilitySlices().get(1).getQualified());
        assertTrue(audit.getStabilitySlices().get(2).getQualified());
        assertEquals(3, audit.getStabilitySlices().get(0).getHorizonResults().size());
        assertFalse(audit.getFullyQualified());
    }

    @Test
    void shouldEvaluateOnlyDatesAfterFrozenBaseline() {
        Map<Integer, List<QuantTechnicalChallengerValidationEngine.Observation>> horizons = new LinkedHashMap<>();
        for (Integer horizon : Arrays.asList(5, 10, 20)) horizons.put(horizon, observations(900, true));

        ResearchChampionForwardResultVO result = new QuantTechnicalChallengerValidationEngine()
                .evaluateFrozenForward(horizons, 5, form(), LocalDate.of(2022, 1, 3).plusDays(799),
                        QuantTechnicalChallengerSignalEngine.LOW_VOLATILITY, 20, 4,
                        "ALL_DATES", "全部日期", null);

        assertEquals(100, result.getAvailableDateCount());
        assertEquals(100, result.getRetainedDateCount());
        assertEquals("CHECKPOINT_60_REVIEW", result.getCheckpointStatus());
        assertTrue(result.getAllHorizonsQualified());
        assertEquals(3, result.getHorizonResults().size());
        assertTrue(result.getHorizonResults().stream().allMatch(item -> item.getValidDateCount() == 100));
    }

    @Test
    void shouldWaitWithoutReusingBaselineDates() {
        Map<Integer, List<QuantTechnicalChallengerValidationEngine.Observation>> horizons = new LinkedHashMap<>();
        for (Integer horizon : Arrays.asList(5, 10, 20)) horizons.put(horizon, observations(900, true));

        ResearchChampionForwardResultVO result = new QuantTechnicalChallengerValidationEngine()
                .evaluateFrozenForward(horizons, 5, form(), LocalDate.of(2022, 1, 3).plusDays(890),
                        QuantTechnicalChallengerSignalEngine.LOW_VOLATILITY, 20, 4,
                        "TOP_50_CONFIDENCE", "置信度前50%日期", new BigDecimal("999"));

        assertEquals(9, result.getAvailableDateCount());
        assertEquals(0, result.getRetainedDateCount());
        assertEquals("WAITING_20_DAYS", result.getCheckpointStatus());
        assertFalse(result.getAllHorizonsQualified());
    }

    @Test
    void frozenCheckpointMustAdvanceOnlyOnDatesMatureAcrossAllHorizons() {
        Map<Integer, List<QuantTechnicalChallengerValidationEngine.Observation>> horizons = new LinkedHashMap<>();
        horizons.put(5, observations(30, true));
        horizons.put(10, observations(25, true));
        horizons.put(20, observations(15, true));

        ResearchChampionForwardResultVO result = new QuantTechnicalChallengerValidationEngine()
                .evaluateFrozenForward(horizons, 5, form(), LocalDate.of(2022, 1, 2),
                        QuantTechnicalChallengerSignalEngine.LOW_VOLATILITY, 20, 4,
                        "ALL_DATES", "全部日期", null);

        assertEquals(15, result.getAvailableDateCount());
        assertEquals("WAITING_20_DAYS", result.getCheckpointStatus());
        assertTrue(result.getHorizonResults().stream().allMatch(item -> item.getValidDateCount() == 15));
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
                scores.put(QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_DEFENSIVE_QUALITY,
                        alternativeScore);
                scores.put(QuantTechnicalChallengerSignalEngine.INDUSTRY_NEUTRAL_DEFENSIVE_CONSENSUS,
                        alternativeScore);
                scores.put(QuantTechnicalChallengerSignalEngine.REVERSAL_CORE_BALANCED_20,
                        alternativeScore);
                scores.put(QuantTechnicalChallengerSignalEngine.REVERSAL_CORE_CONSENSUS_20,
                        alternativeScore);
                BigDecimal relativeReturn = BigDecimal.valueOf((positive ? preferredScore : -preferredScore) / 5000D);
                result.add(new QuantTechnicalChallengerValidationEngine.Observation(
                        start.plusDays(day), (long) security, "行业" + security % 10, true,
                        preferredScore,
                        scores, regime, relativeReturn, relativeReturn, relativeReturn, relativeReturn));
            }
        }
        return result;
    }
}
