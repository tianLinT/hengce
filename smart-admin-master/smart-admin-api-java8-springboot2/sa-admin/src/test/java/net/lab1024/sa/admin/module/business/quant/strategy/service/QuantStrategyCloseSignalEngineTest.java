package net.lab1024.sa.admin.module.business.quant.strategy.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class QuantStrategyCloseSignalEngineTest {

    private static final LocalDate DAY = LocalDate.of(2026, 9, 3);
    private final QuantStrategyCloseSignalEngine engine = new QuantStrategyCloseSignalEngine();

    @Test
    void closeAboveBothAveragesMustCreateConfiguredBullishSignal() {
        QuantStrategyCloseSignalEngine.Result result = engine.evaluate(rule(), DAY, quotes("12", "10", "8"));

        assertEquals("TREND_UP", result.getSignalType());
        assertEquals(new BigDecimal("11.0000"), result.getShortMa());
        assertEquals(new BigDecimal("10.0000"), result.getLongMa());
    }

    @Test
    void closeBelowShortButNotLongMustCreateReduceSignal() {
        QuantStrategyCloseSignalEngine.Result result = engine.evaluate(rule(), DAY, quotes("8", "12", "4"));

        assertEquals("REDUCE", result.getSignalType());
    }

    @Test
    void closeBelowLongMustCreateRiskSignal() {
        QuantStrategyCloseSignalEngine.Result result = engine.evaluate(rule(), DAY, quotes("3", "10", "11"));

        assertEquals("RISK", result.getSignalType());
    }

    @Test
    void missingConfirmedDayOrHistoryMustNotCreateSignal() {
        assertNull(engine.evaluate(rule(), DAY, quotes("10", "9")));
        List<QuantDailyQuoteEntity> future = quotes("12", "10", "8");
        future.get(0).setTradeDate(DAY.plusDays(1));
        assertNull(engine.evaluate(rule(), DAY, future));
    }

    @Test
    void invalidStoredActionMustBeRejected() {
        String invalid = rule().replace("TREND_UP", "AUTO_ORDER");
        assertThrows(IllegalArgumentException.class, () -> engine.evaluate(invalid, DAY, quotes("12", "10", "8")));
    }

    private String rule() {
        return "{\"shortPeriod\":2,\"longPeriod\":3,\"belowShortAction\":\"REDUCE\","
                + "\"belowLongAction\":\"RISK\",\"aboveBothAction\":\"TREND_UP\"}";
    }

    private List<QuantDailyQuoteEntity> quotes(String... closes) {
        QuantDailyQuoteEntity[] result = new QuantDailyQuoteEntity[closes.length];
        for (int i = 0; i < closes.length; i++) {
            QuantDailyQuoteEntity quote = new QuantDailyQuoteEntity();
            quote.setTradeDate(DAY.minusDays(i));
            quote.setClosePrice(new BigDecimal(closes[i]));
            quote.setSourceTimestamp(1000L + i);
            result[i] = quote;
        }
        return Arrays.asList(result);
    }
}
