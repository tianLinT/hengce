package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorWeightEvidenceVO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 将横截面 RankIC 证据转换成受约束的动态因子权重。
 * 计算结果只用于观察版本，不能绕过策略验证和启用流程。
 */
public class QuantDynamicFactorWeightEngine {

    static final String METHOD_VERSION = "DYNAMIC_FACTOR_WEIGHT_V1";
    static final String CODE_VERSION = "20260828-P1A";
    private static final int MIN_FACTOR_WEIGHT = 2;
    private static final int MAX_FACTOR_WEIGHT = 40;
    private static final BigDecimal HIGH_CORRELATION = new BigDecimal("0.75");
    private static final List<String> FACTOR_CODES = Collections.unmodifiableList(Arrays.asList(
            "TREND", "MOMENTUM", "VOLUME", "RISK", "STABILITY", "FUNDAMENTAL"));

    public enum Profile {
        ROBUST(4, new BigDecimal("0.60")),
        BALANCED(6, new BigDecimal("0.80")),
        AGGRESSIVE(8, BigDecimal.ONE);

        private final int maxChange;
        private final BigDecimal response;

        Profile(int maxChange, BigDecimal response) {
            this.maxChange = maxChange;
            this.response = response;
        }
    }

    public WeightResult calculate(QuantFactorConfigEntity baseConfig,
                                  FactorLayerValidationResultVO validation,
                                  Profile profile) {
        return calculate(baseConfig, validation, profile, true);
    }

    public WeightResult calculate(QuantFactorConfigEntity baseConfig,
                                  FactorLayerValidationResultVO validation,
                                  Profile profile,
                                  boolean fundamentalWeightSearchEnabled) {
        Profile safeProfile = profile == null ? Profile.BALANCED : profile;
        LinkedHashMap<String, Integer> baseWeights = readBaseWeights(baseConfig);
        normalizeBaseWeights(baseWeights);
        Map<String, FactorLayerValidationResultVO.FactorLayerItemVO> factorMap = factorMap(validation);
        LinkedHashMap<String, FactorEvidence> calculated = new LinkedHashMap<>();
        for (String code : FACTOR_CODES) {
            FactorEvidence evidence = buildEvidence(code, factorMap.get(code));
            if ("FUNDAMENTAL".equals(code) && !fundamentalWeightSearchEnabled) {
                evidence.adjustable = false;
                evidence.status = "FROZEN_COVERAGE";
                for (FactorWeightEvidenceVO.WindowEvidenceVO window : evidence.windows) {
                    window.setAdopted(false);
                    window.setNote("基本面覆盖不足，未纳入动态权重");
                }
            }
            calculated.put(code, evidence);
        }
        applyCorrelationPenalty(calculated, validation == null ? null : validation.getCorrelations());

        List<FactorEvidence> available = new ArrayList<>();
        for (FactorEvidence item : calculated.values()) if (item.available && item.adjustable) available.add(item);
        BigDecimal meanSignal = available.isEmpty() ? BigDecimal.ZERO : available.stream()
                .map(item -> item.signal).reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(available.size()), 8, RoundingMode.HALF_UP);

        LinkedHashMap<String, Integer> weights = new LinkedHashMap<>(baseWeights);
        for (FactorEvidence item : calculated.values()) {
            int base = baseWeights.get(item.code);
            if (!item.available || !item.adjustable) {
                item.targetWeight = base;
                continue;
            }
            BigDecimal centered = item.signal.subtract(meanSignal);
            if (item.signal.signum() < 0 && centered.compareTo(item.signal) > 0) centered = item.signal;
            BigDecimal delta = centered.multiply(BigDecimal.valueOf(safeProfile.maxChange))
                    .multiply(safeProfile.response).multiply(item.shrinkage)
                    .subtract(BigDecimal.valueOf(safeProfile.maxChange).multiply(item.correlationPenalty));
            int roundedDelta = clamp(delta.setScale(0, RoundingMode.HALF_UP).intValue(),
                    -safeProfile.maxChange, safeProfile.maxChange);
            int upper = Math.min(MAX_FACTOR_WEIGHT, base + safeProfile.maxChange);
            int lower = Math.max(MIN_FACTOR_WEIGHT, base - safeProfile.maxChange);
            item.targetWeight = clamp(base + roundedDelta, lower, upper);
            weights.put(item.code, item.targetWeight);
        }
        rebalance(weights, baseWeights, calculated, safeProfile.maxChange);

        List<FactorWeightEvidenceVO> evidences = new ArrayList<>();
        for (String code : FACTOR_CODES) {
            FactorEvidence item = calculated.get(code);
            item.targetWeight = weights.get(code);
            evidences.add(toVO(item, baseWeights.get(code)));
        }
        return new WeightResult(weights, evidences);
    }

    private FactorEvidence buildEvidence(String code, FactorLayerValidationResultVO.FactorLayerItemVO source) {
        FactorEvidence result = new FactorEvidence(code, factorName(code));
        if (source == null) {
            result.status = "MISSING";
            return result;
        }
        result.netSpreadPct = decimal(source.getNetSpreadPct() == null ? source.getSpreadPct() : source.getNetSpreadPct());
        List<FactorLayerValidationResultVO.RankIcWindowVO> windows = source.getRankIcWindows() == null
                ? Collections.emptyList() : new ArrayList<>(source.getRankIcWindows());
        windows.sort(Comparator.comparing(item -> value(item.getWindowDays())));
        BigDecimal weightedSignal = BigDecimal.ZERO;
        BigDecimal adoptedWeight = BigDecimal.ZERO;
        int maximumValidDays = 0;
        for (FactorLayerValidationResultVO.RankIcWindowVO window : windows) {
            int windowDays = value(window.getWindowDays());
            int validDays = value(window.getValidDateCount());
            maximumValidDays = Math.max(maximumValidDays, validDays);
            int minimumDays = minimumDays(windowDays);
            boolean adopted = validDays >= minimumDays;
            BigDecimal weight = windowWeight(windowDays);
            result.windows.add(windowEvidence(window, adopted, minimumDays));
            if (adopted && weight.signum() > 0) {
                weightedSignal = weightedSignal.add(signal(window.getRankIcMean(), window.getIcir(),
                        window.getPositiveIcRatePct(), result.netSpreadPct).multiply(weight));
                adoptedWeight = adoptedWeight.add(weight);
            }
        }
        result.validDateCount = maximumValidDays;
        if (adoptedWeight.signum() == 0) {
            result.status = windows.isEmpty() ? "MISSING" : "INSUFFICIENT";
            return result;
        }
        result.available = true;
        result.status = "AVAILABLE";
        result.signal = weightedSignal.divide(adoptedWeight, 8, RoundingMode.HALF_UP);
        result.shrinkage = shrinkage(maximumValidDays, adoptedWeight);
        result.evidenceScore = BigDecimal.valueOf(50).add(result.signal.multiply(BigDecimal.valueOf(50)))
                .max(BigDecimal.ZERO).min(BigDecimal.valueOf(100));
        result.rankIcMean = weightedMetric(windows, adoptedWeight, Metric.RANK_IC);
        result.icir = weightedMetric(windows, adoptedWeight, Metric.ICIR);
        result.positiveIcRatePct = weightedMetric(windows, adoptedWeight, Metric.POSITIVE_RATE);
        return result;
    }

    private BigDecimal signal(BigDecimal rankIc, BigDecimal icir, BigDecimal positiveRate, BigDecimal netSpread) {
        BigDecimal icPart = clamp(decimal(rankIc).divide(new BigDecimal("0.08"), 8, RoundingMode.HALF_UP));
        BigDecimal icirPart = clamp(decimal(icir).divide(new BigDecimal("0.50"), 8, RoundingMode.HALF_UP));
        BigDecimal positivePart = clamp(decimal(positiveRate).subtract(new BigDecimal("50"))
                .divide(new BigDecimal("20"), 8, RoundingMode.HALF_UP));
        BigDecimal spreadPart = clamp(decimal(netSpread).divide(new BigDecimal("5"), 8, RoundingMode.HALF_UP));
        return icPart.multiply(new BigDecimal("0.45"))
                .add(icirPart.multiply(new BigDecimal("0.25")))
                .add(positivePart.multiply(new BigDecimal("0.15")))
                .add(spreadPart.multiply(new BigDecimal("0.15")));
    }

    private void applyCorrelationPenalty(Map<String, FactorEvidence> factors,
                                         List<FactorLayerValidationResultVO.FactorCorrelationVO> correlations) {
        if (correlations == null) return;
        for (FactorLayerValidationResultVO.FactorCorrelationVO correlation : correlations) {
            BigDecimal coefficient = decimal(correlation.getSpearmanCoefficient()).abs();
            if (coefficient.compareTo(HIGH_CORRELATION) < 0) continue;
            FactorEvidence left = factors.get(normalizeCode(correlation.getFactorA()));
            FactorEvidence right = factors.get(normalizeCode(correlation.getFactorB()));
            if (left == null || right == null || !left.available || !right.available
                    || !left.adjustable || !right.adjustable) continue;
            FactorEvidence weaker = compareStrength(left, right) <= 0 ? left : right;
            BigDecimal penalty = coefficient.subtract(HIGH_CORRELATION)
                    .divide(BigDecimal.ONE.subtract(HIGH_CORRELATION), 8, RoundingMode.HALF_UP)
                    .multiply(new BigDecimal("0.25")).min(new BigDecimal("0.25"));
            if (penalty.compareTo(weaker.correlationPenalty) > 0) weaker.correlationPenalty = penalty;
        }
    }

    private int compareStrength(FactorEvidence left, FactorEvidence right) {
        int signal = left.signal.compareTo(right.signal);
        if (signal != 0) return signal;
        return right.code.compareTo(left.code);
    }

    private void rebalance(LinkedHashMap<String, Integer> weights,
                           Map<String, Integer> baseWeights,
                           Map<String, FactorEvidence> factors,
                           int maxChange) {
        int diff = 100 - weights.values().stream().mapToInt(Integer::intValue).sum();
        if (diff == 0) return;
        List<FactorEvidence> candidates = new ArrayList<>();
        for (FactorEvidence factor : factors.values()) {
            if (factor.available && factor.adjustable) candidates.add(factor);
        }
        if (candidates.isEmpty()) for (FactorEvidence factor : factors.values()) if (factor.adjustable) candidates.add(factor);
        final boolean addWeight = diff > 0;
        candidates.sort((left, right) -> {
            int compared = addWeight ? right.signal.compareTo(left.signal) : left.signal.compareTo(right.signal);
            return compared != 0 ? compared : left.code.compareTo(right.code);
        });
        int guard = 0;
        while (diff != 0 && guard++ < 300) {
            boolean changed = false;
            for (FactorEvidence factor : candidates) {
                if (diff == 0) break;
                int current = weights.get(factor.code);
                int base = baseWeights.get(factor.code);
                int step = diff > 0 ? 1 : -1;
                int upper = Math.min(MAX_FACTOR_WEIGHT, base + maxChange);
                int lower = Math.max(MIN_FACTOR_WEIGHT, base - maxChange);
                int next = current + step;
                if (next < lower || next > upper) continue;
                weights.put(factor.code, next);
                diff -= step;
                changed = true;
            }
            if (!changed) break;
        }
    }

    private FactorWeightEvidenceVO toVO(FactorEvidence source, int baseWeight) {
        FactorWeightEvidenceVO vo = new FactorWeightEvidenceVO();
        vo.setFactorCode(source.code);
        vo.setFactorName(source.name);
        vo.setBaseWeight(baseWeight);
        vo.setRecommendedWeight(source.targetWeight);
        vo.setWeightChange(source.targetWeight - baseWeight);
        vo.setShrinkageRatioPct(scale(source.shrinkage.multiply(BigDecimal.valueOf(100))));
        vo.setValidDateCount(source.validDateCount);
        if (source.available) {
            vo.setEvidenceScore(scale(source.evidenceScore));
            vo.setRankIcMean(scale4(source.rankIcMean));
            vo.setIcir(scale4(source.icir));
            vo.setPositiveIcRatePct(scale(source.positiveIcRatePct));
            vo.setNetSpreadPct(scale(source.netSpreadPct));
        } else {
            vo.setEvidenceScore(null);
        }
        vo.setCorrelationPenaltyPct(scale(source.correlationPenalty.multiply(BigDecimal.valueOf(100))));
        vo.setEvidenceStatus(source.status);
        vo.setWindowEvidences(source.windows);
        if (!source.adjustable) {
            vo.setConclusion("最新有效财务覆盖率低于70%，保持基础权重，不参与自动调权。");
        } else if (!source.available) {
            vo.setConclusion("MISSING".equals(source.status)
                    ? "未找到滚动RankIC证据，保持基础权重。"
                    : "有效交易日不足，保持基础权重，不使用短样本追涨杀跌。");
        } else {
            String direction = vo.getWeightChange() > 0 ? "升权" : vo.getWeightChange() < 0 ? "降权" : "保持";
            String correlation = source.correlationPenalty.signum() > 0 ? "；与其他因子高度相关，已压低弱证据一方" : "";
            vo.setConclusion("RankIC/ICIR综合证据" + evidenceLevel(source.signal) + "，向基础权重收缩后" + direction
                    + (vo.getWeightChange() == 0 ? "" : Math.abs(vo.getWeightChange()) + "点") + correlation + "。");
        }
        return vo;
    }

    private FactorWeightEvidenceVO.WindowEvidenceVO windowEvidence(
            FactorLayerValidationResultVO.RankIcWindowVO source, boolean adopted, int minimumDays) {
        FactorWeightEvidenceVO.WindowEvidenceVO vo = new FactorWeightEvidenceVO.WindowEvidenceVO();
        vo.setWindowDays(source.getWindowDays());
        vo.setValidDateCount(source.getValidDateCount());
        vo.setRankIcMean(scale4(source.getRankIcMean()));
        vo.setIcir(scale4(source.getIcir()));
        vo.setPositiveIcRatePct(scale(source.getPositiveIcRatePct()));
        vo.setAdopted(adopted);
        vo.setNote(adopted ? "已纳入动态权重" : "有效交易日少于" + minimumDays + "，未纳入");
        return vo;
    }

    private BigDecimal weightedMetric(List<FactorLayerValidationResultVO.RankIcWindowVO> windows,
                                      BigDecimal adoptedWeight, Metric metric) {
        BigDecimal total = BigDecimal.ZERO;
        for (FactorLayerValidationResultVO.RankIcWindowVO window : windows) {
            int days = value(window.getWindowDays());
            if (value(window.getValidDateCount()) < minimumDays(days)) continue;
            BigDecimal weight = windowWeight(days);
            BigDecimal metricValue = metric == Metric.RANK_IC ? window.getRankIcMean()
                    : metric == Metric.ICIR ? window.getIcir() : window.getPositiveIcRatePct();
            total = total.add(decimal(metricValue).multiply(weight));
        }
        return adoptedWeight.signum() == 0 ? BigDecimal.ZERO
                : total.divide(adoptedWeight, 8, RoundingMode.HALF_UP);
    }

    private Map<String, FactorLayerValidationResultVO.FactorLayerItemVO> factorMap(
            FactorLayerValidationResultVO validation) {
        Map<String, FactorLayerValidationResultVO.FactorLayerItemVO> result = new HashMap<>();
        if (validation == null || validation.getFactors() == null) return result;
        for (FactorLayerValidationResultVO.FactorLayerItemVO item : validation.getFactors()) {
            String code = normalizeCode(item.getFactorCode());
            if (FACTOR_CODES.contains(code)) result.put(code, item);
        }
        return result;
    }

    private LinkedHashMap<String, Integer> readBaseWeights(QuantFactorConfigEntity config) {
        LinkedHashMap<String, Integer> result = new LinkedHashMap<>();
        result.put("TREND", value(config == null ? null : config.getTrendWeight()));
        result.put("MOMENTUM", value(config == null ? null : config.getMomentumWeight()));
        result.put("VOLUME", value(config == null ? null : config.getVolumeWeight()));
        result.put("RISK", value(config == null ? null : config.getRiskWeight()));
        result.put("STABILITY", value(config == null ? null : config.getStabilityWeight()));
        result.put("FUNDAMENTAL", value(config == null ? null : config.getFundamentalWeight()));
        return result;
    }

    private void normalizeBaseWeights(LinkedHashMap<String, Integer> weights) {
        int total = weights.values().stream().mapToInt(Integer::intValue).sum();
        if (total <= 0) {
            int[] defaults = {20, 15, 15, 15, 25, 10};
            for (int i = 0; i < FACTOR_CODES.size(); i++) weights.put(FACTOR_CODES.get(i), defaults[i]);
            return;
        }
        int allocated = 0;
        for (int i = 0; i < FACTOR_CODES.size(); i++) {
            String code = FACTOR_CODES.get(i);
            int normalized = i == FACTOR_CODES.size() - 1 ? 100 - allocated
                    : BigDecimal.valueOf(weights.get(code)).multiply(BigDecimal.valueOf(100))
                    .divide(BigDecimal.valueOf(total), 0, RoundingMode.HALF_UP).intValue();
            weights.put(code, normalized);
            allocated += normalized;
        }
    }

    private BigDecimal shrinkage(int maximumValidDays, BigDecimal adoptedWeight) {
        BigDecimal sample = BigDecimal.valueOf(Math.min(maximumValidDays, 252))
                .divide(BigDecimal.valueOf(252), 8, RoundingMode.HALF_UP);
        return new BigDecimal("0.35").add(sample.multiply(new BigDecimal("0.40")))
                .add(adoptedWeight.min(BigDecimal.ONE).multiply(new BigDecimal("0.25"))).min(BigDecimal.ONE);
    }

    private int minimumDays(int windowDays) {
        if (windowDays >= 252) return 160;
        if (windowDays >= 120) return 80;
        return 40;
    }

    private BigDecimal windowWeight(int windowDays) {
        if (windowDays >= 252) return new BigDecimal("0.20");
        if (windowDays >= 120) return new BigDecimal("0.30");
        if (windowDays >= 60) return new BigDecimal("0.50");
        return BigDecimal.ZERO;
    }

    private String normalizeCode(String value) {
        return value == null ? "" : value.trim().toUpperCase();
    }

    private String factorName(String code) {
        if ("TREND".equals(code)) return "趋势";
        if ("MOMENTUM".equals(code)) return "动量";
        if ("VOLUME".equals(code)) return "量价";
        if ("RISK".equals(code)) return "风险";
        if ("STABILITY".equals(code)) return "稳定性";
        if ("FUNDAMENTAL".equals(code)) return "基本面";
        return code;
    }

    private String evidenceLevel(BigDecimal signal) {
        if (signal.compareTo(new BigDecimal("0.25")) >= 0) return "较强";
        if (signal.compareTo(new BigDecimal("0.05")) >= 0) return "偏正";
        if (signal.compareTo(new BigDecimal("-0.05")) > 0) return "中性";
        if (signal.compareTo(new BigDecimal("-0.25")) > 0) return "偏弱";
        return "较弱";
    }

    private BigDecimal clamp(BigDecimal value) {
        return value.max(BigDecimal.ONE.negate()).min(BigDecimal.ONE);
    }

    private int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private int value(Integer value) {
        return value == null ? 0 : value;
    }

    private BigDecimal decimal(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private BigDecimal scale(BigDecimal value) {
        return decimal(value).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal scale4(BigDecimal value) {
        return decimal(value).setScale(4, RoundingMode.HALF_UP);
    }

    private enum Metric { RANK_IC, ICIR, POSITIVE_RATE }

    private static class FactorEvidence {
        private final String code;
        private final String name;
        private boolean available;
        private boolean adjustable = true;
        private String status = "MISSING";
        private int validDateCount;
        private BigDecimal signal = BigDecimal.ZERO;
        private BigDecimal evidenceScore = BigDecimal.ZERO;
        private BigDecimal shrinkage = BigDecimal.ZERO;
        private BigDecimal rankIcMean = BigDecimal.ZERO;
        private BigDecimal icir = BigDecimal.ZERO;
        private BigDecimal positiveIcRatePct = BigDecimal.ZERO;
        private BigDecimal netSpreadPct = BigDecimal.ZERO;
        private BigDecimal correlationPenalty = BigDecimal.ZERO;
        private int targetWeight;
        private final List<FactorWeightEvidenceVO.WindowEvidenceVO> windows = new ArrayList<>();

        private FactorEvidence(String code, String name) {
            this.code = code;
            this.name = name;
        }
    }

    public static class WeightResult {
        private final Map<String, Integer> weights;
        private final List<FactorWeightEvidenceVO> evidences;

        WeightResult(Map<String, Integer> weights, List<FactorWeightEvidenceVO> evidences) {
            this.weights = Collections.unmodifiableMap(new LinkedHashMap<>(weights));
            this.evidences = Collections.unmodifiableList(new ArrayList<>(evidences));
        }

        public Map<String, Integer> getWeights() {
            return weights;
        }

        public List<FactorWeightEvidenceVO> getEvidences() {
            return evidences;
        }
    }
}
