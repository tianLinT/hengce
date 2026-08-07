package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantStrategyVersionDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantStrategyVersionEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.StrategyVersionSaveForm;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.util.SmartBeanUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import javax.annotation.Resource;
import java.time.LocalDateTime;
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

    private void resetValidation(QuantStrategyVersionEntity version, String reason) {
        version.setValidationStatus(VALIDATION_UNVALIDATED);
        version.setValidationRunId(null);
        version.setValidationTime(null);
        version.setValidationNote(reason);
    }

    private void decorateActivationStatus(QuantStrategyVersionEntity version) {
        if (Boolean.TRUE.equals(version.getActiveFlag())) {
            version.setActivationAllowed(true);
            version.setActivationBlockReason(null);
            return;
        }
        String status = version.getValidationStatus() == null ? VALIDATION_UNVALIDATED : version.getValidationStatus();
        boolean failedButManuallyAllowed = VALIDATION_FAILED.equals(status);
        boolean allowed = failedButManuallyAllowed
                || VALIDATION_READY_FOR_PAPER.equals(status)
                || VALIDATION_PAPER_VALIDATED.equals(status);
        version.setActivationAllowed(allowed);
        if (failedButManuallyAllowed) {
            version.setActivationBlockReason("最近一次滚动验证未通过，仅允许人工确认风险后启用；不建议直接作为实盘依据");
        } else if (allowed) {
            version.setActivationBlockReason(null);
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
