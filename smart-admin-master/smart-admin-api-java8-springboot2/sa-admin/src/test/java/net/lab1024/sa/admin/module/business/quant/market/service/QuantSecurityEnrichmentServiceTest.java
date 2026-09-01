package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantSecurityEnrichmentDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityIndustryHistoryEntity;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantSecurityEnrichmentServiceTest {

    private final QuantSecurityEnrichmentService service = new QuantSecurityEnrichmentService();

    @Test
    void shouldOnlySkipStockWhenListingDateAndCninfoHistoryAreCovered() {
        QuantSecurityEntity security = security("CNINFO", LocalDate.of(1999, 11, 10));
        HashSet<Long> covered = new HashSet<>(Collections.singletonList(security.getSecurityId()));

        assertFalse(service.needsEnrichment(security, covered));

        security.setListingDate(null);
        assertTrue(service.needsEnrichment(security, covered));

        security.setListingDate(LocalDate.of(1999, 11, 10));
        assertTrue(service.needsEnrichment(security, Collections.emptySet()));
    }

    @Test
    void shouldRespectProtectedCurrentIndustryAfterHistoryHasBeenCovered() {
        QuantSecurityEntity manual = security("MANUAL", LocalDate.of(1999, 11, 10));
        QuantSecurityEntity zhitu = security("ZHITU", LocalDate.of(1999, 11, 10));
        HashSet<Long> covered = new HashSet<>(Collections.singletonList(manual.getSecurityId()));

        assertFalse(service.needsEnrichment(manual, covered));
        assertFalse(service.needsEnrichment(zhitu, covered));
    }

    @Test
    void shouldConvertValidCninfoHistoryAndFilterUnknownIndustry() {
        QuantSecurityEntity security = security("CNINFO", LocalDate.of(1999, 11, 10));
        QuantSecurityEnrichmentDTO remote = new QuantSecurityEnrichmentDTO();
        remote.getHistoryItems().add(history(LocalDate.of(2012, 1, 1), "J66", "货币金融服务", "证监会2012"));
        remote.getHistoryItems().add(history(LocalDate.of(2021, 1, 1), null, "其他", "无效分类"));

        List<QuantSecurityIndustryHistoryEntity> rows = service.buildHistoryRows(security, remote);

        assertEquals(1, rows.size());
        QuantSecurityIndustryHistoryEntity row = rows.get(0);
        assertEquals(security.getSecurityId(), row.getSecurityId());
        assertEquals(LocalDate.of(2012, 1, 1), row.getEffectiveStartDate());
        assertEquals("货币金融服务", row.getIndustryName());
        assertEquals("CNINFO", row.getIndustrySource());
        assertTrue(row.getReliableFlag());
    }

    @Test
    void shouldUseCurrentIndustryAsFallbackWhenHistoryIsEmpty() {
        QuantSecurityEntity security = security("CNINFO", LocalDate.of(1999, 11, 10));
        QuantSecurityEnrichmentDTO remote = new QuantSecurityEnrichmentDTO();
        remote.setIndustryCode("J66");
        remote.setIndustryName("货币金融服务");
        remote.setClassification("中国上市公司协会行业分类");
        remote.setSourceUpdateDate(LocalDate.of(2026, 8, 31));

        List<QuantSecurityIndustryHistoryEntity> rows = service.buildHistoryRows(security, remote);

        assertEquals(1, rows.size());
        assertEquals(LocalDate.of(2026, 8, 31), rows.get(0).getEffectiveStartDate());
        assertEquals("货币金融服务", rows.get(0).getIndustryName());
    }

    private QuantSecurityEntity security(String industrySource, LocalDate listingDate) {
        QuantSecurityEntity result = new QuantSecurityEntity();
        result.setSecurityId(1L);
        result.setSymbol("600000.SH");
        result.setSecurityName("浦发银行");
        result.setSecurityType("STOCK");
        result.setListingDate(listingDate);
        result.setIndustryName("货币金融服务");
        result.setIndustrySource(industrySource);
        return result;
    }

    private QuantSecurityEnrichmentDTO.IndustryHistoryItem history(
            LocalDate effectiveDate, String industryCode, String industryName, String classification) {
        QuantSecurityEnrichmentDTO.IndustryHistoryItem result =
                new QuantSecurityEnrichmentDTO.IndustryHistoryItem();
        result.setEffectiveStartDate(effectiveDate);
        result.setIndustryCode(industryCode);
        result.setIndustryName(industryName);
        result.setClassification(classification);
        return result;
    }
}
