package net.lab1024.sa.admin.module.business.quant.decision.job;

import net.lab1024.sa.admin.module.business.quant.market.service.QuantDataQualityService;
import net.lab1024.sa.admin.module.business.quant.monitor.service.QuantTaskRunRecorder;
import net.lab1024.sa.admin.module.business.quant.strategy.service.QuantStrategyCloseSignalService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class QuantDailyCloseConfirmationJobTest {

    @Mock private QuantDataQualityService dataQualityService;
    @Mock private QuantCandidateDailySnapshotJob candidateSnapshotJob;
    @Mock private QuantCandidateOutcomeFillJob outcomeFillJob;
    @Mock private QuantStrategyCloseSignalService closeSignalService;
    @Mock private QuantTaskRunRecorder taskRunRecorder;
    @InjectMocks private QuantDailyCloseConfirmationJob job;

    @BeforeEach
    void setUpCloseSignals() {
        QuantStrategyCloseSignalService.Summary summary = new QuantStrategyCloseSignalService.Summary();
        summary.setMessage("收盘策略信号：生成或更新2条，失败0条");
        lenient().when(closeSignalService.generate(any(LocalDate.class))).thenReturn(summary);
        lenient().when(taskRunRecorder.begin(anyString(), anyString())).thenReturn(101L, 102L);
    }

    @Test
    void incompleteDailyDataMustNotRunEitherPhase() {
        when(dataQualityService.latestCompletedTradingDate()).thenReturn(LocalDate.now().minusDays(1));

        String result = job.run("");

        assertTrue(result.contains("收盘确认暂停"));
        verifyNoInteractions(candidateSnapshotJob, outcomeFillJob, closeSignalService);
        verify(taskRunRecorder).finish(eq(101L), eq("PAUSED"), eq(0), eq(0), eq(0), contains("日K尚未就绪"));
    }

    @Test
    void completeDailyDataRunsSnapshotThenForwardFill() {
        when(dataQualityService.latestCompletedTradingDate()).thenReturn(LocalDate.now());
        when(candidateSnapshotJob.run("2000")).thenReturn("每日正式候选快照完成");
        when(outcomeFillJob.run("2000")).thenReturn("真实结果回填：扫描2条，更新2条，失败0条");

        String result = job.run("2000");

        assertTrue(result.contains("收盘确认完成"));
        verify(candidateSnapshotJob).run("2000");
        verify(closeSignalService).generate(LocalDate.now());
        verify(outcomeFillJob).run("2000");
        verify(taskRunRecorder).finish(eq(102L), eq("SUCCESS"), eq(2), eq(2), eq(0), contains("扫描2条"));
        verify(taskRunRecorder).finish(eq(101L), eq("SUCCESS"), eq(3), eq(3), eq(0), contains("收盘确认完成"));
    }

    @Test
    void zeroFailureCountInNormalOutcomeSummaryMustBeSuccessful() {
        when(dataQualityService.latestCompletedTradingDate()).thenReturn(LocalDate.now());
        when(candidateSnapshotJob.run("2000")).thenReturn("每日正式候选快照完成");
        when(outcomeFillJob.run("2000")).thenReturn("真实结果回填：扫描10条，更新8条，失败0条");

        String result = job.run("2000");

        assertTrue(result.contains("收盘确认完成"));
        verify(outcomeFillJob).run("2000");
        verify(taskRunRecorder).finish(eq(102L), eq("SUCCESS"), eq(10), eq(8), eq(0), contains("失败0条"));
        verify(taskRunRecorder).finish(eq(101L), eq("SUCCESS"), eq(3), eq(3), eq(0), contains("收盘确认完成"));
    }

    @Test
    void partialOutcomeFailuresMustNotTriggerASecondWholeBatchRetry() {
        when(dataQualityService.latestCompletedTradingDate()).thenReturn(LocalDate.now());
        when(candidateSnapshotJob.run("2000")).thenReturn("每日正式候选快照完成");
        when(outcomeFillJob.run("2000")).thenReturn("真实结果回填：扫描20条，更新10条，失败10条");

        String result = job.run("2000");

        assertTrue(result.contains("收盘确认完成"));
        verify(outcomeFillJob).run("2000");
        verify(taskRunRecorder).finish(eq(102L), eq("PARTIAL_SUCCESS"), eq(20), eq(10), eq(10), contains("失败10条"));
        verify(taskRunRecorder).finish(eq(101L), eq("PARTIAL_SUCCESS"), eq(3), eq(2), eq(1), contains("收盘确认完成"));
    }

    @Test
    void transientSnapshotFailureMustRetryBeforeForwardFill() {
        when(dataQualityService.latestCompletedTradingDate()).thenReturn(LocalDate.now());
        when(candidateSnapshotJob.run("2000"))
                .thenThrow(new IllegalStateException("temporary"))
                .thenReturn("每日正式候选快照完成");
        when(outcomeFillJob.run("2000")).thenReturn("回填2条");

        String result = job.run("2000");

        assertTrue(result.contains("第2次尝试成功"));
        verify(candidateSnapshotJob, times(2)).run("2000");
        verify(outcomeFillJob).run("2000");
    }

    @Test
    void persistentSnapshotFailureMustKeepForwardFillStopped() {
        when(dataQualityService.latestCompletedTradingDate()).thenReturn(LocalDate.now());
        when(candidateSnapshotJob.run("2000")).thenThrow(new IllegalStateException("temporary"));

        String result = job.run("2000");

        assertTrue(result.contains("连续2次未成功"));
        verify(candidateSnapshotJob, times(2)).run("2000");
        verifyNoInteractions(outcomeFillJob, closeSignalService);
        verify(taskRunRecorder).finish(eq(101L), eq("FAILED"), eq(3), eq(0), eq(1), contains("未生成候选"));
    }

    @Test
    void closeSignalFailureMustNotBlockIndependentOutcomeFill() {
        when(dataQualityService.latestCompletedTradingDate()).thenReturn(LocalDate.now());
        when(candidateSnapshotJob.run("2000")).thenReturn("每日正式候选快照完成");
        QuantStrategyCloseSignalService.Summary failed = new QuantStrategyCloseSignalService.Summary();
        failed.setMessage("收盘策略信号：生成0条，失败1条");
        when(closeSignalService.generate(LocalDate.now())).thenReturn(failed);
        when(outcomeFillJob.run("2000")).thenReturn("真实结果回填：扫描2条，更新2条，失败0条");

        String result = job.run("2000");

        assertTrue(result.contains("收盘策略信号失败"));
        verify(closeSignalService, times(2)).generate(LocalDate.now());
        verify(outcomeFillJob).run("2000");
        verify(taskRunRecorder).finish(eq(101L), eq("PARTIAL_SUCCESS"), eq(3), eq(2), eq(1), contains("收盘策略信号失败"));
    }

    @Test
    void overlappingTriggerMustBeSkippedWithoutStartingAnyPhase() {
        AtomicBoolean running = (AtomicBoolean) ReflectionTestUtils.getField(job, "running");
        running.set(true);

        String result = job.run("2000");

        assertTrue(result.contains("重复触发已跳过"));
        verifyNoInteractions(dataQualityService, candidateSnapshotJob, outcomeFillJob, closeSignalService);
    }
}
