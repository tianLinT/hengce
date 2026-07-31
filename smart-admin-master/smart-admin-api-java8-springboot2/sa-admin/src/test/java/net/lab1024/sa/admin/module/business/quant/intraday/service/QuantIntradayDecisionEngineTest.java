package net.lab1024.sa.admin.module.business.quant.intraday.service;

import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayStrategyConfigEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradayFeatureVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantIntradayDecisionEngineTest {

    private final QuantIntradayDecisionEngine engine = new QuantIntradayDecisionEngine();

    @Test
    void staleOrInvalidDataShouldStopDecision() {
        QuantIntradayDecisionEngine.Input input = input();
        input.setDataValid(false);

        QuantIntradayDecisionEngine.Evaluation result = engine.evaluate(input);

        assertEquals("NO_DATA", result.getAction());
        assertFalse(engine.isTradeReference(result.getAction()));
    }

    @Test
    void heldPositionAtStopPriceShouldHaveHighestRiskPriority() {
        QuantIntradayDecisionEngine.Input input = input();
        input.setHeld(true);
        input.setCurrentPrice(new BigDecimal("9.50"));
        input.setStopLoss(new BigDecimal("9.50"));

        QuantIntradayDecisionEngine.Evaluation result = engine.evaluate(input);

        assertEquals("STOP_LOSS", result.getAction());
        assertTrue(engine.isTradeReference(result.getAction()));
    }

    @Test
    void stopLossShouldSurviveInsufficientMinuteFeatures() {
        QuantIntradayDecisionEngine.Input input = input();
        input.setHeld(true);
        input.getFeature().setSufficient(false);
        input.setCurrentPrice(new BigDecimal("9.40"));
        input.setStopLoss(new BigDecimal("9.50"));

        assertEquals("STOP_LOSS", engine.evaluate(input).getAction());
    }

    @Test
    void dailySellShouldForceHeldPositionExitReference() {
        QuantIntradayDecisionEngine.Input input = input();
        input.setHeld(true);
        input.setDailyAction("SELL");

        assertEquals("SELL_EXIT", engine.evaluate(input).getAction());
    }

    @Test
    void closedBuyGateShouldBlockNewPosition() {
        QuantIntradayDecisionEngine.Input input = input();
        input.setBuyAllowed(false);

        assertEquals("BLOCKED", engine.evaluate(input).getAction());
    }

    @Test
    void bullishConfirmationShouldProduceProbeReference() {
        QuantIntradayDecisionEngine.Input input = input();

        QuantIntradayDecisionEngine.Evaluation result = engine.evaluate(input);

        assertEquals("BUY_PROBE", result.getAction());
        assertTrue(engine.isTradeReference(result.getAction()));
    }

    @Test
    void excessiveVwapDeviationShouldWaitForPullback() {
        QuantIntradayDecisionEngine.Input input = input();
        input.getFeature().setPriceToVwapPct(new BigDecimal("3.20"));

        assertEquals("WAIT_PULLBACK", engine.evaluate(input).getAction());
    }

    @Test
    void nonTradingSessionShouldNeverCreateNewBuyReference() {
        QuantIntradayDecisionEngine.Input input = input();
        input.setMarketStatus("LUNCH_BREAK");

        QuantIntradayDecisionEngine.Evaluation result = engine.evaluate(input);

        assertEquals("WATCH", result.getAction());
        assertFalse(engine.isTradeReference(result.getAction()));
    }

    private QuantIntradayDecisionEngine.Input input() {
        QuantIntradayStrategyConfigEntity config = new QuantIntradayStrategyConfigEntity();
        config.setConfirmBars(2);
        config.setBuyScore(72);
        config.setAddScore(78);
        config.setReduceScore(48);
        config.setSellScore(35);
        config.setMaxVwapDeviationPct(new BigDecimal("2.50"));

        QuantIntradayFeatureVO feature = new QuantIntradayFeatureVO();
        feature.setSufficient(true);
        feature.setScore(82);
        feature.setBullishTrend(true);
        feature.setVwapReady(true);
        feature.setConsecutiveAboveVwap(3);
        feature.setPriceToVwapPct(new BigDecimal("1.20"));

        QuantIntradayDecisionEngine.Input input = new QuantIntradayDecisionEngine.Input();
        input.setConfig(config);
        input.setFeature(feature);
        input.setDataValid(true);
        input.setMarketStatus("TRADING");
        input.setDailyAction("BUY");
        input.setHeld(false);
        input.setBuyAllowed(true);
        input.setCurrentPrice(new BigDecimal("10.00"));
        input.setStopLoss(new BigDecimal("9.20"));
        return input;
    }
}
