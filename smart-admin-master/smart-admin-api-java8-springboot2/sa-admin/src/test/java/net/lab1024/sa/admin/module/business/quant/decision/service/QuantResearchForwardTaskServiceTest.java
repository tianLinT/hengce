package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchChampionForwardResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchChampionForwardTaskStatusVO;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantResearchForwardTaskServiceTest {

    @Mock
    private QuantFactorLayerValidationService validationService;
    @InjectMocks
    private QuantResearchForwardTaskService taskService;

    @AfterEach
    void tearDown() {
        taskService.shutdown();
    }

    @Test
    void successfulCheckMustPublishResearchOnlyResult() throws Exception {
        ResearchChampionForwardResultVO result = new ResearchChampionForwardResultVO();
        result.setCheckpointStatus("WAITING_20_DAYS");
        when(validationService.runResearchForward(7L)).thenReturn(ResponseDTO.ok(result));

        assertTrue(taskService.startAsync(7L));
        ResearchChampionForwardTaskStatusVO status = awaitFinished(7L);

        assertEquals("SUCCESS", status.getStatus());
        assertFalse(status.isRunning());
        assertNotNull(status.getFinishTime());
        assertEquals("WAITING_20_DAYS", status.getResult().getCheckpointStatus());
        assertTrue(status.getResult().getResearchOnly());
        assertFalse(status.getResult().getProductionScoreChanged());
    }

    @Test
    void failedResponseMustPublishFailureReason() throws Exception {
        when(validationService.runResearchForward(8L))
                .thenReturn(ResponseDTO.userErrorParam("没有找到当前协议的研究验证基线"));

        assertTrue(taskService.startAsync(8L));
        ResearchChampionForwardTaskStatusVO status = awaitFinished(8L);

        assertEquals("FAILED", status.getStatus());
        assertEquals("没有找到当前协议的研究验证基线", status.getMessage());
        assertNull(status.getResult());
    }

    @Test
    void concurrentCheckMustBeRejectedAndHiddenFromOtherUsers() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(validationService.runResearchForward(9L)).thenAnswer(invocation -> {
            entered.countDown();
            release.await(1, TimeUnit.SECONDS);
            return ResponseDTO.ok(new ResearchChampionForwardResultVO());
        });

        assertTrue(taskService.startAsync(9L));
        assertTrue(entered.await(1, TimeUnit.SECONDS));
        assertFalse(taskService.startAsync(9L));

        ResearchChampionForwardTaskStatusVO otherUser = taskService.getStatus(10L);
        assertEquals("IDLE", otherUser.getStatus());
        assertFalse(otherUser.isRunning());
        assertTrue(otherUser.getMessage().contains("其他用户"));

        release.countDown();
        awaitFinished(9L);
    }

    @Test
    void shutdownMustExposePausedInsteadOfFalseSuccess() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(validationService.runResearchForward(11L)).thenAnswer(invocation -> {
            entered.countDown();
            release.await(5, TimeUnit.SECONDS);
            return ResponseDTO.ok(new ResearchChampionForwardResultVO());
        });

        assertTrue(taskService.startAsync(11L));
        assertTrue(entered.await(1, TimeUnit.SECONDS));
        taskService.shutdown();

        ResearchChampionForwardTaskStatusVO status = taskService.getStatus(11L);
        assertFalse(status.isRunning());
        assertEquals("PAUSED", status.getStatus());
        assertTrue(status.getMessage().contains("服务关闭"));
    }

    private ResearchChampionForwardTaskStatusVO awaitFinished(Long employeeId) throws Exception {
        for (int i = 0; i < 100; i++) {
            ResearchChampionForwardTaskStatusVO status = taskService.getStatus(employeeId);
            if (!status.isRunning()) return status;
            Thread.sleep(10L);
        }
        throw new AssertionError("冻结研究前向检查未在预期时间内结束");
    }
}
