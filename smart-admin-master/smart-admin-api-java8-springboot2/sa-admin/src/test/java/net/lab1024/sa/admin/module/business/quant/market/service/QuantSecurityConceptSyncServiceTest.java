package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.analysis.client.EastmoneyAnalysisClient;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityConceptDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityConceptSyncTaskEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantConceptSyncStatusVO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantSecurityConceptSyncServiceTest {

    @Mock private EastmoneyAnalysisClient eastmoneyAnalysisClient;
    @Mock private QuantSecurityConceptDao conceptDao;
    @Mock private QuantSecurityDao securityDao;
    @Mock private QuantDailyQuoteDao dailyQuoteDao;
    @InjectMocks private QuantSecurityConceptSyncService service;

    @Test
    void restartShouldExposeInterruptedTaskAsResumableWithPersistedCheckpoint() {
        QuantSecurityConceptSyncTaskEntity task = pausedTask();
        task.setProcessedConceptCodes("BK001,BK002");
        task.setFailedConceptCodes("BK002");
        task.setProcessedConceptCount(2);
        task.setFailedConceptCount(1);
        when(conceptDao.markInterruptedTasksRecoverable(any(LocalDateTime.class), anyString())).thenReturn(1);
        when(conceptDao.selectLatestTask()).thenReturn(task);

        service.recoverInterruptedTask();
        QuantConceptSyncStatusVO status = service.getStatus();

        assertEquals(9L, status.getTaskId());
        assertEquals("PAUSED", status.getTaskStatus());
        assertTrue(status.getPaused());
        assertTrue(status.getCanResume());
        assertTrue(status.getCanRetry());
        assertFalse(status.getRunning());
        verify(conceptDao, times(2)).markInterruptedTasksRecoverable(any(LocalDateTime.class), anyString());
    }

    @Test
    void legacyFailureCountShouldRemainRetryableWithoutPersistedFailureCodes() {
        QuantSecurityConceptSyncTaskEntity task = pausedTask();
        task.setProcessedConceptCount(415);
        task.setFailedConceptCount(414);
        when(conceptDao.selectLatestTask()).thenReturn(task);

        service.recoverInterruptedTask();
        QuantConceptSyncStatusVO status = service.getStatus();

        assertTrue(status.getCanRetry());
        assertEquals(414, status.getFailedConceptCount());
    }

    @Test
    void startShouldRejectAnotherInstanceHoldingTheUniqueActiveSlot() {
        QuantSecurityConceptSyncTaskEntity active = pausedTask();
        active.setTaskStatus("RUNNING");
        active.setActiveSlot("CONCEPT_SYNC");
        when(conceptDao.selectLatestTask()).thenReturn(active);
        doThrow(new DuplicateKeyException("active slot occupied"))
                .when(conceptDao).insertTask(any(QuantSecurityConceptSyncTaskEntity.class));

        boolean started = service.startAsync();

        assertFalse(started);
        QuantConceptSyncStatusVO status = service.getStatus();
        assertTrue(status.getRunning());
        assertFalse(status.getCanResume());
    }

    @Test
    void resumeShouldRejectClaimWhenAnotherTaskWinsTheActiveSlot() {
        QuantSecurityConceptSyncTaskEntity task = pausedTask();
        when(conceptDao.selectLatestTask()).thenReturn(task);
        doThrow(new DuplicateKeyException("active slot occupied"))
                .when(conceptDao).claimTask(9L, "CONCEPT_SYNC");
        service.recoverInterruptedTask();

        assertFalse(service.resumeAsync());
    }

    private QuantSecurityConceptSyncTaskEntity pausedTask() {
        QuantSecurityConceptSyncTaskEntity task = new QuantSecurityConceptSyncTaskEntity();
        task.setTaskId(9L);
        task.setTaskStatus("PAUSED");
        task.setSnapshotDate(LocalDate.of(2026, 10, 15));
        task.setTotalConceptCount(415);
        task.setProcessedConceptCount(0);
        task.setSuccessConceptCount(0);
        task.setFailedConceptCount(0);
        task.setConstituentCount(98);
        task.setStartTime(LocalDateTime.of(2026, 10, 15, 23, 0));
        return task;
    }
}
