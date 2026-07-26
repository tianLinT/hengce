package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantFinancialMetricEntity;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertFalse;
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
        assertTrue(result.getDescription().contains("金融行业简化模型"));
    }

    private QuantFinancialMetricEntity metric(String industry) {
        QuantFinancialMetricEntity metric = new QuantFinancialMetricEntity();
        metric.setIndustryName(industry);
        return metric;
    }
}
