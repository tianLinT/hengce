package net.lab1024.sa.admin.module.business.quant.market.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import net.lab1024.sa.admin.module.business.quant.analysis.service.QuantCompanyInsightService;
import net.lab1024.sa.admin.module.business.quant.market.client.AkshareSecurityDataClient;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantFinancialMetricDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantFinancialMetricBackfillTargetDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantFinancialMetricBatchDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantFinancialMetricEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantFinancialCoverageBackfillStatusVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.sql.SQLNonTransientConnectionException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantFinancialCoverageBackfillServiceTest {

    @Mock
    private QuantSecurityDao securityDao;
    @Mock
    private QuantFinancialMetricDao financialMetricDao;
    @Mock
    private QuantCompanyInsightService companyInsightService;
    @Mock
    private AkshareSecurityDataClient akshareSecurityDataClient;
    @Mock
    private QuantFinancialMetricService financialMetricService;
    @InjectMocks
    private QuantFinancialCoverageBackfillService service;

    @AfterEach
    void shutdown() {
        service.shutdown();
    }

    @Test
    void alreadyCoveredUniverseMustFinishWithoutStartingWorker() {
        List<QuantSecurityEntity> stocks = stocks(10);
        when(securityDao.countListedSecurities("STOCK")).thenReturn(10);
        when(financialMetricDao.countUsableStockSecurities(any(LocalDate.class))).thenReturn(7);
        when(securityDao.selectFinancialBackfillCandidates(any(LocalDate.class)))
                .thenReturn(stocks.subList(7, 10));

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

    @Test
    void communicationFailureMustPauseImmediatelyWithoutCountingStockFailure() throws InterruptedException {
        List<QuantSecurityEntity> stocks = stocks(1);
        when(securityDao.countListedSecurities("STOCK")).thenReturn(1);
        when(financialMetricDao.countUsableStockSecurities(any(LocalDate.class))).thenReturn(0);
        when(securityDao.selectFinancialBackfillCandidates(any(LocalDate.class))).thenReturn(stocks);
        when(financialMetricDao.countUsableSecurity(anyLong(), any(LocalDate.class)))
                .thenThrow(communicationFailure());

        assertTrue(service.startAsync());
        QuantFinancialCoverageBackfillStatusVO status = awaitFinishedStatus();

        assertEquals("DATABASE_UNAVAILABLE", status.getPhase());
        assertEquals(0, status.getProcessedCount());
        assertEquals(0, status.getFailedCount());
        assertTrue(status.getMessage().contains("已暂停"));
        assertTrue(status.getLastError().contains("MySQL连接中断"));
        verify(companyInsightService, times(1))
                .getCompany(stocks.get(0).getSymbol(), "financial", 200, true);
        verify(financialMetricDao, times(2))
                .countUsableSecurity(stocks.get(0).getSecurityId(), LocalDate.now());
    }

    @Test
    void transientCommunicationFailureMustRetryDatabaseCheckWithoutRefetching() throws InterruptedException {
        List<QuantSecurityEntity> stocks = stocks(1);
        when(securityDao.countListedSecurities("STOCK")).thenReturn(1);
        when(financialMetricDao.countUsableStockSecurities(any(LocalDate.class))).thenReturn(0, 1);
        when(securityDao.selectFinancialBackfillCandidates(any(LocalDate.class))).thenReturn(stocks);
        when(financialMetricDao.countUsableSecurity(anyLong(), any(LocalDate.class)))
                .thenThrow(communicationFailure()).thenReturn(1);

        assertTrue(service.startAsync());
        QuantFinancialCoverageBackfillStatusVO status = awaitFinishedStatus();

        assertEquals("TARGET_REACHED", status.getPhase());
        assertEquals(1, status.getProcessedCount());
        assertEquals(1, status.getSuccessCount());
        verify(companyInsightService, times(1))
                .getCompany(stocks.get(0).getSymbol(), "financial", 200, true);
        verify(financialMetricDao, times(2))
                .countUsableSecurity(stocks.get(0).getSecurityId(), LocalDate.now());
    }

    @Test
    void candidatesMustRotateAcrossIndustries() {
        QuantSecurityEntity a1 = stock(1L, "制造业");
        QuantSecurityEntity a2 = stock(2L, "制造业");
        QuantSecurityEntity b1 = stock(3L, "银行");
        QuantSecurityEntity b2 = stock(4L, "银行");

        List<QuantSecurityEntity> result = service.diversifyByIndustry(
                Arrays.asList(a1, a2, b1, b2));

        assertEquals(Arrays.asList(1L, 3L, 2L, 4L), result.stream()
                .map(QuantSecurityEntity::getSecurityId).collect(java.util.stream.Collectors.toList()));
    }

    @Test
    void emptyFinancialResponseMustBeCountedOnceAfterRetry() throws InterruptedException {
        List<QuantSecurityEntity> stocks = stocks(1);
        when(securityDao.countListedSecurities("STOCK")).thenReturn(1);
        when(financialMetricDao.countUsableStockSecurities(any(LocalDate.class))).thenReturn(0);
        when(securityDao.selectFinancialBackfillCandidates(any(LocalDate.class))).thenReturn(stocks);
        when(financialMetricDao.countUsableSecurity(anyLong(), any(LocalDate.class))).thenReturn(0);
        JSONObject empty = JSON.parseObject("{\"warnings\":[\"核心财务指标暂时无数据\"],"
                + "\"sections\":[{\"key\":\"financial\",\"rows\":[]}],\"persisted\":true}");
        when(companyInsightService.getCompany(any(), any(), any(), any(Boolean.class)))
                .thenReturn(empty);

        assertTrue(service.startAsync());
        QuantFinancialCoverageBackfillStatusVO status = awaitFinishedStatus();

        assertEquals(1, status.getProcessedCount());
        assertEquals(1, status.getFailedCount());
        assertEquals(1, status.getEmptyDataCount());
        assertEquals(0, status.getInsufficientMetricCount());
        assertEquals(1, status.getRemainingCount());
        assertTrue(status.getLastError().contains("暂时无数据"));
        verify(companyInsightService, times(2))
                .getCompany(stocks.get(0).getSymbol(), "financial", 200, true);
    }

    @Test
    void tenConsecutiveInsufficientStocksMustNotBlockLaterCandidates() throws InterruptedException {
        QuantFinancialCoverageBackfillService fastService = new QuantFinancialCoverageBackfillService() {
            @Override
            void pause(long millis) {
                // Keep the worker behavior deterministic without production rate-limit waits.
            }
        };
        ReflectionTestUtils.setField(fastService, "securityDao", securityDao);
        ReflectionTestUtils.setField(fastService, "financialMetricDao", financialMetricDao);
        ReflectionTestUtils.setField(fastService, "companyInsightService", companyInsightService);
        List<QuantSecurityEntity> stocks = stocks(12);
        when(securityDao.countListedSecurities("STOCK")).thenReturn(100);
        when(financialMetricDao.countUsableStockSecurities(any(LocalDate.class))).thenReturn(0);
        when(securityDao.selectFinancialBackfillCandidates(any(LocalDate.class))).thenReturn(stocks);
        when(financialMetricDao.countUsableSecurity(anyLong(), any(LocalDate.class)))
                .thenAnswer(invocation -> invocation.getArgument(0, Long.class) == 12L ? 1 : 0);
        JSONObject partial = JSON.parseObject("{\"sections\":[{\"key\":\"financial\","
                + "\"rows\":[{\"指标\":\"只有一项\"}]}],\"persisted\":true}");
        when(companyInsightService.getCompany(any(), any(), any(), any(Boolean.class))).thenReturn(partial);

        try {
            assertTrue(fastService.startAsync());
            QuantFinancialCoverageBackfillStatusVO status = awaitFinishedStatus(fastService);

            assertEquals(12, status.getProcessedCount());
            assertEquals(1, status.getSuccessCount());
            assertEquals(11, status.getFailedCount());
            assertEquals(11, status.getInsufficientMetricCount());
            assertEquals(0, status.getConsecutiveFailureCount());
            assertEquals("COMPLETED_WITH_FAILURES", status.getPhase());
        } finally {
            fastService.shutdown();
        }
    }

    @Test
    void historicalModeMustRefreshCoveredStocksInsteadOfStoppingAtSeventyPercent() throws InterruptedException {
        QuantFinancialCoverageBackfillService fastService = new QuantFinancialCoverageBackfillService() {
            @Override
            void pause(long millis) {
                // No rate-limit wait in this deterministic unit test.
            }
        };
        ReflectionTestUtils.setField(fastService, "securityDao", securityDao);
        ReflectionTestUtils.setField(fastService, "financialMetricDao", financialMetricDao);
        ReflectionTestUtils.setField(fastService, "companyInsightService", companyInsightService);
        List<QuantSecurityEntity> stocks = stocks(2);
        when(securityDao.countListedSecurities("STOCK")).thenReturn(2);
        when(financialMetricDao.countUsableStockSecurities(any(LocalDate.class))).thenReturn(2);
        when(securityDao.selectListedSecurities("STOCK")).thenReturn(stocks);
        when(financialMetricDao.countUsableReportPeriods(anyLong(), any(LocalDate.class))).thenReturn(12);
        when(companyInsightService.getCompany(any(), any(), any(), any(Boolean.class)))
                .thenReturn(JSON.parseObject("{\"sections\":[{\"key\":\"financial\",\"rows\":[{}]}],\"persisted\":true}"));

        try {
            assertTrue(fastService.startHistoricalAsync());
            QuantFinancialCoverageBackfillStatusVO status = awaitFinishedStatus(fastService);

            assertTrue(status.isHistoricalMode());
            assertEquals(2, status.getProcessedCount());
            assertEquals(2, status.getSuccessCount());
            assertEquals(2, status.getCoveredStockCount());
            assertEquals("COMPLETED", status.getPhase());
            verify(companyInsightService, times(2)).getCompany(any(), any(), any(), any(Boolean.class));
        } finally {
            fastService.shutdown();
        }
    }

    @Test
    void reportPeriodModeMustFetchMarketOnceAndPersistOnlyOfficialDisclosureTargets()
            throws InterruptedException {
        LocalDate reportDate = LocalDate.of(2026, 9, 30);
        QuantFinancialMetricBackfillTargetDTO matched = target(1L, "000001", LocalDate.of(2026, 10, 25));
        QuantFinancialMetricBackfillTargetDTO missing = target(2L, "000002", LocalDate.of(2026, 10, 26));
        QuantFinancialMetricBatchDTO batch = new QuantFinancialMetricBatchDTO();
        QuantFinancialMetricBatchDTO.MetricItem item = new QuantFinancialMetricBatchDTO.MetricItem();
        item.setCode("000001");
        item.setReportDate(reportDate);
        item.setRoePct(new BigDecimal("8.50"));
        item.setRevenueGrowthPct(new BigDecimal("12.30"));
        batch.getItems().add(item);
        when(securityDao.countListedSecurities("STOCK")).thenReturn(2);
        when(financialMetricDao.countUsableStockSecurities(any(LocalDate.class))).thenReturn(0, 1);
        when(financialMetricDao.selectReportPeriodBackfillTargets(reportDate))
                .thenReturn(Arrays.asList(matched, missing));
        when(akshareSecurityDataClient.getFinancialMetrics(reportDate, true)).thenReturn(batch);
        when(financialMetricDao.upsertBatch(any())).thenReturn(1);

        assertTrue(service.startReportPeriodAsync(reportDate));
        QuantFinancialCoverageBackfillStatusVO status = awaitFinishedStatus();

        assertTrue(status.isReportPeriodMode());
        assertEquals(reportDate, status.getTargetReportDate());
        assertEquals(2, status.getProcessedCount());
        assertEquals(1, status.getSuccessCount());
        assertEquals(1, status.getFailedCount());
        assertEquals(1, status.getEmptyDataCount());
        assertEquals("COMPLETED_WITH_FAILURES", status.getPhase());
        verify(akshareSecurityDataClient, times(1)).getFinancialMetrics(reportDate, true);
        verify(companyInsightService, never()).getCompany(any(), any(), any(), any(Boolean.class));
        ArgumentCaptor<List<QuantFinancialMetricEntity>> captor = ArgumentCaptor.forClass(List.class);
        verify(financialMetricDao).upsertBatch(captor.capture());
        assertEquals(1, captor.getValue().size());
        assertEquals(matched.getDisclosureDate(), captor.getValue().get(0).getDisclosureDate());
        assertEquals("AKSHARE", captor.getValue().get(0).getProvider());
        verify(financialMetricService).evictAll();
    }

    private QuantFinancialCoverageBackfillStatusVO awaitFinishedStatus() throws InterruptedException {
        return awaitFinishedStatus(service);
    }

    private QuantFinancialCoverageBackfillStatusVO awaitFinishedStatus(
            QuantFinancialCoverageBackfillService target) throws InterruptedException {
        for (int attempt = 0; attempt < 400; attempt++) {
            QuantFinancialCoverageBackfillStatusVO status = target.getStatus();
            if (!status.isRunning()) return status;
            Thread.sleep(10L);
        }
        throw new AssertionError("financial backfill worker did not finish");
    }

    private RuntimeException communicationFailure() {
        return new RuntimeException("database operation failed",
                new SQLNonTransientConnectionException("Communications link failure"));
    }

    private List<QuantSecurityEntity> stocks(int count) {
        List<QuantSecurityEntity> result = new ArrayList<>();
        LongStream.rangeClosed(1, count).forEach(id -> {
            result.add(stock(id, "制造业"));
        });
        return result;
    }

    private QuantSecurityEntity stock(Long id, String industry) {
        QuantSecurityEntity entity = new QuantSecurityEntity();
        entity.setSecurityId(id);
        entity.setSymbol(String.format("%06d.SZ", id));
        entity.setIndustryName(industry);
        return entity;
    }

    private QuantFinancialMetricBackfillTargetDTO target(Long id, String code, LocalDate disclosureDate) {
        QuantFinancialMetricBackfillTargetDTO target = new QuantFinancialMetricBackfillTargetDTO();
        target.setSecurityId(id);
        target.setCode(code);
        target.setSymbol(code + ".SZ");
        target.setSecurityName("测试" + code);
        target.setIndustryName("制造业");
        target.setDisclosureDate(disclosureDate);
        return target;
    }
}
