package net.lab1024.sa.admin.module.business.quant.decision.job;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantLongTaskLimitsTest {

    @Test
    void outcomeFillLimitMustUseSafeDefaultAndBounds() {
        assertEquals(2000, QuantLongTaskLimits.outcomeFillLimit(null));
        assertEquals(2000, QuantLongTaskLimits.outcomeFillLimit("not-a-number"));
        assertEquals(100, QuantLongTaskLimits.outcomeFillLimit("1"));
        assertEquals(800, QuantLongTaskLimits.outcomeFillLimit("800"));
        assertEquals(5000, QuantLongTaskLimits.outcomeFillLimit("999999"));
        assertEquals(100, QuantLongTaskLimits.outcomeFillLimit(-1));
        assertEquals(5000, QuantLongTaskLimits.outcomeFillLimit(6000));
    }

    @Test
    void backgroundTaskTimeoutMustRequireRunningTaskAndFullThreshold() {
        LocalDateTime start = LocalDateTime.of(2026, 10, 29, 9, 0);
        assertFalse(QuantLongTaskLimits.isBackgroundTaskTimedOut(false, start, start.plusHours(3)));
        assertFalse(QuantLongTaskLimits.isBackgroundTaskTimedOut(true, start, start.plusMinutes(119)));
        assertTrue(QuantLongTaskLimits.isBackgroundTaskTimedOut(true, start, start.plusMinutes(120)));
        assertFalse(QuantLongTaskLimits.isBackgroundTaskTimedOut(true, null, start.plusHours(3)));
    }
}
