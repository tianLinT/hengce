package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.dao.QuantPatternSampleTaskDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantPatternSampleTaskEntity;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class QuantPatternStratifiedSampleServiceTest {

    @Test
    void restartMustConvertInterruptedTasksToResumablePause() {
        QuantPatternSampleTaskDao taskDao = mock(QuantPatternSampleTaskDao.class);
        when(taskDao.markInterruptedTasksPaused(contains("服务重启"))).thenReturn(2);
        QuantPatternStratifiedSampleService service = new QuantPatternStratifiedSampleService();
        ReflectionTestUtils.setField(service, "taskDao", taskDao);

        service.recoverInterruptedTasks();
        service.shutdown();

        verify(taskDao).markInterruptedTasksPaused(contains("服务重启"));
    }

    @Test
    void shutdownMustPersistRunningTaskAsPaused() {
        QuantPatternSampleTaskDao taskDao = mock(QuantPatternSampleTaskDao.class);
        QuantPatternSampleTaskEntity task = new QuantPatternSampleTaskEntity();
        task.setTaskId(9L);
        task.setTaskStatus("RUNNING");
        task.setCurrentSymbol("000001.SZ");
        task.setUpdateTime(LocalDateTime.now());
        QuantPatternStratifiedSampleService service = new QuantPatternStratifiedSampleService();
        ReflectionTestUtils.setField(service, "taskDao", taskDao);
        ReflectionTestUtils.setField(service, "currentTask", task);
        AtomicBoolean running = (AtomicBoolean) ReflectionTestUtils.getField(service, "running");
        running.set(true);

        service.shutdown();

        assertEquals("PAUSED", task.getTaskStatus());
        assertTrue(task.getMessage().contains("重启后可继续"));
        verify(taskDao).updateProgress(task);
    }
}
