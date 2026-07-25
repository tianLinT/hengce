package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantDecisionEngineTest {

    private final QuantDecisionEngine engine = new QuantDecisionEngine();

    @Test
    void shouldScoreCompleteUptrend() {
        QuantDecisionEngine.Metrics metrics = engine.evaluate(uptrendQuotes(80), 79);

        assertTrue(metrics.isSufficient());
        assertTrue(metrics.getScore() >= 75);
        assertEquals(5, metrics.getFactors().size());
        assertEquals(100, metrics.getFactors().stream().mapToInt(item -> item.getMaxScore()).sum());
    }

    @Test
    void evaluationAtIndexShouldIgnoreFutureQuotes() {
        List<QuantDailyQuoteEntity> quotes = uptrendQuotes(80);
        int originalScore = engine.evaluate(quotes, 60).getScore();
        for (int i = 61; i < quotes.size(); i++) {
            quotes.get(i).setClosePrice(BigDecimal.ONE);
            quotes.get(i).setHighPrice(BigDecimal.ONE);
            quotes.get(i).setLowPrice(BigDecimal.ONE);
            quotes.get(i).setVolume(1L);
        }

        assertEquals(originalScore, engine.evaluate(quotes, 60).getScore());
    }

    @Test
    void actionShouldDependOnCurrentHolding() {
        QuantDecisionService service = new QuantDecisionService();

        assertEquals("BUY", service.resolveAction(80, false, BigDecimal.ZERO, BigDecimal.TEN));
        assertEquals("ADD", service.resolveAction(80, true, new BigDecimal("5"), BigDecimal.TEN));
        assertEquals("HOLD", service.resolveAction(80, true, BigDecimal.TEN, BigDecimal.TEN));
        assertEquals("REDUCE", service.resolveAction(50, true, new BigDecimal("5"), BigDecimal.TEN));
        assertEquals("SELL", service.resolveAction(30, true, new BigDecimal("5"), BigDecimal.TEN));
        assertEquals("WAIT", service.resolveAction(60, false, BigDecimal.ZERO, BigDecimal.TEN));
    }

    private List<QuantDailyQuoteEntity> uptrendQuotes(int size) {
        List<QuantDailyQuoteEntity> result = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            BigDecimal close = BigDecimal.TEN.add(BigDecimal.valueOf(i).multiply(new BigDecimal("0.10")));
            QuantDailyQuoteEntity quote = new QuantDailyQuoteEntity();
            quote.setTradeDate(LocalDate.of(2025, 1, 1).plusDays(i));
            quote.setOpenPrice(close.subtract(new BigDecimal("0.05")));
            quote.setHighPrice(close.add(new BigDecimal("0.20")));
            quote.setLowPrice(close.subtract(new BigDecimal("0.20")));
            quote.setClosePrice(close);
            quote.setVolume(100000L + i * 1000L);
            result.add(quote);
        }
        return result;
    }
}
