package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.dao.QuantFinancialMetricDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantFinancialMetricEntity;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class QuantFinancialMetricServiceTest {

    @Test
    void shouldOnlyReturnReportsDisclosedBySignalDate() {
        QuantFinancialMetricDao dao = mock(QuantFinancialMetricDao.class);
        QuantFinancialMetricService service = new QuantFinancialMetricService();
        ReflectionTestUtils.setField(service, "financialMetricDao", dao);
        QuantFinancialMetricEntity future = metric(LocalDate.of(2025, 3, 31), LocalDate.of(2025, 5, 1));
        QuantFinancialMetricEntity visible = metric(LocalDate.of(2024, 12, 31), LocalDate.of(2025, 3, 20));
        when(dao.selectList(any())).thenReturn(Arrays.asList(future, visible));

        QuantFinancialMetricEntity result = service.findLatestAvailable(1L, LocalDate.of(2025, 4, 1));

        assertEquals(visible.getReportDate(), result.getReportDate());
        assertNull(service.findLatestAvailable(1L, LocalDate.of(2025, 3, 1)));
    }

    private QuantFinancialMetricEntity metric(LocalDate reportDate, LocalDate disclosureDate) {
        QuantFinancialMetricEntity metric = new QuantFinancialMetricEntity();
        metric.setSecurityId(1L);
        metric.setReportDate(reportDate);
        metric.setDisclosureDate(disclosureDate);
        return metric;
    }
}
