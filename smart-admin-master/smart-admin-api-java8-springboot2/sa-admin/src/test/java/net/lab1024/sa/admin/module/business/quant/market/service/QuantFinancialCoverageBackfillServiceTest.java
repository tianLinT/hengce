package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.analysis.service.QuantCompanyInsightService;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantFinancialMetricDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantFinancialCoverageBackfillStatusVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantFinancialCoverageBackfillServiceTest {

    @Mock
    private QuantSecurityDao securityDao;
    @Mock
    private QuantFinancialMetricDao financialMetricDao;
    @Mock
    private QuantCompanyInsightService companyInsightService;
    @InjectMocks
    private QuantFinancialCoverageBackfillService service;

    @AfterEach
    void shutdown() {
        service.shutdown();
    }

    @Test
    void alreadyCoveredUniverseMustFinishWithoutStartingWorker() {
        List<QuantSecurityEntity> stocks = stocks(10);
        when(securityDao.selectListedSecurities("STOCK")).thenReturn(stocks);
        when(financialMetricDao.selectUsableStockSecurityIds(any(LocalDate.class)))
                .thenReturn(stocks.subList(0, 7).stream()
                        .map(QuantSecurityEntity::getSecurityId).collect(Collectors.toList()));
        when(securityDao.countListedSecurities("STOCK")).thenReturn(10);
        when(financialMetricDao.countUsableStockSecurities(any(LocalDate.class))).thenReturn(7);

        assertTrue(service.startAsync());
        QuantFinancialCoverageBackfillStatusVO status = service.getStatus();

        assertFalse(status.isRunning());
        assertEquals(7, status.getTargetCoveredStockCount());
        assertEquals(new BigDecimal("70.00"), status.getCoveragePct());
        assertEquals("TARGET_REACHED", status.getPhase());
        assertTrue(status.isTargetReached());
        assertEquals(0, status.getRemainingCount());
        assertTrue(status.getMessage().contains("无需继续补齐"));
    }

    @Test
    void targetCountMustAlwaysRoundUpToReachThreshold() {
        assertEquals(0, service.targetCount(0));
        assertEquals(1, service.targetCount(1));
        assertEquals(3, service.targetCount(3));
        assertEquals(70, service.targetCount(100));
    }

    private List<QuantSecurityEntity> stocks(int count) {
        List<QuantSecurityEntity> result = new ArrayList<>();
        LongStream.rangeClosed(1, count).forEach(id -> {
            QuantSecurityEntity entity = new QuantSecurityEntity();
            entity.setSecurityId(id);
            entity.setSymbol(String.format("%06d.SZ", id));
            result.add(entity);
        });
        return result;
    }
}
