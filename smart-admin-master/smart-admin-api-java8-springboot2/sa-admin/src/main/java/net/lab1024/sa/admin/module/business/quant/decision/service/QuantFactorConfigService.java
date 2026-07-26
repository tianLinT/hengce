package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantFactorConfigDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.QuantFactorConfigForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantStrategyVersionEntity;
import net.lab1024.sa.base.common.util.SmartBeanUtil;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.springframework.stereotype.Service;
import javax.annotation.Resource;

@Service
public class QuantFactorConfigService {
    private static final int CONFIG_ID = 1;
    @Resource private QuantFactorConfigDao quantFactorConfigDao;
    private volatile QuantFactorConfigEntity cachedConfig;

    public QuantFactorConfigEntity getConfig() {
        QuantFactorConfigEntity config = cachedConfig;
        if (config == null) {
            config = quantFactorConfigDao.selectById(CONFIG_ID);
            cachedConfig = config == null ? defaults() : config;
        }
        return cachedConfig;
    }

    public ResponseDTO<QuantFactorConfigEntity> update(QuantFactorConfigForm form) {
        ResponseDTO<String> validation = validate(form);
        if (!validation.getOk()) return ResponseDTO.userErrorParam(validation.getMsg());
        QuantFactorConfigEntity config = SmartBeanUtil.copy(form, QuantFactorConfigEntity.class);
        config.setConfigId(CONFIG_ID);
        saveConfig(config);
        return ResponseDTO.ok(config);
    }

    public ResponseDTO<String> validate(QuantFactorConfigForm form) {
        int total = form.getTrendWeight() + form.getMomentumWeight() + form.getVolumeWeight()
                + form.getRiskWeight() + form.getStabilityWeight() + form.getFundamentalWeight();
        if (total != 100) return ResponseDTO.userErrorParam("六项因子权重总和必须为100");
        if (!(form.getBuyScore() > form.getHoldScore() && form.getHoldScore() > form.getSellScore())) {
            return ResponseDTO.userErrorParam("买入分数必须大于持有分数，持有分数必须大于清仓分数");
        }
        return ResponseDTO.ok();
    }

    public void applyVersion(QuantStrategyVersionEntity version) {
        QuantFactorConfigEntity config = SmartBeanUtil.copy(version, QuantFactorConfigEntity.class);
        config.setConfigId(CONFIG_ID);
        saveConfig(config);
    }

    private void saveConfig(QuantFactorConfigEntity config) {
        if (quantFactorConfigDao.selectById(CONFIG_ID) == null) quantFactorConfigDao.insert(config); else quantFactorConfigDao.updateById(config);
        cachedConfig = config;
    }

    private QuantFactorConfigEntity defaults() {
        QuantFactorConfigEntity config = new QuantFactorConfigEntity();
        config.setConfigId(CONFIG_ID);
        config.setTrendWeight(24); config.setMomentumWeight(16); config.setVolumeWeight(12);
        config.setRiskWeight(16); config.setStabilityWeight(12); config.setFundamentalWeight(20);
        config.setBuyScore(75); config.setHoldScore(60); config.setSellScore(45);
        config.setReducePositionPct(50);
        config.setAtrStopMultiplier(new java.math.BigDecimal("2"));
        config.setAtrTakeProfitMultiplier(new java.math.BigDecimal("4"));
        config.setMaxHoldingDays(20); config.setCooldownDays(3);
        return config;
    }
}
