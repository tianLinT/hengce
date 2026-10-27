package net.lab1024.sa.admin.module.business.quant.market.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.DecisionAnalyzeForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.StockDecisionVO;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantDecisionService;
import net.lab1024.sa.admin.module.business.quant.market.config.QuantPatternStrategyConfig;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.QuantPatternAnalysisForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternAnalysisVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternForwardValidationSummaryVO;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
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
    private QuantSecurityDao securityDao;

    @Resource
    private QuantPatternStrategyVersionService patternStrategyVersionService;

    @Resource
    private QuantDecisionService quantDecisionService;

    @Resource
    private QuantPatternBacktestService patternBacktestService;

    private final QuantPatternAnalysisEngine analysisEngine = new QuantPatternAnalysisEngine();
    private final QuantPatternHigherPeriodEvaluator higherPeriodEvaluator = new QuantPatternHigherPeriodEvaluator();

    /** 按请求周期聚合行情并返回形态、关键价位和条件化情景。 */
    public ResponseDTO<QuantPatternAnalysisVO> analyze(QuantPatternAnalysisForm form) {
        return analyze(form, AdminRequestUtil.getRequestUserId());
    }

    /** 后台样本任务使用的显式用户口径分析入口。 */
    public ResponseDTO<QuantPatternAnalysisVO> analyze(QuantPatternAnalysisForm form, Long employeeId) {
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
        applyMomentumEvidence(result, periodBars);
        QuantSecurityEntity security = securityDao.selectById(form.getSecurityId());
        applyMarketContext(result, security);
        ensureConceptForwardScenarios(result, periodBars, security);
        String higherPeriod = higherPeriod(form.getPeriod());
        higherPeriodEvaluator.evaluate(result, completedHigherPeriodBars(source, higherPeriod),
                higherPeriod, patternStrategyConfig);
        applyFactorAlignment(result, form, employeeId);
        applyPatternReliability(result, form);
        applyReviewChecklist(result);
        return ResponseDTO.ok(result);
    }

    /**
     * 行业/概念只是外部上下文，不混入形态强度或方向评分；缺失时明确告知前端，避免把人工板块判断误认为模型结论。
     */
    private static void applyMarketContext(QuantPatternAnalysisVO result, QuantSecurityEntity security) {
        if (result == null || security == null) return;
        result.setSecurityId(security.getSecurityId());
        result.setIndustryName(StringUtils.trimToNull(security.getIndustryName()));
        result.setConceptNames(StringUtils.trimToNull(security.getConceptNames()));
        boolean industryAvailable = StringUtils.isNotBlank(result.getIndustryName());
        boolean conceptAvailable = StringUtils.isNotBlank(result.getConceptNames());
        if (industryAvailable && conceptAvailable) {
            result.setMarketContextStatus("AVAILABLE");
            result.setMarketContextNote("已载入标的行业和概念标签；板块信息仅作上下文，不改变形态评分。");
        } else if (industryAvailable) {
            result.setMarketContextStatus("CONCEPT_UNAVAILABLE");
            result.setMarketContextNote("行业已覆盖，但概念标签尚未覆盖；当前研判只使用价格、成交量、均线和已有因子。");
        } else {
            result.setMarketContextStatus("INDUSTRY_UNAVAILABLE");
            result.setMarketContextNote("行业和概念标签均未覆盖；当前研判不使用板块方向，避免引入未经验证的主观判断。");
        }
    }

    /**
     * 概念板块的经典形态可能已经达到目标或过期，信号校验器会有意清空旧路径。
     * 这时仍应给用户展示基于当前区间的条件化观察路径，避免把“没有旧形态路径”误解为“无法研判”。
     * 该兜底只适用于有足够日/周/月K线的 CONCEPT 标的，股票等其他类型继续沿用原有生命周期语义。
     */
    static void ensureConceptForwardScenarios(QuantPatternAnalysisVO result,
            List<QuantDailyQuoteEntity> bars, QuantSecurityEntity security) {
        if (result == null || bars == null || bars.size() < 60 || security == null
                || !"CONCEPT".equalsIgnoreCase(security.getSecurityType())
                || result.getScenarios() == null || !result.getScenarios().isEmpty()) return;

        QuantDailyQuoteEntity latestBar = bars.get(bars.size() - 1);
        if (latestBar == null || latestBar.getClosePrice() == null
                || latestBar.getClosePrice().compareTo(BigDecimal.ZERO) <= 0) return;
        double current = latestBar.getClosePrice().doubleValue();
        int start = Math.max(0, bars.size() - 40);
        double low = Double.MAX_VALUE;
        double high = -Double.MAX_VALUE;
        for (int index = start; index < bars.size(); index++) {
            QuantDailyQuoteEntity bar = bars.get(index);
            if (bar == null) continue;
            if (bar.getLowPrice() != null) low = Math.min(low, bar.getLowPrice().doubleValue());
            if (bar.getHighPrice() != null) high = Math.max(high, bar.getHighPrice().doubleValue());
        }
        if (!(low > 0D) || !(high >= low)) return;
        double atr = averageTrueRange(bars, 14);
        double range = Math.max(high - low, Math.max(atr * 2D, current * 0.04D));
        QuantDailyQuoteEntity startBar = bars.get(start);
        double startClose = startBar == null || startBar.getClosePrice() == null
                ? current : startBar.getClosePrice().doubleValue();
        boolean bullish = current >= startClose;
        double support = Math.max(0.01D, Math.min(current - atr, low));
        double resistance = Math.max(current + atr, high);
        double target = bullish
                ? current + range * 0.50D
                : Math.max(0.01D, current - range * 0.50D);
        double invalidation = bullish ? support : resistance;

        result.getScenarios().clear();
        QuantPatternAnalysisVO.Scenario main = conceptScenario("CONCEPT_MAIN", "当前趋势观察",
                bullish ? "BULLISH" : "BEARISH", "#f4c20d", 50,
                bullish ? "收盘站稳近期压力并放量" : "收盘跌破近期支撑并放量",
                bullish ? "重新跌回近期支撑" : "重新站回近期压力");
        conceptPoint(main, "当前", latestBar.getTradeDate(), 0, current);
        conceptPoint(main, "T+5观察", null, 5, interpolate(current, target, 0.25D));
        conceptPoint(main, "T+10观察", null, 10, interpolate(current, target, 0.60D));
        conceptPoint(main, "T+20观察", null, 20, target);
        result.getScenarios().add(main);

        QuantPatternAnalysisVO.Scenario alternate = conceptScenario("CONCEPT_ALTERNATE", "区间整理",
                "NEUTRAL", "#29b6f6", 30, "价格在近期高低点内震荡", "收盘有效脱离近期区间");
        conceptPoint(alternate, "当前", latestBar.getTradeDate(), 0, current);
        conceptPoint(alternate, "T+5观察", null, 5, bullish ? resistance : support);
        conceptPoint(alternate, "T+10观察", null, 10, (support + resistance) / 2D);
        conceptPoint(alternate, "T+20观察", null, 20, bullish ? resistance : support);
        result.getScenarios().add(alternate);

        QuantPatternAnalysisVO.Scenario invalid = conceptScenario("CONCEPT_INVALID", "反向破位",
                bullish ? "BEARISH" : "BULLISH", "#ff4d4f", 20,
                bullish ? "有效跌破近期支撑" : "有效突破近期压力",
                bullish ? "重新回到支撑上方" : "重新回到压力下方");
        conceptPoint(invalid, "当前", latestBar.getTradeDate(), 0, current);
        conceptPoint(invalid, "T+5风险", null, 5, invalidation);
        conceptPoint(invalid, "T+10风险", null, 10, invalidation);
        conceptPoint(invalid, "T+20风险", null, 20, invalidation);
        result.getScenarios().add(invalid);

        result.getEvidence().add("原概念形态路径已完成或过期，已切换为最近40根K线的当前区间条件路径");
        result.getRisks().add("概念板块当前路径是区间和ATR条件推演，不代表原三重顶/底形态重新生效");
    }

    private static QuantPatternAnalysisVO.Scenario conceptScenario(String code, String name, String direction,
            String color, int weight, String trigger, String invalidCondition) {
        QuantPatternAnalysisVO.Scenario scenario = new QuantPatternAnalysisVO.Scenario();
        scenario.setCode(code);
        scenario.setName(name);
        scenario.setDirection(direction);
        scenario.setColor(color);
        scenario.setWeight(weight);
        scenario.setTrigger(trigger);
        scenario.setInvalidCondition(invalidCondition);
        return scenario;
    }

    private static void conceptPoint(QuantPatternAnalysisVO.Scenario scenario, String label,
            LocalDate date, int futureBars, double price) {
        QuantPatternAnalysisVO.ScenarioPoint point = new QuantPatternAnalysisVO.ScenarioPoint();
        point.setLabel(label);
        point.setTradeDate(date);
        point.setFutureBars(futureBars);
        point.setPrice(BigDecimal.valueOf(Math.max(0.01D, price)).setScale(6, RoundingMode.HALF_UP));
        scenario.getPoints().add(point);
    }

    private static double interpolate(double start, double end, double ratio) {
        return start + (end - start) * Math.max(0D, Math.min(1D, ratio));
    }

    private static double averageTrueRange(List<QuantDailyQuoteEntity> bars, int period) {
        int start = Math.max(1, bars.size() - period);
        double sum = 0D;
        int count = 0;
        for (int index = start; index < bars.size(); index++) {
            QuantDailyQuoteEntity current = bars.get(index);
            QuantDailyQuoteEntity previous = bars.get(index - 1);
            if (current == null || previous == null || current.getHighPrice() == null
                    || current.getLowPrice() == null || previous.getClosePrice() == null) continue;
            double high = current.getHighPrice().doubleValue();
            double low = current.getLowPrice().doubleValue();
            double previousClose = previous.getClosePrice().doubleValue();
            sum += Math.max(high - low, Math.max(Math.abs(high - previousClose), Math.abs(low - previousClose)));
            count++;
        }
        return count == 0 ? 0D : sum / count;
    }

    /** 汇总价格状态、盈亏比、因子、大周期和历史样本，给人工复核一个保守清单。 */
    static void applyReviewChecklist(QuantPatternAnalysisVO result) {
        if (result == null) return;
        List<QuantPatternAnalysisVO.PatternReviewItem> items = new ArrayList<>();
        if (!hasClearPattern(result)) {
            items.add(reviewItem("PRICE_STATE", "形态状态", "WATCH",
                    "当前未识别出明确经典形态，先按结构观察。"));
            result.setReviewChecklist(items);
            result.setReviewConclusion("NO_PATTERN");
            result.setReviewConclusionLabel("无明确形态");
            return;
        }
        items.add(priceStateReview(result));
        items.add(riskRewardReview(result));
        items.add(factorReview(result));
        // Older/manual review objects may not have market bars attached. Keep their
        // historical checklist semantics; live analysis always sets momentumStatus.
        if (StringUtils.isNotBlank(result.getMomentumStatus())) {
            items.add(momentumReview(result));
        }
        items.add(higherPeriodReview(result));
        items.add(historySampleReview(result));
        items.add(marketRiskReview(result));
        result.setReviewChecklist(items);
        long riskCount = items.stream().filter(item -> "RISK".equals(item.getStatus())).count();
        long passCount = items.stream().filter(item -> "PASS".equals(item.getStatus())).count();
        if (riskCount > 0) {
            result.setReviewConclusion("RISK");
            result.setReviewConclusionLabel("谨慎复核");
        } else if (passCount == items.size()) {
            result.setReviewConclusion("READY");
            result.setReviewConclusionLabel("可进入复核");
        } else {
            result.setReviewConclusion("OBSERVE");
            result.setReviewConclusionLabel("继续观察");
        }
    }

    private static boolean hasClearPattern(QuantPatternAnalysisVO result) {
        return result != null
                && StringUtils.isNotBlank(result.getPatternType())
                && StringUtils.isNotBlank(result.getDirection())
                && !"INSUFFICIENT_DATA".equals(result.getStatus())
                && !"REGIME_ONLY".equals(result.getStatus());
    }

    private static QuantPatternAnalysisVO.PatternReviewItem priceStateReview(QuantPatternAnalysisVO result) {
        String state = StringUtils.defaultIfBlank(result.getSignalState(), result.getPhase());
        if (isTerminalReviewState(state)) {
            return reviewItem("PRICE_STATE", "形态状态", "RISK",
                    "形态已失效、过期或目标完成，不再作为新的方向依据。");
        }
        if ("CONFIRMED".equals(state) || "BREAKOUT_PENDING".equals(state)) {
            return reviewItem("PRICE_STATE", "形态状态", "PASS",
                    "当前处于已确认或突破待确认，可进入下一项复核。");
        }
        return reviewItem("PRICE_STATE", "形态状态", "WATCH",
                "形态仍在形成或观察中，等待确认价、突破边界或回踩不破。");
    }

    private static QuantPatternAnalysisVO.PatternReviewItem riskRewardReview(QuantPatternAnalysisVO result) {
        BigDecimal ratio = result.getRiskRewardRatio();
        if (ratio == null || ratio.compareTo(BigDecimal.ZERO) <= 0) {
            return reviewItem("RISK_REWARD", "盈亏比", "WATCH",
                    "目标价或失效价证据不足，暂不能量化盈亏比。");
        }
        if (ratio.compareTo(new BigDecimal("1.50")) >= 0) {
            return reviewItem("RISK_REWARD", "盈亏比", "PASS",
                    "盈亏比约" + ratio.setScale(2, RoundingMode.HALF_UP).toPlainString()
                            + ":1，达到人工复核基线。");
        }
        if (ratio.compareTo(BigDecimal.ONE) >= 0) {
            return reviewItem("RISK_REWARD", "盈亏比", "WATCH",
                    "盈亏比约" + ratio.setScale(2, RoundingMode.HALF_UP).toPlainString()
                            + ":1，空间一般，需要更强因子或样本证据支撑。");
        }
        return reviewItem("RISK_REWARD", "盈亏比", "RISK",
                "盈亏比约" + ratio.setScale(2, RoundingMode.HALF_UP).toPlainString()
                        + ":1，目标空间不足以覆盖失效风险。");
    }

    private static QuantPatternAnalysisVO.PatternReviewItem factorReview(QuantPatternAnalysisVO result) {
        String status = result.getFactorAlignmentStatus();
        if ("FACTOR_ALIGNED".equals(status)) {
            return reviewItem("FACTOR_ALIGNMENT", "日线因子", "PASS",
                    StringUtils.defaultIfBlank(result.getFactorAlignmentNote(), "日线因子方向与形态同向。"));
        }
        if ("FACTOR_CONFLICT".equals(status) || "FACTOR_WEAK_SUPPORT".equals(status)) {
            return reviewItem("FACTOR_ALIGNMENT", "日线因子", "RISK",
                    StringUtils.defaultIfBlank(result.getFactorAlignmentNote(), "日线因子与形态冲突或支撑不足。"));
        }
        return reviewItem("FACTOR_ALIGNMENT", "日线因子", "WATCH",
                StringUtils.defaultIfBlank(result.getFactorAlignmentNote(), "日线因子中性、缺失或暂不适用。"));
    }

    private static QuantPatternAnalysisVO.PatternReviewItem momentumReview(QuantPatternAnalysisVO result) {
        String status = result.getMomentumStatus();
        if ("ALIGNED".equals(status) && "CONFIRMED".equals(result.getVolumeConfirmationStatus())) {
            return reviewItem("MOMENTUM_CONFIRMATION", "MACD/量价", "PASS",
                    StringUtils.defaultIfBlank(result.getMomentumNote(), "动量与当前形态同向，且成交量对确认有支持。"));
        }
        if ("CONFLICT".equals(status)) {
            return reviewItem("MOMENTUM_CONFIRMATION", "MACD/量价", "RISK",
                    StringUtils.defaultIfBlank(result.getMomentumNote(), "MACD动量与当前形态方向冲突，先观察而不是追价。"));
        }
        return reviewItem("MOMENTUM_CONFIRMATION", "MACD/量价", "WATCH",
                StringUtils.defaultIfBlank(result.getMomentumNote(), "动量或成交量证据不足，等待价格确认。"));
    }

    /** 计算日/周/月聚合K线的MACD和相对成交量，只作为可复核证据。 */
    static void applyMomentumEvidence(QuantPatternAnalysisVO result, List<QuantDailyQuoteEntity> bars) {
        if (result == null || bars == null || bars.size() < 35) {
            if (result != null) {
                result.setMomentumStatus("INSUFFICIENT");
                result.setVolumeConfirmationStatus("INSUFFICIENT");
                result.setMomentumNote("有效K线不足35根，暂不计算MACD/量价确认。");
            }
            return;
        }
        double ema12 = 0D;
        double ema26 = 0D;
        double dea = 0D;
        boolean initialized = false;
        double dif = 0D;
        for (QuantDailyQuoteEntity bar : bars) {
            if (bar == null || bar.getClosePrice() == null) continue;
            double close = bar.getClosePrice().doubleValue();
            if (!initialized) {
                ema12 = close;
                ema26 = close;
                dif = 0D;
                dea = 0D;
                initialized = true;
            } else {
                ema12 = ema12 * 11D / 13D + close * 2D / 13D;
                ema26 = ema26 * 25D / 27D + close * 2D / 27D;
                dif = ema12 - ema26;
                dea = dea * 8D / 10D + dif * 2D / 10D;
            }
        }
        if (!initialized) return;
        double histogram = (dif - dea) * 2D;
        result.setMacdDif(BigDecimal.valueOf(dif).setScale(6, RoundingMode.HALF_UP));
        result.setMacdDea(BigDecimal.valueOf(dea).setScale(6, RoundingMode.HALF_UP));
        result.setMacdHistogram(BigDecimal.valueOf(histogram).setScale(6, RoundingMode.HALF_UP));
        String direction = result.getDirection();
        boolean bullish = dif > dea && histogram > 0D;
        boolean bearish = dif < dea && histogram < 0D;
        if ("BULLISH".equals(direction) && bullish || "BEARISH".equals(direction) && bearish) {
            result.setMomentumStatus("ALIGNED");
        } else if ("BULLISH".equals(direction) && bearish || "BEARISH".equals(direction) && bullish) {
            result.setMomentumStatus("CONFLICT");
        } else {
            result.setMomentumStatus("NEUTRAL");
        }
        int end = bars.size();
        int start = Math.max(0, end - 20);
        double volumeSum = 0D;
        int volumeCount = 0;
        for (int i = start; i < end - 1; i++) {
            Long volume = bars.get(i).getVolume();
            if (volume != null && volume > 0) { volumeSum += volume; volumeCount++; }
        }
        Long latestVolume = bars.get(end - 1).getVolume();
        if (latestVolume == null || latestVolume <= 0 || volumeCount < 10) {
            result.setVolumeConfirmationStatus("INSUFFICIENT");
        } else if (latestVolume.doubleValue() >= volumeSum / volumeCount * 1.10D) {
            result.setVolumeConfirmationStatus("CONFIRMED");
        } else {
            result.setVolumeConfirmationStatus("WEAK");
        }
        String note = "MACD DIF " + result.getMacdDif() + "，DEA " + result.getMacdDea() + "，柱体 " + result.getMacdHistogram();
        if ("ALIGNED".equals(result.getMomentumStatus())) note += "，动量与形态同向";
        if ("CONFLICT".equals(result.getMomentumStatus())) note += "，动量与形态冲突，降级为观察";
        if ("CONFIRMED".equals(result.getVolumeConfirmationStatus())) note += "，最新成交量高于20日均量，量能确认";
        else if ("WEAK".equals(result.getVolumeConfirmationStatus())) note += "，最新成交量未明显放大";
        result.setMomentumNote(note);
        if ("CONFLICT".equals(result.getMomentumStatus())) result.getRisks().add("MACD动量与形态方向冲突，避免把图形路径当作已确认信号");
        result.getEvidence().add(note);
    }

    private static QuantPatternAnalysisVO.PatternReviewItem higherPeriodReview(QuantPatternAnalysisVO result) {
        String status = result.getHigherPeriodStatus();
        if ("ALIGNED".equals(status)) {
            return reviewItem("HIGHER_PERIOD", "大周期", "PASS", "大周期趋势与当前形态同向。");
        }
        if ("CONFLICT".equals(status)) {
            return reviewItem("HIGHER_PERIOD", "大周期", "RISK", "大周期趋势与当前形态方向冲突。");
        }
        return reviewItem("HIGHER_PERIOD", "大周期", "WATCH", "大周期中性、未启用或证据不足。");
    }

    private static QuantPatternAnalysisVO.PatternReviewItem historySampleReview(QuantPatternAnalysisVO result) {
        QuantPatternAnalysisVO.PatternReliability reliability = result.getPatternReliability();
        String status = reliability == null ? null : reliability.getReliabilityStatus();
        String note = reliability == null ? null : reliability.getReliabilityNote();
        if ("TRUSTED".equals(status)) {
            return reviewItem("HISTORY_SAMPLE", "历史样本", "PASS",
                    StringUtils.defaultIfBlank(note, "同类历史样本达到可参考标准。"));
        }
        if ("RISKY".equals(status) || "LIFECYCLE_END".equals(status)) {
            return reviewItem("HISTORY_SAMPLE", "历史样本", "RISK",
                    StringUtils.defaultIfBlank(note, "历史样本或生命周期状态提示风险。"));
        }
        return reviewItem("HISTORY_SAMPLE", "历史样本", "WATCH",
                StringUtils.defaultIfBlank(note, "历史样本不足或仍需继续观察。"));
    }

    private static QuantPatternAnalysisVO.PatternReviewItem marketRiskReview(QuantPatternAnalysisVO result) {
        if (Boolean.TRUE.equals(result.getLowLiquidityFlag())) {
            return reviewItem("MARKET_RISK", "市场风险", "RISK", "低流动性环境，形态信号容易失真。");
        }
        if (Boolean.TRUE.equals(result.getHighVolatilityFlag())) {
            return reviewItem("MARKET_RISK", "市场风险", "WATCH", "高波动环境，需降低仓位假设并严守失效价。");
        }
        return reviewItem("MARKET_RISK", "市场风险", "PASS", "未触发高波动或低流动性风险标记。");
    }

    private static QuantPatternAnalysisVO.PatternReviewItem reviewItem(
            String code, String label, String status, String note) {
        QuantPatternAnalysisVO.PatternReviewItem item = new QuantPatternAnalysisVO.PatternReviewItem();
        item.setCode(code);
        item.setLabel(label);
        item.setStatus(status);
        item.setStatusLabel(reviewStatusLabel(status));
        item.setNote(note);
        return item;
    }

    private static String reviewStatusLabel(String status) {
        if ("PASS".equals(status)) return "通过";
        if ("RISK".equals(status)) return "风险";
        return "观察";
    }

    private static boolean isTerminalReviewState(String state) {
        return "TARGET_REACHED".equals(state) || "TARGET_OVERSHOT".equals(state)
                || "EXHAUSTED".equals(state) || "STALE".equals(state) || "INVALIDATED".equals(state);
    }

    /** 将当前形态和用户已沉淀的历史验证样本池关联，给出保守可信等级。 */
    private void applyPatternReliability(QuantPatternAnalysisVO result, QuantPatternAnalysisForm form) {
        if (result == null || form == null) return;
        try {
            QuantPatternForwardValidationSummaryVO summary = patternBacktestService
                    .forwardSummary(null, form.getPeriod(), form.getAdjustType(), 80)
                    .getData();
            result.setPatternReliability(patternBacktestService.buildReliability(result, summary));
            applyReliabilityConfidenceGuard(result);
        } catch (RuntimeException exception) {
            QuantPatternAnalysisVO.PatternReliability reliability =
                    new QuantPatternAnalysisVO.PatternReliability();
            reliability.setReliabilityStatus("NO_SAMPLE");
            reliability.setReliabilityLabel("样本池不可用");
            reliability.setReliabilityNote("读取形态历史验证样本失败，当前仅保留结构研判：" + exception.getMessage());
            result.setPatternReliability(reliability);
            applyReliabilityConfidenceGuard(result);
            result.getRisks().add("形态历史样本池读取失败，本次可信等级未叠加历史表现：" + exception.getMessage());
        }
    }

    /**
     * 结构评分是形态匹配分，不是统计概率。历史样本不足或风险偏高时，限制对外展示的强度，
     * 避免高结构分掩盖低成熟度证据。该限制只影响研判展示，不参与候选池因子评分。
     */
    static void applyReliabilityConfidenceGuard(QuantPatternAnalysisVO result) {
        if (result == null || result.getPatternReliability() == null || result.getConfidence() == null) return;
        String status = result.getPatternReliability().getReliabilityStatus();
        int cap;
        if ("TRUSTED".equals(status)) cap = 95;
        else if ("WATCH".equals(status)) cap = 70;
        else if ("RISKY".equals(status)) cap = 45;
        else if ("LIFECYCLE_END".equals(status)) cap = 25;
        else cap = 60;
        if (result.getConfidence() <= cap) return;
        int original = result.getConfidence();
        result.setConfidence(cap);
        result.getEvidence().add("历史成熟度" + status + "，结构强度由" + original + "限制为" + cap
                + "；该分数仍不是历史胜率");
        result.getRisks().add("历史样本成熟度不足以支持高强度结论，当前仅作条件观察");
    }


    /**
     * 将形态方向与当前用户的日线多因子结论做联动。形态仍是条件辅助；当因子明显冲突时，降为观察而不是继续绘制强主情景。
     */
    private void applyFactorAlignment(QuantPatternAnalysisVO result, QuantPatternAnalysisForm form, Long employeeId) {
        if (result == null || form == null || !isDirectional(result.getDirection())) {
            if (result != null) {
                result.setFactorAlignmentStatus("NOT_APPLICABLE");
                result.setFactorAlignmentAdjustment(0);
                result.setFactorAlignmentNote("震荡或数据不足状态不做方向因子联动");
            }
            return;
        }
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
