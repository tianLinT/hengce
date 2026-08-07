package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.config.QuantPatternStrategyConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** 形态参数周期/波动率分层及发布前范围校验。 */
class QuantPatternStrategyVersionServiceTest {

    @Test
    void shouldResolvePeriodAndHighVolatilityParameters() {
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        config.setConfirmationBarsDay(2);
        config.setConfirmationBarsWeek(3);
        config.setConfirmationBarsMonth(1);
        config.setBreakoutAtrMultiplierDay(0.35D);
        config.setBreakoutAtrMultiplierWeek(0.45D);
        config.setBreakoutAtrMultiplierMonth(0.6D);
        config.setHighVolatilityAtrPct(4.5D);
        config.setHighVolatilityExtraConfirmationBars(1);
        config.setHighVolatilityBreakoutAtrExtra(0.2D);

        assertEquals(2, config.confirmationBars("day", 3D));
        assertEquals(3, config.confirmationBars("week", 3D));
        assertEquals(2, config.confirmationBars("month", 5D));
        assertEquals(0.35D, config.breakoutAtrMultiplier("day", 3D), 0.000001D);
        assertEquals(0.65D, config.breakoutAtrMultiplier("week", 5D), 0.000001D);
        assertEquals(0.8D, config.breakoutAtrMultiplier("month", 5D), 0.000001D);
    }

    @Test
    void shouldRejectInvalidVolumeDependencyAndAcceptDefaults() {
        QuantPatternStrategyVersionService service = new QuantPatternStrategyVersionService();
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        assertNull(service.validateConfig(config));

        config.setUpVolumeRatioMin(4D);
        config.setUpVolumeRatioMax(2D);
        assertNotNull(service.validateConfig(config));
    }

    @Test
    void shouldRejectOutOfRangeLayeredParameters() {
        QuantPatternStrategyVersionService service = new QuantPatternStrategyVersionService();
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        config.setConfirmationBarsMonth(0);
        assertEquals("确认根数必须在1至10之间，高波动额外确认不能超过5根",
                service.validateConfig(config));
    }
}