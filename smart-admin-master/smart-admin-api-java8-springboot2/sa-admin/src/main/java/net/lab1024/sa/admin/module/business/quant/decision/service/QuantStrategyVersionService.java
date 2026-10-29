package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantFactorLayerValidationRunDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantRollingBacktestRunDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantStrategyVersionDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorLayerValidationRunEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantRollingBacktestRunEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantStrategyVersionEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.StrategyVersionSaveForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.util.SmartBeanUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import javax.annotation.Resource;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class QuantStrategyVersionService {
    public static final String VALIDATION_UNVALIDATED = "UNVALIDATED";
    public static final String VALIDATION_RUNNING = "VALIDATING";
    public static final String VALIDATION_FAILED = "FAILED";
    public static final String VALIDATION_READY_FOR_PAPER = "READY_FOR_PAPER";
    public static final String VALIDATION_PAPER_VALIDATED = "PAPER_VALIDATED";
    public static final String VALIDATION_LEGACY_ACTIVE = "LEGACY_ACTIVE";
    public static final String VALIDATION_DEMOTED = "DEMOTED";

    @Resource private QuantStrategyVersionDao quantStrategyVersionDao;
    @Resource private QuantFactorConfigService quantFactorConfigService;
    @Resource private QuantRollingBacktestRunDao rollingBacktestRunDao;
    @Resource private QuantFactorLayerValidationRunDao factorLayerValidationRunDao;
    @Resource private QuantResearchPromotionReviewService researchPromotionReviewService;
    @Resource private QuantStrategyGovernanceAuditService governanceAuditService;

    public List<QuantStrategyVersionEntity> list() {
        return list(null);
    }

    public List<QuantStrategyVersionEntity> list(Long employeeId) {
        List<QuantStrategyVersionEntity> versions = quantStrategyVersionDao.selectList(new LambdaQueryWrapper<QuantStrategyVersionEntity>()
                .orderByDesc(QuantStrategyVersionEntity::getActiveFlag)
                .orderByDesc(QuantStrategyVersionEntity::getVersionId));
        net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchPromotionReadinessVO readiness =
                employeeId == null ? null : researchPromotionReviewService.readiness(employeeId);
        versions.forEach(version -> {
            decorateActivationStatus(version);
            decorateGovernanceStatus(version, readiness);
        });
        return versions;
    }

    public QuantFactorConfigEntity getConfig(Long versionId) {
        if (versionId == null) return quantFactorConfigService.getConfig();
        QuantStrategyVersionEntity version = quantStrategyVersionDao.selectById(versionId);
        if (version == null) return null;
        QuantFactorConfigEntity config = SmartBeanUtil.copy(version, QuantFactorConfigEntity.class);
        config.setConfigId(1);
        return config;
    }

    public String getVersionName(Long versionId) {
        if (versionId == null) return "当前启用配置";
        QuantStrategyVersionEntity version = quantStrategyVersionDao.selectById(versionId);
        return version == null ? "未知版本" : version.getVersionName();
    }

    public ResponseDTO<QuantStrategyVersionEntity> save(StrategyVersionSaveForm form) {
        ResponseDTO<String> validation = quantFactorConfigService.validate(form);
        if (!validation.getOk()) return ResponseDTO.userErrorParam(validation.getMsg());
        QuantStrategyVersionEntity entity = SmartBeanUtil.copy(form, QuantStrategyVersionEntity.class);
        entity.setActiveFlag(false);
        resetValidation(entity, "新版本尚未执行组合滚动验证");
        entity.setCreateTime(LocalDateTime.now());
        entity.setUpdateTime(LocalDateTime.now());
        quantStrategyVersionDao.insert(entity);
        return ResponseDTO.ok(entity);
    }

    public ResponseDTO<QuantStrategyVersionEntity> copy(Long versionId) {
        QuantStrategyVersionEntity source = quantStrategyVersionDao.selectById(versionId);
        if (source == null) return ResponseDTO.userErrorParam("策略版本不存在");
        source.setVersionId(null);
        source.setVersionName(source.getVersionName() + "-副本");
        source.setActiveFlag(false);
        resetValidation(source, "复制版本必须重新执行组合滚动验证");
        source.setCreateTime(LocalDateTime.now());
        source.setUpdateTime(LocalDateTime.now());
        quantStrategyVersionDao.insert(source);
        return ResponseDTO.ok(source);
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<String> activate(Long versionId) {
        return activate(null, versionId);
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<String> activate(Long employeeId, Long versionId) {
        QuantStrategyVersionEntity version = quantStrategyVersionDao.selectById(versionId);
        if (version == null) return ResponseDTO.userErrorParam("策略版本不存在");
        decorateActivationStatus(version);
        if (!Boolean.TRUE.equals(version.getActivationAllowed())) {
            return ResponseDTO.userErrorParam(version.getActivationBlockReason());
        }
        List<QuantStrategyVersionEntity> active = quantStrategyVersionDao.selectList(new LambdaQueryWrapper<QuantStrategyVersionEntity>()
                .eq(QuantStrategyVersionEntity::getActiveFlag, true));
        Map<String, Object> before = transitionSnapshot(version, active);
        for (QuantStrategyVersionEntity item : active) {
            item.setActiveFlag(false);
            quantStrategyVersionDao.updateById(item);
            governanceAuditService.syncLifecycle(employeeId, item, lifecycleState(item),
                    "新冠军正式启用，原冠军退出生产");
        }
        version.setActiveFlag(true); version.setUpdateTime(LocalDateTime.now()); quantStrategyVersionDao.updateById(version);
        quantFactorConfigService.applyVersion(version);
        governanceAuditService.syncLifecycle(employeeId, version, "ACTIVE", "通过完整门禁后正式启用");
        governanceAuditService.record(employeeId, "STRATEGY_PROMOTE", versionId,
                before, transitionSnapshot(version, active), "通过滚动验证、冻结前向审核和模拟验证登记后正式启用");
        return ResponseDTO.ok();
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<String> markPaperValidated(Long employeeId, Long versionId, String comment) {
        QuantStrategyVersionEntity version = quantStrategyVersionDao.selectById(versionId);
        if (version == null) return ResponseDTO.userErrorParam("策略版本不存在");
        if (!VALIDATION_READY_FOR_PAPER.equals(version.getValidationStatus())) {
            return ResponseDTO.userErrorParam(VALIDATION_PAPER_VALIDATED.equals(version.getValidationStatus())
                    ? "该版本已经登记为模拟验证通过"
                    : "只有滚动验证通过、处于可进入模拟盘状态的版本才能登记模拟验证");
        }
        ResponseDTO<String> approval = researchPromotionReviewService
                .verifyApprovedLimitedTrialForVersion(employeeId, versionId);
        if (!approval.getOk()) return ResponseDTO.userErrorParam(approval.getMsg());
        Map<String, Object> before = versionSnapshot(version);
        version.setValidationStatus(VALIDATION_PAPER_VALIDATED);
        version.setValidationTime(LocalDateTime.now().withNano(0));
        version.setValidationNote("模拟验证已人工登记：" + comment.trim());
        version.setUpdateTime(LocalDateTime.now());
        if (quantStrategyVersionDao.updateById(version) != 1) {
            return ResponseDTO.userErrorParam("模拟验证登记失败，请刷新后重试");
        }
        governanceAuditService.syncLifecycle(employeeId, version, "PAPER", version.getValidationNote());
        governanceAuditService.record(employeeId, "PAPER_VALIDATION_APPROVE", versionId,
                before, versionSnapshot(version), comment.trim());
        return ResponseDTO.ok();
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<String> beginHistoricalValidation(Long employeeId, Long versionId) {
        QuantStrategyVersionEntity version = quantStrategyVersionDao.selectById(versionId);
        if (version == null) return ResponseDTO.userErrorParam("策略版本不存在");
        if (Boolean.TRUE.equals(version.getActiveFlag())) {
            return ResponseDTO.userErrorParam("当前正式版本不能直接重新验证，请复制为新版本后执行");
        }
        if (VALIDATION_DEMOTED.equals(version.getValidationStatus())) {
            return ResponseDTO.userErrorParam("已正式降级版本已冻结；如需重用请复制为新版本后重新验证");
        }
        if (VALIDATION_RUNNING.equals(version.getValidationStatus())) {
            return ResponseDTO.userErrorParam("该策略版本已有历史滚动验证正在运行");
        }
        Map<String, Object> before = versionSnapshot(version);
        version.setValidationStatus(VALIDATION_RUNNING);
        version.setValidationTime(LocalDateTime.now().withNano(0));
        version.setValidationNote("组合滚动验证运行中");
        version.setUpdateTime(LocalDateTime.now());
        quantStrategyVersionDao.updateById(version);
        governanceAuditService.syncLifecycle(employeeId, version, "TESTING", version.getValidationNote());
        governanceAuditService.record(employeeId, "HISTORICAL_VALIDATION_START", versionId,
                before, versionSnapshot(version), version.getValidationNote());
        return ResponseDTO.ok();
    }

    @Transactional(rollbackFor = Exception.class)
    public void markHistoricalValidationFailed(Long employeeId, Long versionId, String reason) {
        QuantStrategyVersionEntity version = quantStrategyVersionDao.selectById(versionId);
        if (version == null || !VALIDATION_RUNNING.equals(version.getValidationStatus())) return;
        Map<String, Object> before = versionSnapshot(version);
        version.setValidationStatus(VALIDATION_FAILED);
        version.setValidationTime(LocalDateTime.now().withNano(0));
        version.setValidationNote("滚动验证未完成：" + reason);
        version.setUpdateTime(LocalDateTime.now());
        quantStrategyVersionDao.updateById(version);
        governanceAuditService.syncLifecycle(employeeId, version, "TESTING", version.getValidationNote());
        governanceAuditService.record(employeeId, "HISTORICAL_VALIDATION_FAILED", versionId,
                before, versionSnapshot(version), reason);
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<String> demote(Long employeeId, Long versionId, Long fallbackVersionId, String reason) {
        if (employeeId == null) return ResponseDTO.userErrorParam("无法获取当前登录用户");
        String normalizedReason = reason == null ? "" : reason.trim();
        if (normalizedReason.length() < 10 || normalizedReason.length() > 500) {
            return ResponseDTO.userErrorParam("降级原因需要10至500个字符");
        }
        QuantStrategyVersionEntity current = quantStrategyVersionDao.selectById(versionId);
        if (current == null || !Boolean.TRUE.equals(current.getActiveFlag())) {
            return ResponseDTO.userErrorParam("只能降级当前正式启用版本");
        }
        if (fallbackVersionId == null || versionId.equals(fallbackVersionId)) {
            return ResponseDTO.userErrorParam("必须选择不同的已验证回退版本");
        }
        QuantStrategyVersionEntity fallback = quantStrategyVersionDao.selectById(fallbackVersionId);
        if (fallback == null || Boolean.TRUE.equals(fallback.getActiveFlag())
                || !VALIDATION_PAPER_VALIDATED.equals(fallback.getValidationStatus())) {
            return ResponseDTO.userErrorParam("回退版本必须已完成模拟验证且当前未启用");
        }
        Map<String, Object> before = transitionSnapshot(current, java.util.Collections.singletonList(fallback));
        LocalDateTime now = LocalDateTime.now().withNano(0);
        current.setActiveFlag(false);
        current.setValidationStatus(VALIDATION_DEMOTED);
        current.setValidationTime(now);
        current.setValidationNote("正式降级：" + normalizedReason);
        current.setUpdateTime(now);
        fallback.setActiveFlag(true);
        fallback.setUpdateTime(now);
        quantStrategyVersionDao.updateById(current);
        quantStrategyVersionDao.updateById(fallback);
        quantFactorConfigService.applyVersion(fallback);
        governanceAuditService.syncLifecycle(employeeId, current, "RETIRED", current.getValidationNote());
        governanceAuditService.syncLifecycle(employeeId, fallback, "ACTIVE",
                "由版本#" + versionId + "正式降级后回退启用");
        governanceAuditService.record(employeeId, "STRATEGY_DEMOTE", versionId,
                before, transitionSnapshot(current, java.util.Collections.singletonList(fallback)), normalizedReason);
        return ResponseDTO.ok();
    }

    private void resetValidation(QuantStrategyVersionEntity version, String reason) {
        version.setValidationStatus(VALIDATION_UNVALIDATED);
        version.setValidationRunId(null);
        version.setValidationTime(null);
        version.setValidationNote(reason);
    }

    private void decorateEvidence(QuantStrategyVersionEntity version) {
        if (version == null || version.getVersionId() == null) return;
        List<String> summaries = new ArrayList<>();
        List<String> riskTags = new ArrayList<>();
        QuantRollingBacktestRunEntity rolling = latestRollingRun(version.getVersionId());
        QuantFactorLayerValidationRunEntity layer = latestLayerRun(version.getVersionId());
        if (rolling == null) {
            riskTags.add("缺少滚动验证");
            summaries.add("暂无滚动样本外验证");
        } else {
            version.setLatestRollingRunId(rolling.getRunId());
            int qualified = rolling.getQualifiedWindowCount() == null ? 0 : rolling.getQualifiedWindowCount();
            int total = rolling.getWindowCount() == null ? 0 : rolling.getWindowCount();
            summaries.add("滚动验证" + qualified + "/" + total + "窗口通过，超额" + pct(rolling.getAverageExcessReturnPct()) + "，回撤" + pct(rolling.getAverageMaxDrawdownPct()));
            if (!"READY_FOR_PAPER".equals(rolling.getConclusion())) riskTags.add("滚动验证未通过");
            if (Boolean.TRUE.equals(rolling.getSensitivityRisk())) riskTags.add("滚动参数敏感");
            if (rolling.getAverageExcessReturnPct() != null && rolling.getAverageExcessReturnPct().compareTo(BigDecimal.ZERO) <= 0) riskTags.add("超额收益不足");
        }
        if (layer == null) {
            riskTags.add("缺少分层验证");
            summaries.add("暂无因子分层验证");
        } else {
            version.setLatestFactorLayerRunId(layer.getRunId());
            summaries.add("分层验证高低差" + pct(layer.getTotalSpreadPct()) + "，样本" + (layer.getTotalObservationCount() == null ? 0 : layer.getTotalObservationCount()) + "条");
            if (layer.getTotalObservationCount() == null || layer.getTotalObservationCount() < 100) riskTags.add("分层样本不足");
            if (layer.getTotalSpreadPct() == null || layer.getTotalSpreadPct().compareTo(BigDecimal.ZERO) <= 0) riskTags.add("高分未跑赢");
            FactorLayerValidationResultVO detail = parseLayerResult(layer.getResultJson());
            if (detail != null) {
                if (Boolean.TRUE.equals(detail.getParameterSensitivityRisk())) riskTags.add("分层参数敏感");
                if (detail.getGroupStabilities() != null && detail.getGroupStabilities().stream()
                        .anyMatch(item -> item.getObservationCount() != null && item.getObservationCount() >= 100
                                && item.getSpreadPct() != null && item.getSpreadPct().compareTo(BigDecimal.ZERO) <= 0)) {
                    riskTags.add("环境/行业不稳");
                }
            }
        }
        version.setEvidenceSummary(String.join("；", summaries));
        version.setEvidenceRiskTags(limitTags(riskTags));
    }

    private QuantRollingBacktestRunEntity latestRollingRun(Long versionId) {
        try {
            return rollingBacktestRunDao.selectOne(new LambdaQueryWrapper<QuantRollingBacktestRunEntity>()
                    .eq(QuantRollingBacktestRunEntity::getStrategyVersionId, versionId)
                    .orderByDesc(QuantRollingBacktestRunEntity::getRunId)
                    .last("LIMIT 1"));
        } catch (Exception ignored) {
            return null;
        }
    }

    private QuantFactorLayerValidationRunEntity latestLayerRun(Long versionId) {
        try {
            return factorLayerValidationRunDao.selectOne(new LambdaQueryWrapper<QuantFactorLayerValidationRunEntity>()
                    .eq(QuantFactorLayerValidationRunEntity::getStrategyVersionId, versionId)
                    .orderByDesc(QuantFactorLayerValidationRunEntity::getRunId)
                    .last("LIMIT 1"));
        } catch (Exception ignored) {
            return null;
        }
    }

    private FactorLayerValidationResultVO parseLayerResult(String json) {
        if (json == null || json.trim().isEmpty()) return null;
        try { return JSON.parseObject(json, FactorLayerValidationResultVO.class); }
        catch (Exception ignored) { return null; }
    }

    private List<String> limitTags(List<String> tags) {
        List<String> result = new ArrayList<>();
        if (tags == null) return result;
        for (String tag : tags) {
            if (tag == null || tag.trim().isEmpty() || result.contains(tag)) continue;
            result.add(tag);
            if (result.size() >= 5) break;
        }
        return result;
    }

    private String pct(BigDecimal value) {
        return value == null ? "--" : value.setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "%";
    }

    private void decorateActivationStatus(QuantStrategyVersionEntity version) {
        decorateEvidence(version);
        if (Boolean.TRUE.equals(version.getActiveFlag())) {
            version.setActivationAllowed(true);
            version.setActivationBlockReason(null);
            return;
        }
        String status = version.getValidationStatus() == null ? VALIDATION_UNVALIDATED : version.getValidationStatus();
        boolean allowed = VALIDATION_PAPER_VALIDATED.equals(status);
        version.setActivationAllowed(allowed);
        if (allowed) {
            version.setActivationBlockReason(null);
        } else if (VALIDATION_READY_FOR_PAPER.equals(status)) {
            version.setActivationBlockReason("滚动验证已通过，但只能进入模拟盘；同版本冻结前向审核批准并登记模拟验证后才可正式启用");
        } else if (VALIDATION_FAILED.equals(status)) {
            version.setActivationBlockReason("最近一次滚动验证未通过，后端禁止启用；人工确认不能绕过失败证据");
        } else if (VALIDATION_LEGACY_ACTIVE.equals(status)) {
            version.setActivationBlockReason("历史版本缺少可追溯验证证据，请重新执行组合滚动验证后再启用");
        } else if (VALIDATION_RUNNING.equals(status)) {
            version.setActivationBlockReason("该版本正在执行组合滚动验证，请等待任务结束");
        } else if (VALIDATION_DEMOTED.equals(status)) {
            version.setActivationBlockReason("该版本已正式降级并冻结，不能再次启用；如需重用请复制为新版本重新验证");
        } else {
            version.setActivationBlockReason("该版本尚未通过组合滚动验证，请先在个股决策中心选择该版本执行滚动验证");
        }
    }

    private void decorateGovernanceStatus(QuantStrategyVersionEntity version,
            net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchPromotionReadinessVO readiness) {
        if (Boolean.TRUE.equals(version.getActiveFlag())) {
            setGovernance(version, "PROMOTED", "已正式启用", "当前生产冠军");
            return;
        }
        String validation = version.getValidationStatus() == null
                ? VALIDATION_UNVALIDATED : version.getValidationStatus();
        if (VALIDATION_DEMOTED.equals(validation)) {
            setGovernance(version, "DEMOTED", "已正式降级", version.getValidationNote());
        } else if (VALIDATION_RUNNING.equals(validation)) {
            setGovernance(version, "HISTORICAL_VALIDATING", "历史验证中", version.getValidationNote());
        } else if (VALIDATION_FAILED.equals(validation)) {
            setGovernance(version, "HISTORICAL_FAILED", "历史验证失败", version.getValidationNote());
        } else if (VALIDATION_PAPER_VALIDATED.equals(validation)) {
            setGovernance(version, "READY_FOR_PROMOTION", "待正式启用", "模拟验证已登记，等待人工执行正式切换");
        } else if (VALIDATION_READY_FOR_PAPER.equals(validation)) {
            if (readiness != null && version.getVersionId().equals(readiness.getStrategyVersionId())) {
                setGovernance(version, readiness.getGovernanceStage(), readiness.getGovernanceStageLabel(), readiness.getNote());
            } else {
                setGovernance(version, "WAITING_FORWARD", "等待前向证据", "滚动验证已通过，需建立同版本冻结前向证据");
            }
        } else {
            setGovernance(version, "DRAFT", "草稿", version.getValidationNote());
        }
    }

    private void setGovernance(QuantStrategyVersionEntity version, String status, String label, String reason) {
        version.setGovernanceStatus(status);
        version.setGovernanceStatusLabel(label);
        version.setGovernanceReason(reason);
    }

    private String lifecycleState(QuantStrategyVersionEntity version) {
        if (Boolean.TRUE.equals(version.getActiveFlag())) return "ACTIVE";
        if (VALIDATION_DEMOTED.equals(version.getValidationStatus())) return "RETIRED";
        if (VALIDATION_READY_FOR_PAPER.equals(version.getValidationStatus())
                || VALIDATION_PAPER_VALIDATED.equals(version.getValidationStatus())) return "PAPER";
        return "TESTING";
    }

    private Map<String, Object> versionSnapshot(QuantStrategyVersionEntity version) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (version == null) return result;
        result.put("versionId", version.getVersionId());
        result.put("versionName", version.getVersionName());
        result.put("activeFlag", version.getActiveFlag());
        result.put("validationStatus", version.getValidationStatus());
        result.put("validationRunId", version.getValidationRunId());
        result.put("validationTime", version.getValidationTime());
        result.put("validationNote", version.getValidationNote());
        return result;
    }

    private Map<String, Object> transitionSnapshot(QuantStrategyVersionEntity target,
                                                    List<QuantStrategyVersionEntity> related) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("target", versionSnapshot(target));
        List<Map<String, Object>> versions = new ArrayList<>();
        if (related != null) for (QuantStrategyVersionEntity item : related) versions.add(versionSnapshot(item));
        result.put("relatedVersions", versions);
        return result;
    }

    public ResponseDTO<String> delete(Long versionId) {
        QuantStrategyVersionEntity version = quantStrategyVersionDao.selectById(versionId);
        if (version == null) return ResponseDTO.ok();
        if (Boolean.TRUE.equals(version.getActiveFlag())) return ResponseDTO.userErrorParam("当前启用版本不能删除");
        if (VALIDATION_DEMOTED.equals(version.getValidationStatus())) {
            return ResponseDTO.userErrorParam("已正式降级版本属于治理审计证据，不能删除；如需重用请复制为新版本");
        }
        quantStrategyVersionDao.deleteById(versionId);
        return ResponseDTO.ok();
    }
}




