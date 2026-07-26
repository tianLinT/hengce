package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.dao.QuantExternalDataCacheDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantExternalDataCacheEntity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantLimitPriceLookupTest {

    @Mock
    private QuantExternalDataCacheDao cacheDao;
    @InjectMocks
    private QuantLimitPriceLookup lookup;

    @Test
    void shouldParseExactLimitPriceAndIgnoreMalformedRows() {
        QuantExternalDataCacheEntity cache = new QuantExternalDataCacheEntity();
        cache.setPayloadJson("{\"value\":[{\"t\":\"2026-01-05\",\"h\":10.5,\"l\":9.5},{\"t\":\"bad\",\"h\":1,\"l\":1}]}");
        when(cacheDao.selectOne(any())).thenReturn(cache);

        QuantLimitPriceLookup.LimitPrice price = lookup.find(7L, LocalDate.of(2026, 1, 5));

        assertEquals(new BigDecimal("10.5"), price.getUpper());
        assertEquals(new BigDecimal("9.5"), price.getLower());
        assertNull(lookup.find(7L, LocalDate.of(2026, 1, 6)));
    }
}
