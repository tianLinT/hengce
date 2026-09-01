package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityStatusHistoryEntity;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantSecurityStatusHistoryServiceTest {

    private final QuantSecurityStatusHistoryService service = new QuantSecurityStatusHistoryService();

    @Test
    void shouldExcludeBeforeListingAndNewStockWindow() {
        QuantSecurityEntity security = stock(LocalDate.of(2026, 1, 1));

        assertEquals("NOT_LISTED_YET", service.evaluate(security, quote(LocalDate.of(2025, 12, 31), 1000),
                Collections.emptyList()).getCode());
        assertEquals("NEW_STOCK", service.evaluate(security, quote(LocalDate.of(2026, 1, 30), 1000),
                Collections.emptyList()).getCode());
        assertTrue(service.evaluate(security, quote(LocalDate.of(2026, 3, 5), 1000),
                Collections.emptyList()).isEligible());
    }

    @Test
    void reliableStHistoryShouldExcludeObservation() {
        QuantSecurityStatusHistoryEntity history = history(LocalDate.of(2026, 1, 1), true, true, true);
        QuantSecurityStatusHistoryService.Evaluation result = service.evaluate(
                stock(LocalDate.of(2020, 1, 1)), quote(LocalDate.of(2026, 3, 5), 1000),
                Collections.singletonList(history));

        assertFalse(result.isEligible());
        assertTrue(result.isHistoryCovered());
        assertEquals("ST_OR_DELISTING", result.getCode());
    }

    @Test
    void shouldNotUseCurrentDelistedFlagToRewritePastWithoutHistory() {
        QuantSecurityEntity security = stock(LocalDate.of(2020, 1, 1));
        security.setListedFlag(false);

        QuantSecurityStatusHistoryService.Evaluation result = service.evaluate(
                security, quote(LocalDate.of(2024, 6, 3), 1000), Collections.emptyList());

        assertTrue(result.isEligible());
        assertFalse(result.isHistoryCovered());
        assertEquals("INFERRED_FROM_LISTING_AND_QUOTE", result.getCode());
    }

    @Test
    void suspendedDailyBarShouldBeExcluded() {
        QuantSecurityStatusHistoryService.Evaluation result = service.evaluate(
                stock(LocalDate.of(2020, 1, 1)), quote(LocalDate.of(2026, 3, 5), 0), Collections.emptyList());

        assertFalse(result.isEligible());
        assertEquals("SUSPENDED", result.getCode());
    }

    @Test
    void reliableNormalHistoryShouldBeEligible() {
        QuantSecurityStatusHistoryEntity history = history(LocalDate.of(2026, 1, 1), true, false, true);
        QuantSecurityStatusHistoryService.Evaluation result = service.evaluate(
                stock(LocalDate.of(2020, 1, 1)), quote(LocalDate.of(2026, 3, 5), 1000),
                Collections.singletonList(history));

        assertTrue(result.isEligible());
        assertTrue(result.isHistoryCovered());
        assertEquals("STATUS_HISTORY", result.getCode());
    }

    private QuantSecurityEntity stock(LocalDate listingDate) {
        QuantSecurityEntity result = new QuantSecurityEntity();
        result.setSecurityId(1L);
        result.setSecurityType("STOCK");
        result.setSecurityName("测试股份");
        result.setListingDate(listingDate);
        result.setListedFlag(true);
        return result;
    }

    private QuantDailyQuoteEntity quote(LocalDate date, long volume) {
        QuantDailyQuoteEntity result = new QuantDailyQuoteEntity();
        result.setTradeDate(date);
        result.setOpenPrice(BigDecimal.TEN);
        result.setHighPrice(BigDecimal.TEN);
        result.setLowPrice(BigDecimal.TEN);
        result.setClosePrice(BigDecimal.TEN);
        result.setVolume(volume);
        result.setAmount(BigDecimal.TEN.multiply(BigDecimal.valueOf(volume)));
        return result;
    }

    private QuantSecurityStatusHistoryEntity history(LocalDate start, boolean listed, boolean st, boolean reliable) {
        QuantSecurityStatusHistoryEntity result = new QuantSecurityStatusHistoryEntity();
        result.setSecurityId(1L);
        result.setEffectiveStartDate(start);
        result.setListedFlag(listed);
        result.setStFlag(st);
        result.setReliableFlag(reliable);
        return result;
    }
}
