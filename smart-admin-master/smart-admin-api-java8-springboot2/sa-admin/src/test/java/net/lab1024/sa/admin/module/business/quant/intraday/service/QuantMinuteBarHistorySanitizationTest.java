package net.lab1024.sa.admin.module.business.quant.intraday.service;

import net.lab1024.sa.admin.module.business.quant.intraday.dao.QuantMinuteBarDao;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantMinuteBarEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.MinuteKlineVO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantMinuteBarHistorySanitizationTest {

    @Mock private QuantMinuteBarDao minuteBarDao;
    @InjectMocks private QuantMinuteBarService service;

    @Test
    void replayReadMustDropLegacyAuctionAndLunchCrossingBars() {
        when(minuteBarDao.selectList(any())).thenReturn(Arrays.asList(
                entity(9, 25, 9, 30, "9.90"),
                entity(9, 30, 9, 35, "10.00"),
                entity(11, 30, 13, 0, "10.10"),
                entity(13, 0, 13, 5, "10.20")));

        List<MinuteKlineVO> result = service.list(1L, LocalDate.of(2026, 7, 31), "5");

        assertEquals(2, result.size());
        assertEquals(time(9, 35), result.get(0).getBarEnd());
        assertEquals(time(13, 5), result.get(1).getBarEnd());
    }

    private QuantMinuteBarEntity entity(int startHour, int startMinute, int endHour, int endMinute, String close) {
        QuantMinuteBarEntity entity = new QuantMinuteBarEntity();
        entity.setBarStart(time(startHour, startMinute)); entity.setBarEnd(time(endHour, endMinute));
        entity.setOpenPrice(new BigDecimal(close)); entity.setHighPrice(new BigDecimal(close));
        entity.setLowPrice(new BigDecimal(close)); entity.setClosePrice(new BigDecimal(close));
        entity.setVolume(100L); entity.setAmount(new BigDecimal("1000"));
        return entity;
    }

    private LocalDateTime time(int hour, int minute) {
        return LocalDateTime.of(LocalDate.of(2026, 7, 31), LocalTime.of(hour, minute));
    }
}
