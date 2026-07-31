package net.lab1024.sa.admin.module.business.quant.intraday.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.vo.MinuteKlineVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.RealtimeMarketSnapshotVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;

class QuantMinuteBarServiceTest {

    @Test
    void shouldOnlyReturnBarsAvailableAtFetchTime() {
        QuantMinuteBarService service = new QuantMinuteBarService();
        RealtimeMarketSnapshotVO snapshot = new RealtimeMarketSnapshotVO();
        snapshot.setMarketStatus("TRADING_AM"); snapshot.setFetchedAt(time(10, 0)); snapshot.setPeriod("5");
        snapshot.setMinuteBars(Arrays.asList(bar(9, 55, 10, 0), bar(10, 0, 10, 5)));

        assertEquals(1, service.completedBars(snapshot).size());
        assertEquals(time(10, 0), service.completedBars(snapshot).get(0).getBarEnd());
    }

    private MinuteKlineVO bar(int startHour, int startMinute, int endHour, int endMinute) {
        MinuteKlineVO bar = new MinuteKlineVO();
        bar.setBarStart(time(startHour, startMinute)); bar.setBarEnd(time(endHour, endMinute)); bar.setTime(bar.getBarEnd());
        bar.setAvailableTime(bar.getBarEnd()); bar.setOpenPrice(new BigDecimal("10")); bar.setHighPrice(new BigDecimal("10.1"));
        bar.setLowPrice(new BigDecimal("9.9")); bar.setClosePrice(new BigDecimal("10.05")); return bar;
    }

    private LocalDateTime time(int hour, int minute) {
        return LocalDateTime.of(LocalDate.of(2026, 7, 31), java.time.LocalTime.of(hour, minute));
    }
}
