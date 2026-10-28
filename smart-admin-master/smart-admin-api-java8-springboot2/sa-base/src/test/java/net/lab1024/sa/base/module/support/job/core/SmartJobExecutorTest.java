package net.lab1024.sa.base.module.support.job.core;

import net.lab1024.sa.base.module.support.job.repository.SmartJobDao;
import net.lab1024.sa.base.module.support.job.repository.SmartJobLogDao;
import net.lab1024.sa.base.module.support.job.repository.SmartJobRepository;
import net.lab1024.sa.base.module.support.job.repository.domain.SmartJobEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SmartJobExecutorTest {

    @Mock private SmartJobRepository repository;
    @Mock private SmartJobDao jobDao;
    @Mock private SmartJobLogDao jobLogDao;
    @Mock private SmartJob smartJob;
    @Mock private RedissonClient redissonClient;
    @Mock private RLock lock;

    private SmartJobEntity jobEntity;
    private SmartJobExecutor executor;

    @BeforeEach
    void setUp() {
        jobEntity = new SmartJobEntity();
        jobEntity.setJobId(3005);
        jobEntity.setJobName("量化收盘确认");
        jobEntity.setParam("2000");
        when(redissonClient.getLock("smart-job-lock-execute-3005")).thenReturn(lock);
        executor = new SmartJobExecutor(jobEntity, repository, smartJob, redissonClient);
    }

    @Test
    void scheduledExecutionMustSkipWhenAnotherInstanceOwnsJobLock() {
        when(lock.tryLock()).thenReturn(false);

        executor.run();

        verify(lock).tryLock();
        verifyNoInteractions(repository, smartJob);
        verify(lock, never()).unlock();
    }

    @Test
    void manualExecutionMustShareSameJobLockAndReleaseAfterCompletion() {
        when(lock.tryLock()).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(repository.getJobLogDao()).thenReturn(jobLogDao);
        when(smartJob.run("2000")).thenReturn("完成");

        executor.executeWithLock("admin");

        verify(repository).saveLog(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        verify(jobLogDao).updateById(org.mockito.ArgumentMatchers.argThat(log ->
                Boolean.TRUE.equals(log.getSuccessFlag()) && "完成".equals(log.getExecuteResult())));
        verify(lock).unlock();
    }

    @Test
    void overlappingManualExecutionMustNotCreateMisleadingJobLog() {
        when(lock.tryLock()).thenReturn(false);

        assertNull(executor.executeWithLock("admin"));

        verifyNoInteractions(repository, smartJob);
        verify(lock, never()).unlock();
    }

    @Test
    void scheduledExecutionUsesWatchdogLockUntilBusinessRunFinishes() {
        when(lock.tryLock()).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(repository.getJobDao()).thenReturn(jobDao);
        when(jobDao.selectById(3005)).thenReturn(jobEntity);
        when(repository.getJobLogDao()).thenReturn(jobLogDao);
        when(smartJob.run("2000")).thenReturn("完成");

        executor.run();

        verify(lock).tryLock();
        verify(smartJob).run("2000");
        verify(lock).unlock();
    }
}
