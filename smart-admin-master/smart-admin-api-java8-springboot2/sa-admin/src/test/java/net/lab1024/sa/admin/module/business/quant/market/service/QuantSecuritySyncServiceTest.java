package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.dto.TickFlowInstrumentDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class QuantSecuritySyncServiceTest {

    @Test
    void delistedInstrumentShouldRecordCurrentSnapshotThenOfficialEffectiveDate() {
        QuantSecurityStatusHistoryService historyService = mock(QuantSecurityStatusHistoryService.class);
        QuantSecuritySyncService service = new QuantSecuritySyncService();
        ReflectionTestUtils.setField(service, "securityStatusHistoryService", historyService);
        QuantSecurityEntity security = stock();
        TickFlowInstrumentDTO source = new TickFlowInstrumentDTO();
        source.setListedFlag(false);
        source.setDelistingDate(LocalDate.of(2002, 6, 14));
        source.setDelistingStatus("DELISTED");

        ReflectionTestUtils.invokeMethod(service, "recordStatusHistory", security, source);

        InOrder order = inOrder(historyService);
        order.verify(historyService).recordCurrentStatus(
                security, LocalDate.now(), "MASTER_SYNC", true);
        order.verify(historyService).recordExchangeExitStatus(
                security, LocalDate.of(2002, 6, 14), "DELISTED");
    }

    @Test
    void listedInstrumentShouldNotCreateHistoricalExit() {
        QuantSecurityStatusHistoryService historyService = mock(QuantSecurityStatusHistoryService.class);
        QuantSecuritySyncService service = new QuantSecuritySyncService();
        ReflectionTestUtils.setField(service, "securityStatusHistoryService", historyService);
        QuantSecurityEntity security = stock();
        TickFlowInstrumentDTO source = new TickFlowInstrumentDTO();
        source.setListedFlag(true);

        ReflectionTestUtils.invokeMethod(service, "recordStatusHistory", security, source);

        verify(historyService).recordCurrentStatus(security, LocalDate.now(), "MASTER_SYNC", true);
        verify(historyService, never()).recordExchangeExitStatus(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    private QuantSecurityEntity stock() {
        QuantSecurityEntity result = new QuantSecurityEntity();
        result.setSecurityId(3L);
        result.setSymbol("000003.SZ");
        result.setSecurityName("PT金田Ａ");
        result.setSecurityType("STOCK");
        result.setListingDate(LocalDate.of(1991, 1, 14));
        result.setListedFlag(false);
        return result;
    }
}
