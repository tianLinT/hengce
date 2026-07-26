package net.lab1024.sa.admin.module.business.quant.decision.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantPaperTradingLedgerEngineTest {

    private final QuantPaperTradingLedgerEngine engine = new QuantPaperTradingLedgerEngine();

    @Test
    void buyShouldKeepCashNonNegativeAndEnforcePositionCaps() {
        QuantPaperTradingLedgerEngine.AccountState account = new QuantPaperTradingLedgerEngine.AccountState(
                amount("100000"), amount("0"), amount("100000"), amount("70"), amount("10"), 5, 0);
        QuantPaperTradingLedgerEngine.BuyMutation mutation = engine.buy(account,
                new QuantPaperTradingLedgerEngine.PositionState(BigDecimal.ZERO, BigDecimal.ZERO),
                amount("900"), amount("10"), amount("5"));
        assertEquals(amount("90995.00"), mutation.getCashAfter());
        assertThrows(IllegalArgumentException.class, () -> engine.buy(account,
                new QuantPaperTradingLedgerEngine.PositionState(BigDecimal.ZERO, BigDecimal.ZERO),
                amount("1100"), amount("10"), amount("5")));
    }

    @Test
    void stockSellShouldRespectT1AndAllocateOldLotsFirst() {
        LocalDate tradeDate = LocalDate.of(2026, 7, 27);
        QuantPaperTradingLedgerEngine.LotState oldLot = new QuantPaperTradingLedgerEngine.LotState(1L, tradeDate.minusDays(1), amount("500"), amount("10"));
        QuantPaperTradingLedgerEngine.LotState todayLot = new QuantPaperTradingLedgerEngine.LotState(2L, tradeDate, amount("500"), amount("11"));
        QuantPaperTradingLedgerEngine.SellMutation mutation = engine.sell(Arrays.asList(todayLot, oldLot), amount("1000"), tradeDate, false, amount("12"), amount("10"));
        assertEquals(amount("500"), mutation.getFilledQuantity());
        assertTrue(mutation.isPartial());
        assertEquals(Long.valueOf(1), mutation.getAllocations().get(0).getLotId());
    }

    @Test
    void sellShouldRejectOversellWhenOnlyTodayStockLotsExist() {
        LocalDate tradeDate = LocalDate.of(2026, 7, 27);
        assertThrows(IllegalArgumentException.class, () -> engine.sell(Arrays.asList(
                new QuantPaperTradingLedgerEngine.LotState(1L, tradeDate, amount("100"), amount("10"))),
                amount("100"), tradeDate, false, amount("10"), amount("5")));
    }

    @Test
    void immutableLedgerChangesShouldRebuildCash() {
        BigDecimal rebuilt = engine.rebuildCash(BigDecimal.ZERO, Arrays.asList(amount("100000"), amount("-10005"), amount("10489")));
        assertEquals(amount("100484.00"), rebuilt);
    }

    private BigDecimal amount(String value) { return new BigDecimal(value); }
}
