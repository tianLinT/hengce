package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RollingBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RollingBacktestSensitivityVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RollingBacktestWindowVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantRollingStrategyTuningEngineTest {

    private final QuantRollingStrategyTuningEngine engine = new QuantRollingStrategyTuningEngine();

    @Test
    void failedRollingValidationShouldGenerateCandidatesForObservedFailureTypes() {
        RollingBacktestResultVO result = result("UNSTABLE", "-2.97", "-6.48", true);
        result.getWindows().add(window("-2", "-4", "-8", false));
        result.getWindows().add(window("-1", "-3", "-17", false));
        result.getSensitivities().add(sensitivity("BASE", 90, "-2.97"));
        result.getSensitivities().add(sensitivity("STRICT", 92, "-0.40"));

        List<QuantRollingStrategyTuningEngine.Candidate> candidates = engine.generateCandidates(result, config());

        assertTrue(candidates.stream().anyMatch(item -> QuantRollingStrategyTuningEngine.RETURN.equals(item.getType())));
        assertTrue(candidates.stream().anyMatch(item -> QuantRollingStrategyTuningEngine.RELATIVE.equals(item.getType())));
        assertTrue(candidates.stream().anyMatch(item -> QuantRollingStrategyTuningEngine.DRAWDOWN.equals(item.getType())));
        assertTrue(candidates.stream().anyMatch(item -> QuantRollingStrategyTuningEngine.SENSITIVITY.equals(item.getType())));
        assertTrue(candidates.stream().allMatch(item -> item.getProposedConfig() == null || totalWeight(item.getProposedConfig()) == 100));
    }

    @Test
    void sameWindowImprovementCanBeRecommendedWithoutAllowingDrawdownDegradation() {
        QuantRollingStrategyTuningEngine.Candidate candidate = engine.generateCandidates(
                result("UNSTABLE", "-2", "-3", false), config()).get(0);
        List<RollingBacktestWindowVO> baseline = Arrays.asList(
                window("-2", "-3", "-8", false), window("1", "-1", "-7", false), window("2", "1", "-6", true));
        List<RollingBacktestWindowVO> improved = Arrays.asList(
                window("1", "1", "-7", true), window("2", "1", "-7", true), window("3", "2", "-6", true));
        List<RollingBacktestWindowVO> risky = Arrays.asList(
                window("3", "2", "-12", true), window("3", "2", "-12", true), window("3", "2", "-12", true));

        assertTrue(engine.assess(candidate, baseline, improved).isAccepted());
        assertFalse(engine.assess(candidate, baseline, risky).isAccepted());
    }

    @Test
    void sensitivityCandidateAndMissingDataShouldOnlyProduceObservationAdvice() {
        RollingBacktestResultVO sensitive = result("UNSTABLE", "2", "1", true);
        sensitive.getSensitivities().add(sensitivity("BASE", 90, "2"));
        sensitive.getSensitivities().add(sensitivity("STRICT", 92, "4"));
        QuantRollingStrategyTuningEngine.Candidate candidate = engine.generateCandidates(sensitive, config()).get(0);
        List<RollingBacktestWindowVO> windows = Arrays.asList(window("2", "1", "-5", true));
        assertFalse(engine.assess(candidate, windows, windows).isAccepted());

        RollingBacktestResultVO missing = result("NEED_MORE_DATA", "0", "0", false);
        QuantRollingStrategyTuningEngine.Candidate dataAdvice = engine.generateCandidates(missing, config()).get(0);
        assertNull(dataAdvice.getProposedConfig());
    }

    private RollingBacktestResultVO result(String conclusion, String averageReturn, String averageExcess, boolean sensitive) {
        RollingBacktestResultVO result = new RollingBacktestResultVO();
        result.setConclusion(conclusion);
        result.setAverageValidationReturnPct(new BigDecimal(averageReturn));
        result.setAverageExcessReturnPct(new BigDecimal(averageExcess));
        result.setSensitivityRisk(sensitive);
        return result;
    }

    private RollingBacktestWindowVO window(String value, String excess, String drawdown, boolean qualified) {
        RollingBacktestWindowVO window = new RollingBacktestWindowVO();
        window.setValidationReturnPct(new BigDecimal(value));
        window.setExcessReturnPct(new BigDecimal(excess));
        window.setMaxDrawdownPct(new BigDecimal(drawdown));
        window.setQualified(qualified);
        return window;
    }

    private RollingBacktestSensitivityVO sensitivity(String code, int buyScore, String averageReturn) {
        RollingBacktestSensitivityVO result = new RollingBacktestSensitivityVO();
        result.setScenarioCode(code);
        result.setBuyScore(buyScore);
        result.setAverageReturnPct(new BigDecimal(averageReturn));
        return result;
    }

    private QuantFactorConfigEntity config() {
        QuantFactorConfigEntity config = new QuantFactorConfigEntity();
        config.setTrendWeight(24); config.setMomentumWeight(16); config.setVolumeWeight(12);
        config.setRiskWeight(16); config.setStabilityWeight(12); config.setFundamentalWeight(20);
        config.setBuyScore(90); config.setHoldScore(60); config.setSellScore(45);
        config.setAtrStopMultiplier(new BigDecimal("2.0")); config.setAtrTakeProfitMultiplier(new BigDecimal("4.0"));
        config.setMaxHoldingDays(20); config.setCooldownDays(3); config.setReducePositionPct(50);
        return config;
    }

    private int totalWeight(QuantFactorConfigEntity config) {
        return config.getTrendWeight() + config.getMomentumWeight() + config.getVolumeWeight()
                + config.getRiskWeight() + config.getStabilityWeight() + config.getFundamentalWeight();
    }
}
