package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.constant.QuantDataQualityStatus;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDataQualityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantDataQualityEvaluatorTest {

    private final QuantDataQualityEvaluator evaluator = new QuantDataQualityEvaluator();

    @Test
    void newListingShouldBeCompleteWithoutFifteenHundredQuotes() {
        List<LocalDate> calendar = dates(20);
        QuantSecurityEntity security = security(calendar.get(10));

        QuantDataQualityEntity result = evaluator.evaluate(security, quotes(calendar.subList(10, 20)), calendar, 1500, null);

        assertEquals(QuantDataQualityStatus.COMPLETE, result.getQualityStatus());
        assertEquals(10, result.getExpectedCount());
        assertEquals(10, result.getActualCount());
        assertTrue(result.getProblemReason().contains("上市以来"));
    }

    @Test
    void shouldFindMiddleGapAndLongestContinuousGap() {
        List<LocalDate> calendar = dates(12);
        List<LocalDate> actualDates = new ArrayList<>(calendar);
        actualDates.remove(5);
        actualDates.remove(5);

        QuantDataQualityEntity result = evaluator.evaluate(security(calendar.get(0)), quotes(actualDates), calendar, 1500, null);

        assertEquals(QuantDataQualityStatus.MIDDLE_GAP, result.getQualityStatus());
        assertEquals(2, result.getMissingCount());
        assertEquals(2, result.getMaxContinuousGap());
    }

    @Test
    void suspensionGapsShouldRemainCompleteWhenEffectiveHistoryIsSufficient() {
        List<LocalDate> calendar = dates(12);
        List<LocalDate> actualDates = new ArrayList<>(calendar);
        actualDates.remove(5);
        actualDates.remove(5);
        actualDates.add(calendar.get(0).minusDays(2));
        actualDates.add(calendar.get(0).minusDays(1));

        QuantDataQualityEntity result = evaluator.evaluate(
                security(calendar.get(0).minusYears(1)), quotes(actualDates), calendar, 12, null);

        assertEquals(QuantDataQualityStatus.COMPLETE, result.getQualityStatus());
        assertEquals(2, result.getMissingCount());
        assertTrue(result.getProblemReason().contains("含停牌"));
    }

    @Test
    void shouldReportMissingLatestBeforeHistoricalGap() {
        List<LocalDate> calendar = dates(8);

        QuantDataQualityEntity result = evaluator.evaluate(security(calendar.get(0)),
                quotes(calendar.subList(0, 7)), calendar, 1500, null);

        assertEquals(QuantDataQualityStatus.MISSING_LATEST, result.getQualityStatus());
        assertEquals(calendar.get(7), result.getExpectedLatestDate());
    }

    @Test
    void shouldRejectInvalidOhlcAndNegativeVolume() {
        List<LocalDate> calendar = dates(5);
        List<QuantDailyQuoteEntity> quotes = quotes(calendar);
        quotes.get(2).setHighPrice(new BigDecimal("9"));
        quotes.get(3).setVolume(-1L);

        QuantDataQualityEntity result = evaluator.evaluate(security(calendar.get(0).minusYears(1)), quotes, calendar, 1500, null);

        assertEquals(QuantDataQualityStatus.PRICE_ANOMALY, result.getQualityStatus());
        assertEquals(1, result.getAbnormalPriceCount());
        assertEquals(1, result.getAbnormalVolumeCount());
    }

    @Test
    void syncFailureShouldKeepConcreteReason() {
        List<LocalDate> calendar = dates(5);

        QuantDataQualityEntity result = evaluator.evaluate(security(calendar.get(0)),
                new ArrayList<>(), calendar, 1500, "数据源返回空数据");

        assertEquals(QuantDataQualityStatus.SYNC_FAILED, result.getQualityStatus());
        assertTrue(result.getProblemReason().contains("数据源返回空数据"));
    }

    @Test
    void oldSecurityShouldStayIncompleteWhenCalendarHistoryIsTooShort() {
        List<LocalDate> calendar = dates(500);
        QuantSecurityEntity security = security(calendar.get(0).minusYears(10));

        QuantDataQualityEntity result = evaluator.evaluate(security, quotes(calendar), calendar, 1500, null);

        assertEquals(QuantDataQualityStatus.INSUFFICIENT_HISTORY, result.getQualityStatus());
        assertEquals(1500, result.getExpectedCount());
        assertEquals(1000, result.getMissingCount());
    }

    @Test
    void shouldReportDuplicateKlineSeparately() {
        List<LocalDate> calendar = dates(5);
        List<QuantDailyQuoteEntity> quotes = quotes(calendar);
        quotes.add(quotes(calendar.subList(2, 3)).get(0));

        QuantDataQualityEntity result = evaluator.evaluate(security(calendar.get(0).minusYears(1)), quotes, calendar, 1500, null);

        assertEquals(QuantDataQualityStatus.DUPLICATE_KLINE, result.getQualityStatus());
        assertEquals(1, result.getDuplicateCount());
        assertTrue(result.getProblemReason().contains("重复交易日"));
    }

    @Test
    void shouldReportVolumeAnomalySeparatelyWhenPriceIsValid() {
        List<LocalDate> calendar = dates(5);
        List<QuantDailyQuoteEntity> quotes = quotes(calendar);
        quotes.get(3).setVolume(-1L);

        QuantDataQualityEntity result = evaluator.evaluate(security(calendar.get(0).minusYears(1)), quotes, calendar, 1500, null);

        assertEquals(QuantDataQualityStatus.VOLUME_ANOMALY, result.getQualityStatus());
        assertEquals(1, result.getAbnormalVolumeCount());
    }

    @Test
    void shouldReportAdjustAnomalyForLargePrevCloseBreak() {
        List<LocalDate> calendar = dates(10);
        List<QuantDailyQuoteEntity> quotes = quotes(calendar);
        quotes.get(6).setPrevClose(new BigDecimal("5.00"));

        QuantDataQualityEntity result = evaluator.evaluate(security(calendar.get(0).minusYears(1)), quotes, calendar, 1500, null);

        assertEquals(QuantDataQualityStatus.ADJUST_ANOMALY, result.getQualityStatus());
        assertTrue(result.getProblemReason().contains("复权"));
    }

    @Test
    void shouldReportMissingTradingCalendar() {
        QuantDataQualityEntity result = evaluator.evaluate(security(LocalDate.of(2026, 1, 1)), new ArrayList<>(), new ArrayList<>(), 1500, null);

        assertEquals(QuantDataQualityStatus.NO_TRADING_CALENDAR, result.getQualityStatus());
        assertTrue(result.getProblemReason().contains("交易日历为空"));
    }
    private QuantSecurityEntity security(LocalDate listingDate) {
        QuantSecurityEntity security = new QuantSecurityEntity();
        security.setSecurityId(1L);
        security.setListingDate(listingDate);
        return security;
    }

    private List<LocalDate> dates(int count) {
        List<LocalDate> result = new ArrayList<>();
        LocalDate start = LocalDate.of(2026, 1, 5);
        for (int i = 0; i < count; i++) result.add(start.plusDays(i));
        return result;
    }

    private List<QuantDailyQuoteEntity> quotes(List<LocalDate> dates) {
        List<QuantDailyQuoteEntity> result = new ArrayList<>();
        for (LocalDate date : dates) {
            QuantDailyQuoteEntity quote = new QuantDailyQuoteEntity();
            quote.setTradeDate(date);
            quote.setOpenPrice(new BigDecimal("10.00"));
            quote.setHighPrice(new BigDecimal("10.50"));
            quote.setLowPrice(new BigDecimal("9.80"));
            quote.setClosePrice(new BigDecimal("10.20"));
            quote.setVolume(1000L);
            quote.setAmount(new BigDecimal("10000"));
            result.add(quote);
        }
        return result;
    }
}
