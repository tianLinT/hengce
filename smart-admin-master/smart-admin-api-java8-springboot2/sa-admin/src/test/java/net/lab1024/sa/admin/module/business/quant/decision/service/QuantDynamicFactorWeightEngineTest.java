package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorWeightEvidenceVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantDynamicFactorWeightEngineTest {

    private final QuantDynamicFactorWeightEngine engine = new QuantDynamicFactorWeightEngine();

    @Test
    void positiveRankIcGainsWeightAndNegativeRankIcLosesWeightWithoutBeingZeroed() {
        FactorLayerValidationResultVO validation = validation();
        replace(validation, factor("TREND", "0.060", "0.60", "62", "3.00", 252));
        replace(validation, factor("MOMENTUM", "-0.060", "-0.60", "38", "-3.00", 252));

        QuantDynamicFactorWeightEngine.WeightResult result = engine.calculate(
                baseConfig(), validation, QuantDynamicFactorWeightEngine.Profile.BALANCED);

        assertTrue(result.getWeights().get("TREND") > 20);
        assertTrue(result.getWeights().get("MOMENTUM") < 15);
        assertTrue(result.getWeights().get("MOMENTUM") >= 2);
        assertEquals(100, total(result.getWeights()));
    }

    @Test
    void insufficientSamplesKeepBaseWeights() {
        FactorLayerValidationResultVO validation = validation(20);

        QuantDynamicFactorWeightEngine.WeightResult result = engine.calculate(
                baseConfig(), validation, QuantDynamicFactorWeightEngine.Profile.AGGRESSIVE);

        assertEquals(Integer.valueOf(20), result.getWeights().get("TREND"));
        assertEquals(Integer.valueOf(15), result.getWeights().get("MOMENTUM"));
        assertEquals("INSUFFICIENT", evidence(result, "TREND").getEvidenceStatus());
        assertEquals(100, total(result.getWeights()));
    }

    @Test
    void weakerHighlyCorrelatedFactorIsPenalized() {
        FactorLayerValidationResultVO validation = validation();
        replace(validation, factor("TREND", "0.060", "0.60", "62", "3.00", 252));
        replace(validation, factor("VOLUME", "0.020", "0.15", "53", "0.80", 252));
        FactorLayerValidationResultVO.FactorCorrelationVO correlation = new FactorLayerValidationResultVO.FactorCorrelationVO();
        correlation.setFactorA("TREND");
        correlation.setFactorB("VOLUME");
        correlation.setSpearmanCoefficient(new BigDecimal("0.95"));
        validation.getCorrelations().add(correlation);

        QuantDynamicFactorWeightEngine.WeightResult result = engine.calculate(
                baseConfig(), validation, QuantDynamicFactorWeightEngine.Profile.AGGRESSIVE);

        FactorWeightEvidenceVO volume = evidence(result, "VOLUME");
        assertTrue(volume.getCorrelationPenaltyPct().compareTo(BigDecimal.ZERO) > 0);
        assertTrue(volume.getRecommendedWeight() <= volume.getBaseWeight());
        assertTrue(volume.getConclusion().contains("高度相关"));
    }

    @Test
    void totalSingleFactorAndProfileChangeLimitsAreAlwaysApplied() {
        QuantDynamicFactorWeightEngine.WeightResult result = engine.calculate(
                baseConfig(), validation(), QuantDynamicFactorWeightEngine.Profile.ROBUST);

        assertEquals(100, total(result.getWeights()));
        for (FactorWeightEvidenceVO item : result.getEvidences()) {
            assertTrue(item.getRecommendedWeight() <= 40);
            assertTrue(Math.abs(item.getWeightChange()) <= 4);
        }
    }

    @Test
    void resultDoesNotDependOnFactorOrCorrelationInputOrder() {
        FactorLayerValidationResultVO left = validation();
        FactorLayerValidationResultVO right = validation();
        FactorLayerValidationResultVO.FactorCorrelationVO correlation = new FactorLayerValidationResultVO.FactorCorrelationVO();
        correlation.setFactorA("TREND");
        correlation.setFactorB("MOMENTUM");
        correlation.setSpearmanCoefficient(new BigDecimal("0.90"));
        left.getCorrelations().add(correlation);
        right.getCorrelations().add(correlation);
        Collections.reverse(right.getFactors());
        Collections.reverse(right.getCorrelations());

        Map<String, Integer> leftWeights = engine.calculate(
                baseConfig(), left, QuantDynamicFactorWeightEngine.Profile.BALANCED).getWeights();
        Map<String, Integer> rightWeights = engine.calculate(
                baseConfig(), right, QuantDynamicFactorWeightEngine.Profile.BALANCED).getWeights();

        assertEquals(leftWeights, rightWeights);
    }

    @Test
    void windowEvidenceRecordsAdoptedAndRejectedSamples() {
        FactorLayerValidationResultVO validation = validation();
        FactorLayerValidationResultVO.FactorLayerItemVO trend = validation.getFactors().get(0);
        trend.getRankIcWindows().get(2).setValidDateCount(120);

        FactorWeightEvidenceVO evidence = evidence(engine.calculate(
                baseConfig(), validation, QuantDynamicFactorWeightEngine.Profile.BALANCED), "TREND");

        assertEquals(3, evidence.getWindowEvidences().size());
        assertTrue(evidence.getWindowEvidences().stream().anyMatch(item -> Boolean.TRUE.equals(item.getAdopted())));
        assertTrue(evidence.getWindowEvidences().stream().anyMatch(item -> Boolean.FALSE.equals(item.getAdopted())));
        assertNotNull(evidence.getConclusion());
    }

    @Test
    void frozenFundamentalWeightMustRemainAtZeroWhenCoverageIsInsufficient() {
        QuantFactorConfigEntity config = baseConfig();
        config.setStabilityWeight(35);
        config.setFundamentalWeight(0);

        QuantDynamicFactorWeightEngine.WeightResult result = engine.calculate(
                config, validation(), QuantDynamicFactorWeightEngine.Profile.AGGRESSIVE, false);

        assertEquals(Integer.valueOf(0), result.getWeights().get("FUNDAMENTAL"));
        assertEquals("FROZEN_COVERAGE", evidence(result, "FUNDAMENTAL").getEvidenceStatus());
        assertEquals(Integer.valueOf(0), evidence(result, "FUNDAMENTAL").getWeightChange());
        assertTrue(evidence(result, "FUNDAMENTAL").getConclusion().contains("覆盖率低于70%"));
        assertTrue(evidence(result, "FUNDAMENTAL").getWindowEvidences().stream()
                .allMatch(item -> Boolean.FALSE.equals(item.getAdopted())));
        assertEquals(100, total(result.getWeights()));
    }

    private FactorLayerValidationResultVO validation() {
        return validation(252);
    }

    private FactorLayerValidationResultVO validation(int validDays) {
        FactorLayerValidationResultVO result = new FactorLayerValidationResultVO();
        result.setFactors(new ArrayList<>());
        result.setCorrelations(new ArrayList<>());
        result.getFactors().add(factor("TREND", "0.030", "0.30", "57", "1.50", validDays));
        result.getFactors().add(factor("MOMENTUM", "0.010", "0.10", "52", "0.50", validDays));
        result.getFactors().add(factor("VOLUME", "0.020", "0.20", "54", "1.00", validDays));
        result.getFactors().add(factor("RISK", "0.015", "0.15", "53", "0.70", validDays));
        result.getFactors().add(factor("STABILITY", "0.025", "0.25", "56", "1.20", validDays));
        result.getFactors().add(factor("FUNDAMENTAL", "0.005", "0.05", "51", "0.20", validDays));
        return result;
    }

    private FactorLayerValidationResultVO.FactorLayerItemVO factor(
            String code, String rankIc, String icir, String positiveRate, String spread, int validDays) {
        FactorLayerValidationResultVO.FactorLayerItemVO item = new FactorLayerValidationResultVO.FactorLayerItemVO();
        item.setFactorCode(code);
        item.setNetSpreadPct(new BigDecimal(spread));
        item.setRankIcWindows(new ArrayList<>());
        item.getRankIcWindows().add(window(60, Math.min(validDays, 60), rankIc, icir, positiveRate));
        item.getRankIcWindows().add(window(120, Math.min(validDays, 120), rankIc, icir, positiveRate));
        item.getRankIcWindows().add(window(252, Math.min(validDays, 252), rankIc, icir, positiveRate));
        return item;
    }

    private FactorLayerValidationResultVO.RankIcWindowVO window(
            int windowDays, int validDays, String rankIc, String icir, String positiveRate) {
        FactorLayerValidationResultVO.RankIcWindowVO item = new FactorLayerValidationResultVO.RankIcWindowVO();
        item.setWindowDays(windowDays);
        item.setValidDateCount(validDays);
        item.setRankIcMean(new BigDecimal(rankIc));
        item.setIcir(new BigDecimal(icir));
        item.setPositiveIcRatePct(new BigDecimal(positiveRate));
        return item;
    }

    private void replace(FactorLayerValidationResultVO validation,
                         FactorLayerValidationResultVO.FactorLayerItemVO replacement) {
        validation.getFactors().removeIf(item -> replacement.getFactorCode().equals(item.getFactorCode()));
        validation.getFactors().add(replacement);
    }

    private QuantFactorConfigEntity baseConfig() {
        QuantFactorConfigEntity config = new QuantFactorConfigEntity();
        config.setTrendWeight(20);
        config.setMomentumWeight(15);
        config.setVolumeWeight(15);
        config.setRiskWeight(15);
        config.setStabilityWeight(25);
        config.setFundamentalWeight(10);
        return config;
    }

    private FactorWeightEvidenceVO evidence(QuantDynamicFactorWeightEngine.WeightResult result, String code) {
        return result.getEvidences().stream().filter(item -> code.equals(item.getFactorCode()))
                .findFirst().orElseThrow(AssertionError::new);
    }

    private int total(Map<String, Integer> weights) {
        return weights.values().stream().mapToInt(Integer::intValue).sum();
    }
}
