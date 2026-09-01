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
                observations(start, 215, false), config(), form(), 5);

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
                observations(start, 160, false), config(), form(), 5);
        FactorLayerValidationResultVO.WalkForwardValidationVO reversedValidation = engine.evaluate(
                observations(start, 160, true), config(), form(), 5);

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
        assertEquals("NEED_MORE_DATA", result.getConclusion());
    }

    @Test
    void sourceOrderMustNotChangeWalkForwardResult() {
        List<QuantWalkForwardValidationEngine.Observation> source = observations(
                LocalDate.of(2025, 1, 1), 190, false);
        FactorLayerValidationResultVO.WalkForwardValidationVO ordered = engine.evaluate(
                source, config(), form(), 5);
        Collections.reverse(source);
        FactorLayerValidationResultVO.WalkForwardValidationVO reversed = engine.evaluate(
                source, config(), form(), 5);

        assertEquals(ordered.getWindowCount(), reversed.getWindowCount());
        assertEquals(ordered.getAverageNetTopKReturnPct(), reversed.getAverageNetTopKReturnPct());
        assertEquals(ordered.getAverageRankIc(), reversed.getAverageRankIc());
        for (int index = 0; index < ordered.getWindows().size(); index++) {
            assertEquals(ordered.getWindows().get(index).getSelectedWeightSignature(),
                    reversed.getWindows().get(index).getSelectedWeightSignature());
        }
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
        List<QuantWalkForwardValidationEngine.Observation> result = new ArrayList<>();
        for (int dateIndex = 0; dateIndex < dateCount; dateIndex++) {
            LocalDate date = start.plusDays(dateIndex);
            boolean reverse = reverseValidation && dateIndex >= 131;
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
