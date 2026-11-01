package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantIndustryItemDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantIndustrySnapshotDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityIndustryHistoryEntity;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantIndustrySyncServiceTest {

    private final QuantIndustrySyncService service = new QuantIndustrySyncService();
    private final LocalDate today = LocalDate.of(2026, 8, 30);

    @Test
    void shouldAcceptBaoStockEastmoneyAndSinaSnapshotsAtQualityGate() {
        QuantIndustrySyncService.Validation baoStock = service.validate(snapshot("BaoStock", 100, 25, today),
                securities(100), today);
        QuantIndustrySyncService.Validation eastmoney = service.validate(snapshot("Eastmoney", 100, 25, today),
                securities(100), today);
        QuantIndustrySyncService.Validation sina = service.validate(snapshot("Sina", 40, 25, today),
                securities(100), today);

        assertEquals(1.0D, baoStock.getCoverageRate(), 0.0001D);
        assertEquals(25, baoStock.getIndustryCount());
        assertEquals(25, eastmoney.getIndustryCount());
        assertEquals(0.4D, sina.getCoverageRate(), 0.0001D);
    }

    @Test
    void shouldRejectCoverageBelowNinetyPercent() {
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.validate(snapshot("BaoStock", 89, 25, today), securities(100), today));
        assertTrue(exception.getMessage().contains("低于90%"));
    }

    @Test
    void shouldRejectSinaCoverageBelowFortyPercent() {
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.validate(snapshot("Sina", 39, 25, today), securities(100), today));
        assertTrue(exception.getMessage().contains("低于40%"));
    }

    @Test
    void shouldRejectLessThanTwentyIndustries() {
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.validate(snapshot("Eastmoney", 100, 19, today), securities(100), today));
        assertTrue(exception.getMessage().contains("低于20类"));
    }

    @Test
    void shouldRejectStaleOrFutureSnapshot() {
        assertThrows(BusinessException.class,
                () -> service.validate(snapshot("BaoStock", 100, 25, today.minusDays(46)), securities(100), today));
        assertThrows(BusinessException.class,
                () -> service.validate(snapshot("BaoStock", 100, 25, today.plusDays(1)), securities(100), today));
    }

    @Test
    void shouldKeepNewestDuplicateSymbol() {
        QuantIndustrySnapshotDTO snapshot = snapshot("BaoStock", 100, 25, today);
        QuantIndustryItemDTO older = item("000001.SZ", "旧行业", today.minusDays(1));
        snapshot.getItems().add(0, older);

        QuantIndustrySyncService.Validation validation = service.validate(snapshot, securities(100), today);

        assertEquals("行业0", validation.getMatched().get(1L).getIndustryName());
    }

    @Test
    void historicalRowMustStartAtObservationDateInsteadOfSourceUpdateDate() {
        QuantIndustrySnapshotDTO snapshot = snapshot("BaoStock", 100, 25, today);
        snapshot.getItems().get(0).setSourceUpdateDate(today.minusMonths(3));
        QuantIndustrySyncService.Validation validation = service.validate(snapshot, securities(100), today);

        List<QuantSecurityIndustryHistoryEntity> rows =
                service.buildHistoricalRows(snapshot, validation, today, today.atStartOfDay());

        QuantSecurityIndustryHistoryEntity first = rows.get(0);
        assertEquals(today, first.getEffectiveStartDate());
        assertEquals(today.minusMonths(3), first.getSourceUpdateDate());
        assertEquals("BAOSTOCK", first.getIndustrySource());
        assertTrue(first.getReliableFlag());
    }

    @Test
    void placeholderIndustryMustNotBeProtectedByZhituPriority() {
        assertTrue(service.isProtectedIndustry("通信设备", "ZHITU"));
        assertTrue(service.isProtectedIndustry("银行", "MANUAL"));
        assertEquals(false, service.isProtectedIndustry("其它", "ZHITU"));
        assertEquals(false, service.isProtectedIndustry("未分类", "MANUAL"));
    }

    private List<QuantSecurityEntity> securities(int count) {
        List<QuantSecurityEntity> result = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            QuantSecurityEntity entity = new QuantSecurityEntity();
            entity.setSecurityId((long) index + 1L);
            entity.setSymbol(String.format("%06d.SZ", index + 1));
            entity.setSecurityType("STOCK");
            entity.setListedFlag(true);
            entity.setDeletedFlag(false);
            result.add(entity);
        }
        return result;
    }

    private QuantIndustrySnapshotDTO snapshot(String provider, int itemCount, int industryCount, LocalDate date) {
        QuantIndustrySnapshotDTO result = new QuantIndustrySnapshotDTO();
        result.setProvider(provider);
        result.setSource("测试源");
        result.setClassification("测试行业分类");
        result.setSnapshotDate(date);
        for (int index = 0; index < itemCount; index++) {
            result.getItems().add(item(String.format("%06d.SZ", index + 1),
                    "行业" + index % industryCount, date));
        }
        return result;
    }

    private QuantIndustryItemDTO item(String symbol, String industry, LocalDate updateDate) {
        QuantIndustryItemDTO result = new QuantIndustryItemDTO();
        result.setSymbol(symbol);
        result.setCode(symbol.substring(0, 6));
        result.setIndustryCode(industry);
        result.setIndustryName(industry);
        result.setClassification("测试行业分类");
        result.setSourceUpdateDate(updateDate);
        return result;
    }
}
