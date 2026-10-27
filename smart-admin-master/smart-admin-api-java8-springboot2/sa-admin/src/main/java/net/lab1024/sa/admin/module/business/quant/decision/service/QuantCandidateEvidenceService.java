package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantFactorLayerValidationRunDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorLayerValidationRunEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.Comparator;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** 读取与当前策略版本、标的类型一致的最近横截面验证证据。 */
@Slf4j
@Service
public class QuantCandidateEvidenceService {

    @Resource
    private QuantFactorLayerValidationRunDao validationRunDao;

    public FactorLayerValidationResultVO latest(Long strategyVersionId, String securityType) {
        return load(strategyVersionId, securityType).getValidation();
    }

    public LoadResult load(Long strategyVersionId, String securityType) {
        return load(strategyVersionId, securityType, null);
    }

    /**
     * 读取与候选行情截止日一致的验证证据。
     * asOfDate 不为空时，验证区间结束日不得落在候选评分日之后，避免误用未来批次。
     */
    public LoadResult load(Long strategyVersionId, String securityType, LocalDate asOfDate) {
        try {
            LambdaQueryWrapper<QuantFactorLayerValidationRunEntity> query =
                    new LambdaQueryWrapper<QuantFactorLayerValidationRunEntity>()
                            .eq(QuantFactorLayerValidationRunEntity::getSecurityType, securityType)
                            .orderByDesc(QuantFactorLayerValidationRunEntity::getRunId)
                            .last("LIMIT 8");
            if (strategyVersionId == null) {
                query.isNull(QuantFactorLayerValidationRunEntity::getStrategyVersionId);
            } else {
                query.eq(QuantFactorLayerValidationRunEntity::getStrategyVersionId, strategyVersionId);
            }
            List<QuantFactorLayerValidationRunEntity> runs = validationRunDao.selectList(query);
            if (runs == null || runs.isEmpty()) {
                return LoadResult.missing("尚未找到与当前策略版本和标的类型一致的横截面验证批次");
            }
            runs = new ArrayList<>(runs);
            runs.sort(Comparator.comparing(QuantFactorLayerValidationRunEntity::getRunId,
                    Comparator.nullsLast(Comparator.reverseOrder())));
            String latestMethodVersion = null;
            boolean invalidJson = false;
            FactorLayerValidationResultVO temporalEvidence = null;
            String temporalEvidenceIssue = null;
            for (QuantFactorLayerValidationRunEntity run : runs) {
                if (run.getResultJson() == null || run.getResultJson().trim().isEmpty()) continue;
                try {
                    FactorLayerValidationResultVO result = JSON.parseObject(
                            run.getResultJson(), FactorLayerValidationResultVO.class);
                    if (result == null) {
                        invalidJson = true;
                        continue;
                    }
                    if (latestMethodVersion == null) latestMethodVersion = result.getMethodVersion();
                    if (!QuantFactorLayerValidationService.METHOD_VERSION.equals(result.getMethodVersion())) continue;
                    if (result.getHorizonResults() == null || result.getHorizonResults().isEmpty()) {
                        return LoadResult.invalid(QuantFactorLayerValidationService.METHOD_VERSION,
                                "当前验证批次缺少可读取的多周期结果，候选排序保持横截面基础口径");
                    }
                    String qualificationIssue = qualificationIssue(result, securityType, asOfDate);
                    if (qualificationIssue != null) {
                        String temporalIssue = temporalIssue(result, asOfDate);
                        if (temporalIssue != null) {
                            if (temporalEvidence == null) {
                                temporalEvidence = result;
                                temporalEvidenceIssue = temporalIssue;
                            }
                            continue;
                        }
                        return LoadResult.unqualified(result, qualificationIssue);
                    }
                    return LoadResult.available(result);
                } catch (RuntimeException parseException) {
                    invalidJson = true;
                    log.warn("skip invalid candidate validation evidence, runId={}", run.getRunId(), parseException);
                }
            }
            if (temporalEvidence != null) {
                return LoadResult.unqualified(temporalEvidence, temporalEvidenceIssue);
            }
            if (latestMethodVersion == null && invalidJson) {
                return LoadResult.invalid(null,
                        "验证批次缺少可读取的多周期结果，候选排序保持横截面基础口径");
            }
            return LoadResult.incompatible(latestMethodVersion,
                    "最近验证协议为" + (latestMethodVersion == null ? "未知" : latestMethodVersion)
                            + "，当前候选池只接受" + QuantFactorLayerValidationService.METHOD_VERSION
                            + "；请按当前协议重新验证");
        } catch (Exception e) {
            log.warn("load candidate multi-horizon evidence failed", e);
            return LoadResult.error("横截面验证记录读取失败，候选排序保持基础口径");
        }
    }

    private String temporalIssue(FactorLayerValidationResultVO result, LocalDate asOfDate) {
        if (result == null) return null;
        if (result.getStartDate() != null && result.getEndDate() != null
                && result.getStartDate().isAfter(result.getEndDate())) {
            return "当前验证证据区间非法：开始日" + result.getStartDate()
                    + "晚于结束日" + result.getEndDate() + "，已阻断该批次";
        }
        if (asOfDate != null && result.getEndDate() == null) {
            return "当前验证证据缺少结束日，无法确认未使用候选评分日之后的数据，已阻断以避免未来数据泄漏";
        }
        if (asOfDate != null && result.getEndDate().isAfter(asOfDate)) {
            return "当前验证证据结束日" + result.getEndDate()
                    + "晚于候选评分日" + asOfDate + "，已阻断以避免未来数据泄漏";
        }
        return null;
    }

    private String qualificationIssue(FactorLayerValidationResultVO result, String securityType, LocalDate asOfDate) {
        String temporalIssue = temporalIssue(result, asOfDate);
        if (temporalIssue != null) return temporalIssue;
        if (requiresContinuousStockCoverage(securityType) && !hasQualifiedContinuousCoverage(result)) {
            return "当前验证批次缺少至少四年且达到90%的全市场历史状态连续覆盖证据，不得参与正式候选多周期调分";
        }
        FactorLayerValidationResultVO.WalkForwardValidationVO walkForward = result.getWalkForwardValidation();
        if (walkForward == null) {
            return "当前验证批次缺少严格Walk-forward结果，不得参与正式候选多周期调分";
        }
        if (!Boolean.TRUE.equals(walkForward.getWeightSearchEnabled())
                || "SEARCH_FROZEN".equals(walkForward.getConclusion())) {
            return "当前验证批次因财务或历史状态覆盖不足冻结搜索，不得参与正式候选多周期调分";
        }
        FactorLayerValidationResultVO.FixedHoldoutValidationVO holdout =
                walkForward.getFixedHoldoutValidation();
        if (holdout == null) {
            return "当前验证批次缺少固定留出验收，不得参与正式候选多周期调分";
        }
        if (!"COMPLETED".equals(holdout.getDevelopmentStatus())
                || !Boolean.TRUE.equals(holdout.getDevelopmentQualified())) {
            return "当前验证批次的固定留出前训练区未通过，不得参与正式候选多周期调分";
        }
        if (!"COMPLETED".equals(holdout.getStatus()) || !Boolean.TRUE.equals(holdout.getQualified())) {
            return "当前验证批次的最后126个有效评分日固定留出未通过，不得参与正式候选多周期调分";
        }
        if (!"READY_FOR_FORWARD".equals(walkForward.getConclusion())) {
            return "当前验证批次的Walk-forward未达到前向观察门槛，不得参与正式候选多周期调分";
        }
        return null;
    }

    private boolean requiresContinuousStockCoverage(String securityType) {
        return "STOCK".equalsIgnoreCase(securityType) || "ALL".equalsIgnoreCase(securityType);
    }

    private boolean hasQualifiedContinuousCoverage(FactorLayerValidationResultVO result) {
        LocalDate start = result.getHistoricalContinuousCoverageStartDate();
        LocalDate end = result.getHistoricalContinuousCoverageEndDate();
        BigDecimal percentage = result.getHistoricalContinuousCoveragePct();
        return Boolean.TRUE.equals(result.getHistoricalContinuousCoverageRequired())
                && "AVAILABLE".equals(result.getHistoricalContinuousCoverageStatus())
                && !Boolean.TRUE.equals(result.getHistoricalContinuousCoveragePartialResult())
                && percentage != null && percentage.compareTo(new BigDecimal("90")) >= 0
                && start != null && end != null && !start.isAfter(end.minusYears(4));
    }

    public static class LoadResult {
        private final FactorLayerValidationResultVO validation;
        private final String status;
        private final String methodVersion;
        private final String note;

        private LoadResult(FactorLayerValidationResultVO validation, String status,
                           String methodVersion, String note) {
            this.validation = validation;
            this.status = status;
            this.methodVersion = methodVersion;
            this.note = note;
        }

        static LoadResult available(FactorLayerValidationResultVO validation) {
            return new LoadResult(validation, "AVAILABLE", validation.getMethodVersion(),
                    "已加载当前协议的5/10/20日横截面验证证据");
        }

        static LoadResult unqualified(FactorLayerValidationResultVO validation, String note) {
            return new LoadResult(null, "UNQUALIFIED", validation.getMethodVersion(), note);
        }

        static LoadResult missing(String note) {
            return new LoadResult(null, "MISSING", null, note);
        }

        static LoadResult invalid(String methodVersion, String note) {
            return new LoadResult(null, "INVALID", methodVersion, note);
        }

        static LoadResult incompatible(String methodVersion, String note) {
            return new LoadResult(null, "INCOMPATIBLE", methodVersion, note);
        }

        static LoadResult error(String note) {
            return new LoadResult(null, "ERROR", null, note);
        }

        static LoadResult simulation() {
            return new LoadResult(null, "SIMULATION", null,
                    "固定参数模拟不读取正式候选多周期证据");
        }

        public FactorLayerValidationResultVO getValidation() { return validation; }
        public String getStatus() { return status; }
        public String getMethodVersion() { return methodVersion; }
        public String getNote() { return note; }
    }
}
