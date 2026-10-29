package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantCandidateRankSnapshotDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantCandidateRankSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantTradeCalendarDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantForwardBenchmarkDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityStatusHistoryEntity;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantDataQualityService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantSecurityStatusHistoryService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantCandidateOutcomeServiceTest {

    @Mock
    private QuantCandidateRankSnapshotDao snapshotDao;
    @Mock
    private QuantDailyQuoteDao dailyQuoteDao;
    @Mock
    private QuantTradeCalendarDao tradeCalendarDao;
    @Mock
    private QuantDataQualityService dataQualityService;
    @Mock
    private QuantSecurityDao securityDao;
    @Spy
    private QuantSecurityStatusHistoryService securityStatusHistoryService = new QuantSecurityStatusHistoryService();
    @InjectMocks
    private QuantCandidateOutcomeService service;

    @BeforeEach
    void setUp() {
        lenient().doReturn(Collections.emptyMap()).when(securityStatusHistoryService)
                .load(anyList(), any(LocalDate.class), any(LocalDate.class));
    }

    @Test
    void incompleteMarketDataMustPauseOutcomeFillWithoutTouchingSnapshots() {
        when(dataQualityService.latestCompletedTradingDate()).thenReturn(null);

        QuantCandidateOutcomeService.FillResult result = service.fillPending(100);

        assertEquals(0, result.getUpdatedCount());
        assertEquals("没有通过完整性检查的行情日，未执行真实结果回填", result.getMessage());
        verifyNoInteractions(snapshotDao, dailyQuoteDao, tradeCalendarDao);
    }

    @Test
    void lowMarketCoverageMustPauseOutcomeFill() {
        LocalDate latest = LocalDate.of(2026, 8, 29);
        when(dataQualityService.latestCompletedTradingDate()).thenReturn(latest);
        when(securityDao.countListedSecurities("STOCK")).thenReturn(5000);
        when(dailyQuoteDao.countQuotesOnDate(latest, "STOCK")).thenReturn(1200);

        QuantCandidateOutcomeService.FillResult result = service.fillPending(100);

        assertEquals(0, result.getUpdatedCount());
        assertTrue(result.getMessage().contains("低于90%，暂停真实结果回填"));
        verifyNoInteractions(snapshotDao, tradeCalendarDao);
    }

    @Test
    void malformedPendingRowsMustBeSkippedWithoutBlockingOutcomeFill() {
        LocalDate latest = LocalDate.of(2026, 8, 29);
        QuantCandidateRankSnapshotEntity missingDate = snapshot(latest.minusDays(2), "银行");
        missingDate.setQuoteDate(null);
        QuantCandidateRankSnapshotEntity future = snapshot(latest.plusDays(1), "软件");
        when(dataQualityService.latestCompletedTradingDate()).thenReturn(latest);
        when(securityDao.countListedSecurities("STOCK")).thenReturn(100);
        when(dailyQuoteDao.countQuotesOnDate(latest, "STOCK")).thenReturn(95);
        when(snapshotDao.selectPendingOutcomes(latest, 100))
                .thenReturn(Arrays.asList(null, missingDate, future));

        QuantCandidateOutcomeService.FillResult result = service.fillPending(100);

        assertEquals("没有可回填的有效正式候选", result.getMessage());
        assertEquals(0, result.getScannedCount());
        verifyNoInteractions(tradeCalendarDao);
    }

    @Test
    void tradingCalendarMustBeSortedDeduplicatedAndCappedAtLatestDate() {
        LocalDate latest = LocalDate.of(2026, 8, 29);
        List<LocalDate> normalized = service.normalizeTradingDates(Arrays.asList(
                latest.plusDays(1), latest.minusDays(1), latest.minusDays(3),
                latest.minusDays(1), null, latest), latest);

        assertEquals(Arrays.asList(latest.minusDays(3), latest.minusDays(1), latest), normalized);
    }

    @Test
    void outcomeMustRemainPartialWhenTwentyDayResultExistsButEarlierHorizonIsMissing() {
        QuantCandidateRankSnapshotEntity snapshot = snapshot(LocalDate.of(2026, 7, 1), "银行");
        snapshot.setForward10ReturnPct(new BigDecimal("2.0"));
        snapshot.setForward20ReturnPct(new BigDecimal("3.0"));

        assertEquals("PARTIAL", service.outcomeStatus(snapshot));
        snapshot.setForward5ReturnPct(new BigDecimal("1.0"));
        assertEquals("COMPLETE", service.outcomeStatus(snapshot));
    }

    @Test
    void maturedCandidateMustFillFiveTenTwentyDayIndustryExcessReturns() {
        LocalDate start = LocalDate.of(2026, 7, 1);
        List<LocalDate> dates = dates(start, 21);
        QuantCandidateRankSnapshotEntity snapshot = snapshot(start, "银行");
        when(dataQualityService.latestCompletedTradingDate()).thenReturn(dates.get(20));
        when(securityDao.countListedSecurities("STOCK")).thenReturn(100);
        when(dailyQuoteDao.countQuotesOnDate(dates.get(20), "STOCK")).thenReturn(95);
        when(tradeCalendarDao.selectTradingDates()).thenReturn(dates);
        when(snapshotDao.selectPendingOutcomes(dates.get(20), 100)).thenReturn(Collections.singletonList(snapshot));
        when(dailyQuoteDao.selectBySecurityIdsAndDateRange(anyList(), eq(start), eq(dates.get(20)), eq("forward")))
                .thenReturn(quotes(start, dates));
        QuantForwardBenchmarkDTO industry = benchmark(10, "5.000000");
        when(dailyQuoteDao.selectForwardBenchmark(eq(start), any(LocalDate.class), eq("银行")))
                .thenReturn(industry);

        QuantCandidateOutcomeService.FillResult result = service.fillPending(20);

        assertEquals(1, result.getUpdatedCount());
        assertEquals(1, result.getCompletedCount());
        ArgumentCaptor<QuantCandidateRankSnapshotEntity> captor =
                ArgumentCaptor.forClass(QuantCandidateRankSnapshotEntity.class);
        verify(snapshotDao).updateById(captor.capture());
        QuantCandidateRankSnapshotEntity updated = captor.getValue();
        assertEquals(new BigDecimal("10.000000"), updated.getForward5ReturnPct());
        assertEquals(new BigDecimal("5.000000"), updated.getForward5ExcessPct());
        assertEquals(new BigDecimal("20.000000"), updated.getForward10ReturnPct());
        assertEquals(new BigDecimal("15.000000"), updated.getForward10ExcessPct());
        assertEquals(new BigDecimal("30.000000"), updated.getForward20ReturnPct());
        assertEquals(new BigDecimal("25.000000"), updated.getForward20ExcessPct());
        assertEquals("INDUSTRY", updated.getForward20BenchmarkType());
        assertEquals("COMPLETE", updated.getOutcomeStatus());
    }

    @Test
    void insufficientIndustrySampleMustDegradeToMarketBenchmark() {
        LocalDate start = LocalDate.of(2026, 7, 1);
        List<LocalDate> dates = dates(start, 6);
        QuantCandidateRankSnapshotEntity snapshot = snapshot(start, "小样本行业");
        when(dataQualityService.latestCompletedTradingDate()).thenReturn(dates.get(5));
        when(securityDao.countListedSecurities("STOCK")).thenReturn(100);
        when(dailyQuoteDao.countQuotesOnDate(dates.get(5), "STOCK")).thenReturn(95);
        when(tradeCalendarDao.selectTradingDates()).thenReturn(dates);
        when(snapshotDao.selectPendingOutcomes(dates.get(5), 100)).thenReturn(Collections.singletonList(snapshot));
        when(dailyQuoteDao.selectBySecurityIdsAndDateRange(anyList(), eq(start), eq(dates.get(5)), eq("forward")))
                .thenReturn(quotes(start, dates));
        when(dailyQuoteDao.selectForwardBenchmark(start, dates.get(5), "小样本行业"))
                .thenReturn(benchmark(2, "6.0"));
        when(dailyQuoteDao.selectForwardBenchmark(start, dates.get(5), null))
                .thenReturn(benchmark(100, "3.0"));

        service.fillPending(100);

        ArgumentCaptor<QuantCandidateRankSnapshotEntity> captor =
                ArgumentCaptor.forClass(QuantCandidateRankSnapshotEntity.class);
        verify(snapshotDao).updateById(captor.capture());
        assertEquals("MARKET", captor.getValue().getForward5BenchmarkType());
        assertEquals(new BigDecimal("7.000000"), captor.getValue().getForward5ExcessPct());
        assertEquals("PARTIAL", captor.getValue().getOutcomeStatus());
    }

    @Test
    void reliableDelistingMustUseSameZeroWriteOffRuleAsValidation() {
        LocalDate start = LocalDate.of(2026, 7, 1);
        List<LocalDate> dates = dates(start, 6);
        QuantCandidateRankSnapshotEntity snapshot = snapshot(start, null);
        QuantSecurityEntity security = new QuantSecurityEntity();
        security.setSecurityId(9L);
        security.setSecurityType("STOCK");
        security.setListingDate(LocalDate.of(2020, 1, 1));
        QuantSecurityStatusHistoryEntity delisted = new QuantSecurityStatusHistoryEntity();
        delisted.setSecurityId(9L);
        delisted.setEffectiveStartDate(dates.get(5));
        delisted.setListedFlag(false);
        delisted.setStFlag(false);
        delisted.setReliableFlag(true);
        doReturn(Collections.singletonMap(9L, Collections.singletonList(delisted)))
                .when(securityStatusHistoryService).load(anyList(), eq(start), eq(dates.get(5)));
        when(dataQualityService.latestCompletedTradingDate()).thenReturn(dates.get(5));
        when(securityDao.countListedSecurities("STOCK")).thenReturn(100);
        when(securityDao.selectBatchIds(anyList())).thenReturn(Collections.singletonList(security));
        when(dailyQuoteDao.countQuotesOnDate(dates.get(5), "STOCK")).thenReturn(95);
        when(tradeCalendarDao.selectTradingDates()).thenReturn(dates);
        when(snapshotDao.selectPendingOutcomes(dates.get(5), 100)).thenReturn(Collections.singletonList(snapshot));
        when(dailyQuoteDao.selectBySecurityIdsAndDateRange(anyList(), eq(start), eq(dates.get(5)), eq("forward")))
                .thenReturn(Collections.singletonList(quote(start, "10")));
        when(dailyQuoteDao.selectForwardBenchmark(start, dates.get(5), null))
                .thenReturn(benchmark(100, "2.0"));

        QuantCandidateOutcomeService.FillResult result = service.fillPending(100);

        ArgumentCaptor<QuantCandidateRankSnapshotEntity> captor =
                ArgumentCaptor.forClass(QuantCandidateRankSnapshotEntity.class);
        verify(snapshotDao).updateById(captor.capture());
        assertEquals(new BigDecimal("-100.000000"), captor.getValue().getForward5ReturnPct());
        assertEquals(new BigDecimal("-102.000000"), captor.getValue().getForward5ExcessPct());
        assertEquals(1, result.getDelistingWrittenOffCount());
        assertEquals(0, result.getForwardPriceCarriedCount());
        assertTrue(result.getMessage().contains("可靠退市零值核销1个标签"));
    }

    @Test
    void outcomeQuoteLoadShouldBatchLargeCandidateSet() {
        LocalDate start = LocalDate.of(2026, 1, 1);
        LocalDate end = LocalDate.of(2026, 8, 1);
        when(dailyQuoteDao.selectBySecurityIdsAndDateRange(anyList(), eq(start), eq(end), eq("forward")))
                .thenReturn(Collections.singletonList(quote(start, "10")),
                        Collections.singletonList(quote(end, "11")));

        List<QuantDailyQuoteEntity> result = service.loadOutcomeQuotes(ids(501), start, end);

        assertEquals(2, result.size());
        verify(dailyQuoteDao, times(2))
                .selectBySecurityIdsAndDateRange(anyList(), eq(start), eq(end), eq("forward"));
    }

    @Test
    void duplicateQuoteDateMustChooseNewestSourceRecord() {
        LocalDate date = LocalDate.of(2026, 8, 1);
        QuantDailyQuoteEntity older = quote(date, "10");
        older.setSourceTimestamp(100L);
        older.setUpdateTime(LocalDateTime.of(2026, 8, 2, 10, 0));
        QuantDailyQuoteEntity newer = quote(date, "11");
        newer.setSourceTimestamp(200L);
        newer.setUpdateTime(LocalDateTime.of(2026, 8, 2, 9, 0));

        Map<Long, java.util.NavigableMap<LocalDate, BigDecimal>> prices =
                service.buildPriceMap(java.util.Arrays.asList(newer, older));

        assertEquals(new BigDecimal("11"), prices.get(9L).get(date));
    }

    @Test
    void outcomeQuoteLoadShouldDiscardPartialSamplesAfterBatchFailure() {
        LocalDate start = LocalDate.of(2026, 1, 1);
        LocalDate end = LocalDate.of(2026, 8, 1);
        when(dailyQuoteDao.selectBySecurityIdsAndDateRange(anyList(), eq(start), eq(end), eq("forward")))
                .thenReturn(Collections.singletonList(quote(start, "10")))
                .thenThrow(new IllegalStateException("second batch unavailable"));

        assertEquals(Collections.emptyList(), service.loadOutcomeQuotes(ids(501), start, end));
    }

    @Test
    void outcomeSecurityLoadShouldBatchAndBuildCompleteMap() {
        QuantSecurityEntity first = security(1L);
        QuantSecurityEntity last = security(501L);
        when(securityDao.selectBatchIds(anyList()))
                .thenReturn(Collections.singletonList(first), Collections.singletonList(last));

        Map<Long, QuantSecurityEntity> result = service.loadSecurityMap(ids(501));

        assertEquals(2, result.size());
        verify(securityDao, times(2)).selectBatchIds(anyList());
    }

    @Test
    void missingSecurityMasterMustNotCarryForwardAQuoteIntoFutureLabel() {
        LocalDate start = LocalDate.of(2026, 7, 1);
        List<LocalDate> dates = dates(start, 6);
        QuantCandidateRankSnapshotEntity snapshot = snapshot(start, null);
        when(dataQualityService.latestCompletedTradingDate()).thenReturn(dates.get(5));
        when(securityDao.countListedSecurities("STOCK")).thenReturn(100);
        when(securityDao.selectBatchIds(anyList())).thenReturn(Collections.emptyList());
        when(dailyQuoteDao.countQuotesOnDate(dates.get(5), "STOCK")).thenReturn(95);
        when(tradeCalendarDao.selectTradingDates()).thenReturn(dates);
        when(snapshotDao.selectPendingOutcomes(dates.get(5), 100)).thenReturn(Collections.singletonList(snapshot));
        when(dailyQuoteDao.selectBySecurityIdsAndDateRange(anyList(), eq(start), eq(dates.get(5)), eq("forward")))
                .thenReturn(Collections.singletonList(quote(start, "10")));

        QuantCandidateOutcomeService.FillResult result = service.fillPending(100);

        assertEquals(0, result.getUpdatedCount());
        assertEquals(1, result.getPendingCount());
        verify(snapshotDao, never()).updateById(any());
    }

    private List<Long> ids(int count) {
        List<Long> result = new ArrayList<>();
        for (long id = 1; id <= count; id++) result.add(id);
        return result;
    }

    private QuantSecurityEntity security(Long securityId) {
        QuantSecurityEntity result = new QuantSecurityEntity();
        result.setSecurityId(securityId);
        result.setSecurityType("STOCK");
        result.setListingDate(LocalDate.of(2020, 1, 1));
        return result;
    }

    private QuantCandidateRankSnapshotEntity snapshot(LocalDate date, String industry) {
        QuantCandidateRankSnapshotEntity result = new QuantCandidateRankSnapshotEntity();
        result.setSnapshotId(1L);
        result.setSecurityId(9L);
        result.setQuoteDate(date);
        result.setQuoteClose(new BigDecimal("10"));
        result.setIndustryName(industry);
        result.setSelectedFlag(true);
        result.setOutcomeStatus("PENDING");
        return result;
    }

    private List<LocalDate> dates(LocalDate start, int count) {
        List<LocalDate> result = new ArrayList<>();
        for (int i = 0; i < count; i++) result.add(start.plusDays(i));
        return result;
    }

    private List<QuantDailyQuoteEntity> quotes(LocalDate start, List<LocalDate> dates) {
        List<QuantDailyQuoteEntity> result = new ArrayList<>();
        result.add(quote(start, "10"));
        if (dates.size() > 5) result.add(quote(dates.get(5), "11"));
        if (dates.size() > 10) result.add(quote(dates.get(10), "12"));
        if (dates.size() > 20) result.add(quote(dates.get(20), "13"));
        return result;
    }

    private QuantDailyQuoteEntity quote(LocalDate date, String close) {
        QuantDailyQuoteEntity result = new QuantDailyQuoteEntity();
        result.setSecurityId(9L);
        result.setTradeDate(date);
        result.setClosePrice(new BigDecimal(close));
        return result;
    }

    private QuantForwardBenchmarkDTO benchmark(int sampleCount, String returnPct) {
        QuantForwardBenchmarkDTO result = new QuantForwardBenchmarkDTO();
        result.setSampleCount(sampleCount);
        result.setReturnPct(new BigDecimal(returnPct));
        return result;
    }
}
