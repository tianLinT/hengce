package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantBacktestUniverseSamplerTest {

    @Test
    void shouldAllocateSamplesProportionallyAcrossStrata() {
        List<QuantSecurityEntity> universe = new ArrayList<>();
        Map<Long, String> industries = new HashMap<>();
        add(universe, industries, 1, 80, "SH", "科技");
        add(universe, industries, 81, 20, "SZ", "银行");

        List<QuantSecurityEntity> selected = QuantBacktestUniverseSampler.sample(universe, industries, 20);

        assertEquals(20, selected.size());
        long technologyCount = selected.stream()
                .filter(item -> "科技".equals(industries.get(item.getSecurityId()))).count();
        assertEquals(16, technologyCount);
        assertEquals(4, selected.size() - technologyCount);
    }

    @Test
    void shouldBeDeterministicAndCoverWholeCodeRange() {
        List<QuantSecurityEntity> universe = new ArrayList<>();
        Map<Long, String> industries = new HashMap<>();
        add(universe, industries, 1, 100, "SH", "半导体");

        List<String> first = symbols(QuantBacktestUniverseSampler.sample(universe, industries, 10));
        List<String> second = symbols(QuantBacktestUniverseSampler.sample(universe, industries, 10));

        assertEquals(first, second);
        assertEquals(10, first.size());
        assertTrue(first.get(0).compareTo("000010.SH") < 0);
        assertTrue(first.get(first.size() - 1).compareTo("000090.SH") > 0);
    }

    @Test
    void shouldReturnAllEligibleSecuritiesWhenBelowLimit() {
        List<QuantSecurityEntity> universe = new ArrayList<>();
        Map<Long, String> industries = new HashMap<>();
        add(universe, industries, 1, 3, "SZ", "软件开发");

        assertEquals(3, QuantBacktestUniverseSampler.sample(universe, industries, 200).size());
    }

    private void add(List<QuantSecurityEntity> universe, Map<Long, String> industries,
                     int startId, int count, String market, String industry) {
        for (int i = 0; i < count; i++) {
            long id = startId + i;
            QuantSecurityEntity security = new QuantSecurityEntity();
            security.setSecurityId(id);
            security.setSecurityType("STOCK");
            security.setMarket(market);
            security.setSymbol(String.format("%06d.%s", id, market));
            universe.add(security);
            industries.put(id, industry);
        }
    }

    private List<String> symbols(List<QuantSecurityEntity> securities) {
        return securities.stream().map(QuantSecurityEntity::getSymbol).collect(Collectors.toList());
    }
}
