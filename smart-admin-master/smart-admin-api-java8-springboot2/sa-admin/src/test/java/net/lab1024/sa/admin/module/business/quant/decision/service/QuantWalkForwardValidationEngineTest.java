package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.FactorLayerValidationForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantWalkForwardValidationEngineTest {

    private final QuantWalkForwardValidationEngine engine = new QuantWalkForwardValidationEngine();

    @Test
    void windowMustKeepTrainingEmbargoAndValidationSeparated() {
        LocalDate start = LocalDate.of(2025, 1, 1);
        FactorLayerValidationResultVO.WalkForwardValidationVO result = engine.evaluate(
                observations(start, 350, false), config(), form(), 5);

        assertTrue(result.getWindowCount() >= 3);
        FactorLayerValidationResultVO.WalkForwardWindowVO first = result.getWindows().get(0);
        assertEquals(start, first.getTrainingStartDate());
        assertEquals(start.plusDays(125), first.getTrainingEndDate());
        assertEquals(start.plusDays(126), first.getEmbargoStartDate());
        assertEquals(start.plusDays(130), first.getEmbargoEndDate());
        assertEquals(start.plusDays(131), first.getValidationStartDate());
        assertEquals(start.plusDays(151), first.getValidationEndDate());
        assertEquals(126, first.getTrainingValidDateCount());
        assertEquals(21, first.getValidationValidDateCount());
    }

    @Test
    void validationOutcomeMustNotInfluenceParameterSelectedFromTrainingWindow() {
        LocalDate start = LocalDate.of(2025, 1, 1);
        FactorLayerValidationResultVO.WalkForwardValidationVO positive = engine.evaluate(
                observations(start, 350, false), config(), form(), 5);
        FactorLayerValidationResultVO.WalkForwardValidationVO reversedValidation = engine.evaluate(
                observations(start, 350, true), config(), form(), 5);

        assertEquals(positive.getWindows().get(0).getSelectedParameterCode(),
                reversedValidation.getWindows().get(0).getSelectedParameterCode());
        assertEquals(positive.getWindows().get(0).getSelectedWeightSignature(),
                reversedValidation.getWindows().get(0).getSelectedWeightSignature());
        assertTrue(positive.getWindows().get(0).getValidationRankIc().compareTo(BigDecimal.ZERO) > 0);
        assertTrue(reversedValidation.getWindows().get(0).getValidationRankIc().compareTo(BigDecimal.ZERO) < 0);
    }

    @Test
    void insufficientRangeMustBeRetainedAsFailedWindow() {
        FactorLayerValidationResultVO.WalkForwardValidationVO result = engine.evaluate(
                observations(LocalDate.of(2025, 1, 1), 120, false), config(), form(), 5);

        assertEquals(1, result.getWindowCount());
        assertEquals("INSUFFICIENT_DATA", result.getWindows().get(0).getStatus());
        assertFalse(result.getWindows().get(0).getFailureReasons().isEmpty());
        assertEquals("INSUFFICIENT_DATA", result.getFixedHoldoutValidation().getStatus());
        assertEquals("NEED_MORE_DATA", result.getConclusion());
    }

    @Test
    void sourceOrderMustNotChangeWalkForwardResult() {
        List<QuantWalkForwardValidationEngine.Observation> source = observations(
                LocalDate.of(2025, 1, 1), 400, false);
        FactorLayerValidationResultVO.WalkForwardValidationVO ordered = engine.evaluate(
                source, config(), form(), 5);
        Collections.reverse(source);
        FactorLayerValidationResultVO.WalkForwardValidationVO reversed = engine.evaluate(
                source, config(), form(), 5);

        assertEquals(ordered.getWindowCount(), reversed.getWindowCount());
        assertEquals(ordered.getAverageNetTopKReturnPct(), reversed.getAverageNetTopKReturnPct());
        assertEquals(ordered.getAverageRankIc(), reversed.getAverageRankIc());
        assertEquals(ordered.getFixedHoldoutValidation().getSelectedWeightSignature(),
                reversed.getFixedHoldoutValidation().getSelectedWeightSignature());
        assertEquals(ordered.getFixedHoldoutValidation().getHoldoutRankIc(),
                reversed.getFixedHoldoutValidation().getHoldoutRankIc());
        for (int index = 0; index < ordered.getWindows().size(); index++) {
            assertEquals(ordered.getWindows().get(index).getSelectedWeightSignature(),
                    reversed.getWindows().get(index).getSelectedWeightSignature());
        }
    }

    @Test
    void boundedCoarseAndFineSearchMustKeepWeightsValid() {
        FactorLayerValidationResultVO.WalkForwardValidationVO result = engine.evaluate(
                observations(LocalDate.of(2025, 1, 1), 400, false), config(), form(), 5);

        assertEquals(QuantWalkForwardValidationEngine.SEARCH_METHOD_VERSION, result.getSearchMethodVersion());
        assertTrue(result.getCoarseCandidateCount() > 0);
        assertTrue(result.getFineCandidateCount() > 0);
        assertEquals(8, result.getMaximumWeightDrift());
        Map<String, Integer> base = signatureWeights("TREND=24,MOMENTUM=16,VOLUME=12,RISK=16,STABILITY=12,FUNDAMENTAL=20");
        for (FactorLayerValidationResultVO.WalkForwardWindowVO window : result.getWindows()) {
            Map<String, Integer> selected = signatureWeights(window.getSelectedWeightSignature());
            assertEquals(100, selected.values().stream().mapToInt(Integer::intValue).sum());
            for (Map.Entry<String, Integer> entry : selected.entrySet()) {
                assertTrue(Math.abs(entry.getValue() - base.get(entry.getKey())) <= 8);
                if (!"FUNDAMENTAL".equals(entry.getKey())) assertTrue(entry.getValue() >= 5);
            }
        }
    }

    @Test
    void fixedHoldoutMustBeIsolatedFromDevelopmentSelection() {
        LocalDate start = LocalDate.of(2025, 1, 1);
        FactorLayerValidationResultVO.WalkForwardValidationVO positive = engine.evaluate(
                observations(start, 400, false), config(), form(), 5);
        FactorLayerValidationResultVO.WalkForwardValidationVO reversedHoldout = engine.evaluate(
                observationsWithReverseFrom(start, 400, 274), config(), form(), 5);

        FactorLayerValidationResultVO.FixedHoldoutValidationVO positiveHoldout =
                positive.getFixedHoldoutValidation();
        FactorLayerValidationResultVO.FixedHoldoutValidationVO negativeHoldout =
                reversedHoldout.getFixedHoldoutValidation();
        assertEquals(126, positiveHoldout.getRequiredTradingDays());
        assertEquals(126, positiveHoldout.getActualTradingDays());
        assertEquals(start.plusDays(268), positiveHoldout.getDevelopmentEndDate());
        assertEquals(start.plusDays(269), positiveHoldout.getEmbargoStartDate());
        assertEquals(start.plusDays(273), positiveHoldout.getEmbargoEndDate());
        assertEquals(start.plusDays(274), positiveHoldout.getHoldoutStartDate());
        assertEquals(start.plusDays(399), positiveHoldout.getHoldoutEndDate());
        assertEquals(positiveHoldout.getSelectedWeightSignature(), negativeHoldout.getSelectedWeightSignature());
        assertEquals("COMPLETED", positiveHoldout.getDevelopmentStatus());
        assertTrue(positiveHoldout.getDevelopmentQualified());
        assertTrue(positiveHoldout.getDevelopmentNetSpreadPct().compareTo(BigDecimal.ZERO) > 0);
        assertTrue(positiveHoldout.getDevelopmentRankIc().compareTo(BigDecimal.ZERO) > 0);
        assertTrue(positiveHoldout.getHoldoutRankIc().compareTo(BigDecimal.ZERO) > 0);
        assertTrue(negativeHoldout.getHoldoutRankIc().compareTo(BigDecimal.ZERO) < 0);
        assertEquals("COMPLETED", positiveHoldout.getStatus());
        assertEquals("FAILED", negativeHoldout.getStatus());
        assertEquals("UNSTABLE", reversedHoldout.getConclusion());
        assertTrue(positive.getWindows().stream().allMatch(
                window -> !window.getValidationEndDate().isAfter(positiveHoldout.getDevelopmentEndDate())));
    }

    @Test
    void fixedHoldoutMustReportAndGateMultipleHorizons() {
        LocalDate start = LocalDate.of(2025, 1, 1);
        Map<Integer, List<QuantWalkForwardValidationEngine.Observation>> twoPassed = new LinkedHashMap<>();
        twoPassed.put(5, observations(start, 400, false));
        twoPassed.put(10, observations(start, 400, false));
        twoPassed.put(20, observationsWithReverseFrom(start, 400, 274));
        FactorLayerValidationResultVO.WalkForwardValidationVO accepted =
                engine.evaluate(twoPassed, 5, config(), form(), 20);

        assertEquals(3, accepted.getFixedHoldoutValidation().getHorizonResults().size());
        assertTrue(accepted.getFixedHoldoutValidation().getQualified());
        FactorLayerValidationResultVO.FixedHoldoutHorizonVO failedHorizon =
                accepted.getFixedHoldoutValidation().getHorizonResults().stream()
                        .filter(item -> item.getHoldingDays() == 20).findFirst().orElseThrow(AssertionError::new);
        assertEquals("FAILED", failedHorizon.getStatus());
        assertFalse(failedHorizon.getFailureReasons().isEmpty());
        assertTrue(failedHorizon.getNetSpreadPct().compareTo(BigDecimal.ZERO) < 0);
        assertTrue(failedHorizon.getRankIc().compareTo(BigDecimal.ZERO) < 0);
        assertTrue(failedHorizon.getTurnoverPct() != null);
        assertTrue(failedHorizon.getMaxDrawdownPct() != null);
        assertTrue(failedHorizon.getIndustryConcentrationPct() != null);

        Map<Integer, List<QuantWalkForwardValidationEngine.Observation>> primaryFailed = new LinkedHashMap<>();
        primaryFailed.put(5, observationsWithReverseFrom(start, 400, 274));
        primaryFailed.put(10, observations(start, 400, false));
        primaryFailed.put(20, observations(start, 400, false));
        FactorLayerValidationResultVO.WalkForwardValidationVO rejected =
                engine.evaluate(primaryFailed, 5, config(), form(), 20);

        assertFalse(rejected.getFixedHoldoutValidation().getQualified());
        assertEquals("UNSTABLE", rejected.getConclusion());
        assertTrue(rejected.getFixedHoldoutValidation().getFailureReasons().stream()
                .anyMatch(item -> item.contains("主周期T+5")));
    }

    @Test
    void frozenFundamentalSearchMustKeepBaseWeightInEverySelectedCandidate() {
        LocalDate start = LocalDate.of(2025, 1, 1);
        Map<Integer, List<QuantWalkForwardValidationEngine.Observation>> horizons = new LinkedHashMap<>();
        horizons.put(5, observations(start, 400, false));
        horizons.put(10, observations(start, 400, false));
        horizons.put(20, observations(start, 400, false));

        FactorLayerValidationResultVO.WalkForwardValidationVO result =
                engine.evaluate(horizons, 5, config(), form(), 20, false);

        for (FactorLayerValidationResultVO.WalkForwardWindowVO window : result.getWindows()) {
            if (window.getSelectedWeightSignature() == null) continue;
            assertEquals(Integer.valueOf(20),
                    signatureWeights(window.getSelectedWeightSignature()).get("FUNDAMENTAL"));
        }
        assertEquals(Integer.valueOf(20), signatureWeights(result.getFixedHoldoutValidation()
                .getSelectedWeightSignature()).get("FUNDAMENTAL"));
    }

    @Test
    void frozenWeightSearchMustEvaluateOnlyCurrentBaseline() {
        LocalDate start = LocalDate.of(2025, 1, 1);
        Map<Integer, List<QuantWalkForwardValidationEngine.Observation>> horizons = new LinkedHashMap<>();
        horizons.put(5, observations(start, 400, false));
        horizons.put(10, observations(start, 400, false));
        horizons.put(20, observations(start, 400, false));

        FactorLayerValidationResultVO.WalkForwardValidationVO result = engine.evaluate(
                horizons, 5, config(), form(), 20, false,
                false, "FROZEN_MULTIPLE", "财务和历史状态覆盖不足。");

        String baseSignature = "TREND=24,MOMENTUM=16,VOLUME=12,RISK=16,STABILITY=12,FUNDAMENTAL=20";
        assertFalse(result.getWeightSearchEnabled());
        assertEquals("FROZEN_MULTIPLE", result.getWeightSearchStatus());
        assertEquals(1, result.getCoarseCandidateCount());
        assertEquals(0, result.getFineCandidateCount());
        assertEquals(1, result.getParameterCandidateCount());
        assertEquals("SEARCH_FROZEN", result.getConclusion());
        assertTrue(result.getNote().contains("仅评估当前基线权重"));
        assertTrue(result.getWindows().stream().allMatch(
                window -> baseSignature.equals(window.getSelectedWeightSignature())));
        assertEquals(baseSignature, result.getFixedHoldoutValidation().getSelectedWeightSignature());
    }

    @Test
    void correlatedFactorPenaltyMustIncreaseWhenBothSignalsAreOverweighted() {
        List<QuantWalkForwardValidationEngine.Observation> source = observations(
                LocalDate.of(2025, 1, 1), 5, false);
        Map<String, Integer> balanced = signatureWeights(
                "TREND=10,MOMENTUM=10,VOLUME=0,RISK=0,STABILITY=0,FUNDAMENTAL=0");
        Map<String, Integer> correlatedHeavy = signatureWeights(
                "TREND=25,MOMENTUM=25,VOLUME=0,RISK=0,STABILITY=0,FUNDAMENTAL=0");

        BigDecimal balancedPenalty = engine.correlationPenalty(source, balanced);
        BigDecimal heavyPenalty = engine.correlationPenalty(source, correlatedHeavy);

        assertTrue(balancedPenalty.compareTo(BigDecimal.ZERO) > 0);
        assertTrue(heavyPenalty.compareTo(balancedPenalty) > 0);
    }

    @Test
    void drawdownMustUseNonOverlappingHoldingPeriodPaths() {
        List<BigDecimal> overlappingFiveDayReturns = new ArrayList<>();
        for (int index = 0; index < 10; index++) {
            overlappingFiveDayReturns.add(new BigDecimal("-0.10"));
        }

        BigDecimal drawdown = engine.nonOverlappingMaxDrawdown(
                overlappingFiveDayReturns, 5, new BigDecimal("0.003"));

        assertEquals(0, new BigDecimal("-19.54").compareTo(drawdown));
    }

    @Test
    void factorAblationMustUseDevelopmentRangeAndCompareAllSixFactors() {
        LocalDate start = LocalDate.of(2025, 1, 1);
        FactorLayerValidationResultVO.WalkForwardValidationVO result = engine.evaluate(
                observations(start, 400, false), config(), form(), 5);

        assertEquals(6, result.getFactorAblations().size());
        assertTrue(result.getFactorAblations().stream().allMatch(item ->
                result.getFixedHoldoutValidation().getDevelopmentEndDate().equals(item.getEvaluationEndDate())));
        assertTrue(result.getFactorAblations().stream().allMatch(item ->
                item.getObjectiveDelta() != null && item.getTopKOverlapPct() != null));
        assertTrue(result.getFactorAblations().stream().noneMatch(item ->
                "INSUFFICIENT".equals(item.getStatus())));
        FactorLayerValidationResultVO.FactorAblationVO trend = result.getFactorAblations().stream()
                .filter(item -> "TREND".equals(item.getFactorCode()))
                .findFirst().orElseThrow(AssertionError::new);
        assertEquals(24, trend.getRemovedWeight().intValue());
        assertTrue(trend.getEvaluationEndDate().isBefore(
                result.getFixedHoldoutValidation().getHoldoutStartDate()));
    }

    private Map<String, Integer> signatureWeights(String signature) {
        Map<String, Integer> result = new LinkedHashMap<>();
        for (String item : signature.split(",")) {
            String[] pair = item.split("=");
            result.put(pair[0], Integer.parseInt(pair[1]));
        }
        return result;
    }

    private FactorLayerValidationForm form() {
        FactorLayerValidationForm form = new FactorLayerValidationForm();
        form.setLayerCount(5);
        form.setRoundTripCostRate(new BigDecimal("0.003"));
        form.setWalkForwardEnabled(true);
        form.setWalkForwardTrainingDays(126);
        form.setWalkForwardValidationDays(21);
        form.setWalkForwardStepDays(21);
        form.setWalkForwardMaxWindows(12);
        form.setWalkForwardWeightStep(2);
        return form;
    }

    private QuantFactorConfigEntity config() {
        QuantFactorConfigEntity config = new QuantFactorConfigEntity();
        config.setTrendWeight(24);
        config.setMomentumWeight(16);
        config.setVolumeWeight(12);
        config.setRiskWeight(16);
        config.setStabilityWeight(12);
        config.setFundamentalWeight(20);
        return config;
    }

    private List<QuantWalkForwardValidationEngine.Observation> observations(
            LocalDate start, int dateCount, boolean reverseValidation) {
        return observationsWithReverseFrom(start, dateCount, reverseValidation ? 131 : null);
    }

    private List<QuantWalkForwardValidationEngine.Observation> observationsWithReverseFrom(
            LocalDate start, int dateCount, Integer reverseFromIndex) {
        List<QuantWalkForwardValidationEngine.Observation> result = new ArrayList<>();
        for (int dateIndex = 0; dateIndex < dateCount; dateIndex++) {
            LocalDate date = start.plusDays(dateIndex);
            boolean reverse = reverseFromIndex != null && dateIndex >= reverseFromIndex;
            for (int securityIndex = 0; securityIndex < 20; securityIndex++) {
                int order = reverse ? 19 - securityIndex : securityIndex;
                BigDecimal relativeReturn = BigDecimal.valueOf((order - 9.5) / 100.0);
                Map<String, Integer> scores = new LinkedHashMap<>();
                scores.put("TREND", securityIndex + 1);
                scores.put("MOMENTUM", 20 - securityIndex);
                scores.put("VOLUME", 6 + securityIndex / 4);
                scores.put("RISK", 8 + securityIndex / 3);
                scores.put("STABILITY", 5 + securityIndex / 3);
                scores.put("FUNDAMENTAL", 10);
                Map<String, Integer> maxima = new LinkedHashMap<>();
                maxima.put("TREND", 24);
                maxima.put("MOMENTUM", 16);
                maxima.put("VOLUME", 12);
                maxima.put("RISK", 16);
                maxima.put("STABILITY", 12);
                maxima.put("FUNDAMENTAL", 20);
                result.add(new QuantWalkForwardValidationEngine.Observation(
                        date, (long) securityIndex + 1, "行业" + securityIndex % 5,
                        50 + securityIndex, scores, maxima, relativeReturn, relativeReturn,
                        relativeReturn, relativeReturn));
            }
        }
        return result;
    }
}
