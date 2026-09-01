package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantCandidateRankSnapshotDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantCandidateRankSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantTradeCalendarDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantForwardBenchmarkDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantDataQualityService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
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
    @InjectMocks
    private QuantCandidateOutcomeService service;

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
