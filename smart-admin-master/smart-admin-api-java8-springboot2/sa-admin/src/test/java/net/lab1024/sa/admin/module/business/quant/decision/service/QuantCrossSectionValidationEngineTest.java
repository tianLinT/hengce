package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantCrossSectionValidationEngineTest {

    private final QuantCrossSectionValidationEngine engine = new QuantCrossSectionValidationEngine();

    @Test
    void positiveOrderingProducesPositiveRankIcAndSpread() {
        List<QuantCrossSectionValidationEngine.Point> points = points(
                LocalDate.of(2026, 8, 3), 1L, 10, false);

        FactorLayerValidationResultVO.FactorLayerItemVO result =
                engine.evaluate("TOTAL", "综合评分", points, 5, 10);

        assertEquals(1, result.getValidDateCount());
        assertEquals(10, result.getObservationCount());
        assertPositive(result.getRankIcMean());
        assertPositive(result.getSpreadPct());
        assertEquals(1, result.getDailyRankIcs().size());
        assertEquals(LocalDate.of(2026, 8, 3), result.getDailyRankIcs().get(0).getTradeDate());
        assertEquals(3, result.getRankIcWindows().size());
    }

    @Test
    void reverseOrderingProducesNegativeRankIcAndSpread() {
        List<QuantCrossSectionValidationEngine.Point> points = points(
                LocalDate.of(2026, 8, 3), 1L, 10, true);

        FactorLayerValidationResultVO.FactorLayerItemVO result =
                engine.evaluate("TOTAL", "综合评分", points, 5, 10);

        assertTrue(result.getRankIcMean().compareTo(BigDecimal.ZERO) < 0);
        assertTrue(result.getSpreadPct().compareTo(BigDecimal.ZERO) < 0);
    }

    @Test
    void netSpreadDeductsBothGroupRoundTripCosts() {
        List<QuantCrossSectionValidationEngine.Point> points = points(
                LocalDate.of(2026, 8, 3), 1L, 10, false);

        FactorLayerValidationResultVO.FactorLayerItemVO result =
                engine.evaluate("TOTAL", "综合评分", points, 5, 10, new BigDecimal("0.003"));

        assertDecimalEquals(new BigDecimal("0.30"), result.getTransactionCostPct());
        assertDecimalEquals(new BigDecimal("9.20"), result.getTopLayerNetReturnPct());
        assertDecimalEquals(new BigDecimal("1.80"), result.getBottomLayerCostAdjustedReturnPct());
        assertDecimalEquals(new BigDecimal("7.40"), result.getNetSpreadPct());
        assertEquals(Integer.valueOf(10), result.getTopKCount());
        assertEquals(Integer.valueOf(1), result.getTopKValidDateCount());
        assertDecimalEquals(new BigDecimal("5.50"), result.getTopKGrossReturnPct());
        assertDecimalEquals(new BigDecimal("5.20"), result.getTopKNetReturnPct());
    }

    @Test
    void tiedScoresUseAverageRanks() {
        LocalDate date = LocalDate.of(2026, 8, 3);
        List<QuantCrossSectionValidationEngine.Point> points = new ArrayList<>();
        int[] scores = {10, 10, 5, 5, 1, 1};
        double[] returns = {0.12, 0.12, 0.05, 0.05, -0.02, -0.02};
        for (int i = 0; i < scores.length; i++) {
            points.add(point(date, (long) i + 1, scores[i], returns[i]));
        }

        FactorLayerValidationResultVO.FactorLayerItemVO result =
                engine.evaluate("TOTAL", "综合评分", points, 3, 6);

        assertEquals(0, BigDecimal.ONE.setScale(4).compareTo(result.getRankIcMean()));
        assertEquals(0, new BigDecimal("100.00").compareTo(result.getPositiveIcRatePct()));
    }

    @Test
    void eachDateIsLayeredIndependentlyAndSortedChronologically() {
        List<QuantCrossSectionValidationEngine.Point> points = new ArrayList<>();
        points.addAll(points(LocalDate.of(2026, 8, 4), 100L, 10, false));
        points.addAll(points(LocalDate.of(2026, 8, 1), 1L, 10, false));

        FactorLayerValidationResultVO.FactorLayerItemVO result =
                engine.evaluate("TOTAL", "综合评分", points, 5, 10);

        assertEquals(2, result.getValidDateCount());
        assertEquals(20, result.getObservationCount());
        assertEquals(LocalDate.of(2026, 8, 1), result.getDailyRankIcs().get(0).getTradeDate());
        assertEquals(LocalDate.of(2026, 8, 4), result.getDailyRankIcs().get(1).getTradeDate());
        assertEquals(2, result.getRankIcWindows().get(0).getValidDateCount());
        assertDecimalEquals(new BigDecimal("100.00"), result.getTopKTurnoverPct());
    }

    @Test
    void insufficientDailySampleIsExcluded() {
        List<QuantCrossSectionValidationEngine.Point> points = points(
                LocalDate.of(2026, 8, 3), 1L, 4, false);

        FactorLayerValidationResultVO.FactorLayerItemVO result =
                engine.evaluate("TOTAL", "综合评分", points, 5, 10);

        assertEquals(0, result.getValidDateCount());
        assertEquals(0, result.getObservationCount());
        assertTrue(result.getDailyRankIcs().isEmpty());
        assertTrue(result.getConclusion().contains("样本不足"));
    }

    @Test
    void inputOrderDoesNotChangeMetrics() {
        List<QuantCrossSectionValidationEngine.Point> source = new ArrayList<>();
        source.addAll(points(LocalDate.of(2026, 8, 1), 1L, 10, false));
        source.addAll(points(LocalDate.of(2026, 8, 4), 100L, 10, true));
        FactorLayerValidationResultVO.FactorLayerItemVO left =
                engine.evaluate("TOTAL", "综合评分", source, 5, 10);

        Collections.reverse(source);
        FactorLayerValidationResultVO.FactorLayerItemVO right =
                engine.evaluate("TOTAL", "综合评分", source, 5, 10);

        assertDecimalEquals(left.getRankIcMean(), right.getRankIcMean());
        assertDecimalEquals(left.getSpreadPct(), right.getSpreadPct());
        assertEquals(left.getDailyRankIcs(), right.getDailyRankIcs());
        assertEquals(left.getRankIcWindows(), right.getRankIcWindows());
    }

    @Test
    void extremeReturnIsWinsorizedWithoutRemovingObservation() {
        LocalDate date = LocalDate.of(2026, 8, 3);
        List<QuantCrossSectionValidationEngine.Point> source = points(date, 1L, 100, false);
        source.set(99, point(date, 100L, 100, 100D));

        FactorLayerValidationResultVO.FactorLayerItemVO result =
                engine.evaluate("TOTAL", "综合评分", source, 5, 10);

        assertEquals(100, result.getObservationCount());
        assertEquals(1, result.getValidDateCount());
        assertTrue(result.getTopKGrossReturnPct().compareTo(new BigDecimal("100")) < 0);
        assertPositive(result.getRankIcMean());
    }

    @Test
    void stockTopKMustUseProductionIndustryCap() {
        LocalDate date = LocalDate.of(2026, 8, 3);
        List<QuantCrossSectionValidationEngine.Point> source = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            source.add(new QuantCrossSectionValidationEngine.Point(date, (long) i + 1, "拥挤行业", true,
                    100 - i, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE));
        }
        for (int i = 0; i < 10; i++) {
            BigDecimal zero = BigDecimal.ZERO;
            source.add(new QuantCrossSectionValidationEngine.Point(date, (long) i + 11, "替代行业" + i / 2, true,
                    80 - i, zero, zero, zero, zero));
        }

        FactorLayerValidationResultVO.FactorLayerItemVO result =
                engine.evaluate("TOTAL", "综合评分", source, 5, 10);

        assertDecimalEquals(new BigDecimal("20.00"), result.getTopKGrossReturnPct());
    }

    @Test
    void industryCapMustSoftFillWhenAlternativesAreInsufficient() {
        LocalDate date = LocalDate.of(2026, 8, 3);
        List<QuantCrossSectionValidationEngine.Point> source = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            BigDecimal metric = BigDecimal.valueOf(i + 1).movePointLeft(2);
            source.add(new QuantCrossSectionValidationEngine.Point(date, (long) i + 1, "同一行业", true,
                    100 - i, metric, metric, metric, metric));
        }

        FactorLayerValidationResultVO.FactorLayerItemVO result =
                engine.evaluate("TOTAL", "综合评分", source, 3, 10);

        assertEquals(1, result.getTopKValidDateCount());
        assertEquals(10, result.getTopKCount());
        assertTrue(result.getTopKGrossReturnPct().compareTo(BigDecimal.ZERO) > 0);
    }

    @Test
    void portfolioWidthAndProportionalIndustryCapMustBeConfigurable() {
        LocalDate date = LocalDate.of(2026, 8, 3);
        List<QuantCrossSectionValidationEngine.Point> source = points(date, 1L, 30, false);

        FactorLayerValidationResultVO.FactorLayerItemVO result = engine.evaluate(
                "TOTAL", "综合评分", source, 5, 10, new BigDecimal("0.003"), 20, 4);

        assertEquals(Integer.valueOf(20), result.getTopKCount());
        assertEquals(Integer.valueOf(1), result.getTopKValidDateCount());
        assertDecimalEquals(new BigDecimal("20.50"), result.getTopKGrossReturnPct());
        assertDecimalEquals(new BigDecimal("20.20"), result.getTopKNetReturnPct());
    }

    private List<QuantCrossSectionValidationEngine.Point> points(LocalDate date, long firstId,
                                                                 int count, boolean reverseReturn) {
        List<QuantCrossSectionValidationEngine.Point> result = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            int score = i + 1;
            int returnOrder = reverseReturn ? count - i : i + 1;
            result.add(point(date, firstId + i, score, returnOrder / 100.0));
        }
        return result;
    }

    private QuantCrossSectionValidationEngine.Point point(LocalDate date, Long id, int score, double value) {
        BigDecimal metric = BigDecimal.valueOf(value);
        return new QuantCrossSectionValidationEngine.Point(date, id, score, metric, metric, metric, metric);
    }

    private void assertPositive(BigDecimal value) {
        assertNotNull(value);
        assertTrue(value.compareTo(BigDecimal.ZERO) > 0);
    }

    private void assertDecimalEquals(BigDecimal left, BigDecimal right) {
        if (left == null || right == null) {
            assertEquals(left, right);
            return;
        }
        assertEquals(0, left.compareTo(right));
    }
}
