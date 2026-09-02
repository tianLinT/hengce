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
import java.util.Collections;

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