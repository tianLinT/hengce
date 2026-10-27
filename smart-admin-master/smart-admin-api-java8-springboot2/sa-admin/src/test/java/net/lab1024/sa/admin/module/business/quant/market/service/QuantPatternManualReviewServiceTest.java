package net.lab1024.sa.admin.module.business.quant.market.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantPatternManualReviewEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.QuantPatternManualReviewSaveForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternAnalysisVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternManualReviewSummaryVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantPatternManualReviewServiceTest {

    @Test
    void shouldBuildManualReviewEntityFromCurrentPatternAnalysis() {
        QuantPatternAnalysisVO analysis = new QuantPatternAnalysisVO();
        analysis.setLatestTradeDate(LocalDate.of(2026, 9, 22));
        analysis.setPatternType("DOUBLE_BOTTOM");
        analysis.setPatternName("双底");
        analysis.setDirection("BULLISH");
        analysis.setSignalState("CONFIRMED");
        analysis.setConfidence(78);
        analysis.setReviewConclusion("READY");
        analysis.setReviewConclusionLabel("可进入复核");
        analysis.setRiskRewardRatio(new BigDecimal("1.80"));
        analysis.setFactorAlignmentStatus("FACTOR_ALIGNED");
        analysis.setFactorScore(72);
        analysis.setHigherPeriodStatus("ALIGNED");
        analysis.setMarketRegime("RANGE");
        analysis.getPatternReliability().setReliabilityStatus("TRUSTED");
        analysis.getPatternReliability().setReliabilityLabel("可参考");
        analysis.getPatternReliability().setSampleCount(40);
        analysis.getPatternReliability().setHitRatePct(new BigDecimal("60.0000"));
        analysis.getPatternReliability().setAverageDirectionReturnPct(new BigDecimal("1.2500"));
        analysis.getPatternReliability().setFalseBreakoutRatePct(new BigDecimal("15.0000"));

        QuantPatternManualReviewSaveForm form = new QuantPatternManualReviewSaveForm();
        form.setSecurityId(1001L);
        form.setSymbol("600000");
        form.setSecurityName("测试银行");
        form.setSecurityType("STOCK");
        form.setPeriod("day");
        form.setAdjustType("forward");
        form.setReviewAction("TRACK");
        form.setReviewNote("纳入两周观察");
        form.setAnalysis(analysis);

        QuantPatternManualReviewEntity entity =
                QuantPatternManualReviewService.buildEntity(7L, form);

        assertEquals(7L, entity.getEmployeeId());
        assertEquals(LocalDate.of(2026, 9, 22), entity.getAnalysisDate());
        assertEquals("DOUBLE_BOTTOM", entity.getPatternType());
        assertEquals("READY", entity.getReviewConclusion());
        assertEquals("TRUSTED", entity.getReliabilityStatus());
        assertEquals(40, entity.getReliabilitySampleCount());
        assertEquals(new BigDecimal("1.80"), entity.getRiskRewardRatio());
        assertTrue(entity.getReviewNote().contains("纳入两周观察"));
        JSONObject snapshot = JSON.parseObject(entity.getSnapshotJson());
        assertEquals("600000", snapshot.getString("symbol"));
        assertNotNull(snapshot.getJSONObject("analysis"));
    }

    @Test
    void shouldBackfillBullishForwardOutcomeAndKeepUnmaturedPending() {
        QuantPatternManualReviewEntity row = reviewRow("BULLISH");
        List<QuantDailyQuoteEntity> quotes = quotes(18);

        boolean applied = QuantPatternManualReviewService.applyForwardOutcome(row, quotes);

        assertTrue(applied);
        assertEquals(LocalDate.of(2026, 9, 7), row.getForward5Date());
        assertEquals(new BigDecimal("5.0000"), row.getForward5ReturnPct());
        assertEquals(new BigDecimal("5.0000"), row.getForward5DirectionReturnPct());
        assertEquals(Boolean.TRUE, row.getForward10MaturedFlag());
        assertEquals(Boolean.FALSE, row.getForward20MaturedFlag());
    }

    @Test
    void shouldBackfillBearishDirectionReturnAsInverse() {
        QuantPatternManualReviewEntity row = reviewRow("BEARISH");
        List<QuantDailyQuoteEntity> quotes = quotes(25);

        QuantPatternManualReviewService.applyForwardOutcome(row, quotes);

        assertEquals(new BigDecimal("5.0000"), row.getForward5ReturnPct());
        assertEquals(new BigDecimal("-5.0000"), row.getForward5DirectionReturnPct());
        assertEquals(Boolean.TRUE, row.getForward20MaturedFlag());
    }

    @Test
    void shouldSummarizeMaturedForwardResultsByPatternAndReviewConclusion() {
        QuantPatternManualReviewEntity first = reviewRow("BULLISH");
        first.setPatternType("DOUBLE_BOTTOM");
        first.setPatternName("双底");
        first.setReviewConclusion("READY");
        first.setForward5MaturedFlag(true);
        first.setForward5DirectionReturnPct(new BigDecimal("2.00"));
        first.setForward10MaturedFlag(true);
        first.setForward10DirectionReturnPct(new BigDecimal("-1.00"));
        first.setForward20MaturedFlag(true);
        first.setForward20DirectionReturnPct(new BigDecimal("3.00"));

        QuantPatternManualReviewEntity second = reviewRow("BULLISH");
        second.setPatternType("DOUBLE_BOTTOM");
        second.setPatternName("双底");
        second.setReviewConclusion("READY");
        second.setForward5MaturedFlag(true);
        second.setForward5DirectionReturnPct(new BigDecimal("-1.00"));
        second.setForward10MaturedFlag(true);
        second.setForward10DirectionReturnPct(new BigDecimal("2.00"));
        second.setForward20MaturedFlag(true);
        second.setForward20DirectionReturnPct(new BigDecimal("-2.00"));

        QuantPatternManualReviewSummaryVO summary =
                QuantPatternManualReviewService.summarize(java.util.Arrays.asList(first, second));

        assertEquals(2, summary.getTotalCount());
        assertEquals(2, summary.getMatured20Count());
        assertEquals("AVAILABLE", summary.getConclusion());
        assertEquals(1, summary.getGroups().size());
        QuantPatternManualReviewSummaryVO.PatternGroup group = summary.getGroups().get(0);
        assertEquals(50, group.getHitRate5Pct().intValue());
        assertEquals(new BigDecimal("0.5000"), group.getAverageDirectionReturn5Pct());
        assertEquals(50, group.getHitRate20Pct().intValue());
    }

    @Test
    void shouldFilterAndClassifyPositiveQualityOnlyAfterMinimumT20Samples() {
        List<QuantPatternManualReviewEntity> rows = new ArrayList<>();
        for (int index = 0; index < 10; index++) {
            QuantPatternManualReviewEntity row = reviewRow("BULLISH");
            row.setPatternType("DOUBLE_BOTTOM");
            row.setPatternName("双底");
            row.setReviewConclusion("READY");
            row.setReliabilityStatus("TRUSTED");
            row.setForward20MaturedFlag(true);
            row.setForward20DirectionReturnPct(new BigDecimal("2.00"));
            rows.add(row);
        }

        QuantPatternManualReviewSummaryVO summary = QuantPatternManualReviewService.summarize(rows,
                "DOUBLE_BOTTOM", "BULLISH", "READY", "TRUSTED", 10, 10, false, false);

        assertEquals(10, summary.getSourceCount());
        assertEquals(10, summary.getFilteredCount());
        assertEquals("POSITIVE", summary.getQualityConclusion());
        assertEquals(1, summary.getQualifiedGroupCount().intValue());
        assertTrue(summary.getGroups().get(0).getQualified());
        assertEquals("TRUSTED", summary.getGroups().get(0).getReliabilityStatus());
    }

    @Test
    void shouldWaitForT20MaturityEvenWhenT5AndT10AreAvailable() {
        List<QuantPatternManualReviewEntity> rows = new ArrayList<>();
        for (int index = 0; index < 10; index++) {
            QuantPatternManualReviewEntity row = reviewRow("BULLISH");
            row.setPatternType("DOUBLE_TOP");
            row.setReviewConclusion("OBSERVE");
            row.setForward5MaturedFlag(true);
            row.setForward5DirectionReturnPct(new BigDecimal("1.00"));
            row.setForward10MaturedFlag(true);
            row.setForward10DirectionReturnPct(new BigDecimal("1.50"));
            row.setForward20MaturedFlag(false);
            rows.add(row);
        }

        QuantPatternManualReviewSummaryVO summary = QuantPatternManualReviewService.summarize(rows,
                null, null, null, null, 10, 10, false, false);

        assertEquals("WAITING_MATURITY", summary.getQualityConclusion());
        assertEquals(0, summary.getQualifiedGroupCount().intValue());
        assertEquals("等待T+20成熟", summary.getGroups().get(0).getQualityLabel());
    }

    @Test
    void shouldClassifyNegativeMaturedGroupAsRisky() {
        List<QuantPatternManualReviewEntity> rows = new ArrayList<>();
        for (int index = 0; index < 10; index++) {
            QuantPatternManualReviewEntity row = reviewRow("BEARISH");
            row.setPatternType("DOUBLE_TOP");
            row.setReviewConclusion("RISK");
            row.setForward20MaturedFlag(true);
            row.setForward20DirectionReturnPct(new BigDecimal("-1.00"));
            rows.add(row);
        }

        QuantPatternManualReviewSummaryVO summary = QuantPatternManualReviewService.summarize(rows,
                null, null, null, null, 10, 10, false, false);

        assertEquals("RISKY", summary.getQualityConclusion());
        assertTrue(summary.getGroups().get(0).getRiskFlag());
        assertEquals("历史风险偏高", summary.getGroups().get(0).getQualityLabel());
    }

    private QuantPatternManualReviewEntity reviewRow(String direction) {
        QuantPatternManualReviewEntity row = new QuantPatternManualReviewEntity();
        row.setSecurityId(1001L);
        row.setSymbol("600000");
        row.setAdjustType("forward");
        row.setAnalysisDate(LocalDate.of(2026, 9, 2));
        row.setDirection(direction);
        return row;
    }

    private List<QuantDailyQuoteEntity> quotes(int count) {
        List<QuantDailyQuoteEntity> result = new ArrayList<>();
        LocalDate start = LocalDate.of(2026, 9, 2);
        for (int index = 0; index < count; index++) {
            QuantDailyQuoteEntity quote = new QuantDailyQuoteEntity();
            quote.setTradeDate(start.plusDays(index));
            quote.setClosePrice(new BigDecimal("100").add(BigDecimal.valueOf(index)));
            result.add(quote);
        }
        return result;
    }
}
