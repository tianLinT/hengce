package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.client.TickFlowClient;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.KlineSyncResultDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.TickFlowKlineDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.KlineQueryForm;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.RecoverableDataAccessException;

import java.sql.SQLNonTransientConnectionException;
import java.time.LocalDate;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantMarketServiceTest {

    @Mock
    private QuantSecurityDao securityDao;
    @Mock
    private TickFlowClient tickFlowClient;
    @Mock
    private QuantDataQualityService dataQualityService;
    @Mock
    private QuantKlinePersistenceService klinePersistenceService;
    @InjectMocks
    private QuantMarketService marketService;

    @Test
    void remoteFailureShouldNotEnterPersistenceTransaction() {
        QuantSecurityEntity security = security();
        when(securityDao.selectById(1L)).thenReturn(security);
        when(tickFlowClient.getDailyKlines("600000.SH", 60, "forward"))
                .thenThrow(new IllegalStateException("TickFlow timeout"));

        assertThrows(IllegalStateException.class, () -> marketService.syncDailyKlinesForTask(form()));

        verify(klinePersistenceService, never()).persist(any(), any(), any());
        verify(dataQualityService).markSyncFailure(1L, "TickFlow timeout");
    }

    @Test
    void communicationFailureShouldRetryPersistenceWithoutFetchingAgain() {
        QuantSecurityEntity security = security();
        TickFlowKlineDTO kline = new TickFlowKlineDTO();
        kline.setTradeDate(LocalDate.of(2026, 7, 24));
        when(securityDao.selectById(1L)).thenReturn(security);
        when(tickFlowClient.getDailyKlines("600000.SH", 60, "forward"))
                .thenReturn(Collections.singletonList(kline));
        RecoverableDataAccessException communicationFailure = new RecoverableDataAccessException(
                "Communications link failure during rollback()",
                new SQLNonTransientConnectionException("Communications link failure"));
        when(klinePersistenceService.persist(any(), any(), any()))
                .thenThrow(communicationFailure)
                .thenReturn(new KlineSyncResultDTO(1, 1));

        KlineSyncResultDTO result = marketService.syncDailyKlinesForTask(form());

        assertEquals(1, result.getWriteCount());
        verify(tickFlowClient, times(1)).getDailyKlines("600000.SH", 60, "forward");
        verify(klinePersistenceService, times(2)).persist(any(), any(), any());
        verify(dataQualityService, never()).markSyncFailure(any(), any());
    }

    @Test
    void nonCommunicationFailureShouldNotBeRetried() {
        when(securityDao.selectById(1L)).thenReturn(security());
        when(tickFlowClient.getDailyKlines("600000.SH", 60, "forward"))
                .thenReturn(Collections.singletonList(new TickFlowKlineDTO()));
        when(klinePersistenceService.persist(any(), any(), any()))
                .thenThrow(new IllegalArgumentException("invalid quote"));

        assertThrows(IllegalArgumentException.class, () -> marketService.syncDailyKlinesForTask(form()));

        verify(klinePersistenceService, times(1)).persist(any(), any(), any());
        verify(dataQualityService).markSyncFailure(1L, "invalid quote");
    }

    @Test
    void shouldRecognizeNestedRollbackCommunicationFailure() {
        RuntimeException exception = new RuntimeException("JDBC rollback",
                new SQLNonTransientConnectionException("Communications link failure during rollback()"));

        assertTrue(QuantMarketService.isCommunicationFailure(exception));
    }

    private QuantSecurityEntity security() {
        QuantSecurityEntity security = new QuantSecurityEntity();
        security.setSecurityId(1L);
        security.setSymbol("600000.SH");
        security.setSecurityName("浦发银行");
        security.setDeletedFlag(false);
        return security;
    }

    private KlineQueryForm form() {
        KlineQueryForm form = new KlineQueryForm();
        form.setSecurityId(1L);
        form.setCount(60);
        form.setAdjustType("forward");
        return form;
    }
}
