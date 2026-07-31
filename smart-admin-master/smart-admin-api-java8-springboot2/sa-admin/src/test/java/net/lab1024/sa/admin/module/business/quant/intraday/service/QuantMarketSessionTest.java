package net.lab1024.sa.admin.module.business.quant.intraday.service;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantMarketSessionTest {

    private static final LocalDate DAY = LocalDate.of(2026, 7, 31);

    @Test
    void shouldResolveAuctionAndContinuousTradingBoundaries() {
        assertEquals("AUCTION_CANCELABLE", at(9, 15));
        assertEquals("AUCTION_LOCKED", at(9, 20));
        assertEquals("PRE_OPEN_WAIT", at(9, 25));
        assertEquals("TRADING_AM", at(9, 30));
        assertEquals("TRADING_AM", at(11, 30));
        assertEquals("LUNCH_BREAK", at(11, 31));
        assertEquals("TRADING_PM", at(13, 0));
        assertEquals("TRADING_PM", at(15, 0));
        assertEquals("CLOSED", at(15, 1));
    }

    @Test
    void onlyContinuousSessionsShouldBeTradeable() {
        assertTrue(QuantMarketSession.isContinuousTrading("TRADING_AM"));
        assertTrue(QuantMarketSession.isContinuousTrading("TRADING_PM"));
        assertFalse(QuantMarketSession.isContinuousTrading("AUCTION_LOCKED"));
        assertFalse(QuantMarketSession.isContinuousTrading("LUNCH_BREAK"));
    }

    private String at(int hour, int minute) {
        return QuantMarketSession.resolve(LocalDateTime.of(DAY, java.time.LocalTime.of(hour, minute)), true);
    }
}
