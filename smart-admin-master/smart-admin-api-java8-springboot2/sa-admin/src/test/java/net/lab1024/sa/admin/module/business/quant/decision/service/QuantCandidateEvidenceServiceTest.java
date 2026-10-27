package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantFactorLayerValidationRunDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorLayerValidationRunEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuantCandidateEvidenceServiceTest {

    @BeforeAll
    static void initializeEntityMetadata() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "candidateEvidenceTest"),
                QuantFactorLayerValidationRunEntity.class);
    }

    @Mock
    private QuantFactorLayerValidationRunDao validationRunDao;
    @InjectMocks
    private QuantCandidateEvidenceService service;

    @Test
    void shouldLoadCurrentProtocolEvidenceForSameStrategyAndSecurityType() {
        when(validationRunDao.selectList(any())).thenReturn(Collections.singletonList(
                run(8L, currentResultJson(true))));

        QuantCandidateEvidenceService.LoadResult result = service.load(17L, "STOCK");

        assertEquals("AVAILABLE", result.getStatus());
        assertEquals(QuantFactorLayerValidationService.METHOD_VERSION, result.getMethodVersion());
        assertNotNull(result.getValidation());

        @SuppressWarnings({"rawtypes", "unchecked"})
        ArgumentCaptor<LambdaQueryWrapper<QuantFactorLayerValidationRunEntity>> wrapperCaptor =
                (ArgumentCaptor) ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(validationRunDao).selectList(wrapperCaptor.capture());
        String sql = wrapperCaptor.getValue().getCustomSqlSegment();
        Map<String, Object> parameters = wrapperCaptor.getValue().getParamNameValuePairs();
        assertTrue(parameters.containsValue(17L));
        assertTrue(parameters.containsValue("STOCK"));
        assertTrue(sql.contains("LIMIT 8"));
    }

    @Test
    void shouldReportOldProtocolAsIncompatible() {
        when(validationRunDao.selectList(any())).thenReturn(Collections.singletonList(
                run(7L, resultJson("CROSS_SECTION_V2", true))));

        QuantCandidateEvidenceService.LoadResult result = service.load(17L, "ETF");

        assertEquals("INCOMPATIBLE", result.getStatus());
        assertEquals("CROSS_SECTION_V2", result.getMethodVersion());
        assertNull(result.getValidation());
        assertTrue(result.getNote().contains(QuantFactorLayerValidationService.METHOD_VERSION));
    }

    @Test
    void shouldSkipBrokenNewestJsonAndLoadOlderCurrentProtocolEvidence() {
        when(validationRunDao.selectList(any())).thenReturn(Arrays.asList(
                run(9L, "{"), run(8L, currentResultJson(true))));

        QuantCandidateEvidenceService.LoadResult result = service.load(17L, "STOCK");

        assertEquals("AVAILABLE", result.getStatus());
        assertNotNull(result.getValidation());
    }

    @Test
    void shouldRejectCurrentProtocolWithoutHorizonResults() {
        when(validationRunDao.selectList(any())).thenReturn(Collections.singletonList(
                run(8L, currentResultJson(false))));

        QuantCandidateEvidenceService.LoadResult result = service.load(17L, "STOCK");

        assertEquals("INVALID", result.getStatus());
        assertEquals(QuantFactorLayerValidationService.METHOD_VERSION, result.getMethodVersion());
        assertNull(result.getValidation());
    }

    @Test
    void shouldRejectFrozenNewestRunWithoutFallingBackToOlderQualifiedEvidence() {
        FactorLayerValidationResultVO frozen = currentResult(true);
        frozen.getWalkForwardValidation().setWeightSearchEnabled(false);
        frozen.getWalkForwardValidation().setConclusion("SEARCH_FROZEN");
        when(validationRunDao.selectList(any())).thenReturn(Arrays.asList(
                run(9L, JSON.toJSONString(frozen)), run(8L, currentResultJson(true))));

        QuantCandidateEvidenceService.LoadResult result = service.load(17L, "STOCK");

        assertEquals("UNQUALIFIED", result.getStatus());
        assertNull(result.getValidation());
        assertTrue(result.getNote().contains("冻结搜索"));
    }

    @Test
    void shouldRejectLegacyStockV10WithoutContinuousCoverageEvidence() {
        FactorLayerValidationResultVO legacy = currentResult(true);
        legacy.setHistoricalContinuousCoverageRequired(null);
        legacy.setHistoricalContinuousCoverageStatus(null);
        legacy.setHistoricalContinuousCoveragePct(null);
        legacy.setHistoricalContinuousCoverageStartDate(null);
        legacy.setHistoricalContinuousCoverageEndDate(null);
        when(validationRunDao.selectList(any())).thenReturn(Collections.singletonList(
                run(9L, JSON.toJSONString(legacy))));

        QuantCandidateEvidenceService.LoadResult result = service.load(17L, "STOCK");

        assertEquals("UNQUALIFIED", result.getStatus());
        assertNull(result.getValidation());
        assertTrue(result.getNote().contains("至少四年"));
        assertTrue(result.getNote().contains("90%"));
    }

    @Test
    void shouldRejectFailedFixedHoldout() {
        FactorLayerValidationResultVO failed = currentResult(true);
        failed.getWalkForwardValidation().getFixedHoldoutValidation().setQualified(false);
        failed.getWalkForwardValidation().getFixedHoldoutValidation().setStatus("FAILED");
        when(validationRunDao.selectList(any())).thenReturn(Collections.singletonList(
                run(9L, JSON.toJSONString(failed))));

        QuantCandidateEvidenceService.LoadResult result = service.load(17L, "ETF");

        assertEquals("UNQUALIFIED", result.getStatus());
        assertTrue(result.getNote().contains("固定留出未通过"));
    }

    @Test
    void shouldRejectEvidenceEndingAfterCandidateCutoff() {
        FactorLayerValidationResultVO future = currentResult(true);
        future.setEndDate(LocalDate.of(2026, 9, 20));
        when(validationRunDao.selectList(any())).thenReturn(Collections.singletonList(
                run(9L, JSON.toJSONString(future))));

        QuantCandidateEvidenceService.LoadResult result = service.load(
                17L, "ETF", LocalDate.of(2026, 9, 19));

        assertEquals("UNQUALIFIED", result.getStatus());
        assertNull(result.getValidation());
        assertTrue(result.getNote().contains("未来数据泄漏"));
    }

    @Test
    void shouldFallbackToOlderEvidenceWhenNewestBatchIsFutureDated() {
        FactorLayerValidationResultVO future = currentResult(true);
        future.setEndDate(LocalDate.of(2026, 9, 20));
        FactorLayerValidationResultVO current = currentResult(true);
        current.setEndDate(LocalDate.of(2026, 9, 19));
        when(validationRunDao.selectList(any())).thenReturn(Arrays.asList(
                run(10L, JSON.toJSONString(future)),
                run(9L, JSON.toJSONString(current))));

        QuantCandidateEvidenceService.LoadResult result = service.load(
                17L, "ETF", LocalDate.of(2026, 9, 19));

        assertEquals("AVAILABLE", result.getStatus());
        assertNotNull(result.getValidation());
        assertEquals(LocalDate.of(2026, 9, 19), result.getValidation().getEndDate());
    }

    @Test
    void shouldUseNewestRunWhenStorageReturnsValidationBatchesOutOfOrder() {
        FactorLayerValidationResultVO older = currentResult(true);
        older.setEndDate(LocalDate.of(2026, 9, 18));
        FactorLayerValidationResultVO newer = currentResult(true);
        newer.setEndDate(LocalDate.of(2026, 9, 19));
        when(validationRunDao.selectList(any())).thenReturn(Arrays.asList(
                run(8L, JSON.toJSONString(older)), run(10L, JSON.toJSONString(newer))));

        QuantCandidateEvidenceService.LoadResult result = service.load(
                17L, "ETF", LocalDate.of(2026, 9, 19));

        assertEquals("AVAILABLE", result.getStatus());
        assertNotNull(result.getValidation());
        assertEquals(LocalDate.of(2026, 9, 19), result.getValidation().getEndDate());
    }

    @Test
    void shouldRejectEvidenceWithoutEndDateWhenCandidateCutoffIsProvided() {
        when(validationRunDao.selectList(any())).thenReturn(Collections.singletonList(
                run(9L, currentResultJson(true))));

        QuantCandidateEvidenceService.LoadResult result = service.load(
                17L, "ETF", LocalDate.of(2026, 9, 19));

        assertEquals("UNQUALIFIED", result.getStatus());
        assertNull(result.getValidation());
        assertTrue(result.getNote().contains("缺少结束日"));
    }

    @Test
    void shouldRejectEvidenceWithReversedDateRange() {
        FactorLayerValidationResultVO malformed = currentResult(true);
        malformed.setStartDate(LocalDate.of(2026, 9, 20));
        malformed.setEndDate(LocalDate.of(2026, 9, 19));
        when(validationRunDao.selectList(any())).thenReturn(Collections.singletonList(
                run(9L, JSON.toJSONString(malformed))));

        QuantCandidateEvidenceService.LoadResult result = service.load(17L, "ETF");

        assertEquals("UNQUALIFIED", result.getStatus());
        assertNull(result.getValidation());
        assertTrue(result.getNote().contains("区间非法"));
    }

    @Test
    void shouldFallbackToOlderEvidenceWhenNewestBatchHasReversedDateRange() {
        FactorLayerValidationResultVO malformed = currentResult(true);
        malformed.setStartDate(LocalDate.of(2026, 9, 20));
        malformed.setEndDate(LocalDate.of(2026, 9, 19));
        FactorLayerValidationResultVO current = currentResult(true);
        current.setStartDate(LocalDate.of(2026, 8, 1));
        current.setEndDate(LocalDate.of(2026, 9, 19));
        when(validationRunDao.selectList(any())).thenReturn(Arrays.asList(
                run(10L, JSON.toJSONString(malformed)),
                run(9L, JSON.toJSONString(current))));

        QuantCandidateEvidenceService.LoadResult result = service.load(
                17L, "ETF", LocalDate.of(2026, 9, 19));

        assertEquals("AVAILABLE", result.getStatus());
        assertNotNull(result.getValidation());
        assertEquals(LocalDate.of(2026, 9, 19), result.getValidation().getEndDate());
    }

    @Test
    void shouldReturnMissingWhenNoMatchingRunExists() {
        when(validationRunDao.selectList(any())).thenReturn(Collections.emptyList());

        QuantCandidateEvidenceService.LoadResult result = service.load(17L, "STOCK");

        assertEquals("MISSING", result.getStatus());
        assertNull(result.getValidation());
    }

    @Test
    void shouldDegradeToErrorWhenEvidenceStorageFails() {
        when(validationRunDao.selectList(any())).thenThrow(new IllegalStateException("database unavailable"));

        QuantCandidateEvidenceService.LoadResult result = service.load(17L, "STOCK");

        assertEquals("ERROR", result.getStatus());
        assertNull(result.getValidation());
        assertTrue(result.getNote().contains("基础口径"));
    }

    private QuantFactorLayerValidationRunEntity run(Long runId, String resultJson) {
        QuantFactorLayerValidationRunEntity run = new QuantFactorLayerValidationRunEntity();
        run.setRunId(runId);
        run.setResultJson(resultJson);
        return run;
    }

    private String currentResultJson(boolean withHorizon) {
        return JSON.toJSONString(currentResult(withHorizon));
    }

    private FactorLayerValidationResultVO currentResult(boolean withHorizon) {
        FactorLayerValidationResultVO result = result(QuantFactorLayerValidationService.METHOD_VERSION, withHorizon);
        result.setSecurityType("STOCK");
        result.setHistoricalContinuousCoverageRequired(true);
        result.setHistoricalContinuousCoverageStatus("AVAILABLE");
        result.setHistoricalContinuousCoveragePartialResult(false);
        result.setHistoricalContinuousCoveragePct(new BigDecimal("90.00"));
        result.setHistoricalContinuousCoverageStartDate(LocalDate.of(2022, 8, 19));
        result.setHistoricalContinuousCoverageEndDate(LocalDate.of(2026, 8, 19));
        FactorLayerValidationResultVO.WalkForwardValidationVO walkForward =
                new FactorLayerValidationResultVO.WalkForwardValidationVO();
        walkForward.setWeightSearchEnabled(true);
        walkForward.setConclusion("READY_FOR_FORWARD");
        FactorLayerValidationResultVO.FixedHoldoutValidationVO holdout =
                new FactorLayerValidationResultVO.FixedHoldoutValidationVO();
        holdout.setDevelopmentStatus("COMPLETED");
        holdout.setDevelopmentQualified(true);
        holdout.setStatus("COMPLETED");
        holdout.setQualified(true);
        walkForward.setFixedHoldoutValidation(holdout);
        result.setWalkForwardValidation(walkForward);
        return result;
    }

    private String resultJson(String methodVersion, boolean withHorizon) {
        return JSON.toJSONString(result(methodVersion, withHorizon));
    }

    private FactorLayerValidationResultVO result(String methodVersion, boolean withHorizon) {
        FactorLayerValidationResultVO result = new FactorLayerValidationResultVO();
        result.setMethodVersion(methodVersion);
        if (withHorizon) {
            FactorLayerValidationResultVO.HorizonValidationVO horizon =
                    new FactorLayerValidationResultVO.HorizonValidationVO();
            horizon.setHoldingDays(5);
            result.getHorizonResults().add(horizon);
        }
        return result;
    }
}
