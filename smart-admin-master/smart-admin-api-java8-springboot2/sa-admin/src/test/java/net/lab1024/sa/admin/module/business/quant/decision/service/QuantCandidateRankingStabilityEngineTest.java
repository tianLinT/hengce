package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantCandidateRankSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantCandidateVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantCandidateRankingStabilityEngineTest {

    private final QuantCandidateRankingStabilityEngine engine = new QuantCandidateRankingStabilityEngine();

    @Test
    void integratesFiveTenAndTwentyDayEvidenceIntoCandidateScore() {
        QuantCandidateVO trend = candidate(1L, 80, 20, 3);
        QuantCandidateVO fundamental = candidate(2L, 80, 3, 10);
        List<QuantCandidateVO> candidates = new ArrayList<>(Arrays.asList(fundamental, trend));

        QuantCandidateRankingStabilityEngine.Result result = engine.rank(
                candidates, config(), validation(false), Collections.emptyMap(), true);

        assertTrue(result.isMultiHorizonAvailable());
        assertEquals(3, result.getHorizonEvidences().size());
        assertEquals(LocalDate.of(2022, 1, 4), result.getHorizonEvidences().get(0).getEvidenceStartDate());
        assertEquals(LocalDate.of(2026, 8, 28), result.getHorizonEvidences().get(0).getDataCutoffDate());
        assertTrue(result.getHorizonEvidences().get(0).getDisclaimer().contains("不代表未来收益"));
        assertEquals(Long.valueOf(1L), candidates.get(0).getSecurityId());
        assertEquals(3, candidates.get(0).getHorizonScores().size());
        assertNotNull(candidates.get(0).getMultiHorizonScore());
    }

    @Test
    void newCandidateIsObservedAndReceivesLimitedTurnoverPenalty() {
        QuantCandidateVO candidate = candidate(1L, 80, 18, 5);

        engine.rank(new ArrayList<>(Collections.singletonList(candidate)),
                config(), validation(false), Collections.emptyMap(), true);

        assertEquals("OBSERVING", candidate.getStabilityStatus());
        assertEquals(Integer.valueOf(1), candidate.getObservationDays());
        assertEquals(0, new BigDecimal("3.00").compareTo(candidate.getTurnoverPenalty()));
        assertTrue(candidate.getInvalidationReasons().stream().anyMatch(item -> item.contains("观察不足")));
    }

    @Test
    void previousSelectedCandidateGetsContinuityCreditAndObservationHistory() {
        QuantCandidateVO candidate = candidate(1L, 80, 18, 5);
        Map<Long, List<QuantCandidateRankSnapshotEntity>> history = new HashMap<>();
        history.put(1L, Arrays.asList(snapshot(1L, LocalDate.of(2026, 8, 28), 3, true, "77"),
                snapshot(1L, LocalDate.of(2026, 8, 27), 4, true, "76")));

        engine.rank(new ArrayList<>(Collections.singletonList(candidate)),
                config(), validation(false), history, true);

        assertEquals(Integer.valueOf(3), candidate.getObservationDays());
        assertEquals(Integer.valueOf(3), candidate.getPreviousRank());
        assertEquals(0, BigDecimal.ZERO.compareTo(candidate.getTurnoverPenalty()));
        assertEquals("STABLE", candidate.getStabilityStatus());
    }

    @Test
    void weakTopKResultsLowerConfidenceAndExposeInvalidationReason() {
        QuantCandidateVO candidate = candidate(1L, 80, 18, 5);
        Map<Long, List<QuantCandidateRankSnapshotEntity>> history = new HashMap<>();
        history.put(1L, Collections.singletonList(
                snapshot(1L, LocalDate.of(2026, 8, 28), 1, false, "80")));

        engine.rank(new ArrayList<>(Collections.singletonList(candidate)),
                config(), validation(true), history, true);

        assertEquals("NEGATIVE_EVIDENCE", candidate.getStabilityStatus());
        assertTrue(candidate.getRecommendationConfidence().compareTo(new BigDecimal("60")) <= 0);
        assertTrue(candidate.getInvalidationReasons().stream().anyMatch(item -> item.contains("扣费后表现偏弱")));
    }

    @Test
    void rankingIsIndependentFromCandidateInputOrder() {
        List<QuantCandidateVO> left = new ArrayList<>(Arrays.asList(
                candidate(1L, 82, 18, 4), candidate(2L, 80, 8, 9), candidate(3L, 78, 12, 6)));
        List<QuantCandidateVO> right = new ArrayList<>(Arrays.asList(
                candidate(3L, 78, 12, 6), candidate(1L, 82, 18, 4), candidate(2L, 80, 8, 9)));

        engine.rank(left, config(), validation(false), Collections.emptyMap(), true);
        engine.rank(right, config(), validation(false), Collections.emptyMap(), true);

        assertEquals(ids(left), ids(right));
    }

    @Test
    void redistributedTechnicalWeightsMustNormalizeByActualFactorMaximum() {
        QuantCandidateVO redistributed = candidate(2L, 80, 15, 0);
        redistributed.setTrendMaxScore(30);

        BigDecimal normalized = engine.normalizedFactorScore(redistributed, config(), "TREND");

        assertEquals(0, new BigDecimal("50.00000000").compareTo(normalized));
    }

    private FactorLayerValidationResultVO validation(boolean weak) {
        FactorLayerValidationResultVO result = new FactorLayerValidationResultVO();
        result.setStartDate(LocalDate.of(2022, 1, 4));
        result.setEndDate(LocalDate.of(2026, 8, 28));
        result.setRoundTripCostRate(new BigDecimal("0.003"));
        for (Integer horizon : Arrays.asList(5, 10, 20)) {
            FactorLayerValidationResultVO.HorizonValidationVO item =
                    new FactorLayerValidationResultVO.HorizonValidationVO();
            item.setHoldingDays(horizon);
            item.setValidDateCount(60);
            item.setTopKCount(10);
            item.setTopKGrossReturnPct(weak ? new BigDecimal("-0.20") : new BigDecimal("2.00"));
            item.setTopKNetReturnPct(weak ? new BigDecimal("-0.50") : new BigDecimal("1.70"));
            item.setTopKTurnoverPct(new BigDecimal("35"));
            item.setFactors(new ArrayList<>());
            item.getFactors().add(factor("TOTAL", "0.030", "0.30", "55"));
            item.getFactors().add(factor("TREND", "0.060", "0.60", "62"));
            item.getFactors().add(factor("MOMENTUM", "0.030", "0.30", "56"));
            item.getFactors().add(factor("VOLUME", "0.025", "0.25", "55"));
            item.getFactors().add(factor("RISK", "0.020", "0.20", "54"));
            item.getFactors().add(factor("STABILITY", "0.020", "0.20", "54"));
            item.getFactors().add(factor("FUNDAMENTAL", "-0.030", "-0.30", "42"));
            result.getHorizonResults().add(item);
        }
        return result;
    }

    private FactorLayerValidationResultVO.FactorLayerItemVO factor(
            String code, String rankIc, String icir, String positiveRate) {
        FactorLayerValidationResultVO.FactorLayerItemVO factor =
                new FactorLayerValidationResultVO.FactorLayerItemVO();
        factor.setFactorCode(code);
        factor.setRankIcMean(new BigDecimal(rankIc));
        factor.setIcir(new BigDecimal(icir));
        factor.setPositiveIcRatePct(new BigDecimal(positiveRate));
        return factor;
    }

    private QuantCandidateVO candidate(Long id, int rawScore, int trendScore, int fundamentalScore) {
        QuantCandidateVO candidate = new QuantCandidateVO();
        candidate.setSecurityId(id);
        candidate.setTotalScore(rawScore);
        candidate.setRecommendationScore(BigDecimal.valueOf(rawScore));
        candidate.setCrossSectionStatus("AVAILABLE");
        candidate.setTrendScore(trendScore);
        candidate.setTrendMaxScore(20);
        candidate.setMomentumScore(10);
        candidate.setMomentumMaxScore(15);
        candidate.setVolumeScore(8);
        candidate.setVolumeMaxScore(15);
        candidate.setRiskScore(8);
        candidate.setRiskMaxScore(15);
        candidate.setStabilityScore(12);
        candidate.setStabilityMaxScore(25);
        candidate.setFundamentalScore(fundamentalScore);
        candidate.setFundamentalMaxScore(10);
        return candidate;
    }

    private QuantFactorConfigEntity config() {
        QuantFactorConfigEntity config = new QuantFactorConfigEntity();
        config.setTrendWeight(20);
        config.setMomentumWeight(15);
        config.setVolumeWeight(15);
        config.setRiskWeight(15);
        config.setStabilityWeight(25);
        config.setFundamentalWeight(10);
        return config;
    }

    private QuantCandidateRankSnapshotEntity snapshot(Long id, LocalDate date, int rank,
                                                       boolean selected, String score) {
        QuantCandidateRankSnapshotEntity item = new QuantCandidateRankSnapshotEntity();
        item.setSecurityId(id);
        item.setQuoteDate(date);
        item.setRankNo(rank);
        item.setSelectedFlag(selected);
        item.setStableRecommendationScore(new BigDecimal(score));
        return item;
    }

    private List<Long> ids(List<QuantCandidateVO> candidates) {
        List<Long> result = new ArrayList<>();
        for (QuantCandidateVO candidate : candidates) result.add(candidate.getSecurityId());
        return result;
    }
}
