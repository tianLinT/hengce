package net.lab1024.sa.admin.module.business.quant.intraday.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.vo.MinuteKlineVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;

class QuantIntradaySecondaryConfirmationEngineTest {

    @Test
    void confirmsOnlyContinuousOneMinuteBarsAfterMainSignal() {
        LocalDateTime signal = LocalDateTime.of(2026, 9, 3, 10, 0);
        QuantIntradaySecondaryConfirmationEngine.Result result =
                QuantIntradaySecondaryConfirmationEngine.evaluate(Arrays.asList(
                        bar(signal.minusMinutes(1), "9.90", "10.00"),
                        bar(signal.plusMinutes(1), "10.00", "10.10"),
                        bar(signal.plusMinutes(2), "10.10", "10.20")),
                        signal, signal.plusMinutes(2), "BUY_PROBE", 2);

        assertEquals("CONFIRMED", result.getStatus());
        assertEquals(2, result.getBarCount());
        assertEquals(signal.plusMinutes(2), result.getEvaluatedAt());
    }

    @Test
    void rejectsOppositeDirectionWithoutBlockingFiveMinuteAction() {
        LocalDateTime signal = LocalDateTime.of(2026, 9, 3, 10, 0);
        QuantIntradaySecondaryConfirmationEngine.Result result =
                QuantIntradaySecondaryConfirmationEngine.evaluate(Collections.singletonList(
                        bar(signal.plusMinutes(1), "10.20", "10.10")),
                        signal, signal.plusMinutes(1), "BUY_PROBE", 1);

        assertEquals("REJECTED", result.getStatus());
    }

    @Test
    void reportsInsufficientHistoryAndIgnoresNonTradeAction() {
        LocalDateTime signal = LocalDateTime.of(2026, 9, 3, 10, 0);
        assertEquals("INSUFFICIENT", QuantIntradaySecondaryConfirmationEngine.evaluate(
                Collections.singletonList(bar(signal.plusMinutes(1), "10.00", "10.10")),
                signal, signal.plusMinutes(1), "BUY_PROBE", 2).getStatus());
        assertEquals("NOT_APPLICABLE", QuantIntradaySecondaryConfirmationEngine.evaluate(
                Collections.emptyList(), signal, signal.plusMinutes(2), "HOLD", 2).getStatus());
    }

    @Test
    void rejectsGappedBarsAndDoesNotUseBarsBeforeSignal() {
        LocalDateTime signal = LocalDateTime.of(2026, 9, 3, 10, 0);
        assertEquals("GAPPED", QuantIntradaySecondaryConfirmationEngine.evaluate(Arrays.asList(
                bar(signal.minusMinutes(1), "9.90", "10.00"),
                bar(signal.plusMinutes(2), "10.00", "10.10"),
                bar(signal.plusMinutes(3), "10.10", "10.20")),
                signal, signal.plusMinutes(3), "BUY_PROBE", 2).getStatus());
    }

    @Test
    void nonShadowModeGatesOnlyNewBuys() {
        QuantIntradaySecondaryConfirmationEngine.Result unavailable =
                QuantIntradaySecondaryConfirmationEngine.Result.unavailable();

        assertEquals(false, QuantIntradaySecondaryConfirmationEngine.allowsReference(
                false, "BUY_PROBE", unavailable));
        assertEquals(true, QuantIntradaySecondaryConfirmationEngine.allowsReference(
                true, "BUY_PROBE", unavailable));
        assertEquals(true, QuantIntradaySecondaryConfirmationEngine.allowsReference(
                false, "STOP_LOSS", unavailable));
    }

    private MinuteKlineVO bar(LocalDateTime end, String open, String close) {
        MinuteKlineVO value = new MinuteKlineVO();
        value.setBarEnd(end); value.setBarStart(end.minusMinutes(1));
        value.setOpenPrice(new BigDecimal(open)); value.setClosePrice(new BigDecimal(close));
        value.setHighPrice(new BigDecimal(close).max(new BigDecimal(open)).add(new BigDecimal("0.02")));
        value.setLowPrice(new BigDecimal(close).min(new BigDecimal(open)).subtract(new BigDecimal("0.02")));
        return value;
    }
}
