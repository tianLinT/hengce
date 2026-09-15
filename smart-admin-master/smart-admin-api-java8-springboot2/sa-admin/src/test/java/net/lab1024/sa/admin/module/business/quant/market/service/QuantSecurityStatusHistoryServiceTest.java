package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityStatusHistoryEntity;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityStatusHistoryDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantSecurityStatusHistoryCoverageVO;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class QuantSecurityStatusHistoryServiceTest {

    @Test
    void legacy920ShanghaiDuplicateShouldNotEnterCoverageDenominator() {
        QuantSecurityStatusHistoryService service = new QuantSecurityStatusHistoryService();
        QuantSecurityEntity legacy = stockWithId(1L, LocalDate.of(2023, 1, 1));
        legacy.setSymbol("920000.SH");
        legacy.setCode("920000");
        legacy.setMarket("SH");
        QuantSecurityEntity canonical = stockWithId(2L, LocalDate.of(2023, 1, 1));
        canonical.setSymbol("920000.BJ");
        canonical.setCode("920000");
        canonical.setMarket("BJ");

        List<QuantSecurityEntity> result = service.removeLegacyBseDuplicates(
                Arrays.asList(legacy, canonical));

        assertEquals(1, result.size());
        assertEquals("920000.BJ", result.get(0).getSymbol());
    }

    private final QuantSecurityStatusHistoryService service = new QuantSecurityStatusHistoryService();

    @Test
    void stRuleShouldOnlyMatchRiskPrefixOrDelistingName() {
        assertTrue(service.isStOrDelistingName("STOCK", "ST测试"));
        assertTrue(service.isStOrDelistingName("STOCK", "*ST测试"));
        assertTrue(service.isStOrDelistingName("STOCK", "GST 测试"));
        assertTrue(service.isStOrDelistingName("STOCK", "SST测试"));
        assertTrue(service.isStOrDelistingName("STOCK", "PT测试"));
        assertTrue(service.isStOrDelistingName("STOCK", "退市整理"));
        assertFalse(service.isStOrDelistingName("STOCK", "BEST科技"));
        assertFalse(service.isStOrDelistingName("ETF", "ST主题ETF"));
    }

    @Test
    void shouldPersistOfficialDelistingDateWithoutInferringEarlierStState() {
        QuantSecurityStatusHistoryDao historyDao = mock(QuantSecurityStatusHistoryDao.class);
        ReflectionTestUtils.setField(service, "historyDao", historyDao);
        QuantSecurityEntity security = stock(LocalDate.of(1991, 1, 14));
        security.setSecurityId(3L);
        security.setSymbol("000003.SZ");
        security.setMarket("SZ");
        security.setSecurityName("PT金田Ａ");
        security.setListedFlag(false);

        service.recordExchangeExitStatus(security, LocalDate.of(2002, 6, 14), "DELISTED");

        org.mockito.ArgumentCaptor<List<QuantSecurityStatusHistoryEntity>> captor =
                org.mockito.ArgumentCaptor.forClass(List.class);
        org.mockito.Mockito.verify(historyDao).upsertHistoricalBatch(captor.capture());
        QuantSecurityStatusHistoryEntity row = captor.getValue().get(0);
        assertEquals(LocalDate.of(2002, 6, 14), row.getEffectiveStartDate());
        assertFalse(row.getListedFlag());
        assertFalse(row.getStFlag());
        assertTrue(row.getReliableFlag());
        assertEquals("SZSE_DELISTING_DATE", row.getStatusSource());
        assertTrue(row.getStatusNote().contains("不推断此前ST状态"));
    }

    @Test
    void shouldMarkShanghaiTerminationWithSseSource() {
        QuantSecurityStatusHistoryDao historyDao = mock(QuantSecurityStatusHistoryDao.class);
        ReflectionTestUtils.setField(service, "historyDao", historyDao);
        QuantSecurityEntity security = stock(LocalDate.of(1999, 1, 1));
        security.setSymbol("600001.SH");
        security.setMarket("SH");

        service.recordExchangeExitStatus(security, LocalDate.of(2023, 5, 23), "DELISTED");

        org.mockito.ArgumentCaptor<List<QuantSecurityStatusHistoryEntity>> captor =
                org.mockito.ArgumentCaptor.forClass(List.class);
        org.mockito.Mockito.verify(historyDao).upsertHistoricalBatch(captor.capture());
        assertEquals("SSE_DELISTING_DATE", captor.getValue().get(0).getStatusSource());
        assertTrue(captor.getValue().get(0).getStatusNote().startsWith("上交所"));
    }

    @Test
    void shouldExcludeBeforeListingAndNewStockWindow() {
        QuantSecurityEntity security = stock(LocalDate.of(2026, 1, 1));

        assertEquals("NOT_LISTED_YET", service.evaluate(security, quote(LocalDate.of(2025, 12, 31), 1000),
                Collections.emptyList()).getCode());
        assertEquals("NEW_STOCK", service.evaluate(security, quote(LocalDate.of(2026, 1, 30), 1000),
                Collections.emptyList()).getCode());
        assertTrue(service.evaluate(security, quote(LocalDate.of(2026, 3, 5), 1000),
                Collections.emptyList()).isEligible());
    }

    @Test
    void reliableStHistoryShouldExcludeObservation() {
        QuantSecurityStatusHistoryEntity history = history(LocalDate.of(2026, 1, 1), true, true, true);
        QuantSecurityStatusHistoryService.Evaluation result = service.evaluate(
                stock(LocalDate.of(2020, 1, 1)), quote(LocalDate.of(2026, 3, 5), 1000),
                Collections.singletonList(history));

        assertFalse(result.isEligible());
        assertTrue(result.isHistoryCovered());
        assertEquals("ST_OR_DELISTING", result.getCode());
    }

    @Test
    void shouldNotUseCurrentDelistedFlagToRewritePastWithoutHistory() {
        QuantSecurityEntity security = stock(LocalDate.of(2020, 1, 1));
        security.setListedFlag(false);

        QuantSecurityStatusHistoryService.Evaluation result = service.evaluate(
                security, quote(LocalDate.of(2024, 6, 3), 1000), Collections.emptyList());

        assertTrue(result.isEligible());
        assertFalse(result.isHistoryCovered());
        assertEquals("INFERRED_FROM_LISTING_AND_QUOTE", result.getCode());
    }

    @Test
    void suspendedDailyBarShouldBeExcluded() {
        QuantSecurityStatusHistoryService.Evaluation result = service.evaluate(
                stock(LocalDate.of(2020, 1, 1)), quote(LocalDate.of(2026, 3, 5), 0), Collections.emptyList());

        assertFalse(result.isEligible());
        assertEquals("SUSPENDED", result.getCode());
    }

    @Test
    void reliableNormalHistoryShouldBeEligible() {
        QuantSecurityStatusHistoryEntity history = history(LocalDate.of(2026, 1, 1), true, false, true);
        QuantSecurityStatusHistoryService.Evaluation result = service.evaluate(
                stock(LocalDate.of(2020, 1, 1)), quote(LocalDate.of(2026, 3, 5), 1000),
                Collections.singletonList(history));

        assertTrue(result.isEligible());
        assertTrue(result.isHistoryCovered());
        assertEquals("STATUS_HISTORY", result.getCode());
    }

    @Test
    void reliableDelistingWithoutTargetQuoteShouldWriteOffAtZero() {
        LocalDate scoreDate = LocalDate.of(2026, 3, 2);
        LocalDate targetDate = LocalDate.of(2026, 3, 9);
        NavigableMap<LocalDate, BigDecimal> prices = prices(scoreDate, "10");
        prices.put(targetDate, BigDecimal.ZERO);
        QuantSecurityStatusHistoryEntity delisted = history(targetDate, false, false, true);

        QuantSecurityStatusHistoryService.ForwardPriceEvaluation result = service.evaluateForwardPrice(
                stock(LocalDate.of(2020, 1, 1)), scoreDate, targetDate, prices,
                Collections.singletonList(delisted));

        assertTrue(result.isAvailable());
        assertTrue(result.isWrittenOff());
        assertFalse(result.isCarriedForward());
        assertEquals(0, BigDecimal.ZERO.compareTo(result.getPrice()));
    }

    @Test
    void stWithoutTargetQuoteShouldCarryLastCloseInsteadOfWriteOff() {
        LocalDate scoreDate = LocalDate.of(2026, 3, 2);
        LocalDate targetDate = LocalDate.of(2026, 3, 9);
        NavigableMap<LocalDate, BigDecimal> prices = prices(scoreDate, "10");
        prices.put(LocalDate.of(2026, 3, 5), new BigDecimal("9.50"));
        QuantSecurityStatusHistoryEntity st = history(targetDate, true, true, true);

        QuantSecurityStatusHistoryService.ForwardPriceEvaluation result = service.evaluateForwardPrice(
                stock(LocalDate.of(2020, 1, 1)), scoreDate, targetDate, prices,
                Collections.singletonList(st));

        assertTrue(result.isAvailable());
        assertTrue(result.isCarriedForward());
        assertFalse(result.isWrittenOff());
        assertEquals(0, new BigDecimal("9.50").compareTo(result.getPrice()));
    }

    @Test
    void suspensionWithoutStatusEvidenceShouldCarryLastClose() {
        LocalDate scoreDate = LocalDate.of(2026, 3, 2);
        LocalDate targetDate = LocalDate.of(2026, 3, 9);
        NavigableMap<LocalDate, BigDecimal> prices = prices(scoreDate, "10");
        prices.put(targetDate, BigDecimal.ZERO);

        QuantSecurityStatusHistoryService.ForwardPriceEvaluation result = service.evaluateForwardPrice(
                stock(LocalDate.of(2020, 1, 1)), scoreDate, targetDate, prices, Collections.emptyList());

        assertTrue(result.isAvailable());
        assertTrue(result.isCarriedForward());
        assertFalse(result.isWrittenOff());
        assertEquals(scoreDate, result.getPriceDate());
    }

    @Test
    void coverageShouldReportEmptyStockPoolWithoutHistoryQuery() {
        QuantSecurityDao securityDao = mock(QuantSecurityDao.class);
        QuantSecurityStatusHistoryDao historyDao = mock(QuantSecurityStatusHistoryDao.class);
        when(securityDao.selectList(any())).thenReturn(Collections.emptyList());
        ReflectionTestUtils.setField(service, "securityDao", securityDao);
        ReflectionTestUtils.setField(service, "historyDao", historyDao);

        QuantSecurityStatusHistoryCoverageVO result = service.coverage(
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 31));

        assertEquals(0, result.getListedStockCount());
        assertEquals(BigDecimal.ZERO, result.getCoveragePct());
    }

    @Test
    void coverageShouldCountReliablePerStockAndKeepInferredSeparate() {
        QuantSecurityDao securityDao = mock(QuantSecurityDao.class);
        QuantSecurityStatusHistoryDao historyDao = mock(QuantSecurityStatusHistoryDao.class);
        QuantSecurityEntity first = stock(LocalDate.of(2020, 1, 1));
        first.setSecurityId(1L);
        QuantSecurityEntity second = stock(LocalDate.of(2020, 1, 1));
        second.setSecurityId(2L);
        when(securityDao.selectList(any())).thenReturn(Arrays.asList(first, second));
        QuantSecurityStatusHistoryEntity reliable = history(LocalDate.of(2026, 1, 1), true, false, true);
        reliable.setSecurityId(1L);
        QuantSecurityStatusHistoryEntity inferred = history(LocalDate.of(2026, 1, 1), true, false, false);
        inferred.setSecurityId(2L);
        when(historyDao.selectEffectiveRange(anyList(), any(), any())).thenReturn(Arrays.asList(reliable, inferred));
        ReflectionTestUtils.setField(service, "securityDao", securityDao);
        ReflectionTestUtils.setField(service, "historyDao", historyDao);

        QuantSecurityStatusHistoryCoverageVO result = service.coverage(
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 31));

        assertEquals(2, result.getListedStockCount());
        assertEquals(1, result.getCoveredStockCount());
        assertEquals(0, result.getPartialCoveredStockCount());
        assertEquals(1, result.getMissingStockCount());
        assertEquals(1, result.getUncoveredStockCount());
        assertEquals(1, result.getReliableRecordCount());
        assertEquals(1, result.getInferredRecordCount());
        assertEquals(new BigDecimal("50.00"), result.getCoveragePct());
    }

    @Test
    void coverageShouldNotTreatSingleLateReliableRecordAsFullHistory() {
        QuantSecurityStatusHistoryCoverageVO result = coverage(
                stockWithId(1L, LocalDate.of(2020, 1, 1)),
                historyWithRange(1L, LocalDate.of(2026, 3, 1), null, true));

        assertEquals(0, result.getCoveredStockCount());
        assertEquals(1, result.getPartialCoveredStockCount());
        assertEquals(0, result.getMissingStockCount());
        assertEquals(BigDecimal.ZERO.setScale(2), result.getCoveragePct());
        assertEquals(LocalDate.of(2026, 3, 1), result.getEarliestReliableDate());
    }

    @Test
    void coverageShouldAcceptAdjacentReliableSegmentsAsContinuous() {
        QuantSecurityStatusHistoryCoverageVO result = coverage(
                stockWithId(1L, LocalDate.of(2020, 1, 1)),
                historyWithRange(1L, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31), true),
                historyWithRange(1L, LocalDate.of(2026, 2, 1), null, true));

        assertEquals(1, result.getCoveredStockCount());
        assertEquals(0, result.getPartialCoveredStockCount());
        assertEquals(new BigDecimal("100.00"), result.getCoveragePct());
    }

    @Test
    void coverageShouldReportGapBetweenReliableSegmentsAsPartial() {
        QuantSecurityStatusHistoryCoverageVO result = coverage(
                stockWithId(1L, LocalDate.of(2020, 1, 1)),
                historyWithRange(1L, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31), true),
                historyWithRange(1L, LocalDate.of(2026, 2, 2), null, true));

        assertEquals(0, result.getCoveredStockCount());
        assertEquals(1, result.getPartialCoveredStockCount());
    }

    @Test
    void coverageShouldStartAtListingDateInsideQueryRange() {
        QuantSecurityStatusHistoryCoverageVO result = coverage(
                stockWithId(1L, LocalDate.of(2026, 2, 1)),
                historyWithRange(1L, LocalDate.of(2026, 2, 1), null, true));

        assertEquals(1, result.getRequiredStockCount());
        assertEquals(1, result.getCoveredStockCount());
        assertEquals(new BigDecimal("100.00"), result.getCoveragePct());
    }

    @Test
    void coverageShouldTreatInferredOnlyHistoryAsMissing() {
        QuantSecurityStatusHistoryCoverageVO result = coverage(
                stockWithId(1L, LocalDate.of(2020, 1, 1)),
                historyWithRange(1L, LocalDate.of(2026, 1, 1), null, false));

        assertEquals(0, result.getCoveredStockCount());
        assertEquals(0, result.getPartialCoveredStockCount());
        assertEquals(1, result.getMissingStockCount());
        assertEquals(1, result.getInferredRecordCount());
    }

    @Test
    void coverageShouldBatchLargeStockPool() {
        QuantSecurityDao securityDao = mock(QuantSecurityDao.class);
        QuantSecurityStatusHistoryDao historyDao = mock(QuantSecurityStatusHistoryDao.class);
        List<QuantSecurityEntity> stocks = new java.util.ArrayList<>();
        for (long id = 1; id <= 501; id++) {
            QuantSecurityEntity stock = stock(LocalDate.of(2020, 1, 1));
            stock.setSecurityId(id);
            stocks.add(stock);
        }
        when(securityDao.selectList(any())).thenReturn(stocks);
        when(historyDao.selectEffectiveRange(anyList(), any(), any())).thenReturn(Collections.emptyList());
        ReflectionTestUtils.setField(service, "securityDao", securityDao);
        ReflectionTestUtils.setField(service, "historyDao", historyDao);

        QuantSecurityStatusHistoryCoverageVO result = service.coverage(
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 31));

        assertEquals(501, result.getListedStockCount());
        org.mockito.Mockito.verify(historyDao, org.mockito.Mockito.times(2))
                .selectEffectiveRange(anyList(), any(), any());
    }

    @Test
    void coverageShouldDegradeWithReadableMessageWhenMasterDataUnavailable() {
        QuantSecurityDao securityDao = mock(QuantSecurityDao.class);
        QuantSecurityStatusHistoryDao historyDao = mock(QuantSecurityStatusHistoryDao.class);
        when(securityDao.selectList(any())).thenThrow(new IllegalStateException("table does not exist"));
        ReflectionTestUtils.setField(service, "securityDao", securityDao);
        ReflectionTestUtils.setField(service, "historyDao", historyDao);

        QuantSecurityStatusHistoryCoverageVO result = service.coverage(
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 31));

        assertEquals(0, result.getListedStockCount());
        assertTrue(result.getMessage().contains("主数据读取失败"));
    }

    @Test
    void coverageShouldReturnPartialResultWhenHistoryBatchFails() {
        QuantSecurityDao securityDao = mock(QuantSecurityDao.class);
        QuantSecurityStatusHistoryDao historyDao = mock(QuantSecurityStatusHistoryDao.class);
        QuantSecurityEntity first = stock(LocalDate.of(2020, 1, 1));
        first.setSecurityId(1L);
        when(securityDao.selectList(any())).thenReturn(Collections.singletonList(first));
        when(historyDao.selectEffectiveRange(anyList(), any(), any())).thenThrow(new IllegalStateException("history table missing"));
        ReflectionTestUtils.setField(service, "securityDao", securityDao);
        ReflectionTestUtils.setField(service, "historyDao", historyDao);

        QuantSecurityStatusHistoryCoverageVO result = service.coverage(
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 31));

        assertEquals(1, result.getListedStockCount());
        assertEquals(0, result.getCoveredStockCount());
        assertTrue(Boolean.TRUE.equals(result.getPartialResult()));
        assertEquals(0, result.getQueriedBatchCount());
        assertEquals(1, result.getTotalBatchCount());
        assertEquals(1, result.getUnqueriedStockCount());
        assertTrue(result.getMessage().contains("部分结果"));
    }

    @Test
    void validationHistoryLoadShouldBatchLargeUniverse() {
        QuantSecurityStatusHistoryDao historyDao = mock(QuantSecurityStatusHistoryDao.class);
        QuantSecurityStatusHistoryEntity first = history(LocalDate.of(2025, 1, 1), true, false, true);
        first.setSecurityId(1L);
        QuantSecurityStatusHistoryEntity last = history(LocalDate.of(2025, 1, 1), true, false, true);
        last.setSecurityId(501L);
        when(historyDao.selectEffectiveRange(anyList(), any(), any()))
                .thenReturn(Collections.singletonList(first), Collections.singletonList(last));
        ReflectionTestUtils.setField(service, "historyDao", historyDao);
        List<Long> ids = new java.util.ArrayList<>();
        for (long id = 1; id <= 501; id++) ids.add(id);

        java.util.Map<Long, List<QuantSecurityStatusHistoryEntity>> result = service.load(
                ids, LocalDate.of(2025, 1, 1), LocalDate.of(2026, 1, 1));

        assertEquals(2, result.size());
        org.mockito.Mockito.verify(historyDao, org.mockito.Mockito.times(2))
                .selectEffectiveRange(anyList(), any(), any());
    }

    @Test
    void validationHistoryLoadShouldKeepCompletedBatchesWhenLaterBatchFails() {
        QuantSecurityStatusHistoryDao historyDao = mock(QuantSecurityStatusHistoryDao.class);
        QuantSecurityStatusHistoryEntity first = history(LocalDate.of(2025, 1, 1), true, false, true);
        first.setSecurityId(1L);
        when(historyDao.selectEffectiveRange(anyList(), any(), any()))
                .thenReturn(Collections.singletonList(first))
                .thenThrow(new IllegalStateException("second batch unavailable"));
        ReflectionTestUtils.setField(service, "historyDao", historyDao);
        List<Long> ids = new java.util.ArrayList<>();
        for (long id = 1; id <= 501; id++) ids.add(id);

        java.util.Map<Long, List<QuantSecurityStatusHistoryEntity>> result = service.load(
                ids, LocalDate.of(2025, 1, 1), LocalDate.of(2026, 1, 1));

        assertEquals(1, result.size());
        assertTrue(result.containsKey(1L));
    }

    private QuantSecurityEntity stock(LocalDate listingDate) {
        QuantSecurityEntity result = new QuantSecurityEntity();
        result.setSecurityId(1L);
        result.setSecurityType("STOCK");
        result.setSecurityName("测试股份");
        result.setListingDate(listingDate);
        result.setListedFlag(true);
        return result;
    }

    private QuantDailyQuoteEntity quote(LocalDate date, long volume) {
        QuantDailyQuoteEntity result = new QuantDailyQuoteEntity();
        result.setTradeDate(date);
        result.setOpenPrice(BigDecimal.TEN);
        result.setHighPrice(BigDecimal.TEN);
        result.setLowPrice(BigDecimal.TEN);
        result.setClosePrice(BigDecimal.TEN);
        result.setVolume(volume);
        result.setAmount(BigDecimal.TEN.multiply(BigDecimal.valueOf(volume)));
        return result;
    }

    private QuantSecurityEntity stockWithId(Long securityId, LocalDate listingDate) {
        QuantSecurityEntity result = stock(listingDate);
        result.setSecurityId(securityId);
        return result;
    }

    private QuantSecurityStatusHistoryCoverageVO coverage(QuantSecurityEntity stock,
                                                           QuantSecurityStatusHistoryEntity... histories) {
        QuantSecurityDao securityDao = mock(QuantSecurityDao.class);
        QuantSecurityStatusHistoryDao historyDao = mock(QuantSecurityStatusHistoryDao.class);
        when(securityDao.selectList(any())).thenReturn(Collections.singletonList(stock));
        when(historyDao.selectEffectiveRange(anyList(), any(), any())).thenReturn(Arrays.asList(histories));
        ReflectionTestUtils.setField(service, "securityDao", securityDao);
        ReflectionTestUtils.setField(service, "historyDao", historyDao);
        return service.coverage(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 3, 31));
    }

    private NavigableMap<LocalDate, BigDecimal> prices(LocalDate date, String close) {
        NavigableMap<LocalDate, BigDecimal> result = new TreeMap<>();
        result.put(date, new BigDecimal(close));
        return result;
    }

    private QuantSecurityStatusHistoryEntity history(LocalDate start, boolean listed, boolean st, boolean reliable) {
        QuantSecurityStatusHistoryEntity result = new QuantSecurityStatusHistoryEntity();
        result.setSecurityId(1L);
        result.setEffectiveStartDate(start);
        result.setListedFlag(listed);
        result.setStFlag(st);
        result.setReliableFlag(reliable);
        return result;
    }

    private QuantSecurityStatusHistoryEntity historyWithRange(Long securityId, LocalDate start,
                                                               LocalDate end, boolean reliable) {
        QuantSecurityStatusHistoryEntity result = history(start, true, false, reliable);
        result.setSecurityId(securityId);
        result.setEffectiveEndDate(end);
        return result;
    }
}
