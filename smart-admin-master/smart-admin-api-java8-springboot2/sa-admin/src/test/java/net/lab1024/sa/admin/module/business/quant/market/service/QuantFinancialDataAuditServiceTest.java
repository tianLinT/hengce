package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.dao.QuantFinancialMetricDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantFinancialIndustryCoverageDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantFinancialDataAuditVO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;

@ExtendWith(MockitoExtension.class)
class QuantFinancialDataAuditServiceTest {

    @Mock
    private QuantSecurityDao securityDao;
    @Mock
    private QuantFinancialMetricDao financialMetricDao;
    @InjectMocks
    private QuantFinancialDataAuditService service;

    @Test
    void auditsFreshnessCompletenessAndIndustryDistributionAtCutoffDate() {
        LocalDate cutoff = LocalDate.of(2026, 9, 2);
        when(securityDao.countListedSecurities("STOCK")).thenReturn(100);
        when(financialMetricDao.countUsableStockSecurities(cutoff)).thenReturn(75);
        when(financialMetricDao.countFreshUsableStockSecurities(
                eq(cutoff), eq(cutoff.minusDays(450)))).thenReturn(72);
        when(financialMetricDao.countCompleteStockSecurities(cutoff)).thenReturn(70);
        when(financialMetricDao.sumLatestPopulatedFields(cutoff)).thenReturn(560);
        when(financialMetricDao.selectIndustryFinancialCoverage(cutoff)).thenReturn(Arrays.asList(
                industry("科技", 50, 45),
                industry("银行", 20, 10)));

        QuantFinancialDataAuditVO result = service.audit(cutoff);

        assertEquals("PARTIAL", result.getStatus());
        assertEquals(new BigDecimal("75.00"), result.getUsableCoveragePct());
        assertEquals(new BigDecimal("72.00"), result.getFreshCoveragePct());
        assertEquals(new BigDecimal("70.00"), result.getCompleteCoveragePct());
        assertEquals(new BigDecimal("80.00"), result.getAverageFieldCompletenessPct());
        assertEquals(new BigDecimal("70.00"), result.getClassifiedStockCoveragePct());
        assertEquals(new BigDecimal("50.00"), result.getQualifiedIndustryCoveragePct());
        assertEquals(1, result.getWeakIndustries().size());
        assertEquals("银行", result.getWeakIndustries().get(0).getIndustryName());
    }

    @Test
    void marksAuditAvailableOnlyWhenAllQualityDimensionsReachThreshold() {
        LocalDate cutoff = LocalDate.of(2026, 9, 2);
        when(securityDao.countListedSecurities("STOCK")).thenReturn(10);
        when(financialMetricDao.countUsableStockSecurities(cutoff)).thenReturn(9);
        when(financialMetricDao.countFreshUsableStockSecurities(
                eq(cutoff), eq(cutoff.minusDays(450)))).thenReturn(8);
        when(financialMetricDao.countCompleteStockSecurities(cutoff)).thenReturn(7);
        when(financialMetricDao.sumLatestPopulatedFields(cutoff)).thenReturn(50);
        when(financialMetricDao.selectIndustryFinancialCoverage(cutoff)).thenReturn(Arrays.asList(
                industry("科技", 5, 4),
                industry("银行", 5, 4)));

        QuantFinancialDataAuditVO result = service.audit(cutoff);

        assertEquals("AVAILABLE", result.getStatus());
        assertTrue(result.getWeakIndustries().isEmpty());
        assertEquals(new BigDecimal("100.00"), result.getQualifiedIndustryCoveragePct());
    }

    @Test
    void degradesToErrorWithoutThrowingWhenAuditQueryFails() {
        LocalDate cutoff = LocalDate.of(2026, 9, 2);
        when(securityDao.countListedSecurities("STOCK")).thenThrow(new IllegalStateException("db unavailable"));

        QuantFinancialDataAuditVO result = service.audit(cutoff);

        assertEquals("ERROR", result.getStatus());
        assertEquals(cutoff.minusDays(450), result.getFreshnessCutoffDate());
        assertTrue(result.getNote().contains("核心查询失败"));
    }

    @Test
    void preservesCoreCoverageWhenIndustryAggregationIsUnavailable() {
        LocalDate cutoff = LocalDate.of(2026, 9, 2);
        when(securityDao.countListedSecurities("STOCK")).thenReturn(100);
        when(financialMetricDao.countUsableStockSecurities(cutoff)).thenReturn(95);
        when(financialMetricDao.countFreshUsableStockSecurities(
                eq(cutoff), eq(cutoff.minusDays(450)))).thenReturn(94);
        when(financialMetricDao.countCompleteStockSecurities(cutoff)).thenReturn(93);
        when(financialMetricDao.sumLatestPopulatedFields(cutoff)).thenReturn(650);
        when(financialMetricDao.selectIndustryFinancialCoverage(cutoff))
                .thenThrow(new IllegalStateException("temporary aggregation timeout"));

        QuantFinancialDataAuditVO result = service.audit(cutoff);

        assertEquals("PARTIAL", result.getStatus());
        assertEquals(new BigDecimal("95.00"), result.getUsableCoveragePct());
        assertEquals(1, result.getFailedChecks().size());
        assertEquals("industryCoverage", result.getFailedChecks().get(0));
        verify(financialMetricDao, times(2)).selectIndustryFinancialCoverage(cutoff);
    }

    private QuantFinancialIndustryCoverageDTO industry(String name, int listed, int usable) {
        QuantFinancialIndustryCoverageDTO result = new QuantFinancialIndustryCoverageDTO();
        result.setIndustryName(name);
        result.setListedStockCount(listed);
        result.setUsableStockCount(usable);
        return result;
    }
}
