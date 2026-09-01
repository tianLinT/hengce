package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.FactorLayerValidationForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

/** 严格按训练、标签隔离和样本外区间执行横截面 Walk-forward。 */
class QuantWalkForwardValidationEngine {

    static final String METHOD_VERSION = "WALK_FORWARD_CROSS_SECTION_V1";
    private static final int MIN_DAILY_SAMPLE = 10;
    private static final int TOP_K = 10;
    private static final List<String> FACTOR_CODES = Arrays.asList(
            "TREND", "MOMENTUM", "VOLUME", "RISK", "STABILITY", "FUNDAMENTAL");

    private final QuantCrossSectionValidationEngine crossSectionEngine = new QuantCrossSectionValidationEngine();

    FactorLayerValidationResultVO.WalkForwardValidationVO evaluate(
            List<Observation> source,
            QuantFactorConfigEntity config,
            FactorLayerValidationForm form,
            int labelEmbargoDays) {
        FactorLayerValidationResultVO.WalkForwardValidationVO result = new FactorLayerValidationResultVO.WalkForwardValidationVO();
        result.setMethodVersion(METHOD_VERSION);
        int trainingDays = safe(form.getWalkForwardTrainingDays(), 504, 126, 1260);
        int validationDays = safe(form.getWalkForwardValidationDays(), 63, 21, 252);
        int stepDays = safe(form.getWalkForwardStepDays(), 21, 5, 126);
        int maxWindows = safe(form.getWalkForwardMaxWindows(), 12, 1, 24);
        int embargoDays = Math.max(1, labelEmbargoDays);
        int weightStep = safe(form.getWalkForwardWeightStep(), 2, 1, 5);
        result.setTrainingTradingDays(trainingDays);
        result.setLabelEmbargoTradingDays(embargoDays);
        result.setValidationTradingDays(validationDays);
        result.setStepTradingDays(stepDays);

        if (!Boolean.TRUE.equals(form.getWalkForwardEnabled())) {
            result.setConclusion("DISABLED");
            result.setConclusionLabel("未启用");
            result.setNote("本次请求未执行严格 Walk-forward。");
            return result;
        }

        List<Observation> observations = source == null ? Collections.emptyList() : source.stream()
                .filter(item -> item != null && item.scoreDate != null && item.relativeReturn != null)
                .collect(Collectors.toList());
        List<LocalDate> dates = new ArrayList<>(observations.stream().map(item -> item.scoreDate)
                .collect(Collectors.toCollection(TreeSet::new)));
        List<ParameterCandidate> candidates = parameterCandidates(config, weightStep);
        result.setParameterCandidateCount(candidates.size());
        List<WindowRange> ranges = buildWindows(dates, trainingDays, embargoDays, validationDays, stepDays, maxWindows);
        if (ranges.isEmpty()) {
            result.getWindows().add(insufficientWindow(dates, trainingDays, embargoDays, validationDays));
            summarize(result);
            return result;
        }

        String previousSignature = null;
        for (WindowRange range : ranges) {
            List<Observation> training = between(observations, range.trainingStart, range.trainingEnd);
            List<Observation> validation = between(observations, range.validationStart, range.validationEnd);
            ParameterCandidate selected = selectCandidate(training, candidates, form);
            Metrics trainingMetrics = metrics(training, selected, form);
            Metrics validationMetrics = metrics(validation, selected, form);
            FactorLayerValidationResultVO.WalkForwardWindowVO window = toWindow(
                    range, selected, trainingMetrics, validationMetrics, trainingDays, validationDays);
            boolean changed = previousSignature != null && !previousSignature.equals(selected.signature());
            window.setParameterChanged(changed);
            previousSignature = selected.signature();
            result.getWindows().add(window);
        }
        summarize(result);
        return result;
    }

    private List<WindowRange> buildWindows(List<LocalDate> dates, int trainingDays, int embargoDays,
                                           int validationDays, int stepDays, int maxWindows) {
        List<WindowRange> all = new ArrayList<>();
        int validationStart = trainingDays + embargoDays;
        while (validationStart + validationDays <= dates.size()) {
            int trainingStart = validationStart - embargoDays - trainingDays;
            all.add(new WindowRange(all.size() + 1,
                    dates.get(trainingStart), dates.get(validationStart - embargoDays - 1),
                    dates.get(validationStart - embargoDays), dates.get(validationStart - 1),
                    dates.get(validationStart), dates.get(validationStart + validationDays - 1)));
            validationStart += stepDays;
        }
        int first = Math.max(0, all.size() - maxWindows);
        List<WindowRange> result = new ArrayList<>();
        for (int index = first; index < all.size(); index++) {
            WindowRange item = all.get(index);
            result.add(new WindowRange(result.size() + 1, item.trainingStart, item.trainingEnd,
                    item.embargoStart, item.embargoEnd, item.validationStart, item.validationEnd));
        }
        return result;
    }

    private FactorLayerValidationResultVO.WalkForwardWindowVO insufficientWindow(
            List<LocalDate> dates, int trainingDays, int embargoDays, int validationDays) {
        FactorLayerValidationResultVO.WalkForwardWindowVO result = new FactorLayerValidationResultVO.WalkForwardWindowVO();
        result.setSequenceNo(1);
        result.setStatus("INSUFFICIENT_DATA");
        result.setQualified(false);
        result.setTrainingValidDateCount(Math.min(trainingDays, dates.size()));
        result.setValidationValidDateCount(Math.max(0, dates.size() - trainingDays - embargoDays));
        if (!dates.isEmpty()) {
            result.setTrainingStartDate(dates.get(0));
            result.setTrainingEndDate(dates.get(Math.min(dates.size() - 1, trainingDays - 1)));
        }
        result.getFailureReasons().add("有效评分日不足：至少需要" + (trainingDays + embargoDays + validationDays)
                + "日，当前仅" + dates.size() + "日");
        return result;
    }

    private ParameterCandidate selectCandidate(List<Observation> training,
                                               List<ParameterCandidate> candidates,
                                               FactorLayerValidationForm form) {
        ParameterCandidate best = candidates.get(0);
        BigDecimal bestObjective = null;
        for (ParameterCandidate candidate : candidates) {
            Metrics metrics = metrics(training, candidate, form);
            BigDecimal objective = objective(metrics);
            if (bestObjective == null || objective.compareTo(bestObjective) > 0
                    || (objective.compareTo(bestObjective) == 0 && candidate.code.compareTo(best.code) < 0)) {
                best = candidate;
                bestObjective = objective;
            }
        }
        return best;
    }

    private Metrics metrics(List<Observation> observations, ParameterCandidate candidate,
                            FactorLayerValidationForm form) {
        List<QuantCrossSectionValidationEngine.Point> points = observations.stream()
                .map(item -> new QuantCrossSectionValidationEngine.Point(
                        item.scoreDate, item.securityId, score(item, candidate), item.rawReturn,
                        item.relativeReturn, item.industryExcessReturn, item.benchmarkExcessReturn))
                .collect(Collectors.toList());
        FactorLayerValidationResultVO.FactorLayerItemVO evaluated = crossSectionEngine.evaluate(
                "TOTAL", "综合评分", points, form.getLayerCount(), MIN_DAILY_SAMPLE, form.getRoundTripCostRate());

        Map<LocalDate, List<Observation>> byDate = observations.stream().collect(Collectors.groupingBy(
                item -> item.scoreDate, TreeMap::new, Collectors.toList()));
        BigDecimal equity = BigDecimal.ONE;
        BigDecimal peak = BigDecimal.ONE;
        BigDecimal maxDrawdown = BigDecimal.ZERO;
        BigDecimal concentrationTotal = BigDecimal.ZERO;
        int concentrationDays = 0;
        for (List<Observation> daily : byDate.values()) {
            if (daily.size() < MIN_DAILY_SAMPLE) continue;
            List<Observation> sorted = new ArrayList<>(daily);
            sorted.sort(Comparator.comparingInt((Observation item) -> score(item, candidate)).reversed()
                    .thenComparing(item -> item.securityId == null ? Long.MAX_VALUE : item.securityId));
            List<Observation> top = sorted.subList(0, Math.min(TOP_K, sorted.size()));
            BigDecimal averageReturn = averageReturn(top);
            if (averageReturn != null) {
                BigDecimal net = averageReturn.subtract(value(form.getRoundTripCostRate()));
                equity = equity.multiply(BigDecimal.ONE.add(net));
                if (equity.compareTo(peak) > 0) peak = equity;
                if (peak.signum() > 0) {
                    BigDecimal drawdown = equity.divide(peak, 10, RoundingMode.HALF_UP)
                            .subtract(BigDecimal.ONE).multiply(BigDecimal.valueOf(100));
                    if (drawdown.compareTo(maxDrawdown) < 0) maxDrawdown = drawdown;
                }
            }
            concentrationTotal = concentrationTotal.add(maxIndustryShare(top));
            concentrationDays++;
        }
        Metrics result = new Metrics();
        result.validDateCount = value(evaluated.getValidDateCount());
        result.netTopKReturnPct = evaluated.getTopKNetReturnPct();
        result.rankIc = evaluated.getRankIcMean();
        result.turnoverPct = evaluated.getTopKTurnoverPct();
        result.maxDrawdownPct = maxDrawdown.setScale(2, RoundingMode.HALF_UP);
        result.industryConcentrationPct = concentrationDays == 0 ? null : concentrationTotal
                .divide(BigDecimal.valueOf(concentrationDays), 2, RoundingMode.HALF_UP);
        result.objective = objective(result);
        return result;
    }

    private FactorLayerValidationResultVO.WalkForwardWindowVO toWindow(
            WindowRange range, ParameterCandidate selected, Metrics training, Metrics validation,
            int expectedTrainingDays, int expectedValidationDays) {
        FactorLayerValidationResultVO.WalkForwardWindowVO result = new FactorLayerValidationResultVO.WalkForwardWindowVO();
        result.setSequenceNo(range.sequenceNo);
        result.setTrainingStartDate(range.trainingStart);
        result.setTrainingEndDate(range.trainingEnd);
        result.setEmbargoStartDate(range.embargoStart);
        result.setEmbargoEndDate(range.embargoEnd);
        result.setValidationStartDate(range.validationStart);
        result.setValidationEndDate(range.validationEnd);
        result.setTrainingValidDateCount(training.validDateCount);
        result.setValidationValidDateCount(validation.validDateCount);
        result.setSelectedParameterCode(selected.code);
        result.setSelectedParameterName(selected.name);
        result.setSelectedWeightSignature(selected.signature());
        result.setTrainingObjectiveScore(training.objective);
        result.setTrainingNetTopKReturnPct(training.netTopKReturnPct);
        result.setValidationNetTopKReturnPct(validation.netTopKReturnPct);
        result.setValidationRankIc(validation.rankIc);
        result.setValidationTurnoverPct(validation.turnoverPct);
        result.setValidationMaxDrawdownPct(validation.maxDrawdownPct);
        result.setValidationIndustryConcentrationPct(validation.industryConcentrationPct);

        int minimumTraining = Math.max(60, expectedTrainingDays * 3 / 5);
        int minimumValidation = Math.max(15, expectedValidationDays * 3 / 5);
        if (training.validDateCount < minimumTraining) result.getFailureReasons().add("训练窗有效横截面日不足");
        if (validation.validDateCount < minimumValidation) result.getFailureReasons().add("样本外有效横截面日不足");
        if (value(validation.netTopKReturnPct).signum() <= 0) result.getFailureReasons().add("样本外Top-10扣费后相对收益未转正");
        if (value(validation.rankIc).signum() <= 0) result.getFailureReasons().add("样本外RankIC未转正");
        if (value(validation.maxDrawdownPct).abs().compareTo(new BigDecimal("15")) > 0) result.getFailureReasons().add("Top-10信号序列回撤超过15%");
        if (value(validation.turnoverPct).compareTo(new BigDecimal("85")) > 0) result.getFailureReasons().add("样本外Top-10换手率超过85%");
        if (value(validation.industryConcentrationPct).compareTo(new BigDecimal("50")) > 0) result.getFailureReasons().add("样本外单一行业平均集中度超过50%");
        result.setQualified(result.getFailureReasons().isEmpty());
        result.setStatus(result.getTrainingValidDateCount() < minimumTraining
                || result.getValidationValidDateCount() < minimumValidation ? "INSUFFICIENT_DATA"
                : Boolean.TRUE.equals(result.getQualified()) ? "COMPLETED" : "FAILED");
        return result;
    }

    private void summarize(FactorLayerValidationResultVO.WalkForwardValidationVO result) {
        int evaluated = 0;
        int qualified = 0;
        int failed = 0;
        int changed = 0;
        BigDecimal net = BigDecimal.ZERO;
        BigDecimal rankIc = BigDecimal.ZERO;
        BigDecimal turnover = BigDecimal.ZERO;
        BigDecimal drawdown = BigDecimal.ZERO;
        BigDecimal concentration = BigDecimal.ZERO;
        for (FactorLayerValidationResultVO.WalkForwardWindowVO window : result.getWindows()) {
            if (Boolean.TRUE.equals(window.getParameterChanged())) changed++;
            if ("INSUFFICIENT_DATA".equals(window.getStatus())) {
                failed++;
                continue;
            }
            evaluated++;
            if (Boolean.TRUE.equals(window.getQualified())) qualified++; else failed++;
            net = net.add(value(window.getValidationNetTopKReturnPct()));
            rankIc = rankIc.add(value(window.getValidationRankIc()));
            turnover = turnover.add(value(window.getValidationTurnoverPct()));
            drawdown = drawdown.add(value(window.getValidationMaxDrawdownPct()));
            concentration = concentration.add(value(window.getValidationIndustryConcentrationPct()));
        }
        result.setWindowCount(result.getWindows().size());
        result.setCompletedWindowCount(evaluated);
        result.setQualifiedWindowCount(qualified);
        result.setFailedWindowCount(failed);
        result.setParameterChangeCount(changed);
        result.setParameterChangeRatePct(result.getWindows().size() <= 1 ? BigDecimal.ZERO.setScale(2)
                : BigDecimal.valueOf(changed * 100.0 / (result.getWindows().size() - 1)).setScale(2, RoundingMode.HALF_UP));
        result.setAverageNetTopKReturnPct(average(net, evaluated));
        result.setAverageRankIc(average(rankIc, evaluated, 4));
        result.setAverageTurnoverPct(average(turnover, evaluated));
        result.setAverageMaxDrawdownPct(average(drawdown, evaluated));
        result.setAverageIndustryConcentrationPct(average(concentration, evaluated));

        if (evaluated < 3) {
            result.setConclusion("NEED_MORE_DATA");
            result.setConclusionLabel("窗口不足");
            result.setNote("完整样本外窗口不足3个；缺数窗口已保留，不能据此启用新参数。");
        } else if (qualified * 3 < evaluated * 2
                || value(result.getAverageNetTopKReturnPct()).signum() <= 0
                || value(result.getAverageRankIc()).signum() <= 0
                || value(result.getParameterChangeRatePct()).compareTo(new BigDecimal("50")) > 0) {
            result.setConclusion("UNSTABLE");
            result.setConclusionLabel("样本外不稳定");
            result.setNote("少于三分之二窗口达标、平均扣费收益/RankIC不为正，或训练窗频繁切换参数；暂不进入前向观察。");
        } else {
            result.setConclusion("READY_FOR_FORWARD");
            result.setConclusionLabel("可进入前向观察");
            result.setNote("至少三分之二样本外窗口达标，平均扣费收益与RankIC为正且参数切换受控；仍需20至60个交易日前向观察。");
        }
    }

    private List<ParameterCandidate> parameterCandidates(QuantFactorConfigEntity config, int step) {
        Map<String, Integer> base = weights(config);
        List<ParameterCandidate> result = new ArrayList<>();
        Set<String> signatures = new LinkedHashSet<>();
        addCandidate(result, signatures, new ParameterCandidate("BASE", "当前权重", base));
        for (String target : FACTOR_CODES) {
            String donor = FACTOR_CODES.stream().filter(code -> !code.equals(target))
                    .max(Comparator.comparingInt(code -> base.get(code))).orElse(null);
            if (donor == null) continue;
            int donorFloor = "FUNDAMENTAL".equals(donor) ? 0 : 5;
            int amount = Math.min(step, Math.max(0, base.get(donor) - donorFloor));
            if (amount <= 0) continue;
            Map<String, Integer> shifted = new LinkedHashMap<>(base);
            shifted.put(target, shifted.get(target) + amount);
            shifted.put(donor, shifted.get(donor) - amount);
            addCandidate(result, signatures, new ParameterCandidate(target + "_PLUS_" + amount,
                    factorName(target) + "+" + amount + " / " + factorName(donor) + "-" + amount, shifted));
        }
        result.sort(Comparator.comparing(item -> item.code));
        return result;
    }

    private void addCandidate(List<ParameterCandidate> target, Set<String> signatures, ParameterCandidate candidate) {
        if (signatures.add(candidate.signature())) target.add(candidate);
    }

    private int score(Observation observation, ParameterCandidate candidate) {
        if ("BASE".equals(candidate.code)) return observation.totalScore;
        double total = 0;
        int available = 0;
        for (String code : FACTOR_CODES) {
            Integer raw = observation.factorScores.get(code);
            Integer maximum = observation.factorMaxScores.get(code);
            Integer weight = candidate.weights.get(code);
            if (raw == null || maximum == null || maximum <= 0 || weight == null) continue;
            total += raw * 1D / maximum * weight;
            available++;
        }
        return available < 4 ? observation.totalScore : (int) Math.round(total);
    }

    private BigDecimal objective(Metrics metrics) {
        return value(metrics.netTopKReturnPct)
                .add(value(metrics.rankIc).multiply(BigDecimal.TEN))
                .subtract(value(metrics.turnoverPct).multiply(new BigDecimal("0.005")))
                .subtract(value(metrics.maxDrawdownPct).abs().multiply(new BigDecimal("0.05")))
                .subtract(value(metrics.industryConcentrationPct).multiply(new BigDecimal("0.002")))
                .setScale(4, RoundingMode.HALF_UP);
    }

    private Map<String, Integer> weights(QuantFactorConfigEntity config) {
        Map<String, Integer> result = new LinkedHashMap<>();
        result.put("TREND", safeWeight(config == null ? null : config.getTrendWeight()));
        result.put("MOMENTUM", safeWeight(config == null ? null : config.getMomentumWeight()));
        result.put("VOLUME", safeWeight(config == null ? null : config.getVolumeWeight()));
        result.put("RISK", safeWeight(config == null ? null : config.getRiskWeight()));
        result.put("STABILITY", safeWeight(config == null ? null : config.getStabilityWeight()));
        result.put("FUNDAMENTAL", safeWeight(config == null ? null : config.getFundamentalWeight()));
        return result;
    }

    private String factorName(String code) {
        if ("TREND".equals(code)) return "趋势";
        if ("MOMENTUM".equals(code)) return "动量";
        if ("VOLUME".equals(code)) return "量价";
        if ("RISK".equals(code)) return "风险";
        if ("STABILITY".equals(code)) return "稳定性";
        if ("FUNDAMENTAL".equals(code)) return "基本面";
        return code;
    }

    private List<Observation> between(List<Observation> source, LocalDate start, LocalDate end) {
        return source.stream().filter(item -> !item.scoreDate.isBefore(start) && !item.scoreDate.isAfter(end))
                .collect(Collectors.toList());
    }

    private BigDecimal averageReturn(List<Observation> values) {
        BigDecimal total = BigDecimal.ZERO;
        int count = 0;
        for (Observation item : values) {
            if (item.relativeReturn == null) continue;
            total = total.add(item.relativeReturn);
            count++;
        }
        return count == 0 ? null : total.divide(BigDecimal.valueOf(count), 10, RoundingMode.HALF_UP);
    }

    private BigDecimal maxIndustryShare(List<Observation> values) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Observation item : values) {
            String industry = item.industryName == null || item.industryName.trim().isEmpty() ? "行业待补齐" : item.industryName;
            counts.put(industry, counts.getOrDefault(industry, 0) + 1);
        }
        int maximum = counts.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        return values.isEmpty() ? BigDecimal.ZERO : BigDecimal.valueOf(maximum * 100.0 / values.size())
                .setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal average(BigDecimal total, int count) { return average(total, count, 2); }
    private BigDecimal average(BigDecimal total, int count, int scale) {
        return count == 0 ? null : total.divide(BigDecimal.valueOf(count), scale, RoundingMode.HALF_UP);
    }
    private BigDecimal value(BigDecimal value) { return value == null ? BigDecimal.ZERO : value; }
    private int value(Integer value) { return value == null ? 0 : value; }
    private int safeWeight(Integer value) { return value == null ? 0 : Math.max(0, value); }
    private int safe(Integer value, int fallback, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value == null ? fallback : value));
    }

    static final class Observation {
        final LocalDate scoreDate;
        final Long securityId;
        final String industryName;
        final int totalScore;
        final Map<String, Integer> factorScores;
        final Map<String, Integer> factorMaxScores;
        final BigDecimal rawReturn;
        final BigDecimal relativeReturn;
        final BigDecimal industryExcessReturn;
        final BigDecimal benchmarkExcessReturn;

        Observation(LocalDate scoreDate, Long securityId, String industryName, int totalScore,
                    Map<String, Integer> factorScores, Map<String, Integer> factorMaxScores,
                    BigDecimal rawReturn, BigDecimal relativeReturn,
                    BigDecimal industryExcessReturn, BigDecimal benchmarkExcessReturn) {
            this.scoreDate = scoreDate;
            this.securityId = securityId;
            this.industryName = industryName;
            this.totalScore = totalScore;
            this.factorScores = factorScores == null ? Collections.emptyMap() : factorScores;
            this.factorMaxScores = factorMaxScores == null ? Collections.emptyMap() : factorMaxScores;
            this.rawReturn = rawReturn;
            this.relativeReturn = relativeReturn;
            this.industryExcessReturn = industryExcessReturn;
            this.benchmarkExcessReturn = benchmarkExcessReturn;
        }
    }

    private static class ParameterCandidate {
        private final String code;
        private final String name;
        private final Map<String, Integer> weights;

        private ParameterCandidate(String code, String name, Map<String, Integer> weights) {
            this.code = code;
            this.name = name;
            this.weights = Collections.unmodifiableMap(new LinkedHashMap<>(weights));
        }

        private String signature() {
            return FACTOR_CODES.stream().map(code -> code + "=" + weights.get(code)).collect(Collectors.joining(","));
        }
    }

    private static class Metrics {
        private int validDateCount;
        private BigDecimal netTopKReturnPct;
        private BigDecimal rankIc;
        private BigDecimal turnoverPct;
        private BigDecimal maxDrawdownPct;
        private BigDecimal industryConcentrationPct;
        private BigDecimal objective;
    }

    private static class WindowRange {
        private final int sequenceNo;
        private final LocalDate trainingStart;
        private final LocalDate trainingEnd;
        private final LocalDate embargoStart;
        private final LocalDate embargoEnd;
        private final LocalDate validationStart;
        private final LocalDate validationEnd;

        private WindowRange(int sequenceNo, LocalDate trainingStart, LocalDate trainingEnd,
                            LocalDate embargoStart, LocalDate embargoEnd,
                            LocalDate validationStart, LocalDate validationEnd) {
            this.sequenceNo = sequenceNo;
            this.trainingStart = trainingStart;
            this.trainingEnd = trainingEnd;
            this.embargoStart = embargoStart;
            this.embargoEnd = embargoEnd;
            this.validationStart = validationStart;
            this.validationEnd = validationEnd;
        }
    }
}
