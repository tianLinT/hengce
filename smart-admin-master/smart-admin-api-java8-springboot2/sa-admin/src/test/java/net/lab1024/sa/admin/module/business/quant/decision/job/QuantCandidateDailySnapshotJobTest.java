package net.lab1024.sa.admin.module.business.quant.decision.job;

import net.lab1024.sa.admin.module.business.quant.decision.service.QuantCandidateService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantDataQualityService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertTrue;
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
}
