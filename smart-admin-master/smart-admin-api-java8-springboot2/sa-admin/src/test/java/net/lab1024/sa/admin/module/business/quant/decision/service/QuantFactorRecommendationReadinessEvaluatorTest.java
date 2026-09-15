package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantFactorRecommendationResultVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantFactorRecommendationReadinessEvaluatorTest {

    private final QuantFactorRecommendationReadinessEvaluator evaluator =
            new QuantFactorRecommendationReadinessEvaluator();

    @Test
    void blocksFundamentalWeightWhenFinancialCoverageIsInsufficient() {
        QuantFactorConfigEntity config = config(10);
        QuantFactorRecommendationResultVO result = evaluate(config, validation("READY_FOR_FORWARD", 0), 100, 20);

        assertFalse(result.getRecommendationAvailable());
        assertEquals("BLOCKED", result.getReadinessStatus());
        assertTrue(result.getBlockingReasons().stream().anyMatch(item -> item.contains("基本面有效覆盖率")));
    }

    @Test
    void freezesFundamentalSearchBelowSeventyPercentCoverage() {
        QuantFactorRecommendationResultVO result = evaluate(
                config(0), validation("READY_FOR_FORWARD", 0), 10000, 6999);

        assertFalse(result.getFundamentalWeightSearchEnabled());
        assertEquals(new BigDecimal("69.99"), result.getFinancialCoveragePct());
        assertTrue(result.getReadinessWarnings().stream().anyMatch(item -> item.contains("搜索保持冻结")));
        assertTrue(result.getFundamentalWeightSearchNote().contains("搜索保持冻结"));
    }

    @Test
    void enablesFundamentalSearchAtSeventyPercentCoverage() {
        QuantFactorRecommendationResultVO result = evaluate(
                config(0), validation("READY_FOR_FORWARD", 0), 10000, 7000);

        assertTrue(result.getFundamentalWeightSearchEnabled());
        assertEquals(new BigDecimal("70.00"), result.getFinancialCoveragePct());
    }

    @Test
    void blocksWhenMoreThanTwoFactorsArePersistentlyNegative() {
        QuantFactorRecommendationResultVO result = evaluate(config(0), validation("READY_FOR_FORWARD", 3), 100, 20);

        assertFalse(result.getRecommendationAvailable());
        assertEquals(3, result.getNegativeFactorCount());
        assertTrue(result.getBlockingReasons().stream().anyMatch(item -> item.contains("持续负向因子")));
    }

    @Test
    void blocksWhenWalkForwardIsUnstable() {
        QuantFactorRecommendationResultVO result = evaluate(config(0), validation("UNSTABLE", 0), 100, 20);

        assertFalse(result.getRecommendationAvailable());
        assertEquals("UNSTABLE", result.getWalkForwardConclusion());
        assertTrue(result.getBlockingReasons().stream().anyMatch(item -> item.contains("Walk-forward")));
    }

    @Test
    void reportsCoverageGateWhenWeightSearchIsFrozen() {
        FactorLayerValidationResultVO validation = validation("SEARCH_FROZEN", 0);
        validation.getWalkForwardValidation().setWeightSearchEnabled(false);
        validation.getWalkForwardValidation().setWeightSearchStatus("FROZEN_HISTORY");

        QuantFactorRecommendationResultVO result = evaluate(config(0), validation, 100, 90);

        assertFalse(result.getRecommendationAvailable());
        assertFalse(result.getWalkForwardQualified());
        assertTrue(result.getBlockingReasons().stream().anyMatch(item -> item.contains("多因子权重搜索已冻结")));
        assertTrue(result.getNextActions().stream().anyMatch(item -> item.contains("数据补齐")));
    }

    @Test
    void legacyStockV10WithoutContinuousCoverageCannotGenerateRecommendation() {
        FactorLayerValidationResultVO validation = validation("READY_FOR_FORWARD", 0);
        validation.setHistoricalContinuousCoverageRequired(null);
        validation.setHistoricalContinuousCoverageStatus(null);
        validation.setHistoricalContinuousCoveragePct(null);
        validation.setHistoricalContinuousCoverageStartDate(null);
        validation.setHistoricalContinuousCoverageEndDate(null);

        QuantFactorRecommendationResultVO result = evaluate(config(0), validation, 100, 90);

        assertFalse(result.getRecommendationAvailable());
        assertTrue(result.getBlockingReasons().stream().anyMatch(item -> item.contains("至少四年")));
        assertTrue(result.getNextActions().stream().anyMatch(item -> item.contains("标的中心")));
    }

    @Test
    void reportsFixedHoldoutFailureExplicitly() {
        FactorLayerValidationResultVO validation = validation("UNSTABLE", 0);
        FactorLayerValidationResultVO.FixedHoldoutValidationVO holdout =
                validation.getWalkForwardValidation().getFixedHoldoutValidation();
        holdout.setStatus("FAILED");
        holdout.setQualified(false);

        QuantFactorRecommendationResultVO result = evaluate(config(0), validation, 100, 20);

        assertFalse(result.getRecommendationAvailable());
        assertTrue(result.getBlockingReasons().stream().anyMatch(item -> item.contains("固定留出未通过")));
    }

    @Test
    void blocksWhenDevelopmentTrainingGateFails() {
        FactorLayerValidationResultVO validation = validation("READY_FOR_FORWARD", 0);
        FactorLayerValidationResultVO.FixedHoldoutValidationVO holdout =
                validation.getWalkForwardValidation().getFixedHoldoutValidation();
        holdout.setDevelopmentStatus("FAILED");
        holdout.setDevelopmentQualified(false);

        QuantFactorRecommendationResultVO result = evaluate(config(0), validation, 100, 20);

        assertFalse(result.getTrainingQualified());
        assertTrue(result.getFixedHoldoutQualified());
        assertTrue(result.getWalkForwardQualified());
        assertFalse(result.getRecommendationAvailable());
        assertTrue(result.getBlockingReasons().stream().anyMatch(item -> item.contains("训练区未通过")));
    }

    @Test
    void readyConclusionWithoutFixedHoldoutCannotGenerateCandidate() {
        FactorLayerValidationResultVO validation = validation("READY_FOR_FORWARD", 0);
        validation.getWalkForwardValidation().setFixedHoldoutValidation(null);

        QuantFactorRecommendationResultVO result = evaluate(config(0), validation, 100, 20);

        assertFalse(result.getTrainingQualified());
        assertFalse(result.getFixedHoldoutQualified());
        assertFalse(result.getRecommendationAvailable());
        assertTrue(result.getBlockingReasons().stream().anyMatch(item -> item.contains("缺少固定留出")));
    }

    @Test
    void allowsObservationRecommendationWhenAllGatesPass() {
        QuantFactorRecommendationResultVO result = evaluate(config(10), validation("READY_FOR_FORWARD", 0), 100, 90);

        assertTrue(result.getRecommendationAvailable());
        assertEquals("READY_FOR_VALIDATION", result.getReadinessStatus());
        assertEquals(4, result.getAvailableFactorEvidenceCount());
        assertEquals(2, result.getWalkForwardQualifiedWindowCount());
        assertTrue(result.getBlockingReasons().isEmpty());
        assertTrue(result.getTrainingQualified());
        assertTrue(result.getFixedHoldoutQualified());
        assertTrue(result.getWalkForwardQualified());
    }

    @Test
    void reportsScoreDistributionRiskWithoutAutomaticallyChangingWeights() {
        FactorLayerValidationResultVO validation = validation("READY_FOR_FORWARD", 0);
        FactorLayerValidationResultVO.FactorScoreDistributionAuditVO audit =
                new FactorLayerValidationResultVO.FactorScoreDistributionAuditVO();
        audit.setFactorCode("MOMENTUM");
        audit.setFactorName("动量");
        audit.setStatus("LOW_VARIANCE");
        validation.getFactorScoreDistributionAudits().add(audit);

        QuantFactorRecommendationResultVO result = evaluate(config(0), validation, 100, 90);

        assertTrue(result.getRecommendationAvailable());
        assertTrue(result.getReadinessWarnings().stream().anyMatch(item -> item.contains("动量")));
        assertTrue(result.getNextActions().stream().anyMatch(item -> item.contains("边界饱和")));
    }

    private QuantFactorRecommendationResultVO evaluate(QuantFactorConfigEntity config,
                                                       FactorLayerValidationResultVO validation,
                                                       int listed,
                                                       int covered) {
        QuantFactorRecommendationResultVO result = new QuantFactorRecommendationResultVO();
        evaluator.decorate(result, config, validation, listed, covered);
        return result;
    }

    private QuantFactorConfigEntity config(int fundamentalWeight) {
        QuantFactorConfigEntity result = new QuantFactorConfigEntity();
        result.setFundamentalWeight(fundamentalWeight);
        return result;
    }

    private FactorLayerValidationResultVO validation(String walkConclusion, int negativeCount) {
        FactorLayerValidationResultVO result = new FactorLayerValidationResultVO();
        result.setSecurityType("STOCK");
        result.setHistoricalContinuousCoverageRequired(true);
        result.setHistoricalContinuousCoverageStatus("AVAILABLE");
        result.setHistoricalContinuousCoveragePartialResult(false);
        result.setHistoricalContinuousCoveragePct(new BigDecimal("90.00"));
        result.setHistoricalContinuousCoverageStartDate(java.time.LocalDate.of(2022, 8, 19));
        result.setHistoricalContinuousCoverageEndDate(java.time.LocalDate.of(2026, 8, 19));
        for (int index = 0; index < 4; index++) {
            result.getFactors().add(factor("F" + index, "因子" + index, index < negativeCount));
        }
        FactorLayerValidationResultVO.WalkForwardValidationVO walk =
                new FactorLayerValidationResultVO.WalkForwardValidationVO();
        walk.setConclusion(walkConclusion);
        walk.setCompletedWindowCount(3);
        walk.setQualifiedWindowCount(2);
        FactorLayerValidationResultVO.FixedHoldoutValidationVO holdout =
                new FactorLayerValidationResultVO.FixedHoldoutValidationVO();
        holdout.setDevelopmentStatus("COMPLETED");
        holdout.setDevelopmentQualified(true);
        holdout.setStatus("COMPLETED");
        holdout.setQualified(true);
        walk.setFixedHoldoutValidation(holdout);
        result.setWalkForwardValidation(walk);
        return result;
    }

    private FactorLayerValidationResultVO.FactorLayerItemVO factor(String code,
                                                                   String name,
                                                                   boolean negative) {
        FactorLayerValidationResultVO.FactorLayerItemVO result =
                new FactorLayerValidationResultVO.FactorLayerItemVO();
        result.setFactorCode(code);
        result.setFactorName(name);
        BigDecimal signal = negative ? new BigDecimal("-0.02") : new BigDecimal("0.02");
        result.setNetSpreadPct(negative ? new BigDecimal("-0.50") : new BigDecimal("0.50"));
        result.getRankIcWindows().add(window(60, 42, signal));
        result.getRankIcWindows().add(window(120, 84, signal));
        return result;
    }

    private FactorLayerValidationResultVO.RankIcWindowVO window(int days,
                                                                int validDays,
                                                                BigDecimal signal) {
        FactorLayerValidationResultVO.RankIcWindowVO result =
                new FactorLayerValidationResultVO.RankIcWindowVO();
        result.setWindowDays(days);
        result.setValidDateCount(validDays);
        result.setRankIcMean(signal);
        result.setIcir(signal);
        return result;
    }
}
