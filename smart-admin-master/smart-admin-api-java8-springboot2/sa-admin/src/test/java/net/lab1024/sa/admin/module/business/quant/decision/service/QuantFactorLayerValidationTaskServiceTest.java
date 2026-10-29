package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.form.FactorLayerValidationForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationTaskStatusVO;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantFactorLayerValidationTaskServiceTest {

    @Mock
    private QuantFactorLayerValidationService validationService;
    @InjectMocks
    private QuantFactorLayerValidationTaskService taskService;

    @AfterEach
    void tearDown() {
        taskService.shutdown();
    }

    @Test
    void successfulValidationMustPublishResult() throws Exception {
        FactorLayerValidationResultVO result = new FactorLayerValidationResultVO();
        result.setConclusion("验证通过");
        when(validationService.validate(any(FactorLayerValidationForm.class), eq(7L)))
                .thenReturn(ResponseDTO.ok(result));

        assertTrue(taskService.startAsync(new FactorLayerValidationForm(), 7L));
        FactorLayerValidationTaskStatusVO status = awaitFinished(7L);

        assertEquals("SUCCESS", status.getStatus());
        assertFalse(status.isRunning());
        assertNotNull(status.getFinishTime());
        assertEquals("验证通过", status.getResult().getConclusion());
    }

    @Test
    void failedResponseMustPublishFailureReason() throws Exception {
        when(validationService.validate(any(FactorLayerValidationForm.class), eq(8L)))
                .thenReturn(ResponseDTO.userErrorParam("历史日K样本不足"));

        assertTrue(taskService.startAsync(new FactorLayerValidationForm(), 8L));
        FactorLayerValidationTaskStatusVO status = awaitFinished(8L);

        assertEquals("FAILED", status.getStatus());
        assertEquals("历史日K样本不足", status.getMessage());
    }

    @Test
    void concurrentValidationMustBeRejected() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(validationService.validate(any(FactorLayerValidationForm.class), eq(9L))).thenAnswer(invocation -> {
            entered.countDown();
            release.await(1, TimeUnit.SECONDS);
            return ResponseDTO.ok(new FactorLayerValidationResultVO());
        });

        assertTrue(taskService.startAsync(new FactorLayerValidationForm(), 9L));
        assertTrue(entered.await(1, TimeUnit.SECONDS));
        assertFalse(taskService.startAsync(new FactorLayerValidationForm(), 9L));
        release.countDown();
        awaitFinished(9L);
    }

    @Test
    void shutdownMustExposePausedInsteadOfFalseSuccess() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(validationService.validate(any(FactorLayerValidationForm.class), eq(11L))).thenAnswer(invocation -> {
            entered.countDown();
            release.await(5, TimeUnit.SECONDS);
            return ResponseDTO.ok(new FactorLayerValidationResultVO());
        });

        assertTrue(taskService.startAsync(new FactorLayerValidationForm(), 11L));
        assertTrue(entered.await(1, TimeUnit.SECONDS));
        taskService.shutdown();

        FactorLayerValidationTaskStatusVO status = taskService.getStatus(11L);
        assertFalse(status.isRunning());
        assertEquals("PAUSED", status.getStatus());
        assertTrue(status.getMessage().contains("服务关闭"));
    }

    private FactorLayerValidationTaskStatusVO awaitFinished(Long employeeId) throws Exception {
        for (int i = 0; i < 100; i++) {
            FactorLayerValidationTaskStatusVO status = taskService.getStatus(employeeId);
            if (!status.isRunning()) return status;
            Thread.sleep(10L);
        }
        throw new AssertionError("后台验证任务未在预期时间内结束");
    }
}
