package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantExternalDataCacheEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantZhituBatchPlannerTest {

    private final QuantZhituBatchPlanner planner = new QuantZhituBatchPlanner();

    @Test
    void shouldUseLimitAndCompleteMissingSecurityInStableOrder() {
        QuantZhituBatchPlanner.Plan plan = planner.plan(
                Arrays.asList(security(1L), security(2L)), Collections.emptyList(), LocalDateTime.now(), 4);

        assertEquals(4, plan.getItems().size());
        assertEquals(6, plan.getStaleTotal());
        assertEquals(0, plan.getFreshTotal());
        assertEquals(1L, plan.getItems().get(0).getSecurityId());
        assertEquals(QuantZhituDataService.PROFILE, plan.getItems().get(0).getDataType());
        assertEquals(QuantZhituDataService.FINANCIAL, plan.getItems().get(1).getDataType());
        assertEquals(QuantZhituDataService.LIMIT_PRICE, plan.getItems().get(2).getDataType());
        assertEquals(2L, plan.getItems().get(3).getSecurityId());
    }

    @Test
    void shouldSkipFreshCacheAndPreferMissingOverExpired() {
        LocalDateTime now = LocalDateTime.of(2026, 7, 27, 12, 0);
        QuantExternalDataCacheEntity freshProfile = cache(1L, QuantZhituDataService.PROFILE,
                now.minusDays(1), now.plusDays(1));
        QuantExternalDataCacheEntity expiredFinancial = cache(1L, QuantZhituDataService.FINANCIAL,
                now.minusDays(3), now.minusMinutes(1));

        QuantZhituBatchPlanner.Plan plan = planner.plan(Collections.singletonList(security(1L)),
                Arrays.asList(freshProfile, expiredFinancial), now, 3);

        assertEquals(2, plan.getItems().size());
        assertEquals(1, plan.getFreshTotal());
        assertTrue(plan.getItems().get(0).isMissing());
        assertEquals(QuantZhituDataService.LIMIT_PRICE, plan.getItems().get(0).getDataType());
        assertEquals(QuantZhituDataService.FINANCIAL, plan.getItems().get(1).getDataType());
    }

    private QuantSecurityEntity security(Long id) {
        QuantSecurityEntity security = new QuantSecurityEntity();
        security.setSecurityId(id);
        security.setSymbol(String.format("%06d.SZ", id));
        security.setSecurityName("股票" + id);
        return security;
    }

    private QuantExternalDataCacheEntity cache(Long securityId, String dataType,
                                                LocalDateTime fetchedAt, LocalDateTime expiresAt) {
        QuantExternalDataCacheEntity cache = new QuantExternalDataCacheEntity();
        cache.setSecurityId(securityId);
        cache.setDataType(dataType);
        cache.setFetchedAt(fetchedAt);
        cache.setExpiresAt(expiresAt);
        return cache;
    }
}
