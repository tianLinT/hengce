package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantCandidateRankSnapshotDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantCandidateRankSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.CandidateForwardValidationVO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantCandidateForwardValidationServiceTest {

    @Mock
    private QuantCandidateRankSnapshotDao snapshotDao;
    @InjectMocks
    private QuantCandidateForwardValidationService service;

    @Test
    void summaryMustUseMaturedExcessAndKeepChallengerAsSideObservation() {
        LocalDate date = LocalDate.now().minusDays(30);
        QuantCandidateRankSnapshotEntity first = row(date, "银行", "1.00", "2.00", "1.00");
        first.setChallengerPredictionPct(new BigDecimal("0.80"));
        first.setChallengerModelVersion("ridge-test");
        QuantCandidateRankSnapshotEntity second = row(date, "软件", "-2.00", "-1.00", "1.00");
        second.setChallengerPredictionPct(new BigDecimal("-0.20"));
        when(snapshotDao.selectForwardValidationRows(eq("STOCK"), any(LocalDate.class)))
                .thenReturn(Arrays.asList(first, second));

        CandidateForwardValidationVO result = service.summary("STOCK", 180);

        assertEquals(1, result.getSnapshotDays());
        assertEquals(2, result.getSelectedCount());
        assertEquals(0, result.getHorizons().get(0).getHitRatePct().compareTo(new BigDecimal("50.0000")));
        assertEquals(0, result.getHorizons().get(0).getAverageExcessPct().compareTo(new BigDecimal("-0.5000")));
        assertEquals(2, result.getChallenger().getSampleCount());
        assertEquals(0, result.getChallenger().getDirectionHitRatePct().compareTo(new BigDecimal("100.0000")));
        assertEquals("样本积累中", result.getConclusion());
    }

    @Test
    void emptySnapshotsMustStayInWaitingState() {
        when(snapshotDao.selectForwardValidationRows(eq("ETF"), any(LocalDate.class)))
                .thenReturn(Collections.emptyList());

        CandidateForwardValidationVO result = service.summary("ETF", 90);

        assertEquals("等待正式样本", result.getConclusion());
        assertEquals(0, result.getSelectedCount());
        assertTrue(result.getNote().contains("18:00"));
    }

    @Test
    void summaryMustNotMixPreviousStrategyVersionIntoCurrentEvidence() {
        LocalDate oldDate = LocalDate.now().minusDays(40);
        LocalDate currentDate = LocalDate.now().minusDays(20);
        QuantCandidateRankSnapshotEntity oldFirst = row(oldDate, "银行", "5", "6", "1");
        QuantCandidateRankSnapshotEntity oldSecond = row(oldDate, "软件", "4", "5", "1");
        oldFirst.setStrategyVersionId(1L);
        oldSecond.setStrategyVersionId(1L);
        QuantCandidateRankSnapshotEntity current = row(currentDate, "医药", "-1", "0", "1");
        current.setStrategyVersionId(2L);
        when(snapshotDao.selectForwardValidationRows(eq("STOCK"), any(LocalDate.class)))
                .thenReturn(Arrays.asList(oldFirst, oldSecond, current));

        CandidateForwardValidationVO result = service.summary("STOCK", 180);

        assertEquals(2L, result.getStrategyVersionId());
        assertEquals(1, result.getSelectedCount());
        assertEquals(2, result.getExcludedOtherVersionCount());
        assertEquals(1, result.getSnapshotDays());
        assertEquals(0, result.getHorizons().get(0).getAverageExcessPct().compareTo(new BigDecimal("-1.0000")));
    }

    @Test
    void scoreIndustryAndFactorShiftMustTriggerDriftAlert() {
        LocalDate firstDate = LocalDate.now().minusDays(60);
        List<QuantCandidateRankSnapshotEntity> rows = new ArrayList<>();
        for (int index = 0; index < 30; index++) {
            boolean recent = index >= 10;
            QuantCandidateRankSnapshotEntity row = row(firstDate.plusDays(index),
                    recent ? "软件" : "银行", "1", "2", "1");
            row.setStrategyVersionId(7L);
            row.setStableRecommendationScore(new BigDecimal(recent ? "80" : "50"));
            row.setFactorScoreJson(recent
                    ? "{\"TREND\":80,\"MOMENTUM\":80,\"VOLUME\":80,\"RISK\":80,\"STABILITY\":80}"
                    : "{\"TREND\":20,\"MOMENTUM\":20,\"VOLUME\":20,\"RISK\":20,\"STABILITY\":20}");
            rows.add(row);
        }
        when(snapshotDao.selectForwardValidationRows(eq("STOCK"), any(LocalDate.class))).thenReturn(rows);

        CandidateForwardValidationVO result = service.summary("STOCK", 180);

        assertEquals("ALERT", result.getDrift().getStatus());
        assertEquals(20, result.getDrift().getRecentWindowDays());
        assertEquals(10, result.getDrift().getBaselineWindowDays());
        assertEquals(0, result.getDrift().getRecommendationScoreShift().compareTo(new BigDecimal("30.0000")));
        assertEquals(0, result.getDrift().getIndustryDistributionShiftPct().compareTo(new BigDecimal("100.0000")));
        assertEquals("ALERT", result.getDrift().getFactors().get(0).getStatus());
        assertEquals(0, result.getDrift().getFactors().get(0).getAverageScoreShiftPct()
                .compareTo(new BigDecimal("60.0000")));
    }

    @Test
    void factorRankIcDecayMustTriggerAlertEvenWhenExposureDistributionIsStable() {
        LocalDate firstDate = LocalDate.now().minusDays(60);
        List<QuantCandidateRankSnapshotEntity> rows = new ArrayList<>();
        for (int index = 0; index < 30; index++) {
            boolean recent = index >= 10;
            int sequence = index % 10 + 1;
            QuantCandidateRankSnapshotEntity row = row(firstDate.plusDays(index), "银行", "0", "1", "1");
            row.setStrategyVersionId(8L);
            row.setStableRecommendationScore(new BigDecimal("50"));
            row.setFactorScoreJson("{\"TREND\":" + sequence * 10 + "}");
            row.setForward5ExcessPct(new BigDecimal(recent ? -sequence : sequence));
            rows.add(row);
        }
        when(snapshotDao.selectForwardValidationRows(eq("STOCK"), any(LocalDate.class))).thenReturn(rows);

        CandidateForwardValidationVO result = service.summary("STOCK", 180);
        CandidateForwardValidationVO.FactorDriftVO trend = result.getDrift().getFactors().get(0);

        assertEquals(0, trend.getAverageScoreShiftPct().compareTo(new BigDecimal("0.0000")));
        assertEquals(10, trend.getBaselineOutcomeSampleCount());
        assertEquals(20, trend.getRecentOutcomeSampleCount());
        assertEquals(0, trend.getBaselineOutcomeRankIc().compareTo(new BigDecimal("1.0000")));
        assertEquals(0, trend.getRecentOutcomeRankIc().compareTo(new BigDecimal("-1.0000")));
        assertEquals(0, trend.getOutcomeRankIcChange().compareTo(new BigDecimal("-2.0000")));
        assertEquals("ALERT", trend.getStatus());
        assertEquals("ALERT", result.getDrift().getStatus());
    }

    @Test
    void legacySnapshotsWithoutFactorExposureMustNotCreateFalseFactorAlert() {
        LocalDate firstDate = LocalDate.now().minusDays(60);
        List<QuantCandidateRankSnapshotEntity> rows = new ArrayList<>();
        for (int index = 0; index < 30; index++) {
            QuantCandidateRankSnapshotEntity row = row(firstDate.plusDays(index), "银行", "0", "1", "1");
            row.setStableRecommendationScore(new BigDecimal("50"));
            rows.add(row);
        }
        when(snapshotDao.selectForwardValidationRows(eq("STOCK"), any(LocalDate.class))).thenReturn(rows);

        CandidateForwardValidationVO result = service.summary("STOCK", 180);

        assertEquals("STABLE", result.getDrift().getStatus());
        assertEquals(0, result.getDrift().getFactorCoveredCount());
        assertEquals(30, result.getDrift().getFactorMissingCount());
        assertTrue(result.getDrift().getFactors().stream()
                .allMatch(item -> "INSUFFICIENT".equals(item.getStatus())));
    }

    private QuantCandidateRankSnapshotEntity row(LocalDate date, String industry,
                                                  String excess, String stockReturn, String benchmark) {
        QuantCandidateRankSnapshotEntity row = new QuantCandidateRankSnapshotEntity();
        row.setQuoteDate(date);
        row.setIndustryName(industry);
        row.setForward5ExcessPct(new BigDecimal(excess));
        row.setForward5ReturnPct(new BigDecimal(stockReturn));
        row.setForward5BenchmarkPct(new BigDecimal(benchmark));
        row.setForward5BenchmarkType("INDUSTRY");
        row.setForward20ExcessPct(new BigDecimal(excess));
        return row;
    }
}
