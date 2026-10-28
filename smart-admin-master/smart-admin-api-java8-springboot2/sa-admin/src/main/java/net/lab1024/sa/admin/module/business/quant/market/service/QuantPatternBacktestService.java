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
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternAnalysisVO;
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
import java.util.LinkedHashMap;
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
        Map<Long, String> runScopes = new HashMap<>();
        Map<Long, Integer> runRecency = new HashMap<>();
        for (int index = 0; index < runs.size(); index++) {
            QuantPatternBacktestRunEntity run = runs.get(index);
            runScopes.put(run.getRunId(), run.getSecurityId() + "|"
                    + normalize(run.getPeriod(), "ALL") + "|"
                    + normalize(run.getAdjustType(), "ALL") + "|"
                    + normalize(run.getConfigVersion(), "UNKNOWN"));
            runRecency.put(run.getRunId(), index);
        }
        fillSummary(summary, events, runScopes, runRecency);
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

    void fillSummary(QuantPatternForwardValidationSummaryVO summary,
            List<QuantPatternBacktestEventEntity> events, Map<Long, String> runScopes,
            Map<Long, Integer> runRecency) {
        List<QuantPatternBacktestEventEntity> uniqueEvents = deduplicateEvents(
                events, runScopes, runRecency);
        summary.setDuplicateExcludedCount(Math.max(0, events.size() - uniqueEvents.size()));
        Accumulator total = new Accumulator();
        Map<String, Accumulator> regimeMap = new HashMap<>();
        Map<String, Accumulator> patternRegimeMap = new HashMap<>();
        for (QuantPatternBacktestEventEntity event : uniqueEvents) {
            total.add(event);
            String regimeKey = normalize(event.getMarketRegime(), "UNKNOWN");
            regimeMap.computeIfAbsent(regimeKey, key -> new Accumulator()).add(event);
            String patternKey = normalize(event.getPatternType(), "UNKNOWN") + "|"
                    + normalize(event.getDirection(), "UNKNOWN") + "|" + regimeKey;
            Accumulator patternAccumulator = patternRegimeMap.computeIfAbsent(patternKey, key -> new Accumulator());
            patternAccumulator.patternType = event.getPatternType();
            patternAccumulator.patternName = event.getPatternName();
            patternAccumulator.direction = event.getDirection();
            patternAccumulator.add(event);
        }
        summary.setSampleCount(total.sampleCount);
        summary.setUnresolvedCount(total.unresolvedCount);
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
        List<QuantPatternForwardValidationSummaryVO.PatternRegimeStat> riskStats =
                patternRegimeMap.values().stream()
                        .map(this::toPatternRegimeStat)
                        .filter(item -> item.getSampleCount() >= 3)
                        .sorted(Comparator
                                .comparing(QuantPatternForwardValidationSummaryVO.PatternRegimeStat::getFalseBreakoutRatePct)
                                .reversed()
                                .thenComparing(QuantPatternForwardValidationSummaryVO.PatternRegimeStat::getAverageDirectionReturnPct)
                                .thenComparing(QuantPatternForwardValidationSummaryVO.PatternRegimeStat::getSampleCount, Comparator.reverseOrder()))
                        .limit(10)
                        .collect(Collectors.toList());
        if (riskStats.isEmpty()) {
            riskStats = patternRegimeMap.values().stream()
                    .map(this::toPatternRegimeStat)
                    .sorted(Comparator
                            .comparing(QuantPatternForwardValidationSummaryVO.PatternRegimeStat::getFalseBreakoutRatePct)
                            .reversed()
                            .thenComparing(QuantPatternForwardValidationSummaryVO.PatternRegimeStat::getAverageDirectionReturnPct))
                    .limit(10)
                    .collect(Collectors.toList());
        }
        summary.setRiskPatternRegimeStats(riskStats);
        summary.setFailureReasonStats(buildFailureReasonStats(uniqueEvents));
        summary.setTimeSegmentStats(buildTimeSegmentStats(uniqueEvents));
        decorateConclusion(summary);
        appendAuditNote(summary);
    }

    QuantPatternAnalysisVO.PatternReliability buildReliability(
            QuantPatternAnalysisVO analysis, QuantPatternForwardValidationSummaryVO summary) {
        QuantPatternAnalysisVO.PatternReliability result =
                new QuantPatternAnalysisVO.PatternReliability();
        result.setMatchedPatternType(analysis == null ? null : analysis.getPatternType());
        result.setMatchedPatternName(analysis == null ? null : analysis.getPatternName());
        result.setMatchedDirection(analysis == null ? null : analysis.getDirection());
        result.setMatchedMarketRegime(analysis == null ? null : analysis.getMarketRegime());
        result.setSourceConclusion(summary == null ? null : summary.getConclusionLabel());
        if (summary != null) {
            result.setEvidenceGeneratedTime(summary.getLastRunTime());
            if (summary.getRecentRuns() != null) {
                result.setEvidenceStartDate(summary.getRecentRuns().stream()
                        .map(QuantPatternForwardValidationSummaryVO.RecentRun::getStartDate)
                        .filter(java.util.Objects::nonNull).min(LocalDate::compareTo).orElse(null));
                result.setEvidenceEndDate(summary.getRecentRuns().stream()
                        .map(QuantPatternForwardValidationSummaryVO.RecentRun::getEndDate)
                        .filter(java.util.Objects::nonNull).max(LocalDate::compareTo).orElse(null));
            }
        }
        if (analysis == null || !hasText(analysis.getPatternType()) || !hasText(analysis.getDirection())
                || "INSUFFICIENT_DATA".equals(analysis.getStatus()) || "REGIME_ONLY".equals(analysis.getStatus())) {
            result.setReliabilityStatus("NO_SAMPLE");
            result.setReliabilityLabel("无明确形态");
            result.setReliabilityNote("当前未识别出可统计的经典形态，历史样本池不参与评级。");
            result.getDecisionReasons().add("当前结果不是明确经典形态，无法按同类样本统计胜率。");
            result.getNextActions().add("继续观察结构演化，等待形成明确形态、突破或失效边界后再复核。");
            return result;
        }
        String state = normalize(analysis.getSignalState(), analysis.getPhase());
        result.getDecisionReasons().add("当前匹配：" + safeText(analysis.getPatternName(), analysis.getPatternType())
                + " / " + directionLabel(analysis.getDirection())
                + " / 状态 " + safeText(state, "UNKNOWN") + "。");
        if ("INVALIDATED".equals(state) || "STALE".equals(state) || "EXHAUSTED".equals(state)
                || "TARGET_REACHED".equals(state) || "TARGET_OVERSHOT".equals(state)) {
            result.setReliabilityStatus("LIFECYCLE_END");
            result.setReliabilityLabel("形态已结束");
            result.setReliabilityNote("当前形态已失效、过期或目标完成，仅保留历史研判，不再作为新的方向依据。");
            result.getDecisionReasons().add("生命周期状态已结束，历史胜率再好也不提升为可参考。");
            result.getNextActions().add("仅作为复盘样本留档；若出现新结构，需要重新触发形态研判。");
            return result;
        }
        List<QuantPatternForwardValidationSummaryVO.PatternRegimeStat> matches =
                summary == null || summary.getPatternRegimeStats() == null
                        ? Collections.emptyList()
                        : summary.getPatternRegimeStats().stream()
                        .filter(item -> normalize(analysis.getPatternType(), "").equals(normalize(item.getPatternType(), "")))
                        .filter(item -> normalize(analysis.getDirection(), "").equals(normalize(item.getDirection(), "")))
                        .collect(Collectors.toList());
        if (matches.isEmpty()) {
            result.setReliabilityStatus("NO_SAMPLE");
            result.setReliabilityLabel("缺少历史样本");
            result.setReliabilityNote("个人样本池尚未沉淀同类形态验证事件，建议先运行历史验证积累样本。");
            result.getDecisionReasons().add("样本池未找到同形态、同方向的历史验证事件。");
            result.getNextActions().add("在K线弹窗执行历史验证，优先覆盖当前周期、复权类型和常用标的。");
            return result;
        }
        QuantPatternForwardValidationSummaryVO.PatternRegimeStat preferred = matches.stream()
                .filter(item -> marketRegimeMatches(analysis.getMarketRegime(), item.getMarketRegime()))
                .max(Comparator.comparing(QuantPatternForwardValidationSummaryVO.PatternRegimeStat::getSampleCount))
                .orElse(null);
        boolean usePreferred = preferred != null && preferred.getSampleCount() >= 10;
        ReliabilityAggregate aggregate = aggregateReliability(
                usePreferred
                        ? Collections.singletonList(preferred) : matches);
        result.setSampleCount(aggregate.sampleCount);
        result.setHitRatePct(aggregate.hitRatePct());
        result.setAverageDirectionReturnPct(aggregate.averageReturnPct());
        result.setFalseBreakoutRatePct(aggregate.falseBreakoutRatePct());
        result.setMatchedMarketRegime(usePreferred ? preferred.getMarketRegime() : "ALL");
        result.setMatchedMarketRegimeLabel(usePreferred ? preferred.getMarketRegimeLabel() : "同类全样本");
        result.getDecisionReasons().add("匹配范围："
                + (usePreferred ? "优先采用同市场环境样本" : "同市场环境样本不足10条，退回同类全样本")
                + "。");
        result.getDecisionReasons().add("样本门槛：当前" + aggregate.sampleCount
                + "条，最低要求" + result.getMinimumSampleCount() + "条，可参考要求30条以上。");
        result.getDecisionReasons().add("历史表现：命中" + formatPct(aggregate.hitRatePct())
                + "，平均方向收益" + formatSignedPct(aggregate.averageReturnPct())
                + "，硬失效" + formatPct(aggregate.falseBreakoutRatePct()) + "。");
        if (aggregate.sampleCount < result.getMinimumSampleCount()) {
            result.setReliabilityStatus("INSUFFICIENT");
            result.setReliabilityLabel("样本不足");
            result.setReliabilityNote("同类形态样本仅" + aggregate.sampleCount
                    + "条，低于" + result.getMinimumSampleCount() + "条门槛，仅作结构观察。");
            result.getNextActions().add("继续补同类形态历史验证样本，达到20条后再看风险结论。");
            result.getNextActions().add("样本不足时不要把形态强度当作预测胜率。");
        } else if (aggregate.falseBreakoutRatePct().compareTo(new BigDecimal("45")) >= 0
                || aggregate.averageReturnPct().compareTo(BigDecimal.ZERO) < 0) {
            result.setReliabilityStatus("RISKY");
            result.setReliabilityLabel("历史风险偏高");
            result.setReliabilityNote("同类形态历史硬失效率偏高或平均方向收益为负，当前研判应降级为谨慎观察。");
            result.getDecisionReasons().add("触发风险降级：硬失效率不低于45%，或平均方向收益为负。");
            result.getNextActions().add("优先等待价格重新确认，且必须结合硬失效价和日线因子过滤。");
        } else if (aggregate.sampleCount >= 30
                && aggregate.hitRatePct().compareTo(new BigDecimal("55")) >= 0
                && aggregate.averageReturnPct().compareTo(BigDecimal.ZERO) > 0
                && aggregate.falseBreakoutRatePct().compareTo(new BigDecimal("35")) <= 0
                && ("CONFIRMED".equals(state) || "BREAKOUT_PENDING".equals(state))) {
            result.setReliabilityStatus("TRUSTED");
            result.setReliabilityLabel("可参考");
            result.setReliabilityNote("同类历史样本表现达到观察标准，仍需结合确认价、失效价和日线因子，不代表收益承诺。");
            result.getDecisionReasons().add("达到可参考条件：样本不低于30条、命中不低于55%、平均方向收益为正、硬失效不高于35%，且当前处于已确认或突破待确认。");
            result.getNextActions().add("可进入人工复核，但仍以确认价、失效价、盈亏比和日线因子作为最终过滤。");
        } else {
            result.setReliabilityStatus("WATCH");
            result.setReliabilityLabel("继续观察");
            result.setReliabilityNote("同类历史样本已有沉淀，但命中率、方向收益或当前确认状态尚不足以给出强参考。");
            result.getDecisionReasons().add("未同时满足可参考条件，或当前形态尚未进入确认状态。");
            result.getNextActions().add("等待突破确认、回踩不破或因子同向后再提高复核优先级。");
        }
        return result;
    }

    private String safeText(String value, String fallback) {
        return hasText(value) ? value : fallback;
    }

    private String directionLabel(String direction) {
        if ("BULLISH".equals(direction)) return "偏多";
        if ("BEARISH".equals(direction)) return "偏空";
        if ("NEUTRAL".equals(direction)) return "震荡";
        return safeText(direction, "方向未知");
    }

    private String formatPct(BigDecimal value) {
        if (value == null) return "--";
        return value.setScale(1, RoundingMode.HALF_UP).toPlainString() + "%";
    }

    private String formatSignedPct(BigDecimal value) {
        if (value == null) return "--";
        String prefix = value.compareTo(BigDecimal.ZERO) > 0 ? "+" : "";
        return prefix + value.setScale(2, RoundingMode.HALF_UP).toPlainString() + "%";
    }

    private ReliabilityAggregate aggregateReliability(
            List<QuantPatternForwardValidationSummaryVO.PatternRegimeStat> stats) {
        ReliabilityAggregate result = new ReliabilityAggregate();
        for (QuantPatternForwardValidationSummaryVO.PatternRegimeStat item : stats) {
            int sample = item.getSampleCount() == null ? 0 : item.getSampleCount();
            result.sampleCount += sample;
            result.targetHitCount += item.getTargetHitCount() == null ? 0 : item.getTargetHitCount();
            result.invalidatedCount += item.getInvalidatedCount() == null ? 0 : item.getInvalidatedCount();
            if (item.getAverageDirectionReturnPct() != null && sample > 0) {
                result.returnWeightedSum = result.returnWeightedSum.add(
                        item.getAverageDirectionReturnPct().multiply(BigDecimal.valueOf(sample)));
                result.returnWeight += sample;
            }
        }
        return result;
    }

    private boolean marketRegimeMatches(String current, String historical) {
        String left = normalize(current, "UNKNOWN");
        String right = normalize(historical, "UNKNOWN");
        if (left.equals(right)) return true;
        if ("UPTREND".equals(left)) return "TREND_UP".equals(right) || "UP".equals(right);
        if ("DOWNTREND".equals(left)) return "TREND_DOWN".equals(right) || "DOWN".equals(right);
        if ("RANGE".equals(left)) return "SIDEWAYS".equals(right);
        return false;
    }

    private List<QuantPatternBacktestEventEntity> deduplicateEvents(
            List<QuantPatternBacktestEventEntity> source, Map<Long, String> runScopes,
            Map<Long, Integer> runRecency) {
        List<QuantPatternBacktestEventEntity> ordered = new ArrayList<>(source);
        ordered.sort(Comparator
                .comparing((QuantPatternBacktestEventEntity item) ->
                        runRecency.getOrDefault(item.getRunId(), Integer.MAX_VALUE))
                .thenComparing(QuantPatternBacktestEventEntity::getConfirmationDate,
                        Comparator.nullsLast(Comparator.reverseOrder())));
        Map<String, QuantPatternBacktestEventEntity> unique = new LinkedHashMap<>();
        for (QuantPatternBacktestEventEntity event : ordered) {
            String scope = runScopes.getOrDefault(event.getRunId(), "UNKNOWN");
            String key = scope + "|" + normalize(event.getPatternKey(), "UNKNOWN") + "|"
                    + event.getConfirmationDate() + "|" + normalize(event.getDirection(), "UNKNOWN");
            unique.putIfAbsent(key, event);
        }
        return new ArrayList<>(unique.values());
    }

    private List<QuantPatternForwardValidationSummaryVO.FailureReasonStat> buildFailureReasonStats(
            List<QuantPatternBacktestEventEntity> events) {
        Map<String, FailureAccumulator> reasonMap = new HashMap<>();
        int failureCount = 0;
        for (QuantPatternBacktestEventEntity event : events) {
            String reason = failureReason(event);
            if (reason == null) continue;
            failureCount++;
            reasonMap.computeIfAbsent(reason, key -> new FailureAccumulator()).add(event);
        }
        final int totalFailures = failureCount;
        return reasonMap.entrySet().stream().map(entry -> {
            FailureAccumulator accumulator = entry.getValue();
            QuantPatternForwardValidationSummaryVO.FailureReasonStat item =
                    new QuantPatternForwardValidationSummaryVO.FailureReasonStat();
            item.setReasonCode(entry.getKey());
            item.setReasonLabel(failureReasonLabel(entry.getKey()));
            item.setCount(accumulator.count);
            item.setSharePct(pct(accumulator.count, totalFailures));
            item.setAverageDirectionReturnPct(average(accumulator.returnSum, accumulator.returnCount));
            item.setLastConfirmationDate(accumulator.lastConfirmationDate);
            return item;
        }).sorted(Comparator
                .comparing(QuantPatternForwardValidationSummaryVO.FailureReasonStat::getCount).reversed()
                .thenComparing(QuantPatternForwardValidationSummaryVO.FailureReasonStat::getAverageDirectionReturnPct))
                .collect(Collectors.toList());
    }

    private String failureReason(QuantPatternBacktestEventEntity event) {
        if (event == null || "TARGET_HIT".equals(event.getOutcome())
                || "NO_NEXT_BAR".equals(event.getOutcome())) return null;
        if ("INVALIDATED".equals(event.getOutcome())) {
            if (event.getTargetReachedDate() != null && event.getInvalidationDate() != null
                    && event.getTargetReachedDate().equals(event.getInvalidationDate())) {
                return "SAME_BAR_CONFLICT";
            }
            return "HARD_INVALIDATION";
        }
        if (event.getDirectionReturnPct() != null
                && event.getDirectionReturnPct().compareTo(BigDecimal.ZERO) < 0) {
            return "HORIZON_NEGATIVE";
        }
        return "HORIZON_NO_TARGET";
    }

    private String failureReasonLabel(String code) {
        if ("SAME_BAR_CONFLICT".equals(code)) return "同K线目标/止损冲突（按止损）";
        if ("HARD_INVALIDATION".equals(code)) return "确认后触发硬失效";
        if ("HORIZON_NEGATIVE".equals(code)) return "观察到期且方向收益为负";
        return "观察到期但未达到目标";
    }

    private List<QuantPatternForwardValidationSummaryVO.TimeSegmentStat> buildTimeSegmentStats(
            List<QuantPatternBacktestEventEntity> events) {
        List<LocalDate> dates = events.stream()
                .filter(item -> item.getConfirmationDate() != null
                        && !"NO_NEXT_BAR".equals(item.getOutcome()))
                .map(QuantPatternBacktestEventEntity::getConfirmationDate)
                .distinct().sorted().collect(Collectors.toList());
        if (dates.isEmpty()) return Collections.emptyList();
        int segmentCount = Math.min(3, dates.size());
        Map<LocalDate, Integer> segmentByDate = new HashMap<>();
        for (int index = 0; index < dates.size(); index++) {
            segmentByDate.put(dates.get(index), Math.min(segmentCount - 1,
                    index * segmentCount / dates.size()));
        }
        List<Accumulator> accumulators = new ArrayList<>();
        for (int index = 0; index < segmentCount; index++) accumulators.add(new Accumulator());
        for (QuantPatternBacktestEventEntity event : events) {
            Integer segment = segmentByDate.get(event.getConfirmationDate());
            if (segment != null) accumulators.get(segment).add(event);
        }
        List<QuantPatternForwardValidationSummaryVO.TimeSegmentStat> result = new ArrayList<>();
        for (int index = 0; index < segmentCount; index++) {
            final int segmentIndex = index;
            List<LocalDate> segmentDates = dates.stream()
                    .filter(date -> segmentByDate.get(date) == segmentIndex)
                    .collect(Collectors.toList());
            if (segmentDates.isEmpty()) continue;
            QuantPatternForwardValidationSummaryVO.TimeSegmentStat item =
                    new QuantPatternForwardValidationSummaryVO.TimeSegmentStat();
            applyAccumulator(item, accumulators.get(index));
            item.setSegmentNo(index + 1);
            item.setSegmentLabel(segmentCount == 3
                    ? new String[] {"早期", "中期", "近期"}[index] : "第" + (index + 1) + "段");
            item.setStartDate(segmentDates.get(0));
            item.setEndDate(segmentDates.get(segmentDates.size() - 1));
            result.add(item);
        }
        return result;
    }

    private void appendAuditNote(QuantPatternForwardValidationSummaryVO summary) {
        List<String> notes = new ArrayList<>();
        if (hasText(summary.getNote())) notes.add(summary.getNote());
        if (!summary.getFailureReasonStats().isEmpty()) {
            QuantPatternForwardValidationSummaryVO.FailureReasonStat primary =
                    summary.getFailureReasonStats().get(0);
            notes.add("主要失败原因：" + primary.getReasonLabel() + "，占失败样本"
                    + primary.getSharePct().stripTrailingZeros().toPlainString() + "%。");
        }
        if (summary.getDuplicateExcludedCount() != null && summary.getDuplicateExcludedCount() > 0) {
            notes.add("已排除" + summary.getDuplicateExcludedCount() + "条重复回测事件，避免重复运行放大样本量。");
        }
        if (summary.getUnresolvedCount() != null && summary.getUnresolvedCount() > 0) {
            notes.add(summary.getUnresolvedCount() + "条无下一根K线事件未计入命中率分母。");
        }
        summary.setNote(String.join(" ", notes));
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
        private int unresolvedCount;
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
            marketRegime = normalize(event.getMarketRegime(), marketRegime == null ? "UNKNOWN" : marketRegime);
            if (event.getConfirmationDate() != null && (lastConfirmationDate == null || event.getConfirmationDate().isAfter(lastConfirmationDate))) {
                lastConfirmationDate = event.getConfirmationDate();
            }
            if ("NO_NEXT_BAR".equals(event.getOutcome()) || event.getDirectionReturnPct() == null) {
                unresolvedCount++;
                return;
            }
            sampleCount++;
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
        }

        private BigDecimal hitRatePct() { return pct(targetHitCount, sampleCount); }
        private BigDecimal falseBreakoutRatePct() { return pct(invalidatedCount, sampleCount); }
        private BigDecimal averageReturnPct() { return average(returnSum, returnCount); }
        private Integer averageConfidence() { return confidenceCount <= 0 ? 0 : Math.round((float) confidenceSum / confidenceCount); }
    }

    private static class FailureAccumulator {
        private int count;
        private int returnCount;
        private BigDecimal returnSum = BigDecimal.ZERO;
        private LocalDate lastConfirmationDate;

        private void add(QuantPatternBacktestEventEntity event) {
            count++;
            if (event.getDirectionReturnPct() != null) {
                returnSum = returnSum.add(event.getDirectionReturnPct());
                returnCount++;
            }
            if (event.getConfirmationDate() != null && (lastConfirmationDate == null
                    || event.getConfirmationDate().isAfter(lastConfirmationDate))) {
                lastConfirmationDate = event.getConfirmationDate();
            }
        }
    }

    private static class ReliabilityAggregate {
        private int sampleCount;
        private int targetHitCount;
        private int invalidatedCount;
        private int returnWeight;
        private BigDecimal returnWeightedSum = BigDecimal.ZERO;

        private BigDecimal hitRatePct() { return pct(targetHitCount, sampleCount); }
        private BigDecimal falseBreakoutRatePct() { return pct(invalidatedCount, sampleCount); }
        private BigDecimal averageReturnPct() { return average(returnWeightedSum, returnWeight); }
    }
}
