package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantResearchForwardRunDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantResearchPromotionReviewDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantResearchForwardRunEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantResearchPromotionReviewEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.ResearchPromotionReviewForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchChampionForwardResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchPromotionReadinessVO;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantTradeCalendarDao;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/** Persists human decisions without applying any production configuration change. */
@Slf4j
@Service
public class QuantResearchPromotionReviewService {

    public static final String APPROVE_LIMITED_TRIAL = "APPROVE_LIMITED_TRIAL";
    public static final String DEFER = "DEFER";
    public static final String REJECT = "REJECT";
    private static final List<String> DECISIONS = Arrays.asList(APPROVE_LIMITED_TRIAL, DEFER, REJECT);

    @Resource private QuantResearchForwardRunDao forwardRunDao;
    @Resource private QuantResearchPromotionReviewDao reviewDao;
    @Resource private QuantTradeCalendarDao tradeCalendarDao;

    private final QuantResearchPromotionReadinessEvaluator evaluator =
            new QuantResearchPromotionReadinessEvaluator();

    public ResearchPromotionReadinessVO readiness(Long employeeId) {
        QuantResearchForwardRunEntity run = forwardRunDao.selectLatest(employeeId);
        ResearchChampionForwardResultVO source = parse(run);
        ResearchPromotionReadinessVO result = evaluator.evaluate(
                run == null ? null : run.getForwardRunId(), source);
        if (run == null) return result;
        applyEvidenceFreshness(result, source);
        try {
            QuantResearchPromotionReviewEntity latest = reviewDao.selectLatestForRun(
                    employeeId, run.getForwardRunId());
            List<QuantResearchPromotionReviewEntity> history = reviewDao.selectRecent(employeeId, 10);
            result.setLatestReview(toVO(latest));
            result.setReviewHistory(history == null ? Collections.emptyList() : history.stream()
                    .map(this::toVO).collect(Collectors.toList()));
            applyReviewStatus(result, latest);
        } catch (Exception exception) {
            result.setStorageAvailable(false);
            result.setEligibleForReview(false);
            result.setReadinessStatus("STORAGE_UNAVAILABLE");
            result.setReadinessStatusLabel("审核表未就绪");
            result.setNote("受限试用审核表不可用，请先执行V35数据库升级脚本；前向研究结果未受影响。");
            log.warn("读取研究冠军受限试用审核失败", exception);
        }
        return result;
    }

    public ResponseDTO<ResearchPromotionReadinessVO> submit(Long employeeId,
            ResearchPromotionReviewForm form) {
        String decision = form.getDecision() == null ? "" : form.getDecision().trim().toUpperCase();
        if (!DECISIONS.contains(decision)) {
            return ResponseDTO.userErrorParam("审核决定仅支持批准受限试用、延后或拒绝");
        }
        QuantResearchForwardRunEntity run = forwardRunDao.selectLatest(employeeId);
        if (run == null) return ResponseDTO.userErrorParam("没有可审核的冻结研究前向结果");
        ResearchChampionForwardResultVO source = parse(run);
        ResearchPromotionReadinessVO evidence = evaluator.evaluate(run.getForwardRunId(), source);
        applyEvidenceFreshness(evidence, source);
        if (APPROVE_LIMITED_TRIAL.equals(decision)
                && !Boolean.TRUE.equals(evidence.getEligibleForReview())) {
            return ResponseDTO.userErrorParam("冻结冠军尚未通过全部60日前向门禁，不能批准受限试用");
        }
        QuantResearchPromotionReviewEntity entity = new QuantResearchPromotionReviewEntity();
        entity.setEmployeeId(employeeId);
        entity.setBaselineValidationRunId(run.getBaselineValidationRunId());
        entity.setForwardRunId(run.getForwardRunId());
        entity.setDecision(decision);
        entity.setReviewComment(form.getReviewComment().trim());
        entity.setReadinessStatus(evidence.getReadinessStatus());
        entity.setEvidenceSnapshotJson(JSON.toJSONString(evidence));
        entity.setProductionChangeApplied(false);
        entity.setCreateTime(LocalDateTime.now().withNano(0));
        try {
            if (reviewDao.insert(entity) != 1) {
                return ResponseDTO.userErrorParam("审核记录保存失败，请稍后重试");
            }
        } catch (Exception exception) {
            log.warn("保存研究冠军受限试用审核失败，forwardRunId={}", run.getForwardRunId(), exception);
            return ResponseDTO.userErrorParam("审核表不可用，请先执行V35数据库升级脚本");
        }
        return ResponseDTO.ok(readiness(employeeId));
    }

    /**
     * Verifies that the latest immutable forward evidence and its latest manual review both
     * approve this exact strategy version. The method deliberately fails closed for legacy
     * evidence without a version binding or when market data has advanced.
     */
    public ResponseDTO<String> verifyApprovedLimitedTrialForVersion(Long employeeId,
                                                                    Long strategyVersionId) {
        if (employeeId == null) return ResponseDTO.userErrorParam("无法获取当前登录用户");
        if (strategyVersionId == null) return ResponseDTO.userErrorParam("策略版本不能为空");
        QuantResearchForwardRunEntity run = forwardRunDao.selectLatest(employeeId);
        if (run == null) return ResponseDTO.userErrorParam("没有可用于该版本的冻结研究前向结果");
        ResearchChampionForwardResultVO source = parse(run);
        if (source == null) return ResponseDTO.userErrorParam("冻结研究前向结果无法读取，请重新运行检查");
        if (!strategyVersionId.equals(source.getStrategyVersionId())) {
            return ResponseDTO.userErrorParam(source.getStrategyVersionId() == null
                    ? "旧冻结前向结果没有策略版本绑定，请基于当前版本重新运行检查"
                    : "最新冻结前向结果不属于该策略版本，请选择该版本重新建立基线并运行检查");
        }
        QuantResearchEvidenceChecksum.Verification integrity =
                QuantResearchEvidenceChecksum.verifyForward(source);
        if (!integrity.valid) return ResponseDTO.userErrorParam(integrity.message);
        ResearchPromotionReadinessVO evidence = evaluator.evaluate(run.getForwardRunId(), source);
        applyEvidenceFreshness(evidence, source);
        if (!Boolean.TRUE.equals(evidence.getEligibleForReview())) {
            return ResponseDTO.userErrorParam(evidence.getNote() == null
                    ? "该版本冻结前向证据尚未通过全部门禁"
                    : evidence.getNote());
        }
        QuantResearchPromotionReviewEntity latest;
        try {
            latest = reviewDao.selectLatestForRun(employeeId, run.getForwardRunId());
        } catch (Exception exception) {
            log.warn("读取策略版本受限试用批准失败，strategyVersionId={}", strategyVersionId, exception);
            return ResponseDTO.userErrorParam("审核表不可用，请先完成数据库升级");
        }
        if (latest == null || !APPROVE_LIMITED_TRIAL.equals(latest.getDecision())) {
            return ResponseDTO.userErrorParam("该版本最新人工审核尚未批准受限试用");
        }
        return ResponseDTO.ok();
    }

    private void applyEvidenceFreshness(ResearchPromotionReadinessVO result,
                                        ResearchChampionForwardResultVO source) {
        LocalDate latestMarketDate = null;
        Integer lagTradingDays = null;
        try {
            latestMarketDate = tradeCalendarDao.selectLatestLocalQuoteDate();
            if (source != null && source.getObservationEndDate() != null && latestMarketDate != null) {
                if (source.getObservationEndDate().isBefore(latestMarketDate)) {
                    Integer count = tradeCalendarDao.countTradingDatesAfter(
                            source.getObservationEndDate(), latestMarketDate);
                    lagTradingDays = Math.max(1, count == null ? 0 : count);
                } else {
                    lagTradingDays = 0;
                }
            }
        } catch (Exception exception) {
            log.warn("读取冻结前向证据时效失败", exception);
        }
        evaluator.applyEvidenceFreshness(result, source, latestMarketDate, lagTradingDays);
    }

    private ResearchChampionForwardResultVO parse(QuantResearchForwardRunEntity run) {
        if (run == null || run.getResultJson() == null) return null;
        try {
            return JSON.parseObject(run.getResultJson(), ResearchChampionForwardResultVO.class);
        } catch (Exception exception) {
            log.warn("解析研究冠军前向结果失败，forwardRunId={}", run.getForwardRunId(), exception);
            return null;
        }
    }

    private ResearchPromotionReadinessVO.ReviewVO toVO(QuantResearchPromotionReviewEntity entity) {
        if (entity == null) return null;
        ResearchPromotionReadinessVO.ReviewVO item = new ResearchPromotionReadinessVO.ReviewVO();
        item.setReviewId(entity.getReviewId());
        item.setForwardRunId(entity.getForwardRunId());
        item.setDecision(entity.getDecision());
        item.setDecisionLabel(decisionLabel(entity.getDecision()));
        item.setReviewComment(entity.getReviewComment());
        item.setReadinessStatus(entity.getReadinessStatus());
        item.setProductionChangeApplied(Boolean.TRUE.equals(entity.getProductionChangeApplied()));
        item.setCreateTime(entity.getCreateTime());
        return item;
    }

    private void applyReviewStatus(ResearchPromotionReadinessVO result,
            QuantResearchPromotionReviewEntity review) {
        if (review == null) return;
        if (APPROVE_LIMITED_TRIAL.equals(review.getDecision())) {
            if (!Boolean.TRUE.equals(result.getEligibleForReview())) {
                result.setNote("最新批准记录已保留，但当前证据不再满足全部门禁，批准状态失效且生产配置未改变。");
                return;
            }
            result.setReadinessStatus("APPROVED_LIMITED_TRIAL");
            result.setReadinessStatusLabel("已批准受限试用");
            result.setNote("人工审核已批准受限模拟/灰度准备；生产配置仍未改变，仍需单独发布流程。");
        } else if (REJECT.equals(review.getDecision())) {
            result.setReadinessStatus("REJECTED");
            result.setReadinessStatusLabel("人工审核已拒绝");
            result.setNote("当前证据已被人工拒绝，不得进入受限试用；生产配置未改变。");
        } else {
            result.setReadinessStatus("DEFERRED");
            result.setReadinessStatusLabel("人工审核已延后");
            result.setNote("人工审核决定继续观察；生产配置未改变。");
        }
        evaluator.decorateGovernanceStage(result);
    }

    private String decisionLabel(String decision) {
        if (APPROVE_LIMITED_TRIAL.equals(decision)) return "批准受限试用";
        if (REJECT.equals(decision)) return "拒绝";
        return "延后观察";
    }
}
