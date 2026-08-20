package net.lab1024.sa.admin.module.business.quant.market.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.DecisionAnalyzeForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.StockDecisionVO;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantDecisionService;
import net.lab1024.sa.admin.module.business.quant.market.config.QuantPatternStrategyConfig;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.QuantPatternAnalysisForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternAnalysisVO;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 查询本地历史K线并执行可复核的形态研判。 */
@Service
public class QuantPatternAnalysisService {

    @Resource
    private QuantDailyQuoteDao dailyQuoteDao;

    @Resource
    private QuantPatternStrategyVersionService patternStrategyVersionService;

    @Resource
    private QuantDecisionService quantDecisionService;

    private final QuantPatternAnalysisEngine analysisEngine = new QuantPatternAnalysisEngine();
    private final QuantPatternHigherPeriodEvaluator higherPeriodEvaluator = new QuantPatternHigherPeriodEvaluator();

    /** 按请求周期聚合行情并返回形态、关键价位和条件化情景。 */
    public ResponseDTO<QuantPatternAnalysisVO> analyze(QuantPatternAnalysisForm form) {
        int count = Math.max(120, Math.min(1500, form.getCount() == null ? 600 : form.getCount()));
        QuantPatternStrategyConfig patternStrategyConfig = patternStrategyVersionService.effectiveConfig();
        if (patternStrategyConfig.isHigherPeriodFilterEnabled() && "week".equals(form.getPeriod())) {
            count = 1500;
        }
        List<QuantDailyQuoteEntity> source = dailyQuoteDao.selectList(new LambdaQueryWrapper<QuantDailyQuoteEntity>()
                .eq(QuantDailyQuoteEntity::getSecurityId, form.getSecurityId())
                .eq(QuantDailyQuoteEntity::getAdjustType, form.getAdjustType())
                .orderByDesc(QuantDailyQuoteEntity::getTradeDate)
                .last("LIMIT " + count));
        Collections.reverse(source);
        List<QuantDailyQuoteEntity> periodBars = aggregate(source, form.getPeriod());
        QuantPatternAnalysisVO result = analysisEngine.analyze(periodBars, form.getPeriod(), patternStrategyConfig);
        String higherPeriod = higherPeriod(form.getPeriod());
        higherPeriodEvaluator.evaluate(result, completedHigherPeriodBars(source, higherPeriod),
                higherPeriod, patternStrategyConfig);
        applyFactorAlignment(result, form);
        return ResponseDTO.ok(result);
    }


    /**
     * 将形态方向与当前用户的日线多因子结论做联动。形态仍是条件辅助；当因子明显冲突时，降为观察而不是继续绘制强主情景。
     */
    private void applyFactorAlignment(QuantPatternAnalysisVO result, QuantPatternAnalysisForm form) {
        if (result == null || form == null || !isDirectional(result.getDirection())) {
            if (result != null) {
                result.setFactorAlignmentStatus("NOT_APPLICABLE");
                result.setFactorAlignmentAdjustment(0);
                result.setFactorAlignmentNote("震荡或数据不足状态不做方向因子联动");
            }
            return;
        }
        Long employeeId = AdminRequestUtil.getRequestUserId();
        if (employeeId == null) {
            result.setFactorAlignmentStatus("INSUFFICIENT");
            result.setFactorAlignmentAdjustment(0);
            result.setFactorAlignmentNote("未获取到登录用户，暂不做日线因子联动");
            result.getRisks().add("未获取到登录用户，形态结果未叠加个人持仓和因子配置口径");
            return;
        }
        try {
            DecisionAnalyzeForm dailyForm = new DecisionAnalyzeForm();
            dailyForm.setSecurityId(form.getSecurityId());
            dailyForm.setForceRefresh(false);
            StockDecisionVO decision = quantDecisionService.analyzeForEmployee(employeeId, dailyForm).getData();
            if (decision == null || Boolean.FALSE.equals(decision.getDataSufficient())) {
                result.setFactorAlignmentStatus("INSUFFICIENT");
                result.setFactorAlignmentAdjustment(0);
                result.setFactorAlignmentNote(decision == null ? "日线因子结果为空" : StringUtils.defaultIfBlank(decision.getDataNote(), "日线因子数据不足"));
                result.getRisks().add("日线因子数据不足，形态仅作为图形观察，不能单独形成操作依据");
                return;
            }
            fillFactorFields(result, decision);
            FactorAlignment alignment = resolveFactorAlignment(result, decision);
            result.setFactorAlignmentStatus(alignment.status);
            result.setFactorAlignmentAdjustment(alignment.adjustment);
            result.setFactorAlignmentNote(alignment.note);
            result.setConfidence(clamp(value(result.getConfidence()) + alignment.adjustment, 0, 95));
            result.getEvidence().add(alignment.note + "；日线动作“" + StringUtils.defaultIfBlank(decision.getActionLabel(), decision.getAction())
                    + "”，综合评分" + (decision.getTotalScore() == null ? "--" : decision.getTotalScore()) + "分");
            if (alignment.demoteToWatch) {
                demoteToWatch(result, alignment.note);
            }
        } catch (RuntimeException exception) {
            result.setFactorAlignmentStatus("ERROR");
            result.setFactorAlignmentAdjustment(0);
            result.setFactorAlignmentNote("日线因子联动失败：" + exception.getMessage());
            result.getRisks().add("日线因子联动失败，当前形态仅保留图形和量价证据：" + exception.getMessage());
        }
    }

    private void fillFactorFields(QuantPatternAnalysisVO result, StockDecisionVO decision) {
        result.setFactorAction(decision.getAction());
        result.setFactorActionLabel(decision.getActionLabel());
        result.setFactorScore(decision.getTotalScore());
        result.setFactorConfidence(decision.getConfidence());
        result.setFactorQuoteDate(decision.getQuoteDate());
        result.setFactorStrategyVersionName(decision.getStrategyVersionName());
    }

    private FactorAlignment resolveFactorAlignment(QuantPatternAnalysisVO result, StockDecisionVO decision) {
        String patternDirection = result.getDirection();
        String factorBias = factorBias(decision.getAction());
        int score = value(decision.getTotalScore());
        if (patternDirection.equals(factorBias)) {
            return new FactorAlignment("FACTOR_ALIGNED", 5, "日线多因子方向与形态方向同向，形态参考强度小幅上调", false);
        }
        if (isDirectional(factorBias)) {
            return new FactorAlignment("FACTOR_CONFLICT", -18, "日线多因子方向与形态方向冲突，本形态降为观察", true);
        }
        if ("BULLISH".equals(patternDirection) && score < 60) {
            return new FactorAlignment("FACTOR_WEAK_SUPPORT", -8, "偏多形态缺少日线多因子评分支持，本形态只作观察", true);
        }
        if ("BEARISH".equals(patternDirection)) {
            return new FactorAlignment("FACTOR_NEUTRAL", -3, "偏空形态未得到日线因子明确确认，但保留风险观察", false);
        }
        return new FactorAlignment("FACTOR_NEUTRAL", 0, "日线多因子为中性，本形态保持条件观察", false);
    }

    private String factorBias(String action) {
        if ("BUY".equals(action) || "ADD".equals(action)) return "BULLISH";
        if ("REDUCE".equals(action) || "SELL".equals(action)) return "BEARISH";
        return "NEUTRAL";
    }

    private void demoteToWatch(QuantPatternAnalysisVO result, String reason) {
        if (isTerminalState(result.getSignalState()) || isTerminalState(result.getPhase())) return;
        result.setPhase("WATCH");
        result.setSignalState("WATCH");
        result.setSummary(reason + "；" + StringUtils.defaultString(result.getSummary()));
        if (result.getScenarios() != null) {
            result.getScenarios().removeIf(scenario -> "MAIN".equals(scenario.getCode()) && scenario.getWeight() != null && scenario.getWeight() > 25);
        }
        result.getRisks().add(reason + "，不要把当前形态路径当成买卖依据");
    }

    private boolean isDirectional(String direction) {
        return "BULLISH".equals(direction) || "BEARISH".equals(direction);
    }

    private boolean isTerminalState(String state) {
        return "TARGET_REACHED".equals(state) || "TARGET_OVERSHOT".equals(state)
                || "EXHAUSTED".equals(state) || "STALE".equals(state) || "INVALIDATED".equals(state);
    }

    private int value(Integer value) {
        return value == null ? 0 : value;
    }

    private int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static class FactorAlignment {
        private final String status;
        private final int adjustment;
        private final String note;
        private final boolean demoteToWatch;

        private FactorAlignment(String status, int adjustment, String note, boolean demoteToWatch) {
            this.status = status;
            this.adjustment = adjustment;
            this.note = note;
            this.demoteToWatch = demoteToWatch;
        }
    }

    /** 日线使用周线、周线使用月线；月线暂不继续向上推导。 */
    static String higherPeriod(String period) {
        return "day".equals(period) ? "week" : "week".equals(period) ? "month" : null;
    }

    /**
     * 聚合并剔除最后一个尚未完成的大周期，防止把周中/月中的临时收盘当成最终收盘。
     */
    static List<QuantDailyQuoteEntity> completedHigherPeriodBars(List<QuantDailyQuoteEntity> source,
            String higherPeriod) {
        if (higherPeriod == null || source == null || source.isEmpty()) return new ArrayList<>();
        List<QuantDailyQuoteEntity> result = aggregate(source, higherPeriod);
        LocalDate latestDate = source.get(source.size() - 1).getTradeDate();
        if (!result.isEmpty() && !isCompletedHigherPeriod(latestDate, higherPeriod)) {
            result.remove(result.size() - 1);
        }
        return result;
    }

    static boolean isCompletedHigherPeriod(LocalDate latestDate, String period) {
        if (latestDate == null) return false;
        if ("week".equals(period)) return latestDate.getDayOfWeek() == DayOfWeek.FRIDAY;
        if (!"month".equals(period)) return true;
        LocalDate lastBusinessDay = latestDate.with(TemporalAdjusters.lastDayOfMonth());
        while (lastBusinessDay.getDayOfWeek() == DayOfWeek.SATURDAY
                || lastBusinessDay.getDayOfWeek() == DayOfWeek.SUNDAY) {
            lastBusinessDay = lastBusinessDay.minusDays(1);
        }
        return !latestDate.isBefore(lastBusinessDay);
    }
    /** 将日K聚合为周K或月K；日线请求保持原始顺序。 */
    static List<QuantDailyQuoteEntity> aggregate(List<QuantDailyQuoteEntity> source, String period) {
        if (source == null || source.isEmpty()) return new ArrayList<>();
        if ("day".equals(period)) return new ArrayList<>(source);
        Map<String, List<QuantDailyQuoteEntity>> groups = new LinkedHashMap<>();
        for (QuantDailyQuoteEntity bar : source) {
            if (bar == null || bar.getTradeDate() == null) continue;
            String key = periodKey(bar.getTradeDate(), period);
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(bar);
        }
        List<QuantDailyQuoteEntity> result = new ArrayList<>();
        for (List<QuantDailyQuoteEntity> group : groups.values()) {
            if (!group.isEmpty()) result.add(aggregateGroup(group));
        }
        return result;
    }

    private static String periodKey(LocalDate date, String period) {
        if ("week".equals(period)) {
            return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString();
        }
        return YearMonth.from(date).toString();
    }

    private static QuantDailyQuoteEntity aggregateGroup(List<QuantDailyQuoteEntity> group) {
        QuantDailyQuoteEntity first = group.get(0);
        QuantDailyQuoteEntity last = group.get(group.size() - 1);
        QuantDailyQuoteEntity result = new QuantDailyQuoteEntity();
        result.setSecurityId(last.getSecurityId());
        result.setAdjustType(last.getAdjustType());
        result.setTradeDate(last.getTradeDate());
        result.setOpenPrice(first.getOpenPrice());
        result.setClosePrice(last.getClosePrice());
        result.setPrevClose(first.getPrevClose());
        BigDecimal high = null;
        BigDecimal low = null;
        BigDecimal amount = BigDecimal.ZERO;
        long volume = 0L;
        for (QuantDailyQuoteEntity bar : group) {
            if (bar.getHighPrice() != null && (high == null || bar.getHighPrice().compareTo(high) > 0)) high = bar.getHighPrice();
            if (bar.getLowPrice() != null && (low == null || bar.getLowPrice().compareTo(low) < 0)) low = bar.getLowPrice();
            if (bar.getAmount() != null) amount = amount.add(bar.getAmount());
            if (bar.getVolume() != null && bar.getVolume() > 0L) {
                volume = Long.MAX_VALUE - volume < bar.getVolume() ? Long.MAX_VALUE : volume + bar.getVolume();
            }
        }
        result.setHighPrice(high);
        result.setLowPrice(low);
        result.setAmount(amount);
        result.setVolume(volume);
        return result;
    }
}
