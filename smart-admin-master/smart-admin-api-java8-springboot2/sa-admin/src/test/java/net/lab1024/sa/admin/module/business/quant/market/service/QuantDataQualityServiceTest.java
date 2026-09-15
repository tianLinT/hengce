package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDataQualityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantTradeCalendarDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDataQualityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class QuantDataQualityServiceTest {

    private QuantDataQualityService service;
    private QuantSecurityDao securityDao;
    private QuantDailyQuoteDao dailyQuoteDao;
    private QuantTradeCalendarDao tradeCalendarDao;
    private QuantDataQualityDao dataQualityDao;
    private QuantDataQualityEvaluator evaluator;

    @BeforeEach
    void setUp() {
        service = new QuantDataQualityService();
        securityDao = mock(QuantSecurityDao.class);
        dailyQuoteDao = mock(QuantDailyQuoteDao.class);
        tradeCalendarDao = mock(QuantTradeCalendarDao.class);
        dataQualityDao = mock(QuantDataQualityDao.class);
        evaluator = mock(QuantDataQualityEvaluator.class);
        ReflectionTestUtils.setField(service, "securityDao", securityDao);
        ReflectionTestUtils.setField(service, "dailyQuoteDao", dailyQuoteDao);
        ReflectionTestUtils.setField(service, "tradeCalendarDao", tradeCalendarDao);
        ReflectionTestUtils.setField(service, "dataQualityDao", dataQualityDao);
        ReflectionTestUtils.setField(service, "evaluator", evaluator);

        QuantSecurityEntity security = new QuantSecurityEntity();
        security.setSecurityId(1L);
        when(securityDao.selectById(1L)).thenReturn(security);
        when(dailyQuoteDao.selectList(any())).thenReturn(Collections.emptyList());
        when(tradeCalendarDao.selectTradingDates()).thenReturn(Collections.singletonList(LocalDate.of(2026, 7, 24)));
        when(evaluator.evaluate(any(), any(), any(), any(Integer.class), any())).thenReturn(new QuantDataQualityEntity());
    }

    @Test
    void shouldNotScanAllQuotesWhenCalendarAlreadyExists() {
        when(tradeCalendarDao.selectLatestTradingDate()).thenReturn(LocalDate.of(2026, 7, 24));

        service.checkSecurityLocal(1L);

        verify(tradeCalendarDao, never()).importFromLocalQuotes();
    }

    @Test
    void shouldOnlyBuildLocalCalendarWhenItIsEmpty() {
        when(tradeCalendarDao.selectLatestLocalQuoteDate()).thenReturn(LocalDate.of(2026, 7, 24));
        when(tradeCalendarDao.selectLatestTradingDate()).thenReturn(null);

        service.checkSecurityLocal(1L);

        verify(tradeCalendarDao).importFromLocalQuotes();
    }

    @Test
    void shouldNeverRefreshCalendarWhileRecordingSyncFailure() {
        service.markSyncFailure(1L, "database timeout");

        verify(tradeCalendarDao, never()).importFromLocalQuotes();
        verify(evaluator).evaluate(any(), any(), any(), any(Integer.class), eq("database timeout"));
    }

    @Test
    void shouldSkipCalendarImportWhenLocalQuotesAreNotNewer() {
        LocalDate latest = LocalDate.of(2026, 7, 28);
        when(tradeCalendarDao.selectLatestLocalQuoteDate()).thenReturn(latest);
        when(tradeCalendarDao.selectLatestTradingDate()).thenReturn(latest);

        ReflectionTestUtils.invokeMethod(service, "refreshCalendar", false);

        verify(tradeCalendarDao, never()).importFromLocalQuotes();
        verify(tradeCalendarDao, never()).importFromLocalQuotesAfter(any());
    }

    @Test
    void shouldIncrementCalendarFromLatestExistingDate() {
        LocalDate calendarDate = LocalDate.of(2026, 7, 28);
        when(tradeCalendarDao.selectLatestLocalQuoteDate()).thenReturn(LocalDate.of(2026, 7, 29));
        when(tradeCalendarDao.selectLatestTradingDate()).thenReturn(calendarDate);

        ReflectionTestUtils.invokeMethod(service, "refreshCalendar", false);

        verify(tradeCalendarDao).importFromLocalQuotesAfter(calendarDate);
        verify(tradeCalendarDao, never()).importFromLocalQuotes();
    }

    @Test
    void shouldUseFullCalendarImportOnlyWhenCalendarIsEmpty() {
        when(tradeCalendarDao.selectLatestLocalQuoteDate()).thenReturn(LocalDate.of(2026, 7, 28));
        when(tradeCalendarDao.selectLatestTradingDate()).thenReturn(null);

        ReflectionTestUtils.invokeMethod(service, "refreshCalendar", false);

        verify(tradeCalendarDao).importFromLocalQuotes();
        verify(tradeCalendarDao, never()).importFromLocalQuotesAfter(any());
    }

    @Test
    void shouldExcludeCurrentTradingDayBeforeDailyKlineIsReady() {
        setShanghaiTime(2026, 7, 29, 10, 11);
        LocalDate previousDay = LocalDate.of(2026, 7, 28);
        LocalDate currentDay = LocalDate.of(2026, 7, 29);

        java.util.List<LocalDate> result = service.completedTradingDates(Arrays.asList(previousDay, currentDay));

        assertEquals(Collections.singletonList(previousDay), result);
    }

    @Test
    void shouldIncludeCurrentTradingDayAfterDailyKlineReadyTime() {
        setShanghaiTime(2026, 7, 29, 15, 31);
        LocalDate previousDay = LocalDate.of(2026, 7, 28);
        LocalDate currentDay = LocalDate.of(2026, 7, 29);

        java.util.List<LocalDate> result = service.completedTradingDates(Arrays.asList(previousDay, currentDay));

        assertEquals(Arrays.asList(previousDay, currentDay), result);
    }

    @Test
    void fullQualityCheckShouldKeepGoingAfterOneSecurityFailsTwice() {
        QuantSecurityEntity first = new QuantSecurityEntity();
        first.setSecurityId(1L);
        first.setSymbol("000001.SZ");
        QuantSecurityEntity second = new QuantSecurityEntity();
        second.setSecurityId(2L);
        second.setSymbol("000002.SZ");
        QuantDataQualityEntity complete = new QuantDataQualityEntity();
        complete.setQualityStatus("COMPLETE");
        when(securityDao.selectList(any())).thenReturn(Arrays.asList(first, second));
        when(tradeCalendarDao.selectLatestTradingDate()).thenReturn(LocalDate.of(2026, 7, 24));
        when(evaluator.evaluate(any(), any(), any(), any(Integer.class), any())).thenReturn(complete);
        when(dataQualityDao.upsert(any()))
                .thenThrow(new IllegalStateException("connection lost"))
                .thenThrow(new IllegalStateException("connection still unavailable"))
                .thenReturn(1);
        ReflectionTestUtils.setField(service, "qualityCheckRetryDelayMillis", 0L);

        String result = service.checkAll();

        assertTrue(result.contains("完整1只"));
        assertTrue(result.contains("检查失败1只"));
        verify(dataQualityDao, times(3)).upsert(any());
    }

    @Test
    void fullQualityCheckShouldReadQuotesInBatches() {
        QuantSecurityEntity first = new QuantSecurityEntity();
        first.setSecurityId(1L);
        first.setSymbol("000001.SZ");
        QuantSecurityEntity second = new QuantSecurityEntity();
        second.setSecurityId(2L);
        second.setSymbol("000002.SZ");
        QuantDailyQuoteEntity firstQuote = new QuantDailyQuoteEntity();
        firstQuote.setSecurityId(1L);
        QuantDailyQuoteEntity secondQuote = new QuantDailyQuoteEntity();
        secondQuote.setSecurityId(2L);
        QuantDataQualityEntity complete = new QuantDataQualityEntity();
        complete.setQualityStatus("COMPLETE");
        when(securityDao.selectList(any())).thenReturn(Arrays.asList(first, second));
        when(tradeCalendarDao.selectLatestTradingDate()).thenReturn(LocalDate.of(2026, 7, 24));
        when(dailyQuoteDao.selectQualityCheckQuotes(any(), eq("forward")))
                .thenReturn(Arrays.asList(firstQuote, secondQuote));
        when(evaluator.evaluate(any(), any(), any(), any(Integer.class), any())).thenReturn(complete);

        String result = service.checkAll();

        assertTrue(result.contains("完整2只"));
        verify(dailyQuoteDao, times(1)).selectQualityCheckQuotes(any(), eq("forward"));
        verify(dailyQuoteDao, never()).selectList(any());
        verify(dataQualityDao, times(2)).upsert(any());
    }

    @Test
    void asyncQualityCheckMustExposeProgressAndRejectDuplicateStart() throws Exception {
        QuantSecurityEntity security = new QuantSecurityEntity();
        security.setSecurityId(1L);
        security.setSymbol("000001.SZ");
        security.setSecurityName("平安银行");
        QuantDataQualityEntity complete = new QuantDataQualityEntity();
        complete.setQualityStatus("COMPLETE");
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(securityDao.selectList(any())).thenReturn(Collections.singletonList(security));
        when(tradeCalendarDao.selectLatestTradingDate()).thenReturn(LocalDate.of(2026, 7, 24));
        when(dailyQuoteDao.selectQualityCheckQuotes(any(), eq("forward"))).thenReturn(Collections.emptyList());
        when(evaluator.evaluate(any(), any(), any(), any(Integer.class), any())).thenAnswer(invocation -> {
            entered.countDown();
            release.await(2, TimeUnit.SECONDS);
            return complete;
        });

        assertTrue(service.startAsync());
        assertTrue(entered.await(2, TimeUnit.SECONDS));
        assertTrue(service.getStatus().isRunning());
        assertEquals(1, service.getStatus().getTotalCount());
        assertFalse(service.startAsync());
        release.countDown();
        for (int index = 0; index < 20 && service.getStatus().isRunning(); index++) {
            Thread.sleep(25L);
        }

        assertFalse(service.getStatus().isRunning());
        assertEquals(1, service.getStatus().getCompletedCount());
        assertEquals(1, service.getStatus().getCompleteCount());
        assertEquals("100.00", service.getStatus().getProgressPct().toPlainString());
    }

    private void setShanghaiTime(int year, int month, int day, int hour, int minute) {
        ZoneId zone = ZoneId.of("Asia/Shanghai");
        Clock clock = Clock.fixed(ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant(), zone);
        ReflectionTestUtils.setField(service, "clock", clock);
    }
}
