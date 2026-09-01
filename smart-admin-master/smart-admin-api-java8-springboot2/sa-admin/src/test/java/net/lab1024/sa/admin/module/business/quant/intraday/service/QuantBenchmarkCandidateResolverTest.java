package net.lab1024.sa.admin.module.business.quant.intraday.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantBenchmarkCandidateResolverTest {

    @Test
    void prefersIndustryBenchmarkBeforeBroadMarket() {
        QuantSecurityEntity security = new QuantSecurityEntity();
        security.setSecurityType("STOCK");
        security.setCode("600000");
        security.setIndustryName("银行");

        List<String> result = QuantBenchmarkCandidateResolver.resolve(security);

        assertEquals("512800.SH", result.get(0));
        assertTrue(result.contains("510300.SH"));
        assertEquals(result.size(), result.stream().distinct().count());
    }

    @Test
    void mapsGrowthStyleAndAlwaysKeepsBroadFallback() {
        QuantSecurityEntity security = new QuantSecurityEntity();
        security.setSecurityType("STOCK");
        security.setCode("300001");
        security.setStyleTag("CHINEXT");

        List<String> result = QuantBenchmarkCandidateResolver.resolve(security);

        assertEquals("159915.SZ", result.get(0));
        assertTrue(result.contains("510500.SH"));
        assertTrue(result.contains("510300.SH"));
    }
}