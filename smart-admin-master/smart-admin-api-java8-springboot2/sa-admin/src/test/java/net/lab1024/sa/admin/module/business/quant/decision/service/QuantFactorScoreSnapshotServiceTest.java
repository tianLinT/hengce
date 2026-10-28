package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantFactorScoreSnapshotDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantStrategyVersionDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorScoreSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantStrategyVersionEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RecommendationAuditVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RecommendationAdmissionAuditVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RecommendationRankingAuditVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.StockDecisionVO;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityIndustryHistoryDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantTradeCalendarDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityIndustryHistoryEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.mockito.ArgumentCaptor;

class QuantFactorScoreSnapshotServiceTest {

    private QuantFactorScoreSnapshotDao snapshotDao;
    private QuantCandidateRankSnapshotService candidateRankSnapshotService;
    private QuantFactorScoreSnapshotService service;

    @BeforeEach
    void setUp() {
        snapshotDao = mock(QuantFactorScoreSnapshotDao.class);
        candidateRankSnapshotService = mock(QuantCandidateRankSnapshotService.class);
        service = new QuantFactorScoreSnapshotService();
        ReflectionTestUtils.setField(service, "snapshotDao", snapshotDao);
        ReflectionTestUtils.setField(service, "candidateRankSnapshotService", candidateRankSnapshotService);
        RecommendationRankingAuditVO ranking = new RecommendationRankingAuditVO();
        ranking.setEvidenceAvailable(true);
        ranking.setMarketRank(7);
        ranking.setIndustryRank(2);
        ranking.setIndustryNeutralPercentile(new java.math.BigDecimal("86.50"));
        RecommendationAdmissionAuditVO admission = new RecommendationAdmissionAuditVO();
        admission.setEvidenceAvailable(true);
        admission.setNewBuyEligible(true);
        QuantCandidateRankSnapshotService.CandidateScoringEvidence scoringEvidence =
                new QuantCandidateRankSnapshotService.CandidateScoringEvidence(
                        LocalDate.of(2026, 10, 26), 3L, "abc123", 80,
                        Collections.singletonMap("TREND", 80));
        when(candidateRankSnapshotService.loadRankingAudit(any(), any(), any(), any(), any()))
                .thenReturn(new QuantCandidateRankSnapshotService.RankingAuditResult(
                        ranking, admission, scoringEvidence, true, null));
    }

    @Test
    void returnsStructuredCompleteAudit() {
        QuantFactorScoreSnapshotEntity entity = completeEntity();
        when(snapshotDao.selectOne(any())).thenReturn(entity);

        RecommendationAuditVO audit = service.getRecommendationAudit(7L, 11L);

        assertTrue(audit.getAuditComplete());
        assertTrue(audit.getAuditWarnings().isEmpty());
        assertEquals(1, audit.getFactors().size());
        assertEquals("TREND", audit.getFactors().get(0).getFactorCode());
        assertEquals(true, audit.getRiskGate().get("buyAllowed"));
        assertTrue(audit.getDispositionAudit().getEvidenceAvailable());
        assertEquals("BUY", audit.getDispositionAudit().getModelAction());
        assertEquals("BUY", audit.getDispositionAudit().getFinalAction());
        assertFalse(audit.getDispositionAudit().getActionChanged());
        assertEquals(LocalDate.of(2026, 10, 26), audit.getDispositionAudit().getRecommendationValidThrough());
        assertEquals(6, audit.getFactorContributions().size());
        assertEquals("TREND", audit.getFactorContributions().get(0).getFactorCode());
        assertEquals(20, audit.getFactorContributions().get(0).getScore().intValue());
        assertEquals(25, audit.getFactorContributions().get(0).getActualMaxScore().intValue());
        assertEquals(24, audit.getFactorContributions().get(0).getRawScore().intValue());
        assertEquals(0, new java.math.BigDecimal("88.50").compareTo(
                audit.getFactorContributions().get(0).getStandardizedValue()));
        assertEquals("MARKET_PERCENTILE", audit.getFactorContributions().get(0).getStandardizationMethod());
        assertEquals("FUNDAMENTAL", audit.getFactorContributions().get(5).getFactorCode());
        assertFalse(audit.getFactorContributions().get(5).getEvidenceAvailable());
        assertTrue(audit.getRankingAudit().getEvidenceAvailable());
        assertEquals(7, audit.getRankingAudit().getMarketRank());
        assertTrue(audit.getAdmissionAudit().getNewBuyEligible());
        assertTrue(audit.getScoringConsistencyAudit().getEvidenceAvailable());
        assertTrue(audit.getScoringConsistencyAudit().getConsistent());
        assertTrue(audit.getScoringConsistencyAudit().getFactorConfigMatched());
        assertTrue(audit.getScoringConsistencyAudit().getTotalScoreMatched());
    }

    @Test
    void flagsFutureDataAndBrokenEvidence() {
        QuantFactorScoreSnapshotEntity entity = completeEntity();
        entity.setDataCutoffDate(entity.getScoreDate().plusDays(1));
        entity.setFinancialDisclosureDate(entity.getScoreDate().plusDays(2));
        entity.setFactorJson("broken-json");
        when(snapshotDao.selectOne(any())).thenReturn(entity);

        RecommendationAuditVO audit = service.getRecommendationAudit(7L, 11L);

        assertFalse(audit.getAuditComplete());
        assertTrue(audit.getAuditWarnings().stream().anyMatch(item -> item.contains("未来数据")));
        assertTrue(audit.getAuditWarnings().stream().anyMatch(item -> item.contains("未来财报")));
        assertTrue(audit.getAuditWarnings().stream().anyMatch(item -> item.contains("无法解析")));
    }

    @Test
    void flagsCandidateAndDecisionScoringMismatch() {
        QuantFactorScoreSnapshotEntity entity = completeEntity();
        when(snapshotDao.selectOne(any())).thenReturn(entity);
        QuantCandidateRankSnapshotService.CandidateScoringEvidence mismatched =
                new QuantCandidateRankSnapshotService.CandidateScoringEvidence(
                        entity.getScoreDate(), entity.getStrategyVersionId(), "different-config", 79,
                        Collections.singletonMap("TREND", 76));
        RecommendationRankingAuditVO ranking = new RecommendationRankingAuditVO();
        ranking.setEvidenceAvailable(true);
        RecommendationAdmissionAuditVO admission = new RecommendationAdmissionAuditVO();
        admission.setEvidenceAvailable(true);
        when(candidateRankSnapshotService.loadRankingAudit(any(), any(), any(), any(), any()))
                .thenReturn(new QuantCandidateRankSnapshotService.RankingAuditResult(
                        ranking, admission, mismatched, true, null));

        RecommendationAuditVO audit = service.getRecommendationAudit(7L, 11L);

        assertFalse(audit.getAuditComplete());
        assertFalse(audit.getScoringConsistencyAudit().getConsistent());
        assertTrue(audit.getScoringConsistencyAudit().getMismatchReasons().contains("因子配置指纹不一致"));
        assertTrue(audit.getScoringConsistencyAudit().getMismatchReasons().contains("绝对总分不一致"));
        assertTrue(audit.getScoringConsistencyAudit().getMismatchReasons().contains("六因子归一化得分不一致"));
        assertTrue(audit.getAuditWarnings().stream().anyMatch(item -> item.contains("评分口径不一致")));
    }

    @Test
    void savesCausalIndustryKlineAndConfigFingerprintEvidence() {
        QuantStrategyVersionDao strategyVersionDao = mock(QuantStrategyVersionDao.class);
        QuantSecurityIndustryHistoryDao industryHistoryDao = mock(QuantSecurityIndustryHistoryDao.class);
        QuantTradeCalendarDao tradeCalendarDao = mock(QuantTradeCalendarDao.class);
        ReflectionTestUtils.setField(service, "strategyVersionDao", strategyVersionDao);
        ReflectionTestUtils.setField(service, "industryHistoryDao", industryHistoryDao);
        ReflectionTestUtils.setField(service, "tradeCalendarDao", tradeCalendarDao);

        QuantStrategyVersionEntity version = new QuantStrategyVersionEntity();
        version.setVersionId(3L);
        version.setVersionName("V63");
        when(strategyVersionDao.selectOne(any())).thenReturn(version);
        QuantSecurityIndustryHistoryEntity industry = new QuantSecurityIndustryHistoryEntity();
        industry.setIndustryName("银行");
        industry.setIndustrySource("CNINFO");
        industry.setReliableFlag(true);
        when(industryHistoryDao.selectEffectiveRange(any(), any(), any())).thenReturn(Arrays.asList(industry));
        LocalDate first = LocalDate.of(2026, 10, 23);
        LocalDate second = LocalDate.of(2026, 10, 26);
        when(tradeCalendarDao.selectRecentTradingDatesThroughDate(second, 120)).thenReturn(Arrays.asList(second, first));

        QuantSecurityEntity security = new QuantSecurityEntity();
        security.setSecurityId(17L);
        security.setSymbol("600000.SH");
        security.setSecurityName("浦发银行");
        security.setSecurityType("STOCK");
        security.setIndustryName("软件");
        security.setIndustrySource("CURRENT_MASTER");
        QuantDailyQuoteEntity quote1 = new QuantDailyQuoteEntity();
        quote1.setTradeDate(first);
        QuantDailyQuoteEntity quote2 = new QuantDailyQuoteEntity();
        quote2.setTradeDate(second);
        QuantDecisionEngine.Metrics metrics = new QuantDecisionEngine.Metrics();
        metrics.setScore(80);
        metrics.getRawFactorScores().put("TREND", 24);
        metrics.getRawFactorMaxScores().put("TREND", 30);
        QuantFactorConfigEntity config = new QuantFactorConfigEntity();
        config.setTrendWeight(25);
        StockDecisionVO decision = new StockDecisionVO();
        decision.setTotalScore(80);
        decision.setModelAction("BUY");
        decision.setAction("BUY");
        decision.setBuyAllowed(true);
        decision.setRiskGateStatus("OPEN");
        decision.setRecommendationValidThrough(second);

        QuantFactorScoreSnapshotService.SnapshotSaveResult result = service.saveStockDecisionSnapshot(
                7L, security, second, metrics, config, decision, Arrays.asList(quote1, quote2));

        assertTrue(result.isSaved());
        ArgumentCaptor<QuantFactorScoreSnapshotEntity> captor = ArgumentCaptor.forClass(QuantFactorScoreSnapshotEntity.class);
        verify(snapshotDao).insert(captor.capture());
        Map<String, Object> evidence = JSON.parseObject(captor.getValue().getMetricsJson(), Map.class);
        assertEquals("HISTORY", evidence.get("industryEvidenceStatus"));
        assertEquals("银行", evidence.get("industryNameAtScore"));
        assertEquals(2, ((Number) evidence.get("klineActualCount")).intValue());
        assertEquals(2, ((Number) evidence.get("klineExpectedCount")).intValue());
        assertTrue(String.valueOf(evidence.get("factorVersion")).startsWith("V63:"));
        assertEquals(64, String.valueOf(evidence.get("factorConfigFingerprint")).length());
        assertTrue(String.valueOf(evidence.get("rawFactorScores")).contains("TREND"));
        Map<String, Object> disposition = JSON.parseObject(captor.getValue().getRiskGateJson(), Map.class);
        assertEquals("BUY", disposition.get("modelAction"));
        assertEquals("BUY", disposition.get("finalAction"));
        assertEquals("2026-10-26", String.valueOf(disposition.get("recommendationValidThrough")));
    }

    private QuantFactorScoreSnapshotEntity completeEntity() {
        QuantFactorScoreSnapshotEntity entity = new QuantFactorScoreSnapshotEntity();
        entity.setSnapshotId(11L);
        entity.setEmployeeId(7L);
        entity.setSecurityId(17L);
        entity.setSymbol("600000.SH");
        entity.setScoreDate(LocalDate.of(2026, 10, 26));
        entity.setDataCutoffDate(LocalDate.of(2026, 10, 26));
        entity.setFinancialDisclosureDate(LocalDate.of(2026, 10, 20));
        entity.setStrategyVersionId(3L);
        entity.setStrategyVersionName("V63");
        entity.setTotalScore(80);
        entity.setAdjustType("forward");
        entity.setFactorJson("[{\"factorCode\":\"TREND\",\"score\":20,\"maxScore\":25}]");
        entity.setPercentileJson("[{\"factorCode\":\"TREND\",\"marketPercentile\":88.50}]");
        entity.setMetricsJson("{\"score\":80,\"rawFactorScores\":{\"TREND\":24}," +
                "\"rawFactorMaxScores\":{\"TREND\":30},\"factorVersion\":\"V63:abc123\"," +
                "\"factorConfigFingerprint\":\"abc123\",\"industryNameAtScore\":\"银行\"," +
                "\"industrySourceAtScore\":\"CNINFO\",\"industryEvidenceStatus\":\"HISTORY\"," +
                "\"klineActualCount\":120,\"klineExpectedCount\":120,\"klineCompletenessPct\":100.00," +
                "\"recommendationValidThrough\":\"2026-10-26\"}");
        entity.setConfigJson("{\"trendWeight\":25}");
        entity.setRiskGateJson("{\"modelAction\":\"BUY\",\"finalAction\":\"BUY\"," +
                "\"buyAllowed\":true,\"riskGateStatus\":\"OPEN\",\"riskGateReasons\":[]," +
                "\"exclusionReasons\":[],\"degradationReasons\":[],\"tradeSide\":\"BUY\"," +
                "\"recommendationValidThrough\":\"2026-10-26\"," +
                "\"validityRule\":\"仅对评分交易日有效；出现新收盘K线后必须重新计算\"}");
        return entity;
    }
}
