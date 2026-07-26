package net.lab1024.sa.admin.module.business.quant.monitor.service;

import net.lab1024.sa.admin.module.business.quant.monitor.domain.vo.QuantRiskGateResult;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantRiskGateEngineTest {

    private final QuantRiskGateEngine engine = new QuantRiskGateEngine();

    @Test
    void healthyInputShouldAllowBuy() {
        QuantRiskGateResult result = engine.evaluate(healthyInput());
        assertTrue(result.isBuyAllowed());
        assertTrue(result.getReasons().isEmpty());
    }

    @Test
    void staleIncompleteAndFailedTasksShouldCloseGateWithConcreteReasons() {
        QuantRiskGateEngine.Input input = healthyInput();
        input.setStaleTradingDays(3);
        input.setCompleteRatioPct(new BigDecimal("82.5"));
        input.setConsecutiveTaskFailures(3);

        QuantRiskGateResult result = engine.evaluate(input);

        assertFalse(result.isBuyAllowed());
        assertTrue(result.reasonText().contains("最新日K落后"));
        assertTrue(result.reasonText().contains("数据完整率"));
        assertTrue(result.reasonText().contains("连续失败3次"));
    }

    @Test
    void accountLossAndDrawdownShouldCloseGate() {
        QuantRiskGateEngine.Input input = healthyInput();
        input.setAccountPresent(true);
        input.setDailyReturnPct(new BigDecimal("-3.10"));
        input.setDrawdownPct(new BigDecimal("15.20"));
        input.setConsecutiveLosses(5);

        QuantRiskGateResult result = engine.evaluate(input);

        assertFalse(result.isBuyAllowed());
        assertTrue(result.reasonText().contains("单日收益"));
        assertTrue(result.reasonText().contains("最大回撤"));
        assertTrue(result.reasonText().contains("连续亏损5笔"));
    }

    @Test
    void pausedStrategyShouldStillCloseGateWhenThresholdPolicyDisabled() {
        QuantRiskGateEngine.Input input = healthyInput();
        input.setPolicyEnabled(false);
        input.setStrategyState("PAUSED");

        QuantRiskGateResult result = engine.evaluate(input);

        assertFalse(result.isBuyAllowed());
        assertTrue(result.reasonText().contains("策略状态为已暂停"));
    }

    private QuantRiskGateEngine.Input healthyInput() {
        QuantRiskGateEngine.Input input = new QuantRiskGateEngine.Input();
        input.setQuoteDataPresent(true);
        input.setExpectedTradeDateText("2026-07-24");
        input.setStaleTradingDays(0);
        input.setQualityTotalCount(100);
        input.setCompleteRatioPct(new BigDecimal("98"));
        input.setConsecutiveTaskFailures(0);
        input.setStrategyState("ACTIVE");
        return input;
    }
}
