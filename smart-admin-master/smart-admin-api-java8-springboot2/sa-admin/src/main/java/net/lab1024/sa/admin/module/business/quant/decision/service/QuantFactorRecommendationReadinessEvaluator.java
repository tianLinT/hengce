package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantFactorRecommendationResultVO;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 在生成观察参数前统一检查数据覆盖、因子证据和严格样本外证据。 */
@Component
public class QuantFactorRecommendationReadinessEvaluator {

    static final BigDecimal MINIMUM_FINANCIAL_COVERAGE_PCT = new BigDecimal("70.00");
    static final int MINIMUM_AVAILABLE_FACTOR_COUNT = 4;
    static final int MAXIMUM_NEGATIVE_FACTOR_COUNT = 2;

    public void decorate(QuantFactorRecommendationResultVO result,
                         QuantFactorConfigEntity config,
                         FactorLayerValidationResultVO validation,
                         int listedStockCount,
                         int financialCoveredStockCount) {
        result.setListedStockCount(Math.max(0, listedStockCount));
        result.setFinancialCoveredStockCount(Math.max(0, financialCoveredStockCount));
        result.setMinimumFinancialCoveragePct(MINIMUM_FINANCIAL_COVERAGE_PCT);
        result.setFinancialCoveragePct(percentage(financialCoveredStockCount, listedStockCount));
        result.setFundamentalWeightSearchEnabled(
                result.getFinancialCoveragePct().compareTo(MINIMUM_FINANCIAL_COVERAGE_PCT) >= 0);
        result.setFundamentalWeightSearchNote(Boolean.TRUE.equals(result.getFundamentalWeightSearchEnabled())
                ? "最新有效财务覆盖率已达到70%，基本面权重搜索已启用。"
                : "最新有效财务覆盖率低于70%，基本面权重搜索保持冻结。");

        List<FactorLayerValidationResultVO.FactorLayerItemVO> factors = validation == null
                ? Collections.emptyList() : safe(validation.getFactors());
        int availableCount = 0;
        List<String> negativeFactors = new ArrayList<>();
        for (FactorLayerValidationResultVO.FactorLayerItemVO factor : factors) {
            if (factor == null || "TOTAL".equalsIgnoreCase(factor.getFactorCode())) continue;
            List<FactorLayerValidationResultVO.RankIcWindowVO> validWindows = validWindows(factor);
            if (validWindows.size() < 2) continue;
            availableCount++;
            if (isPersistentlyNegative(factor, validWindows)) {
                negativeFactors.add(factor.getFactorName() == null || factor.getFactorName().trim().isEmpty()
                        ? factor.getFactorCode() : factor.getFactorName());
            }
        }
        result.setAvailableFactorEvidenceCount(availableCount);
        result.setNegativeFactorCodes(negativeFactors);
        result.setNegativeFactorCount(negativeFactors.size());

        FactorLayerValidationResultVO.WalkForwardValidationVO walkForward = validation == null
                ? null : validation.getWalkForwardValidation();
        FactorLayerValidationResultVO.FixedHoldoutValidationVO holdout = walkForward == null
                ? null : walkForward.getFixedHoldoutValidation();
        result.setWalkForwardConclusion(walkForward == null ? null : walkForward.getConclusion());
        result.setWalkForwardWindowCount(walkForward == null ? 0 : value(walkForward.getCompletedWindowCount()));
        result.setWalkForwardQualifiedWindowCount(walkForward == null ? 0 : value(walkForward.getQualifiedWindowCount()));
        result.setTrainingStatus(holdout == null ? "MISSING" : holdout.getDevelopmentStatus());
        result.setTrainingQualified(holdout != null
                && "COMPLETED".equals(holdout.getDevelopmentStatus())
                && Boolean.TRUE.equals(holdout.getDevelopmentQualified()));
        result.setFixedHoldoutStatus(holdout == null ? "MISSING" : holdout.getStatus());
        result.setFixedHoldoutQualified(holdout != null
                && "COMPLETED".equals(holdout.getStatus())
                && Boolean.TRUE.equals(holdout.getQualified()));
        result.setWalkForwardQualified(walkForward != null
                && "READY_FOR_FORWARD".equals(walkForward.getConclusion()));

        if (value(config == null ? null : config.getFundamentalWeight()) > 0
                && result.getFinancialCoveragePct().compareTo(MINIMUM_FINANCIAL_COVERAGE_PCT) < 0) {
            add(result.getBlockingReasons(), "基本面有效覆盖率低于70%，当前基本面权重不能可靠参与推荐。");
            add(result.getNextActions(), "先补齐在市股票最新财务指标，使有效覆盖率达到70%以上。");
        } else if (result.getFinancialCoveragePct().compareTo(MINIMUM_FINANCIAL_COVERAGE_PCT) < 0) {
            add(result.getReadinessWarnings(), "基本面覆盖率低于70%；当前基本面权重为0，其他五因子可继续验证，但基本面权重搜索保持冻结。");
        }
        if (availableCount < MINIMUM_AVAILABLE_FACTOR_COUNT) {
            add(result.getBlockingReasons(), "具备至少两个有效滚动窗口的因子不足4项，证据无法支撑自动调权。");
            add(result.getNextActions(), "重新执行5/10/20日横截面分层验证，累计60/120/252日滚动证据。");
        }
        if (negativeFactors.size() > MAXIMUM_NEGATIVE_FACTOR_COUNT) {
            add(result.getBlockingReasons(), "持续负向因子超过2项，继续调权容易把失效信号包装成推荐参数。");
            add(result.getNextActions(), "先检查负向因子的方向、标准化、缺失值和行业中性处理，再重新验证。");
        }
        if (requiresContinuousStockCoverage(validation) && !hasQualifiedContinuousCoverage(validation)) {
            add(result.getBlockingReasons(), "缺少至少四年且达到90%的全市场历史状态连续覆盖证据，不能生成推荐参数候选。");
            add(result.getNextActions(), "先在标的中心补齐四年历史状态，并确认连续覆盖诊断完整且达到90%，再重新运行当前协议验证。");
        }
        if (!Boolean.TRUE.equals(result.getTrainingQualified())) {
            add(result.getBlockingReasons(), holdout == null
                    ? "缺少固定留出前训练区验收结果，不能生成观察版本候选。"
                    : "固定留出前训练区未通过，当前参数不具备候选生成资格。");
            add(result.getNextActions(), "检查训练区净高低差、净超额、RankIC、换手、回撤和行业集中度后重新验证。");
        }
        if (!Boolean.TRUE.equals(result.getFixedHoldoutQualified())) {
            add(result.getBlockingReasons(), holdout == null
                    ? "缺少最后126个有效评分日固定留出验收结果。"
                    : "最后126个有效评分日固定留出未通过，当前参数不具备前向观察资格。");
            add(result.getNextActions(), "检查固定留出的净高低差、净超额、RankIC、换手、回撤和行业集中度后重新验证。");
        }
        if (!Boolean.TRUE.equals(result.getWalkForwardQualified())) {
            add(result.getBlockingReasons(), walkForward == null
                    ? "缺少严格训练窗、隔离带和样本外窗口的 Walk-forward 结果。"
                    : Boolean.FALSE.equals(walkForward.getWeightSearchEnabled())
                    ? "财务或历史状态覆盖未达到门槛，多因子权重搜索已冻结。"
                    : "Walk-forward 结论未通过，当前参数不具备前向观察资格。");
            add(result.getNextActions(), walkForward == null
                    ? "启用严格 Walk-forward，并至少完成多个独立样本外窗口。"
                    : Boolean.FALSE.equals(walkForward.getWeightSearchEnabled())
                    ? "先完成权重搜索门禁提示的数据补齐，再重新运行当前协议验证。"
                    : "查看失败窗口的净高低差、净超额、RankIC、回撤与行业集中度，修复后重新验证。");
        }
        if (Boolean.TRUE.equals(validation == null ? null : validation.getParameterSensitivityRisk())) {
            add(result.getReadinessWarnings(), "附近参数扰动存在方向反转，当前配置对参数较敏感。");
        }
        List<String> distributionRisks = new ArrayList<>();
        if (validation != null) {
            for (FactorLayerValidationResultVO.FactorScoreDistributionAuditVO audit
                    : safe(validation.getFactorScoreDistributionAudits())) {
                if (audit == null || "HEALTHY".equals(audit.getStatus())
                        || "INSUFFICIENT".equals(audit.getStatus())) continue;
                distributionRisks.add(audit.getFactorName() == null ? audit.getFactorCode() : audit.getFactorName());
            }
        }
        if (!distributionRisks.isEmpty()) {
            add(result.getReadinessWarnings(), "因子标准化分布存在异常："
                    + String.join("、", distributionRisks) + "；需人工复核后再决定是否保留该因子。");
            add(result.getNextActions(), "检查异常因子的分数覆盖、5%/95%分位、离散度、边界饱和和越界记录。");
        }

        boolean available = result.getBlockingReasons().isEmpty();
        result.setRecommendationAvailable(available);
        result.setReadinessStatus(available ? "READY_FOR_VALIDATION" : "BLOCKED");
        result.setReadinessLabel(available ? "可生成观察版本候选" : "当前不可生成候选");
        if (available) {
            add(result.getNextActions(), "训练区、固定留出和Walk-forward已同时通过；仅可保存为观察版本，仍需前向观察和人工审核。");
        }
    }

    private List<FactorLayerValidationResultVO.RankIcWindowVO> validWindows(
            FactorLayerValidationResultVO.FactorLayerItemVO factor) {
        List<FactorLayerValidationResultVO.RankIcWindowVO> result = new ArrayList<>();
        for (FactorLayerValidationResultVO.RankIcWindowVO window : safe(factor.getRankIcWindows())) {
            int days = value(window.getWindowDays());
            int minimum = days >= 252 ? 176 : days >= 120 ? 84 : days >= 60 ? 42 : Integer.MAX_VALUE;
            if (value(window.getValidDateCount()) >= minimum) result.add(window);
        }
        return result;
    }

    private boolean isPersistentlyNegative(FactorLayerValidationResultVO.FactorLayerItemVO factor,
                                           List<FactorLayerValidationResultVO.RankIcWindowVO> windows) {
        BigDecimal spread = decimal(factor.getNetSpreadPct() == null
                ? factor.getSpreadPct() : factor.getNetSpreadPct());
        if (spread.signum() > 0) return false;
        for (FactorLayerValidationResultVO.RankIcWindowVO window : windows) {
            if (decimal(window.getRankIcMean()).signum() > 0 || decimal(window.getIcir()).signum() > 0) return false;
        }
        return true;
    }

    private boolean requiresContinuousStockCoverage(FactorLayerValidationResultVO validation) {
        if (validation == null) return false;
        return Boolean.TRUE.equals(validation.getHistoricalContinuousCoverageRequired())
                || "STOCK".equalsIgnoreCase(validation.getSecurityType())
                || "ALL".equalsIgnoreCase(validation.getSecurityType());
    }

    private boolean hasQualifiedContinuousCoverage(FactorLayerValidationResultVO validation) {
        if (validation == null) return false;
        java.time.LocalDate start = validation.getHistoricalContinuousCoverageStartDate();
        java.time.LocalDate end = validation.getHistoricalContinuousCoverageEndDate();
        return Boolean.TRUE.equals(validation.getHistoricalContinuousCoverageRequired())
                && "AVAILABLE".equals(validation.getHistoricalContinuousCoverageStatus())
                && !Boolean.TRUE.equals(validation.getHistoricalContinuousCoveragePartialResult())
                && validation.getHistoricalContinuousCoveragePct() != null
                && validation.getHistoricalContinuousCoveragePct().compareTo(new BigDecimal("90")) >= 0
                && start != null && end != null && !start.isAfter(end.minusYears(4));
    }

    private BigDecimal percentage(int numerator, int denominator) {
        if (denominator <= 0) return BigDecimal.ZERO;
        return BigDecimal.valueOf(Math.max(0, numerator)).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP);
    }

    private <T> List<T> safe(List<T> values) {
        return values == null ? Collections.emptyList() : values;
    }

    private BigDecimal decimal(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private int value(Integer value) {
        return value == null ? 0 : value;
    }

    private void add(List<String> values, String value) {
        String normalized = value == null ? null : value.trim();
        if (normalized != null && !normalized.isEmpty() && !values.contains(normalized)) values.add(normalized);
    }
}
