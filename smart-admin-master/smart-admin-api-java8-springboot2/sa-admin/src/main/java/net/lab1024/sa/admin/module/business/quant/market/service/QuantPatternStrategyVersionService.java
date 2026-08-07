package net.lab1024.sa.admin.module.business.quant.market.service;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.config.QuantPatternStrategyConfig;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantPatternBacktestRunDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantPatternStrategyVersionDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantPatternBacktestRunEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantPatternStrategyVersionEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.QuantPatternStrategyRollbackForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.QuantPatternStrategyVersionSaveForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternBacktestResultVO;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 管理形态参数草稿、验证证据、发布和回滚。
 *
 * <p>运行时只读取单一已发布版本；升级表不存在或尚无发布版本时回退到YAML默认值。</p>
 */
@Slf4j
@Service
public class QuantPatternStrategyVersionService {

    public static final String STATUS_DRAFT = "DRAFT";
    public static final String STATUS_PUBLISHED = "PUBLISHED";
    public static final String STATUS_ARCHIVED = "ARCHIVED";
    public static final String VALIDATION_UNVALIDATED = "UNVALIDATED";
    public static final String VALIDATION_FAILED = "FAILED";
    public static final String VALIDATION_READY = "READY_FOR_CONFIG_REVIEW";

    @Resource private QuantPatternStrategyVersionDao versionDao;
    @Resource private QuantPatternBacktestRunDao backtestRunDao;
    @Resource private QuantPatternStrategyConfig defaultConfig;

    private volatile boolean fallbackWarningLogged;

    /** 管理端查询所有版本，包含完整参数快照和发布门禁原因。 */
    public List<QuantPatternStrategyVersionEntity> list() {
        List<QuantPatternStrategyVersionEntity> versions = versionDao.selectList(
                new LambdaQueryWrapper<QuantPatternStrategyVersionEntity>()
                        .orderByDesc(QuantPatternStrategyVersionEntity::getActiveFlag)
                        .orderByDesc(QuantPatternStrategyVersionEntity::getVersionNo));
        versions.forEach(this::decorate);
        return versions;
    }

    /** 普通用户可查看的当前生效版本；无数据库版本时返回只读默认配置。 */
    public QuantPatternStrategyVersionEntity activeView() {
        try {
            QuantPatternStrategyVersionEntity active = selectActive();
            if (active != null) {
                decorate(active);
                return active;
            }
        } catch (Exception exception) {
            logFallbackOnce(exception);
        }
        QuantPatternStrategyVersionEntity fallback = new QuantPatternStrategyVersionEntity();
        fallback.setVersionName("系统稳健默认参数");
        fallback.setStatus("DEFAULT");
        fallback.setActiveFlag(true);
        fallback.setConfigVersion(defaultConfig.getVersion());
        fallback.setParameters(copy(defaultConfig));
        fallback.setPublishAllowed(false);
        fallback.setPublishBlockReason("默认参数为只读配置，请由管理员复制为草稿并完成样本外验证");
        return fallback;
    }

    /** 分析和普通回测使用的当前生效参数快照。 */
    public QuantPatternStrategyConfig effectiveConfig() {
        try {
            QuantPatternStrategyVersionEntity active = selectActive();
            if (active != null) return parameters(active);
        } catch (Exception exception) {
            logFallbackOnce(exception);
        }
        return copy(defaultConfig);
    }

    /** 管理端使用指定草稿参数执行验证，普通查询接口不能调用。 */
    public ResponseDTO<QuantPatternStrategyConfig> draftConfig(Long versionId) {
        QuantPatternStrategyVersionEntity version = versionDao.selectById(versionId);
        if (version == null) return ResponseDTO.userErrorParam("形态参数版本不存在");
        if (!STATUS_DRAFT.equals(version.getStatus())) {
            return ResponseDTO.userErrorParam("只有草稿版本可以重新执行参数验证");
        }
        return ResponseDTO.ok(parameters(version));
    }

    /** 新建草稿或修改已有草稿；任何修改都会废弃原验证证据。 */
    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<QuantPatternStrategyVersionEntity> saveDraft(
            QuantPatternStrategyVersionSaveForm form, Long employeeId) {
        String error = validateConfig(form.getParameters());
        if (error != null) return ResponseDTO.userErrorParam(error);
        QuantPatternStrategyVersionEntity entity;
        if (form.getVersionId() == null) {
            entity = new QuantPatternStrategyVersionEntity();
            entity.setVersionNo(nextVersionNo());
            entity.setCreateTime(LocalDateTime.now());
            entity.setCreatedBy(employeeId);
            entity.setActiveFlag(false);
            entity.setStatus(STATUS_DRAFT);
            entity.setBaseVersionId(form.getBaseVersionId());
            entity.setVersionName(form.getVersionName().trim());
            entity.setChangeReason(form.getChangeReason().trim());
            entity.setConfigVersion("PATTERN-DRAFT-PENDING-" + System.currentTimeMillis());
            QuantPatternStrategyConfig pending = copy(form.getParameters());
            pending.setVersion(entity.getConfigVersion());
            entity.setConfigJson(JSON.toJSONString(pending));
            entity.setValidationStatus(VALIDATION_UNVALIDATED);
            entity.setValidationNote("新草稿尚未执行严格时点样本外验证");
            entity.setUpdateTime(LocalDateTime.now());
            versionDao.insert(entity);
        } else {
            entity = versionDao.lockById(form.getVersionId());
            if (entity == null) return ResponseDTO.userErrorParam("形态参数草稿不存在");
            if (!STATUS_DRAFT.equals(entity.getStatus())) {
                return ResponseDTO.userErrorParam("已发布或已归档版本不可编辑，请先复制为新草稿");
            }
        }
        String configVersion = "PATTERN-DRAFT-" + entity.getVersionId() + "-R"
                + System.currentTimeMillis();
        QuantPatternStrategyConfig parameters = copy(form.getParameters());
        parameters.setVersion(configVersion);
        entity.setVersionName(form.getVersionName().trim());
        entity.setChangeReason(form.getChangeReason().trim());
        entity.setConfigVersion(configVersion);
        entity.setConfigJson(JSON.toJSONString(parameters));
        entity.setValidationRunId(null);
        entity.setValidatedConfigVersion(null);
        entity.setValidationStatus(VALIDATION_UNVALIDATED);
        entity.setValidationNote("参数已修改，必须重新执行严格时点样本外验证");
        entity.setPublishedBy(null);
        entity.setPublishTime(null);
        entity.setUpdateTime(LocalDateTime.now());
        versionDao.updateById(entity);
        decorate(entity);
        return ResponseDTO.ok(entity);
    }

    /** 从任一历史版本复制出新的未验证草稿。 */
    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<QuantPatternStrategyVersionEntity> copyDraft(
            Long sourceVersionId, Long employeeId) {
        QuantPatternStrategyVersionEntity source = versionDao.selectById(sourceVersionId);
        if (source == null) return ResponseDTO.userErrorParam("源形态参数版本不存在");
        QuantPatternStrategyVersionSaveForm form = new QuantPatternStrategyVersionSaveForm();
        form.setBaseVersionId(source.getVersionId());
        form.setVersionName(source.getVersionName() + "-副本");
        form.setChangeReason("从版本“" + source.getVersionName() + "”复制，等待填写具体调整原因");
        form.setParameters(parameters(source));
        return saveDraft(form, employeeId);
    }

    /** 草稿回测完成后绑定运行证据；修改草稿会自动清除该证据。 */
    @Transactional(rollbackFor = Exception.class)
    public void recordValidation(Long versionId, QuantPatternBacktestResultVO result) {
        QuantPatternStrategyVersionEntity version = versionDao.lockById(versionId);
        if (version == null || !STATUS_DRAFT.equals(version.getStatus())) return;
        if (!version.getConfigVersion().equals(result.getConfigVersion())) {
            version.setValidationStatus(VALIDATION_FAILED);
            version.setValidationNote("回测参数版本与当前草稿不一致，当前证据已作废");
            version.setValidationRunId(null);
            version.setValidatedConfigVersion(null);
        } else {
            boolean ready = VALIDATION_READY.equals(result.getConclusion());
            version.setValidationStatus(ready ? VALIDATION_READY : VALIDATION_FAILED);
            version.setValidationRunId(result.getRunId());
            version.setValidatedConfigVersion(result.getConfigVersion());
            version.setValidationNote(result.getConclusionLabel() + "：" + result.getDescription());
        }
        version.setUpdateTime(LocalDateTime.now());
        versionDao.updateById(version);
    }

    /** 发布已通过样本外门禁的草稿，并原子停用此前的生效版本。 */
    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<QuantPatternStrategyVersionEntity> publish(Long versionId, Long employeeId) {
        QuantPatternStrategyVersionEntity version = versionDao.lockById(versionId);
        if (version == null) return ResponseDTO.userErrorParam("形态参数版本不存在");
        if (!STATUS_DRAFT.equals(version.getStatus())) {
            return ResponseDTO.userErrorParam("只有草稿版本可以发布");
        }
        String evidenceError = validateEvidence(version);
        if (evidenceError != null) return ResponseDTO.userErrorParam(evidenceError);

        archiveActive();
        String publishedConfigVersion = "PATTERN-V" + version.getVersionNo();
        QuantPatternStrategyConfig parameters = parameters(version);
        parameters.setVersion(publishedConfigVersion);
        version.setConfigVersion(publishedConfigVersion);
        version.setConfigJson(JSON.toJSONString(parameters));
        version.setStatus(STATUS_PUBLISHED);
        version.setActiveFlag(true);
        version.setPublishedBy(employeeId);
        version.setPublishTime(LocalDateTime.now());
        version.setUpdateTime(LocalDateTime.now());
        versionDao.updateById(version);
        decorate(version);
        return ResponseDTO.ok(version);
    }

    /**
     * 回滚不会改写历史记录，而是复制目标版本并生成一个新的发布版本。
     */
    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<QuantPatternStrategyVersionEntity> rollback(Long targetVersionId,
            QuantPatternStrategyRollbackForm form, Long employeeId) {
        QuantPatternStrategyVersionEntity target = versionDao.selectById(targetVersionId);
        if (target == null) return ResponseDTO.userErrorParam("目标历史版本不存在");
        if (Boolean.TRUE.equals(target.getActiveFlag())) {
            return ResponseDTO.userErrorParam("目标版本已经是当前生效版本");
        }
        if (target.getValidationRunId() == null
                || !VALIDATION_READY.equals(target.getValidationStatus())) {
            return ResponseDTO.userErrorParam("目标版本缺少通过样本外验证的证据，不能回滚");
        }

        archiveActive();
        QuantPatternStrategyVersionEntity rollback = new QuantPatternStrategyVersionEntity();
        rollback.setVersionNo(nextVersionNo());
        rollback.setVersionName(target.getVersionName() + "-回滚");
        rollback.setStatus(STATUS_PUBLISHED);
        rollback.setActiveFlag(true);
        rollback.setBaseVersionId(target.getVersionId());
        rollback.setChangeReason(form.getChangeReason().trim());
        rollback.setValidationRunId(target.getValidationRunId());
        rollback.setValidationStatus(VALIDATION_READY);
        rollback.setValidatedConfigVersion(target.getValidatedConfigVersion());
        rollback.setValidationNote("复用目标历史版本的原始验证证据；回滚创建新版本，不改写历史记录");
        rollback.setCreatedBy(employeeId);
        rollback.setPublishedBy(employeeId);
        rollback.setCreateTime(LocalDateTime.now());
        rollback.setUpdateTime(LocalDateTime.now());
        rollback.setPublishTime(LocalDateTime.now());
        versionDao.insert(rollback);

        String configVersion = "PATTERN-V" + rollback.getVersionNo();
        QuantPatternStrategyConfig parameters = parameters(target);
        parameters.setVersion(configVersion);
        rollback.setConfigVersion(configVersion);
        rollback.setConfigJson(JSON.toJSONString(parameters));
        versionDao.updateById(rollback);
        decorate(rollback);
        return ResponseDTO.ok(rollback);
    }

    /** 删除未发布草稿，已发布和归档版本永久保留用于审计。 */
    public ResponseDTO<String> deleteDraft(Long versionId) {
        QuantPatternStrategyVersionEntity version = versionDao.selectById(versionId);
        if (version == null) return ResponseDTO.ok();
        if (!STATUS_DRAFT.equals(version.getStatus())) {
            return ResponseDTO.userErrorParam("只允许删除尚未发布的草稿");
        }
        versionDao.deleteById(versionId);
        return ResponseDTO.ok();
    }

    /** 参数依赖和范围校验；返回null表示通过。 */
    String validateConfig(QuantPatternStrategyConfig config) {
        if (config == null) return "形态参数不能为空";
        if (!integerRange(config.getSwingWindowDay(), 1, 20)
                || !integerRange(config.getSwingWindowWeek(), 1, 20)
                || !integerRange(config.getSwingWindowMonth(), 1, 20)) {
            return "摆动窗口必须在1至20根K线之间";
        }
        if (!range(config.getMinSwingPctDay(), 0.001D, 0.3D)
                || !range(config.getMinSwingPctWeek(), 0.001D, 0.3D)
                || !range(config.getMinSwingPctMonth(), 0.001D, 0.3D)) {
            return "最小摆动振幅必须在0.1%至30%之间";
        }
        if (!integerRange(config.getConfirmationBarsDay(), 1, 10)
                || !integerRange(config.getConfirmationBarsWeek(), 1, 10)
                || !integerRange(config.getConfirmationBarsMonth(), 1, 10)
                || !integerRange(config.getHighVolatilityExtraConfirmationBars(), 0, 5)) {
            return "确认根数必须在1至10之间，高波动额外确认不能超过5根";
        }
        if (!range(config.getBreakoutAtrMultiplierDay(), 0D, 5D)
                || !range(config.getBreakoutAtrMultiplierWeek(), 0D, 5D)
                || !range(config.getBreakoutAtrMultiplierMonth(), 0D, 5D)
                || !range(config.getHighVolatilityBreakoutAtrExtra(), 0D, 3D)) {
            return "突破ATR缓冲参数超出允许范围";
        }
        if (!range(config.getHighVolatilityAtrPct(), 0.5D, 30D)) {
            return "高波动ATR阈值必须在0.5%至30%之间";
        }
        if (!range(config.getUpVolumeRatioMin(), 0.1D, 20D)
                || !range(config.getUpVolumeRatioMax(), 0.1D, 20D)
                || config.getUpVolumeRatioMin() >= config.getUpVolumeRatioMax()) {
            return "向上突破量比下限必须小于上限，且均在0.1至20之间";
        }
        if (!range(config.getOverlapThreshold(), 0.3D, 1D)
                || !range(config.getMinStructureTimeSymmetry(), 0D, 1D)
                || !range(config.getMaxStructureLegRatio(), 1D, 20D)) {
            return "重叠比例或形态结构约束超出允许范围";
        }
        if (!integerRange(config.getPreTrendLookback(), 5, 250)
                || !range(config.getPreTrendMinSlopePct(), 0D, 0.5D)) {
            return "前置趋势回看或斜率参数超出允许范围";
        }
        if (!integerRange(config.getTargetLevelLookback(), 20, 1000)
                || !integerRange(config.getTargetLevelMinTouches(), 2, 20)) {
            return "历史目标位回看至少20根，触碰次数至少2次";
        }
        if (!integerRange(config.getMarketRegimeLookback(), 10, 500)
                || !integerRange(config.getHigherPeriodLookback(), 5, 250)) {
            return "市场环境或大周期回看参数超出允许范围";
        }
        if (!integerRange(config.getBacktestMinWindowSamples(), 1, 1000)
                || !range(config.getBacktestMinHitRatePct(), 0D, 100D)
                || !range(config.getBacktestMaxDrawdownPct(), 0D, 100D)
                || !range(config.getBacktestMaxFalseBreakoutPct(), 0D, 100D)) {
            return "样本外验证门槛超出允许范围";
        }
        return null;
    }

    private String validateEvidence(QuantPatternStrategyVersionEntity version) {
        if (!VALIDATION_READY.equals(version.getValidationStatus())
                || version.getValidationRunId() == null) {
            return "草稿尚未通过严格时点样本外验证，禁止发布";
        }
        QuantPatternBacktestRunEntity run = backtestRunDao.selectById(version.getValidationRunId());
        if (run == null) return "关联的形态回测运行不存在";
        if (!VALIDATION_READY.equals(run.getConclusion())) {
            return "关联回测未达到参数评审门槛";
        }
        if (!version.getConfigVersion().equals(run.getConfigVersion())
                || !version.getConfigVersion().equals(version.getValidatedConfigVersion())) {
            return "草稿参数已在验证后发生变化，请重新执行样本外验证";
        }
        return null;
    }

    private void archiveActive() {
        for (QuantPatternStrategyVersionEntity active : versionDao.lockActive()) {
            active.setActiveFlag(false);
            active.setStatus(STATUS_ARCHIVED);
            active.setUpdateTime(LocalDateTime.now());
            versionDao.updateById(active);
        }
    }

    private QuantPatternStrategyVersionEntity selectActive() {
        return versionDao.selectOne(new LambdaQueryWrapper<QuantPatternStrategyVersionEntity>()
                .eq(QuantPatternStrategyVersionEntity::getActiveFlag, true)
                .last("LIMIT 1"));
    }

    private int nextVersionNo() {
        QuantPatternStrategyVersionEntity latest = versionDao.selectOne(
                new LambdaQueryWrapper<QuantPatternStrategyVersionEntity>()
                        .orderByDesc(QuantPatternStrategyVersionEntity::getVersionNo)
                        .last("LIMIT 1"));
        return latest == null || latest.getVersionNo() == null ? 1 : latest.getVersionNo() + 1;
    }

    private QuantPatternStrategyConfig parameters(QuantPatternStrategyVersionEntity version) {
        QuantPatternStrategyConfig parsed = JSON.parseObject(
                version.getConfigJson(), QuantPatternStrategyConfig.class);
        if (parsed == null) parsed = copy(defaultConfig);
        parsed.setVersion(version.getConfigVersion());
        return parsed;
    }

    private QuantPatternStrategyConfig copy(QuantPatternStrategyConfig source) {
        return JSON.parseObject(JSON.toJSONString(source), QuantPatternStrategyConfig.class);
    }

    private void decorate(QuantPatternStrategyVersionEntity version) {
        version.setParameters(parameters(version));
        boolean allowed = STATUS_DRAFT.equals(version.getStatus())
                && VALIDATION_READY.equals(version.getValidationStatus())
                && version.getValidationRunId() != null
                && version.getConfigVersion().equals(version.getValidatedConfigVersion());
        version.setPublishAllowed(allowed);
        if (allowed) {
            version.setPublishBlockReason(null);
        } else if (!STATUS_DRAFT.equals(version.getStatus())) {
            version.setPublishBlockReason("只有已验证草稿可以发布");
        } else if (VALIDATION_FAILED.equals(version.getValidationStatus())) {
            version.setPublishBlockReason(version.getValidationNote());
        } else {
            version.setPublishBlockReason("请先使用当前草稿执行严格时点样本外验证");
        }
    }

    private boolean integerRange(int value, int min, int max) {
        return value >= min && value <= max;
    }

    private boolean range(double value, double min, double max) {
        return Double.isFinite(value) && value >= min && value <= max;
    }

    private void logFallbackOnce(Exception exception) {
        if (fallbackWarningLogged) return;
        fallbackWarningLogged = true;
        log.warn("形态参数版本表不可用，暂时回退到YAML默认参数；执行升级SQL并重启后可启用版本管理: {}",
                exception.getMessage());
    }
}