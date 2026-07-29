package net.lab1024.sa.admin.module.business.quant.decision.service;

import lombok.AllArgsConstructor;
import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.BatchBacktestResultVO;
import net.lab1024.sa.base.common.util.SmartBeanUtil;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 策略参数候选生成与留出区验证规则。
 *
 * <p>自动调参仅做小步、守恒的权重迁移，技术因子不会被自动降到5以下。
 * 候选参数必须在时间后段留出样本中改善目标指标，并通过收益和回撤保护条件。</p>
 */
@Service
public class QuantStrategyTuningEngine {

    public static final String DIVERSITY = "DIVERSITY";
    public static final String DRAWDOWN = "DRAWDOWN";
    public static final String PROFITABILITY = "PROFITABILITY";
    public static final String RELATIVE = "RELATIVE";
    public static final String COVERAGE = "COVERAGE";
    private static final int MIN_AUTO_TECHNICAL_WEIGHT = 5;

    public List<Candidate> generateCandidates(BatchBacktestResultVO result, QuantFactorConfigEntity current) {
        List<Candidate> candidates = new ArrayList<>();
        Set<String> configKeys = new HashSet<>();
        QuantFactorConfigEntity bounded = enforceTechnicalFloor(current);
        if (!sameConfig(current, bounded)) {
            addCandidate(candidates, configKeys, DIVERSITY, "因子权重退化",
                    "存在被自动调整到低于5分的技术因子，组合已经失去必要的因子分散。",
                    "恢复最低技术因子暴露，降低单一因子和参数边界过拟合风险", current, bounded);
        }

        if (result.getAverageMaxDrawdownPct().abs().compareTo(new BigDecimal("15")) > 0) {
            QuantFactorConfigEntity riskFirst = copy(bounded);
            transfer(riskFirst, 3, 3, 1, 40);
            riskFirst.setMaxHoldingDays(Math.max(5, riskFirst.getMaxHoldingDays() - 3));
            addCandidate(candidates, configKeys, DRAWDOWN, "回撤偏大",
                    "平均最大回撤为" + result.getAverageMaxDrawdownPct() + "% ，超过15%参考线。",
                    "提高风险约束并缩短弱势持仓时间", current, riskFirst);

            QuantFactorConfigEntity tighterExit = copy(bounded);
            transfer(tighterExit, 3, 3, 0, 40);
            tighterExit.setAtrStopMultiplier(tighterExit.getAtrStopMultiplier()
                    .subtract(new BigDecimal("0.2")).max(new BigDecimal("1.5")));
            addCandidate(candidates, configKeys, DRAWDOWN, "回撤偏大",
                    "平均最大回撤为" + result.getAverageMaxDrawdownPct() + "% ，超过15%参考线。",
                    "提高风险权重并适度收紧ATR退出距离", current, tighterExit);
        }

        if (result.getProfitableRatePct().compareTo(new BigDecimal("55")) < 0
                || result.getMedianStrategyReturnPct().signum() <= 0) {
            QuantFactorConfigEntity trendConfirmation = copy(bounded);
            trendConfirmation.setBuyScore(Math.min(90, trendConfirmation.getBuyScore() + 2));
            transferFromBestDonor(trendConfirmation, 0, 3, 50, 1, 2, 4);
            addCandidate(candidates, configKeys, PROFITABILITY, "盈利稳定性不足",
                    "盈利比例为" + result.getProfitableRatePct() + "% ，收益中位数为" + result.getMedianStrategyReturnPct() + "% 。",
                    "收紧入场并加强趋势确认，减少弱信号交易", current, trendConfirmation);

            QuantFactorConfigEntity stableConfirmation = copy(bounded);
            stableConfirmation.setBuyScore(Math.min(90, stableConfirmation.getBuyScore() + 1));
            transferFromBestDonor(stableConfirmation, 4, 3, 35, 1, 2, 0);
            addCandidate(candidates, configKeys, PROFITABILITY, "盈利稳定性不足",
                    "盈利比例为" + result.getProfitableRatePct() + "% ，收益中位数为" + result.getMedianStrategyReturnPct() + "% 。",
                    "提高走势连续性要求，过滤依赖少数脉冲上涨的信号", current, stableConfirmation);
        }

        if (result.getOutperformRatePct().compareTo(new BigDecimal("60")) < 0
                || result.getAverageExcessReturnPct().signum() <= 0) {
            QuantFactorConfigEntity relativeTrend = copy(bounded);
            transferFromBestDonor(relativeTrend, 0, 3, 50, 1, 2, 4);
            transferFromBestDonor(relativeTrend, 4, 2, 35, 2, 1, 3);
            addCandidate(candidates, configKeys, RELATIVE, "相对基准表现不足",
                    "跑赢比例为" + result.getOutperformRatePct() + "% ，平均超额收益为" + result.getAverageExcessReturnPct() + "% 。",
                    "提高持续趋势与稳定性要求，降低短期脉冲影响", current, relativeTrend);
        }

        if (result.getSuccessCount() > 0 && noTradeRate(result).compareTo(new BigDecimal("40")) >= 0) {
            QuantFactorConfigEntity widerCoverage = copy(bounded);
            widerCoverage.setBuyScore(Math.max(widerCoverage.getHoldScore() + 3, widerCoverage.getBuyScore() - 2));
            widerCoverage.setCooldownDays(Math.max(0, widerCoverage.getCooldownDays() - 1));
            addCandidate(candidates, configKeys, COVERAGE, "无交易标的过多",
                    "无交易标的占比达到" + noTradeRate(result) + "% 。",
                    "适度增加有效信号覆盖面，但不牺牲回撤保护", current, widerCoverage);
        }
        return candidates;
    }

    public Assessment assess(Candidate candidate, BatchBacktestResultVO baseline, BatchBacktestResultVO proposed) {
        if (baseline.getSuccessCount() == null || baseline.getSuccessCount() < 30
                || proposed.getSuccessCount() == null || proposed.getSuccessCount() < 30) {
            return new Assessment(false, BigDecimal.ZERO, "留出验证有效标的不足30只，候选参数不具备统计参考性");
        }
        BigDecimal scoreDelta = robustScore(proposed).subtract(robustScore(baseline)).setScale(2, RoundingMode.HALF_UP);
        boolean commonGuard = proposed.getSuccessCount() >= Math.ceil(baseline.getSuccessCount() * 0.9)
                && proposed.getMedianStrategyReturnPct().compareTo(baseline.getMedianStrategyReturnPct().subtract(new BigDecimal("0.30"))) >= 0
                && proposed.getAverageExcessReturnPct().compareTo(baseline.getAverageExcessReturnPct().subtract(new BigDecimal("0.50"))) >= 0
                && proposed.getAverageMaxDrawdownPct().abs().compareTo(baseline.getAverageMaxDrawdownPct().abs().add(new BigDecimal("1.50"))) <= 0
                && proposed.getProfitableRatePct().compareTo(baseline.getProfitableRatePct().subtract(new BigDecimal("3"))) >= 0;
        boolean targetImproved;
        if (DRAWDOWN.equals(candidate.getType())) {
            targetImproved = baseline.getAverageMaxDrawdownPct().abs().subtract(proposed.getAverageMaxDrawdownPct().abs())
                    .compareTo(new BigDecimal("0.50")) >= 0;
        } else if (RELATIVE.equals(candidate.getType())) {
            targetImproved = proposed.getOutperformRatePct().subtract(baseline.getOutperformRatePct()).compareTo(new BigDecimal("1")) >= 0
                    || proposed.getAverageExcessReturnPct().subtract(baseline.getAverageExcessReturnPct()).compareTo(new BigDecimal("0.10")) >= 0;
        } else if (COVERAGE.equals(candidate.getType())) {
            targetImproved = noTradeRate(baseline).subtract(noTradeRate(proposed)).compareTo(new BigDecimal("3")) >= 0;
        } else if (DIVERSITY.equals(candidate.getType())) {
            targetImproved = scoreDelta.signum() >= 0;
        } else {
            targetImproved = proposed.getProfitableRatePct().subtract(baseline.getProfitableRatePct()).compareTo(new BigDecimal("1")) >= 0
                    || proposed.getMedianStrategyReturnPct().subtract(baseline.getMedianStrategyReturnPct()).compareTo(new BigDecimal("0.10")) >= 0;
        }
        boolean accepted = commonGuard && targetImproved && scoreDelta.compareTo(new BigDecimal("0.25")) >= 0;
        String summary = "时间后段验证：综合得分" + signed(scoreDelta)
                + "，盈利比例 " + baseline.getProfitableRatePct() + "% -> " + proposed.getProfitableRatePct() + "%"
                + "，收益中位数 " + baseline.getMedianStrategyReturnPct() + "% -> " + proposed.getMedianStrategyReturnPct() + "%"
                + "，平均超额 " + baseline.getAverageExcessReturnPct() + "% -> " + proposed.getAverageExcessReturnPct() + "%"
                + "，平均回撤 " + baseline.getAverageMaxDrawdownPct() + "% -> " + proposed.getAverageMaxDrawdownPct() + "%";
        if (!accepted) summary += "；未同时满足目标改善和风险保护条件";
        return new Assessment(accepted, scoreDelta, summary);
    }

    private BigDecimal robustScore(BatchBacktestResultVO value) {
        BigDecimal noTradeRate = noTradeRate(value);
        return value.getProfitableRatePct().multiply(new BigDecimal("0.25"))
                .add(value.getOutperformRatePct().multiply(new BigDecimal("0.20")))
                .add(clip(value.getMedianStrategyReturnPct(), 10).multiply(new BigDecimal("2.0")))
                .add(clip(value.getAverageExcessReturnPct(), 10).multiply(new BigDecimal("1.5")))
                .add(clip(value.getTrimmedAverageStrategyReturnPct(), 10))
                .subtract(value.getAverageMaxDrawdownPct().abs().multiply(new BigDecimal("0.60")))
                .subtract(noTradeRate.multiply(new BigDecimal("0.08")));
    }

    private BigDecimal clip(BigDecimal value, int limit) {
        BigDecimal bound = BigDecimal.valueOf(limit);
        return value.max(bound.negate()).min(bound);
    }

    private BigDecimal noTradeRate(BatchBacktestResultVO result) {
        if (result.getSuccessCount() == null || result.getSuccessCount() == 0) return BigDecimal.ZERO;
        return BigDecimal.valueOf(result.getNoTradeCount() * 100L)
                .divide(BigDecimal.valueOf(result.getSuccessCount()), 2, RoundingMode.HALF_UP);
    }

    private void addCandidate(List<Candidate> result, Set<String> keys, String type, String issue, String reason,
                              String expectedEffect, QuantFactorConfigEntity current, QuantFactorConfigEntity proposed) {
        if (sameConfig(current, proposed)) return;
        String key = configKey(proposed);
        if (!keys.add(key)) return;
        result.add(new Candidate(type, issue, reason, expectedEffect, describeChanges(current, proposed), proposed));
    }

    private QuantFactorConfigEntity enforceTechnicalFloor(QuantFactorConfigEntity source) {
        QuantFactorConfigEntity result = copy(source);
        int[] weights = weights(result);
        for (int target = 0; target < 5; target++) {
            while (weights[target] < MIN_AUTO_TECHNICAL_WEIGHT) {
                int donor = -1;
                int available = 0;
                for (int index = 0; index < weights.length; index++) {
                    if (index == target) continue;
                    int floor = index < 5 ? MIN_AUTO_TECHNICAL_WEIGHT : 0;
                    int currentAvailable = weights[index] - floor;
                    if (currentAvailable > available) {
                        available = currentAvailable;
                        donor = index;
                    }
                }
                if (donor < 0) break;
                int amount = Math.min(MIN_AUTO_TECHNICAL_WEIGHT - weights[target], available);
                weights[target] += amount;
                weights[donor] -= amount;
            }
        }
        applyWeights(result, weights);
        return result;
    }

    private void transferFromBestDonor(QuantFactorConfigEntity config, int target, int amount, int targetMax, int... donors) {
        for (int donor : donors) {
            int before = weights(config)[target];
            transfer(config, amount, target, donor, targetMax);
            if (weights(config)[target] > before) return;
        }
    }

    private void transfer(QuantFactorConfigEntity config, int amount, int target, int donor, int targetMax) {
        int[] weights = weights(config);
        int donorFloor = donor < 5 ? MIN_AUTO_TECHNICAL_WEIGHT : 0;
        int actual = Math.max(0, Math.min(amount, Math.min(targetMax - weights[target], weights[donor] - donorFloor)));
        weights[target] += actual;
        weights[donor] -= actual;
        applyWeights(config, weights);
    }

    private List<String> describeChanges(QuantFactorConfigEntity from, QuantFactorConfigEntity to) {
        List<String> changes = new ArrayList<>();
        String[] names = {"趋势权重", "动量权重", "量价权重", "风险权重", "稳定性权重", "基本面权重"};
        int[] before = weights(from);
        int[] after = weights(to);
        for (int index = 0; index < names.length; index++) {
            if (before[index] != after[index]) changes.add(names[index] + " " + before[index] + " -> " + after[index]);
        }
        addChange(changes, "买入分数", from.getBuyScore(), to.getBuyScore());
        addChange(changes, "最大持有天数", from.getMaxHoldingDays(), to.getMaxHoldingDays());
        addChange(changes, "卖出冷静期", from.getCooldownDays(), to.getCooldownDays());
        if (from.getAtrStopMultiplier().compareTo(to.getAtrStopMultiplier()) != 0) {
            changes.add("ATR止损 " + from.getAtrStopMultiplier() + " -> " + to.getAtrStopMultiplier());
        }
        return changes;
    }

    private void addChange(List<String> changes, String name, Integer from, Integer to) {
        if (!from.equals(to)) changes.add(name + " " + from + " -> " + to);
    }

    private boolean sameConfig(QuantFactorConfigEntity left, QuantFactorConfigEntity right) {
        return configKey(left).equals(configKey(right));
    }

    private String configKey(QuantFactorConfigEntity config) {
        return Arrays.toString(weights(config)) + '|' + config.getBuyScore() + '|' + config.getHoldScore() + '|'
                + config.getSellScore() + '|' + config.getMaxHoldingDays() + '|' + config.getCooldownDays() + '|'
                + config.getAtrStopMultiplier() + '|' + config.getAtrTakeProfitMultiplier();
    }

    private int[] weights(QuantFactorConfigEntity config) {
        return new int[]{config.getTrendWeight(), config.getMomentumWeight(), config.getVolumeWeight(),
                config.getRiskWeight(), config.getStabilityWeight(), config.getFundamentalWeight()};
    }

    private void applyWeights(QuantFactorConfigEntity config, int[] weights) {
        config.setTrendWeight(weights[0]);
        config.setMomentumWeight(weights[1]);
        config.setVolumeWeight(weights[2]);
        config.setRiskWeight(weights[3]);
        config.setStabilityWeight(weights[4]);
        config.setFundamentalWeight(weights[5]);
    }

    private QuantFactorConfigEntity copy(QuantFactorConfigEntity source) {
        return SmartBeanUtil.copy(source, QuantFactorConfigEntity.class);
    }

    private String signed(BigDecimal value) {
        return (value.signum() > 0 ? "+" : "") + value;
    }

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
}
