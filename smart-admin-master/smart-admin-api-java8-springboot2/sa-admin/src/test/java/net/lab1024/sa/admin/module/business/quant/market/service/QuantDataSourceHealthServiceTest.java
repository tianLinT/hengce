package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDataSourceHealthRecordDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantDataSourceDiagnosticVO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantDataSourceHealthServiceTest {

    @Mock
    private QuantDataSourceHealthRecordDao healthRecordDao;

    @InjectMocks
    private QuantDataSourceHealthService service;

    @Test
    void diagnosticsShouldAggregateStableFailureCategories() {
        when(healthRecordDao.trendSummary(any(LocalDateTime.class), eq(168))).thenReturn(Collections.emptyList());
        when(healthRecordDao.trendSummary(any(LocalDateTime.class), eq(720))).thenReturn(Collections.emptyList());

        QuantDataSourceDiagnosticVO.FailureReason rateLimitA = failure("AKShare 429 too many requests", 2L, "AKSHARE");
        QuantDataSourceDiagnosticVO.FailureReason rateLimitB = failure("免费额度已超限", 3L, "TICKFLOW");
        QuantDataSourceDiagnosticVO.FailureReason timeout = failure("read timeout", 4L, "AKSHARE");
        when(healthRecordDao.failureReasons(any(LocalDateTime.class), eq(100)))
                .thenReturn(Arrays.asList(rateLimitA, rateLimitB, timeout));
        when(healthRecordDao.slowOperations(any(LocalDateTime.class), eq(5))).thenReturn(Collections.emptyList());

        QuantDataSourceDiagnosticVO result = service.diagnostics();

        assertEquals(2, result.getFailureReasonTop().size());
        assertEquals("RATE_LIMIT", result.getFailureReasonTop().get(0).getCategory());
        assertEquals(Long.valueOf(5L), result.getFailureReasonTop().get(0).getFailureCount());
        assertEquals("AKSHARE,TICKFLOW", result.getFailureReasonTop().get(0).getSourceCodes());
        assertEquals("TIMEOUT", result.getFailureReasonTop().get(1).getCategory());
        assertEquals(Long.valueOf(4L), result.getFailureReasonTop().get(1).getFailureCount());
    }

    private QuantDataSourceDiagnosticVO.FailureReason failure(String reason, Long count, String sources) {
        QuantDataSourceDiagnosticVO.FailureReason row = new QuantDataSourceDiagnosticVO.FailureReason();
        row.setReasonSample(reason);
        row.setFailureCount(count);
        row.setSourceCodes(sources);
        row.setLatestTime(LocalDateTime.now());
        return row;
    }
}