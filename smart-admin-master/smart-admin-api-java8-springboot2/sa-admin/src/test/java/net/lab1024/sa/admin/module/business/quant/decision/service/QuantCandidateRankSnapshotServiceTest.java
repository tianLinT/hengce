package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantCandidateRankSnapshotDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantCandidateRankSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantCandidateVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RecommendationRankingAuditVO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantCandidateRankSnapshotServiceTest {

    @Mock
    private QuantCandidateRankSnapshotDao snapshotDao;

    @InjectMocks
    private QuantCandidateRankSnapshotService service;

    @Test
    void missingUpgradeTableMustDegradeWithoutBlockingCandidateScan() {
        when(snapshotDao.selectHistory(any(), any(), any(), any(), any(), anyList()))
                .thenThrow(new IllegalStateException("table does not exist"));

        QuantCandidateRankSnapshotService.HistoryResult result = service.load(
                7L, "ACTIVE:31", "STOCK", LocalDate.of(2026, 8, 29), Collections.singletonList(1L));

        assertFalse(result.isStorageAvailable());
        assertTrue(result.getHistories().isEmpty());
    }

    @Test
    void historyQueryMustKeepOwnerStrategyAndSecurityTypeIsolated() {
        LocalDate quoteDate = LocalDate.of(2026, 8, 29);
        QuantCandidateRankSnapshotEntity row = new QuantCandidateRankSnapshotEntity();
        row.setSecurityId(2L);
        row.setStrategyKey("ACTIVE:31");
        row.setSecurityType("ETF");
        row.setQuoteDate(quoteDate.minusDays(1));
        when(snapshotDao.selectHistory(eq(7L), eq("ACTIVE:31"), eq("ETF"),
                eq(quoteDate.minusDays(90)), eq(quoteDate.minusDays(1)), eq(Arrays.asList(2L, 3L))))
                .thenReturn(Collections.singletonList(row));

        QuantCandidateRankSnapshotService.HistoryResult result = service.load(
                7L, "ACTIVE:31", "ETF", quoteDate, Arrays.asList(2L, 3L));

        assertTrue(result.isStorageAvailable());
        assertEquals(1, result.getHistories().size());
        assertEquals(row, result.getHistories().get(2L).get(0));
    }

    @Test
    void historyMustIgnoreAnomalousFutureSnapshotReturnedByStorage() {
        LocalDate quoteDate = LocalDate.of(2026, 8, 29);
        QuantCandidateRankSnapshotEntity future = new QuantCandidateRankSnapshotEntity();
        future.setSecurityId(2L);
        future.setQuoteDate(quoteDate.plusDays(1));
        QuantCandidateRankSnapshotEntity current = new QuantCandidateRankSnapshotEntity();
        current.setSecurityId(2L);
        current.setQuoteDate(quoteDate.minusDays(1));
        when(snapshotDao.selectHistory(any(), any(), any(), any(), any(), anyList()))
                .thenReturn(Arrays.asList(future, current));

        QuantCandidateRankSnapshotService.HistoryResult result = service.load(
                7L, "ACTIVE:31", "ETF", quoteDate, Collections.singletonList(2L));

        assertTrue(result.isStorageAvailable());
        assertEquals(Collections.singletonList(current), result.getHistories().get(2L));
    }

    @Test
    void historyMustIgnoreMalformedAndOutOfWindowSnapshotsReturnedByStorage() {
        LocalDate quoteDate = LocalDate.of(2026, 8, 29);
        QuantCandidateRankSnapshotEntity missingDate = new QuantCandidateRankSnapshotEntity();
        missingDate.setSecurityId(2L);
        QuantCandidateRankSnapshotEntity tooOld = new QuantCandidateRankSnapshotEntity();
        tooOld.setSecurityId(2L);
        tooOld.setQuoteDate(quoteDate.minusDays(91));
        QuantCandidateRankSnapshotEntity unrelated = new QuantCandidateRankSnapshotEntity();
        unrelated.setSecurityId(99L);
        unrelated.setQuoteDate(quoteDate.minusDays(1));
        QuantCandidateRankSnapshotEntity valid = new QuantCandidateRankSnapshotEntity();
        valid.setSecurityId(2L);
        valid.setQuoteDate(quoteDate.minusDays(1));
        when(snapshotDao.selectHistory(any(), any(), any(), any(), any(), anyList()))
                .thenReturn(Arrays.asList(missingDate, tooOld, unrelated, valid));

        QuantCandidateRankSnapshotService.HistoryResult result = service.load(
                7L, "ACTIVE:31", "ETF", quoteDate, Collections.singletonList(2L));

        assertTrue(result.isStorageAvailable());
        assertEquals(Collections.singletonList(valid), result.getHistories().get(2L));
        assertFalse(result.getHistories().containsKey(99L));
    }

    @Test
    void historyMustBeSortedNewestFirstWhenStorageReturnsRowsOutOfOrder() {
        LocalDate quoteDate = LocalDate.of(2026, 8, 29);
        QuantCandidateRankSnapshotEntity older = new QuantCandidateRankSnapshotEntity();
        older.setSecurityId(2L);
        older.setQuoteDate(quoteDate.minusDays(5));
        older.setSnapshotId(10L);
        QuantCandidateRankSnapshotEntity newer = new QuantCandidateRankSnapshotEntity();
        newer.setSecurityId(2L);
        newer.setQuoteDate(quoteDate.minusDays(1));
        newer.setSnapshotId(11L);
        when(snapshotDao.selectHistory(any(), any(), any(), any(), any(), anyList()))
                .thenReturn(Arrays.asList(older, newer));

        QuantCandidateRankSnapshotService.HistoryResult result = service.load(
                7L, "ACTIVE:31", "ETF", quoteDate, Collections.singletonList(2L));

        assertEquals(Arrays.asList(newer, older), result.getHistories().get(2L));
    }

    @Test
    void sameDaySnapshotMustCarryVersionRankAndSelectionIntoUpsert() {
        QuantCandidateVO first = candidate(1L, 1, "82.1", "79.2", "84.0");
        QuantCandidateVO second = candidate(2L, 2, "78.5", "76.0", "80.1");
        when(snapshotDao.upsertBatch(anyList())).thenReturn(2);

        boolean saved = service.save(7L, "ACTIVE:31", 31L, "STOCK",
                LocalDate.of(2026, 8, 29), Arrays.asList(first, second), Collections.singletonList(first));

        assertTrue(saved);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<QuantCandidateRankSnapshotEntity>> captor = ArgumentCaptor.forClass(List.class);
        verify(snapshotDao).upsertBatch(captor.capture());
        List<QuantCandidateRankSnapshotEntity> rows = captor.getValue();
        assertEquals(2, rows.size());
        assertEquals(31L, rows.get(0).getStrategyVersionId());
        assertEquals("ACTIVE:31", rows.get(0).getStrategyKey());
        assertEquals("STOCK", rows.get(0).getSecurityType());
        assertTrue(rows.get(0).getSelectedFlag());
        assertFalse(rows.get(1).getSelectedFlag());
        assertEquals(1, rows.get(0).getRankNo());
        assertEquals(new BigDecimal("84.0"), rows.get(0).getStableRecommendationScore());
        assertEquals("银行", rows.get(0).getIndustryName());
        assertEquals(new BigDecimal("10.25"), rows.get(0).getQuoteClose());
        JSONObject evidence = JSON.parseObject(rows.get(0).getFactorScoreJson());
        assertTrue(rows.get(0).getFactorScoreJson().length() <= 1000,
                "factor_score_json exceeds varchar(1000): " + rows.get(0).getFactorScoreJson().length());
        assertEquals(80, evidence.getIntValue("TREND"));
        assertEquals(1, evidence.getJSONObject("_r").getIntValue("mr"));
        assertTrue(evidence.getJSONObject("_r").getBooleanValue("sel"));
        assertTrue(evidence.getJSONObject("_a").getBooleanValue("nb"));
        assertEquals(first.getTotalScore().intValue(), evidence.getJSONObject("_c").getIntValue("t"));
        assertEquals(first.getFactorConfigFingerprint(), evidence.getJSONObject("_c").getString("fp"));
        assertEquals("ridge-observe-1", rows.get(0).getChallengerModelVersion());
        assertEquals("PENDING", rows.get(0).getOutcomeStatus());
    }

    @Test
    void formalSnapshotMustAlsoDefaultMissingObservationDay() {
        QuantCandidateVO candidate = candidate(1L, 1, "82.1", "79.2", "84.0");
        candidate.setObservationDays(null);
        when(snapshotDao.upsertBatch(anyList())).thenReturn(1);

        assertTrue(service.save(0L, "VERSION:31", 31L, "STOCK", LocalDate.of(2026, 11, 9),
                Collections.singletonList(candidate), Collections.singletonList(candidate), true, 4,
                new BigDecimal("50000000")));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<QuantCandidateRankSnapshotEntity>> captor = ArgumentCaptor.forClass(List.class);
        verify(snapshotDao).upsertBatch(captor.capture());
        assertEquals(1, captor.getValue().get(0).getObservationDays());
    }

    @Test
    void rankingAuditMustReturnFrozenCrossSectionAndDiversificationEvidence() {
        LocalDate quoteDate = LocalDate.of(2026, 10, 28);
        QuantCandidateVO candidate = candidate(1L, 3, "82.1", "79.2", "84.0");
        candidate.setIndustryRank(2);
        candidate.setIndustryCandidateCount(8);
        candidate.setMarketPercentile(new BigDecimal("91.20"));
        candidate.setIndustryPercentile(new BigDecimal("80.00"));
        candidate.setIndustryNeutralPercentile(new BigDecimal("86.50"));
        candidate.setCrossSectionStatus("AVAILABLE");
        candidate.setRankingNote("推荐分=行业分位55%+行业中性分位30%+市场分位15%");
        when(snapshotDao.upsertBatch(anyList())).thenReturn(1);
        service.save(7L, "VERSION:31", 31L, "STOCK", quoteDate,
                Collections.singletonList(candidate), Collections.singletonList(candidate), true, 2);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<QuantCandidateRankSnapshotEntity>> captor = ArgumentCaptor.forClass(List.class);
        verify(snapshotDao).upsertBatch(captor.capture());
        assertTrue(captor.getValue().get(0).getFactorScoreJson().length() <= 1000,
                "full ranking evidence exceeds varchar(1000): "
                        + captor.getValue().get(0).getFactorScoreJson().length());
        when(snapshotDao.selectAuditBatch(7L, "VERSION:31", "STOCK", quoteDate))
                .thenReturn(captor.getValue());

        QuantCandidateRankSnapshotService.RankingAuditResult result = service.loadRankingAudit(
                7L, 31L, "STOCK", quoteDate, 1L);

        assertTrue(result.isStorageAvailable());
        RecommendationRankingAuditVO audit = result.getAudit();
        assertTrue(audit.getEvidenceAvailable());
        assertTrue(audit.getFullMarketComparable());
        assertEquals(3, audit.getMarketRank());
        assertEquals(2, audit.getIndustryRank());
        assertEquals(new BigDecimal("86.50"), audit.getIndustryNeutralPercentile());
        assertEquals(1, audit.getDiversifiedDisplayRank());
        assertEquals(2, audit.getIndustryDiversifyCap());
        assertTrue(result.getAdmissionAudit().getEvidenceAvailable());
        assertTrue(result.getAdmissionAudit().getNewBuyEligible());
        assertEquals(60, result.getAdmissionAudit().getRecentKlineCount());
        assertEquals(candidate.getFactorConfigFingerprint(), result.getScoringEvidence().getFactorConfigFingerprint());
        assertEquals(candidate.getTotalScore(), result.getScoringEvidence().getTotalScore());
        assertEquals(80, result.getScoringEvidence().getNormalizedFactorScores().get("TREND").intValue());
    }

    @Test
    void rankingAuditFallsBackToOfficialSystemSnapshotWithExplicitSource() {
        LocalDate quoteDate = LocalDate.of(2026, 10, 28);
        QuantCandidateRankSnapshotEntity official = new QuantCandidateRankSnapshotEntity();
        official.setSecurityId(1L);
        official.setFactorScoreJson("{\"_ranking\":{\"marketRank\":4,\"selectedAfterDiversification\":true}," +
                "\"_admission\":{\"newBuyEligible\":true}}");
        when(snapshotDao.selectAuditBatch(7L, "VERSION:31", "STOCK", quoteDate))
                .thenReturn(Collections.emptyList());
        when(snapshotDao.selectAuditBatch(0L, "VERSION:31", "STOCK", quoteDate))
                .thenReturn(Collections.singletonList(official));

        QuantCandidateRankSnapshotService.RankingAuditResult result = service.loadRankingAudit(
                7L, 31L, "STOCK", quoteDate, 1L);

        assertTrue(result.getAudit().getEvidenceAvailable());
        assertEquals("SYSTEM_CANDIDATE_RANK_SNAPSHOT", result.getAudit().getEvidenceSource());
        assertEquals(4, result.getAudit().getMarketRank());
    }

    @Test
    void holdingGateBypassMustNeverBecomeNewBuyEligibility() {
        LocalDate quoteDate = LocalDate.of(2026, 10, 28);
        QuantCandidateVO candidate = candidate(1L, 1, "82.1", "79.2", "84.0");
        candidate.setCurrentHolding(true);
        candidate.setAdmissionBypassReasons(Collections.singletonList("ST_OR_DELISTING_NAME"));
        when(snapshotDao.upsertBatch(anyList())).thenReturn(1);
        service.save(7L, "VERSION:31", 31L, "STOCK", quoteDate,
                Collections.singletonList(candidate), Collections.singletonList(candidate),
                true, 2, new BigDecimal("50000000"));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<QuantCandidateRankSnapshotEntity>> captor = ArgumentCaptor.forClass(List.class);
        verify(snapshotDao).upsertBatch(captor.capture());
        when(snapshotDao.selectAuditBatch(7L, "VERSION:31", "STOCK", quoteDate))
                .thenReturn(captor.getValue());

        QuantCandidateRankSnapshotService.RankingAuditResult result = service.loadRankingAudit(
                7L, 31L, "STOCK", quoteDate, 1L);

        assertFalse(result.getAdmissionAudit().getNewBuyEligible());
        assertTrue(result.getAdmissionAudit().getCurrentHolding());
        assertEquals(Collections.singletonList("ST_OR_DELISTING_NAME"),
                result.getAdmissionAudit().getBypassReasons());
        assertTrue(result.getAdmissionAudit().getAdmissionNote().contains("退出管理"));
    }

    @Test
    void latestSystemCandidatesMustBeReturnedForActiveMonitoring() {
        QuantCandidateRankSnapshotEntity stock = new QuantCandidateRankSnapshotEntity();
        stock.setSecurityId(1L);
        QuantCandidateRankSnapshotEntity etf = new QuantCandidateRankSnapshotEntity();
        etf.setSecurityId(2L);
        when(snapshotDao.selectLatestSystemSelected()).thenReturn(Arrays.asList(stock, etf));

        QuantCandidateRankSnapshotService.LatestSelectedResult result = service.loadLatestSystemSelected();

        assertTrue(result.isStorageAvailable());
        assertEquals(Arrays.asList(stock, etf), result.getCandidates());
    }

    @Test
    void missingSnapshotTableMustOnlyDisableCandidateMonitoring() {
        when(snapshotDao.selectLatestSystemSelected()).thenThrow(new IllegalStateException("table does not exist"));

        QuantCandidateRankSnapshotService.LatestSelectedResult result = service.loadLatestSystemSelected();

        assertFalse(result.isStorageAvailable());
        assertTrue(result.getCandidates().isEmpty());
    }

    private QuantCandidateVO candidate(Long securityId, int rank, String raw, String multi, String stable) {
        QuantCandidateVO candidate = new QuantCandidateVO();
        candidate.setSecurityId(securityId);
        candidate.setRawRecommendationScore(new BigDecimal(raw));
        candidate.setMultiHorizonScore(new BigDecimal(multi));
        candidate.setStabilityAdjustedScore(new BigDecimal(stable));
        candidate.setStabilityRank(rank);
        candidate.setRecommendationConfidence(new BigDecimal("75.0"));
        candidate.setObservationDays(3);
        candidate.setStabilityStatus("STABLE");
        candidate.setIndustryName("银行");
        candidate.setSecurityType("STOCK");
        candidate.setListingDate(LocalDate.of(2020, 1, 1));
        candidate.setQuoteDate(LocalDate.of(2026, 10, 28));
        candidate.setRecentKlineCount(60);
        candidate.setCurrentHolding(false);
        candidate.setAverageAmount20(new BigDecimal("100000000"));
        candidate.setClosePrice(new BigDecimal("10.25"));
        candidate.setTotalScore(72);
        candidate.setFactorConfigFingerprint("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef");
        candidate.setTrendScore(16);
        candidate.setTrendMaxScore(20);
        candidate.setMomentumScore(10);
        candidate.setMomentumMaxScore(20);
        candidate.setVolumeScore(10);
        candidate.setVolumeMaxScore(20);
        candidate.setRiskScore(10);
        candidate.setRiskMaxScore(20);
        candidate.setStabilityScore(10);
        candidate.setStabilityMaxScore(20);
        candidate.setChallengerModelVersion("ridge-observe-1");
        candidate.setChallengerPredictionPct(new BigDecimal("1.20"));
        candidate.setChallengerConfidence(new BigDecimal("62.0"));
        return candidate;
    }
}
