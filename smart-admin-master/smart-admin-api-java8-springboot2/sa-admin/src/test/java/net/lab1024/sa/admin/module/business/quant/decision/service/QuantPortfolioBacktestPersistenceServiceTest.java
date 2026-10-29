package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantPortfolioBacktestRunDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPortfolioBacktestOrderEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantPortfolioBacktestRunEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.PortfolioBacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestOrderVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.manager.QuantPortfolioBacktestHoldingManager;
import net.lab1024.sa.admin.module.business.quant.decision.manager.QuantPortfolioBacktestOrderManager;
import net.lab1024.sa.admin.module.business.quant.decision.manager.QuantPortfolioBacktestSnapshotManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantPortfolioBacktestPersistenceServiceTest {

    @Mock private QuantPortfolioBacktestRunDao runDao;
    @Mock private QuantPortfolioBacktestOrderManager orderManager;
    @Mock private QuantPortfolioBacktestSnapshotManager snapshotManager;
    @Mock private QuantPortfolioBacktestHoldingManager holdingManager;
    @InjectMocks private QuantPortfolioBacktestPersistenceService service;

    @Test
    void persistShouldUseIndependentTransaction() throws Exception {
        Method method = QuantPortfolioBacktestPersistenceService.class.getMethod(
                "persist", Long.class, PortfolioBacktestForm.class, QuantFactorConfigEntity.class,
                PortfolioBacktestResultVO.class);

        Transactional transactional = method.getAnnotation(Transactional.class);

        assertEquals(Propagation.REQUIRES_NEW, transactional.propagation());
    }

    @Test
    void persistShouldSubmitLargeOrderResultWithConfiguredBatchSize() {
        PortfolioBacktestResultVO result = new PortfolioBacktestResultVO();
        for (int i = 0; i < 1200; i++) {
            PortfolioBacktestOrderVO order = new PortfolioBacktestOrderVO();
            order.setSecurityId((long) i + 1);
            result.getOrders().add(order);
        }
        doAnswer(invocation -> {
            QuantPortfolioBacktestRunEntity run = invocation.getArgument(0);
            run.setRunId(88L);
            return 1;
        }).when(runDao).insert(any(QuantPortfolioBacktestRunEntity.class));
        when(orderManager.saveBatch(any(), eq(500))).thenReturn(true);

        PortfolioBacktestForm form = new PortfolioBacktestForm();
        form.setStrategyVersionId(9L);
        QuantFactorConfigEntity config = new QuantFactorConfigEntity();
        result.setFactorConfigFingerprint(QuantFactorConfigFingerprint.of(config));
        service.persist(1L, form, config, result);

        ArgumentCaptor<QuantPortfolioBacktestRunEntity> runCaptor =
                ArgumentCaptor.forClass(QuantPortfolioBacktestRunEntity.class);
        verify(runDao).insert(runCaptor.capture());
        JSONObject parameters = JSON.parseObject(runCaptor.getValue().getParametersJson());
        assertEquals(9L, runCaptor.getValue().getStrategyVersionId());
        assertEquals(result.getFactorConfigFingerprint(), parameters.getString("factorConfigFingerprint"));
        assertEquals(JSON.toJSONString(config), parameters.getJSONObject("strategyConfig").toJSONString());
        ArgumentCaptor<List<QuantPortfolioBacktestOrderEntity>> captor = ArgumentCaptor.forClass(List.class);
        verify(orderManager).saveBatch(captor.capture(), eq(500));
        assertEquals(1200, captor.getValue().size());
        assertEquals(88L, result.getRunId());
        assertEquals(88L, captor.getValue().get(1199).getRunId());
        verify(snapshotManager, never()).saveBatch(any(), eq(500));
        verify(holdingManager, never()).saveBatch(any(), eq(500));
    }

    @Test
    void persistShouldPropagateBatchFailureAndStopRemainingWrites() {
        PortfolioBacktestResultVO result = new PortfolioBacktestResultVO();
        result.getOrders().add(new PortfolioBacktestOrderVO());
        doAnswer(invocation -> {
            QuantPortfolioBacktestRunEntity run = invocation.getArgument(0);
            run.setRunId(99L);
            return 1;
        }).when(runDao).insert(any(QuantPortfolioBacktestRunEntity.class));
        when(orderManager.saveBatch(any(), eq(500)))
                .thenThrow(new DataAccessResourceFailureException("connection lost"));

        assertThrows(DataAccessResourceFailureException.class,
                () -> service.persist(1L, new PortfolioBacktestForm(), new QuantFactorConfigEntity(), result));

        verify(snapshotManager, never()).saveBatch(any(), eq(500));
        verify(holdingManager, never()).saveBatch(any(), eq(500));
    }
}
