package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchChampionForwardResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchPortfolioObservationVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchPromotionReadinessVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantResearchPromotionReadinessEvaluatorTest {

    private final QuantResearchPromotionReadinessEvaluator evaluator =
            new QuantResearchPromotionReadinessEvaluator();

    @Test
    void shouldAllowManualReviewOnlyAfterAllSixtyDayGatesPass() {
        ResearchPromotionReadinessVO result = evaluator.evaluate(9L, readySource());

        assertTrue(result.getEligibleForReview());
        assertEquals("READY_FOR_MANUAL_REVIEW", result.getReadinessStatus());
        assertTrue(result.getGates().stream().allMatch(ResearchPromotionReadinessVO.GateVO::getPassed));
        assertFalse(result.getProductionChangeApplied());
        assertFalse(result.getOrdersCreated());
    }

    @Test
    void shouldBlockWhenAnyPortfolioHorizonIsNotPositive() {
        ResearchChampionForwardResultVO source = readySource();
        source.getPortfolioObservation().getHorizons().get(0)
                .setAverageRelativeReturnPct(new BigDecimal("-0.01"));

        ResearchPromotionReadinessVO result = evaluator.evaluate(9L, source);

        assertFalse(result.getEligibleForReview());
        assertEquals("BLOCKED", result.getReadinessStatus());
        assertFalse(result.getGates().stream()
                .filter(item -> "PORTFOLIO_T5".equals(item.getGateCode()))
                .findFirst().get().getPassed());
    }

    @Test
    void shouldWaitInsteadOfApprovingEarlyEvidence() {
        ResearchChampionForwardResultVO source = readySource();
        source.setAvailableDateCount(20);
        source.setCheckpointStatus("CHECKPOINT_20_POSITIVE");

        ResearchPromotionReadinessVO result = evaluator.evaluate(9L, source);

        assertFalse(result.getEligibleForReview());
        assertEquals("WAITING_DATA", result.getReadinessStatus());
    }

    @Test
    void shouldBlockInsteadOfFailingWhenPortfolioHorizonsAreMissing() {
        ResearchChampionForwardResultVO source = readySource();
        source.getPortfolioObservation().setHorizons(null);

        ResearchPromotionReadinessVO result = evaluator.evaluate(9L, source);

        assertFalse(result.getEligibleForReview());
        assertEquals("BLOCKED", result.getReadinessStatus());
        assertEquals(3, result.getGates().stream()
                .filter(item -> item.getGateCode().startsWith("PORTFOLIO_T"))
                .filter(item -> !Boolean.TRUE.equals(item.getPassed()))
                .count());
    }

    @Test
    void shouldInvalidatePreviouslyEligibleEvidenceWhenMarketAdvances() {
        ResearchChampionForwardResultVO source = readySource();
        ResearchPromotionReadinessVO result = evaluator.evaluate(9L, source);

        evaluator.applyEvidenceFreshness(result, source,
                LocalDate.of(2026, 10, 30), 3);

        assertFalse(result.getEligibleForReview());
        assertFalse(result.getEvidenceFresh());
        assertEquals("EVIDENCE_STALE", result.getReadinessStatus());
        assertEquals("EVIDENCE_INVALID", result.getGovernanceStage());
        assertFalse(result.getGates().stream()
                .filter(item -> "EVIDENCE_FRESHNESS".equals(item.getGateCode()))
                .findFirst().get().getPassed());
    }

    @Test
    void shouldKeepEvidenceEligibleWithinOneTradingDay() {
        ResearchChampionForwardResultVO source = readySource();
        ResearchPromotionReadinessVO result = evaluator.evaluate(9L, source);

        evaluator.applyEvidenceFreshness(result, source,
                LocalDate.of(2026, 10, 28), 1);

        assertTrue(result.getEligibleForReview());
        assertTrue(result.getEvidenceFresh());
        assertEquals("PENDING_REVIEW", result.getGovernanceStage());
    }

    private ResearchChampionForwardResultVO readySource() {
        ResearchChampionForwardResultVO source = new ResearchChampionForwardResultVO();
        source.setBaselineValidationRunId(30L);
        source.setAvailableDateCount(60);
        source.setCheckpointStatus("CHECKPOINT_60_REVIEW");
        source.setCheckpointStatusLabel("60日检查点待人工审核");
        source.setAllHorizonsQualified(true);
        source.setTopKCount(20);
        source.setTopKIndustryCap(4);
        source.setObservationEndDate(LocalDate.of(2026, 10, 27));
        ResearchPortfolioObservationVO portfolio = new ResearchPortfolioObservationVO();
        portfolio.setPortfolioDateCount(80);
        portfolio.setFullyMatureSelectionCount(1200);
        portfolio.setAverageTurnoverPct(new BigDecimal("30.71"));
        portfolio.setMaximumIndustryConcentrationPct(new BigDecimal("20.00"));
        portfolio.getHorizons().add(horizon(5));
        portfolio.getHorizons().add(horizon(10));
        portfolio.getHorizons().add(horizon(20));
        source.setPortfolioObservation(portfolio);
        source.setChecksumProtocolVersion(QuantResearchEvidenceChecksum.PROTOCOL_VERSION);
        source.setBaselineConfigurationChecksum("baseline-configuration-checksum");
        source.setBaselineEvidenceChecksum("baseline-evidence-checksum");
        QuantResearchEvidenceChecksum.sealForward(source);
        return source;
    }

    private ResearchPortfolioObservationVO.HorizonSummaryVO horizon(int holdingDays) {
        ResearchPortfolioObservationVO.HorizonSummaryVO item =
                new ResearchPortfolioObservationVO.HorizonSummaryVO();
        item.setHoldingDays(holdingDays);
        item.setMatureDateCount(60);
        item.setAverageGrossReturnPct(new BigDecimal("1.00"));
        item.setAverageRelativeReturnPct(new BigDecimal("0.20"));
        return item;
    }
}
