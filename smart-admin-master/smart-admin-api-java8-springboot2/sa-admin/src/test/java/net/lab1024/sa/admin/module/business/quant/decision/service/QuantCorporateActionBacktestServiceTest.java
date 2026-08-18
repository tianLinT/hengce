package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantCorporateActionEntity;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantCorporateActionBacktestServiceTest {

    private final QuantCorporateActionBacktestService service = new QuantCorporateActionBacktestService();

    @Test
    void shouldApplyCashDividendAndShareAdjustmentOnlyOnExDate() {
        QuantCorporateActionEntity dividend = action(LocalDate.of(2026, 6, 1));
        dividend.setCashDividendPerShare(new BigDecimal("0.10"));

        QuantCorporateActionEntity transfer = action(LocalDate.of(2026, 6, 1));
        transfer.setTransferShareRatio(new BigDecimal("0.20"));

        QuantCorporateActionBacktestService.Adjustment result = service.apply(LocalDate.of(2026, 6, 1),
                new BigDecimal("1000"), new BigDecimal("10000"), new BigDecimal("10"),
                new BigDecimal("9"), new BigDecimal("12"), new BigDecimal("5000"),
                Arrays.asList(dividend, transfer));

        assertTrue(result.isApplied());
        assertEquals(2, result.getActionCount());
        assertEquals(0, new BigDecimal("100.00").compareTo(result.getCashDelta().setScale(2)));
        assertEquals(0, new BigDecimal("200").compareTo(result.getShareDelta()));
        assertEquals(0, new BigDecimal("1200").compareTo(result.getQuantity()));
        assertEquals(0, new BigDecimal("8.33333333").compareTo(result.getAveragePrice()));
        assertEquals(0, new BigDecimal("7.50000000").compareTo(result.getStopLoss()));
        assertEquals(0, new BigDecimal("10.00000000").compareTo(result.getTargetPrice()));
    }

    @Test
    void shouldIgnoreActionsOutsideTradeDate() {
        QuantCorporateActionEntity action = action(LocalDate.of(2026, 6, 2));
        action.setCashDividendPerShare(new BigDecimal("0.10"));

        QuantCorporateActionBacktestService.Adjustment result = service.apply(LocalDate.of(2026, 6, 1),
                new BigDecimal("1000"), new BigDecimal("10000"), new BigDecimal("10"),
                null, null, BigDecimal.ZERO, Collections.singletonList(action));

        assertFalse(result.isApplied());
        assertEquals(0, BigDecimal.ZERO.compareTo(result.getCashDelta()));
        assertEquals(0, new BigDecimal("1000").compareTo(result.getQuantity()));
    }

    @Test
    void shouldEnableOnlyForRawUnadjustedBacktest() {
        assertTrue(service.enabledForAdjustType("none"));
        assertFalse(service.enabledForAdjustType("forward"));
        assertFalse(service.enabledForAdjustType("forward_additive"));
    }

    private QuantCorporateActionEntity action(LocalDate exDate) {
        QuantCorporateActionEntity entity = new QuantCorporateActionEntity();
        entity.setSecurityId(1L);
        entity.setSymbol("000001.SZ");
        entity.setExDate(exDate);
        entity.setActionType("MIXED");
        return entity;
    }
}