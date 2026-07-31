package net.lab1024.sa.admin.module.business.quant.intraday.service;

import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayStrategyConfigEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.RealtimeMarketSnapshotVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.RealtimeQuoteVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantIntradayDecisionFreshnessTest {

    private final QuantIntradayDecisionService service = new QuantIntradayDecisionService();
    private final LocalDateTime now = LocalDateTime.of(2026, 7, 31, 14, 20);

    @Test
    void fiveMinuteBarFourMinutesOldShouldRemainFresh() {
        assertTrue(service.dataValid(snapshot(now.minusMinutes(4), false), config(), now));
    }

    @Test
    void fiveMinuteBarOlderThanPeriodAndGraceShouldExpire() {
        assertFalse(service.dataValid(snapshot(now.minusMinutes(8), false), config(), now));
    }

    @Test
    void formingBarEndTimeSlightlyInFutureShouldRemainFresh() {
        assertTrue(service.dataValid(snapshot(now.plusMinutes(2), false), config(), now));
    }

    @Test
    void implausiblyFutureBarShouldExpire() {
        assertFalse(service.dataValid(snapshot(now.plusMinutes(6), false), config(), now));
    }

    @Test
    void failedUpstreamRefreshCacheMustRemainStale() {
        assertFalse(service.dataValid(snapshot(now, true), config(), now));
    }

    private RealtimeMarketSnapshotVO snapshot(LocalDateTime quoteTime, boolean stale) {
        RealtimeQuoteVO quote = new RealtimeQuoteVO();
        quote.setLastPrice(new BigDecimal("10.00")); quote.setQuoteTime(quoteTime); quote.setDelayedFlag(false);
        RealtimeMarketSnapshotVO snapshot = new RealtimeMarketSnapshotVO();
        snapshot.setQuote(quote); snapshot.setDataDate(now.toLocalDate()); snapshot.setPeriod("5");
        snapshot.setMarketStatus("TRADING_PM"); snapshot.setStale(stale); return snapshot;
    }

    private QuantIntradayStrategyConfigEntity config() {
        QuantIntradayStrategyConfigEntity config = new QuantIntradayStrategyConfigEntity();
        config.setFreshnessSeconds(120); return config;
    }
}