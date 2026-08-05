package net.lab1024.sa.admin.module.business.quant.decision.service;

import lombok.AllArgsConstructor;
import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RollingBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RollingBacktestSensitivityVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RollingBacktestWindowVO;
import net.lab1024.sa.base.common.util.SmartBeanUtil;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Generates small-step rolling-validation candidates and compares them on the same validation windows. */
public class QuantRollingStrategyTuningEngine {

    public static final String RETURN = "RETURN";
    public static final String RELATIVE = "RELATIVE";
    public static final String DRAWDOWN = "DRAWDOWN";
    public static final String SENSITIVITY = "SENSITIVITY";
    private static final int MIN_TECHNICAL_WEIGHT = 5;

    public List<Candidate> generateCandidates(RollingBacktestResultVO result, QuantFactorConfigEntity current) {
        List<Candidate> candidates = new ArrayList<>();
        Set<String> configKeys = new HashSet<>();
        if ("NEED_MORE_DATA".equals(result.getConclusion())) {
            candidates.add(new Candidate("DATA", "样本证据不足",
                    "当前失败包含窗口不足或真实基准缺失，修改因子无法修复数据问题。",
                    "先补齐日K、指数基准和完整窗口，再判断是否需要调参",
                    new ArrayList<String>(), null));
            return candidates;
        }

        QuantFactorConfigEntity bounded = enforceTechnicalFloor(current);
        if (value(result.getAverageValidationReturnPct()).signum() <= 0) {
            QuantFactorConfigEntity proposed = copy(bounded);
            proposed.setBuyScore(Math.min(95, proposed.getBuyScore() + 2));
            transferFromBestDonor(proposed, 0, 3, 50, 1, 2, 4);
            addCandidate(candidates, configKeys, RETURN, "验证收益为负",
                    "平均验证收益为" + result.getAverageValidationReturnPct() + "% ，弱信号在多个时间窗口内未形成正收益。",
                    "提高买入门槛并加强趋势确认，减少质量较弱的入场信号", current, proposed);
        }

        if (value(result.getAverageExcessReturnPct()).signum() <= 0) {
            QuantFactorConfigEntity proposed = copy(bounded);
            transferFromBestDonor(proposed, 0, 2, 50, 1, 2);
            transferFromBestDonor(proposed, 4, 2, 35, 2, 1);
            addCandidate(candidates, configKeys, RELATIVE, "超额收益不足",
                    "平均超额收益为" + result.getAverageExcessReturnPct() + "% ，策略没有稳定跑赢同期宽基。",
                    "提高趋势和稳定性权重，降低短期动量与量价脉冲的影响", current, proposed);
        }

        if (hasExcessiveDrawdown(result.getWindows())) {
            QuantFactorConfigEntity proposed = copy(bounded);
            transferFromBestDonor(proposed, 3, 3, 40, 1, 2, 0);
            proposed.setMaxHoldingDays(Math.max(5, proposed.getMaxHoldingDays() - 3));
            proposed.setAtrStopMultiplier(proposed.getAtrStopMultiplier()
                    .subtract(new BigDecimal("0.2")).max(new BigDecimal("1.5")));
            addCandidate(candidates, configKeys, DRAWDOWN, "部分窗口回撤超线",
                    "至少一个验证窗口的最大回撤绝对值超过15%。",
                    "提高风险权重、缩短最大持有期并适度收紧ATR止损", current, proposed);
        }

        if (Boolean.TRUE.equals(result.getSensitivityRisk())) {
            QuantFactorConfigEntity proposed = copy(bounded);
            Integer betterScore = bestPerturbedBuyScore(result.getSensitivities());
            if (betterScore != null) proposed.setBuyScore(betterScore);
            diversify(proposed);
            addCandidate(candidates, configKeys, SENSITIVITY, "参数敏感性偏高",
                    "买入阈值小幅变化后结果波动明显，当前参数可能位于不稳定边界。",
                    "采用邻域内相对稳健的阈值并降低单一因子集中，但必须重新执行完整滚动验证", current, proposed);
        }
        return candidates;
    }

    public Assessment assess(Candidate candidate, List<RollingBacktestWindowVO> baselineWindows,
                             List<RollingBacktestWindowVO> proposedWindows) {
        Metrics baseline = metrics(baselineWindows);
        Metrics proposed = metrics(proposedWindows);
        BigDecimal scoreDelta = robustScore(proposed).subtract(robustScore(baseline)).setScale(2, RoundingMode.HALF_UP);
        boolean drawdownGuard = proposed.averageDrawdown.abs()
                .compareTo(baseline.averageDrawdown.abs().add(BigDecimal.ONE)) <= 0;
        boolean targetImproved;
        if (DRAWDOWN.equals(candidate.getType())) {
            targetImproved = baseline.averageDrawdown.abs().subtract(proposed.averageDrawdown.abs())
                    .compareTo(new BigDecimal("0.50")) >= 0;
        } else if (RELATIVE.equals(candidate.getType())) {
            targetImproved = proposed.averageExcess.subtract(baseline.averageExcess)
                    .compareTo(new BigDecimal("0.20")) >= 0 || proposed.qualifiedCount > baseline.qualifiedCount;
        } else {
            targetImproved = proposed.averageReturn.subtract(baseline.averageReturn)
                    .compareTo(new BigDecimal("0.20")) >= 0 || proposed.qualifiedCount > baseline.qualifiedCount;
        }
        boolean accepted = !SENSITIVITY.equals(candidate.getType()) && drawdownGuard && targetImproved
                && proposed.profitableCount >= baseline.profitableCount && scoreDelta.compareTo(new BigDecimal("0.25")) >= 0;
        String summary = "同窗口复算：达标窗口 " + baseline.qualifiedCount + " -> " + proposed.qualifiedCount
                + "，盈利窗口 " + baseline.profitableCount + " -> " + proposed.profitableCount
                + "，平均收益 " + baseline.averageReturn + "% -> " + proposed.averageReturn + "%"
                + "，平均超额 " + baseline.averageExcess + "% -> " + proposed.averageExcess + "%"
                + "，平均回撤 " + baseline.averageDrawdown + "% -> " + proposed.averageDrawdown + "%"
                + "，综合得分" + signed(scoreDelta);
        if (SENSITIVITY.equals(candidate.getType())) {
            summary += "；敏感性候选不直接判定可采用，必须作为观察版本重新执行完整滚动验证";
        } else if (!accepted) {
            summary += "；未同时满足目标改善、盈利窗口和回撤保护条件";
        } else {
            summary += "；同窗口复算有改善，但这不是独立样本外证明";
        }
        return new Assessment(accepted, scoreDelta, summary);
    }

    private Metrics metrics(List<RollingBacktestWindowVO> windows) {
        BigDecimal returns = BigDecimal.ZERO, excess = BigDecimal.ZERO, drawdowns = BigDecimal.ZERO;
        int profitable = 0, qualified = 0;
        for (RollingBacktestWindowVO window : windows) {
            returns = returns.add(value(window.getValidationReturnPct()));
            excess = excess.add(value(window.getExcessReturnPct()));
            drawdowns = drawdowns.add(value(window.getMaxDrawdownPct()));
            if (value(window.getValidationReturnPct()).signum() > 0) profitable++;
            if (Boolean.TRUE.equals(window.getQualified())) qualified++;
        }
        int count = windows.size();
        return new Metrics(count, profitable, qualified, average(returns, count), average(excess, count), average(drawdowns, count));
    }

    private BigDecimal robustScore(Metrics metrics) {
        if (metrics.windowCount == 0) return BigDecimal.ZERO;
        BigDecimal count = BigDecimal.valueOf(metrics.windowCount);
        BigDecimal qualifiedRate = BigDecimal.valueOf(metrics.qualifiedCount).divide(count, 6, RoundingMode.HALF_UP);
        BigDecimal profitableRate = BigDecimal.valueOf(metrics.profitableCount).divide(count, 6, RoundingMode.HALF_UP);
        return qualifiedRate.multiply(new BigDecimal("30"))
                .add(profitableRate.multiply(new BigDecimal("15")))
                .add(clip(metrics.averageReturn, 10).multiply(new BigDecimal("2")))
                .add(clip(metrics.averageExcess, 10).multiply(new BigDecimal("1.5")))
                .subtract(metrics.averageDrawdown.abs().multiply(new BigDecimal("0.5")));
    }

    private boolean hasExcessiveDrawdown(List<RollingBacktestWindowVO> windows) {
        for (RollingBacktestWindowVO window : windows) {
            if (value(window.getMaxDrawdownPct()).abs().compareTo(new BigDecimal("15")) > 0) return true;
        }
        return false;
    }

    private Integer bestPerturbedBuyScore(List<RollingBacktestSensitivityVO> values) {
        RollingBacktestSensitivityVO best = null;
        for (RollingBacktestSensitivityVO item : values) {
            if ("BASE".equals(item.getScenarioCode())) continue;
            if (best == null || value(item.getAverageReturnPct()).compareTo(value(best.getAverageReturnPct())) > 0) best = item;
        }
        return best == null ? null : best.getBuyScore();
    }

    private void diversify(QuantFactorConfigEntity config) {
        int[] weights = weights(config);
        int min = 0, max = 0;
        for (int index = 1; index < 5; index++) {
            if (weights[index] < weights[min]) min = index;
            if (weights[index] > weights[max]) max = index;
        }
        int amount = Math.min(2, Math.max(0, weights[max] - Math.max(MIN_TECHNICAL_WEIGHT, weights[min])));
        weights[max] -= amount;
        weights[min] += amount;
        applyWeights(config, weights);
    }

    private QuantFactorConfigEntity enforceTechnicalFloor(QuantFactorConfigEntity source) {
        QuantFactorConfigEntity result = copy(source);
        int[] weights = weights(result);
        for (int target = 0; target < 5; target++) {
            while (weights[target] < MIN_TECHNICAL_WEIGHT) {
                int donor = largestDonor(weights, target);
                if (donor < 0) break;
                int floor = donor < 5 ? MIN_TECHNICAL_WEIGHT : 0;
                int amount = Math.min(MIN_TECHNICAL_WEIGHT - weights[target], weights[donor] - floor);
                weights[target] += amount;
                weights[donor] -= amount;
            }
        }
        applyWeights(result, weights);
        return result;
    }

    private int largestDonor(int[] weights, int excluded) {
        int donor = -1, available = 0;
        for (int index = 0; index < weights.length; index++) {
            if (index == excluded) continue;
            int floor = index < 5 ? MIN_TECHNICAL_WEIGHT : 0;
            if (weights[index] - floor > available) {
                donor = index;
                available = weights[index] - floor;
            }
        }
        return donor;
    }

    private void transferFromBestDonor(QuantFactorConfigEntity config, int target, int amount, int targetMax, int... donors) {
        for (int donor : donors) {
            int[] before = weights(config);
            transfer(config, amount, target, donor, targetMax);
            if (weights(config)[target] > before[target]) return;
        }
    }

    private void transfer(QuantFactorConfigEntity config, int amount, int target, int donor, int targetMax) {
        int[] weights = weights(config);
        int donorFloor = donor < 5 ? MIN_TECHNICAL_WEIGHT : 0;
        int actual = Math.max(0, Math.min(amount, Math.min(targetMax - weights[target], weights[donor] - donorFloor)));
        weights[target] += actual;
        weights[donor] -= actual;
        applyWeights(config, weights);
    }

    private void addCandidate(List<Candidate> result, Set<String> keys, String type, String issue, String reason,
                              String expectedEffect, QuantFactorConfigEntity current, QuantFactorConfigEntity proposed) {
        if (sameConfig(current, proposed) || !keys.add(configKey(proposed))) return;
        result.add(new Candidate(type, issue, reason, expectedEffect, describeChanges(current, proposed), proposed));
    }

    private List<String> describeChanges(QuantFactorConfigEntity from, QuantFactorConfigEntity to) {
        List<String> changes = new ArrayList<>();
        String[] names = {"趋势权重", "动量权重", "量价权重", "风险权重", "稳定性权重", "基本面权重"};
        int[] before = weights(from), after = weights(to);
        for (int index = 0; index < names.length; index++) {
            if (before[index] != after[index]) changes.add(names[index] + " " + before[index] + " -> " + after[index]);
        }
        addChange(changes, "买入分数", from.getBuyScore(), to.getBuyScore());
        addChange(changes, "最大持有天数", from.getMaxHoldingDays(), to.getMaxHoldingDays());
        if (from.getAtrStopMultiplier().compareTo(to.getAtrStopMultiplier()) != 0) {
            changes.add("ATR止损 " + from.getAtrStopMultiplier() + " -> " + to.getAtrStopMultiplier());
        }
        return changes;
    }

    private void addChange(List<String> changes, String name, Integer from, Integer to) {
        if (!from.equals(to)) changes.add(name + " " + from + " -> " + to);
    }

    private int[] weights(QuantFactorConfigEntity config) {
        return new int[]{config.getTrendWeight(), config.getMomentumWeight(), config.getVolumeWeight(),
                config.getRiskWeight(), config.getStabilityWeight(), config.getFundamentalWeight()};
    }

    private void applyWeights(QuantFactorConfigEntity config, int[] weights) {
        config.setTrendWeight(weights[0]); config.setMomentumWeight(weights[1]); config.setVolumeWeight(weights[2]);
        config.setRiskWeight(weights[3]); config.setStabilityWeight(weights[4]); config.setFundamentalWeight(weights[5]);
    }

    private boolean sameConfig(QuantFactorConfigEntity left, QuantFactorConfigEntity right) {
        return configKey(left).equals(configKey(right));
    }

    private String configKey(QuantFactorConfigEntity config) {
        return Arrays.toString(weights(config)) + '|' + config.getBuyScore() + '|' + config.getMaxHoldingDays()
                + '|' + config.getAtrStopMultiplier();
    }

    private QuantFactorConfigEntity copy(QuantFactorConfigEntity source) {
        return SmartBeanUtil.copy(source, QuantFactorConfigEntity.class);
    }

    private BigDecimal average(BigDecimal total, int count) {
        return count == 0 ? BigDecimal.ZERO : total.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP);
    }

    private BigDecimal value(BigDecimal value) { return value == null ? BigDecimal.ZERO : value; }
    private BigDecimal clip(BigDecimal value, int limit) {
        BigDecimal bound = BigDecimal.valueOf(limit);
        return value.max(bound.negate()).min(bound);
    }
    private String signed(BigDecimal value) { return (value.signum() > 0 ? "+" : "") + value; }

    @Data
    @AllArgsConstructor
    public static class Candidate {
        private String type;
        private String issue;
        private String reason;
        private String expectedEffect;
        private List<String> adjustments;
        private QuantFactorConfigEntity proposedConfig;
    }

    @Data
    @AllArgsConstructor
    public static class Assessment {
        private boolean accepted;
        private BigDecimal scoreImprovement;
        private String summary;
    }

    @AllArgsConstructor
    private static class Metrics {
        private int windowCount;
        private int profitableCount;
        private int qualifiedCount;
        private BigDecimal averageReturn;
        private BigDecimal averageExcess;
        private BigDecimal averageDrawdown;
    }
}
