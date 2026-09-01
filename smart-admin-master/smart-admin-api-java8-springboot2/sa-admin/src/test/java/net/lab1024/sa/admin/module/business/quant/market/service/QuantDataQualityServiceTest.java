package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDataQualityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantTradeCalendarDao;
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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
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

    private void setShanghaiTime(int year, int month, int day, int hour, int minute) {
        ZoneId zone = ZoneId.of("Asia/Shanghai");
        Clock clock = Clock.fixed(ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant(), zone);
        ReflectionTestUtils.setField(service, "clock", clock);
    }
}
