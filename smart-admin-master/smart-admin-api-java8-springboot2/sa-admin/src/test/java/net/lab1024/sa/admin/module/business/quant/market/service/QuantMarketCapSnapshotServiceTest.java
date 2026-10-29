package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantMarketCapHistoryDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityMarketCapSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityMarketCapSnapshotDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantMarketCapCoverageVO;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class QuantMarketCapSnapshotServiceTest {
    private final QuantMarketCapSnapshotService service = new QuantMarketCapSnapshotService();

    @Test
    void convertRejectsFutureSharesAndAdjustedPrices() {
        QuantMarketCapHistoryDTO history = new QuantMarketCapHistoryDTO();
        history.setSource("test");
        history.setItems(Arrays.asList(
                item("2025-06-01", "2025-05-01", "RAW", true),
                item("2025-06-01", "2025-06-02", "RAW", true),
                item("2025-06-01", "2025-05-01", "forward", true)));

        List<QuantSecurityMarketCapSnapshotEntity> rows = service.convert(1L, history);

        assertEquals(1, rows.size());
        assertEquals("RAW", rows.get(0).getPriceBasis());
        assertTrue(rows.get(0).getReliableFlag());
    }

    @Test
    void missingFloatMarketValueIsPersistedButNotMarkedReliable() {
        QuantMarketCapHistoryDTO history = new QuantMarketCapHistoryDTO();
        QuantMarketCapHistoryDTO.MarketCapItem item = item(
                "2025-06-01", "2025-05-01", "RAW", false);
        item.setFloatShares(null);
        item.setFloatMarketValue(null);
        history.setItems(Arrays.asList(item));

        List<QuantSecurityMarketCapSnapshotEntity> rows = service.convert(1L, history);

        assertEquals(1, rows.size());
        assertFalse(rows.get(0).getReliableFlag());
    }

    @Test
    void coverageUsesRealDailyObservationsAsDenominator() {
        QuantSecurityMarketCapSnapshotDao dao = mock(QuantSecurityMarketCapSnapshotDao.class);
        QuantMarketCapCoverageVO stored = new QuantMarketCapCoverageVO();
        stored.setRequiredObservationCount(100L);
        stored.setReliableObservationCount(60L);
        stored.setRequiredSecurityCount(10L);
        stored.setCoveredSecurityCount(8L);
        when(dao.selectCoverage(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31)))
                .thenReturn(stored);
        when(dao.countUnreliable(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31)))
                .thenReturn(5L);
        ReflectionTestUtils.setField(service, "marketCapSnapshotDao", dao);

        QuantMarketCapCoverageVO result = service.coverage(
                LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31));

        assertTrue(result.isTableReady());
        assertEquals(new BigDecimal("60.00"), result.getCoveragePct());
        assertEquals(40L, result.getMissingObservationCount().longValue());
        assertEquals(5L, result.getUnreliableSnapshotCount().longValue());
    }

    @Test
    void missingUpgradeTableMustBeReportedInsteadOfStartingWithFakeCoverage() {
        QuantSecurityMarketCapSnapshotDao dao = mock(QuantSecurityMarketCapSnapshotDao.class);
        when(dao.probeTable()).thenThrow(new IllegalStateException("table missing"));
        ReflectionTestUtils.setField(service, "marketCapSnapshotDao", dao);

        QuantMarketCapCoverageVO result = service.coverage(
                LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31));

        assertFalse(result.isTableReady());
        assertTrue(result.getMessage().contains("SQL"));
        assertEquals(BigDecimal.ZERO.setScale(2), result.getCoveragePct());
    }

    private QuantMarketCapHistoryDTO.MarketCapItem item(
            String tradeDate, String shareDate, String basis, boolean reliable) {
        QuantMarketCapHistoryDTO.MarketCapItem item = new QuantMarketCapHistoryDTO.MarketCapItem();
        item.setTradeDate(LocalDate.parse(tradeDate));
        item.setShareEffectiveDate(LocalDate.parse(shareDate));
        item.setTotalShares(new BigDecimal("1000000000"));
        item.setFloatShares(new BigDecimal("800000000"));
        item.setRawClosePrice(new BigDecimal("10"));
        item.setTotalMarketValue(new BigDecimal("10000000000"));
        item.setFloatMarketValue(new BigDecimal("8000000000"));
        item.setPriceBasis(basis);
        item.setReliableFlag(reliable);
        return item;
    }
}
