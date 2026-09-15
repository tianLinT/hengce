package net.lab1024.sa.admin.module.business.quant.intraday.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.intraday.dao.QuantIntradayReplayDecisionDao;
import net.lab1024.sa.admin.module.business.quant.intraday.dao.QuantIntradayReplayRunDao;
import net.lab1024.sa.admin.module.business.quant.intraday.dao.QuantIntradayStrategyConfigDao;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayReplayDecisionEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayReplayRunEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.entity.QuantIntradayStrategyConfigEntity;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.form.QuantIntradayConfigSaveForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.MinuteKlineVO;
import net.lab1024.sa.admin.module.business.quant.intraday.domain.vo.QuantIntradayPromotionReadinessVO;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/** 盘中策略配置版本管理，启用新版本时保留旧版本历史。 */
@Service
public class QuantIntradayStrategyConfigService {

    @Resource
    private QuantIntradayStrategyConfigDao quantIntradayStrategyConfigDao;
    @Resource
    private QuantIntradayReplayRunDao quantIntradayReplayRunDao;
    @Resource
    private QuantIntradayReplayDecisionDao quantIntradayReplayDecisionDao;
    @Resource
    private QuantMinuteBarService quantMinuteBarService;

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
        Long employeeId = AdminRequestUtil.getRequestUserId();
        validate(form, employeeId);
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
        entity.setCreatedBy(employeeId);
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

    void validate(QuantIntradayConfigSaveForm form, Long employeeId) {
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
        QuantIntradayPromotionReadinessVO readiness = assessPromotionEvidence(form, employeeId);
        if (!Boolean.TRUE.equals(readiness.getReady())) {
            throw new BusinessException(readiness.getFailures().isEmpty()
                    ? "盘中策略正式启用证据未通过" : readiness.getFailures().get(0));
        }
    }

    public QuantIntradayPromotionReadinessVO promotionReadiness(QuantIntradayConfigSaveForm form) {
        return promotionReadiness(form, AdminRequestUtil.getRequestUserId());
    }

    QuantIntradayPromotionReadinessVO promotionReadiness(QuantIntradayConfigSaveForm form, Long employeeId) {
        return assessPromotionEvidence(form, employeeId);
    }

    private QuantIntradayPromotionReadinessVO assessPromotionEvidence(QuantIntradayConfigSaveForm form, Long employeeId) {
        QuantIntradayPromotionReadinessVO result = new QuantIntradayPromotionReadinessVO();
        result.setEvidenceReplayRunId(form.getEvidenceReplayRunId());
        if (Boolean.TRUE.equals(form.getShadowModeFlag())) {
            result.setReady(true);
            result.setMessage("影子版本不需要正式启用证据");
            return result;
        }
        if (employeeId == null) return fail(result, "无法确认当前用户，禁止启用非影子盘中版本");
        if (form.getEvidenceReplayRunId() == null) {
            return fail(result, "非影子版本必须选择一个合格的影子回放作为启用证据");
        }
        QuantIntradayReplayRunEntity anchor = quantIntradayReplayRunDao.selectById(form.getEvidenceReplayRunId());
        if (anchor == null || !employeeId.equals(anchor.getEmployeeId()) || !"SUCCESS".equals(anchor.getRunStatus())) {
            return fail(result, "启用证据必须是当前用户已成功完成的分钟回放");
        }
        QuantIntradayStrategyConfigEntity source = quantIntradayStrategyConfigDao.selectById(anchor.getConfigId());
        if (source == null || !Boolean.TRUE.equals(source.getShadowModeFlag())) {
            return fail(result, "启用证据必须来自影子策略版本");
        }
        result.setSourceConfigId(source.getConfigId());
        if (!sameReplayParameters(source, form)) {
            return fail(result, "当前参数与证据回放使用的影子参数不一致，请先用当前参数完成回放");
        }
        List<QuantIntradayReplayRunEntity> runs = quantIntradayReplayRunDao.selectList(
                new LambdaQueryWrapper<QuantIntradayReplayRunEntity>()
                        .eq(QuantIntradayReplayRunEntity::getEmployeeId, employeeId)
                        .eq(QuantIntradayReplayRunEntity::getConfigId, source.getConfigId())
                        .eq(QuantIntradayReplayRunEntity::getRunStatus, "SUCCESS")
                        .orderByDesc(QuantIntradayReplayRunEntity::getTradeDate)
                        .orderByDesc(QuantIntradayReplayRunEntity::getRunId)
                        .last("LIMIT 200"));
        runs = distinctSamples(runs == null ? Collections.emptyList() : runs);
        result.setDistinctSuccessSamples(runs.size());
        if (runs.size() < 20) result.getFailures().add("非影子版本至少需要同参数20个不同标的交易日的成功影子回放");
        List<QuantIntradayReplayRunEntity> outcomeRuns = runs.stream()
                .filter(item -> item.getNetReturnPct() != null).collect(Collectors.toList());
        result.setOutcomeSamples(outcomeRuns.size());
        result.setOverallAvgNetReturnPct(averageNetReturn(outcomeRuns));
        if (outcomeRuns.size() < 10) result.getFailures().add("影子回放中至少需要10次产生可计算的扣费后收益");
        if (result.getOverallAvgNetReturnPct() == null || result.getOverallAvgNetReturnPct().signum() <= 0) {
            result.getFailures().add("影子回放平均扣费后收益必须为正，当前版本不得转为非影子");
        }
        OutcomeAccumulator confirmed = new OutcomeAccumulator();
        OutcomeAccumulator rejected = new OutcomeAccumulator();
        int unavailable = 0;
        for (QuantIntradayReplayRunEntity run : outcomeRuns) {
            if (run.getRunId() == null || run.getSecurityId() == null || run.getTradeDate() == null) {
                unavailable++;
                continue;
            }
            try {
                List<MinuteKlineVO> minuteBars = quantMinuteBarService.list(run.getSecurityId(), run.getTradeDate(), "1");
                LocalDateTime asOfTime = lastBarEnd(minuteBars);
                List<QuantIntradayReplayDecisionEntity> decisions = quantIntradayReplayDecisionDao.selectList(
                        new LambdaQueryWrapper<QuantIntradayReplayDecisionEntity>()
                                .eq(QuantIntradayReplayDecisionEntity::getRunId, run.getRunId())
                                .orderByAsc(QuantIntradayReplayDecisionEntity::getSignalTime));
                QuantIntradayReplayDecisionEntity firstBuy = firstExecutedBuy(decisions, run.getFirstBuyTime());
                if (firstBuy == null) { unavailable++; continue; }
                QuantIntradaySecondaryConfirmationEngine.Result confirmation =
                        QuantIntradaySecondaryConfirmationEngine.evaluate(minuteBars, firstBuy.getSignalTime(),
                                asOfTime, firstBuy.getAction(), source.getConfirmBars() == null ? 2 : source.getConfirmBars());
                if ("CONFIRMED".equals(confirmation.getStatus())) confirmed.add(run.getNetReturnPct());
                else if ("REJECTED".equals(confirmation.getStatus())) rejected.add(run.getNetReturnPct());
                else unavailable++;
            } catch (RuntimeException ignored) {
                unavailable++;
            }
        }
        result.setConfirmedOutcomeSamples(confirmed.count);
        result.setConfirmedAvgNetReturnPct(confirmed.average());
        result.setConfirmedWinRatePct(confirmed.winRate());
        result.setRejectedOutcomeSamples(rejected.count);
        result.setRejectedAvgNetReturnPct(rejected.average());
        result.setRejectedWinRatePct(rejected.winRate());
        result.setUnavailableOutcomeSamples(unavailable);
        if (confirmed.average() != null && rejected.average() != null) {
            result.setConfirmationNetLiftPct(confirmed.average().subtract(rejected.average()));
        }
        if (confirmed.count < 5 || rejected.count < 5) {
            result.getFailures().add("首个买入的1分钟确认通过和未通过收益样本均需至少5个，当前为"
                    + confirmed.count + "/" + rejected.count);
        }
        if (confirmed.average() == null || confirmed.average().signum() <= 0) {
            result.getFailures().add("1分钟确认通过组平均扣费后收益必须为正");
        }
        if (confirmed.average() != null && rejected.average() != null
                && confirmed.average().compareTo(rejected.average()) < 0) {
            result.getFailures().add("1分钟确认通过组平均扣费后收益低于未通过组，尚未证明确认门禁有效");
        }
        if (confirmed.winRate() != null && rejected.winRate() != null
                && confirmed.winRate().compareTo(rejected.winRate()) < 0) {
            result.getFailures().add("1分钟确认通过组胜率低于未通过组，尚未证明确认门禁稳定");
        }
        result.setReady(result.getFailures().isEmpty());
        result.setMessage(Boolean.TRUE.equals(result.getReady())
                ? "证据通过：1分钟确认组平均净收益和胜率均不低于未通过组，可由人工决定是否创建非影子版本"
                : "证据未通过：继续影子回放并积累不同标的交易日样本");
        return result;
    }

    private QuantIntradayPromotionReadinessVO fail(QuantIntradayPromotionReadinessVO result, String message) {
        result.setReady(false);
        result.getFailures().add(message);
        result.setMessage(message);
        return result;
    }

    private QuantIntradayReplayDecisionEntity firstExecutedBuy(List<QuantIntradayReplayDecisionEntity> decisions,
                                                               LocalDateTime firstBuyTime) {
        if (decisions == null) return null;
        for (QuantIntradayReplayDecisionEntity decision : decisions) {
            if (decision == null || !("BUY_PROBE".equals(decision.getAction()) || "ADD_POSITION".equals(decision.getAction()))) continue;
            if (Boolean.FALSE.equals(decision.getExecutableFlag())) continue;
            if (firstBuyTime == null || firstBuyTime.equals(decision.getFillTime())) return decision;
        }
        return null;
    }

    private BigDecimal averageNetReturn(List<QuantIntradayReplayRunEntity> runs) {
        if (runs == null || runs.isEmpty()) return null;
        return runs.stream().map(QuantIntradayReplayRunEntity::getNetReturnPct).filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(runs.size()), 6, java.math.RoundingMode.HALF_UP);
    }

    private static class OutcomeAccumulator {
        private int count;
        private int wins;
        private BigDecimal total = BigDecimal.ZERO;

        private void add(BigDecimal value) {
            if (value == null) return;
            count++;
            total = total.add(value);
            if (value.signum() > 0) wins++;
        }

        private BigDecimal average() {
            return count == 0 ? null : total.divide(BigDecimal.valueOf(count), 6, java.math.RoundingMode.HALF_UP);
        }

        private BigDecimal winRate() {
            return count == 0 ? null : BigDecimal.valueOf(wins * 100L)
                    .divide(BigDecimal.valueOf(count), 2, java.math.RoundingMode.HALF_UP);
        }
    }

    private boolean sameReplayParameters(QuantIntradayStrategyConfigEntity source, QuantIntradayConfigSaveForm target) {
        return Objects.equals(source.getMainPeriod(), target.getMainPeriod())
                && Objects.equals(source.getConfirmBars(), target.getConfirmBars())
                && Objects.equals(source.getCooldownMinutes(), target.getCooldownMinutes())
                && Objects.equals(source.getFreshnessSeconds(), target.getFreshnessSeconds())
                && Objects.equals(source.getVwapWeight(), target.getVwapWeight())
                && Objects.equals(source.getTrendWeight(), target.getTrendWeight())
                && Objects.equals(source.getMomentumWeight(), target.getMomentumWeight())
                && Objects.equals(source.getVolumeWeight(), target.getVolumeWeight())
                && Objects.equals(source.getOpeningRangeWeight(), target.getOpeningRangeWeight())
                && Objects.equals(source.getRelativeStrengthWeight(), target.getRelativeStrengthWeight())
                && Objects.equals(source.getRiskWeight(), target.getRiskWeight())
                && Objects.equals(source.getBuyScore(), target.getBuyScore())
                && Objects.equals(source.getAddScore(), target.getAddScore())
                && Objects.equals(source.getReduceScore(), target.getReduceScore())
                && Objects.equals(source.getSellScore(), target.getSellScore())
                && decimalEquals(source.getMaxVwapDeviationPct(), target.getMaxVwapDeviationPct())
                && Objects.equals(source.getVwapEnableTime(), target.getVwapEnableTime())
                && decimalEquals(source.getMinVolumeProgressPct(), target.getMinVolumeProgressPct())
                && decimalEquals(source.getMinAvgMinuteAmount(), target.getMinAvgMinuteAmount())
                && decimalEquals(source.getMaxParticipationPct(), target.getMaxParticipationPct())
                && Objects.equals(source.getResumeWarmupBars(), target.getResumeWarmupBars())
                && decimalEquals(source.getMaxIntradayDrawdownPct(), target.getMaxIntradayDrawdownPct());
    }

    private boolean decimalEquals(BigDecimal left, BigDecimal right) {
        return left == null ? right == null : right != null && left.compareTo(right) == 0;
    }

    private LocalDateTime lastBarEnd(List<MinuteKlineVO> bars) {
        if (bars == null) return null;
        return bars.stream().map(item -> item == null ? null
                        : item.getBarEnd() == null ? item.getTime() : item.getBarEnd())
                .filter(Objects::nonNull).max(LocalDateTime::compareTo).orElse(null);
    }

    private List<QuantIntradayReplayRunEntity> distinctSamples(List<QuantIntradayReplayRunEntity> runs) {
        Map<String, QuantIntradayReplayRunEntity> values = new LinkedHashMap<>();
        for (QuantIntradayReplayRunEntity run : runs) {
            if (run == null || run.getSecurityId() == null || run.getTradeDate() == null) continue;
            values.putIfAbsent(run.getSecurityId() + "@" + run.getTradeDate(), run);
        }
        return new java.util.ArrayList<>(values.values());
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
