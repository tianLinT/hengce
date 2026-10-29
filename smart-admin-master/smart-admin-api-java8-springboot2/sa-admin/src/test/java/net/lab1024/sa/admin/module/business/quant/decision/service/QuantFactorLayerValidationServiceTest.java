package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityIndustryHistoryEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityMarketCapSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityIndustryHistoryDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantSecurityStatusHistoryCoverageVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.FactorLayerValidationForm;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class QuantFactorLayerValidationServiceTest {

    private final QuantFactorLayerValidationService service = new QuantFactorLayerValidationService();

    @Test
    void marketCapMustUseRawReliableSnapshotEffectiveNoLaterThanScoreDate() {
        LocalDate scoreDate = LocalDate.of(2025, 6, 1);
        QuantSecurityMarketCapSnapshotEntity valid = marketCap(
                scoreDate, LocalDate.of(2025, 5, 20), "RAW", true, "12000000000");
        Map<LocalDate, QuantSecurityMarketCapSnapshotEntity> rows = new LinkedHashMap<>();
        rows.put(scoreDate, valid);

        assertEquals(valid, service.resolveMarketCap(scoreDate, rows));

        valid.setShareEffectiveDate(scoreDate.plusDays(1));
        assertNull(service.resolveMarketCap(scoreDate, rows));
        valid.setShareEffectiveDate(scoreDate.minusDays(1));
        valid.setPriceBasis("forward");
        assertNull(service.resolveMarketCap(scoreDate, rows));
        valid.setPriceBasis("RAW");
        valid.setReliableFlag(false);
        assertNull(service.resolveMarketCap(scoreDate, rows));
    }

    @Test
    void missingForwardBaselineMessageMustNameCurrentProtocolInsteadOfLegacyVersion() {
        String message = service.currentProtocolBaselineMissingMessage();

        assertTrue(message.contains(QuantFactorLayerValidationService.METHOD_VERSION));
        assertTrue(message.contains("旧协议前向批次只能查看"));
        assertFalse(message.contains("V31验证"));
    }

    @Test
    void zeroWeightTechnicalFactorMustStillEnterValidationSnapshot() {
        QuantDecisionEngine.Metrics metrics = new QuantDecisionEngine.Metrics();
        metrics.getRawFactorScores().put("VOLUME", 11);
        metrics.getRawFactorMaxScores().put("VOLUME", 15);
        Map<String, Integer> scores = new LinkedHashMap<>();
        Map<String, Integer> maximums = new LinkedHashMap<>();

        service.appendIndependentTechnicalScores(metrics, scores, maximums);

        assertEquals(11, scores.get("VOLUME").intValue());
        assertEquals(15, maximums.get("VOLUME").intValue());
    }

    @Test
    void shouldRouteFundamentalModelsToIndependentDiagnosticSegments() {
        assertEquals("FUNDAMENTAL_FINANCIAL",
                service.fundamentalSegmentCode(QuantFundamentalFactorScorer.MODEL_FINANCIAL));
        assertEquals("FUNDAMENTAL_ORDINARY",
                service.fundamentalSegmentCode(QuantFundamentalFactorScorer.MODEL_ORDINARY));
        assertNull(service.fundamentalSegmentCode(null));
        assertNull(service.fundamentalSegmentCode("UNKNOWN"));
    }

    @Test
    void shouldResolveReliableIndustryEffectiveOnScoreDateInsteadOfCurrentIndustry() {
        QuantSecurityEntity security = new QuantSecurityEntity();
        security.setSecurityType("STOCK");
        security.setIndustryName("当前行业");
        QuantSecurityIndustryHistoryEntity oldIndustry = industry(
                "历史行业", LocalDate.of(2024, 1, 1), LocalDate.of(2025, 6, 30), true);
        QuantSecurityIndustryHistoryEntity newIndustry = industry(
                "当前行业", LocalDate.of(2025, 7, 1), null, true);

        assertEquals("历史行业", service.resolveIndustryName(security, LocalDate.of(2025, 3, 1),
                Arrays.asList(oldIndustry, newIndustry)));
        assertEquals("当前行业", service.resolveIndustryName(security, LocalDate.of(2025, 8, 1),
                Arrays.asList(oldIndustry, newIndustry)));
    }

    @Test
    void shouldNotBackfillCurrentIndustryWhenHistoricalEvidenceIsMissingOrUnreliable() {
        QuantSecurityEntity security = new QuantSecurityEntity();
        security.setSecurityType("STOCK");
        security.setIndustryName("当前行业");
        QuantSecurityIndustryHistoryEntity unreliable = industry(
                "疑似行业", LocalDate.of(2024, 1, 1), null, false);

        assertEquals("行业待补齐", service.resolveIndustryName(security, LocalDate.of(2025, 3, 1), null));
        assertEquals("行业待补齐", service.resolveIndustryName(security, LocalDate.of(2025, 3, 1),
                Arrays.asList(unreliable)));
    }

    @Test
    void correlationAuditMustAverageDailyCrossSectionsInsteadOfPoolingDates() {
        Map<LocalDate, List<Map<String, Integer>>> rowsByDate = new LinkedHashMap<>();
        rowsByDate.put(LocalDate.of(2025, 1, 1), correlationRows(0));
        rowsByDate.put(LocalDate.of(2025, 1, 2), correlationRows(100));

        List<FactorLayerValidationResultVO.FactorCorrelationVO> correlations =
                service.buildCorrelationsByDate(rowsByDate);
        FactorLayerValidationResultVO.FactorCorrelationVO trendMomentum = correlations.stream()
                .filter(item -> "TREND".equals(item.getFactorA()) && "MOMENTUM".equals(item.getFactorB()))
                .findFirst().orElseThrow(AssertionError::new);

        assertEquals(0, new java.math.BigDecimal("-1.000").compareTo(
                trendMomentum.getSpearmanCoefficient()));
        assertEquals(6, trendMomentum.getObservationCount());
    }

    @Test
    void sensitivityMustPreloadPerturbedHorizonsAndUseNetSpread() {
        FactorLayerValidationForm form = new FactorLayerValidationForm();
        form.setHoldingDays(10);
        form.setHorizons(Arrays.asList(5, 10, 20));
        form.setSensitivityEnabled(true);
        form.setSensitivityStep(2);

        assertEquals(Arrays.asList(5, 8, 10, 12, 20), service.scoreHorizonDays(form));

        FactorLayerValidationResultVO.FactorLayerItemVO result =
                new FactorLayerValidationResultVO.FactorLayerItemVO();
        result.setSpreadPct(new java.math.BigDecimal("1.20"));
        result.setNetSpreadPct(new java.math.BigDecimal("0.60"));
        assertEquals(0, new java.math.BigDecimal("0.60").compareTo(service.sensitivitySpread(result)));
    }

    @Test
    void forwardHorizonMustFollowMarketCalendarInsteadOfSecurityQuoteCount() {
        List<LocalDate> tradingDates = Arrays.asList(
                LocalDate.of(2026, 8, 3), LocalDate.of(2026, 8, 4), LocalDate.of(2026, 8, 5),
                LocalDate.of(2026, 8, 6), LocalDate.of(2026, 8, 7), LocalDate.of(2026, 8, 10));
        Map<LocalDate, Integer> indexes = new LinkedHashMap<>();
        for (int index = 0; index < tradingDates.size(); index++) indexes.put(tradingDates.get(index), index);

        LocalDate targetDate = service.targetTradingDate(
                tradingDates, indexes, LocalDate.of(2026, 8, 3), 5);
        assertEquals(LocalDate.of(2026, 8, 10), targetDate);

        NavigableMap<LocalDate, java.math.BigDecimal> prices = new TreeMap<>();
        prices.put(LocalDate.of(2026, 8, 3), new java.math.BigDecimal("10"));
        prices.put(LocalDate.of(2026, 8, 5), new java.math.BigDecimal("10.50"));
        prices.put(LocalDate.of(2026, 8, 11), new java.math.BigDecimal("12"));
        assertEquals(0, new java.math.BigDecimal("10.50").compareTo(
                service.closeAtOrBefore(prices, targetDate)));
    }

    @Test
    void validationEndDateMustUseLastAvailableTradingDay() {
        List<LocalDate> tradingDates = Arrays.asList(
                LocalDate.of(2026, 8, 18), LocalDate.of(2026, 8, 19));

        assertEquals(LocalDate.of(2026, 8, 19), service.floorTradingDate(
                tradingDates, LocalDate.of(2026, 8, 22)));
        assertEquals(LocalDate.of(2026, 8, 18), service.floorTradingDate(
                tradingDates, LocalDate.of(2026, 8, 18)));
        assertNull(service.floorTradingDate(tradingDates, LocalDate.of(2026, 8, 17)));
    }

    @Test
    void validationQuoteLoadShouldBatchLargeUniverse() {
        QuantDailyQuoteDao quoteDao = mock(QuantDailyQuoteDao.class);
        QuantDailyQuoteEntity first = quote(1L);
        QuantDailyQuoteEntity last = quote(101L);
        LocalDate start = LocalDate.of(2025, 1, 1);
        LocalDate end = LocalDate.of(2026, 1, 1);
        when(quoteDao.selectBySecurityIdsAndDateRange(anyList(), eq(start), eq(end), eq("forward")))
                .thenReturn(Collections.singletonList(first), Collections.singletonList(last));
        ReflectionTestUtils.setField(service, "quantDailyQuoteDao", quoteDao);
        List<Long> ids = ids(101);

        List<QuantDailyQuoteEntity> result = service.loadValidationQuotes(ids, start, end, "forward");

        assertEquals(2, result.size());
        verify(quoteDao, times(2)).selectBySecurityIdsAndDateRange(anyList(), eq(start), eq(end), eq("forward"));
    }

    @Test
    void validationQuoteLoadShouldDiscardPartialSamplesAfterBatchFailure() {
        QuantDailyQuoteDao quoteDao = mock(QuantDailyQuoteDao.class);
        LocalDate start = LocalDate.of(2025, 1, 1);
        LocalDate end = LocalDate.of(2026, 1, 1);
        when(quoteDao.selectBySecurityIdsAndDateRange(anyList(), eq(start), eq(end), eq("forward")))
                .thenReturn(Collections.singletonList(quote(1L)))
                .thenThrow(new IllegalStateException("second batch unavailable"));
        ReflectionTestUtils.setField(service, "quantDailyQuoteDao", quoteDao);

        QuantFactorLayerValidationService.ValidationQuoteLoadException exception = assertThrows(
                QuantFactorLayerValidationService.ValidationQuoteLoadException.class,
                () -> service.loadValidationQuotes(ids(101), start, end, "forward"));

        assertTrue(exception.getMessage().contains("第2/2批"));
        assertTrue(exception.getMessage().contains("second batch unavailable"));
    }

    @Test
    void industryHistoryLoadShouldBatchAndGroupLargeUniverse() {
        QuantSecurityIndustryHistoryDao historyDao = mock(QuantSecurityIndustryHistoryDao.class);
        LocalDate start = LocalDate.of(2025, 1, 1);
        LocalDate end = LocalDate.of(2026, 1, 1);
        QuantSecurityIndustryHistoryEntity first = industry("行业A", start, null, true);
        first.setSecurityId(1L);
        QuantSecurityIndustryHistoryEntity last = industry("行业B", start, null, true);
        last.setSecurityId(501L);
        when(historyDao.selectEffectiveRange(anyList(), any(), any()))
                .thenReturn(Collections.singletonList(first), Collections.singletonList(last));
        ReflectionTestUtils.setField(service, "industryHistoryDao", historyDao);

        Map<Long, List<QuantSecurityIndustryHistoryEntity>> result =
                service.loadIndustryHistories(ids(501), start, end);

        assertEquals(2, result.size());
        verify(historyDao, times(2)).selectEffectiveRange(anyList(), eq(start), eq(end));
    }

    @Test
    void stockWeightSearchShouldRemainFrozenWhenContinuousCoverageIsBelowNinetyPercent() {
        QuantSecurityStatusHistoryCoverageVO coverage = coverage("89.99", false);

        QuantFactorLayerValidationService.WeightSearchGate gate = service.weightSearchGate(
                true, true, new java.math.BigDecimal("95"),
                "STOCK", "AVAILABLE", new java.math.BigDecimal("99.50"), coverage,
                new java.math.BigDecimal("70"));

        assertFalse(gate.isEnabled());
        assertEquals("FROZEN_HISTORY", gate.getStatus());
        assertTrue(gate.getNote().contains("完整连续覆盖未达到90%"));
        assertTrue(gate.getNote().contains("89.99%"));
    }

    @Test
    void partialContinuousCoverageDiagnosticMustNotUnlockWeightSearch() {
        QuantSecurityStatusHistoryCoverageVO coverage = coverage("95.00", true);

        QuantFactorLayerValidationService.WeightSearchGate gate = service.weightSearchGate(
                true, true, new java.math.BigDecimal("95"),
                "ALL", "AVAILABLE", new java.math.BigDecimal("98.00"), coverage,
                new java.math.BigDecimal("70"));

        assertFalse(gate.isEnabled());
        assertEquals("FROZEN_HISTORY", gate.getStatus());
        assertTrue(gate.getNote().contains("诊断不完整"));
    }

    @Test
    void etfWeightSearchShouldNotDependOnStockContinuousCoverage() {
        QuantFactorLayerValidationService.WeightSearchGate gate = service.weightSearchGate(
                true, true, java.math.BigDecimal.ZERO,
                "ETF", "AVAILABLE", new java.math.BigDecimal("91.00"), null,
                new java.math.BigDecimal("70"));

        assertTrue(gate.isEnabled());
        assertEquals("AVAILABLE", gate.getStatus());
    }

    @Test
    void stockWeightSearchMustRemainFrozenWhenHistoricalFundamentalCoverageIsLow() {
        QuantFactorLayerValidationService.WeightSearchGate gate = service.weightSearchGate(
                true, false, new java.math.BigDecimal("0.44"),
                "STOCK", "AVAILABLE", new java.math.BigDecimal("95.47"),
                coverage("91.47", false), new java.math.BigDecimal("70"));

        assertFalse(gate.isEnabled());
        assertEquals("FROZEN_FINANCIAL", gate.getStatus());
        assertTrue(gate.getNote().contains("历史评分观察基本面覆盖低于70%"));
        assertTrue(gate.getNote().contains("0.44%"));
    }

    @Test
    void continuousCoverageGateShouldAlwaysAuditAtLeastFourYears() {
        FactorLayerValidationForm shortRange = new FactorLayerValidationForm();
        shortRange.setStartDate(LocalDate.of(2025, 1, 1));
        shortRange.setEndDate(LocalDate.of(2026, 8, 19));
        assertEquals(LocalDate.of(2022, 8, 19), service.continuousCoverageStartDate(shortRange));

        FactorLayerValidationForm longRange = new FactorLayerValidationForm();
        longRange.setStartDate(LocalDate.of(2020, 1, 1));
        longRange.setEndDate(LocalDate.of(2026, 8, 19));
        assertEquals(LocalDate.of(2020, 1, 1), service.continuousCoverageStartDate(longRange));
    }

    @Test
    void groupedFactorAuditMustKeepFactorIdentitySeparate() {
        Map<QuantFactorLayerValidationService.GroupKey,
                List<QuantCrossSectionValidationEngine.Point>> groups = new LinkedHashMap<>();
        groups.put(new QuantFactorLayerValidationService.GroupKey(
                "TREND", "趋势", "SECURITY_TYPE", "标的类型", "STOCK", "股票"),
                groupedPoints(true));
        groups.put(new QuantFactorLayerValidationService.GroupKey(
                "VOLUME", "量价", "SECURITY_TYPE", "标的类型", "STOCK", "股票"),
                groupedPoints(false));

        List<FactorLayerValidationResultVO.GroupStabilityVO> result =
                service.buildGroupStabilitiesFromPoints(groups, 5);

        assertEquals(2, result.size());
        assertEquals("TREND", result.get(0).getFactorCode());
        assertEquals("趋势", result.get(0).getFactorName());
        assertTrue(result.get(0).getSpreadPct().signum() > 0);
        assertEquals("VOLUME", result.get(1).getFactorCode());
        assertTrue(result.get(1).getSpreadPct().signum() < 0);
    }

    private List<QuantCrossSectionValidationEngine.Point> groupedPoints(boolean positive) {
        List<QuantCrossSectionValidationEngine.Point> result = new ArrayList<>();
        for (int day = 0; day < 10; day++) {
            LocalDate date = LocalDate.of(2025, 1, 1).plusDays(day);
            for (int score = 1; score <= 10; score++) {
                int direction = positive ? score : 11 - score;
                java.math.BigDecimal relativeReturn = java.math.BigDecimal.valueOf(direction - 5.5D);
                result.add(new QuantCrossSectionValidationEngine.Point(
                        date, (long) (day * 10 + score), "测试行业", true,
                        score, relativeReturn, relativeReturn, relativeReturn, relativeReturn));
            }
        }
        return result;
    }

    private List<Long> ids(int count) {
        List<Long> result = new ArrayList<>();
        for (long id = 1; id <= count; id++) result.add(id);
        return result;
    }

    private QuantSecurityStatusHistoryCoverageVO coverage(String percentage, boolean partialResult) {
        QuantSecurityStatusHistoryCoverageVO result = new QuantSecurityStatusHistoryCoverageVO();
        result.setRequiredStockCount(100);
        result.setCoveredStockCount(new java.math.BigDecimal(percentage).intValue());
        result.setCoveragePct(new java.math.BigDecimal(percentage));
        result.setPartialResult(partialResult);
        return result;
    }

    private QuantDailyQuoteEntity quote(Long securityId) {
        QuantDailyQuoteEntity result = new QuantDailyQuoteEntity();
        result.setSecurityId(securityId);
        result.setTradeDate(LocalDate.of(2025, 6, 1));
        result.setClosePrice(java.math.BigDecimal.TEN);
        return result;
    }

    private List<Map<String, Integer>> correlationRows(int offset) {
        List<Map<String, Integer>> result = new ArrayList<>();
        for (int index = 1; index <= 3; index++) {
            Map<String, Integer> row = new LinkedHashMap<>();
            row.put("TREND", offset + index);
            row.put("MOMENTUM", offset + 4 - index);
            result.add(row);
        }
        return result;
    }

    private QuantSecurityIndustryHistoryEntity industry(String name, LocalDate start,
                                                         LocalDate end, boolean reliable) {
        QuantSecurityIndustryHistoryEntity result = new QuantSecurityIndustryHistoryEntity();
        result.setIndustryName(name);
        result.setEffectiveStartDate(start);
        result.setEffectiveEndDate(end);
        result.setReliableFlag(reliable);
        return result;
    }

    private QuantSecurityMarketCapSnapshotEntity marketCap(
            LocalDate tradeDate, LocalDate shareDate, String priceBasis,
            boolean reliable, String floatMarketValue) {
        QuantSecurityMarketCapSnapshotEntity result = new QuantSecurityMarketCapSnapshotEntity();
        result.setTradeDate(tradeDate);
        result.setShareEffectiveDate(shareDate);
        result.setPriceBasis(priceBasis);
        result.setReliableFlag(reliable);
        result.setFloatMarketValue(new java.math.BigDecimal(floatMarketValue));
        return result;
    }
}
