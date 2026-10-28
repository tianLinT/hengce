package net.lab1024.sa.admin.module.business.quant.decision.job;

import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.CandidatePoolVO;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantCandidateService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantDataQualityService;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantCandidateDailySnapshotJobTest {

    @Mock
    private QuantCandidateService candidateService;
    @Mock
    private QuantDataQualityService dataQualityService;
    @InjectMocks
    private QuantCandidateDailySnapshotJob job;

    @Test
    void incompleteDailyDataMustKeepPreviousSnapshotAndSkipCandidateScan() {
        when(dataQualityService.latestCompletedTradingDate()).thenReturn(LocalDate.of(2026, 8, 29));

        String result = job.run("");

        assertTrue(result.contains("暂停生成新候选并保留上一正式快照"));
        verifyNoInteractions(candidateService);
    }

    @Test
    void unqualifiedValidationEvidenceMustStopFormalSnapshot() {
        when(dataQualityService.latestCompletedTradingDate()).thenReturn(LocalDate.now());
        CandidatePoolVO pool = new CandidatePoolVO();
        pool.setFullMarketComparable(true);
        pool.setMultiHorizonEvidenceStatus("UNQUALIFIED");
        pool.setMultiHorizonEvidenceNote("固定留出未通过");
        when(candidateService.scanForSystem(any())).thenReturn(ResponseDTO.ok(pool));

        IllegalStateException exception = assertThrows(IllegalStateException.class, () -> job.run(""));

        assertTrue(exception.getMessage().contains("验证证据未达到正式排序门槛"));
        assertTrue(exception.getMessage().contains("固定留出未通过"));
    }
}
