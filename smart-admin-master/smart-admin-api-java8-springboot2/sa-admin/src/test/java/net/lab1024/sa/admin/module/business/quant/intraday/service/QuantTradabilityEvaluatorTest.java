package net.lab1024.sa.admin.module.business.quant.intraday.service;

import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayStrategyConfigEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.MinuteKlineVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.RealtimeMarketSnapshotVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.RealtimeQuoteVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantTradabilityEvaluatorTest {

    private final QuantTradabilityEvaluator evaluator = new QuantTradabilityEvaluator();

    @Test
    void limitUpShouldBlockBuyButNotHideDirection() {
        RealtimeMarketSnapshotVO snapshot = snapshot("10.00", "10.00", "8.00");
        QuantTradabilityEvaluator.Result result = evaluator.evaluate(snapshot, bars(), config(), "BUY_PROBE", true, true);
        assertEquals("LIMIT_UP_PRICE", result.getTradability());
        assertFalse(result.isExecutable());
    }

    @Test
    void limitDownShouldBlockRiskExit() {
        RealtimeMarketSnapshotVO snapshot = snapshot("8.00", "10.00", "8.00");
        QuantTradabilityEvaluator.Result result = evaluator.evaluate(snapshot, bars(), config(), "STOP_LOSS", true, true);
        assertEquals("LIMIT_DOWN_PRICE", result.getTradability());
        assertFalse(result.isExecutable());
    }

    @Test
    void normalLiquidQuoteShouldBeTradeable() {
        QuantTradabilityEvaluator.Result result = evaluator.evaluate(
                snapshot("9.50", "10.00", "8.00"), bars(), config(), "BUY_PROBE", true, true);
        assertEquals("TRADEABLE", result.getTradability());
        assertTrue(result.isExecutable());
    }

    @Test
    void invalidFreshnessShouldBlockTradeReference() {
        QuantTradabilityEvaluator.Result result = evaluator.evaluate(
                snapshot("9.50", "10.00", "8.00"), bars(), config(), "BUY_PROBE", true, false);
        assertEquals("STALE_QUOTE", result.getTradability());
        assertFalse(result.isExecutable());
    }

    @Test
    void lunchBreakShouldNeverBeTradeable() {
        RealtimeMarketSnapshotVO snapshot = snapshot("9.50", "10.00", "8.00");
        snapshot.setMarketStatus("LUNCH_BREAK");
        QuantTradabilityEvaluator.Result result = evaluator.evaluate(
                snapshot, bars(), config(), "BUY_PROBE", true, true);
        assertEquals("MARKET_CLOSED", result.getTradability());
        assertFalse(result.isExecutable());
    }

    private RealtimeMarketSnapshotVO snapshot(String price, String upper, String lower) {
        RealtimeQuoteVO quote = new RealtimeQuoteVO();
        quote.setLastPrice(new BigDecimal(price)); quote.setUpperLimitPrice(new BigDecimal(upper)); quote.setLowerLimitPrice(new BigDecimal(lower));
        RealtimeMarketSnapshotVO snapshot = new RealtimeMarketSnapshotVO();
        snapshot.setQuote(quote); snapshot.setMarketStatus("TRADING_AM"); return snapshot;
    }

    private QuantIntradayStrategyConfigEntity config() {
        QuantIntradayStrategyConfigEntity config = new QuantIntradayStrategyConfigEntity();
        config.setMinAvgMinuteAmount(new BigDecimal("1000")); config.setMaxParticipationPct(new BigDecimal("5")); return config;
    }

    private java.util.List<MinuteKlineVO> bars() {
        MinuteKlineVO bar = new MinuteKlineVO(); bar.setAmount(new BigDecimal("100000"));
        return Collections.singletonList(bar);
    }
}
