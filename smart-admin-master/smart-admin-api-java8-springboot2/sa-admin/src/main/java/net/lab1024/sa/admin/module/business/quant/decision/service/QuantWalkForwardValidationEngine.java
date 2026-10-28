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

    static final String METHOD_VERSION = "WALK_FORWARD_CROSS_SECTION_V5";
    static final String SEARCH_METHOD_VERSION = "BOUNDED_COARSE_FINE_V3";
    private static final double HIGH_FACTOR_CORRELATION = 0.75D;
    private static final int MIN_DAILY_SAMPLE = 10;
    private static final int FIXED_HOLDOUT_DAYS = 126;
    private static final int TOP_K = 10;
    private static final int MAX_WEIGHT_DRIFT = 8;
    private static final int MAX_FACTOR_WEIGHT = 50;
    private static final int MIN_TECHNICAL_FACTOR_WEIGHT = 5;
    private static final List<String> FACTOR_CODES = Arrays.asList(
            "TREND", "MOMENTUM", "VOLUME", "RISK", "STABILITY", "FUNDAMENTAL");

    private final QuantCrossSectionValidationEngine crossSectionEngine = new QuantCrossSectionValidationEngine();

    FactorLayerValidationResultVO.WalkForwardValidationVO evaluate(
            List<Observation> source,
            QuantFactorConfigEntity config,
            FactorLayerValidationForm form,
            int labelEmbargoDays) {
        Map<Integer, List<Observation>> horizonSources = new TreeMap<>();
        int primaryHoldingDays = form == null || form.getHoldingDays() == null ? 5 : form.getHoldingDays();
        horizonSources.put(primaryHoldingDays, source);
        return evaluate(horizonSources, primaryHoldingDays, config, form, labelEmbargoDays, true);
    }

    FactorLayerValidationResultVO.WalkForwardValidationVO evaluate(
            Map<Integer, List<Observation>> horizonSources, int primaryHoldingDays,
            QuantFactorConfigEntity config, FactorLayerValidationForm form,
            int labelEmbargoDays) {
        return evaluate(horizonSources, primaryHoldingDays, config, form, labelEmbargoDays, true);
    }

    FactorLayerValidationResultVO.WalkForwardValidationVO evaluate(
            Map<Integer, List<Observation>> horizonSources, int primaryHoldingDays,
            QuantFactorConfigEntity config, FactorLayerValidationForm form,
            int labelEmbargoDays, boolean fundamentalWeightSearchEnabled) {
        return evaluate(horizonSources, primaryHoldingDays, config, form, labelEmbargoDays,
                fundamentalWeightSearchEnabled, true, "AVAILABLE", "数据覆盖门禁允许权重搜索。");
    }

    FactorLayerValidationResultVO.WalkForwardValidationVO evaluate(
            Map<Integer, List<Observation>> horizonSources, int primaryHoldingDays,
            QuantFactorConfigEntity config, FactorLayerValidationForm form,
            int labelEmbargoDays, boolean fundamentalWeightSearchEnabled,
            boolean weightSearchEnabled, String weightSearchStatus, String weightSearchNote) {
        FactorLayerValidationResultVO.WalkForwardValidationVO result = new FactorLayerValidationResultVO.WalkForwardValidationVO();
        result.setMethodVersion(METHOD_VERSION);
        result.setSearchMethodVersion(SEARCH_METHOD_VERSION);
        result.setMaximumWeightDrift(MAX_WEIGHT_DRIFT);
        result.setWeightSearchEnabled(weightSearchEnabled);
        result.setWeightSearchStatus(weightSearchStatus);
        result.setWeightSearchNote(weightSearchNote);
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

        Map<Integer, List<Observation>> observationsByHorizon = new TreeMap<>();
        if (horizonSources != null) {
            for (Map.Entry<Integer, List<Observation>> entry : horizonSources.entrySet()) {
                if (entry.getKey() == null) continue;
                List<Observation> values = entry.getValue() == null ? Collections.emptyList() : entry.getValue().stream()
                        .filter(item -> item != null && item.scoreDate != null && item.relativeReturn != null)
                        .collect(Collectors.toList());
                observationsByHorizon.put(entry.getKey(), values);
            }
        }
        List<Observation> observations = observationsByHorizon.get(primaryHoldingDays);
        if (observations == null) {
            observations = observationsByHorizon.values().stream().findFirst().orElse(Collections.emptyList());
        }
        List<LocalDate> dates = new ArrayList<>(observations.stream().map(item -> item.scoreDate)
                .collect(Collectors.toCollection(TreeSet::new)));
        HoldoutPartition partition = holdoutPartition(dates, embargoDays);
        List<Observation> developmentObservations = partition.developmentObservations(observations);
        Map<String, Integer> baseWeights = weights(config);
        result.setFactorAblations(buildFactorAblations(developmentObservations, baseWeights, form));
        List<ParameterCandidate> coarseCandidates = weightSearchEnabled
                ? coarseCandidates(baseWeights, weightStep, fundamentalWeightSearchEnabled)
                : Collections.singletonList(new ParameterCandidate("BASE", "当前权重（覆盖门禁冻结）", baseWeights));
        result.setCoarseCandidateCount(coarseCandidates.size());
        result.setFineCandidateCount(0);
        result.setParameterCandidateCount(coarseCandidates.size());
        List<WindowRange> ranges = buildWindows(partition.developmentDates,
                trainingDays, embargoDays, validationDays, stepDays, maxWindows);
        if (ranges.isEmpty()) {
            result.getWindows().add(insufficientWindow(partition.developmentDates,
                    trainingDays, embargoDays, validationDays));
        }

        String previousSignature = null;
        for (WindowRange range : ranges) {
            List<Observation> training = between(developmentObservations, range.trainingStart, range.trainingEnd);
            List<Observation> validation = between(developmentObservations, range.validationStart, range.validationEnd);
            CandidateSearchResult search = searchCandidates(training, baseWeights, coarseCandidates,
                    weightStep, form, fundamentalWeightSearchEnabled, weightSearchEnabled);
            ParameterCandidate selected = search.selected;
            result.setFineCandidateCount(Math.max(result.getFineCandidateCount(), search.fineCandidateCount));
            result.setParameterCandidateCount(Math.max(result.getParameterCandidateCount(), search.totalCandidateCount));
            Metrics trainingMetrics = metrics(training, selected, form,
                    form.getHoldingDays(), search.correlationProfile);
            Metrics validationMetrics = metrics(validation, selected, form);
            FactorLayerValidationResultVO.WalkForwardWindowVO window = toWindow(
                    range, selected, trainingMetrics, validationMetrics, trainingDays, validationDays);
            boolean changed = previousSignature != null && !previousSignature.equals(selected.signature());
            window.setParameterChanged(changed);
            previousSignature = selected.signature();
            result.getWindows().add(window);
        }
        result.setFixedHoldoutValidation(evaluateFixedHoldout(
                observationsByHorizon, primaryHoldingDays, observations, partition, baseWeights,
                coarseCandidates, weightStep, trainingDays, form, result,
                fundamentalWeightSearchEnabled, weightSearchEnabled));
        summarize(result);
        if (!weightSearchEnabled) {
            result.setConclusion("SEARCH_FROZEN");
            result.setConclusionLabel("权重搜索冻结");
            result.setNote((weightSearchNote == null ? "数据覆盖未达到权重搜索门槛。" : weightSearchNote)
                    + " 本批次仅评估当前基线权重，不生成新参数，也不能进入前向观察。");
        }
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

    private HoldoutPartition holdoutPartition(List<LocalDate> dates, int embargoDays) {
        int holdoutStartIndex = Math.max(0, dates.size() - FIXED_HOLDOUT_DAYS);
        int developmentEndExclusive = Math.max(0, holdoutStartIndex - embargoDays);
        return new HoldoutPartition(
                new ArrayList<>(dates.subList(0, developmentEndExclusive)),
                new ArrayList<>(dates.subList(developmentEndExclusive, holdoutStartIndex)),
                new ArrayList<>(dates.subList(holdoutStartIndex, dates.size())));
    }

    private FactorLayerValidationResultVO.FixedHoldoutValidationVO evaluateFixedHoldout(
            Map<Integer, List<Observation>> observationsByHorizon,
            int primaryHoldingDays,
            List<Observation> primaryObservations,
            HoldoutPartition partition,
            Map<String, Integer> baseWeights,
            List<ParameterCandidate> coarseCandidates,
            int weightStep,
            int trainingDays,
            FactorLayerValidationForm form,
            FactorLayerValidationResultVO.WalkForwardValidationVO walkForward,
            boolean fundamentalWeightSearchEnabled,
            boolean weightSearchEnabled) {
        FactorLayerValidationResultVO.FixedHoldoutValidationVO result =
                new FactorLayerValidationResultVO.FixedHoldoutValidationVO();
        result.setRequiredTradingDays(FIXED_HOLDOUT_DAYS);
        result.setActualTradingDays(partition.holdoutDates.size());
        if (!partition.developmentDates.isEmpty()) {
            result.setDevelopmentEndDate(partition.developmentDates.get(partition.developmentDates.size() - 1));
        }
        if (!partition.embargoDates.isEmpty()) {
            result.setEmbargoStartDate(partition.embargoDates.get(0));
            result.setEmbargoEndDate(partition.embargoDates.get(partition.embargoDates.size() - 1));
        }
        if (!partition.holdoutDates.isEmpty()) {
            result.setHoldoutStartDate(partition.holdoutDates.get(0));
            result.setHoldoutEndDate(partition.holdoutDates.get(partition.holdoutDates.size() - 1));
        }
        int minimumHoldout = Math.max(60, FIXED_HOLDOUT_DAYS * 3 / 5);

        if (partition.developmentDates.isEmpty()) {
            result.setDevelopmentValidDateCount(0);
            result.setDevelopmentQualified(false);
            result.setDevelopmentStatus("INSUFFICIENT_DATA");
            result.getDevelopmentFailureReasons().add(
                    "固定留出前没有可用于选参的开发区数据");
            result.setHoldoutValidDateCount(0);
            result.setQualified(false);
            result.setStatus("INSUFFICIENT_DATA");
            result.setStatusLabel("数据不足");
            result.getFailureReasons().add("固定留出前没有可用于选参的开发区数据");
            if (partition.holdoutDates.size() < FIXED_HOLDOUT_DAYS) {
                result.getFailureReasons().add("固定留出需要" + FIXED_HOLDOUT_DAYS
                        + "个有效评分日，当前仅" + partition.holdoutDates.size() + "日");
            }
            for (Integer holdingDays : observationsByHorizon.keySet()) {
                FactorLayerValidationResultVO.FixedHoldoutHorizonVO horizon =
                        new FactorLayerValidationResultVO.FixedHoldoutHorizonVO();
                horizon.setHoldingDays(holdingDays);
                horizon.setValidDateCount(0);
                horizon.setQualified(false);
                horizon.setStatus("INSUFFICIENT_DATA");
                horizon.getFailureReasons().add("固定留出前没有可用于冻结参数的开发区");
                result.getHorizonResults().add(horizon);
            }
            return result;
        }

        List<Observation> development = partition.developmentObservations(primaryObservations);
        CandidateSearchResult search = searchCandidates(
                development, baseWeights, coarseCandidates, weightStep, form,
                fundamentalWeightSearchEnabled, weightSearchEnabled);
        walkForward.setFineCandidateCount(Math.max(walkForward.getFineCandidateCount(), search.fineCandidateCount));
        walkForward.setParameterCandidateCount(Math.max(
                walkForward.getParameterCandidateCount(), search.totalCandidateCount));
        Metrics developmentMetrics = metrics(development, search.selected, form,
                form.getHoldingDays(), search.correlationProfile);
        result.setDevelopmentValidDateCount(developmentMetrics.validDateCount);
        result.setSelectedParameterCode(search.selected.code);
        result.setSelectedParameterName(search.selected.name);
        result.setSelectedWeightSignature(search.selected.signature());
        result.setDevelopmentObjectiveScore(developmentMetrics.objective);
        result.setDevelopmentNetSpreadPct(developmentMetrics.netSpreadPct);
        result.setDevelopmentNetTopKReturnPct(developmentMetrics.netTopKReturnPct);
        result.setDevelopmentRankIc(developmentMetrics.rankIc);
        result.setDevelopmentTurnoverPct(developmentMetrics.turnoverPct);
        result.setDevelopmentMaxDrawdownPct(developmentMetrics.maxDrawdownPct);
        result.setDevelopmentIndustryConcentrationPct(developmentMetrics.industryConcentrationPct);

        boolean developmentInsufficient = developmentMetrics.validDateCount < trainingDays;
        if (developmentInsufficient) {
            result.getDevelopmentFailureReasons().add("训练区有效横截面日少于训练窗要求");
        } else {
            addPerformanceFailures(result.getDevelopmentFailureReasons(), developmentMetrics, "训练区");
        }
        result.setDevelopmentQualified(result.getDevelopmentFailureReasons().isEmpty());
        result.setDevelopmentStatus(developmentInsufficient ? "INSUFFICIENT_DATA"
                : Boolean.TRUE.equals(result.getDevelopmentQualified()) ? "COMPLETED" : "FAILED");

        boolean insufficient = false;
        if (partition.holdoutDates.size() < FIXED_HOLDOUT_DAYS) {
            result.getFailureReasons().add("固定留出需要" + FIXED_HOLDOUT_DAYS
                    + "个有效评分日，当前仅" + partition.holdoutDates.size() + "日");
            insufficient = true;
        }
        if (developmentInsufficient) {
            result.getFailureReasons().add("留出前开发区有效横截面日少于训练窗要求");
            insufficient = true;
        }

        int qualifiedHorizonCount = 0;
        FactorLayerValidationResultVO.FixedHoldoutHorizonVO primaryHorizon = null;
        for (Map.Entry<Integer, List<Observation>> entry : observationsByHorizon.entrySet()) {
            Metrics holdoutMetrics = metrics(
                    partition.holdoutObservations(entry.getValue()), search.selected, form, entry.getKey());
            FactorLayerValidationResultVO.FixedHoldoutHorizonVO horizon =
                    toFixedHoldoutHorizon(entry.getKey(), holdoutMetrics, minimumHoldout);
            result.getHorizonResults().add(horizon);
            if (Boolean.TRUE.equals(horizon.getQualified())) qualifiedHorizonCount++;
            if (entry.getKey() == primaryHoldingDays) primaryHorizon = horizon;
        }
        if (primaryHorizon == null && !result.getHorizonResults().isEmpty()) {
            primaryHorizon = result.getHorizonResults().get(0);
        }
        if (primaryHorizon != null) {
            result.setHoldoutValidDateCount(primaryHorizon.getValidDateCount());
            result.setHoldoutNetSpreadPct(primaryHorizon.getNetSpreadPct());
            result.setHoldoutNetTopKReturnPct(primaryHorizon.getNetTopKReturnPct());
            result.setHoldoutRankIc(primaryHorizon.getRankIc());
            result.setHoldoutTurnoverPct(primaryHorizon.getTurnoverPct());
            result.setHoldoutMaxDrawdownPct(primaryHorizon.getMaxDrawdownPct());
            result.setHoldoutIndustryConcentrationPct(primaryHorizon.getIndustryConcentrationPct());
        }
        int requiredQualifiedHorizons = Math.min(2, result.getHorizonResults().size());
        long validHorizonCount = result.getHorizonResults().stream()
                .filter(item -> !"INSUFFICIENT_DATA".equals(item.getStatus())).count();
        if (validHorizonCount < requiredQualifiedHorizons) {
            result.getFailureReasons().add("固定留出至少需要" + requiredQualifiedHorizons
                    + "个有效预测周期，当前仅" + validHorizonCount + "个");
            insufficient = true;
        } else {
            if (primaryHorizon == null || "INSUFFICIENT_DATA".equals(primaryHorizon.getStatus())) {
                result.getFailureReasons().add("主周期T+" + primaryHoldingDays + "固定留出数据不足");
                insufficient = true;
            } else if (!Boolean.TRUE.equals(primaryHorizon.getQualified())) {
                result.getFailureReasons().add("主周期T+" + primaryHoldingDays + "固定留出未通过"
                        + (primaryHorizon.getFailureReasons().isEmpty() ? ""
                        : "：" + String.join("；", primaryHorizon.getFailureReasons())));
            }
            if (qualifiedHorizonCount < requiredQualifiedHorizons) {
                result.getFailureReasons().add("固定留出至少需要" + requiredQualifiedHorizons
                        + "个预测周期通过，当前仅" + qualifiedHorizonCount + "个");
                for (FactorLayerValidationResultVO.FixedHoldoutHorizonVO horizon : result.getHorizonResults()) {
                    if (!Boolean.TRUE.equals(horizon.getQualified())) {
                        result.getFailureReasons().add("T+" + horizon.getHoldingDays() + "："
                                + String.join("；", horizon.getFailureReasons()));
                    }
                }
            }
        }
        result.setQualified(result.getFailureReasons().isEmpty());
        result.setStatus(insufficient ? "INSUFFICIENT_DATA"
                : Boolean.TRUE.equals(result.getQualified()) ? "COMPLETED" : "FAILED");
        result.setStatusLabel(insufficient ? "数据不足"
                : Boolean.TRUE.equals(result.getQualified()) ? "留出通过" : "留出未通过");
        return result;
    }

    private FactorLayerValidationResultVO.FixedHoldoutHorizonVO toFixedHoldoutHorizon(
            int holdingDays, Metrics metrics, int minimumHoldout) {
        FactorLayerValidationResultVO.FixedHoldoutHorizonVO result =
                new FactorLayerValidationResultVO.FixedHoldoutHorizonVO();
        result.setHoldingDays(holdingDays);
        result.setValidDateCount(metrics.validDateCount);
        result.setNetSpreadPct(metrics.netSpreadPct);
        result.setNetTopKReturnPct(metrics.netTopKReturnPct);
        result.setRankIc(metrics.rankIc);
        result.setTurnoverPct(metrics.turnoverPct);
        result.setMaxDrawdownPct(metrics.maxDrawdownPct);
        result.setIndustryConcentrationPct(metrics.industryConcentrationPct);
        boolean insufficient = metrics.validDateCount < minimumHoldout;
        if (insufficient) {
            result.getFailureReasons().add("有效横截面日不足");
        } else {
            addPerformanceFailures(result.getFailureReasons(), metrics, "固定留出");
        }
        result.setQualified(result.getFailureReasons().isEmpty());
        result.setStatus(insufficient ? "INSUFFICIENT_DATA"
                : Boolean.TRUE.equals(result.getQualified()) ? "COMPLETED" : "FAILED");
        return result;
    }

    private CandidateSearchResult searchCandidates(List<Observation> training,
                                                   Map<String, Integer> baseWeights,
                                                   List<ParameterCandidate> coarseCandidates,
                                                   int fineStep,
                                                   FactorLayerValidationForm form,
                                                   boolean fundamentalWeightSearchEnabled,
                                                   boolean weightSearchEnabled) {
        FactorCorrelationProfile correlationProfile = correlationProfile(training);
        ParameterCandidate coarseBest = selectCandidate(training, coarseCandidates, form, correlationProfile);
        if (!weightSearchEnabled) {
            return new CandidateSearchResult(coarseBest, 0, coarseCandidates.size(), correlationProfile);
        }
        List<ParameterCandidate> fineCandidates = fineCandidates(
                baseWeights, coarseBest, fineStep, fundamentalWeightSearchEnabled);
        List<ParameterCandidate> localCandidates = new ArrayList<>();
        localCandidates.add(coarseBest);
        localCandidates.addAll(fineCandidates);
        ParameterCandidate selected = selectCandidate(training, localCandidates, form, correlationProfile);
        return new CandidateSearchResult(selected, fineCandidates.size(),
                coarseCandidates.size() + fineCandidates.size(), correlationProfile);
    }

    private ParameterCandidate selectCandidate(List<Observation> training,
                                               List<ParameterCandidate> candidates,
                                               FactorLayerValidationForm form,
                                               FactorCorrelationProfile correlationProfile) {
        ParameterCandidate best = candidates.get(0);
        BigDecimal bestObjective = null;
        for (ParameterCandidate candidate : candidates) {
            Metrics metrics = metrics(training, candidate, form,
                    form.getHoldingDays(), correlationProfile);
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
        int holdingDays = form == null || form.getHoldingDays() == null ? 5 : form.getHoldingDays();
        return metrics(observations, candidate, form, holdingDays);
    }

    private Metrics metrics(List<Observation> observations, ParameterCandidate candidate,
                            FactorLayerValidationForm form, int holdingDays) {
        return metrics(observations, candidate, form, holdingDays, correlationProfile(observations));
    }

    private Metrics metrics(List<Observation> observations, ParameterCandidate candidate,
                            FactorLayerValidationForm form, int holdingDays,
                            FactorCorrelationProfile correlationProfile) {
        List<QuantCrossSectionValidationEngine.Point> points = observations.stream()
                .map(item -> new QuantCrossSectionValidationEngine.Point(
                        item.scoreDate, item.securityId, item.industryName, item.industryDiversificationEnabled,
                        score(item, candidate), item.rawReturn,
                        item.relativeReturn, item.industryExcessReturn, item.benchmarkExcessReturn))
                .collect(Collectors.toList());
        FactorLayerValidationResultVO.FactorLayerItemVO evaluated = crossSectionEngine.evaluate(
                "TOTAL", "综合评分", points, form.getLayerCount(), MIN_DAILY_SAMPLE, form.getRoundTripCostRate());

        Map<LocalDate, List<Observation>> byDate = observations.stream().collect(Collectors.groupingBy(
                item -> item.scoreDate, TreeMap::new, Collectors.toList()));
        List<BigDecimal> orderedTopKReturns = new ArrayList<>();
        BigDecimal concentrationTotal = BigDecimal.ZERO;
        int concentrationDays = 0;
        for (List<Observation> daily : byDate.values()) {
            if (daily.size() < MIN_DAILY_SAMPLE) continue;
            List<Observation> sorted = new ArrayList<>(daily);
            sorted.sort(Comparator.comparingInt((Observation item) -> score(item, candidate)).reversed()
                    .thenComparing(item -> item.securityId == null ? Long.MAX_VALUE : item.securityId));
            List<Observation> top = pickDiversifiedTopK(sorted);
            BigDecimal averageReturn = averageReturn(top);
            if (averageReturn != null) orderedTopKReturns.add(averageReturn);
            concentrationTotal = concentrationTotal.add(maxIndustryShare(top));
            concentrationDays++;
        }
        Metrics result = new Metrics();
        result.validDateCount = value(evaluated.getValidDateCount());
        result.netSpreadPct = evaluated.getNetSpreadPct();
        result.netTopKReturnPct = evaluated.getTopKNetReturnPct();
        result.rankIc = evaluated.getRankIcMean();
        result.turnoverPct = evaluated.getTopKTurnoverPct();
        result.maxDrawdownPct = nonOverlappingMaxDrawdown(orderedTopKReturns, holdingDays,
                value(form.getRoundTripCostRate()));
        result.industryConcentrationPct = concentrationDays == 0 ? null : concentrationTotal
                .divide(BigDecimal.valueOf(concentrationDays), 2, RoundingMode.HALF_UP);
        result.factorCorrelationPenalty = correlationPenalty(correlationProfile, candidate.weights);
        result.objective = objective(result);
        return result;
    }

    List<FactorLayerValidationResultVO.FactorAblationVO> buildFactorAblations(
            List<Observation> developmentObservations,
            Map<String, Integer> baseWeights,
            FactorLayerValidationForm form) {
        List<FactorLayerValidationResultVO.FactorAblationVO> result = new ArrayList<>();
        if (developmentObservations == null || developmentObservations.isEmpty()
                || baseWeights == null || baseWeights.isEmpty() || form == null) return result;
        int holdingDays = form.getHoldingDays() == null ? 5 : form.getHoldingDays();
        ParameterCandidate baseline = new ParameterCandidate("BASE", "完整六因子基线", baseWeights);
        FactorCorrelationProfile correlationProfile = correlationProfile(developmentObservations);
        Metrics baselineMetrics = metrics(developmentObservations, baseline, form,
                holdingDays, correlationProfile);
        LocalDate startDate = developmentObservations.stream().map(item -> item.scoreDate)
                .filter(item -> item != null).min(LocalDate::compareTo).orElse(null);
        LocalDate endDate = developmentObservations.stream().map(item -> item.scoreDate)
                .filter(item -> item != null).max(LocalDate::compareTo).orElse(null);
        for (String factorCode : FACTOR_CODES) {
            Map<String, Integer> ablatedWeights = ablatedWeights(baseWeights, factorCode);
            ParameterCandidate ablated = new ParameterCandidate(
                    "ABLATE_" + factorCode, "移除" + factorName(factorCode), ablatedWeights);
            Metrics ablatedMetrics = metrics(developmentObservations, ablated, form,
                    holdingDays, correlationProfile);
            FactorLayerValidationResultVO.FactorAblationVO item =
                    new FactorLayerValidationResultVO.FactorAblationVO();
            item.setFactorCode(factorCode);
            item.setFactorName(factorName(factorCode));
            item.setRemovedWeight(baseWeights.getOrDefault(factorCode, 0));
            item.setEvaluationStartDate(startDate);
            item.setEvaluationEndDate(endDate);
            item.setValidDateCount(Math.min(baselineMetrics.validDateCount, ablatedMetrics.validDateCount));
            item.setBaselineNetSpreadPct(baselineMetrics.netSpreadPct);
            item.setAblationNetSpreadPct(ablatedMetrics.netSpreadPct);
            item.setBaselineNetTopKReturnPct(baselineMetrics.netTopKReturnPct);
            item.setAblationNetTopKReturnPct(ablatedMetrics.netTopKReturnPct);
            item.setBaselineRankIc(baselineMetrics.rankIc);
            item.setAblationRankIc(ablatedMetrics.rankIc);
            item.setBaselineTurnoverPct(baselineMetrics.turnoverPct);
            item.setAblationTurnoverPct(ablatedMetrics.turnoverPct);
            item.setBaselineMaxDrawdownPct(baselineMetrics.maxDrawdownPct);
            item.setAblationMaxDrawdownPct(ablatedMetrics.maxDrawdownPct);
            item.setBaselineIndustryConcentrationPct(baselineMetrics.industryConcentrationPct);
            item.setAblationIndustryConcentrationPct(ablatedMetrics.industryConcentrationPct);
            item.setObjectiveDelta(delta(ablatedMetrics.objective, baselineMetrics.objective, 4));
            item.setTopKOverlapPct(topKOverlapPct(developmentObservations, baseline, ablated));
            decorateAblationConclusion(item);
            result.add(item);
        }
        return result;
    }

    private void decorateAblationConclusion(FactorLayerValidationResultVO.FactorAblationVO item) {
        if (value(item.getValidDateCount()) < 60 || item.getObjectiveDelta() == null) {
            item.setStatus("INSUFFICIENT");
            item.setConclusion("开发区有效交易日少于60日，只记录结果，不据此调整权重。");
        } else if (item.getObjectiveDelta().compareTo(new BigDecimal("0.1000")) > 0) {
            item.setStatus("REMOVAL_IMPROVES");
            item.setConclusion("移除后综合目标改善，当前因子可能无效或拖累；需进入独立挑战者和样本外验证，不能直接删权重。");
        } else if (item.getObjectiveDelta().compareTo(new BigDecimal("-0.1000")) < 0) {
            item.setStatus("REMOVAL_HURTS");
            item.setConclusion("移除后综合目标变差，当前因子对完整基线有正向贡献。");
        } else {
            item.setStatus("NEUTRAL");
            item.setConclusion("移除前后综合目标接近，当前样本无法证明该因子提供独立增益。");
        }
    }

    private Map<String, Integer> ablatedWeights(Map<String, Integer> baseWeights, String removedFactor) {
        Map<String, Integer> result = new LinkedHashMap<>();
        int remainingWeight = 0;
        for (String code : FACTOR_CODES) {
            if (!code.equals(removedFactor)) remainingWeight += baseWeights.getOrDefault(code, 0);
        }
        if (remainingWeight <= 0) return new LinkedHashMap<>(baseWeights);
        int assigned = 0;
        String adjustmentFactor = null;
        int adjustmentBaseWeight = -1;
        for (String code : FACTOR_CODES) {
            if (code.equals(removedFactor)) {
                result.put(code, 0);
                continue;
            }
            int baseWeight = baseWeights.getOrDefault(code, 0);
            int normalized = baseWeight * 100 / remainingWeight;
            result.put(code, normalized);
            assigned += normalized;
            if (baseWeight > adjustmentBaseWeight) {
                adjustmentBaseWeight = baseWeight;
                adjustmentFactor = code;
            }
        }
        if (adjustmentFactor != null) result.put(adjustmentFactor,
                result.get(adjustmentFactor) + 100 - assigned);
        return result;
    }

    private BigDecimal topKOverlapPct(List<Observation> observations,
                                      ParameterCandidate baseline,
                                      ParameterCandidate ablated) {
        Map<LocalDate, List<Observation>> byDate = observations.stream()
                .collect(Collectors.groupingBy(item -> item.scoreDate, TreeMap::new, Collectors.toList()));
        BigDecimal total = BigDecimal.ZERO;
        int validDates = 0;
        for (List<Observation> daily : byDate.values()) {
            if (daily.size() < MIN_DAILY_SAMPLE) continue;
            Set<Long> baselineTop = topSecurityIds(daily, baseline);
            Set<Long> ablatedTop = topSecurityIds(daily, ablated);
            if (baselineTop.isEmpty()) continue;
            int overlap = 0;
            for (Long securityId : baselineTop) if (ablatedTop.contains(securityId)) overlap++;
            total = total.add(BigDecimal.valueOf(overlap * 100D / baselineTop.size()));
            validDates++;
        }
        return validDates == 0 ? null
                : total.divide(BigDecimal.valueOf(validDates), 2, RoundingMode.HALF_UP);
    }

    private Set<Long> topSecurityIds(List<Observation> daily, ParameterCandidate candidate) {
        List<Observation> sorted = new ArrayList<>(daily);
        sorted.sort(Comparator.comparingInt((Observation item) -> score(item, candidate)).reversed()
                .thenComparing(item -> item.securityId == null ? Long.MAX_VALUE : item.securityId));
        return pickDiversifiedTopK(sorted).stream().map(item -> item.securityId)
                .filter(item -> item != null).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private BigDecimal delta(BigDecimal value, BigDecimal baseline, int scale) {
        return value == null || baseline == null ? null
                : value.subtract(baseline).setScale(scale, RoundingMode.HALF_UP);
    }

    BigDecimal nonOverlappingMaxDrawdown(List<BigDecimal> orderedReturns, int holdingDays,
                                         BigDecimal roundTripCostRate) {
        if (orderedReturns == null || orderedReturns.isEmpty()) return BigDecimal.ZERO.setScale(2);
        int step = Math.max(1, holdingDays);
        BigDecimal worst = BigDecimal.ZERO;
        BigDecimal cost = value(roundTripCostRate);
        for (int offset = 0; offset < Math.min(step, orderedReturns.size()); offset++) {
            BigDecimal equity = BigDecimal.ONE;
            BigDecimal peak = BigDecimal.ONE;
            for (int index = offset; index < orderedReturns.size(); index += step) {
                BigDecimal netReturn = orderedReturns.get(index).subtract(cost);
                equity = equity.multiply(BigDecimal.ONE.add(netReturn));
                if (equity.compareTo(peak) > 0) peak = equity;
                if (peak.signum() <= 0) continue;
                BigDecimal drawdown = equity.divide(peak, 10, RoundingMode.HALF_UP)
                        .subtract(BigDecimal.ONE).multiply(BigDecimal.valueOf(100));
                if (drawdown.compareTo(worst) < 0) worst = drawdown;
            }
        }
        return worst.setScale(2, RoundingMode.HALF_UP);
    }

    BigDecimal correlationPenalty(List<Observation> observations, Map<String, Integer> weights) {
        if (observations == null || observations.isEmpty() || weights == null) return BigDecimal.ZERO.setScale(4);
        return correlationPenalty(correlationProfile(observations), weights);
    }

    private FactorCorrelationProfile correlationProfile(List<Observation> observations) {
        if (observations == null || observations.isEmpty()) return FactorCorrelationProfile.empty();
        Map<LocalDate, List<Observation>> byDate = observations.stream().collect(Collectors.groupingBy(
                item -> item.scoreDate, TreeMap::new, Collectors.toList()));
        Map<String, Double> averageCorrelations = new LinkedHashMap<>();
        for (int leftIndex = 0; leftIndex < FACTOR_CODES.size(); leftIndex++) {
            String left = FACTOR_CODES.get(leftIndex);
            for (int rightIndex = leftIndex + 1; rightIndex < FACTOR_CODES.size(); rightIndex++) {
                String right = FACTOR_CODES.get(rightIndex);
                List<Double> dailyCorrelations = new ArrayList<>();
                for (List<Observation> daily : byDate.values()) {
                    Double correlation = factorCorrelation(daily, left, right);
                    if (correlation != null) dailyCorrelations.add(Math.abs(correlation));
                }
                double averageCorrelation = dailyCorrelations.stream().mapToDouble(Double::doubleValue)
                        .average().orElse(0D);
                averageCorrelations.put(correlationKey(left, right), averageCorrelation);
            }
        }
        return new FactorCorrelationProfile(averageCorrelations);
    }

    private BigDecimal correlationPenalty(FactorCorrelationProfile profile, Map<String, Integer> weights) {
        if (profile == null || weights == null) return BigDecimal.ZERO.setScale(4);
        BigDecimal penalty = BigDecimal.ZERO;
        for (int leftIndex = 0; leftIndex < FACTOR_CODES.size(); leftIndex++) {
            String left = FACTOR_CODES.get(leftIndex);
            for (int rightIndex = leftIndex + 1; rightIndex < FACTOR_CODES.size(); rightIndex++) {
                String right = FACTOR_CODES.get(rightIndex);
                double averageCorrelation = profile.averageCorrelations
                        .getOrDefault(correlationKey(left, right), 0D);
                if (averageCorrelation < HIGH_FACTOR_CORRELATION) continue;
                double excess = (averageCorrelation - HIGH_FACTOR_CORRELATION)
                        / (1D - HIGH_FACTOR_CORRELATION);
                int sharedWeight = Math.min(weights.getOrDefault(left, 0), weights.getOrDefault(right, 0));
                penalty = penalty.add(BigDecimal.valueOf(excess * sharedWeight / 100D));
            }
        }
        return penalty.setScale(4, RoundingMode.HALF_UP);
    }

    private String correlationKey(String left, String right) {
        return left + '|' + right;
    }

    private Double factorCorrelation(List<Observation> observations, String left, String right) {
        List<Double> leftValues = new ArrayList<>();
        List<Double> rightValues = new ArrayList<>();
        for (Observation item : observations) {
            Integer leftScore = item.factorScores.get(left);
            Integer rightScore = item.factorScores.get(right);
            Integer leftMax = item.factorMaxScores.get(left);
            Integer rightMax = item.factorMaxScores.get(right);
            if (leftScore == null || rightScore == null || leftMax == null || rightMax == null
                    || leftMax <= 0 || rightMax <= 0) continue;
            leftValues.add(leftScore.doubleValue() / leftMax);
            rightValues.add(rightScore.doubleValue() / rightMax);
        }
        if (leftValues.size() < 3) return null;
        double leftMean = leftValues.stream().mapToDouble(Double::doubleValue).average().orElse(0D);
        double rightMean = rightValues.stream().mapToDouble(Double::doubleValue).average().orElse(0D);
        double numerator = 0D;
        double leftSquare = 0D;
        double rightSquare = 0D;
        for (int index = 0; index < leftValues.size(); index++) {
            double leftDelta = leftValues.get(index) - leftMean;
            double rightDelta = rightValues.get(index) - rightMean;
            numerator += leftDelta * rightDelta;
            leftSquare += leftDelta * leftDelta;
            rightSquare += rightDelta * rightDelta;
        }
        double denominator = Math.sqrt(leftSquare * rightSquare);
        return denominator == 0D ? null : numerator / denominator;
    }

    private List<Observation> pickDiversifiedTopK(List<Observation> sorted) {
        int limit = Math.min(TOP_K, sorted.size());
        List<Observation> selected = new ArrayList<>();
        Set<Long> selectedIds = new LinkedHashSet<>();
        Map<String, Integer> industryCounts = new LinkedHashMap<>();
        for (Observation item : sorted) {
            if (selected.size() >= limit) break;
            if (item.industryDiversificationEnabled) {
                String industry = industryKey(item);
                int count = industryCounts.getOrDefault(industry, 0);
                if (count >= 2) continue;
                industryCounts.put(industry, count + 1);
            }
            selected.add(item);
            if (item.securityId != null) selectedIds.add(item.securityId);
        }
        if (selected.size() < limit) {
            for (Observation item : sorted) {
                if (selected.size() >= limit) break;
                if (item.securityId != null && selectedIds.contains(item.securityId)) continue;
                if (selected.contains(item)) continue;
                selected.add(item);
                if (item.securityId != null) selectedIds.add(item.securityId);
            }
        }
        return selected;
    }

    private String industryKey(Observation item) {
        return item.industryName == null || item.industryName.trim().isEmpty()
                ? "行业待补齐" : item.industryName.trim();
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
        result.setValidationNetSpreadPct(validation.netSpreadPct);
        result.setValidationNetTopKReturnPct(validation.netTopKReturnPct);
        result.setValidationRankIc(validation.rankIc);
        result.setValidationTurnoverPct(validation.turnoverPct);
        result.setValidationMaxDrawdownPct(validation.maxDrawdownPct);
        result.setValidationIndustryConcentrationPct(validation.industryConcentrationPct);

        int minimumTraining = Math.max(60, expectedTrainingDays * 3 / 5);
        int minimumValidation = Math.max(15, expectedValidationDays * 3 / 5);
        if (training.validDateCount < minimumTraining) result.getFailureReasons().add("训练窗有效横截面日不足");
        if (validation.validDateCount < minimumValidation) result.getFailureReasons().add("样本外有效横截面日不足");
        addPerformanceFailures(result.getFailureReasons(), validation, "样本外");
        result.setQualified(result.getFailureReasons().isEmpty());
        result.setStatus(result.getTrainingValidDateCount() < minimumTraining
                || result.getValidationValidDateCount() < minimumValidation ? "INSUFFICIENT_DATA"
                : Boolean.TRUE.equals(result.getQualified()) ? "COMPLETED" : "FAILED");
        return result;
    }

    private void addPerformanceFailures(List<String> failures, Metrics metrics, String prefix) {
        if (value(metrics.netSpreadPct).signum() <= 0) failures.add(prefix + "扣费后净高低差未转正");
        if (value(metrics.netTopKReturnPct).signum() <= 0) failures.add(prefix + "Top-10扣费后相对收益未转正");
        if (value(metrics.rankIc).signum() <= 0) failures.add(prefix + "RankIC未转正");
        if (value(metrics.maxDrawdownPct).abs().compareTo(new BigDecimal("15")) > 0) failures.add(prefix + "Top-10信号序列回撤超过15%");
        if (value(metrics.turnoverPct).compareTo(new BigDecimal("85")) > 0) failures.add(prefix + "Top-10换手率超过85%");
        if (value(metrics.industryConcentrationPct).compareTo(new BigDecimal("50")) > 0) {
            failures.add(prefix + "单一行业平均集中度超过50%");
        }
    }

    private void summarize(FactorLayerValidationResultVO.WalkForwardValidationVO result) {
        int evaluated = 0;
        int qualified = 0;
        int failed = 0;
        int changed = 0;
        BigDecimal spread = BigDecimal.ZERO;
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
            spread = spread.add(value(window.getValidationNetSpreadPct()));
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
        result.setAverageNetSpreadPct(average(spread, evaluated));
        result.setAverageNetTopKReturnPct(average(net, evaluated));
        result.setAverageRankIc(average(rankIc, evaluated, 4));
        result.setAverageTurnoverPct(average(turnover, evaluated));
        result.setAverageMaxDrawdownPct(average(drawdown, evaluated));
        result.setAverageIndustryConcentrationPct(average(concentration, evaluated));

        FactorLayerValidationResultVO.FixedHoldoutValidationVO holdout = result.getFixedHoldoutValidation();
        if (evaluated < 3) {
            result.setConclusion("NEED_MORE_DATA");
            result.setConclusionLabel("窗口不足");
            result.setNote("固定留出已隔离，但完整Walk-forward样本外窗口不足3个；不能据此启用新参数。");
        } else if (qualified * 3 < evaluated * 2
                || value(result.getAverageNetTopKReturnPct()).signum() <= 0
                || value(result.getAverageRankIc()).signum() <= 0
                || value(result.getParameterChangeRatePct()).compareTo(new BigDecimal("50")) > 0) {
            result.setConclusion("UNSTABLE");
            result.setConclusionLabel("样本外不稳定");
            result.setNote("少于三分之二窗口达标、平均扣费收益/RankIC不为正，或训练窗频繁切换参数；暂不进入前向观察。");
        } else if (holdout == null || "INSUFFICIENT_DATA".equals(holdout.getStatus())) {
            result.setConclusion("NEED_MORE_DATA");
            result.setConclusionLabel("固定留出不足");
            result.setNote("Walk-forward窗口满足基础要求，但最后126个有效评分日固定留出数据不足；不能据此启用新参数。");
        } else if (!Boolean.TRUE.equals(holdout.getQualified())) {
            result.setConclusion("UNSTABLE");
            result.setConclusionLabel("固定留出未通过");
            result.setNote("Walk-forward窗口满足基础要求，但冻结参数在最后126个有效评分日固定留出集未通过；暂不进入前向观察。");
        } else {
            result.setConclusion("READY_FOR_FORWARD");
            result.setConclusionLabel("可进入前向观察");
            result.setNote("至少三分之二Walk-forward窗口达标，且冻结参数通过最后126个有效评分日固定留出集；仍需20至60个交易日前向观察。");
        }
    }

    private List<ParameterCandidate> coarseCandidates(Map<String, Integer> base, int fineStep,
                                                       boolean fundamentalWeightSearchEnabled) {
        int coarseStep = Math.min(MAX_WEIGHT_DRIFT, Math.max(4, fineStep * 2));
        List<ParameterCandidate> result = new ArrayList<>();
        Set<String> signatures = new LinkedHashSet<>();
        addCandidate(result, signatures, new ParameterCandidate("BASE", "当前权重", base));
        for (String target : FACTOR_CODES) {
            if (!isSearchableFactor(target, fundamentalWeightSearchEnabled)) continue;
            String donor = FACTOR_CODES.stream()
                    .filter(code -> !code.equals(target))
                    .filter(code -> isSearchableFactor(code, fundamentalWeightSearchEnabled))
                    .max(Comparator.comparingInt(code -> base.get(code))).orElse(null);
            if (donor == null) continue;
            int donorFloor = minimumWeight(donor);
            int amount = Math.min(coarseStep, Math.max(0, base.get(donor) - donorFloor));
            amount = Math.min(amount, Math.max(0, MAX_FACTOR_WEIGHT - base.get(target)));
            if (amount <= 0) continue;
            Map<String, Integer> shifted = new LinkedHashMap<>(base);
            shifted.put(target, shifted.get(target) + amount);
            shifted.put(donor, shifted.get(donor) - amount);
            if (!validWeights(base, shifted)) continue;
            addCandidate(result, signatures, new ParameterCandidate(target + "_PLUS_" + amount,
                    factorName(target) + "+" + amount + " / " + factorName(donor) + "-" + amount, shifted));
        }
        result.sort(Comparator.comparing(item -> item.code));
        return result;
    }

    private List<ParameterCandidate> fineCandidates(Map<String, Integer> base,
                                                     ParameterCandidate coarseBest,
                                                     int fineStep,
                                                     boolean fundamentalWeightSearchEnabled) {
        List<ParameterCandidate> result = new ArrayList<>();
        Set<String> signatures = new LinkedHashSet<>();
        signatures.add(coarseBest.signature());
        for (String donor : FACTOR_CODES) {
            if (!isSearchableFactor(donor, fundamentalWeightSearchEnabled)) continue;
            for (String target : FACTOR_CODES) {
                if (donor.equals(target) || !isSearchableFactor(target, fundamentalWeightSearchEnabled)) continue;
                Map<String, Integer> shifted = new LinkedHashMap<>(coarseBest.weights);
                shifted.put(donor, shifted.get(donor) - fineStep);
                shifted.put(target, shifted.get(target) + fineStep);
                if (!validWeights(base, shifted)) continue;
                addCandidate(result, signatures, new ParameterCandidate(
                        "FINE_" + donor + "_TO_" + target,
                        coarseBest.name + "；细调 " + factorName(target) + "+" + fineStep
                                + " / " + factorName(donor) + "-" + fineStep,
                        shifted));
            }
        }
        result.sort(Comparator.comparing(item -> item.code));
        return result;
    }

    private boolean isSearchableFactor(String code, boolean fundamentalWeightSearchEnabled) {
        return fundamentalWeightSearchEnabled || !"FUNDAMENTAL".equals(code);
    }

    private boolean validWeights(Map<String, Integer> base, Map<String, Integer> candidate) {
        int total = 0;
        for (String code : FACTOR_CODES) {
            int weight = candidate.getOrDefault(code, 0);
            if (weight < minimumWeight(code) || weight > MAX_FACTOR_WEIGHT) return false;
            if (Math.abs(weight - base.getOrDefault(code, 0)) > MAX_WEIGHT_DRIFT) return false;
            total += weight;
        }
        return total == 100;
    }

    private int minimumWeight(String code) {
        return "FUNDAMENTAL".equals(code) ? 0 : MIN_TECHNICAL_FACTOR_WEIGHT;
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
                .subtract(value(metrics.factorCorrelationPenalty))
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
        final boolean industryDiversificationEnabled;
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
            this(scoreDate, securityId, industryName, true, totalScore, factorScores, factorMaxScores,
                    rawReturn, relativeReturn, industryExcessReturn, benchmarkExcessReturn);
        }

        Observation(LocalDate scoreDate, Long securityId, String industryName,
                    boolean industryDiversificationEnabled, int totalScore,
                    Map<String, Integer> factorScores, Map<String, Integer> factorMaxScores,
                    BigDecimal rawReturn, BigDecimal relativeReturn,
                    BigDecimal industryExcessReturn, BigDecimal benchmarkExcessReturn) {
            this.scoreDate = scoreDate;
            this.securityId = securityId;
            this.industryName = industryName;
            this.industryDiversificationEnabled = industryDiversificationEnabled;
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
        private BigDecimal netSpreadPct;
        private BigDecimal netTopKReturnPct;
        private BigDecimal rankIc;
        private BigDecimal turnoverPct;
        private BigDecimal maxDrawdownPct;
        private BigDecimal industryConcentrationPct;
        private BigDecimal factorCorrelationPenalty;
        private BigDecimal objective;
    }

    private static class CandidateSearchResult {
        private final ParameterCandidate selected;
        private final int fineCandidateCount;
        private final int totalCandidateCount;
        private final FactorCorrelationProfile correlationProfile;

        private CandidateSearchResult(ParameterCandidate selected, int fineCandidateCount, int totalCandidateCount,
                                      FactorCorrelationProfile correlationProfile) {
            this.selected = selected;
            this.fineCandidateCount = fineCandidateCount;
            this.totalCandidateCount = totalCandidateCount;
            this.correlationProfile = correlationProfile;
        }
    }

    private static class FactorCorrelationProfile {
        private final Map<String, Double> averageCorrelations;

        private FactorCorrelationProfile(Map<String, Double> averageCorrelations) {
            this.averageCorrelations = Collections.unmodifiableMap(new LinkedHashMap<>(averageCorrelations));
        }

        private static FactorCorrelationProfile empty() {
            return new FactorCorrelationProfile(Collections.emptyMap());
        }
    }

    private static class HoldoutPartition {
        private final List<LocalDate> developmentDates;
        private final List<LocalDate> embargoDates;
        private final List<LocalDate> holdoutDates;

        private HoldoutPartition(List<LocalDate> developmentDates,
                                 List<LocalDate> embargoDates,
                                 List<LocalDate> holdoutDates) {
            this.developmentDates = developmentDates;
            this.embargoDates = embargoDates;
            this.holdoutDates = holdoutDates;
        }

        private List<Observation> developmentObservations(List<Observation> source) {
            if (developmentDates.isEmpty()) return Collections.emptyList();
            LocalDate start = developmentDates.get(0);
            LocalDate end = developmentDates.get(developmentDates.size() - 1);
            return source.stream().filter(item -> !item.scoreDate.isBefore(start) && !item.scoreDate.isAfter(end))
                    .collect(Collectors.toList());
        }

        private List<Observation> holdoutObservations(List<Observation> source) {
            if (holdoutDates.isEmpty()) return Collections.emptyList();
            LocalDate start = holdoutDates.get(0);
            LocalDate end = holdoutDates.get(holdoutDates.size() - 1);
            return source.stream().filter(item -> !item.scoreDate.isBefore(start) && !item.scoreDate.isAfter(end))
                    .collect(Collectors.toList());
        }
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
