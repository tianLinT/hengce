package net.lab1024.sa.admin.module.business.quant.market.job;

import net.lab1024.sa.admin.module.business.quant.market.client.QuantSecurityDataClient;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDataQualityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantKlineSyncDetailDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantKlineSyncTaskDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.KlineSyncResultDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.KlineFetchResultDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantKlineDataResultDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantKlineSyncDetailEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantKlineSyncTaskEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDataQualityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.KlineQueryForm;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantMarketService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantDataQualityService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantDailyKlineSyncJobTest {

    @Mock private QuantSecurityDao securityDao;
    @Mock private QuantMarketService marketService;
    @Mock private QuantDataQualityDao dataQualityDao;
    @Mock private QuantKlineSyncTaskDao taskDao;
    @Mock private QuantKlineSyncDetailDao detailDao;
    @Mock private QuantSecurityDataClient securityDataClient;
    @Mock private QuantDataQualityService dataQualityService;
    @InjectMocks private QuantDailyKlineSyncJob job;

    @Test
    void retryTaskShouldRecoverTransientFailureInAutomaticSecondPass() {
        QuantKlineSyncTaskEntity task = new QuantKlineSyncTaskEntity();
        task.setTaskId(1L);
        task.setTaskType("RETRY_INCOMPLETE");
        task.setTargetCount(1500);
        task.setTaskStatus("RUNNING");
        task.setTotalCount(0);
        task.setCompletedCount(0);
        task.setSuccessCount(0);
        task.setFailedCount(0);
        task.setSkippedCount(0);
        task.setStartTime(LocalDateTime.now());
        QuantSecurityEntity security = new QuantSecurityEntity();
        security.setSecurityId(16L);
        security.setSecurityName("测试股票");
        security.setSymbol("000016.SZ");

        when(taskDao.selectById(1L)).thenReturn(task);
        when(securityDao.selectList(any())).thenReturn(Collections.singletonList(security));
        QuantDataQualityEntity quality = new QuantDataQualityEntity();
        quality.setSecurityId(16L);
        quality.setQualityStatus("MIDDLE_GAP");
        when(dataQualityDao.selectListedQualities()).thenReturn(Collections.singletonList(quality));
        when(detailDao.selectRecentFailedOrRunningSecurityIds(any(Integer.class)))
                .thenReturn(Collections.emptyList());
        doAnswer(invocation -> {
            QuantKlineSyncDetailEntity detail = invocation.getArgument(0);
            detail.setDetailId(10L);
            return 1;
        }).when(detailDao).insert(any(QuantKlineSyncDetailEntity.class));
        KlineFetchResultDTO fetched = new KlineFetchResultDTO(security, new KlineQueryForm(),
                new QuantKlineDataResultDTO(Collections.emptyList(), "AKShare"));
        when(marketService.fetchDailyKlinesForTask(any(QuantSecurityEntity.class), any(KlineQueryForm.class), eq(true)))
                .thenThrow(new IllegalStateException("temporary source failure"))
                .thenReturn(fetched);
        when(marketService.persistDailyKlineBatch(anyList(), eq(false)))
                .thenReturn(Collections.singletonMap(16L, new KlineSyncResultDTO(1500, 1500)));
        when(dataQualityService.startAsync()).thenReturn(true);
        ReflectionTestUtils.setField(job, "autoRetryCooldownMillis", 0L);

        String message = ReflectionTestUtils.invokeMethod(job, "execute", 1L, true);

        assertEquals("SUCCESS", task.getTaskStatus());
        assertEquals(1, task.getSuccessCount());
        assertEquals(0, task.getFailedCount());
        assertEquals(1, task.getCompletedCount());
        assertTrue(message.contains("自动复试恢复1只"));
        assertTrue(message.contains("自动排队日K质量复检"));
        verify(marketService, times(2)).fetchDailyKlinesForTask(
                any(QuantSecurityEntity.class), any(KlineQueryForm.class), eq(true));
        verify(marketService).persistDailyKlineBatch(anyList(), eq(false));
        verify(dataQualityService).startAsync();
    }

    @Test
    void preparationFailureShouldFinishTaskInsteadOfLeavingItRunning() {
        QuantKlineSyncTaskEntity task = new QuantKlineSyncTaskEntity();
        task.setTaskId(2L);
        task.setTaskType("RETRY_INCOMPLETE");
        task.setTargetCount(1500);
        task.setTaskStatus("RUNNING");
        task.setTotalCount(0);
        task.setStartTime(LocalDateTime.now());
        when(taskDao.selectById(2L)).thenReturn(task);
        when(securityDao.selectList(any())).thenThrow(new IllegalStateException("database unavailable"));

        String message = ReflectionTestUtils.invokeMethod(job, "execute", 2L, true);

        assertEquals("FAILED", task.getTaskStatus());
        assertEquals(0, task.getTotalCount());
        assertTrue(message.contains("同步任务准备失败"));
        assertTrue(task.getFinishTime() != null);
        verify(taskDao).updateById(task);
        verify(marketService, times(0)).prepareDailyKlineSyncCalendar();
    }

    @Test
    void retrySuggestionShouldClassifyCommonFailureTypes() {
        QuantKlineSyncDetailEntity detail = new QuantKlineSyncDetailEntity();
        detail.setSyncResult("FAILED");

        detail.setErrorMessage("429 Too Many Requests");
        assertTrue(QuantDailyKlineSyncJob.retrySuggestion(detail).contains("限流"));

        detail.setErrorMessage("java.net.SocketTimeoutException: Read timed out");
        assertTrue(QuantDailyKlineSyncJob.retrySuggestion(detail).contains("超时"));

        detail.setErrorMessage("Communications link failure");
        assertTrue(QuantDailyKlineSyncJob.retrySuggestion(detail).contains("数据库连接"));

        detail.setErrorMessage("no data for symbol");
        assertTrue(QuantDailyKlineSyncJob.retrySuggestion(detail).contains("行情"));
    }

    @Test
    void retryPlanningShouldUseShortTailAndSkipNonRepairableStatuses() {
        QuantDataQualityEntity missingLatest = new QuantDataQualityEntity();
        missingLatest.setQualityStatus("MISSING_LATEST");
        missingLatest.setMissingCount(2);
        assertEquals(5, QuantDailyKlineSyncJob.retryRequestCount(missingLatest));

        missingLatest.setMissingCount(20);
        assertEquals(23, QuantDailyKlineSyncJob.retryRequestCount(missingLatest));
        assertEquals(1500, QuantDailyKlineSyncJob.retryRequestCount(null));
        assertTrue(!QuantDailyKlineSyncJob.retryableQualityStatus("INSUFFICIENT_HISTORY"));
        assertTrue(!QuantDailyKlineSyncJob.retryableQualityStatus("NO_TRADING_CALENDAR"));
        assertTrue(QuantDailyKlineSyncJob.retryableQualityStatus("MIDDLE_GAP"));
    }

    @Test
    void remoteFetchTimeoutShouldFailOnlyCurrentSecurityAndFinishTask() {
        QuantKlineSyncTaskEntity task = new QuantKlineSyncTaskEntity();
        task.setTaskId(3L);
        task.setTaskType("INCREMENTAL");
        task.setTargetCount(100);
        task.setTaskStatus("RUNNING");
        task.setTotalCount(0);
        task.setCompletedCount(0);
        task.setSuccessCount(0);
        task.setFailedCount(0);
        task.setSkippedCount(0);
        task.setStartTime(LocalDateTime.now());
        QuantSecurityEntity security = new QuantSecurityEntity();
        security.setSecurityId(17L);
        security.setSecurityName("超时测试股票");
        security.setSymbol("000017.SZ");

        when(taskDao.selectById(3L)).thenReturn(task);
        when(securityDao.selectList(any())).thenReturn(Collections.singletonList(security));
        when(marketService.fetchDailyKlinesForTask(any(QuantSecurityEntity.class), any(KlineQueryForm.class), eq(true)))
                .thenAnswer(invocation -> {
                    Thread.sleep(5_000L);
                    throw new IllegalStateException("should have been interrupted");
                });
        ReflectionTestUtils.setField(job, "fetchBatchTimeoutMillis", 20L);

        long started = System.currentTimeMillis();
        String result = ReflectionTestUtils.invokeMethod(job, "execute", 3L, false);
        job.shutdown();

        assertTrue(System.currentTimeMillis() - started < 1_000L);
        assertEquals("PARTIAL_SUCCESS", task.getTaskStatus());
        assertEquals(1, task.getFailedCount());
        assertEquals(1, task.getCompletedCount());
        assertTrue(result.contains("失败1只"));
        verify(detailDao).insert(any(QuantKlineSyncDetailEntity.class));
    }
}
