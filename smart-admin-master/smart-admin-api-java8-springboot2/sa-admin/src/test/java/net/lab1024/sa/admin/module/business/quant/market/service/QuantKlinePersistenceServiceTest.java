package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.dto.TickFlowKlineDTO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class QuantKlinePersistenceServiceTest {

    @Test
    void shouldConvertLotsToShares() {
        TickFlowKlineDTO dto = quote(1_095_743L, "1210838024", "11.05");

        assertEquals(Long.valueOf(109_574_300L),
                QuantKlinePersistenceService.normalizeVolumeToShares(dto));
    }

    @Test
    void shouldKeepVolumeAlreadyExpressedInShares() {
        TickFlowKlineDTO dto = quote(109_574_300L, "1210838024", "11.05");

        assertEquals(Long.valueOf(109_574_300L),
                QuantKlinePersistenceService.normalizeVolumeToShares(dto));
    }

    @Test
    void shouldKeepVolumeWhenAmountIsUnavailable() {
        TickFlowKlineDTO dto = quote(1_095_743L, null, "11.05");

        assertEquals(Long.valueOf(1_095_743L),
                QuantKlinePersistenceService.normalizeVolumeToShares(dto));
    }

    private TickFlowKlineDTO quote(Long volume, String amount, String closePrice) {
        TickFlowKlineDTO dto = new TickFlowKlineDTO();
        dto.setVolume(volume);
        dto.setAmount(amount == null ? null : new BigDecimal(amount));
        dto.setClosePrice(new BigDecimal(closePrice));
        return dto;
    }
}
