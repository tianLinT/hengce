package net.lab1024.sa.admin.module.business.quant.market.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantPatternBacktestEventEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternAnalysisVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternForwardValidationSummaryVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantPatternBacktestAuditTest {

    @Test
    void shouldDeduplicateRerunsExcludeUnresolvedAndExplainFailures() {
        QuantPatternBacktestService service = new QuantPatternBacktestService();
        LocalDate january = LocalDate.of(2026, 1, 10);
        QuantPatternBacktestEventEntity stale = event(1L, "A", january,
                "INVALIDATED", -3D);
        QuantPatternBacktestEventEntity latest = event(2L, "A", january,
                "TARGET_HIT", 5D);
        QuantPatternBacktestEventEntity ambiguous = event(2L, "B",
                LocalDate.of(2026, 2, 10), "INVALIDATED", -2D);
        ambiguous.setTargetReachedDate(ambiguous.getConfirmationDate());
        ambiguous.setInvalidationDate(ambiguous.getConfirmationDate());
        QuantPatternBacktestEventEntity horizon = event(2L, "C",
                LocalDate.of(2026, 3, 10), "HORIZON", -1D);
        QuantPatternBacktestEventEntity target = event(2L, "D",
                LocalDate.of(2026, 4, 10), "TARGET_HIT", 3D);
        QuantPatternBacktestEventEntity unresolved = event(2L, "E",
                LocalDate.of(2026, 5, 10), "NO_NEXT_BAR", null);

        QuantPatternForwardValidationSummaryVO summary = new QuantPatternForwardValidationSummaryVO();
        Map<Long, String> scopes = new HashMap<>();
        scopes.put(1L, "day|forward|V1");
        scopes.put(2L, "day|forward|V1");
        Map<Long, Integer> recency = new HashMap<>();
        recency.put(2L, 0);
        recency.put(1L, 1);

        service.fillSummary(summary,
                Arrays.asList(stale, latest, ambiguous, horizon, target, unresolved),
                scopes, recency);

        assertEquals(1, summary.getDuplicateExcludedCount());
        assertEquals(4, summary.getSampleCount());
        assertEquals(1, summary.getUnresolvedCount());
        assertEquals(new BigDecimal("50.0000"), summary.getHitRatePct());
        assertEquals(3, summary.getTimeSegmentStats().size());
        List<QuantPatternForwardValidationSummaryVO.FailureReasonStat> failures =
                summary.getFailureReasonStats();
        assertEquals(2, failures.size());
        assertTrue(failures.stream().anyMatch(item -> "SAME_BAR_CONFLICT".equals(item.getReasonCode())));
        assertTrue(failures.stream().anyMatch(item -> "HORIZON_NEGATIVE".equals(item.getReasonCode())));
        assertTrue(summary.getNote().contains("已排除1条重复回测事件"));
        assertTrue(summary.getNote().contains("1条无下一根K线事件未计入命中率分母"));
    }

    @Test
    void shouldRatePatternReliabilityFromForwardSamples() {
        QuantPatternBacktestService service = new QuantPatternBacktestService();
        QuantPatternAnalysisVO analysis = analysis("DOUBLE_BOTTOM", "BULLISH", "CONFIRMED");
        QuantPatternForwardValidationSummaryVO summary = new QuantPatternForwardValidationSummaryVO();
        QuantPatternForwardValidationSummaryVO.RecentRun sourceRun = new QuantPatternForwardValidationSummaryVO.RecentRun();
        sourceRun.setStartDate(LocalDate.of(2022, 1, 4));
        sourceRun.setEndDate(LocalDate.of(2026, 8, 28));
        summary.getRecentRuns().add(sourceRun);
        summary.setLastRunTime(LocalDateTime.of(2026, 8, 29, 9, 30));
        summary.getPatternRegimeStats().add(patternStat(
                "DOUBLE_BOTTOM", "双底", "BULLISH", "RANGE", 40, 24, 6, new BigDecimal("1.25")));

        QuantPatternAnalysisVO.PatternReliability reliability =
                service.buildReliability(analysis, summary);

        assertEquals("TRUSTED", reliability.getReliabilityStatus());
        assertEquals(40, reliability.getSampleCount());
        assertEquals(new BigDecimal("60.0000"), reliability.getHitRatePct());
        assertEquals(LocalDate.of(2022, 1, 4), reliability.getEvidenceStartDate());
        assertEquals(LocalDate.of(2026, 8, 28), reliability.getEvidenceEndDate());
        assertEquals(LocalDateTime.of(2026, 8, 29, 9, 30), reliability.getEvidenceGeneratedTime());
        assertTrue(reliability.getDisclaimer().contains("不等于"));
        assertTrue(reliability.getDecisionReasons().stream().anyMatch(item -> item.contains("达到可参考条件")));
        assertTrue(reliability.getNextActions().stream().anyMatch(item -> item.contains("人工复核")));
    }

    @Test
    void shouldDowngradePatternReliabilityWhenSampleIsSmallOrRisky() {
        QuantPatternBacktestService service = new QuantPatternBacktestService();
        QuantPatternAnalysisVO analysis = analysis("DOUBLE_TOP", "BEARISH", "CONFIRMED");
        QuantPatternForwardValidationSummaryVO small = new QuantPatternForwardValidationSummaryVO();
        small.getPatternRegimeStats().add(patternStat(
                "DOUBLE_TOP", "双顶", "BEARISH", "RANGE", 8, 5, 1, new BigDecimal("0.80")));

        QuantPatternAnalysisVO.PatternReliability insufficient = service.buildReliability(analysis, small);
        assertEquals("INSUFFICIENT", insufficient.getReliabilityStatus());
        assertTrue(insufficient.getDecisionReasons().stream().anyMatch(item -> item.contains("样本门槛")));
        assertTrue(insufficient.getNextActions().stream().anyMatch(item -> item.contains("20条")));

        QuantPatternForwardValidationSummaryVO risky = new QuantPatternForwardValidationSummaryVO();
        risky.getPatternRegimeStats().add(patternStat(
                "DOUBLE_TOP", "双顶", "BEARISH", "RANGE", 30, 12, 16, new BigDecimal("-0.35")));

        QuantPatternAnalysisVO.PatternReliability riskyReliability = service.buildReliability(analysis, risky);
        assertEquals("RISKY", riskyReliability.getReliabilityStatus());
        assertTrue(riskyReliability.getDecisionReasons().stream().anyMatch(item -> item.contains("风险降级")));
    }

    @Test
    void shouldCapStructuralConfidenceWhenPatternEvidenceIsNotMature() {
        QuantPatternAnalysisVO analysis = new QuantPatternAnalysisVO();
        analysis.setConfidence(88);
        analysis.getPatternReliability().setReliabilityStatus("NO_SAMPLE");

        QuantPatternAnalysisService.applyReliabilityConfidenceGuard(analysis);

        assertEquals(60, analysis.getConfidence());
        assertTrue(analysis.getRisks().stream().anyMatch(item -> item.contains("成熟度")));
    }

    @Test
    void shouldNotTrustEndedPatternEvenWhenHistoryLooksGood() {
        QuantPatternBacktestService service = new QuantPatternBacktestService();
        QuantPatternAnalysisVO analysis = analysis("DOUBLE_BOTTOM", "BULLISH", "INVALIDATED");
        QuantPatternForwardValidationSummaryVO summary = new QuantPatternForwardValidationSummaryVO();
        summary.getPatternRegimeStats().add(patternStat(
                "DOUBLE_BOTTOM", "双底", "BULLISH", "RANGE", 40, 30, 2, new BigDecimal("2.00")));

        QuantPatternAnalysisVO.PatternReliability reliability = service.buildReliability(analysis, summary);
        assertEquals("LIFECYCLE_END", reliability.getReliabilityStatus());
        assertTrue(reliability.getDecisionReasons().stream().anyMatch(item -> item.contains("生命周期状态已结束")));
    }

    private QuantPatternBacktestEventEntity event(Long runId, String patternKey,
            LocalDate date, String outcome, Double directionReturnPct) {
        QuantPatternBacktestEventEntity event = new QuantPatternBacktestEventEntity();
        event.setRunId(runId);
        event.setPatternKey(patternKey);
        event.setPatternType(patternKey);
        event.setPatternName("形态" + patternKey);
        event.setDirection("BULLISH");
        event.setConfigVersion("V1");
        event.setConfirmationDate(date);
        event.setOutcome(outcome);
        event.setDirectionReturnPct(directionReturnPct == null
                ? null : BigDecimal.valueOf(directionReturnPct));
        event.setConfidence(70);
        event.setMarketRegime("RANGE");
        return event;
    }

    private QuantPatternAnalysisVO analysis(String patternType, String direction, String state) {
        QuantPatternAnalysisVO analysis = new QuantPatternAnalysisVO();
        analysis.setStatus("DETECTED");
        analysis.setPatternType(patternType);
        analysis.setPatternName(patternType);
        analysis.setDirection(direction);
        analysis.setSignalState(state);
        analysis.setMarketRegime("RANGE");
        return analysis;
    }

    private QuantPatternForwardValidationSummaryVO.PatternRegimeStat patternStat(
            String patternType, String patternName, String direction, String regime,
            int sampleCount, int hitCount, int invalidatedCount, BigDecimal averageReturn) {
        QuantPatternForwardValidationSummaryVO.PatternRegimeStat stat =
                new QuantPatternForwardValidationSummaryVO.PatternRegimeStat();
        stat.setPatternType(patternType);
        stat.setPatternName(patternName);
        stat.setDirection(direction);
        stat.setMarketRegime(regime);
        stat.setMarketRegimeLabel(regime);
        stat.setSampleCount(sampleCount);
        stat.setTargetHitCount(hitCount);
        stat.setInvalidatedCount(invalidatedCount);
        stat.setHitRatePct(new BigDecimal(hitCount).multiply(new BigDecimal("100"))
                .divide(new BigDecimal(sampleCount), 4, java.math.RoundingMode.HALF_UP));
        stat.setFalseBreakoutRatePct(new BigDecimal(invalidatedCount).multiply(new BigDecimal("100"))
                .divide(new BigDecimal(sampleCount), 4, java.math.RoundingMode.HALF_UP));
        stat.setAverageDirectionReturnPct(averageReturn);
        return stat;
    }
}
