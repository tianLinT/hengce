package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.client.AkshareSecurityDataClient;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantMarketCapHistoryDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityMarketCapSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityMarketCapSnapshotDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantMarketCapBackfillStatusVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantMarketCapCoverageVO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.anyInt;
import static org.mockito.Mockito.anyList;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class QuantMarketCapSnapshotServiceTest {
    private final QuantMarketCapSnapshotService service = new QuantMarketCapSnapshotService();
    private final PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);

    @BeforeEach
    void configureTransactionManager() {
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        ReflectionTestUtils.setField(service, "transactionManager", transactionManager);
    }

    @AfterEach
    void shutdownExecutors() {
        service.destroy();
    }

    @Test
    void convertRejectsFutureSharesAndAdjustedPrices() {
        QuantMarketCapHistoryDTO history = new QuantMarketCapHistoryDTO();
        history.setSource("test");
        history.setItems(Arrays.asList(
                item("2025-06-01", "2025-05-01", "RAW", true),
                item("2025-06-01", "2025-06-02", "RAW", true),
                item("2025-06-01", "2025-05-01", "forward", true)));

        List<QuantSecurityMarketCapSnapshotEntity> rows = service.convert(1L, history);

        assertEquals(1, rows.size());
        assertEquals("RAW", rows.get(0).getPriceBasis());
        assertTrue(rows.get(0).getReliableFlag());
    }

    @Test
    void missingFloatMarketValueIsPersistedButNotMarkedReliable() {
        QuantMarketCapHistoryDTO history = new QuantMarketCapHistoryDTO();
        QuantMarketCapHistoryDTO.MarketCapItem item = item(
                "2025-06-01", "2025-05-01", "RAW", false);
        item.setFloatShares(null);
        item.setFloatMarketValue(null);
        history.setItems(Arrays.asList(item));

        List<QuantSecurityMarketCapSnapshotEntity> rows = service.convert(1L, history);

        assertEquals(1, rows.size());
        assertFalse(rows.get(0).getReliableFlag());
    }

    @Test
    void coverageUsesRealDailyObservationsAsDenominator() {
        QuantSecurityMarketCapSnapshotDao dao = mock(QuantSecurityMarketCapSnapshotDao.class);
        QuantMarketCapCoverageVO stored = new QuantMarketCapCoverageVO();
        stored.setRequiredObservationCount(100L);
        stored.setRequiredSecurityCount(10L);
        stored.setSupportedRequiredObservationCount(90L);
        stored.setSupportedRequiredSecurityCount(9L);
        QuantMarketCapCoverageVO reliable = new QuantMarketCapCoverageVO();
        reliable.setReliableObservationCount(60L);
        reliable.setCoveredSecurityCount(8L);
        reliable.setSupportedReliableObservationCount(60L);
        reliable.setSupportedCoveredSecurityCount(8L);
        when(dao.selectRequiredCoverage(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31)))
                .thenReturn(stored);
        when(dao.selectReliableCoverage(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31)))
                .thenReturn(reliable);
        when(dao.countUnreliable(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31)))
                .thenReturn(5L);
        ReflectionTestUtils.setField(service, "marketCapSnapshotDao", dao);

        QuantMarketCapCoverageVO result = service.coverage(
                LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31));

        assertTrue(result.isTableReady());
        assertEquals(new BigDecimal("60.00"), result.getCoveragePct());
        assertEquals(new BigDecimal("66.67"), result.getSupportedCoveragePct());
        assertEquals(40L, result.getMissingObservationCount().longValue());
        assertEquals(30L, result.getSupportedMissingObservationCount().longValue());
        assertEquals(5L, result.getUnreliableSnapshotCount().longValue());
    }

    @Test
    void missingUpgradeTableMustBeReportedInsteadOfStartingWithFakeCoverage() {
        QuantSecurityMarketCapSnapshotDao dao = mock(QuantSecurityMarketCapSnapshotDao.class);
        when(dao.probeTable()).thenThrow(new IllegalStateException("table missing"));
        ReflectionTestUtils.setField(service, "marketCapSnapshotDao", dao);

        QuantMarketCapCoverageVO result = service.coverage(
                LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31));

        assertFalse(result.isTableReady());
        assertTrue(result.getMessage().contains("SQL"));
        assertEquals(BigDecimal.ZERO.setScale(2), result.getCoveragePct());
    }

    @Test
    void coverageQueryFailureDoesNotMisreportExistingTableAsMissing() {
        QuantSecurityMarketCapSnapshotDao dao = mock(QuantSecurityMarketCapSnapshotDao.class);
        when(dao.selectRequiredCoverage(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31)))
                .thenThrow(new IllegalStateException("query timeout"));
        ReflectionTestUtils.setField(service, "marketCapSnapshotDao", dao);

        QuantMarketCapCoverageVO result = service.coverage(
                LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31));

        assertTrue(result.isTableReady());
        assertTrue(result.getMessage().contains("统计暂时不可用"));
    }

    @Test
    void reliableCoverageFailureKeepsSuccessfullyCalculatedDenominator() {
        QuantSecurityMarketCapSnapshotDao dao = mock(QuantSecurityMarketCapSnapshotDao.class);
        LocalDate start = LocalDate.of(2025, 1, 1);
        LocalDate end = LocalDate.of(2025, 12, 31);
        QuantMarketCapCoverageVO required = new QuantMarketCapCoverageVO();
        required.setRequiredObservationCount(100L);
        required.setRequiredSecurityCount(10L);
        required.setSupportedRequiredObservationCount(90L);
        required.setSupportedRequiredSecurityCount(9L);
        when(dao.selectRequiredCoverage(start, end)).thenReturn(required);
        when(dao.selectReliableCoverage(start, end)).thenThrow(new IllegalStateException("query timeout"));
        ReflectionTestUtils.setField(service, "marketCapSnapshotDao", dao);

        QuantMarketCapCoverageVO result = service.coverage(start, end);

        assertTrue(result.isTableReady());
        assertEquals(100L, result.getRequiredObservationCount().longValue());
        assertEquals(10L, result.getRequiredSecurityCount().longValue());
        assertEquals(90L, result.getSupportedRequiredObservationCount().longValue());
        assertEquals(BigDecimal.ZERO.setScale(2), result.getCoveragePct());
        assertTrue(result.getMessage().contains("可靠覆盖统计暂时不可用"));
    }

    @Test
    void asynchronousCoverageRefreshReturnsImmediatelyAndCoalescesRepeatedClicks() throws Exception {
        QuantSecurityMarketCapSnapshotDao dao = mock(QuantSecurityMarketCapSnapshotDao.class);
        LocalDate start = LocalDate.of(2025, 1, 1);
        LocalDate end = LocalDate.of(2025, 12, 31);
        CountDownLatch queryStarted = new CountDownLatch(1);
        CountDownLatch releaseQuery = new CountDownLatch(1);
        QuantMarketCapCoverageVO required = new QuantMarketCapCoverageVO();
        required.setRequiredObservationCount(100L);
        required.setRequiredSecurityCount(10L);
        QuantMarketCapCoverageVO reliable = new QuantMarketCapCoverageVO();
        reliable.setReliableObservationCount(90L);
        reliable.setCoveredSecurityCount(9L);
        when(dao.selectRequiredCoverage(start, end)).thenAnswer(invocation -> {
            queryStarted.countDown();
            assertTrue(releaseQuery.await(2, TimeUnit.SECONDS));
            return required;
        });
        when(dao.selectReliableCoverage(start, end)).thenReturn(reliable);
        ReflectionTestUtils.setField(service, "marketCapSnapshotDao", dao);

        QuantMarketCapCoverageVO first = service.coverageStatus(start, end, true);
        assertTrue(first.isCalculating());
        assertTrue(queryStarted.await(1, TimeUnit.SECONDS));
        assertTrue(service.coverageStatus(start, end, true).isCalculating());
        releaseQuery.countDown();

        QuantMarketCapCoverageVO completed = first;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (completed.isCalculating() && System.nanoTime() < deadline) {
            Thread.sleep(10L);
            completed = service.coverageStatus(start, end, false);
        }
        assertFalse(completed.isCalculating());
        assertEquals(new BigDecimal("90.00"), completed.getCoveragePct());
        verify(dao, times(1)).selectRequiredCoverage(start, end);
    }

    @Test
    void unsupportedBeijingStocksAreSkippedAndOnlyTransientFailuresAreRetried() throws Exception {
        QuantSecurityDao securityDao = mock(QuantSecurityDao.class);
        QuantSecurityMarketCapSnapshotDao snapshotDao = mock(QuantSecurityMarketCapSnapshotDao.class);
        AkshareSecurityDataClient client = mock(AkshareSecurityDataClient.class);
        List<QuantSecurityEntity> securities = Arrays.asList(
                security(1L, "920001.BJ", "BJ"),
                security(2L, "600001.SH", "SH"),
                security(3L, "000001.SZ", "SZ"),
                security(4L, "600002.SH", "SH"),
                security(5L, "000002.SZ", "SZ"),
                security(6L, "600003.SH", "SH"),
                security(7L, "600004.SH", "SH"));
        when(securityDao.selectMarketCapBackfillUniverse(
                org.mockito.ArgumentMatchers.any(LocalDate.class)))
                .thenReturn(securities);
        when(snapshotDao.selectEarliestMissingTradeDate(
                org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.any(LocalDate.class),
                org.mockito.ArgumentMatchers.any(LocalDate.class)))
                .thenReturn(LocalDate.of(2025, 6, 1));
        AtomicInteger active = new AtomicInteger();
        AtomicInteger maxActive = new AtomicInteger();
        AtomicInteger transientFailures = new AtomicInteger(1);
        when(client.getMarketCapHistory(anyString(), anyInt(), eq(false))).thenAnswer(invocation -> {
            int current = active.incrementAndGet();
            maxActive.accumulateAndGet(current, Math::max);
            try {
                Thread.sleep(80L);
                String symbol = invocation.getArgument(0);
                if ("600003.SH".equals(symbol) && transientFailures.getAndDecrement() > 0) {
                    throw new IllegalStateException("proxy connection timeout");
                }
                if ("600004.SH".equals(symbol)) {
                    throw new BusinessException("未形成可靠市值快照：历史股本为空");
                }
                QuantMarketCapHistoryDTO history = new QuantMarketCapHistoryDTO();
                history.setItems(Arrays.asList(item("2025-06-01", "2025-05-01", "RAW", true)));
                return history;
            } finally {
                active.decrementAndGet();
            }
        });
        when(snapshotDao.upsertBatch(anyList())).thenReturn(1);
        ReflectionTestUtils.setField(service, "securityDao", securityDao);
        ReflectionTestUtils.setField(service, "marketCapSnapshotDao", snapshotDao);
        ReflectionTestUtils.setField(service, "akshareSecurityDataClient", client);

        assertTrue(service.startAsync(1500));
        QuantMarketCapBackfillStatusVO status = waitUntilFinished();

        assertEquals(7, status.getProcessedCount());
        assertEquals(4, status.getSuccessCount());
        assertEquals(1, status.getFailedCount());
        assertEquals(1, status.getRetryableFailureCount());
        assertEquals(2, status.getSkippedCount());
        assertTrue(maxActive.get() >= 2);
        assertTrue(maxActive.get() <= 3);
        assertTrue(status.getRecentFailures().stream().anyMatch(value -> value.contains("600003.SH")));
        assertTrue(status.getRecentSkips().stream().anyMatch(value -> value.contains("920001.BJ")));
        assertTrue(status.getRecentSkips().stream().anyMatch(value -> value.contains("600004.SH")));
        verify(client, never()).getMarketCapHistory(eq("920001.BJ"), anyInt(), eq(false));
        assertTrue(status.getCoverage().isTableReady());
        assertTrue(status.getCoverage().getMessage().contains("刷新"));

        assertTrue(status.isCanRetry());
        assertTrue(service.retryFailedAsync());
        QuantMarketCapBackfillStatusVO retryStatus = waitUntilFinished();
        assertEquals(1, retryStatus.getTotalCount());
        assertEquals(1, retryStatus.getSuccessCount());
        assertEquals(0, retryStatus.getFailedCount());
        assertEquals(0, retryStatus.getSkippedCount());
        verify(client, times(2)).getMarketCapHistory(eq("600003.SH"), anyInt(), eq(false));
        verify(client, times(1)).getMarketCapHistory(eq("600004.SH"), anyInt(), eq(false));
    }

    @Test
    void communicationTimeoutIsNotImmediatelyReplayedWhileOriginalSqlMayStillRun() {
        QuantSecurityMarketCapSnapshotDao dao = mock(QuantSecurityMarketCapSnapshotDao.class);
        when(dao.upsertBatch(anyList()))
                .thenThrow(new IllegalStateException("Communications link failure: Read timed out"));
        ReflectionTestUtils.setField(service, "marketCapSnapshotDao", dao);

        assertThrows(RuntimeException.class,
                () -> ReflectionTestUtils.invokeMethod(service, "upsertOnce", snapshotRows(40)));

        verify(dao, times(1)).upsertBatch(anyList());
    }

    @Test
    void successfulWritesUseHundredRowBatchesInIndependentTransactions() {
        QuantSecurityMarketCapSnapshotDao dao = mock(QuantSecurityMarketCapSnapshotDao.class);
        AkshareSecurityDataClient client = mock(AkshareSecurityDataClient.class);
        QuantMarketCapHistoryDTO history = new QuantMarketCapHistoryDTO();
        List<QuantMarketCapHistoryDTO.MarketCapItem> items = new ArrayList<>();
        LocalDate start = LocalDate.of(2025, 1, 1);
        for (int index = 0; index < 205; index++) {
            items.add(item(start.plusDays(index).toString(), "2024-12-01", "RAW", true));
        }
        history.setItems(items);
        when(client.getMarketCapHistory(eq("600000.SH"), eq(2000), eq(false))).thenReturn(history);
        when(dao.selectReliableTradeDates(eq(1L), eq(start), eq(start.plusDays(204))))
                .thenReturn(new ArrayList<>());
        List<Integer> batchSizes = new ArrayList<>();
        when(dao.upsertBatch(anyList())).thenAnswer(invocation -> {
            List<?> rows = invocation.getArgument(0);
            batchSizes.add(rows.size());
            return rows.size();
        });
        ReflectionTestUtils.setField(service, "marketCapSnapshotDao", dao);
        ReflectionTestUtils.setField(service, "akshareSecurityDataClient", client);

        int affected = ReflectionTestUtils.invokeMethod(
                service, "syncSecurity", security(1L, "600000.SH", "SH"), 2000, false);

        assertEquals(205, affected);
        assertEquals(Arrays.asList(100, 100, 5), batchSizes);
        verify(transactionManager, times(3)).commit(any());
    }

    @Test
    void normalBackfillWritesOnlyDatesThatAreNotAlreadyReliable() {
        QuantSecurityMarketCapSnapshotDao dao = mock(QuantSecurityMarketCapSnapshotDao.class);
        AkshareSecurityDataClient client = mock(AkshareSecurityDataClient.class);
        LocalDate start = LocalDate.of(2025, 1, 1);
        QuantMarketCapHistoryDTO history = marketCapHistory(start, 85);
        List<LocalDate> existingDates = new ArrayList<>();
        for (int index = 0; index < 80; index++) existingDates.add(start.plusDays(index));
        when(client.getMarketCapHistory(eq("600000.SH"), eq(2000), eq(false))).thenReturn(history);
        when(dao.selectReliableTradeDates(eq(1L), eq(start), eq(start.plusDays(84))))
                .thenReturn(existingDates);
        when(dao.upsertBatch(anyList())).thenAnswer(invocation -> ((List<?>) invocation.getArgument(0)).size());
        ReflectionTestUtils.setField(service, "marketCapSnapshotDao", dao);
        ReflectionTestUtils.setField(service, "akshareSecurityDataClient", client);

        int affected = ReflectionTestUtils.invokeMethod(
                service, "syncSecurity", security(1L, "600000.SH", "SH"), 2000, false);

        assertEquals(5, affected);
        verify(dao, times(1)).upsertBatch(org.mockito.ArgumentMatchers.argThat(rows -> rows.size() == 5));
    }

    @Test
    void normalBackfillSkipsDatabaseWriteWhenAllDatesAreReliable() {
        QuantSecurityMarketCapSnapshotDao dao = mock(QuantSecurityMarketCapSnapshotDao.class);
        AkshareSecurityDataClient client = mock(AkshareSecurityDataClient.class);
        LocalDate start = LocalDate.of(2025, 1, 1);
        QuantMarketCapHistoryDTO history = marketCapHistory(start, 3);
        when(client.getMarketCapHistory(eq("600000.SH"), eq(2000), eq(false))).thenReturn(history);
        when(dao.selectReliableTradeDates(eq(1L), eq(start), eq(start.plusDays(2))))
                .thenReturn(Arrays.asList(start, start.plusDays(1), start.plusDays(2)));
        ReflectionTestUtils.setField(service, "marketCapSnapshotDao", dao);
        ReflectionTestUtils.setField(service, "akshareSecurityDataClient", client);

        int affected = ReflectionTestUtils.invokeMethod(
                service, "syncSecurity", security(1L, "600000.SH", "SH"), 2000, false);

        assertEquals(0, affected);
        verify(dao, never()).upsertBatch(anyList());
    }

    @Test
    void forcedRefreshPreservesFullRewriteSemantics() {
        QuantSecurityMarketCapSnapshotDao dao = mock(QuantSecurityMarketCapSnapshotDao.class);
        AkshareSecurityDataClient client = mock(AkshareSecurityDataClient.class);
        LocalDate start = LocalDate.of(2025, 1, 1);
        QuantMarketCapHistoryDTO history = marketCapHistory(start, 3);
        when(client.getMarketCapHistory(eq("600000.SH"), eq(2000), eq(true))).thenReturn(history);
        when(dao.upsertBatch(anyList())).thenAnswer(invocation -> ((List<?>) invocation.getArgument(0)).size());
        ReflectionTestUtils.setField(service, "marketCapSnapshotDao", dao);
        ReflectionTestUtils.setField(service, "akshareSecurityDataClient", client);

        int affected = ReflectionTestUtils.invokeMethod(
                service, "syncSecurity", security(1L, "600000.SH", "SH"), 2000, true);

        assertEquals(3, affected);
        verify(dao, never()).selectReliableTradeDates(
                org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.any(LocalDate.class),
                org.mockito.ArgumentMatchers.any(LocalDate.class));
        verify(dao, times(1)).upsertBatch(anyList());
    }

    @Test
    void recentGapUsesSmallAdaptiveRemoteWindow() {
        QuantSecurityMarketCapSnapshotDao dao = mock(QuantSecurityMarketCapSnapshotDao.class);
        AkshareSecurityDataClient client = mock(AkshareSecurityDataClient.class);
        LocalDate today = LocalDate.now();
        QuantMarketCapHistoryDTO history = marketCapHistory(today.minusDays(2), 3);
        when(dao.selectEarliestMissingTradeDate(eq(1L), eq(today.minusYears(7)), eq(today)))
                .thenReturn(today.minusDays(2));
        when(client.getMarketCapHistory(eq("600000.SH"), eq(40), eq(false))).thenReturn(history);
        when(dao.upsertBatch(anyList())).thenAnswer(invocation -> ((List<?>) invocation.getArgument(0)).size());
        ReflectionTestUtils.setField(service, "marketCapSnapshotDao", dao);
        ReflectionTestUtils.setField(service, "akshareSecurityDataClient", client);

        int affected = ReflectionTestUtils.invokeMethod(
                service, "syncSecurity", security(1L, "600000.SH", "SH"), 2000, false);

        assertEquals(3, affected);
        verify(client).getMarketCapHistory("600000.SH", 40, false);
    }

    @Test
    void fullyCoveredQueueCandidateDoesNotCallRemoteSource() throws Exception {
        QuantSecurityDao securityDao = mock(QuantSecurityDao.class);
        QuantSecurityMarketCapSnapshotDao snapshotDao = mock(QuantSecurityMarketCapSnapshotDao.class);
        AkshareSecurityDataClient client = mock(AkshareSecurityDataClient.class);
        when(securityDao.selectMarketCapBackfillUniverse(
                org.mockito.ArgumentMatchers.any(LocalDate.class)))
                .thenReturn(Arrays.asList(security(1L, "600000.SH", "SH")));
        when(snapshotDao.selectEarliestMissingTradeDate(
                eq(1L), org.mockito.ArgumentMatchers.any(LocalDate.class),
                org.mockito.ArgumentMatchers.any(LocalDate.class)))
                .thenReturn(null);
        ReflectionTestUtils.setField(service, "securityDao", securityDao);
        ReflectionTestUtils.setField(service, "marketCapSnapshotDao", snapshotDao);
        ReflectionTestUtils.setField(service, "akshareSecurityDataClient", client);

        assertTrue(service.startAsync(2000));
        QuantMarketCapBackfillStatusVO status = waitUntilFinished();

        assertEquals(1, status.getProcessedCount());
        assertEquals(1, status.getSuccessCount());
        assertEquals(0, status.getWrittenRows());
        verify(client, never()).getMarketCapHistory(anyString(), anyInt(), eq(false));
        verify(snapshotDao, never()).upsertBatch(anyList());
    }

    @Test
    void databaseFailureSummaryDoesNotExposeHugeMybatisSql() {
        IllegalStateException exception = new IllegalStateException(
                "### SQL: INSERT INTO table VALUES " + repeat("(?,?,?,?,?),", 200),
                new SocketTimeoutException("Read timed out"));

        String summary = ReflectionTestUtils.invokeMethod(service, "summarizeFailure", exception);

        assertTrue(summary.contains("数据库批量写入通信异常"));
        assertTrue(summary.contains("Read timed out"));
        assertTrue(summary.length() < 350);
    }

    private List<QuantSecurityMarketCapSnapshotEntity> snapshotRows(int count) {
        return service.convert(1L, marketCapHistory(LocalDate.of(2025, 1, 1), count));
    }

    private QuantMarketCapHistoryDTO marketCapHistory(LocalDate start, int count) {
        QuantMarketCapHistoryDTO history = new QuantMarketCapHistoryDTO();
        List<QuantMarketCapHistoryDTO.MarketCapItem> items = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            items.add(item(start.plusDays(index).toString(), "2024-12-01", "RAW", true));
        }
        history.setItems(items);
        return history;
    }

    private String repeat(String value, int count) {
        StringBuilder builder = new StringBuilder(value.length() * count);
        for (int index = 0; index < count; index++) builder.append(value);
        return builder.toString();
    }

    private QuantMarketCapBackfillStatusVO waitUntilFinished() throws InterruptedException {
        long deadline = System.nanoTime() + 5_000_000_000L;
        QuantMarketCapBackfillStatusVO status = service.getStatus();
        while (status.isRunning() && System.nanoTime() < deadline) {
            Thread.sleep(20L);
            status = service.getStatus();
        }
        assertFalse(status.isRunning());
        return status;
    }

    private QuantSecurityEntity security(Long id, String symbol, String market) {
        QuantSecurityEntity security = new QuantSecurityEntity();
        security.setSecurityId(id);
        security.setSymbol(symbol);
        security.setSecurityName(symbol);
        security.setSecurityType("STOCK");
        security.setMarket(market);
        return security;
    }

    private QuantMarketCapHistoryDTO.MarketCapItem item(
            String tradeDate, String shareDate, String basis, boolean reliable) {
        QuantMarketCapHistoryDTO.MarketCapItem item = new QuantMarketCapHistoryDTO.MarketCapItem();
        item.setTradeDate(LocalDate.parse(tradeDate));
        item.setShareEffectiveDate(LocalDate.parse(shareDate));
        item.setTotalShares(new BigDecimal("1000000000"));
        item.setFloatShares(new BigDecimal("800000000"));
        item.setRawClosePrice(new BigDecimal("10"));
        item.setTotalMarketValue(new BigDecimal("10000000000"));
        item.setFloatMarketValue(new BigDecimal("8000000000"));
        item.setPriceBasis(basis);
        item.setReliableFlag(reliable);
        return item;
    }
}
