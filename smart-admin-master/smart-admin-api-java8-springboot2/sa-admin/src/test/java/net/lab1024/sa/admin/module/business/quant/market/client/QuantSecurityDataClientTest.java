package net.lab1024.sa.admin.module.business.quant.market.client;

import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantKlineDataResultDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.TickFlowKlineDTO;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantDataSourceHealthService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantSecurityDataClientTest {

    @Mock
    private AkshareSecurityDataClient akshareClient;
    @Mock
    private TickFlowClient tickFlowClient;
    @Mock
    private QuantDataSourceHealthService dataSourceHealthService;
    @InjectMocks
    private QuantSecurityDataClient securityDataClient;

    @Test
    void shouldPreferAkshareDailyKline() {
        QuantKlineDataResultDTO akshareResult = new QuantKlineDataResultDTO(
                Collections.singletonList(new TickFlowKlineDTO()), "AKShare新浪A股日K");
        when(akshareClient.isConfigured()).thenReturn(true);
        when(akshareClient.getDailyKlines("600519.SH", "STOCK", 5, "forward", false))
                .thenReturn(akshareResult);

        QuantKlineDataResultDTO result = securityDataClient.getDailyKlines(
                "600519.SH", "STOCK", 5, "forward");

        assertEquals("AKShare新浪A股日K", result.getDataSource());
        assertEquals(1, result.getItems().size());
        verify(tickFlowClient, never()).getDailyKlines("600519.SH", 5, "forward");
    }

    @Test
    void shouldForwardForceRefreshToAkshare() {
        QuantKlineDataResultDTO akshareResult = new QuantKlineDataResultDTO(
                Collections.singletonList(new TickFlowKlineDTO()), "AKShare腾讯日K");
        when(akshareClient.isConfigured()).thenReturn(true);
        when(akshareClient.getDailyKlines("600519.SH", "STOCK", 5, "forward", true))
                .thenReturn(akshareResult);

        QuantKlineDataResultDTO result = securityDataClient.getDailyKlines(
                "600519.SH", "STOCK", 5, "forward", true);

        assertEquals("AKShare腾讯日K", result.getDataSource());
        verify(akshareClient).getDailyKlines("600519.SH", "STOCK", 5, "forward", true);
    }

    @Test
    void shouldFallbackToTickFlowWhenAkshareFails() {
        when(akshareClient.isConfigured()).thenReturn(true);
        when(akshareClient.getDailyKlines("510050.SH", "ETF", 5, "forward", false))
                .thenThrow(new IllegalStateException("AKShare unavailable"));
        when(tickFlowClient.getDailyKlines("510050.SH", 5, "forward"))
                .thenReturn(Collections.singletonList(new TickFlowKlineDTO()));

        QuantKlineDataResultDTO result = securityDataClient.getDailyKlines(
                "510050.SH", "ETF", 5, "forward");

        assertEquals("TickFlow", result.getDataSource());
        assertEquals(1, result.getItems().size());
        verify(tickFlowClient).getDailyKlines("510050.SH", 5, "forward");
    }

    @Test
    void shouldKeepBothFailureReasonsWhenFallbackAlsoFails() {
        when(akshareClient.isConfigured()).thenReturn(true);
        when(akshareClient.getDailyKlines("000016.SZ", "STOCK", 1500, "forward", false))
                .thenThrow(new IllegalStateException("AKShare connection reset"));
        when(tickFlowClient.getDailyKlines("000016.SZ", 1500, "forward"))
                .thenThrow(new IllegalStateException("TickFlow circuit open"));

        RuntimeException exception = assertThrows(RuntimeException.class, () ->
                securityDataClient.getDailyKlines("000016.SZ", "STOCK", 1500, "forward"));

        assertTrue(exception.getMessage().contains("AKShare connection reset"));
        assertTrue(exception.getMessage().contains("TickFlow circuit open"));
    }
}
