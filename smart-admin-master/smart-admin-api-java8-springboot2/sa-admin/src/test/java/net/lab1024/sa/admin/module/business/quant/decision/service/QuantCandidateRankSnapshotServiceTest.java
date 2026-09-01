package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantCandidateRankSnapshotDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantCandidateRankSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantCandidateVO;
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
        assertEquals("ridge-observe-1", rows.get(0).getChallengerModelVersion());
        assertEquals("PENDING", rows.get(0).getOutcomeStatus());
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
        candidate.setClosePrice(new BigDecimal("10.25"));
        candidate.setChallengerModelVersion("ridge-observe-1");
        candidate.setChallengerPredictionPct(new BigDecimal("1.20"));
        candidate.setChallengerConfidence(new BigDecimal("62.0"));
        return candidate;
    }
}
