package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.BatchBacktestResultVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantStrategyTuningEngineTest {

    private final QuantStrategyTuningEngine engine = new QuantStrategyTuningEngine();

    @Test
    void generatedCandidatesShouldRepairZeroWeightsAndNeverContainNoOpChanges() {
        QuantFactorConfigEntity current = config(36, 12, 0, 20, 12, 20, 90);
        BatchBacktestResultVO result = metrics(100, 33, 76, "-0.43", "8.02", "-1.44", "-0.30", 0);

        List<QuantStrategyTuningEngine.Candidate> candidates = engine.generateCandidates(result, current);

        assertFalse(candidates.isEmpty());
        assertTrue(candidates.stream().anyMatch(item -> QuantStrategyTuningEngine.DIVERSITY.equals(item.getType())));
        assertTrue(candidates.stream().allMatch(item -> minimumTechnicalWeight(item.getProposedConfig()) >= 5));
        assertTrue(candidates.stream().allMatch(item -> totalWeight(item.getProposedConfig()) == 100));
        assertTrue(candidates.stream().flatMap(item -> item.getAdjustments().stream())
                .noneMatch(item -> item.matches(".* (\\d+) -> \\1$")));
    }

    @Test
    void assessmentShouldAcceptMaterialHoldoutImprovement() {
        BatchBacktestResultVO baseline = metrics(100, 33, 55, "-0.43", "0.20", "-5.00", "-0.30", 10);
        BatchBacktestResultVO proposed = metrics(100, 40, 62, "0.10", "0.50", "-5.20", "0.05", 7);
        QuantStrategyTuningEngine.Candidate candidate = candidate(QuantStrategyTuningEngine.PROFITABILITY);

        QuantStrategyTuningEngine.Assessment assessment = engine.assess(candidate, baseline, proposed);

        assertTrue(assessment.isAccepted());
        assertTrue(assessment.getScoreImprovement().signum() > 0);
    }

    @Test
    void assessmentShouldRejectImprovementThatMateriallyWorsensDrawdown() {
        BatchBacktestResultVO baseline = metrics(100, 33, 55, "-0.43", "0.20", "-5.00", "-0.30", 10);
        BatchBacktestResultVO proposed = metrics(100, 42, 62, "0.20", "0.60", "-8.00", "0.10", 7);
        QuantStrategyTuningEngine.Candidate candidate = candidate(QuantStrategyTuningEngine.PROFITABILITY);

        QuantStrategyTuningEngine.Assessment assessment = engine.assess(candidate, baseline, proposed);

        assertFalse(assessment.isAccepted());
    }

    private QuantStrategyTuningEngine.Candidate candidate(String type) {
        return new QuantStrategyTuningEngine.Candidate(type, "测试问题", "测试原因", "测试影响",
                Collections.singletonList("买入分数 75 -> 77"), config(24, 16, 12, 16, 12, 20, 77));
    }

    private BatchBacktestResultVO metrics(int success, int profitableRate, int outperformRate, String median,
                                          String excess, String drawdown, String trimmedAverage, int noTradeCount) {
        BatchBacktestResultVO result = new BatchBacktestResultVO();
        result.setSuccessCount(success);
        result.setProfitableRatePct(BigDecimal.valueOf(profitableRate));
        result.setOutperformRatePct(BigDecimal.valueOf(outperformRate));
        result.setMedianStrategyReturnPct(new BigDecimal(median));
        result.setAverageExcessReturnPct(new BigDecimal(excess));
        result.setAverageMaxDrawdownPct(new BigDecimal(drawdown));
        result.setTrimmedAverageStrategyReturnPct(new BigDecimal(trimmedAverage));
        result.setNoTradeCount(noTradeCount);
        return result;
    }

    private QuantFactorConfigEntity config(int trend, int momentum, int volume, int risk, int stability,
                                           int fundamental, int buyScore) {
        QuantFactorConfigEntity config = new QuantFactorConfigEntity();
        config.setTrendWeight(trend);
        config.setMomentumWeight(momentum);
        config.setVolumeWeight(volume);
        config.setRiskWeight(risk);
        config.setStabilityWeight(stability);
        config.setFundamentalWeight(fundamental);
        config.setBuyScore(buyScore);
        config.setHoldScore(60);
        config.setSellScore(45);
        config.setReducePositionPct(50);
        config.setAtrStopMultiplier(new BigDecimal("2.0"));
        config.setAtrTakeProfitMultiplier(new BigDecimal("4.0"));
        config.setMaxHoldingDays(20);
        config.setCooldownDays(3);
        return config;
    }

    private int minimumTechnicalWeight(QuantFactorConfigEntity config) {
        return Math.min(Math.min(Math.min(config.getTrendWeight(), config.getMomentumWeight()),
                        Math.min(config.getVolumeWeight(), config.getRiskWeight())), config.getStabilityWeight());
    }

    private int totalWeight(QuantFactorConfigEntity config) {
        return config.getTrendWeight() + config.getMomentumWeight() + config.getVolumeWeight()
                + config.getRiskWeight() + config.getStabilityWeight() + config.getFundamentalWeight();
    }
}
