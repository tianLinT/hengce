package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** 汇总多持有周期因子方向，只提供审计结论，不修改配置或权重。 */
class QuantFactorDirectionAuditEngine {

    private static final int MIN_VALID_DATES = 40;
    private static final int MIN_OBSERVATIONS = 100;
    private static final int RECENT_WINDOW_DAYS = 60;
    private static final int LONG_TERM_WINDOW_DAYS = 252;
    private static final BigDecimal DIRECTION_THRESHOLD = new BigDecimal("0.0100");
    private static final List<String> FACTOR_CODES = Collections.unmodifiableList(Arrays.asList(
            "TREND", "MOMENTUM", "VOLUME", "RISK", "STABILITY", "FUNDAMENTAL"));

    List<FactorLayerValidationResultVO.FactorDirectionAuditVO> audit(
            List<FactorLayerValidationResultVO.HorizonValidationVO> horizons) {
        List<FactorLayerValidationResultVO.FactorDirectionAuditVO> result = new ArrayList<>();
        for (String factorCode : FACTOR_CODES) {
            result.add(auditFactor(factorCode, horizons));
        }
        return result;
    }

    private FactorLayerValidationResultVO.FactorDirectionAuditVO auditFactor(
            String factorCode, List<FactorLayerValidationResultVO.HorizonValidationVO> horizons) {
        FactorLayerValidationResultVO.FactorDirectionAuditVO result =
                new FactorLayerValidationResultVO.FactorDirectionAuditVO();
        result.setFactorCode(factorCode);
        result.setFactorName(factorName(factorCode));
        int evidence = 0;
        int positive = 0;
        int negative = 0;
        int mixed = 0;
        int recentWindows = 0;
        int recentNegativeWindows = 0;
        BigDecimal recentRankIcSum = BigDecimal.ZERO;
        int longTermWindows = 0;
        BigDecimal longTermRankIcSum = BigDecimal.ZERO;
        int reversalEvaluated = 0;
        int reversalQualified = 0;
        if (horizons != null) {
            for (FactorLayerValidationResultVO.HorizonValidationVO horizon : horizons) {
                FactorLayerValidationResultVO.FactorLayerItemVO item = findFactor(horizon, factorCode);
                if (!hasHorizonEvidence(item)) continue;
                evidence++;
                BigDecimal spread = item.getNetSpreadPct() == null ? item.getSpreadPct() : item.getNetSpreadPct();
                int rankDirection = item.getRankIcMean().signum();
                int spreadDirection = spread.signum();
                if (rankDirection > 0 && spreadDirection > 0) positive++;
                else if (rankDirection < 0 && spreadDirection < 0) negative++;
                else mixed++;
                if (item.getSpreadPct() != null && item.getTransactionCostPct() != null) {
                    reversalEvaluated++;
                    BigDecimal reversedNetSpread = item.getSpreadPct().negate()
                            .subtract(item.getTransactionCostPct().multiply(BigDecimal.valueOf(2)));
                    if (item.getRankIcMean().signum() < 0 && reversedNetSpread.signum() > 0) {
                        reversalQualified++;
                    }
                }
                if (item.getRankIcWindows() == null) continue;
                for (FactorLayerValidationResultVO.RankIcWindowVO window : item.getRankIcWindows()) {
                    if (!hasWindowEvidence(window)) continue;
                    if (value(window.getWindowDays()) == RECENT_WINDOW_DAYS) {
                        recentWindows++;
                        recentRankIcSum = recentRankIcSum.add(window.getRankIcMean());
                        if (window.getRankIcMean().signum() < 0) recentNegativeWindows++;
                    } else if (value(window.getWindowDays()) == LONG_TERM_WINDOW_DAYS) {
                        longTermWindows++;
                        longTermRankIcSum = longTermRankIcSum.add(window.getRankIcMean());
                    }
                }
            }
        }
        result.setEvidenceHorizonCount(evidence);
        result.setPositiveHorizonCount(positive);
        result.setNegativeHorizonCount(negative);
        result.setMixedHorizonCount(mixed);
        result.setRecentWindowCount(recentWindows);
        result.setRecentNegativeWindowCount(recentNegativeWindows);
        result.setLongTermWindowCount(longTermWindows);
        result.setRecentRankIcMean(average(recentRankIcSum, recentWindows));
        result.setLongTermRankIcMean(average(longTermRankIcSum, longTermWindows));
        result.setRecentDirection(direction(result.getRecentRankIcMean(), recentWindows));
        result.setLongTermDirection(direction(result.getLongTermRankIcMean(), longTermWindows));
        result.setDirectionConsistency(directionConsistency(
                result.getRecentDirection(), result.getLongTermDirection()));
        result.setReversalEvaluatedHorizonCount(reversalEvaluated);
        result.setReversalQualifiedHorizonCount(reversalQualified);
        decorateReversalConclusion(result);
        decorateConclusion(result);
        decorateDiagnosticStatus(result);
        return result;
    }

    private void decorateDiagnosticStatus(FactorLayerValidationResultVO.FactorDirectionAuditVO result) {
        if (value(result.getEvidenceHorizonCount()) < 2
                || "INSUFFICIENT".equals(result.getDirectionConsistency())) {
            result.setDiagnosticStatus("INSUFFICIENT");
        } else if ("CONSISTENT_POSITIVE".equals(result.getDirectionConsistency())
                && value(result.getPositiveHorizonCount()) >= 2) {
            result.setDiagnosticStatus("POSITIVE");
        } else if ("CONSISTENT_NEGATIVE".equals(result.getDirectionConsistency())
                || value(result.getNegativeHorizonCount()) >= 2) {
            result.setDiagnosticStatus("REVERSED");
        } else {
            result.setDiagnosticStatus("INEFFECTIVE");
        }
    }

    private String directionConsistency(String recent, String longTerm) {
        if ("INSUFFICIENT".equals(recent) || "INSUFFICIENT".equals(longTerm)) return "INSUFFICIENT";
        if ("POSITIVE".equals(recent) && "POSITIVE".equals(longTerm)) return "CONSISTENT_POSITIVE";
        if ("NEGATIVE".equals(recent) && "NEGATIVE".equals(longTerm)) return "CONSISTENT_NEGATIVE";
        if (("POSITIVE".equals(recent) && "NEGATIVE".equals(longTerm))
                || ("NEGATIVE".equals(recent) && "POSITIVE".equals(longTerm))) return "DIVERGED";
        return "WEAK";
    }

    private String direction(BigDecimal rankIc, int windowCount) {
        if (rankIc == null || windowCount < 2) return "INSUFFICIENT";
        if (rankIc.compareTo(DIRECTION_THRESHOLD) >= 0) return "POSITIVE";
        if (rankIc.compareTo(DIRECTION_THRESHOLD.negate()) <= 0) return "NEGATIVE";
        return "NEUTRAL";
    }

    private BigDecimal average(BigDecimal sum, int count) {
        return count <= 0 ? null : sum.divide(BigDecimal.valueOf(count), 4, RoundingMode.HALF_UP);
    }

    private void decorateReversalConclusion(FactorLayerValidationResultVO.FactorDirectionAuditVO result) {
        int evaluated = value(result.getReversalEvaluatedHorizonCount());
        int qualified = value(result.getReversalQualifiedHorizonCount());
        if (evaluated < 2) {
            result.setReversalStatus("NOT_EVALUATED");
            result.setReversalConclusion("可复算简单反向扣费收益的预测周期少于2个，不作方向判断。");
        } else if (qualified == evaluated) {
            result.setReversalStatus("CONSISTENT_ECONOMIC");
            result.setReversalConclusion("简单反向在全部可评估周期的RankIC和扣费净高低差均为正，可进入独立挑战者验证，但不能直接修改生产评分。");
        } else if (qualified > 0) {
            result.setReversalStatus("PARTIAL");
            result.setReversalConclusion("简单反向仅在部分预测周期覆盖交易成本，需要重新设计连续因子，不能直接整体反转。");
        } else {
            result.setReversalStatus("NOT_ECONOMIC");
            result.setReversalConclusion("简单反向没有任何预测周期同时满足正RankIC和正扣费净高低差，不支持直接反转。");
        }
    }

    private boolean hasHorizonEvidence(FactorLayerValidationResultVO.FactorLayerItemVO item) {
        if (item == null || value(item.getValidDateCount()) < MIN_VALID_DATES
                || value(item.getObservationCount()) < MIN_OBSERVATIONS || item.getRankIcMean() == null) {
            return false;
        }
        return item.getNetSpreadPct() != null || item.getSpreadPct() != null;
    }

    private boolean hasWindowEvidence(FactorLayerValidationResultVO.RankIcWindowVO window) {
        if (window == null || window.getRankIcMean() == null) return false;
        int windowDays = value(window.getWindowDays());
        int minimum = windowDays >= 252 ? 160 : windowDays >= 120 ? 80 : 40;
        return value(window.getValidDateCount()) >= minimum;
    }

    private void decorateConclusion(FactorLayerValidationResultVO.FactorDirectionAuditVO result) {
        int evidence = value(result.getEvidenceHorizonCount());
        int negative = value(result.getNegativeHorizonCount());
        int positive = value(result.getPositiveHorizonCount());
        int recentNegative = value(result.getRecentNegativeWindowCount());
        if (evidence < 2) {
            result.setStatus("INSUFFICIENT");
            result.setWeightIncreaseAllowed(false);
            result.setConclusion("有效持有周期少于2个，仅记录结果，不据此调整权重。");
        } else if (negative >= 2 || (negative > 0 && recentNegative >= 2)) {
            result.setStatus("NEGATIVE");
            result.setWeightIncreaseAllowed(false);
            result.setConclusion("多个持有周期或近期窗口同时为负，禁止升权；应先做独立方向挑战者验证，再决定反转或淘汰。");
        } else if (positive == evidence && recentNegative == 0) {
            result.setStatus("CONSISTENT_POSITIVE");
            result.setWeightIncreaseAllowed(true);
            result.setConclusion("各有效持有周期方向一致为正，可保留进入后续样本外验证。");
        } else {
            result.setStatus("MIXED");
            result.setWeightIncreaseAllowed(false);
            result.setConclusion("不同持有周期或近期窗口方向不一致，保持观察且不自动升权。");
        }
    }

    private FactorLayerValidationResultVO.FactorLayerItemVO findFactor(
            FactorLayerValidationResultVO.HorizonValidationVO horizon, String factorCode) {
        if (horizon == null || horizon.getFactors() == null) return null;
        for (FactorLayerValidationResultVO.FactorLayerItemVO item : horizon.getFactors()) {
            if (item != null && factorCode.equalsIgnoreCase(item.getFactorCode())) return item;
        }
        return null;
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

    private int value(Integer value) {
        return value == null ? 0 : value;
    }
}
