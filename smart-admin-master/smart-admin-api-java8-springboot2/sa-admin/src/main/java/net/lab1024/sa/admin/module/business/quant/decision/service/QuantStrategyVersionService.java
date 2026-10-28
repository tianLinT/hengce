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
import java.util.List;

@Service
public class QuantStrategyVersionService {
    public static final String VALIDATION_UNVALIDATED = "UNVALIDATED";
    public static final String VALIDATION_FAILED = "FAILED";
    public static final String VALIDATION_READY_FOR_PAPER = "READY_FOR_PAPER";
    public static final String VALIDATION_PAPER_VALIDATED = "PAPER_VALIDATED";
    public static final String VALIDATION_LEGACY_ACTIVE = "LEGACY_ACTIVE";

    @Resource private QuantStrategyVersionDao quantStrategyVersionDao;
    @Resource private QuantFactorConfigService quantFactorConfigService;
    @Resource private QuantRollingBacktestRunDao rollingBacktestRunDao;
    @Resource private QuantFactorLayerValidationRunDao factorLayerValidationRunDao;
    @Resource private QuantResearchPromotionReviewService researchPromotionReviewService;

    public List<QuantStrategyVersionEntity> list() {
        List<QuantStrategyVersionEntity> versions = quantStrategyVersionDao.selectList(new LambdaQueryWrapper<QuantStrategyVersionEntity>()
                .orderByDesc(QuantStrategyVersionEntity::getActiveFlag)
                .orderByDesc(QuantStrategyVersionEntity::getVersionId));
        versions.forEach(this::decorateActivationStatus);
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
        QuantStrategyVersionEntity version = quantStrategyVersionDao.selectById(versionId);
        if (version == null) return ResponseDTO.userErrorParam("策略版本不存在");
        decorateActivationStatus(version);
        if (!Boolean.TRUE.equals(version.getActivationAllowed())) {
            return ResponseDTO.userErrorParam(version.getActivationBlockReason());
        }
        List<QuantStrategyVersionEntity> active = quantStrategyVersionDao.selectList(new LambdaQueryWrapper<QuantStrategyVersionEntity>()
                .eq(QuantStrategyVersionEntity::getActiveFlag, true));
        for (QuantStrategyVersionEntity item : active) { item.setActiveFlag(false); quantStrategyVersionDao.updateById(item); }
        version.setActiveFlag(true); version.setUpdateTime(LocalDateTime.now()); quantStrategyVersionDao.updateById(version);
        quantFactorConfigService.applyVersion(version);
        return ResponseDTO.ok();
    }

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
        version.setValidationStatus(VALIDATION_PAPER_VALIDATED);
        version.setValidationTime(LocalDateTime.now().withNano(0));
        version.setValidationNote("模拟验证已人工登记：" + comment.trim());
        version.setUpdateTime(LocalDateTime.now());
        if (quantStrategyVersionDao.updateById(version) != 1) {
            return ResponseDTO.userErrorParam("模拟验证登记失败，请刷新后重试");
        }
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
        } else {
            version.setActivationBlockReason("该版本尚未通过组合滚动验证，请先在个股决策中心选择该版本执行滚动验证");
        }
    }

    public ResponseDTO<String> delete(Long versionId) {
        QuantStrategyVersionEntity version = quantStrategyVersionDao.selectById(versionId);
        if (version == null) return ResponseDTO.ok();
        if (Boolean.TRUE.equals(version.getActiveFlag())) return ResponseDTO.userErrorParam("当前启用版本不能删除");
        quantStrategyVersionDao.deleteById(versionId);
        return ResponseDTO.ok();
    }
}




