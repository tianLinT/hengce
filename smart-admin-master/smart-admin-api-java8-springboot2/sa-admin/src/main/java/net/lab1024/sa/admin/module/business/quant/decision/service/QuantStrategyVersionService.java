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
    @Resource private QuantStrategyVersionDao quantStrategyVersionDao;
    @Resource private QuantFactorConfigService quantFactorConfigService;

    public List<QuantStrategyVersionEntity> list() {
        return quantStrategyVersionDao.selectList(new LambdaQueryWrapper<QuantStrategyVersionEntity>()
                .orderByDesc(QuantStrategyVersionEntity::getActiveFlag)
                .orderByDesc(QuantStrategyVersionEntity::getVersionId));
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
        source.setCreateTime(LocalDateTime.now());
        source.setUpdateTime(LocalDateTime.now());
        quantStrategyVersionDao.insert(source);
        return ResponseDTO.ok(source);
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<String> activate(Long versionId) {
        QuantStrategyVersionEntity version = quantStrategyVersionDao.selectById(versionId);
        if (version == null) return ResponseDTO.userErrorParam("策略版本不存在");
        List<QuantStrategyVersionEntity> active = quantStrategyVersionDao.selectList(new LambdaQueryWrapper<QuantStrategyVersionEntity>()
                .eq(QuantStrategyVersionEntity::getActiveFlag, true));
        for (QuantStrategyVersionEntity item : active) { item.setActiveFlag(false); quantStrategyVersionDao.updateById(item); }
        version.setActiveFlag(true); version.setUpdateTime(LocalDateTime.now()); quantStrategyVersionDao.updateById(version);
        quantFactorConfigService.applyVersion(version);
        return ResponseDTO.ok();
    }

    public ResponseDTO<String> delete(Long versionId) {
        QuantStrategyVersionEntity version = quantStrategyVersionDao.selectById(versionId);
        if (version == null) return ResponseDTO.ok();
        if (Boolean.TRUE.equals(version.getActiveFlag())) return ResponseDTO.userErrorParam("当前启用版本不能删除");
        quantStrategyVersionDao.deleteById(versionId);
        return ResponseDTO.ok();
    }
}
