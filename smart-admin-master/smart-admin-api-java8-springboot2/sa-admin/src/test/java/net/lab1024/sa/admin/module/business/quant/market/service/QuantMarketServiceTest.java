package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.client.QuantSecurityDataClient;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.KlineSyncResultDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantKlineDataResultDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.TickFlowKlineDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.KlineQueryForm;
import net.lab1024.sa.base.module.support.redis.RedisService;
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
    private QuantSecurityDataClient securityDataClient;
    @Mock
    private QuantDataQualityService dataQualityService;
    @Mock
    private RedisService redisService;
    @Mock
    private QuantKlinePersistenceService klinePersistenceService;
    @InjectMocks
    private QuantMarketService marketService;

    @Test
    void remoteFailureShouldNotEnterPersistenceTransaction() {
        QuantSecurityEntity security = security();
        when(securityDao.selectById(1L)).thenReturn(security);
        when(securityDataClient.getDailyKlines("600000.SH", "STOCK", 60, "forward"))
                .thenThrow(new IllegalStateException("TickFlow timeout"));

        assertThrows(IllegalStateException.class, () -> marketService.syncDailyKlinesForTask(form()));

        verify(klinePersistenceService, never()).persist(any(), any(), any());
        verify(dataQualityService).markSyncFailure(1L, "TickFlow timeout");
    }

    @Test
    void manualSingleSecuritySyncShouldForceRefresh() {
        QuantSecurityEntity security = security();
        TickFlowKlineDTO kline = new TickFlowKlineDTO();
        kline.setTradeDate(LocalDate.of(2026, 8, 6));
        when(securityDao.selectById(1L)).thenReturn(security);
        when(securityDataClient.getDailyKlines("600000.SH", "STOCK", 60, "forward", true))
                .thenReturn(new QuantKlineDataResultDTO(Collections.singletonList(kline), "AKShare新浪A股日K+收盘分钟聚合"));
        when(klinePersistenceService.persist(any(), any(), any()))
                .thenReturn(new KlineSyncResultDTO(1, 1, LocalDate.of(2026, 8, 6),
                        LocalDate.of(2026, 8, 6), "COMPLETE", "已覆盖最新交易日"));

        marketService.syncDailyKlines(form());

        verify(securityDataClient).getDailyKlines("600000.SH", "STOCK", 60, "forward", true);
    }

    @Test
    void communicationFailureShouldRetryPersistenceWithoutFetchingAgain() {
        QuantSecurityEntity security = security();
        TickFlowKlineDTO kline = new TickFlowKlineDTO();
        kline.setTradeDate(LocalDate.of(2026, 7, 24));
        when(securityDao.selectById(1L)).thenReturn(security);
        when(securityDataClient.getDailyKlines("600000.SH", "STOCK", 60, "forward"))
                .thenReturn(new QuantKlineDataResultDTO(Collections.singletonList(kline), "AKShare新浪A股日K"));
        RecoverableDataAccessException communicationFailure = new RecoverableDataAccessException(
                "Communications link failure during rollback()",
                new SQLNonTransientConnectionException("Communications link failure"));
        when(klinePersistenceService.persist(any(), any(), any()))
                .thenThrow(communicationFailure)
                .thenReturn(new KlineSyncResultDTO(1, 1));

        KlineSyncResultDTO result = marketService.syncDailyKlinesForTask(form());

        assertEquals(1, result.getWriteCount());
        verify(securityDataClient, times(1)).getDailyKlines("600000.SH", "STOCK", 60, "forward");
        verify(klinePersistenceService, times(2)).persist(any(), any(), any());
        verify(dataQualityService, never()).markSyncFailure(any(), any());
    }

    @Test
    void nonCommunicationFailureShouldNotBeRetried() {
        when(securityDao.selectById(1L)).thenReturn(security());
        when(securityDataClient.getDailyKlines("600000.SH", "STOCK", 60, "forward"))
                .thenReturn(new QuantKlineDataResultDTO(Collections.singletonList(new TickFlowKlineDTO()), "AKShare新浪A股日K"));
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

    @Test
    void syncMessageShouldExposeReturnedDateRangeAndStaleData() {
        KlineSyncResultDTO result = new KlineSyncResultDTO(1500, 1500,
                LocalDate.of(2018, 1, 2), LocalDate.of(2024, 3, 29),
                "MISSING_LATEST", "缺少最新交易日2026-07-24的数据");

        String message = QuantMarketService.buildKlineSyncMessage("浦发银行", result);

        assertTrue(message.contains("数据源返回1500根浦发银行日K"));
        assertTrue(message.contains("2018-01-02至2024-03-29"));
        assertTrue(message.contains("最新日K明显滞后"));
    }

    private QuantSecurityEntity security() {
        QuantSecurityEntity security = new QuantSecurityEntity();
        security.setSecurityId(1L);
        security.setSymbol("600000.SH");
        security.setSecurityName("浦发银行");
        security.setSecurityType("STOCK");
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


