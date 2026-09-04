package net.lab1024.sa.admin.module.business.quant.notification.service;

import net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradayDecisionVO;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantPositionNotificationPolicyTest {

    @Test
    void holdAndWaitShouldNotNotify() {
        assertNull(QuantPositionNotificationPolicy.classify(decision("HOLD", false, false)));
        assertNull(QuantPositionNotificationPolicy.classify(decision("WAIT", false, false)));
    }

    @Test
    void buySignalRequiresTradeReferencePermission() {
        assertNull(QuantPositionNotificationPolicy.classify(decision("ADD_POSITION", false, false)));
        QuantPositionNotificationPolicy.Event event = QuantPositionNotificationPolicy
                .classify(decision("ADD_POSITION", true, false));
        assertEquals("ADD_POSITION", event.getType());
        assertEquals("MEDIUM", event.getSeverity());
    }

    @Test
    void stopLossShouldBeCriticalEvenWhenCurrentlyUntradeable() {
        QuantPositionNotificationPolicy.Event event = QuantPositionNotificationPolicy
                .classify(decision("STOP_LOSS", false, false));
        assertEquals("STOP_LOSS", event.getType());
        assertEquals("CRITICAL", event.getSeverity());
    }

    @Test
    void staleDecisionMustNeverNotify() {
        assertNull(QuantPositionNotificationPolicy.classify(decision("STOP_LOSS", false, true)));
    }

    @Test
    void formalCandidatesMustOnlyCreateBuyObservations() {
        QuantPositionNotificationPolicy.Event event = QuantPositionNotificationPolicy
                .classifyCandidate(decision("BUY_PROBE", true, false));
        assertEquals("候选试探观察", event.getLabel());
        assertNull(QuantPositionNotificationPolicy.classifyCandidate(decision("STOP_LOSS", false, false)));
    }

    @Test
    void sameActionShouldOnlyRepeatWhenRiskEscalates() {
        assertTrue(QuantPositionNotificationPolicy.suppressDailyRepeat(
                "REDUCE_POSITION", "SENT", "HIGH", "REDUCE_POSITION", "HIGH"));
        assertTrue(QuantPositionNotificationPolicy.suppressDailyRepeat(
                "REDUCE_POSITION", "FAILED", "HIGH", "REDUCE_POSITION", "CRITICAL"));
        assertFalse(QuantPositionNotificationPolicy.suppressDailyRepeat(
                "REDUCE_POSITION", "SENT", "HIGH", "REDUCE_POSITION", "CRITICAL"));
        assertFalse(QuantPositionNotificationPolicy.suppressDailyRepeat(
                "ADD_POSITION", "SENT", "MEDIUM", "REDUCE_POSITION", "HIGH"));
    }

    private QuantIntradayDecisionVO decision(String action, boolean allowed, boolean stale) {
        QuantIntradayDecisionVO result = new QuantIntradayDecisionVO();
        result.setAction(action); result.setTradeReferenceAllowed(allowed); result.setStale(stale);
        return result;
    }
}
