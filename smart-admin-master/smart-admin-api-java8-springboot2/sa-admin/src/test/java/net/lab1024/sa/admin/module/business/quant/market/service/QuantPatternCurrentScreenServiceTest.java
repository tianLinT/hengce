package net.lab1024.sa.admin.module.business.quant.market.service;

import com.alibaba.fastjson.JSON;
import net.lab1024.sa.admin.module.business.quant.market.config.QuantPatternStrategyConfig;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDataQualityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternCurrentScreenVO;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class QuantPatternCurrentScreenServiceTest {

    @Test
    void qualityRecheckDuringScanDoesNotPublishImmediatelyStaleSnapshot() throws Exception {
        QuantPatternCurrentScreenService service = new QuantPatternCurrentScreenService();
        QuantDataQualityService quality = mock(QuantDataQualityService.class);
        QuantDataQualityDao qualityDao = mock(QuantDataQualityDao.class);
        QuantPatternStrategyVersionService versions = mock(QuantPatternStrategyVersionService.class);
        QuantSecurityDao securities = mock(QuantSecurityDao.class);
        QuantDailyQuoteDao quotes = mock(QuantDailyQuoteDao.class);
        ReflectionTestUtils.setField(service, "dataQualityService", quality);
        ReflectionTestUtils.setField(service, "dataQualityDao", qualityDao);
        ReflectionTestUtils.setField(service, "patternStrategyVersionService", versions);
        ReflectionTestUtils.setField(service, "securityDao", securities);
        ReflectionTestUtils.setField(service, "dailyQuoteDao", quotes);
        LocalDate cutoff = LocalDate.of(2026, 12, 7);
        LocalDateTime checked = LocalDateTime.of(2026, 12, 7, 18, 0);
        when(quality.latestCompletedTradingDate()).thenReturn(cutoff);
        when(qualityDao.selectLatestListedStockCheckTime()).thenReturn(checked, checked.plusMinutes(1));
        when(versions.effectiveConfig()).thenReturn(new QuantPatternStrategyConfig());
        QuantSecurityEntity security = new QuantSecurityEntity();
        security.setSecurityId(1L);
        security.setSymbol("600000.SH");
        when(securities.selectBacktestUniverse("STOCK")).thenReturn(Collections.singletonList(security));
        when(securities.countListedSecurities("STOCK")).thenReturn(1);
        ArrayList<QuantDailyQuoteEntity> bars = new ArrayList<>();
        for (int i = 0; i < 120; i++) {
            QuantDailyQuoteEntity bar = new QuantDailyQuoteEntity();
            bar.setTradeDate(cutoff.minusDays(i));
            bar.setOpenPrice(BigDecimal.ONE);
            bar.setHighPrice(BigDecimal.ONE);
            bar.setLowPrice(BigDecimal.ONE);
            bar.setClosePrice(BigDecimal.ONE);
            bars.add(bar);
        }
        when(quotes.selectRecentKlinesThroughDate(eq(1L), eq("forward"), eq(cutoff), eq(600)))
                .thenReturn(bars);
        ReflectionTestUtils.setField(service, "publishedDate", cutoff.minusDays(1));
        ReflectionTestUtils.setField(service, "publishedConfigChecksum", "previous");
        ReflectionTestUtils.setField(service, "published", Collections.singletonList(row(2L, "DOUBLE_BOTTOM", "CONFIRMED")));
        try {
            service.start(false);
            QuantPatternCurrentScreenVO result = service.query(null, null, null, null, null, null, 1, 20);
            for (int attempt = 0; attempt < 100 && "RUNNING".equals(result.getStatus()); attempt++) {
                Thread.sleep(10);
                result = service.query(null, null, null, null, null, null, 1, 20);
            }
            assertEquals("FAILED", result.getStatus());
            assertTrue(result.getMessage().contains("扫描期间"));
            assertEquals(cutoff.minusDays(1), result.getSnapshotDate());
            assertEquals(1, result.getRows().size());
            assertFalse(result.getSnapshotCurrent());
        } finally {
            service.stop();
        }
    }

    @Test
    void duplicateKlineIsExcludedButValidNoPatternStillPublishesEmptySnapshot() throws Exception {
        QuantPatternCurrentScreenService service = new QuantPatternCurrentScreenService();
        QuantDataQualityService quality = mock(QuantDataQualityService.class);
        QuantDataQualityDao qualityDao = mock(QuantDataQualityDao.class);
        QuantPatternStrategyVersionService versions = mock(QuantPatternStrategyVersionService.class);
        QuantSecurityDao securities = mock(QuantSecurityDao.class);
        QuantDailyQuoteDao quotes = mock(QuantDailyQuoteDao.class);
        ReflectionTestUtils.setField(service, "dataQualityService", quality);
        ReflectionTestUtils.setField(service, "dataQualityDao", qualityDao);
        ReflectionTestUtils.setField(service, "patternStrategyVersionService", versions);
        ReflectionTestUtils.setField(service, "securityDao", securities);
        ReflectionTestUtils.setField(service, "dailyQuoteDao", quotes);
        LocalDate cutoff = LocalDate.of(2026, 12, 7);
        when(quality.latestCompletedTradingDate()).thenReturn(cutoff);
        when(qualityDao.selectLatestListedStockCheckTime()).thenReturn(LocalDateTime.of(2026, 12, 7, 18, 0));
        when(versions.effectiveConfig()).thenReturn(new QuantPatternStrategyConfig());
        QuantSecurityEntity security = new QuantSecurityEntity();
        security.setSecurityId(1L);
        security.setSymbol("600000.SH");
        QuantSecurityEntity validSecurity = new QuantSecurityEntity();
        validSecurity.setSecurityId(2L);
        validSecurity.setSymbol("600001.SH");
        when(securities.selectBacktestUniverse("STOCK")).thenReturn(Arrays.asList(security, validSecurity));
        when(securities.countListedSecurities("STOCK")).thenReturn(2);
        ArrayList<QuantDailyQuoteEntity> descending = new ArrayList<>();
        ArrayList<QuantDailyQuoteEntity> validDescending = new ArrayList<>();
        for (int i = 0; i < 120; i++) {
            QuantDailyQuoteEntity bar = new QuantDailyQuoteEntity();
            bar.setTradeDate(cutoff.minusDays(i == 1 ? 0 : i));
            bar.setOpenPrice(BigDecimal.ONE);
            bar.setHighPrice(BigDecimal.ONE);
            bar.setLowPrice(BigDecimal.ONE);
            bar.setClosePrice(BigDecimal.ONE);
            descending.add(bar);
            QuantDailyQuoteEntity validBar = new QuantDailyQuoteEntity();
            validBar.setTradeDate(cutoff.minusDays(i));
            validBar.setOpenPrice(BigDecimal.ONE);
            validBar.setHighPrice(BigDecimal.ONE);
            validBar.setLowPrice(BigDecimal.ONE);
            validBar.setClosePrice(BigDecimal.ONE);
            validDescending.add(validBar);
        }
        when(quotes.selectRecentKlinesThroughDate(eq(1L), eq("forward"), eq(cutoff), eq(600)))
                .thenReturn(descending);
        when(quotes.selectRecentKlinesThroughDate(eq(2L), eq("forward"), eq(cutoff), eq(600)))
                .thenReturn(validDescending);
        try {
            service.start(false);
            QuantPatternCurrentScreenVO result = service.query(null, null, null, null, null, null, 1, 20);
            for (int attempt = 0; attempt < 100 && "RUNNING".equals(result.getStatus()); attempt++) {
                Thread.sleep(10);
                result = service.query(null, null, null, null, null, null, 1, 20);
            }
            assertEquals("COMPLETED_PARTIAL", result.getStatus());
            assertEquals(1, result.getFailedSecurityCount());
            assertEquals(1, result.getNoPatternSecurityCount());
            assertEquals(0, result.getMatchedSecurityCount());
            assertTrue(result.getRecentFailures().get(0).contains("重复"));
            assertTrue(result.getSnapshotAvailable());
        } finally {
            service.stop();
        }
    }

    @Test
    void directKlineCorrectionBlocksOpeningOldSnapshotDetail() {
        QuantPatternCurrentScreenService service = new QuantPatternCurrentScreenService();
        QuantDataQualityService quality = mock(QuantDataQualityService.class);
        QuantDataQualityDao qualityDao = mock(QuantDataQualityDao.class);
        QuantPatternStrategyVersionService versions = mock(QuantPatternStrategyVersionService.class);
        QuantDailyQuoteDao quotes = mock(QuantDailyQuoteDao.class);
        ReflectionTestUtils.setField(service, "dataQualityService", quality);
        ReflectionTestUtils.setField(service, "dataQualityDao", qualityDao);
        ReflectionTestUtils.setField(service, "patternStrategyVersionService", versions);
        ReflectionTestUtils.setField(service, "dailyQuoteDao", quotes);
        LocalDate cutoff = LocalDate.of(2026, 12, 7);
        LocalDateTime checked = LocalDateTime.of(2026, 12, 7, 18, 0);
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        String configChecksum = ReflectionTestUtils.invokeMethod(service, "sha256", JSON.toJSONString(config));
        when(quality.latestCompletedTradingDate()).thenReturn(cutoff);
        when(qualityDao.selectLatestListedStockCheckTime()).thenReturn(checked);
        when(versions.effectiveConfig()).thenReturn(config);
        ArrayList<QuantDailyQuoteEntity> bars = new ArrayList<>();
        for (int i = 119; i >= 0; i--) {
            QuantDailyQuoteEntity bar = new QuantDailyQuoteEntity();
            bar.setTradeDate(cutoff.minusDays(i));
            bar.setClosePrice(BigDecimal.ONE);
            bars.add(bar);
        }
        String barChecksum = ReflectionTestUtils.invokeMethod(service, "sha256", JSON.toJSONString(bars));
        when(quotes.selectRecentKlinesThroughDate(eq(1L), eq("forward"), eq(cutoff), eq(600)))
                .thenAnswer(invocation -> {
                    ArrayList<QuantDailyQuoteEntity> descending = new ArrayList<>(bars);
                    Collections.reverse(descending);
                    return descending;
                });
        QuantPatternCurrentScreenVO state = (QuantPatternCurrentScreenVO) ReflectionTestUtils.getField(service, "state");
        state.setStatus("COMPLETED");
        state.setDataCutoffDate(cutoff);
        state.setConfigChecksum(configChecksum);
        ReflectionTestUtils.setField(service, "publishedDate", cutoff);
        ReflectionTestUtils.setField(service, "publishedQualityCheckTime", checked);
        ReflectionTestUtils.setField(service, "publishedConfigChecksum", configChecksum);
        ReflectionTestUtils.setField(service, "publishedBarChecksums", Collections.singletonMap(1L, barChecksum));
        try {
            assertTrue(service.verifyCurrentRow(1L).getOk());
            bars.get(bars.size() - 1).setClosePrice(BigDecimal.valueOf(2));
            assertFalse(service.verifyCurrentRow(1L).getOk());
        } finally {
            service.stop();
        }
    }

    @Test
    void sameDayQualityRecheckInvalidatesPublishedSnapshot() {
        QuantPatternCurrentScreenService service = new QuantPatternCurrentScreenService();
        QuantDataQualityService quality = mock(QuantDataQualityService.class);
        QuantDataQualityDao qualityDao = mock(QuantDataQualityDao.class);
        QuantPatternStrategyVersionService versions = mock(QuantPatternStrategyVersionService.class);
        ReflectionTestUtils.setField(service, "dataQualityService", quality);
        ReflectionTestUtils.setField(service, "dataQualityDao", qualityDao);
        ReflectionTestUtils.setField(service, "patternStrategyVersionService", versions);
        LocalDate cutoff = LocalDate.of(2026, 12, 7);
        LocalDateTime checked = LocalDateTime.of(2026, 12, 7, 18, 0);
        QuantPatternStrategyConfig config = new QuantPatternStrategyConfig();
        String checksum = ReflectionTestUtils.invokeMethod(service, "sha256", JSON.toJSONString(config));
        when(quality.latestCompletedTradingDate()).thenReturn(cutoff);
        when(qualityDao.selectLatestListedStockCheckTime()).thenReturn(checked);
        when(versions.effectiveConfig()).thenReturn(config);
        QuantPatternCurrentScreenVO state = (QuantPatternCurrentScreenVO) ReflectionTestUtils.getField(service, "state");
        state.setStatus("COMPLETED");
        state.setDataCutoffDate(cutoff);
        state.setConfigChecksum(checksum);
        ReflectionTestUtils.setField(service, "publishedDate", cutoff);
        ReflectionTestUtils.setField(service, "publishedQualityCheckTime", checked);
        ReflectionTestUtils.setField(service, "publishedConfigChecksum", checksum);
        try {
            assertTrue(service.query(null, null, null, null, null, null, 1, 20).getSnapshotCurrent());
            when(qualityDao.selectLatestListedStockCheckTime()).thenReturn(checked.plusMinutes(1));
            assertFalse(service.query(null, null, null, null, null, null, 1, 20).getSnapshotCurrent());
        } finally {
            service.stop();
        }
    }

    @Test
    void cancelledScanCannotPublishLateResults() throws Exception {
        QuantPatternCurrentScreenService service = new QuantPatternCurrentScreenService();
        QuantDataQualityService quality = mock(QuantDataQualityService.class);
        QuantPatternStrategyVersionService versions = mock(QuantPatternStrategyVersionService.class);
        QuantSecurityDao securities = mock(QuantSecurityDao.class);
        QuantDataQualityDao qualityDao = mock(QuantDataQualityDao.class);
        ReflectionTestUtils.setField(service, "dataQualityService", quality);
        ReflectionTestUtils.setField(service, "dataQualityDao", qualityDao);
        ReflectionTestUtils.setField(service, "patternStrategyVersionService", versions);
        ReflectionTestUtils.setField(service, "securityDao", securities);
        when(quality.latestCompletedTradingDate()).thenReturn(LocalDate.of(2026, 12, 7));
        when(qualityDao.selectLatestListedStockCheckTime()).thenReturn(LocalDateTime.of(2026, 12, 7, 18, 0));
        when(versions.effectiveConfig()).thenReturn(new QuantPatternStrategyConfig());
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(securities.selectBacktestUniverse("STOCK")).thenAnswer(invocation -> {
            entered.countDown();
            try { release.await(1, TimeUnit.SECONDS); }
            catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
            return Collections.emptyList();
        });
        try {
            service.start(false);
            assertTrue(entered.await(1, TimeUnit.SECONDS));
            QuantPatternCurrentScreenVO cancelled = service.cancel().getData();
            assertEquals("CANCELLED", cancelled.getStatus());
            assertFalse(cancelled.getSnapshotAvailable());
            release.countDown();
            Thread.sleep(30);
            assertEquals("CANCELLED", service.query(null, null, null, null, null, null, 1, 20).getStatus());
        } finally {
            release.countDown();
            service.stop();
        }
    }

    @Test
    void allStaleKlinesFailClosedAndPreservePreviousSnapshot() throws Exception {
        QuantPatternCurrentScreenService service = new QuantPatternCurrentScreenService();
        QuantDataQualityService quality = mock(QuantDataQualityService.class);
        QuantPatternStrategyVersionService versions = mock(QuantPatternStrategyVersionService.class);
        QuantSecurityDao securities = mock(QuantSecurityDao.class);
        QuantDailyQuoteDao quotes = mock(QuantDailyQuoteDao.class);
        QuantDataQualityDao qualityDao = mock(QuantDataQualityDao.class);
        ReflectionTestUtils.setField(service, "dataQualityService", quality);
        ReflectionTestUtils.setField(service, "dataQualityDao", qualityDao);
        ReflectionTestUtils.setField(service, "patternStrategyVersionService", versions);
        ReflectionTestUtils.setField(service, "securityDao", securities);
        ReflectionTestUtils.setField(service, "dailyQuoteDao", quotes);
        LocalDate cutoff = LocalDate.of(2026, 12, 7);
        when(quality.latestCompletedTradingDate()).thenReturn(cutoff);
        when(qualityDao.selectLatestListedStockCheckTime()).thenReturn(LocalDateTime.of(2026, 12, 7, 18, 0));
        when(versions.effectiveConfig()).thenReturn(new QuantPatternStrategyConfig());
        QuantSecurityEntity security = new QuantSecurityEntity();
        security.setSecurityId(1L);
        security.setSymbol("600000.SH");
        when(securities.selectBacktestUniverse("STOCK")).thenReturn(Collections.singletonList(security));
        when(securities.countListedSecurities("STOCK")).thenReturn(2);
        ArrayList<QuantDailyQuoteEntity> bars = new ArrayList<>();
        for (int i = 0; i < 120; i++) {
            QuantDailyQuoteEntity bar = new QuantDailyQuoteEntity();
            bar.setTradeDate(cutoff.minusDays(i + 1));
            bars.add(bar);
        }
        when(quotes.selectRecentKlinesThroughDate(eq(1L), eq("forward"), eq(cutoff), eq(600))).thenReturn(bars);
        ReflectionTestUtils.setField(service, "publishedDate", cutoff.minusDays(1));
        ReflectionTestUtils.setField(service, "publishedConfigChecksum", "previous");
        ReflectionTestUtils.setField(service, "published", Collections.singletonList(row(2L, "DOUBLE_BOTTOM", "CONFIRMED")));
        try {
            service.start(false);
            QuantPatternCurrentScreenVO result = service.query(null, null, null, null, null, null, 1, 20);
            for (int attempt = 0; attempt < 100 && "RUNNING".equals(result.getStatus()); attempt++) {
                Thread.sleep(10);
                result = service.query(null, null, null, null, null, null, 1, 20);
            }
            assertEquals("FAILED", result.getStatus());
            assertEquals(1, result.getStaleSecurityCount());
            assertEquals("50.00", result.getQualityEligiblePct().toPlainString());
            assertEquals(0, result.getMatchedSecurityCount());
            assertTrue(result.getSnapshotAvailable());
            assertEquals(cutoff.minusDays(1), result.getSnapshotDate());
            assertEquals(1, result.getRows().size());
            assertFalse(result.getSnapshotCurrent());
            assertTrue(result.getMessage().contains("未发布空快照"));
            when(quality.latestCompletedTradingDate()).thenReturn(cutoff.plusDays(1));
            assertFalse(service.query(null, null, null, null, null, null, 1, 20).getSnapshotCurrent());
        } finally {
            service.stop();
        }
    }

    @Test
    void defaultQueryExcludesFormingAndInvalidatedPatterns() {
        QuantPatternCurrentScreenService service = new QuantPatternCurrentScreenService();
        QuantPatternCurrentScreenVO state = (QuantPatternCurrentScreenVO) ReflectionTestUtils.getField(service, "state");
        state.setStatus("COMPLETED");
        state.setDataCutoffDate(LocalDate.of(2026, 12, 7));
        state.setConfigChecksum("same");
        ReflectionTestUtils.setField(service, "publishedDate", state.getDataCutoffDate());
        ReflectionTestUtils.setField(service, "publishedConfigChecksum", "same");
        ReflectionTestUtils.setField(service, "published", Arrays.asList(
                row(1L, "DOUBLE_BOTTOM", "CONFIRMED"), row(2L, "TRIPLE_TOP", "FORMING"),
                row(3L, "DOUBLE_TOP", "INVALIDATED")));
        try {
            assertEquals(1, service.query(null, null, null, null, null, null, 1, 20).getTotalRows());
            assertEquals(1, service.query("TRIPLE_TOP", null, "FORMING_OR_PENDING", null, null, null, 1, 20).getTotalRows());
            assertEquals(1, service.query(null, "BEARISH", "INVALID_OR_EXPIRED", null, null, null, 1, 20).getTotalRows());
            assertEquals(3, service.query(null, null, "ALL", null, null, null, 1, 20).getTotalRows());
            assertEquals(1, service.query(null, null, "ALL", "STAR", LocalDate.of(2026, 11, 1),
                    LocalDate.of(2026, 11, 30), 1, 20).getTotalRows());
            assertFalse(service.query(null, null, "ALL", null, null, null, 2, 2).getRows().isEmpty());
            QuantPatternCurrentScreenVO lastPage = service.query(null, null, "ALL", null, null, null, 99, 2);
            assertEquals(2, lastPage.getPage());
            assertEquals(1, lastPage.getRows().size());
            QuantPatternCurrentScreenVO empty = service.query("HEAD_AND_SHOULDERS", null, "ALL", null,
                    null, null, 99, 2);
            assertEquals(1, empty.getPage());
            assertTrue(empty.getRows().isEmpty());
        } finally {
            service.stop();
        }
    }

    @Test
    void completedTargetsDoNotAppearAsInvalidOrActivePatterns() {
        QuantPatternCurrentScreenService service = new QuantPatternCurrentScreenService();
        ReflectionTestUtils.setField(service, "published", Arrays.asList(
                row(1L, "DOUBLE_BOTTOM", "TARGET_REACHED"),
                row(2L, "TRIPLE_TOP", "TARGET_OVERSHOT"),
                row(3L, "DOUBLE_TOP", "EXHAUSTED"),
                row(4L, "DOUBLE_TOP", "STALE")));
        try {
            assertEquals(3, service.query(null, null, "TARGET_COMPLETED", null, null, null, 1, 20).getTotalRows());
            assertEquals(1, service.query(null, null, "INVALID_OR_EXPIRED", null, null, null, 1, 20).getTotalRows());
            assertEquals(0, service.query(null, null, "CONFIRMED", null, null, null, 1, 20).getTotalRows());
        } finally {
            service.stop();
        }
    }

    private QuantPatternCurrentScreenVO.Row row(Long id, String type, String phase) {
        QuantPatternCurrentScreenVO.Row row = new QuantPatternCurrentScreenVO.Row();
        row.setSecurityId(id);
        row.setPatternType(type);
        row.setPatternName(type);
        row.setPhase(phase);
        row.setDirection(id == 1L ? "BULLISH" : "BEARISH");
        row.setStyleTag(id == 2L ? "STAR" : "MAIN_BOARD");
        row.setConfirmationDate(LocalDate.of(2026, id == 2L ? 11 : 12, 7));
        return row;
    }
}
