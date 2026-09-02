package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantFinancialMetricEntity;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantFundamentalFactorScorerTest {

    private final QuantFundamentalFactorScorer scorer = new QuantFundamentalFactorScorer();

    @Test
    void shouldScoreOrdinaryCompanyFromAvailableMetrics() {
        QuantFinancialMetricEntity metric = metric("制造业");
        metric.setRoePct(new BigDecimal("18"));
        metric.setRevenueGrowthPct(new BigDecimal("20"));
        metric.setNetProfitGrowthPct(new BigDecimal("25"));
        metric.setDebtRatioPct(new BigDecimal("35"));
        metric.setOperatingCashRevenueRatio(new BigDecimal("0.95"));

        QuantFundamentalFactorScorer.ScoreResult result = scorer.score(metric);

        assertTrue(result.isAvailable());
        assertTrue(result.getRawScore() >= 75);
        assertFalse(result.isFinancialIndustry());
    }

    @Test
    void shouldRequireAtLeastTwoValidMetrics() {
        QuantFinancialMetricEntity metric = metric("制造业");
        metric.setRoePct(new BigDecimal("20"));

        assertFalse(scorer.score(metric).isAvailable());
    }

    @Test
    void shouldUseSimplifiedModelForFinancialIndustry() {
        QuantFinancialMetricEntity metric = metric("银行");
        metric.setRoePct(new BigDecimal("12"));
        metric.setNetProfitGrowthPct(new BigDecimal("10"));
        metric.setDebtRatioPct(new BigDecimal("95"));

        QuantFundamentalFactorScorer.ScoreResult result = scorer.score(metric);

        assertTrue(result.isAvailable());
        assertTrue(result.isFinancialIndustry());
        assertTrue(result.getDescription().contains("金融行业口径"));
    }

    @Test
    void financialModelRequiresRoeAndIgnoresOrdinaryDebtThreshold() {
        QuantFinancialMetricEntity lowDebt = metric("非银金融");
        lowDebt.setRoePct(new BigDecimal("12"));
        lowDebt.setNetProfitGrowthPct(new BigDecimal("10"));
        lowDebt.setDebtRatioPct(new BigDecimal("20"));
        QuantFinancialMetricEntity highDebt = metric("非银金融");
        highDebt.setRoePct(new BigDecimal("12"));
        highDebt.setNetProfitGrowthPct(new BigDecimal("10"));
        highDebt.setDebtRatioPct(new BigDecimal("95"));

        QuantFundamentalFactorScorer.ScoreResult low = scorer.score(lowDebt);
        QuantFundamentalFactorScorer.ScoreResult high = scorer.score(highDebt);

        assertTrue(low.isAvailable());
        assertEquals(QuantFundamentalFactorScorer.MODEL_FINANCIAL, low.getModelCode());
        assertEquals(low.getRawScore(), high.getRawScore());

        QuantFinancialMetricEntity missingRoe = metric("银行");
        missingRoe.setRevenueGrowthPct(new BigDecimal("8"));
        missingRoe.setNetProfitGrowthPct(new BigDecimal("10"));
        assertFalse(scorer.score(missingRoe).isAvailable());
    }

    @Test
    void ordinaryModelRequiresCoreAndQualityEvidence() {
        QuantFinancialMetricEntity onlyCore = metric("制造业");
        onlyCore.setRoePct(new BigDecimal("15"));
        onlyCore.setRevenueGrowthPct(new BigDecimal("10"));
        onlyCore.setNetProfitGrowthPct(new BigDecimal("12"));

        QuantFundamentalFactorScorer.ScoreResult result = scorer.score(onlyCore);

        assertFalse(result.isAvailable());
        assertEquals(QuantFundamentalFactorScorer.MODEL_ORDINARY, result.getModelCode());
        assertTrue(result.getDescription().contains("质量类"));
    }

    private QuantFinancialMetricEntity metric(String industry) {
        QuantFinancialMetricEntity metric = new QuantFinancialMetricEntity();
        metric.setIndustryName(industry);
        return metric;
    }
}
