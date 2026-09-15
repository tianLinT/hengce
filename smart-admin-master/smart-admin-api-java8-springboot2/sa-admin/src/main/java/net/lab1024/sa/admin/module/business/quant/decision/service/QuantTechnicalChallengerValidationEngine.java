package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.form.FactorLayerValidationForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

/** Strict sample-out validation for continuous technical challengers. */
class QuantTechnicalChallengerValidationEngine {

    static final String METHOD_VERSION = "TECHNICAL_CHALLENGER_WF_V12";
    private static final int FIXED_HOLDOUT_DAYS = 126;
    private static final int MIN_DAILY_SAMPLE = 10;
    private static final BigDecimal MIN_CANDIDATE_COVERAGE_PCT = new BigDecimal("90.00");
    private static final List<String> CANDIDATES = QuantTechnicalChallengerSignalEngine.codes();

    private final QuantCrossSectionValidationEngine crossSectionEngine = new QuantCrossSectionValidationEngine();

    FactorLayerValidationResultVO.TechnicalChallengerValidationVO evaluate(
            Map<Integer, List<Observation>> horizonSources, int primaryHoldingDays,
            FactorLayerValidationForm form, int labelEmbargoDays,
            boolean dataReady, String dataGateNote) {
        FactorLayerValidationResultVO.TechnicalChallengerValidationVO result =
                new FactorLayerValidationResultVO.TechnicalChallengerValidationVO();
        result.setMethodVersion(METHOD_VERSION);
        result.setCandidateCount(CANDIDATES.size());
        int trainingDays = safe(form == null ? null : form.getWalkForwardTrainingDays(), 504, 126, 1260);
        int validationDays = safe(form == null ? null : form.getWalkForwardValidationDays(), 63, 21, 252);
        int stepDays = safe(form == null ? null : form.getWalkForwardStepDays(), 21, 5, 126);
        int maxWindows = safe(form == null ? null : form.getWalkForwardMaxWindows(), 12, 1, 24);
        int embargoDays = Math.max(20, labelEmbargoDays);
        result.setTrainingTradingDays(trainingDays);
        result.setValidationTradingDays(validationDays);
        result.setLabelEmbargoTradingDays(embargoDays);
        result.setFixedHoldoutTradingDays(FIXED_HOLDOUT_DAYS);

        if (form == null || !Boolean.TRUE.equals(form.getWalkForwardEnabled())) {
            result.setConclusion("DISABLED");
            result.setConclusionLabel("未启用");
            result.setNote("本次未启用严格滚动验证，连续值挑战者不作选型。");
            return result;
        }
        if (!dataReady) {
            result.setConclusion("FROZEN");
            result.setConclusionLabel("数据门禁冻结");
            result.setNote((dataGateNote == null ? "历史数据覆盖未达到门槛。" : dataGateNote)
                    + " 连续值挑战者不作训练选型，也不进入正式评分。");
            return result;
        }

        Map<Integer, List<Observation>> sources = clean(horizonSources);
        List<Observation> primary = sources.get(primaryHoldingDays);
        if (primary == null) primary = sources.values().stream().findFirst().orElse(Collections.emptyList());
        CandidateCoverage candidateCoverage = candidateCoverage(sources);
        result.setEvaluatedCandidateCount(candidateCoverage.evaluatedCount);
        result.setMinimumCandidateCoveragePct(candidateCoverage.minimumCoveragePct);
        result.setUnavailableCandidateNames(candidateCoverage.unavailableNames);
        if (!primary.isEmpty() && !candidateCoverage.unavailableNames.isEmpty()) {
            result.setCompletedWindowCount(0);
            result.setQualifiedWindowCount(0);
            result.setConclusion("INVALID_CANDIDATE_DATA");
            result.setConclusionLabel("候选数据不完整");
            result.setNote("配置候选与实际评分覆盖不一致，已停止选型。缺失或覆盖不足："
                    + String.join("、", candidateCoverage.unavailableNames) + "。需修复候选注册后重新验证。");
            return result;
        }
        List<LocalDate> dates = dates(primary);
        Partition partition = partition(dates, embargoDays);
        List<Range> ranges = windows(partition.developmentDates, trainingDays, embargoDays,
                validationDays, stepDays, maxWindows);
        if (ranges.isEmpty()) {
            result.setCompletedWindowCount(0);
            result.setQualifiedWindowCount(0);
            result.setConclusion("NEED_MORE_DATA");
            result.setConclusionLabel("窗口不足");
            result.setNote("开发区不足以形成训练、20日标签隔离和独立样本外窗口。");
            result.setFixedHoldout(holdout(sources, primaryHoldingDays, primary, partition, form));
            return result;
        }

        int qualified = 0;
        for (int index = 0; index < ranges.size(); index++) {
            Range range = ranges.get(index);
            Map<Integer, List<Observation>> training = between(sources, range.trainingStart, range.trainingEnd);
            Map<Integer, List<Observation>> validation = between(sources, range.validationStart, range.validationEnd);
            int minimumTrainingDates = Math.max(60, trainingDays * 3 / 5);
            CandidateSelection selection = select(training, form, minimumTrainingDates);
            String selected = selection.code;
            FactorLayerValidationResultVO.TechnicalChallengerWindowVO window =
                    new FactorLayerValidationResultVO.TechnicalChallengerWindowVO();
            window.setSequenceNo(index + 1);
            window.setTrainingStartDate(range.trainingStart);
            window.setTrainingEndDate(range.trainingEnd);
            window.setEmbargoStartDate(range.embargoStart);
            window.setEmbargoEndDate(range.embargoEnd);
            window.setValidationStartDate(range.validationStart);
            window.setValidationEndDate(range.validationEnd);
            window.setSelectedCandidateCode(selected);
            window.setSelectedCandidateName(QuantTechnicalChallengerSignalEngine.name(selected));
            window.setTrainingQualifiedCandidateCount(selection.fullyQualifiedCandidateCount);
            window.setSelectedTrainingQualifiedHorizonCount(selection.qualifiedHorizonCount);
            window.setSelectedTrainingQualified(selection.fullyQualified);
            window.getTrainingCandidateAudits().addAll(selection.candidateAudits);
            for (Map.Entry<Integer, FactorLayerValidationResultVO.FactorLayerItemVO> entry
                    : selection.metricsByHorizon.entrySet()) {
                List<String> trainingFailures = new ArrayList<>();
                qualify(entry.getValue(), minimumTrainingDates, trainingFailures);
                for (String failure : trainingFailures) {
                    window.getFailureReasons().add("训练区T+" + entry.getKey() + "：" + failure);
                }
            }
            for (Map.Entry<Integer, List<Observation>> entry : validation.entrySet()) {
                FactorLayerValidationResultVO.FactorLayerItemVO metrics = metrics(entry.getValue(), selected, form);
                FactorLayerValidationResultVO.TechnicalChallengerSegmentVO segment = segment(
                        "WALK_FORWARD_HORIZON", "T+" + entry.getKey(), "T+" + entry.getKey() + "日",
                        entry.getKey(), metrics, Math.max(10, validationDays * 3 / 5));
                window.getHorizonResults().add(segment);
                if (entry.getKey().equals(primaryHoldingDays)) copy(metrics, window);
                for (String failure : segment.getFailureReasons()) {
                    window.getFailureReasons().add("样本外T+" + entry.getKey() + "：" + failure);
                }
            }
            window.setQualified(window.getFailureReasons().isEmpty());
            if (Boolean.TRUE.equals(window.getQualified())) qualified++;
            result.getWindows().add(window);
        }

        FactorLayerValidationResultVO.TechnicalChallengerHoldoutVO holdout =
                holdout(sources, primaryHoldingDays, primary, partition, form);
        result.setFixedHoldout(holdout);
        result.setCompletedWindowCount(ranges.size());
        result.setQualifiedWindowCount(qualified);
        if (holdout != null) {
            result.setSelectedCandidateCode(holdout.getSelectedCandidateCode());
            result.setSelectedCandidateName(holdout.getSelectedCandidateName());
        }
        if (qualified == ranges.size() && ranges.size() >= 3
                && holdout != null && Boolean.TRUE.equals(holdout.getQualified())) {
            result.setConclusion("READY_FOR_FORWARD");
            result.setConclusionLabel("可进入前向观察");
            result.setNote("全部Walk-forward窗口的5/10/20日及固定留出全部周期均通过；仍仅为研究挑战者，需前向观察后人工审核。");
        } else {
            result.setConclusion("UNSTABLE");
            result.setConclusionLabel("挑战者未通过");
            result.setNote("挑战者要求全部Walk-forward窗口的5/10/20日及固定留出所有周期同时通过；当前结果不写入权重、不替换生产评分。");
        }
        return result;
    }

    private FactorLayerValidationResultVO.TechnicalChallengerHoldoutVO holdout(
            Map<Integer, List<Observation>> sources, int primaryHoldingDays, List<Observation> primary,
            Partition partition, FactorLayerValidationForm form) {
        FactorLayerValidationResultVO.TechnicalChallengerHoldoutVO result =
                new FactorLayerValidationResultVO.TechnicalChallengerHoldoutVO();
        if (!partition.developmentDates.isEmpty()) {
            result.setDevelopmentEndDate(last(partition.developmentDates));
        }
        if (!partition.embargoDates.isEmpty()) {
            result.setEmbargoStartDate(partition.embargoDates.get(0));
            result.setEmbargoEndDate(last(partition.embargoDates));
        }
        if (!partition.holdoutDates.isEmpty()) {
            result.setHoldoutStartDate(partition.holdoutDates.get(0));
            result.setHoldoutEndDate(last(partition.holdoutDates));
        }
        if (partition.developmentDates.isEmpty() || partition.holdoutDates.size() < FIXED_HOLDOUT_DAYS) {
            result.setQualified(false);
            result.setStatus("INSUFFICIENT_DATA");
            result.getFailureReasons().add("固定留出需要126个完整评分日，且其前必须存在独立开发区");
            return result;
        }
        Map<Integer, List<Observation>> development = between(sources, partition.developmentDates.get(0),
                last(partition.developmentDates));
        CandidateSelection selection = select(development, form, 60);
        String selected = selection.code;
        result.setSelectedCandidateCode(selected);
        result.setSelectedCandidateName(QuantTechnicalChallengerSignalEngine.name(selected));
        result.setDevelopmentQualifiedCandidateCount(selection.fullyQualifiedCandidateCount);
        result.setSelectedDevelopmentQualifiedHorizonCount(selection.qualifiedHorizonCount);
        result.setSelectedDevelopmentQualified(selection.fullyQualified);
        result.getDevelopmentCandidateAudits().addAll(selection.candidateAudits);
        boolean allHorizons = true;
        for (Map.Entry<Integer, FactorLayerValidationResultVO.FactorLayerItemVO> entry
                : selection.metricsByHorizon.entrySet()) {
            List<String> developmentFailures = new ArrayList<>();
            qualify(entry.getValue(), 60, developmentFailures);
            for (String failure : developmentFailures) {
                result.getFailureReasons().add("开发区T+" + entry.getKey() + "：" + failure);
            }
            if (!developmentFailures.isEmpty()) allHorizons = false;
        }
        for (Map.Entry<Integer, List<Observation>> entry : sources.entrySet()) {
            List<Observation> values = between(entry.getValue(), partition.holdoutDates.get(0),
                    last(partition.holdoutDates));
            FactorLayerValidationResultVO.FactorLayerItemVO metrics = metrics(values, selected, form);
            FactorLayerValidationResultVO.TechnicalChallengerSegmentVO segment = segment(
                    "HORIZON", "T+" + entry.getKey(), "T+" + entry.getKey() + "日", entry.getKey(), metrics,
                    Math.max(60, FIXED_HOLDOUT_DAYS * 3 / 5));
            result.getHorizonResults().add(segment);
            if (!Boolean.TRUE.equals(segment.getQualified())) allHorizons = false;
        }
        List<Observation> holdoutPrimary = between(primary, partition.holdoutDates.get(0),
                last(partition.holdoutDates));
        for (String regime : Arrays.asList("BULL", "SIDEWAYS", "BEAR")) {
            List<Observation> regimeValues = holdoutPrimary.stream()
                    .filter(item -> regime.equals(item.marketRegime)).collect(Collectors.toList());
            FactorLayerValidationResultVO.FactorLayerItemVO metrics = metrics(regimeValues, selected, form);
            result.getMarketRegimeResults().add(segment("MARKET_REGIME", regime, regimeName(regime),
                    primaryHoldingDays, metrics, 20));
        }
        result.setQualified(allHorizons && !result.getHorizonResults().isEmpty());
        result.setStatus(Boolean.TRUE.equals(result.getQualified()) ? "PASSED" : "FAILED");
        if (!Boolean.TRUE.equals(result.getQualified())) {
            result.getFailureReasons().add("固定留出5/10/20日中至少一个周期未同时满足净高低差、Top-10净收益、RankIC和换手门槛");
        }
        return result;
    }

    private FactorLayerValidationResultVO.TechnicalChallengerSegmentVO segment(
            String type, String code, String name, Integer holdingDays,
            FactorLayerValidationResultVO.FactorLayerItemVO metrics, int minimumDates) {
        FactorLayerValidationResultVO.TechnicalChallengerSegmentVO result =
                new FactorLayerValidationResultVO.TechnicalChallengerSegmentVO();
        result.setDimensionType(type);
        result.setDimensionCode(code);
        result.setDimensionName(name);
        result.setHoldingDays(holdingDays);
        result.setValidDateCount(metrics == null ? 0 : metrics.getValidDateCount());
        result.setNetSpreadPct(metrics == null ? null : metrics.getNetSpreadPct());
        result.setNetTopKReturnPct(metrics == null ? null : metrics.getTopKNetReturnPct());
        result.setRankIc(metrics == null ? null : metrics.getRankIcMean());
        result.setTurnoverPct(metrics == null ? null : metrics.getTopKTurnoverPct());
        qualify(metrics, minimumDates, result.getFailureReasons());
        result.setQualified(result.getFailureReasons().isEmpty());
        return result;
    }

    private CandidateSelection select(Map<Integer, List<Observation>> training, FactorLayerValidationForm form,
                                      int minimumDates) {
        CandidateSelection best = null;
        int fullyQualifiedCandidateCount = 0;
        List<FactorLayerValidationResultVO.TechnicalChallengerCandidateAuditVO> candidateAudits = new ArrayList<>();
        for (String code : CANDIDATES) {
            Map<Integer, FactorLayerValidationResultVO.FactorLayerItemVO> candidateMetrics = new TreeMap<>();
            BigDecimal robustObjective = null;
            int qualifiedHorizonCount = 0;
            for (Map.Entry<Integer, List<Observation>> entry : training.entrySet()) {
                FactorLayerValidationResultVO.FactorLayerItemVO horizonMetrics = metrics(entry.getValue(), code, form);
                candidateMetrics.put(entry.getKey(), horizonMetrics);
                List<String> failures = new ArrayList<>();
                qualify(horizonMetrics, minimumDates, failures);
                if (failures.isEmpty()) qualifiedHorizonCount++;
                BigDecimal horizonObjective = objective(horizonMetrics);
                robustObjective = robustObjective == null || horizonObjective.compareTo(robustObjective) < 0
                        ? horizonObjective : robustObjective;
            }
            boolean fullyQualified = !training.isEmpty() && qualifiedHorizonCount == training.size();
            if (fullyQualified) fullyQualifiedCandidateCount++;
            FactorLayerValidationResultVO.TechnicalChallengerCandidateAuditVO audit =
                    new FactorLayerValidationResultVO.TechnicalChallengerCandidateAuditVO();
            audit.setCandidateCode(code);
            audit.setCandidateName(QuantTechnicalChallengerSignalEngine.name(code));
            audit.setQualifiedHorizonCount(qualifiedHorizonCount);
            audit.setFullyQualified(fullyQualified);
            audit.setRobustObjective(robustObjective == null ? null
                    : robustObjective.setScale(4, java.math.RoundingMode.HALF_UP));
            candidateAudits.add(audit);
            CandidateSelection candidate = new CandidateSelection(code, candidateMetrics,
                    robustObjective == null ? new BigDecimal("-999999") : robustObjective,
                    qualifiedHorizonCount, fullyQualified, 0, Collections.emptyList());
            if (best == null || better(candidate, best)) best = candidate;
        }
        if (best == null) {
            return new CandidateSelection(CANDIDATES.get(0), Collections.emptyMap(),
                    new BigDecimal("-999999"), 0, false, 0, candidateAudits);
        }
        return new CandidateSelection(best.code, best.metricsByHorizon, best.objective,
                best.qualifiedHorizonCount, best.fullyQualified, fullyQualifiedCandidateCount, candidateAudits);
    }

    private boolean better(CandidateSelection candidate, CandidateSelection current) {
        if (candidate.fullyQualified != current.fullyQualified) return candidate.fullyQualified;
        if (candidate.qualifiedHorizonCount != current.qualifiedHorizonCount) {
            return candidate.qualifiedHorizonCount > current.qualifiedHorizonCount;
        }
        return candidate.objective.compareTo(current.objective) > 0;
    }

    private BigDecimal objective(FactorLayerValidationResultVO.FactorLayerItemVO metrics) {
        if (metrics == null || metrics.getValidDateCount() == null || metrics.getValidDateCount() < 10) {
            return new BigDecimal("-999999");
        }
        return value(metrics.getTopKNetReturnPct())
                .add(value(metrics.getNetSpreadPct()))
                .add(value(metrics.getRankIcMean()).multiply(BigDecimal.TEN))
                .subtract(value(metrics.getTopKTurnoverPct()).multiply(new BigDecimal("0.005")));
    }

    private FactorLayerValidationResultVO.FactorLayerItemVO metrics(
            List<Observation> source, String candidate, FactorLayerValidationForm form) {
        List<QuantCrossSectionValidationEngine.Point> points = new ArrayList<>();
        if (source != null) {
            for (Observation item : source) {
                Integer score = candidateScore(item, candidate);
                if (score == null) continue;
                points.add(new QuantCrossSectionValidationEngine.Point(item.scoreDate, item.securityId,
                        item.industryName, item.industryDiversificationEnabled, score, item.rawReturn,
                        item.relativeReturn, item.industryExcessReturn, item.benchmarkExcessReturn));
            }
        }
        int layers = form == null || form.getLayerCount() == null ? 5 : form.getLayerCount();
        BigDecimal cost = form == null ? BigDecimal.ZERO : form.getRoundTripCostRate();
        return crossSectionEngine.evaluate(candidate, QuantTechnicalChallengerSignalEngine.name(candidate),
                points, layers, MIN_DAILY_SAMPLE, cost);
    }

    /**
     * Applies the causal market-state blend only to the research candidate. The
     * stored score remains the same-day quality consensus, so coverage auditing
     * and persistence never depend on a future label.
     */
    private Integer candidateScore(Observation item, String candidate) {
        if (item == null || item.challengerScores == null) return null;
        Integer score = item.challengerScores.get(candidate);
        if (score == null) return null;
        if (!QuantTechnicalChallengerSignalEngine.MARKET_REGIME_ADAPTIVE_QUALITY_20.equals(candidate)) {
            return score;
        }
        Integer trend = item.challengerScores.get(QuantTechnicalChallengerSignalEngine.TREND_DISTANCE);
        if (trend == null) return score;
        return marketRegimeAdaptiveScore(score, trend, item.marketRegime);
    }

    /**
     * Keeps the regime blend causal while preventing weak signals from filling the
     * head portfolio in the regime where they are least executable. This method is
     * package-visible for deterministic regression tests and remains research-only.
     */
    static int marketRegimeAdaptiveScore(int qualityScore, int trendScore, String marketRegime) {
        BigDecimal quality = BigDecimal.valueOf(qualityScore);
        BigDecimal trend = BigDecimal.valueOf(trendScore);
        BigDecimal blended;
        if ("BULL".equals(marketRegime)) {
            blended = trend.multiply(new BigDecimal("0.65"))
                    .add(quality.multiply(new BigDecimal("0.35")));
            // In a strong tape, a reversal without trend confirmation is a
            // recurring source of short-horizon false positives.
            if (trendScore < 50) {
                blended = blended.subtract(BigDecimal.valueOf(50 - trendScore)
                        .multiply(new BigDecimal("0.40")));
            }
            if (qualityScore < 55) {
                blended = blended.subtract(BigDecimal.valueOf(55 - qualityScore)
                        .multiply(new BigDecimal("0.15")));
            }
        } else if ("BEAR".equals(marketRegime)) {
            blended = quality.multiply(new BigDecimal("0.75"))
                    .add(trend.multiply(new BigDecimal("0.25")));
            // In a weak tape, keep a minimum quality floor before allowing a
            // trend component to lift a distressed reversal into the head list.
            if (qualityScore < 60) {
                blended = blended.subtract(BigDecimal.valueOf(60 - qualityScore)
                        .multiply(new BigDecimal("0.30")));
            }
        } else {
            blended = quality.multiply(new BigDecimal("0.50"))
                    .add(trend.multiply(new BigDecimal("0.50")));
            if (qualityScore < 50 && trendScore < 50) {
                blended = blended.subtract(new BigDecimal("5.00"));
            }
        }
        return blended.setScale(0, java.math.RoundingMode.HALF_UP).intValue();
    }

    private void copy(FactorLayerValidationResultVO.FactorLayerItemVO source,
                      FactorLayerValidationResultVO.TechnicalChallengerWindowVO target) {
        if (source == null) return;
        target.setValidationValidDateCount(source.getValidDateCount());
        target.setValidationNetSpreadPct(source.getNetSpreadPct());
        target.setValidationNetTopKReturnPct(source.getTopKNetReturnPct());
        target.setValidationRankIc(source.getRankIcMean());
        target.setValidationTurnoverPct(source.getTopKTurnoverPct());
    }

    private void qualify(FactorLayerValidationResultVO.FactorLayerItemVO metrics, int minimumDates,
                         List<String> failures) {
        if (metrics == null || value(metrics.getValidDateCount()) < minimumDates) {
            failures.add("有效横截面日期不足" + minimumDates + "日");
            return;
        }
        if (value(metrics.getNetSpreadPct()).signum() <= 0) failures.add("扣费后净高低差未转正");
        if (value(metrics.getTopKNetReturnPct()).signum() <= 0) failures.add("Top-10扣费后相对收益未转正");
        if (value(metrics.getRankIcMean()).signum() <= 0) failures.add("RankIC未转正");
        if (value(metrics.getTopKTurnoverPct()).compareTo(new BigDecimal("85")) > 0) failures.add("Top-10换手率超过85%");
    }

    private Map<Integer, List<Observation>> clean(Map<Integer, List<Observation>> source) {
        Map<Integer, List<Observation>> result = new TreeMap<>();
        if (source == null) return result;
        for (Map.Entry<Integer, List<Observation>> entry : source.entrySet()) {
            if (entry.getKey() == null) continue;
            result.put(entry.getKey(), entry.getValue() == null ? Collections.emptyList() : entry.getValue().stream()
                    .filter(item -> item != null && item.scoreDate != null && item.relativeReturn != null)
                    .collect(Collectors.toList()));
        }
        return result;
    }

    private CandidateCoverage candidateCoverage(Map<Integer, List<Observation>> sources) {
        int evaluated = 0;
        BigDecimal minimum = new BigDecimal("100.00");
        List<String> unavailable = new ArrayList<>();
        for (String code : CANDIDATES) {
            BigDecimal candidateMinimum = new BigDecimal("100.00");
            boolean hasSource = false;
            for (List<Observation> values : sources.values()) {
                if (values == null || values.isEmpty()) continue;
                hasSource = true;
                long covered = values.stream().filter(item -> item.challengerScores.containsKey(code)).count();
                BigDecimal coverage = BigDecimal.valueOf(covered).multiply(BigDecimal.valueOf(100))
                        .divide(BigDecimal.valueOf(values.size()), 2, java.math.RoundingMode.HALF_UP);
                if (coverage.compareTo(candidateMinimum) < 0) candidateMinimum = coverage;
            }
            if (!hasSource) candidateMinimum = BigDecimal.ZERO.setScale(2);
            if (candidateMinimum.compareTo(minimum) < 0) minimum = candidateMinimum;
            if (hasSource && candidateMinimum.compareTo(MIN_CANDIDATE_COVERAGE_PCT) >= 0) {
                evaluated++;
            } else {
                unavailable.add(QuantTechnicalChallengerSignalEngine.name(code));
            }
        }
        return new CandidateCoverage(evaluated, sources.isEmpty() ? BigDecimal.ZERO.setScale(2) : minimum,
                unavailable);
    }

    private Map<Integer, List<Observation>> between(Map<Integer, List<Observation>> source,
                                                     LocalDate start, LocalDate end) {
        Map<Integer, List<Observation>> result = new TreeMap<>();
        for (Map.Entry<Integer, List<Observation>> entry : source.entrySet()) {
            result.put(entry.getKey(), between(entry.getValue(), start, end));
        }
        return result;
    }

    private List<LocalDate> dates(List<Observation> source) {
        return new ArrayList<>(source.stream().map(item -> item.scoreDate)
                .collect(Collectors.toCollection(TreeSet::new)));
    }

    private Partition partition(List<LocalDate> dates, int embargoDays) {
        int holdoutStart = Math.max(0, dates.size() - FIXED_HOLDOUT_DAYS);
        int developmentEnd = Math.max(0, holdoutStart - embargoDays);
        return new Partition(new ArrayList<>(dates.subList(0, developmentEnd)),
                new ArrayList<>(dates.subList(developmentEnd, holdoutStart)),
                new ArrayList<>(dates.subList(holdoutStart, dates.size())));
    }

    private List<Range> windows(List<LocalDate> dates, int trainingDays, int embargoDays,
                                int validationDays, int stepDays, int maxWindows) {
        List<Range> all = new ArrayList<>();
        int validationStart = trainingDays + embargoDays;
        while (validationStart + validationDays <= dates.size()) {
            int trainingStart = validationStart - embargoDays - trainingDays;
            all.add(new Range(dates.get(trainingStart), dates.get(validationStart - embargoDays - 1),
                    dates.get(validationStart - embargoDays), dates.get(validationStart - 1),
                    dates.get(validationStart), dates.get(validationStart + validationDays - 1)));
            validationStart += stepDays;
        }
        return new ArrayList<>(all.subList(Math.max(0, all.size() - maxWindows), all.size()));
    }

    private List<Observation> between(List<Observation> source, LocalDate start, LocalDate end) {
        return source.stream().filter(item -> !item.scoreDate.isBefore(start) && !item.scoreDate.isAfter(end))
                .collect(Collectors.toList());
    }

    private String regimeName(String code) {
        if ("BULL".equals(code)) return "偏强市场";
        if ("BEAR".equals(code)) return "偏弱市场";
        return "震荡市场";
    }

    private LocalDate last(List<LocalDate> values) { return values.get(values.size() - 1); }
    private int value(Integer value) { return value == null ? 0 : value; }
    private BigDecimal value(BigDecimal value) { return value == null ? BigDecimal.ZERO : value; }
    private int safe(Integer value, int fallback, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value == null ? fallback : value));
    }

    private static final class CandidateSelection {
        private final String code;
        private final Map<Integer, FactorLayerValidationResultVO.FactorLayerItemVO> metricsByHorizon;
        private final BigDecimal objective;
        private final int qualifiedHorizonCount;
        private final boolean fullyQualified;
        private final int fullyQualifiedCandidateCount;
        private final List<FactorLayerValidationResultVO.TechnicalChallengerCandidateAuditVO> candidateAudits;

        private CandidateSelection(String code,
                                   Map<Integer, FactorLayerValidationResultVO.FactorLayerItemVO> metricsByHorizon,
                                   BigDecimal objective, int qualifiedHorizonCount,
                                   boolean fullyQualified, int fullyQualifiedCandidateCount,
                                   List<FactorLayerValidationResultVO.TechnicalChallengerCandidateAuditVO> candidateAudits) {
            this.code = code;
            this.metricsByHorizon = metricsByHorizon;
            this.objective = objective;
            this.qualifiedHorizonCount = qualifiedHorizonCount;
            this.fullyQualified = fullyQualified;
            this.fullyQualifiedCandidateCount = fullyQualifiedCandidateCount;
            this.candidateAudits = candidateAudits;
        }
    }

    private static final class CandidateCoverage {
        private final int evaluatedCount;
        private final BigDecimal minimumCoveragePct;
        private final List<String> unavailableNames;

        private CandidateCoverage(int evaluatedCount, BigDecimal minimumCoveragePct,
                                  List<String> unavailableNames) {
            this.evaluatedCount = evaluatedCount;
            this.minimumCoveragePct = minimumCoveragePct;
            this.unavailableNames = unavailableNames;
        }
    }

    static final class Observation {
        final LocalDate scoreDate;
        final Long securityId;
        final String industryName;
        final boolean industryDiversificationEnabled;
        final Map<String, Integer> challengerScores;
        final String marketRegime;
        final BigDecimal rawReturn;
        final BigDecimal relativeReturn;
        final BigDecimal industryExcessReturn;
        final BigDecimal benchmarkExcessReturn;

        Observation(LocalDate scoreDate, Long securityId, String industryName,
                    boolean industryDiversificationEnabled, Map<String, Integer> challengerScores,
                    String marketRegime, BigDecimal rawReturn, BigDecimal relativeReturn,
                    BigDecimal industryExcessReturn, BigDecimal benchmarkExcessReturn) {
            this.scoreDate = scoreDate;
            this.securityId = securityId;
            this.industryName = industryName;
            this.industryDiversificationEnabled = industryDiversificationEnabled;
            this.challengerScores = challengerScores == null ? Collections.emptyMap() : challengerScores;
            this.marketRegime = marketRegime;
            this.rawReturn = rawReturn;
            this.relativeReturn = relativeReturn;
            this.industryExcessReturn = industryExcessReturn;
            this.benchmarkExcessReturn = benchmarkExcessReturn;
        }
    }

    private static class Partition {
        private final List<LocalDate> developmentDates;
        private final List<LocalDate> embargoDates;
        private final List<LocalDate> holdoutDates;
        private Partition(List<LocalDate> developmentDates, List<LocalDate> embargoDates, List<LocalDate> holdoutDates) {
            this.developmentDates = developmentDates;
            this.embargoDates = embargoDates;
            this.holdoutDates = holdoutDates;
        }
    }

    private static class Range {
        private final LocalDate trainingStart;
        private final LocalDate trainingEnd;
        private final LocalDate embargoStart;
        private final LocalDate embargoEnd;
        private final LocalDate validationStart;
        private final LocalDate validationEnd;
        private Range(LocalDate trainingStart, LocalDate trainingEnd, LocalDate embargoStart,
                      LocalDate embargoEnd, LocalDate validationStart, LocalDate validationEnd) {
            this.trainingStart = trainingStart;
            this.trainingEnd = trainingEnd;
            this.embargoStart = embargoStart;
            this.embargoEnd = embargoEnd;
            this.validationStart = validationStart;
            this.validationEnd = validationEnd;
        }
    }
}
