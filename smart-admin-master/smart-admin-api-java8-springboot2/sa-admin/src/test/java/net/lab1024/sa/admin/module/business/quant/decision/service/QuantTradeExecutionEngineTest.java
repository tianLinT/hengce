package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.form.BacktestForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantLimitPriceLookup;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantMarketRuleService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class QuantTradeExecutionEngineTest {

    private final QuantTradeExecutionEngine engine = new QuantTradeExecutionEngine();

    @Test
    void buyQuantityShouldRespectRiskPositionCashAndBoardLot() {
        QuantTradeExecutionEngine.Execution result = engine.buy(stock(), quote("10", "10.5", "9.8", 10000),
                LocalDate.of(2026, 1, 4), new BigDecimal("100000"), BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("9"), form());

        assertTrue(result.isAccepted());
        assertEquals(0, result.getQuantity().remainder(new BigDecimal("100")).compareTo(BigDecimal.ZERO));
        assertTrue(result.getQuantity().compareTo(new BigDecimal("1000")) <= 0);
    }

    @Test
    void minimumCommissionAndTransferFeeShouldBeApplied() {
        BacktestForm form = form();
        BigDecimal fee = engine.buyFee(new BigDecimal("1000"), form, "STOCK");
        assertEquals(new BigDecimal("5.01000"), fee);
    }

    @Test
    void shouldRejectSuspensionAndLockedLimitUpBuy() {
        QuantDailyQuoteEntity suspended = quote("10", "10", "10", 0);
        assertFalse(engine.buy(stock(), suspended, LocalDate.of(2026, 1, 4), new BigDecimal("100000"),
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("9"), form()).isAccepted());

        QuantDailyQuoteEntity limitUp = quote("11", "11", "11", 10000);
        limitUp.setPrevClose(new BigDecimal("10"));
        QuantTradeExecutionEngine.Execution result = engine.buy(stock(), limitUp, LocalDate.of(2026, 1, 4),
                new BigDecimal("100000"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("10"), form());
        assertFalse(result.isAccepted());
        assertTrue(result.getReason().contains("涨停"));
    }

    @Test
    void shouldRejectLockedLimitDownSell() {
        QuantDailyQuoteEntity limitDown = quote("9", "9", "9", 10000);
        limitDown.setPrevClose(new BigDecimal("10"));
        QuantTradeExecutionEngine.Execution result = engine.sell(stock(), limitDown, LocalDate.of(2026, 1, 4),
                LocalDate.of(2026, 1, 3), new BigDecimal("100"), new BigDecimal("9"), form(), "止损");
        assertFalse(result.isAccepted());
        assertTrue(result.getReason().contains("跌停"));
    }

    @Test
    void shouldPreferCachedExactLimitPriceOverRuleEstimate() {
        QuantTradeExecutionEngine exactEngine = new QuantTradeExecutionEngine();
        QuantLimitPriceLookup lookup = mock(QuantLimitPriceLookup.class);
        QuantMarketRuleService ruleService = new QuantMarketRuleService();
        ReflectionTestUtils.setField(ruleService, "limitPriceLookup", lookup);
        exactEngine.setMarketRuleService(ruleService);
        QuantSecurityEntity security = stock();
        security.setSecurityId(1L);
        LocalDate tradeDate = LocalDate.of(2026, 1, 5);
        when(lookup.find(1L, tradeDate)).thenReturn(new QuantLimitPriceLookup.LimitPrice(
                new BigDecimal("10.50"), new BigDecimal("9.50")));
        QuantDailyQuoteEntity quote = quote("10.50", "10.50", "10.50", 10000);
        quote.setPrevClose(new BigDecimal("10"));

        QuantTradeExecutionEngine.Execution result = exactEngine.buy(security, quote,
                LocalDate.of(2026, 1, 4), new BigDecimal("100000"), BigDecimal.ZERO,
                BigDecimal.ZERO, new BigDecimal("9"), form());

        assertFalse(result.isAccepted());
        assertTrue(result.getReason().contains("涨停"));
    }

    @Test
    void stockAndNonT0EtfShouldEnforceTPlusOne() {
        LocalDate date = LocalDate.of(2026, 1, 5);
        assertFalse(engine.sell(stock(), quote("10", "10.2", "9.8", 10000), date, date,
                new BigDecimal("100"), new BigDecimal("10"), form(), "测试").isAccepted());

        QuantSecurityEntity etf = stock(); etf.setSecurityType("ETF"); etf.setT0AllowedFlag(false);
        assertFalse(engine.sell(etf, quote("10", "10.2", "9.8", 10000), date, date,
                new BigDecimal("100"), new BigDecimal("10"), form(), "测试").isAccepted());
        etf.setT0AllowedFlag(true);
        assertTrue(engine.sell(etf, quote("10", "10.2", "9.8", 10000), date, date,
                new BigDecimal("100"), new BigDecimal("10"), form(), "测试").isAccepted());
    }

    @Test
    void convertibleBondShouldAllowT0AndSkipStockLimitRule() {
        LocalDate date = LocalDate.of(2026, 1, 5);
        QuantSecurityEntity bond = stock();
        bond.setSecurityType("CBOND"); bond.setCode("127114"); bond.setSecurityName("宜化转债");
        QuantDailyQuoteEntity quote = quote("130", "130", "130", 10000);
        quote.setPrevClose(new BigDecimal("100"));

        QuantTradeExecutionEngine.Execution result = engine.sell(bond, quote, date, date,
                new BigDecimal("10"), new BigDecimal("130"), form(), "转债T0测试");

        assertTrue(result.isAccepted());
        assertEquals(new BigDecimal("10"), result.getQuantity());
    }

    @Test
    void etfShouldUseRuleEstimatedLimitWhenExactLimitAbsent() {
        QuantSecurityEntity etf = stock();
        etf.setSecurityType("ETF"); etf.setCode("510300"); etf.setSecurityName("沪深300ETF");
        QuantDailyQuoteEntity quote = quote("1.10", "1.10", "1.10", 10000);
        quote.setPrevClose(new BigDecimal("1.00"));

        QuantTradeExecutionEngine.Execution result = engine.buy(etf, quote, LocalDate.of(2026, 1, 4),
                new BigDecimal("100000"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("1.00"), form());

        assertFalse(result.isAccepted());
        assertTrue(result.getReason().contains("涨停"));
    }

    @Test
    void shouldRejectBuyWhenDailyAmountCannotSupportOneLot() {
        BacktestForm form = form();
        form.setMaxParticipationPct(new BigDecimal("5"));
        QuantDailyQuoteEntity thin = quote("10", "10.2", "9.8", 10000);
        thin.setAmount(new BigDecimal("1000"));

        QuantTradeExecutionEngine.Execution result = engine.buy(stock(), thin, LocalDate.of(2026, 1, 4),
                new BigDecimal("100000"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("9"), form);

        assertFalse(result.isAccepted());
        assertTrue(result.getReason().contains("成交额不足"));
    }

    @Test
    void sellShouldPartiallyFillWhenRequestedQuantityExceedsLiquidityCapacity() {
        BacktestForm form = form();
        form.setMaxParticipationPct(new BigDecimal("5"));
        QuantDailyQuoteEntity thin = quote("10", "10.2", "9.8", 10000);
        thin.setAmount(new BigDecimal("20000"));

        QuantTradeExecutionEngine.Execution result = engine.sell(stock(), thin, LocalDate.of(2026, 1, 4),
                LocalDate.of(2026, 1, 3), new BigDecimal("1000"), new BigDecimal("10"), form, "止盈");

        assertTrue(result.isAccepted());
        assertTrue(result.isPartial());
        assertEquals(new BigDecimal("100"), result.getQuantity());
        assertTrue(result.getReason().contains("部分成交"));
    }

    @Test
    void shouldRejectWhenRiskBudgetCannotBuyOneLot() {
        BacktestForm form = form(); form.setRiskBudgetPct(new BigDecimal("0.01"));
        QuantTradeExecutionEngine.Execution result = engine.buy(stock(), quote("10", "10.2", "9.8", 10000),
                LocalDate.of(2026, 1, 4), new BigDecimal("100000"), BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("9"), form);
        assertFalse(result.isAccepted());
        assertTrue(result.getReason().contains("不足一手"));
    }

    private BacktestForm form() {
        BacktestForm form = new BacktestForm();
        form.setSlippageRate(BigDecimal.ZERO);
        return form;
    }

    private QuantSecurityEntity stock() {
        QuantSecurityEntity security = new QuantSecurityEntity();
        security.setSecurityType("STOCK"); security.setCode("600000"); security.setMarket("SH");
        security.setSecurityName("浦发银行"); security.setT0AllowedFlag(false);
        return security;
    }

    private QuantDailyQuoteEntity quote(String open, String high, String low, long volume) {
        QuantDailyQuoteEntity quote = new QuantDailyQuoteEntity();
        quote.setTradeDate(LocalDate.of(2026, 1, 5));
        quote.setOpenPrice(new BigDecimal(open)); quote.setHighPrice(new BigDecimal(high));
        quote.setLowPrice(new BigDecimal(low)); quote.setClosePrice(new BigDecimal(open)); quote.setVolume(volume);
        quote.setAmount(new BigDecimal(open).multiply(BigDecimal.valueOf(volume)));
        return quote;
    }
}