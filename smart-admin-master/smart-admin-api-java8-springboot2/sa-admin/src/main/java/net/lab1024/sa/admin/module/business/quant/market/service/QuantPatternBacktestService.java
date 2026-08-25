package net.lab1024.sa.admin.module.business.quant.market.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.market.config.QuantPatternStrategyConfig;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantPatternBacktestEventDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantPatternBacktestRunDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantPatternBacktestEventEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantPatternBacktestRunEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.QuantPatternBacktestForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternForwardValidationSummaryVO;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 查询本地历史K线、执行形态时点回测并保存验证证据。 */
@Service
public class QuantPatternBacktestService {

    @Resource private QuantDailyQuoteDao dailyQuoteDao;
    @Resource private QuantPatternBacktestRunDao backtestRunDao;
    @Resource private QuantPatternBacktestEventDao backtestEventDao;
    @Resource private QuantMarketService marketService;
    @Resource private QuantPatternStrategyVersionService patternStrategyVersionService;
    @Resource private QuantPatternBacktestPersistenceService persistenceService;
    @Resource private QuantDataQualityService dataQualityService;

    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");
    private final QuantPatternBacktestEngine engine = new QuantPatternBacktestEngine();

    public ResponseDTO<QuantPatternBacktestResultVO> run(QuantPatternBacktestForm form) {
        return execute(form, patternStrategyVersionService.effectiveConfig(), null);
    }

    /** 使用指定草稿参数执行回测，并把结果作为该草稿的发布证据。 */
    public ResponseDTO<QuantPatternBacktestResultVO> runVersion(
            QuantPatternBacktestForm form, Long versionId) {
        ResponseDTO<QuantPatternStrategyConfig> configResponse =
                patternStrategyVersionService.draftConfig(versionId);
        if (!Boolean.TRUE.equals(configResponse.getOk())) {
            return ResponseDTO.error(configResponse);
        }
        return execute(form, configResponse.getData(), versionId);
    }

    /**
     * 汇总当前用户已落库的形态验证事件，作为“前向样本池”观察面板。
     * 这里不新增独立表，避免和已有时点回测事件重复；每次用户执行历史验证后，样本池自然累积。
     */
    public ResponseDTO<QuantPatternForwardValidationSummaryVO> forwardSummary(
            Long securityId, String period, String adjustType, Integer limit) {
        Long employeeId = currentEmployeeId();
        int safeLimit = Math.max(1, Math.min(limit == null ? 30 : limit, 100));
        LambdaQueryWrapper<QuantPatternBacktestRunEntity> wrapper =
                new LambdaQueryWrapper<QuantPatternBacktestRunEntity>()
                        .eq(QuantPatternBacktestRunEntity::getEmployeeId, employeeId)
                        .orderByDesc(QuantPatternBacktestRunEntity::getCreateTime)
                        .last("LIMIT " + safeLimit);
        if (securityId != null) wrapper.eq(QuantPatternBacktestRunEntity::getSecurityId, securityId);
        if (hasText(period)) wrapper.eq(QuantPatternBacktestRunEntity::getPeriod, period);
        if (hasText(adjustType)) wrapper.eq(QuantPatternBacktestRunEntity::getAdjustType, adjustType);
        List<QuantPatternBacktestRunEntity> runs = backtestRunDao.selectList(wrapper);

        QuantPatternForwardValidationSummaryVO summary = new QuantPatternForwardValidationSummaryVO();
        summary.setSecurityId(securityId);
        summary.setPeriod(period);
        summary.setAdjustType(adjustType);
        summary.setRunCount(runs.size());
        if (!runs.isEmpty()) summary.setLastRunTime(runs.get(0).getCreateTime());
        summary.setRecentRuns(runs.stream().map(this::toRecentRun).collect(Collectors.toList()));
        if (runs.isEmpty()) {
            summary.setConclusion("NO_SAMPLE");
            summary.setConclusionLabel("暂无验证样本");
            summary.setNote("先在K线弹窗执行一次历史验证，系统会把确认事件沉淀为前向样本池。样本越多，按市场环境拆分后的结论越稳定。");
            return ResponseDTO.ok(summary);
        }

        List<Long> runIds = runs.stream().map(QuantPatternBacktestRunEntity::getRunId).collect(Collectors.toList());
        List<QuantPatternBacktestEventEntity> events = backtestEventDao.selectList(
                new LambdaQueryWrapper<QuantPatternBacktestEventEntity>()
                        .in(QuantPatternBacktestEventEntity::getRunId, runIds)
                        .orderByDesc(QuantPatternBacktestEventEntity::getConfirmationDate));
        fillSummary(summary, events);
        return ResponseDTO.ok(summary);
    }

    private QuantPatternForwardValidationSummaryVO.RecentRun toRecentRun(QuantPatternBacktestRunEntity run) {
        QuantPatternForwardValidationSummaryVO.RecentRun item = new QuantPatternForwardValidationSummaryVO.RecentRun();
        item.setRunId(run.getRunId());
        item.setSymbol(run.getSymbol());
        item.setSecurityName(run.getSecurityName());
        item.setPeriod(run.getPeriod());
        item.setConfigVersion(run.getConfigVersion());
        item.setStartDate(run.getStartDate());
        item.setEndDate(run.getEndDate());
        item.setSampleCount(run.getSampleCount());
        item.setHitRatePct(run.getHitRatePct());
        item.setAverageDirectionReturnPct(run.getAverageDirectionReturnPct());
        item.setFalseBreakoutRatePct(run.getFalseBreakoutRatePct());
        item.setConclusionLabel(run.getConclusionLabel());
        item.setCreateTime(run.getCreateTime());
        return item;
    }

    private void fillSummary(QuantPatternForwardValidationSummaryVO summary,
            List<QuantPatternBacktestEventEntity> events) {
        Accumulator total = new Accumulator();
        Map<String, Accumulator> regimeMap = new HashMap<>();
        Map<String, Accumulator> patternRegimeMap = new HashMap<>();
        for (QuantPatternBacktestEventEntity event : events) {
            total.add(event);
            String regimeKey = normalize(event.getMarketRegime(), "UNKNOWN");
            regimeMap.computeIfAbsent(regimeKey, key -> new Accumulator()).add(event);
            String patternKey = normalize(event.getPatternType(), "UNKNOWN") + "|" + regimeKey;
            Accumulator patternAccumulator = patternRegimeMap.computeIfAbsent(patternKey, key -> new Accumulator());
            patternAccumulator.patternType = event.getPatternType();
            patternAccumulator.patternName = event.getPatternName();
            patternAccumulator.direction = event.getDirection();
            patternAccumulator.add(event);
        }
        summary.setSampleCount(total.sampleCount);
        summary.setHitRatePct(total.hitRatePct());
        summary.setAverageDirectionReturnPct(total.averageReturnPct());
        summary.setFalseBreakoutRatePct(total.falseBreakoutRatePct());
        summary.setRegimeStats(regimeMap.entrySet().stream()
                .map(entry -> toRegimeStat(entry.getKey(), entry.getValue()))
                .sorted(Comparator.comparing(QuantPatternForwardValidationSummaryVO.RegimeStat::getSampleCount).reversed())
                .collect(Collectors.toList()));
        summary.setPatternRegimeStats(patternRegimeMap.entrySet().stream()
                .map(entry -> toPatternRegimeStat(entry.getValue()))
                .sorted(Comparator.comparing(QuantPatternForwardValidationSummaryVO.PatternRegimeStat::getSampleCount).reversed())
                .limit(30)
                .collect(Collectors.toList()));
        decorateConclusion(summary);
    }

    private QuantPatternForwardValidationSummaryVO.RegimeStat toRegimeStat(String regime,
            Accumulator accumulator) {
        QuantPatternForwardValidationSummaryVO.RegimeStat item = new QuantPatternForwardValidationSummaryVO.RegimeStat();
        applyAccumulator(item, accumulator);
        item.setMarketRegime(regime);
        item.setMarketRegimeLabel(marketRegimeLabel(regime));
        return item;
    }

    private QuantPatternForwardValidationSummaryVO.PatternRegimeStat toPatternRegimeStat(
            Accumulator accumulator) {
        QuantPatternForwardValidationSummaryVO.PatternRegimeStat item = new QuantPatternForwardValidationSummaryVO.PatternRegimeStat();
        applyAccumulator(item, accumulator);
        item.setPatternType(normalize(accumulator.patternType, "UNKNOWN"));
        item.setPatternName(normalize(accumulator.patternName, "未知形态"));
        item.setDirection(accumulator.direction);
        item.setMarketRegimeLabel(marketRegimeLabel(item.getMarketRegime()));
        return item;
    }

    private void applyAccumulator(QuantPatternForwardValidationSummaryVO.RegimeStat item,
            Accumulator accumulator) {
        item.setMarketRegime(normalize(accumulator.marketRegime, "UNKNOWN"));
        item.setSampleCount(accumulator.sampleCount);
        item.setTargetHitCount(accumulator.targetHitCount);
        item.setInvalidatedCount(accumulator.invalidatedCount);
        item.setHorizonCount(accumulator.horizonCount);
        item.setHitRatePct(accumulator.hitRatePct());
        item.setAverageDirectionReturnPct(accumulator.averageReturnPct());
        item.setFalseBreakoutRatePct(accumulator.falseBreakoutRatePct());
        item.setAverageConfidence(accumulator.averageConfidence());
        item.setLastConfirmationDate(accumulator.lastConfirmationDate);
        item.setConclusion(statConclusion(accumulator));
    }

    private void decorateConclusion(QuantPatternForwardValidationSummaryVO summary) {
        if (summary.getSampleCount() == null || summary.getSampleCount() < 30) {
            summary.setConclusion("LOW_SAMPLE");
            summary.setConclusionLabel("样本偏少，仅作观察");
            summary.setNote("当前样本池不足30个确认事件，暂时不能把分市场环境胜率当成稳定结论。建议继续运行不同标的、不同周期的历史验证来累积样本。");
            return;
        }
        if (summary.getHitRatePct().compareTo(new BigDecimal("55")) >= 0
                && summary.getAverageDirectionReturnPct().compareTo(BigDecimal.ZERO) > 0
                && summary.getFalseBreakoutRatePct().compareTo(new BigDecimal("35")) <= 0) {
            summary.setConclusion("OBSERVABLE");
            summary.setConclusionLabel("样本池表现可继续观察");
            summary.setNote("整体命中率、方向收益和硬失效率达到当前观察标准；仍需要结合样本外窗口和真实前向运行，不建议只凭单项胜率调参。");
            return;
        }
        summary.setConclusion("UNSTABLE");
        summary.setConclusionLabel("样本池表现不稳定");
        summary.setNote("整体命中率、方向收益或硬失效率未达观察标准。优先查看是哪种市场环境或哪类形态拖累结果，再决定是否降权或调整参数。");
    }

    private String statConclusion(Accumulator accumulator) {
        if (accumulator.sampleCount < 10) return "样本不足";
        if (accumulator.hitRatePct().compareTo(new BigDecimal("55")) >= 0
                && accumulator.averageReturnPct().compareTo(BigDecimal.ZERO) > 0
                && accumulator.falseBreakoutRatePct().compareTo(new BigDecimal("35")) <= 0) {
            return "相对有效";
        }
        return "待观察";
    }

    private String marketRegimeLabel(String value) {
        String code = normalize(value, "UNKNOWN");
        if ("TREND_UP".equals(code) || "UP".equals(code)) return "上行趋势";
        if ("TREND_DOWN".equals(code) || "DOWN".equals(code)) return "下行趋势";
        if ("RANGE".equals(code) || "SIDEWAYS".equals(code)) return "震荡市";
        if ("DISABLED".equals(code)) return "未启用过滤";
        return "未知环境";
    }

    private ResponseDTO<QuantPatternBacktestResultVO> execute(QuantPatternBacktestForm form,
            QuantPatternStrategyConfig patternStrategyConfig, Long versionId) {
        LocalDate completedEndDate = completedBacktestEndDate(form.getEndDate());
        if (form.getStartDate().isAfter(completedEndDate)) {
            return ResponseDTO.userErrorParam("回测开始日期不能晚于已完成正式日K截止日" + completedEndDate);
        }
        Long employeeId = currentEmployeeId();
        QuantSecurityEntity security = marketService.getSecurity(form.getSecurityId());
        List<QuantDailyQuoteEntity> dailyBars = dailyQuoteDao.selectList(
                new LambdaQueryWrapper<QuantDailyQuoteEntity>()
                        .eq(QuantDailyQuoteEntity::getSecurityId, form.getSecurityId())
                        .eq(QuantDailyQuoteEntity::getAdjustType, form.getAdjustType())
                        .le(QuantDailyQuoteEntity::getTradeDate, completedEndDate)
                        .orderByDesc(QuantDailyQuoteEntity::getTradeDate)
                        .last("LIMIT 1500"));
        Collections.reverse(dailyBars);
        if (dailyBars.size() < 60) {
            return ResponseDTO.userErrorParam("本地历史日K不足60根，请先同步完整日K");
        }

        QuantPatternBacktestForm safeForm = copyWithCompletedEndDate(form, completedEndDate);
        List<QuantDailyQuoteEntity> periodBars =
                QuantPatternAnalysisService.aggregate(dailyBars, safeForm.getPeriod());
        QuantPatternBacktestResultVO result =
                engine.run(periodBars, dailyBars, safeForm, patternStrategyConfig);
        result.setSecurityId(security.getSecurityId());
        result.setSymbol(security.getSymbol());
        result.setSecurityName(security.getSecurityName());
        persistenceService.persist(employeeId, safeForm, result);
        if (versionId != null) {
            patternStrategyVersionService.recordValidation(versionId, result);
        }
        return ResponseDTO.ok(result);
    }

    private LocalDate completedBacktestEndDate(LocalDate requestedEnd) {
        LocalDate cutoffDate = dataQualityService.completedDailyKCutoffDate();
        if (requestedEnd == null || requestedEnd.isAfter(cutoffDate)) return cutoffDate;
        return requestedEnd;
    }

    private QuantPatternBacktestForm copyWithCompletedEndDate(QuantPatternBacktestForm source, LocalDate completedEndDate) {
        QuantPatternBacktestForm target = new QuantPatternBacktestForm();
        target.setSecurityId(source.getSecurityId());
        target.setAdjustType(source.getAdjustType());
        target.setPeriod(source.getPeriod());
        target.setStartDate(source.getStartDate());
        target.setEndDate(completedEndDate);
        target.setForwardBars(source.getForwardBars());
        target.setMinConfidence(source.getMinConfidence());
        target.setTrainingBars(source.getTrainingBars());
        target.setValidationBars(source.getValidationBars());
        target.setStepBars(source.getStepBars());
        target.setMaxWindows(source.getMaxWindows());
        return target;
    }

    private Long currentEmployeeId() {
        Long employeeId = AdminRequestUtil.getRequestUserId();
        if (employeeId == null) throw new BusinessException("无法获取当前登录用户");
        return employeeId;
    }

    private static boolean hasText(String value) {
        return value != null && value.trim().length() > 0;
    }

    private static String normalize(String value, String defaultValue) {
        return hasText(value) ? value.trim() : defaultValue;
    }

    private static BigDecimal pct(int numerator, int denominator) {
        if (denominator <= 0) return BigDecimal.ZERO;
        return new BigDecimal(numerator).multiply(ONE_HUNDRED)
                .divide(new BigDecimal(denominator), 4, RoundingMode.HALF_UP);
    }

    private static BigDecimal average(BigDecimal sum, int count) {
        if (count <= 0) return BigDecimal.ZERO;
        return sum.divide(new BigDecimal(count), 4, RoundingMode.HALF_UP);
    }

    private static class Accumulator {
        private int sampleCount;
        private int targetHitCount;
        private int invalidatedCount;
        private int horizonCount;
        private int returnCount;
        private int confidenceCount;
        private int confidenceSum;
        private BigDecimal returnSum = BigDecimal.ZERO;
        private String marketRegime;
        private String patternType;
        private String patternName;
        private String direction;
        private LocalDate lastConfirmationDate;

        private void add(QuantPatternBacktestEventEntity event) {
            if (event == null) return;
            sampleCount++;
            marketRegime = normalize(event.getMarketRegime(), marketRegime == null ? "UNKNOWN" : marketRegime);
            if ("TARGET_HIT".equals(event.getOutcome())) targetHitCount++;
            else if ("INVALIDATED".equals(event.getOutcome())) invalidatedCount++;
            else if ("HORIZON".equals(event.getOutcome())) horizonCount++;
            if (event.getDirectionReturnPct() != null) {
                returnSum = returnSum.add(event.getDirectionReturnPct());
                returnCount++;
            }
            if (event.getConfidence() != null) {
                confidenceSum += event.getConfidence();
                confidenceCount++;
            }
            if (event.getConfirmationDate() != null && (lastConfirmationDate == null || event.getConfirmationDate().isAfter(lastConfirmationDate))) {
                lastConfirmationDate = event.getConfirmationDate();
            }
        }

        private BigDecimal hitRatePct() { return pct(targetHitCount, sampleCount); }
        private BigDecimal falseBreakoutRatePct() { return pct(invalidatedCount, sampleCount); }
        private BigDecimal averageReturnPct() { return average(returnSum, returnCount); }
        private Integer averageConfidence() { return confidenceCount <= 0 ? 0 : Math.round((float) confidenceSum / confidenceCount); }
    }
}
