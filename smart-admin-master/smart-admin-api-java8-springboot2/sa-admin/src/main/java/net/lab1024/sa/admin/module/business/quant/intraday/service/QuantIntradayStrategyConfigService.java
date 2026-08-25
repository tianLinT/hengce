package net.lab1024.sa.admin.module.business.quant.intraday.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.intraday.dao.QuantIntradayStrategyConfigDao;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayStrategyConfigEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.form.QuantIntradayConfigSaveForm;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 盘中策略配置版本管理，启用新版本时保留旧版本历史。 */
@Service
public class QuantIntradayStrategyConfigService {

    @Resource
    private QuantIntradayStrategyConfigDao quantIntradayStrategyConfigDao;

    public QuantIntradayStrategyConfigEntity active() {
        List<QuantIntradayStrategyConfigEntity> list = quantIntradayStrategyConfigDao.selectList(
                new LambdaQueryWrapper<QuantIntradayStrategyConfigEntity>()
                        .eq(QuantIntradayStrategyConfigEntity::getActiveFlag, true)
                        .orderByDesc(QuantIntradayStrategyConfigEntity::getVersionNo).last("LIMIT 1"));
        return list.isEmpty() ? createDefault() : list.get(0);
    }

    public QuantIntradayStrategyConfigEntity getByIdOrActive(Long configId) {
        if (configId == null) return active();
        QuantIntradayStrategyConfigEntity entity = quantIntradayStrategyConfigDao.selectById(configId);
        if (entity == null) throw new BusinessException("盘中策略配置版本不存在");
        return entity;
    }
    public List<QuantIntradayStrategyConfigEntity> list() {
        return quantIntradayStrategyConfigDao.selectList(new LambdaQueryWrapper<QuantIntradayStrategyConfigEntity>()
                .orderByDesc(QuantIntradayStrategyConfigEntity::getVersionNo));
    }

    @Transactional(rollbackFor = Exception.class)
    public QuantIntradayStrategyConfigEntity saveVersion(QuantIntradayConfigSaveForm form) {
        validate(form);
        List<QuantIntradayStrategyConfigEntity> all = list();
        for (QuantIntradayStrategyConfigEntity old : all) {
            if (Boolean.TRUE.equals(old.getActiveFlag())) {
                old.setActiveFlag(false);
                old.setUpdateTime(LocalDateTime.now());
                quantIntradayStrategyConfigDao.updateById(old);
            }
        }
        int nextVersion = all.stream().map(QuantIntradayStrategyConfigEntity::getVersionNo)
                .filter(item -> item != null).max(Integer::compareTo).orElse(0) + 1;
        QuantIntradayStrategyConfigEntity entity = from(form);
        entity.setVersionNo(nextVersion);
        entity.setActiveFlag(true);
        entity.setCreatedBy(AdminRequestUtil.getRequestUserId());
        entity.setCreateTime(LocalDateTime.now());
        entity.setUpdateTime(LocalDateTime.now());
        quantIntradayStrategyConfigDao.insert(entity);
        return entity;
    }

    private QuantIntradayStrategyConfigEntity createDefault() {
        QuantIntradayConfigSaveForm form = new QuantIntradayConfigSaveForm();
        form.setVersionName("盘中稳健基线V1");
        form.setShadowModeFlag(true);
        form.setChangeReason("系统初始影子版本");
        QuantIntradayStrategyConfigEntity entity = from(form);
        entity.setVersionNo(1);
        entity.setActiveFlag(true);
        entity.setCreateTime(LocalDateTime.now());
        entity.setUpdateTime(LocalDateTime.now());
        quantIntradayStrategyConfigDao.insert(entity);
        return entity;
    }

    private void validate(QuantIntradayConfigSaveForm form) {
        int total = value(form.getVwapWeight()) + value(form.getTrendWeight()) + value(form.getMomentumWeight())
                + value(form.getVolumeWeight()) + value(form.getOpeningRangeWeight())
                + value(form.getRelativeStrengthWeight()) + value(form.getRiskWeight());
        if (total != 100) throw new BusinessException("盘中因子权重合计必须为100");
        if (form.getSellScore() >= form.getReduceScore() || form.getReduceScore() >= form.getBuyScore()
                || form.getBuyScore() > form.getAddScore()) {
            throw new BusinessException("阈值必须满足：卖出 < 减仓 < 买入 <= 加仓");
        }
        if (!"5".equals(form.getMainPeriod())) throw new BusinessException("第一版主判断周期固定为5分钟");
        if (form.getMaxVwapDeviationPct() == null || form.getMaxVwapDeviationPct().compareTo(new BigDecimal("0.5")) < 0
                || form.getMaxVwapDeviationPct().compareTo(new BigDecimal("10")) > 0) {
            throw new BusinessException("最大VWAP偏离必须在0.5%至10%之间");
        }
        if (form.getVwapEnableTime() == null) throw new BusinessException("VWAP启用时间不能为空");
        requireRange(form.getMinVolumeProgressPct(), "最低成交量进度", BigDecimal.ZERO, new BigDecimal("100"));
        requireRange(form.getMinAvgMinuteAmount(), "分钟平均成交额门槛", BigDecimal.ZERO, new BigDecimal("10000000000"));
        requireRange(form.getMaxParticipationPct(), "最大成交参与率", new BigDecimal("0.01"), new BigDecimal("100"));
        requireRange(form.getMaxIntradayDrawdownPct(), "最大日内回撤", new BigDecimal("0.1"), new BigDecimal("30"));
    }

    private QuantIntradayStrategyConfigEntity from(QuantIntradayConfigSaveForm form) {
        QuantIntradayStrategyConfigEntity entity = new QuantIntradayStrategyConfigEntity();
        entity.setVersionName(form.getVersionName()); entity.setShadowModeFlag(form.getShadowModeFlag());
        entity.setMainPeriod(form.getMainPeriod()); entity.setConfirmBars(form.getConfirmBars());
        entity.setCooldownMinutes(form.getCooldownMinutes()); entity.setFreshnessSeconds(form.getFreshnessSeconds());
        entity.setVwapWeight(form.getVwapWeight()); entity.setTrendWeight(form.getTrendWeight());
        entity.setMomentumWeight(form.getMomentumWeight()); entity.setVolumeWeight(form.getVolumeWeight());
        entity.setOpeningRangeWeight(form.getOpeningRangeWeight()); entity.setRelativeStrengthWeight(form.getRelativeStrengthWeight());
        entity.setRiskWeight(form.getRiskWeight()); entity.setBuyScore(form.getBuyScore()); entity.setAddScore(form.getAddScore());
        entity.setReduceScore(form.getReduceScore()); entity.setSellScore(form.getSellScore());
        entity.setMaxVwapDeviationPct(form.getMaxVwapDeviationPct());
        entity.setVwapEnableTime(form.getVwapEnableTime());
        entity.setMinVolumeProgressPct(form.getMinVolumeProgressPct());
        entity.setMinAvgMinuteAmount(form.getMinAvgMinuteAmount());
        entity.setMaxParticipationPct(form.getMaxParticipationPct());
        entity.setResumeWarmupBars(form.getResumeWarmupBars());
        entity.setMaxIntradayDrawdownPct(form.getMaxIntradayDrawdownPct());
        entity.setChangeReason(form.getChangeReason());
        entity.setEvidenceReplayRunId(form.getEvidenceReplayRunId());
        return entity;
    }

    private void requireRange(BigDecimal value, String label, BigDecimal minimum, BigDecimal maximum) {
        if (value == null || value.compareTo(minimum) < 0 || value.compareTo(maximum) > 0) {
            throw new BusinessException(label + "超出允许范围");
        }
    }

    private int value(Integer value) { return value == null ? 0 : Math.max(0, value); }
}
