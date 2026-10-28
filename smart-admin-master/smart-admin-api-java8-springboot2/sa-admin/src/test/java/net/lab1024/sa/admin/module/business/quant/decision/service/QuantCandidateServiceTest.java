package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.analysis.client.EastmoneyAnalysisClient;
import net.lab1024.sa.admin.module.business.quant.analysis.service.QuantFundFlowService;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantCandidateDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.dto.CandidateQuoteRowDTO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.CandidateQueryForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.CandidatePoolVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantCandidateVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.RealtimeQuoteVO;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantDataQualityService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantMarketService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantSecurityStatusHistoryService;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.vo.QuantRiskGateResult;
import net.lab1024.sa.admin.module.business.quant.monitor.service.QuantRiskGateService;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;

@ExtendWith(MockitoExtension.class)
class QuantCandidateServiceTest {

    @Mock
    private QuantCandidateDao quantCandidateDao;
    @Mock
    private QuantFundFlowService quantFundFlowService;
    @Mock
    private EastmoneyAnalysisClient eastmoneyAnalysisClient;
    @Mock
    private QuantDataQualityService quantDataQualityService;
    @Mock
    private QuantMarketService quantMarketService;
    @Spy
    private QuantSecurityStatusHistoryService securityStatusHistoryService = new QuantSecurityStatusHistoryService();
    @Mock
    private QuantFactorConfigService quantFactorConfigService;
    @Spy
    private QuantDecisionEngine quantDecisionEngine = new QuantDecisionEngine();
    @InjectMocks
    private QuantCandidateService service;

    @BeforeEach
    void setUpFactorConfig() {
        lenient().when(quantFactorConfigService.getConfig()).thenReturn(defaultConfig());
        ReflectionTestUtils.setField(quantDecisionEngine, "factorConfigService", quantFactorConfigService);
    }

    @Test
    void shouldBuildCandidateFromCompleteLocalDailyQuotes() {
        mockCandidateRows(uptrendRows(80));
        when(quantFundFlowService.topInflowSectors(8)).thenReturn(Collections.emptyList());
        CandidateQueryForm form = new CandidateQueryForm();
        form.setMinAverageAmount(BigDecimal.ZERO);
        form.setMinScore(70);

        ResponseDTO<CandidatePoolVO> response = service.scan(form);
        CandidatePoolVO result = response.getData();

        assertEquals(1, result.getScannedCount());
        assertEquals(1, result.getQualifiedCount());
        assertEquals("600000.SH", result.getCandidates().get(0).getSymbol());
        assertTrue(result.getCandidates().get(0).getTotalScore() >= 70);
        assertEquals(64, result.getCandidates().get(0).getFactorConfigFingerprint().length());
        assertEquals("未匹配强流入板块", result.getCandidates().get(0).getCapitalFlowStatus());
        assertEquals(1, result.getLocalDataSecurityCount());
        assertEquals("MISSING", result.getMultiHorizonEvidenceStatus());
        assertTrue(result.getMultiHorizonEvidenceNote().contains("不可用"));
        assertTrue(result.getDiagnostics().stream().anyMatch(item -> item.contains("最高综合评分")));
        verify(quantFactorConfigService, times(1)).getConfig();
    }

    @Test
    void shouldReturnDiagnosticsWhenNoCandidateMatchesScore() {
        mockCandidateRows(uptrendRows(80));
        when(quantFundFlowService.topInflowSectors(8)).thenReturn(Collections.emptyList());
        CandidateQueryForm form = new CandidateQueryForm();
        form.setMinAverageAmount(BigDecimal.ZERO);
        form.setMinScore(95);

        ResponseDTO<CandidatePoolVO> response = service.scan(form);
        CandidatePoolVO result = response.getData();

        assertEquals(1, result.getScannedCount());
        assertEquals(0, result.getQualifiedCount());
        assertEquals(1, result.getBelowScoreCount());
        assertTrue(result.getHighestScore() < 95);
        assertTrue(result.getDiagnostics().stream().anyMatch(item -> item.contains("低于最低评分95分")));
    }

    @Test
    void systemCloseScanMustUseSystemOwnerWithoutHttpLoginContext() {
        mockCandidateRows(uptrendRows(80));
        when(quantFundFlowService.topInflowSectors(8)).thenReturn(Collections.emptyList());
        QuantRiskGateService riskGateService = mock(QuantRiskGateService.class);
        QuantRiskGateService.EvaluationSnapshot snapshot = new QuantRiskGateService.EvaluationSnapshot();
        snapshot.setResult(new QuantRiskGateResult());
        when(riskGateService.evaluate(eq(0L), eq("FACTOR_VERSION"), isNull(), eq(false))).thenReturn(snapshot);
        ReflectionTestUtils.setField(service, "riskGateService", riskGateService);

        CandidatePoolVO result = service.scanForSystem(new CandidateQueryForm()).getData();

        assertEquals(1, result.getScannedCount());
        verify(riskGateService).evaluate(eq(0L), eq("FACTOR_VERSION"), isNull(), eq(false));
        verify(riskGateService, never()).evaluateCurrent(any(), any());
    }

    @Test
    void shouldExcludeStockListedForLessThanSixtyCalendarDays() {
        List<CandidateQuoteRowDTO> rows = uptrendRows(80);
        LocalDate cutoffDate = rows.get(rows.size() - 1).getTradeDate();
        rows.forEach(item -> item.setListingDate(cutoffDate.minusDays(30)));
        mockCandidateRows(rows);
        when(quantFundFlowService.topInflowSectors(8)).thenReturn(Collections.emptyList());

        CandidatePoolVO result = service.scan(new CandidateQueryForm()).getData();

        assertEquals(0, result.getQualifiedCount());
        assertEquals(1, result.getNewStockExcludedCount());
        assertTrue(result.getDiagnostics().stream().anyMatch(item -> item.contains("上市不足60个自然日")));
    }

    @Test
    void shouldUsePrefixRuleForStNameInsteadOfAnyEmbeddedLetters() {
        List<CandidateQuoteRowDTO> rows = uptrendRows(80);
        rows.forEach(item -> item.setSecurityName("BEST科技"));
        mockCandidateRows(rows);
        when(quantFundFlowService.topInflowSectors(8)).thenReturn(Collections.emptyList());

        CandidatePoolVO result = service.scan(new CandidateQueryForm()).getData();

        assertEquals(1, result.getQualifiedCount());
        assertEquals(0, result.getExcludedNameCount());
    }

    @Test
    void unqualifiedEvidenceMustKeepCandidatesObserveOnlyAndSkipFormalSnapshot() {
        List<CandidateQuoteRowDTO> rows = uptrendRows(80);
        mockCandidateRows(rows);
        when(quantFundFlowService.topInflowSectors(8)).thenReturn(Collections.emptyList());
        QuantCandidateEvidenceService evidenceService = mock(QuantCandidateEvidenceService.class);
        QuantCandidateRankSnapshotService snapshotService = mock(QuantCandidateRankSnapshotService.class);
        FactorLayerValidationResultVO validation = new FactorLayerValidationResultVO();
        validation.setMethodVersion(QuantFactorLayerValidationService.METHOD_VERSION);
        when(evidenceService.load(any(), eq("STOCK"), any(LocalDate.class))).thenReturn(
                QuantCandidateEvidenceService.LoadResult.unqualified(validation, "固定留出未通过"));
        when(snapshotService.load(any(), any(), eq("STOCK"), any(LocalDate.class), anyList()))
                .thenReturn(new QuantCandidateRankSnapshotService.HistoryResult(Collections.emptyMap(), true));
        ReflectionTestUtils.setField(service, "candidateEvidenceService", evidenceService);
        ReflectionTestUtils.setField(service, "candidateRankSnapshotService", snapshotService);

        CandidatePoolVO result = service.scan(new CandidateQueryForm()).getData();

        assertEquals("UNQUALIFIED", result.getMultiHorizonEvidenceStatus());
        assertFalse(result.getBuyAllowed());
        assertTrue(result.getBuyBlockReason().contains("固定留出未通过"));
        assertEquals("仅观察", result.getCandidates().get(0).getCandidateLevel());
        assertEquals("EVIDENCE_BLOCKED", result.getCandidates().get(0).getRecommendationActionStatus());
        assertEquals("证据不足", result.getCandidates().get(0).getRecommendationActionLabel());
        assertTrue(result.getCandidates().get(0).getRecommendationSummary().contains("固定留出未通过"));
        assertEquals(0, result.getResearchReadyCount());
        assertEquals(0, result.getWatchWaitCount());
        assertEquals(1, result.getEvidenceBlockedCount());
        assertEquals(0, result.getActionableCount());
        assertTrue(result.getRecommendationActionNote().contains("暂不应解释为新增买入候选"));
        assertTrue(result.getTopWatchPoints().stream().anyMatch(item -> item.contains("固定留出未通过")));
        assertTrue(result.getCandidates().get(0).getRecommendationNextSteps().stream()
                .anyMatch(item -> item.contains("T+5") && item.contains("T+20")));
        assertEquals("证据不足", result.getCandidates().get(0).getManualReviewReadinessLabel());
        assertTrue(result.getCandidates().get(0).getManualReviewReadinessScore() <= 35);
        assertEquals(result.getCandidates().get(0).getRawRecommendationScore(),
                result.getCandidates().get(0).getRecommendationScore());
        assertEquals(BigDecimal.ZERO.setScale(2), result.getCandidates().get(0).getTurnoverPenalty());
        verify(snapshotService, never()).save(any(), any(), any(), any(), any(), anyList(), anyList());
    }

    @Test
    void onlyHighConfidenceStableCandidateCanBeResearchReady() {
        QuantCandidateVO candidate = new QuantCandidateVO();
        candidate.setConfidenceLevel("MEDIUM");
        candidate.setStabilityStatus("STABLE");
        assertFalse(QuantCandidateService.eligibleForResearchReady(candidate));

        candidate.setConfidenceLevel("HIGH");
        assertTrue(QuantCandidateService.eligibleForResearchReady(candidate));

        candidate.setStabilityStatus("RANK_JUMP");
        assertFalse(QuantCandidateService.eligibleForResearchReady(candidate));
    }

    @Test
    void championChallengerRelationShouldExposeConsensusAndDivergence() {
        QuantCandidateVO candidate = new QuantCandidateVO();
        candidate.setRecommendationActionStatus("RESEARCH_READY");
        candidate.setChallengerPredictionPct(new BigDecimal("1.2000"));
        candidate.setChallengerDirection("POSITIVE");
        assertEquals("CONSENSUS_POSITIVE", QuantCandidateService.championChallengerRelation(candidate));

        candidate.setChallengerDirection("NEGATIVE");
        assertEquals("DIVERGED", QuantCandidateService.championChallengerRelation(candidate));

        candidate.setRecommendationActionStatus("RISK_BLOCKED");
        assertEquals("CONSENSUS_CAUTION", QuantCandidateService.championChallengerRelation(candidate));

        candidate.setChallengerPredictionPct(null);
        assertEquals("UNAVAILABLE", QuantCandidateService.championChallengerRelation(candidate));
    }

    @Test
    void shouldReScoreCloseCandidatesWithRealtimeQuoteDuringTradingSession() {
        List<CandidateQuoteRowDTO> rows = uptrendRows(80);
        mockCandidateRows(rows);
        when(quantFundFlowService.topInflowSectors(8)).thenReturn(Collections.emptyList());
        ZoneId zone = ZoneId.of("Asia/Shanghai");
        ReflectionTestUtils.setField(service, "clock",
                Clock.fixed(Instant.parse("2026-05-29T02:00:00Z"), zone));

        QuantSecurityEntity security = new QuantSecurityEntity();
        security.setSecurityId(1L);
        security.setSymbol("600000.SH");
        security.setSecurityName("测试银行");
        security.setSecurityType("STOCK");
        when(quantMarketService.getSecurities(anyList())).thenReturn(Collections.singletonList(security));

        RealtimeQuoteVO realtime = new RealtimeQuoteVO();
        realtime.setSecurityId(1L);
        realtime.setSymbol("600000.SH");
        realtime.setLastPrice(rows.get(rows.size() - 1).getClosePrice().add(new BigDecimal("0.20")));
        realtime.setPrevClose(rows.get(rows.size() - 1).getClosePrice());
        realtime.setOpenPrice(realtime.getPrevClose());
        realtime.setHighPrice(realtime.getLastPrice());
        realtime.setLowPrice(realtime.getPrevClose().subtract(new BigDecimal("0.10")));
        realtime.setVolume(250000L);
        realtime.setAmount(new BigDecimal("50000000"));
        realtime.setQuoteTime(LocalDateTime.of(2026, 5, 29, 10, 0));
        realtime.setDelayedFlag(false);
        when(quantMarketService.getRealtimeQuotes(anyList(), eq(false))).thenReturn(Collections.singletonList(realtime));

        CandidateQueryForm form = new CandidateQueryForm();
        form.setMode("INTRADAY");
        form.setMinScore(70);
        CandidatePoolVO result = service.scan(form).getData();

        assertEquals("INTRADAY", result.getMode());
        assertTrue(result.getIntradayAvailable());
        assertEquals(1, result.getRealtimeRequestedCount());
        assertEquals(1, result.getRealtimeAvailableCount());
        assertEquals(1, result.getCandidates().size());
        assertTrue(result.getCandidates().get(0).getIntraday());
        assertEquals(realtime.getLastPrice().setScale(4), result.getCandidates().get(0).getCurrentPrice());
        assertTrue(result.getCandidates().get(0).getCloseScore() > 0);
    }
    private void mockCandidateRows(List<CandidateQuoteRowDTO> rows) {
        LocalDate completedDate = rows.get(rows.size() - 1).getTradeDate();
        when(quantDataQualityService.latestCompletedTradingDate()).thenReturn(completedDate);
        when(quantCandidateDao.selectCandidateSecurityIds("STOCK", completedDate)).thenReturn(Collections.singletonList(1L));
        when(quantCandidateDao.selectCandidateHistoryStartDate(80, completedDate)).thenReturn(rows.get(0).getTradeDate());
        when(quantCandidateDao.selectRecentCandidateQuotesBySecurityIds(anyList(), any(LocalDate.class), eq(completedDate))).thenReturn(rows);
    }
    private List<CandidateQuoteRowDTO> uptrendRows(int size) {
        List<CandidateQuoteRowDTO> result = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            BigDecimal close = BigDecimal.TEN.add(BigDecimal.valueOf(i).multiply(new BigDecimal("0.10")));
            CandidateQuoteRowDTO row = new CandidateQuoteRowDTO();
            row.setSecurityId(1L);
            row.setSymbol("600000.SH");
            row.setSecurityName("测试银行");
            row.setSecurityType("STOCK");
            row.setMarket("SH");
            row.setListingDate(LocalDate.of(2000, 1, 1));
            row.setTradeDate(LocalDate.of(2026, 3, 10).plusDays(i));
            row.setOpenPrice(close.subtract(new BigDecimal("0.05")));
            row.setHighPrice(close.add(new BigDecimal("0.20")));
            row.setLowPrice(close.subtract(new BigDecimal("0.20")));
            row.setClosePrice(close);
            row.setPrevClose(i == 0 ? close : result.get(i - 1).getClosePrice());
            row.setVolume(100000L + i * 1000L);
            row.setAmount(new BigDecimal("100000000"));
            result.add(row);
        }
        return result;
    }

    private QuantFactorConfigEntity defaultConfig() {
        QuantFactorConfigEntity config = new QuantFactorConfigEntity();
        config.setTrendWeight(30);
        config.setMomentumWeight(20);
        config.setVolumeWeight(15);
        config.setRiskWeight(20);
        config.setStabilityWeight(15);
        return config;
    }
}
