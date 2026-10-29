package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantCandidateRankSnapshotDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantCandidateManualReviewDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantCandidateManualReviewEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantCandidateRankSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.CandidateForwardValidationVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantMarketService;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantCandidateForwardValidationServiceTest {

    @Mock
    private QuantCandidateRankSnapshotDao snapshotDao;
    @Mock
    private QuantCandidateManualReviewDao manualReviewDao;
    @Mock
    private QuantMarketService quantMarketService;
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
        assertEquals(0, result.getHorizons().get(0).getPendingCount());
        assertEquals(0, result.getHorizons().get(0).getMaturityPct().compareTo(new BigDecimal("100.0000")));
        assertEquals(48, result.getHorizons().get(0).getRemainingToMinimumCount());
        assertEquals(false, result.getHorizons().get(0).getSampleQualified());
        assertEquals(2, result.getHorizons().get(1).getPendingCount());
        assertEquals(0, result.getHorizons().get(1).getMaturityPct().compareTo(BigDecimal.ZERO));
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
    void summaryMustIgnoreFutureDatedSnapshotsReturnedByStorage() {
        LocalDate currentDate = LocalDate.now().minusDays(2);
        QuantCandidateRankSnapshotEntity current = row(currentDate, "银行", "1", "2", "1");
        current.setStrategyVersionId(21L);
        QuantCandidateRankSnapshotEntity future = row(LocalDate.now().plusDays(1), "软件", "9", "10", "1");
        future.setStrategyVersionId(21L);
        when(snapshotDao.selectForwardValidationRows(eq("STOCK"), any(LocalDate.class)))
                .thenReturn(Arrays.asList(current, future));

        CandidateForwardValidationVO result = service.summary("STOCK", 180);

        assertEquals(1, result.getSelectedCount());
        assertEquals(1, result.getSnapshotDays());
        assertEquals(currentDate, result.getStartDate());
        assertEquals(currentDate, result.getEndDate());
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
    void summaryMustNotMixDifferentFactorConfigWithinSameStrategyVersion() {
        LocalDate oldDate = LocalDate.now().minusDays(40);
        LocalDate latestDate = LocalDate.now().minusDays(20);
        QuantCandidateRankSnapshotEntity oldCurrent = row(oldDate, "银行", "1", "2", "1");
        QuantCandidateRankSnapshotEntity oldOther = row(oldDate, "软件", "9", "10", "1");
        QuantCandidateRankSnapshotEntity latestFirst = row(latestDate, "医药", "2", "3", "1");
        QuantCandidateRankSnapshotEntity latestSecond = row(latestDate, "电力", "3", "4", "1");
        for (QuantCandidateRankSnapshotEntity item :
                Arrays.asList(oldCurrent, oldOther, latestFirst, latestSecond)) item.setStrategyVersionId(3L);
        oldCurrent.setFactorScoreJson(factorScores("config-a"));
        oldOther.setFactorScoreJson(factorScores("config-b"));
        latestFirst.setFactorScoreJson(factorScores("config-a"));
        latestSecond.setFactorScoreJson(factorScores("config-a"));
        when(snapshotDao.selectForwardValidationRows(eq("STOCK"), any(LocalDate.class)))
                .thenReturn(Arrays.asList(oldCurrent, oldOther, latestFirst, latestSecond));

        CandidateForwardValidationVO result = service.summary("STOCK", 180);

        assertEquals(3L, result.getStrategyVersionId());
        assertEquals("config-a", result.getFactorConfigFingerprint());
        assertEquals(3, result.getSelectedCount());
        assertEquals(1, result.getExcludedOtherConfigCount());
        assertEquals(0, result.getExcludedOtherVersionCount());
        assertEquals(2, result.getSnapshotDays());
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

    @Test
    void latestTwoWeekTrialMustSelectAtMostOneStockPerIndustry() {
        LocalDate oldDate = LocalDate.now().minusDays(20);
        LocalDate latestDate = LocalDate.now().minusDays(2);
        List<QuantCandidateRankSnapshotEntity> rows = new ArrayList<>();
        rows.add(trialRow(oldDate, 99L, "旧行业", 1, true));
        rows.add(trialRow(latestDate, 1L, "银行", 1, true));
        rows.add(trialRow(latestDate, 2L, "银行", 2, true));
        rows.add(trialRow(latestDate, 3L, "软件", 3, true));
        rows.add(trialRow(latestDate, 4L, "医药", 4, true));
        rows.add(trialRow(latestDate, 5L, "电力", 5, true));
        rows.add(trialRow(latestDate, 6L, "食品", 6, false));
        rows.forEach(item -> item.setStrategyVersionId(12L));
        when(snapshotDao.selectForwardValidationRows(eq("STOCK"), any(LocalDate.class))).thenReturn(rows);
        List<QuantSecurityEntity> securities = new ArrayList<>();
        for (long id = 1; id <= 6; id++) {
            QuantSecurityEntity security = new QuantSecurityEntity();
            security.setSecurityId(id);
            security.setSymbol("00000" + id + ".SZ");
            security.setSecurityName("测试股票" + id);
            securities.add(security);
        }
        when(quantMarketService.getSecurities(any())).thenReturn(securities);

        CandidateForwardValidationVO result = service.summary("STOCK", 180);
        CandidateForwardValidationVO.TwoWeekTrialVO trial = result.getTwoWeekTrial();

        assertEquals(latestDate, trial.getSnapshotDate());
        assertEquals(5, trial.getSelectedCount());
        assertEquals(5, trial.getIndustryCount());
        assertEquals(4, trial.getMaturedCount());
        assertEquals("PARTIAL", trial.getStatus());
        assertEquals(0, trial.getMaturityPct().compareTo(new BigDecimal("80.0000")));
        assertEquals(0, trial.getAverageExcessPct().compareTo(new BigDecimal("1.0000")));
        assertFalse(trial.getPositions().stream().anyMatch(item -> Long.valueOf(2L).equals(item.getSecurityId())));
        assertFalse(trial.getPositions().stream().anyMatch(item -> Long.valueOf(99L).equals(item.getSecurityId())));
        assertEquals("测试股票1", trial.getPositions().get(0).getSecurityName());
    }

    @Test
    void twoWeekTrialMustStayObservingBeforeTenDayOutcomeMatures() {
        LocalDate latestDate = LocalDate.now().minusDays(1);
        QuantCandidateRankSnapshotEntity bank = trialRow(latestDate, 1L, "银行", 1, false);
        QuantCandidateRankSnapshotEntity software = trialRow(latestDate, 2L, "软件", 2, false);
        bank.setStrategyVersionId(13L);
        software.setStrategyVersionId(13L);
        when(snapshotDao.selectForwardValidationRows(eq("STOCK"), any(LocalDate.class)))
                .thenReturn(Arrays.asList(bank, software));

        CandidateForwardValidationVO.TwoWeekTrialVO trial = service.summary("STOCK", 180).getTwoWeekTrial();

        assertEquals("OBSERVING", trial.getStatus());
        assertEquals(0, trial.getMaturedCount());
        assertEquals(2, trial.getPositions().size());
        assertTrue(trial.getPositions().stream().allMatch(item -> "OBSERVING".equals(item.getStatus())));
        assertTrue(trial.getNote().contains("不产生真实委托"));
    }

    @Test
    void latestCompletedTrialMustRemainVisibleWhileNewestBasketIsObserving() {
        LocalDate completedDate = LocalDate.now().minusDays(20);
        LocalDate currentDate = LocalDate.now().minusDays(1);
        QuantCandidateRankSnapshotEntity completedBank = trialRow(completedDate, 1L, "银行", 1, true);
        QuantCandidateRankSnapshotEntity completedSoftware = trialRow(completedDate, 2L, "软件", 2, true);
        QuantCandidateRankSnapshotEntity currentMedicine = trialRow(currentDate, 3L, "医药", 1, false);
        for (QuantCandidateRankSnapshotEntity row : Arrays.asList(completedBank, completedSoftware, currentMedicine)) {
            row.setStrategyVersionId(14L);
        }
        when(snapshotDao.selectForwardValidationRows(eq("STOCK"), any(LocalDate.class)))
                .thenReturn(Arrays.asList(completedBank, completedSoftware, currentMedicine));

        CandidateForwardValidationVO result = service.summary("STOCK", 180);

        assertEquals(currentDate, result.getTwoWeekTrial().getSnapshotDate());
        assertEquals("OBSERVING", result.getTwoWeekTrial().getStatus());
        assertEquals(completedDate, result.getLatestCompletedTwoWeekTrial().getSnapshotDate());
        assertEquals("COMPLETED", result.getLatestCompletedTwoWeekTrial().getStatus());
        assertEquals(2, result.getLatestCompletedTwoWeekTrial().getMaturedCount());
        assertTrue(result.getLatestCompletedTwoWeekTrial().getNote().contains("最近一期"));
    }

    @Test
    void manualReviewOutcomeShouldGroupForwardPerformanceByHumanDecision() {
        LocalDate date = LocalDate.now().minusDays(30);
        QuantCandidateRankSnapshotEntity reviewed = row(date, "银行", "2", "3", "1");
        reviewed.setSecurityId(1L);
        reviewed.setStrategyVersionId(15L);
        reviewed.setForward10ExcessPct(new BigDecimal("1.5"));
        reviewed.setForward20ExcessPct(new BigDecimal("0.5"));
        QuantCandidateRankSnapshotEntity skipped = row(date, "软件", "-3", "-2", "1");
        skipped.setSecurityId(2L);
        skipped.setStrategyVersionId(15L);
        skipped.setForward10ExcessPct(new BigDecimal("-1.0"));
        skipped.setForward20ExcessPct(new BigDecimal("-2.0"));
        when(snapshotDao.selectForwardValidationRows(eq("STOCK"), any(LocalDate.class)))
                .thenReturn(Arrays.asList(reviewed, skipped));
        when(manualReviewDao.selectByDateRange(eq(1001L), eq("STOCK"), any(LocalDate.class)))
                .thenReturn(Arrays.asList(review(date, 1L, "REVIEWED"), review(date, 2L, "SKIP")));

        CandidateForwardValidationVO result = service.summary(1001L, "STOCK", 180);

        assertEquals(2, result.getManualReviewOutcome().getReviewedCount());
        assertEquals(2, result.getManualReviewOutcome().getStatuses().size());
        CandidateForwardValidationVO.ManualReviewStatusOutcomeVO reviewedGroup =
                result.getManualReviewOutcome().getStatuses().get(0);
        CandidateForwardValidationVO.ManualReviewStatusOutcomeVO skippedGroup =
                result.getManualReviewOutcome().getStatuses().get(1);
        assertEquals("REVIEWED", reviewedGroup.getReviewStatus());
        assertEquals(0, reviewedGroup.getForward5AverageExcessPct().compareTo(new BigDecimal("2.0000")));
        assertEquals(0, reviewedGroup.getForward5HitRatePct().compareTo(new BigDecimal("100.0000")));
        assertEquals("SKIP", skippedGroup.getReviewStatus());
        assertEquals(0, skippedGroup.getForward5AverageExcessPct().compareTo(new BigDecimal("-3.0000")));
        assertEquals(0, skippedGroup.getForward5HitRatePct().compareTo(BigDecimal.ZERO));
    }

    @Test
    void manualReviewOutcomeShouldJudgeWhetherHumanReviewImprovesForwardResult() {
        LocalDate date = LocalDate.now().minusDays(30);
        List<QuantCandidateRankSnapshotEntity> rows = new ArrayList<>();
        List<QuantCandidateManualReviewEntity> reviews = new ArrayList<>();
        for (long id = 1; id <= 5; id++) {
            QuantCandidateRankSnapshotEntity row = row(date, "银行", "1", "2", "1");
            row.setSecurityId(id);
            row.setStrategyVersionId(16L);
            row.setForward10ExcessPct(new BigDecimal("1.2000"));
            row.setForward20ExcessPct(new BigDecimal("1.0000"));
            rows.add(row);
            reviews.add(review(date, id, "REVIEWED"));
        }
        for (long id = 6; id <= 10; id++) {
            QuantCandidateRankSnapshotEntity row = row(date, "软件", "-1", "0", "1");
            row.setSecurityId(id);
            row.setStrategyVersionId(16L);
            row.setForward10ExcessPct(new BigDecimal("-0.8000"));
            row.setForward20ExcessPct(new BigDecimal("-1.0000"));
            rows.add(row);
            reviews.add(review(date, id, "SKIP"));
        }
        when(snapshotDao.selectForwardValidationRows(eq("STOCK"), any(LocalDate.class))).thenReturn(rows);
        when(manualReviewDao.selectByDateRange(eq(1001L), eq("STOCK"), any(LocalDate.class))).thenReturn(reviews);

        CandidateForwardValidationVO.ManualReviewOutcomeVO outcome =
                service.summary(1001L, "STOCK", 180).getManualReviewOutcome();

        assertEquals("POSITIVE", outcome.getOutcomeStatus());
        assertEquals("复核有效", outcome.getOutcomeStatusLabel());
        assertEquals(20, outcome.getEvaluationHorizonDays());
        assertEquals(0, outcome.getReviewedVsSkippedExcessDiffPct().compareTo(new BigDecimal("2.0000")));
        assertTrue(outcome.getNote().contains("相对暂不考虑组更优"));
    }

    @Test
    void manualReviewOutcomeShouldExposeWrongReviewedAndMissedStrongCases() {
        LocalDate date = LocalDate.now().minusDays(30);
        List<QuantCandidateRankSnapshotEntity> rows = new ArrayList<>();
        List<QuantCandidateManualReviewEntity> reviews = new ArrayList<>();
        for (long id = 1; id <= 5; id++) {
            QuantCandidateRankSnapshotEntity row = row(date, "银行", id == 1 ? "-2" : "1", "2", "1");
            row.setSecurityId(id);
            row.setRankNo((int) id);
            row.setStrategyVersionId(17L);
            row.setForward20ExcessPct(new BigDecimal(id == 1 ? "-2.0000" : "1.0000"));
            rows.add(row);
            reviews.add(review(date, id, "REVIEWED"));
        }
        for (long id = 6; id <= 10; id++) {
            QuantCandidateRankSnapshotEntity row = row(date, "软件", id == 6 ? "3" : "-1", "0", "1");
            row.setSecurityId(id);
            row.setRankNo((int) id);
            row.setStrategyVersionId(17L);
            row.setForward20ExcessPct(new BigDecimal(id == 6 ? "3.0000" : "-1.0000"));
            rows.add(row);
            reviews.add(review(date, id, "SKIP"));
        }
        when(snapshotDao.selectForwardValidationRows(eq("STOCK"), any(LocalDate.class))).thenReturn(rows);
        when(manualReviewDao.selectByDateRange(eq(1001L), eq("STOCK"), any(LocalDate.class))).thenReturn(reviews);

        CandidateForwardValidationVO.ManualReviewOutcomeVO outcome =
                service.summary(1001L, "STOCK", 180).getManualReviewOutcome();

        assertEquals(2, outcome.getExceptions().size());
        assertEquals("MISSED_STRONG", outcome.getExceptions().get(0).getExceptionType());
        assertEquals(Long.valueOf(6L), outcome.getExceptions().get(0).getSecurityId());
        assertEquals("WEAK_REVIEWED", outcome.getExceptions().get(1).getExceptionType());
        assertEquals(Long.valueOf(1L), outcome.getExceptions().get(1).getSecurityId());
        assertTrue(outcome.getExceptions().get(1).getNote().contains("复盘"));
    }

    @Test
    void attributionShouldBuildWeeklyAndMonthlyEffectiveWeakAndMissedCounts() {
        LocalDate date = LocalDate.of(2026, 9, 15);
        List<QuantCandidateRankSnapshotEntity> rows = new ArrayList<>();
        List<QuantCandidateManualReviewEntity> reviews = new ArrayList<>();
        String[] excessValues = {"2.0000", "1.2000", "0.8000", "0.1000", "-0.7000", "-1.4000"};
        for (int index = 0; index < excessValues.length; index++) {
            QuantCandidateRankSnapshotEntity item = row(date.plusDays(index % 2),
                    index < 3 ? "半导体" : "软件", excessValues[index], excessValues[index], "0");
            item.setSecurityId((long) index + 1);
            item.setStrategyVersionId(18L);
            item.setInvalidationNote(index >= 4 ? "趋势转弱" : null);
            rows.add(item);
            reviews.add(review(item.getQuoteDate(), item.getSecurityId(), index == 0 ? "WATCH" : "REVIEWED"));
        }
        when(snapshotDao.selectForwardValidationRows(eq("STOCK"), any(LocalDate.class))).thenReturn(rows);
        when(manualReviewDao.selectByDateRange(eq(1001L), eq("STOCK"), any(LocalDate.class))).thenReturn(reviews);

        CandidateForwardValidationVO.RecommendationAttributionVO attribution =
                service.summary(1001L, "STOCK", 180).getAttribution();

        assertEquals(1, attribution.getWeekly().size());
        assertEquals(1, attribution.getMonthly().size());
        CandidateForwardValidationVO.AttributionPeriodVO week = attribution.getWeekly().get(0);
        assertEquals(20, week.getEvaluationHorizonDays());
        assertEquals(6, week.getMaturedCount());
        assertEquals(3, week.getEffectiveCount());
        assertEquals(2, week.getWeakSelectedCount());
        assertEquals(1, week.getMissedStrongCount());
        assertEquals("有效推荐占优", week.getConclusion());
        assertEquals("半导体", week.getEffectiveIndustries().get(0).getName());
        assertEquals("趋势转弱", week.getWeakReasons().get(0).getName());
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

    private QuantCandidateRankSnapshotEntity trialRow(LocalDate date, Long securityId,
                                                       String industry, int rank, boolean matured) {
        QuantCandidateRankSnapshotEntity row = row(date, industry, "1", "2", "1");
        row.setSnapshotId(securityId);
        row.setSecurityId(securityId);
        row.setRankNo(rank);
        row.setQuoteClose(new BigDecimal("10.0000"));
        row.setStableRecommendationScore(new BigDecimal(80 - rank));
        if (matured) {
            row.setForward10TradeDate(date.plusDays(14));
            row.setForward10ReturnPct(new BigDecimal("2.0000"));
            row.setForward10BenchmarkPct(new BigDecimal("1.0000"));
            row.setForward10ExcessPct(new BigDecimal("1.0000"));
            row.setForward10BenchmarkType("INDUSTRY");
        }
        return row;
    }

    private QuantCandidateManualReviewEntity review(LocalDate date, Long securityId, String status) {
        QuantCandidateManualReviewEntity review = new QuantCandidateManualReviewEntity();
        review.setQuoteDate(date);
        review.setSecurityId(securityId);
        review.setReviewStatus(status);
        return review;
    }

    private String factorScores(String fingerprint) {
        return "{\"TREND\":50,\"_c\":{\"fp\":\"" + fingerprint + "\"}}";
    }
}
