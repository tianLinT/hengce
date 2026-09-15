package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantSecurityStatusHistoryBatchDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.TickFlowInstrumentDTO;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityStatusHistoryEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantSecurityStatusHistoryCoverageVO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class QuantSecurityStatusHistoryBackfillServiceTest {

    private final QuantSecurityStatusHistoryBackfillService service =
            new QuantSecurityStatusHistoryBackfillService();

    @Test
    void listedStockShouldCoverRequestedBoundaryAndKeepStateChanges() {
        QuantSecurityEntity stock = stock(true);
        List<QuantSecurityStatusHistoryEntity> result = service.buildRows(
                stock,
                Arrays.asList(segment("2022-01-04", "2022-01-05", false),
                        segment("2022-01-06", "2022-01-10", true)),
                LocalDate.of(2022, 1, 1), LocalDate.of(2022, 1, 31), LocalDateTime.now());

        assertEquals(2, result.size());
        assertEquals(LocalDate.of(2022, 1, 1), result.get(0).getEffectiveStartDate());
        assertEquals(LocalDate.of(2022, 1, 5), result.get(0).getEffectiveEndDate());
        assertFalse(result.get(0).getStFlag());
        assertEquals(LocalDate.of(2022, 1, 31), result.get(1).getEffectiveEndDate());
        assertTrue(result.get(1).getStFlag());
        assertTrue(result.get(1).getReliableFlag());
        assertEquals("BAOSTOCK_IS_ST", result.get(1).getStatusSource());
    }

    @Test
    void inactiveStockShouldNotInferStatusAfterLastObservation() {
        QuantSecurityEntity stock = stock(false);

        List<QuantSecurityStatusHistoryEntity> result = service.buildRows(
                stock, Arrays.asList(segment("2022-01-04", "2022-06-30", false)),
                LocalDate.of(2022, 1, 1), LocalDate.of(2022, 12, 31), LocalDateTime.now());

        assertEquals(1, result.size());
        assertEquals(LocalDate.of(2022, 6, 30), result.get(0).getEffectiveEndDate());
    }

    @Test
    void delistedSegmentShouldRemainUnlisted() {
        QuantSecurityStatusHistoryBatchDTO.StatusSegment delisted =
                segment("2022-07-01", "2022-12-31", false);
        delisted.setListedFlag(false);

        List<QuantSecurityStatusHistoryEntity> result = service.buildRows(
                stock(false), Arrays.asList(delisted),
                LocalDate.of(2022, 7, 1), LocalDate.of(2022, 12, 31), LocalDateTime.now());

        assertEquals(1, result.size());
        assertFalse(result.get(0).getListedFlag());
    }

    @Test
    void shouldNotExtendAnObservationAcrossLargeUnknownBoundary() {
        QuantSecurityEntity stock = stock(true);

        List<QuantSecurityStatusHistoryEntity> result = service.buildRows(
                stock, Arrays.asList(segment("2022-03-01", "2022-06-30", false)),
                LocalDate.of(2022, 1, 1), LocalDate.of(2022, 12, 31), LocalDateTime.now());

        assertEquals(LocalDate.of(2022, 3, 1), result.get(0).getEffectiveStartDate());
        assertEquals(LocalDate.of(2022, 6, 30), result.get(0).getEffectiveEndDate());
    }

    @Test
    void listingInsideRangeShouldBeCoverageStart() {
        QuantSecurityEntity stock = stock(true);
        stock.setListingDate(LocalDate.of(2022, 3, 8));

        List<QuantSecurityStatusHistoryEntity> result = service.buildRows(
                stock, Arrays.asList(segment("2022-03-08", "2022-03-10", false)),
                LocalDate.of(2022, 1, 1), LocalDate.of(2022, 12, 31), LocalDateTime.now());

        assertEquals(LocalDate.of(2022, 3, 8), result.get(0).getEffectiveStartDate());
    }

    @Test
    void shouldRejectInvalidOrCurrentDateRange() {
        LocalDate today = LocalDate.of(2026, 9, 8);
        assertThrows(BusinessException.class, () -> service.validateRange(
                LocalDate.of(2026, 1, 2), LocalDate.of(2026, 1, 1), today));
        assertThrows(BusinessException.class, () -> service.validateRange(
                LocalDate.of(2026, 1, 1), today, today));
        assertThrows(BusinessException.class, () -> service.validateRange(
                LocalDate.of(1989, 12, 31), LocalDate.of(2020, 1, 1), today));
    }

    @Test
    void providerFailureDuringFirstProbeShouldPauseBeforeProcessingTheRest() {
        net.lab1024.sa.admin.module.business.quant.market.client.AkshareSecurityDataClient client =
                mock(net.lab1024.sa.admin.module.business.quant.market.client.AkshareSecurityDataClient.class);
        QuantSecurityStatusHistoryService historyService = mock(QuantSecurityStatusHistoryService.class);
        when(client.getSecurityStatusHistories(any(), any(), any(), anyBoolean(), anyMap(), anyMap()))
                .thenThrow(new BusinessException("BaoStock unavailable"));
        QuantSecurityStatusHistoryCoverageVO coverage = new QuantSecurityStatusHistoryCoverageVO();
        coverage.setCoveragePct(java.math.BigDecimal.ZERO);
        when(historyService.coverage(any(), any())).thenReturn(coverage);
        when(historyService.filterNotFullyCovered(any(), any(), any()))
                .thenAnswer(invocation -> invocation.getArgument(0));
        ReflectionTestUtils.setField(service, "akshareSecurityDataClient", client);
        ReflectionTestUtils.setField(service, "statusHistoryService", historyService);
        ReflectionTestUtils.setField(service, "rangeStart", LocalDate.of(2022, 1, 1));
        ReflectionTestUtils.setField(service, "rangeEnd", LocalDate.of(2022, 12, 31));

        ReflectionTestUtils.invokeMethod(service, "execute", Arrays.asList(
                stock(true), stockWithId(2L, "000001.SZ"), stockWithId(3L, "000002.SZ")));

        assertTrue(service.getStatus().isPaused());
        assertEquals(1, service.getStatus().getProcessedCount());
        assertEquals(1, service.getStatus().getFailedCount());
        assertTrue(service.getStatus().getMessage().contains("连通检测失败"));
        verify(client, times(1)).getSecurityStatusHistories(
                any(), any(), any(), anyBoolean(), anyMap(), anyMap());
    }

    @Test
    void shouldPrioritizeSupportedExchangeFallbackCandidatesWithoutDroppingOtherMarkets() {
        List<QuantSecurityEntity> ordered = service.prioritizeFallbackCoverage(Arrays.asList(
                stockWithId(1L, "600000.SH"),
                stockWithId(2L, "000002.SZ"),
                stockWithId(3L, "430001.BJ"),
                stockWithId(4L, "000001.SZ")));

        assertEquals(Arrays.asList("000001.SZ", "000002.SZ", "600000.SH", "430001.BJ"),
                ordered.stream().map(QuantSecurityEntity::getSymbol).collect(java.util.stream.Collectors.toList()));
    }

    @Test
    void shouldApplyDistinctOfficialExchangeEvidence() {
        List<QuantSecurityStatusHistoryEntity> szseRows = service.buildRows(
                stockWithId(2L, "000001.SZ"), Arrays.asList(segment("2024-01-02", "2024-12-31", false)),
                LocalDate.of(2024, 1, 1), LocalDate.of(2024, 12, 31), LocalDateTime.now());
        List<QuantSecurityStatusHistoryEntity> sseRows = service.buildRows(
                stockWithId(3L, "600234.SH"), Arrays.asList(segment("2024-01-02", "2024-12-31", true)),
                LocalDate.of(2024, 1, 1), LocalDate.of(2024, 12, 31), LocalDateTime.now());

        service.applyProviderEvidence(szseRows, "SZSE");
        service.applyProviderEvidence(sseRows, "SSE");

        assertEquals("SZSE_NAME_CHANGE", szseRows.get(0).getStatusSource());
        assertEquals("SSE_RISK_ANNOUNCEMENT_DAILY_NAME", sseRows.get(0).getStatusSource());
        assertTrue(sseRows.get(0).getStatusNote().contains("实际生效边界"));
    }

    @Test
    void shouldRejectExchangeBatchWithoutPerSymbolEvidenceProvider() {
        List<QuantSecurityStatusHistoryEntity> rows = service.buildRows(
                stock(true), Arrays.asList(segment("2024-01-02", "2024-12-31", false)),
                LocalDate.of(2024, 1, 1), LocalDate.of(2024, 12, 31), LocalDateTime.now());

        assertThrows(BusinessException.class, () -> service.applyProviderEvidence(rows, "EXCHANGE"));
    }

    @Test
    void shouldLoadAndRecordOfficialExitDatesWithoutStoppingHistoryBackfill() {
        net.lab1024.sa.admin.module.business.quant.market.client.AkshareSecurityDataClient client =
                mock(net.lab1024.sa.admin.module.business.quant.market.client.AkshareSecurityDataClient.class);
        QuantSecurityStatusHistoryService historyService = mock(QuantSecurityStatusHistoryService.class);
        TickFlowInstrumentDTO exit = new TickFlowInstrumentDTO();
        exit.setSymbol("600001.SH");
        exit.setListedFlag(false);
        exit.setDelistingDate(LocalDate.of(2023, 5, 23));
        exit.setDelistingStatus("DELISTED");
        when(client.getAllInstruments()).thenReturn(Arrays.asList(exit));
        ReflectionTestUtils.setField(service, "akshareSecurityDataClient", client);
        ReflectionTestUtils.setField(service, "statusHistoryService", historyService);

        Map<String, TickFlowInstrumentDTO> exits = service.loadOfficialExitStatuses();
        QuantSecurityEntity stock = stockWithId(9L, "600001.SH");
        service.recordOfficialExitStatuses(Arrays.asList(stock), exits);

        assertEquals(1, exits.size());
        verify(historyService).recordExchangeExitStatus(
                stock, LocalDate.of(2023, 5, 23), "DELISTED");
    }

    @Test
    void shouldLoadOfficialExitStockEvenWithoutQuoteInBackfillRange() {
        QuantSecurityDao securityDao = mock(QuantSecurityDao.class);
        QuantSecurityEntity oldDelistedStock = stockWithId(9L, "600001.SH");
        oldDelistedStock.setListedFlag(false);
        when(securityDao.selectList(any())).thenReturn(Arrays.asList(oldDelistedStock));
        ReflectionTestUtils.setField(service, "securityDao", securityDao);

        TickFlowInstrumentDTO exit = new TickFlowInstrumentDTO();
        exit.setSymbol("600001.SH");
        exit.setListedFlag(false);
        exit.setDelistingDate(LocalDate.of(2009, 12, 29));
        Map<String, TickFlowInstrumentDTO> exits = Collections.singletonMap(exit.getSymbol(), exit);

        List<QuantSecurityEntity> result = service.loadOfficialExitSecurities(exits);

        assertEquals(1, result.size());
        assertEquals("600001.SH", result.get(0).getSymbol());
        verify(securityDao).selectList(any());
    }

    @Test
    void listingAndOfficialExitShouldDefinePerStockQueryWindow() {
        QuantSecurityEntity stock = stock(false);
        stock.setListingDate(LocalDate.of(2023, 3, 8));
        TickFlowInstrumentDTO exit = new TickFlowInstrumentDTO();
        exit.setSymbol(stock.getSymbol());
        exit.setDelistingDate(LocalDate.of(2025, 7, 1));
        Map<String, TickFlowInstrumentDTO> exits = Collections.singletonMap(stock.getSymbol(), exit);

        LocalDate start = service.effectiveStart(stock, LocalDate.of(2022, 1, 1));
        LocalDate end = service.effectiveEnd(
                stock.getSymbol(), start, LocalDate.of(2026, 1, 1), exits);

        assertEquals(LocalDate.of(2023, 3, 8), start);
        assertEquals(LocalDate.of(2025, 6, 30), end);
    }

    @Test
    void officialExitBoundaryAllowsLastTradingObservationToReachDelistingDate() {
        QuantSecurityEntity stock = stock(false);

        List<QuantSecurityStatusHistoryEntity> result = service.buildRows(
                stock, Arrays.asList(segment("2022-01-03", "2022-06-27", false)),
                LocalDate.of(2022, 1, 1), LocalDate.of(2022, 6, 30),
                LocalDateTime.now(), true);

        assertEquals(1, result.size());
        assertEquals(LocalDate.of(2022, 6, 30), result.get(0).getEffectiveEndDate());
    }

    private QuantSecurityEntity stock(boolean listed) {
        QuantSecurityEntity result = new QuantSecurityEntity();
        result.setSecurityId(1L);
        result.setSymbol("600000.SH");
        result.setSecurityName("浦发银行");
        result.setSecurityType("STOCK");
        result.setListingDate(LocalDate.of(1999, 11, 10));
        result.setListedFlag(listed);
        return result;
    }

    private QuantSecurityEntity stockWithId(Long securityId, String symbol) {
        QuantSecurityEntity result = stock(true);
        result.setSecurityId(securityId);
        result.setSymbol(symbol);
        return result;
    }

    private QuantSecurityStatusHistoryBatchDTO.StatusSegment segment(
            String start, String end, boolean st) {
        QuantSecurityStatusHistoryBatchDTO.StatusSegment result =
                new QuantSecurityStatusHistoryBatchDTO.StatusSegment();
        result.setEffectiveStartDate(LocalDate.parse(start));
        result.setEffectiveEndDate(LocalDate.parse(end));
        result.setListedFlag(true);
        result.setStFlag(st);
        return result;
    }
}
