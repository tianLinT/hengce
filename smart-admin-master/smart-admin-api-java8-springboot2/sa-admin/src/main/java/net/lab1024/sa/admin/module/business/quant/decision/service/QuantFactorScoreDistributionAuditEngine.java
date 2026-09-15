package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 审计因子标准化后的覆盖、区分度和边界饱和，只提供诊断结论。 */
class QuantFactorScoreDistributionAuditEngine {

    private static final int MIN_OBSERVATIONS = 100;
    private static final BigDecimal MIN_COVERAGE_PCT = new BigDecimal("70.00");
    private static final BigDecimal MAX_BOUNDARY_RATE_PCT = new BigDecimal("80.00");
    private static final BigDecimal MIN_STANDARD_DEVIATION_PCT = new BigDecimal("5.00");
    private static final BigDecimal MIN_PERCENTILE_SPREAD_PCT = new BigDecimal("10.00");
    private static final int MIN_DISTINCT_SCORES = 5;
    private static final List<String> FACTOR_CODES = Collections.unmodifiableList(Arrays.asList(
            "TREND", "MOMENTUM", "VOLUME", "RISK", "STABILITY", "FUNDAMENTAL"));

    List<FactorLayerValidationResultVO.FactorScoreDistributionAuditVO> audit(
            List<Map<String, Integer>> scoreRows, List<Map<String, Integer>> maximumRows) {
        int total = Math.max(size(scoreRows), size(maximumRows));
        List<FactorLayerValidationResultVO.FactorScoreDistributionAuditVO> result = new ArrayList<>();
        for (String factorCode : FACTOR_CODES) {
            result.add(auditFactor(factorCode, total, scoreRows, maximumRows));
        }
        return result;
    }

    private FactorLayerValidationResultVO.FactorScoreDistributionAuditVO auditFactor(
            String factorCode, int total, List<Map<String, Integer>> scoreRows,
            List<Map<String, Integer>> maximumRows) {
        FactorLayerValidationResultVO.FactorScoreDistributionAuditVO result =
                new FactorLayerValidationResultVO.FactorScoreDistributionAuditVO();
        result.setFactorCode(factorCode);
        result.setFactorName(factorName(factorCode));
        result.setTotalObservationCount(total);
        List<BigDecimal> normalized = new ArrayList<>();
        Set<BigDecimal> distinct = new HashSet<>();
        int missing = 0;
        int invalid = 0;
        int boundary = 0;
        for (int index = 0; index < total; index++) {
            Integer score = valueAt(scoreRows, index, factorCode);
            Integer maximum = valueAt(maximumRows, index, factorCode);
            if (score == null || maximum == null || maximum <= 0) {
                missing++;
                continue;
            }
            if (score < 0 || score > maximum) {
                invalid++;
                continue;
            }
            BigDecimal percentage = BigDecimal.valueOf(score)
                    .multiply(BigDecimal.valueOf(100))
                    .divide(BigDecimal.valueOf(maximum), 6, RoundingMode.HALF_UP);
            normalized.add(percentage);
            distinct.add(percentage.setScale(4, RoundingMode.HALF_UP));
            if (percentage.compareTo(new BigDecimal("5")) <= 0
                    || percentage.compareTo(new BigDecimal("95")) >= 0) {
                boundary++;
            }
        }
        Collections.sort(normalized);
        result.setAvailableObservationCount(normalized.size());
        result.setMissingObservationCount(missing);
        result.setInvalidRangeCount(invalid);
        result.setCoveragePct(percentage(normalized.size(), total));
        result.setDistinctScoreCount(distinct.size());
        result.setMeanScorePct(mean(normalized));
        result.setStandardDeviationPct(standardDeviation(normalized));
        result.setP05ScorePct(percentile(normalized, 5));
        result.setMedianScorePct(percentile(normalized, 50));
        result.setP95ScorePct(percentile(normalized, 95));
        result.setBoundaryRatePct(percentage(boundary, normalized.size()));
        decorateConclusion(result);
        return result;
    }

    private void decorateConclusion(FactorLayerValidationResultVO.FactorScoreDistributionAuditVO result) {
        int available = value(result.getAvailableObservationCount());
        if (value(result.getInvalidRangeCount()) > 0) {
            result.setStatus("INVALID_RANGE");
            result.setConclusion("存在低于0或高于因子满分的记录，应先修复评分边界或历史脏数据。");
        } else if (available < MIN_OBSERVATIONS) {
            result.setStatus("INSUFFICIENT");
            result.setConclusion("有效标准化分数少于100条，只记录分布，不据此调整权重。");
        } else if (decimal(result.getCoveragePct()).compareTo(MIN_COVERAGE_PCT) < 0) {
            result.setStatus("LOW_COVERAGE");
            result.setConclusion("有效标准化分数覆盖低于70%，当前分布不能代表完整股票池。");
        } else if (decimal(result.getBoundaryRatePct()).compareTo(MAX_BOUNDARY_RATE_PCT) >= 0) {
            result.setStatus("SATURATED");
            result.setConclusion("至少80%的分数集中在0至5或95至100边界，需复核分段阈值是否饱和。");
        } else if (value(result.getDistinctScoreCount()) < MIN_DISTINCT_SCORES
                || decimal(result.getStandardDeviationPct()).compareTo(MIN_STANDARD_DEVIATION_PCT) < 0
                || decimal(result.getP95ScorePct()).subtract(decimal(result.getP05ScorePct()))
                .compareTo(MIN_PERCENTILE_SPREAD_PCT) < 0) {
            result.setStatus("LOW_VARIANCE");
            result.setConclusion("因子分数区分度不足，需复核标准化区间、缺失值回退和离散打分档位。");
        } else {
            result.setStatus("HEALTHY");
            result.setConclusion("覆盖、区分度和边界分布未发现明显标准化异常，仍需结合方向证据复核。");
        }
    }

    private Integer valueAt(List<Map<String, Integer>> rows, int index, String factorCode) {
        if (rows == null || index >= rows.size() || rows.get(index) == null) return null;
        return rows.get(index).get(factorCode);
    }

    private BigDecimal mean(List<BigDecimal> values) {
        if (values.isEmpty()) return BigDecimal.ZERO.setScale(2);
        BigDecimal total = BigDecimal.ZERO;
        for (BigDecimal value : values) total = total.add(value);
        return total.divide(BigDecimal.valueOf(values.size()), 2, RoundingMode.HALF_UP);
    }

    private BigDecimal standardDeviation(List<BigDecimal> values) {
        if (values.isEmpty()) return BigDecimal.ZERO.setScale(2);
        double mean = values.stream().mapToDouble(BigDecimal::doubleValue).average().orElse(0D);
        double variance = values.stream().mapToDouble(value -> {
            double delta = value.doubleValue() - mean;
            return delta * delta;
        }).average().orElse(0D);
        return BigDecimal.valueOf(Math.sqrt(variance)).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal percentile(List<BigDecimal> values, int percentile) {
        if (values.isEmpty()) return BigDecimal.ZERO.setScale(2);
        int index = Math.max(0, Math.min(values.size() - 1,
                (int) Math.ceil(percentile / 100D * values.size()) - 1));
        return values.get(index).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal percentage(int numerator, int denominator) {
        if (denominator <= 0) return BigDecimal.ZERO.setScale(2);
        return BigDecimal.valueOf(Math.max(0, numerator)).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP);
    }

    private BigDecimal decimal(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private int size(List<?> values) {
        return values == null ? 0 : values.size();
    }

    private int value(Integer value) {
        return value == null ? 0 : value;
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
}
