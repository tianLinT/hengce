package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.form.FactorLayerValidationForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchChampionForwardResultVO;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

/** Strict sample-out validation for continuous technical challengers. */
class QuantTechnicalChallengerValidationEngine {

    static final String METHOD_VERSION = "TECHNICAL_CHALLENGER_WF_V20";
    private static final int FIXED_HOLDOUT_DAYS = 126;
    private static final int MIN_DAILY_SAMPLE = 10;
    private static final int TRAINING_STABILITY_SLICES = 3;
    private static final BigDecimal MIN_CANDIDATE_COVERAGE_PCT = new BigDecimal("90.00");
    private static final List<String> CANDIDATES = QuantTechnicalChallengerSignalEngine.codes();
    private static final List<PortfolioSpec> PORTFOLIO_SPECS = Arrays.asList(
            new PortfolioSpec(10, 2), new PortfolioSpec(20, 4), new PortfolioSpec(30, 6));
    private static final List<ConfidenceGateTemplate> CONFIDENCE_GATE_TEMPLATES = Arrays.asList(
            new ConfidenceGateTemplate("ALL_DATES", "全部日期", new BigDecimal("100")),
            new ConfidenceGateTemplate("TOP_75_CONFIDENCE", "置信度前75%日期", new BigDecimal("75")),
            new ConfidenceGateTemplate("TOP_50_CONFIDENCE", "置信度前50%日期", new BigDecimal("50")));

    private final QuantCrossSectionValidationEngine crossSectionEngine = new QuantCrossSectionValidationEngine();

    ResearchChampionForwardResultVO evaluateFrozenForward(
            Map<Integer, List<Observation>> source, int primaryHoldingDays,
            FactorLayerValidationForm form, LocalDate baselineEndDate,
            String candidateCode, int topKCount, int industryCap,
            String gateCode, String gateName, BigDecimal frozenThreshold) {
        ResearchChampionForwardResultVO result = new ResearchChampionForwardResultVO();
        result.setCandidateCode(candidateCode);
        result.setCandidateName(QuantTechnicalChallengerSignalEngine.name(candidateCode));
        result.setTopKCount(topKCount);
        result.setTopKIndustryCap(industryCap);
        result.setConfidenceGateCode(gateCode);
        result.setConfidenceGateName(gateName);
        result.setConfidenceThreshold(frozenThreshold);
        if (!CANDIDATES.contains(candidateCode) || source == null || source.isEmpty()
                || baselineEndDate == null) {
            result.setAvailableDateCount(0);
            result.setRetainedDateCount(0);
            result.setRetainedDatePct(BigDecimal.ZERO.setScale(2));
            result.setCheckpointTradingDays(0);
            result.setCheckpointStatus("INVALID_BASELINE");
            result.setCheckpointStatusLabel("基线不可用");
            result.setAllHorizonsQualified(false);
            result.setConclusion("冻结研究配置缺失或不兼容");
            return result;
        }
        PortfolioSpec portfolioSpec = new PortfolioSpec(topKCount, industryCap);
        BigDecimal targetRetainedPct = "TOP_50_CONFIDENCE".equals(gateCode)
                ? new BigDecimal("50") : "TOP_75_CONFIDENCE".equals(gateCode)
                ? new BigDecimal("75") : new BigDecimal("100");
        BigDecimal threshold = "ALL_DATES".equals(gateCode) ? null : frozenThreshold;
        ConfidenceGate gate = new ConfidenceGate(gateCode, gateName, targetRetainedPct,
                threshold, 0, 0, BigDecimal.ZERO.setScale(2));
        Map<Integer, List<Observation>> forward = new TreeMap<>();
        for (Map.Entry<Integer, List<Observation>> entry : source.entrySet()) {
            List<Observation> values = entry.getValue() == null ? Collections.emptyList()
                    : entry.getValue().stream()
                    .filter(item -> item != null && item.scoreDate != null
                            && item.scoreDate.isAfter(baselineEndDate))
                    .collect(Collectors.toList());
            forward.put(entry.getKey(), values);
        }
        TreeSet<LocalDate> commonMatureDates = null;
        for (List<Observation> values : forward.values()) {
            TreeSet<LocalDate> matureDates = values.stream()
                    .collect(Collectors.groupingBy(item -> item.scoreDate, TreeMap::new, Collectors.counting()))
                    .entrySet().stream().filter(item -> item.getValue() >= MIN_DAILY_SAMPLE)
                    .map(Map.Entry::getKey).collect(Collectors.toCollection(TreeSet::new));
            if (commonMatureDates == null) commonMatureDates = matureDates;
            else commonMatureDates.retainAll(matureDates);
        }
        if (commonMatureDates == null) commonMatureDates = new TreeSet<>();
        final TreeSet<LocalDate> retainedCommonDates = commonMatureDates;
        for (Map.Entry<Integer, List<Observation>> entry : forward.entrySet()) {
            entry.setValue(entry.getValue().stream()
                    .filter(item -> retainedCommonDates.contains(item.scoreDate))
                    .collect(Collectors.toList()));
        }
        List<Observation> primary = forward.get(primaryHoldingDays);
        if (primary == null) primary = forward.values().stream()
                .max(Comparator.comparingInt(List::size)).orElse(Collections.emptyList());
        List<DailyConfidence> availableConfidences = dailyConfidences(primary, candidateCode, portfolioSpec);
        int availableDates = availableConfidences.size();
        int retainedDates = threshold == null ? availableDates : (int) availableConfidences.stream()
                .filter(item -> item.value.compareTo(threshold) >= 0).count();
        result.setAvailableDateCount(availableDates);
        result.setRetainedDateCount(retainedDates);
        result.setRetainedDatePct(availableDates == 0 ? BigDecimal.ZERO.setScale(2)
                : BigDecimal.valueOf(retainedDates).multiply(new BigDecimal("100"))
                .divide(BigDecimal.valueOf(availableDates), 2, java.math.RoundingMode.HALF_UP));
        if (!availableConfidences.isEmpty()) {
            result.setObservationStartDate(availableConfidences.get(0).date);
            result.setObservationEndDate(availableConfidences.get(availableConfidences.size() - 1).date);
        }
        int checkpointDays = availableDates >= 60 ? 60 : availableDates >= 40 ? 40
                : availableDates >= 20 ? 20 : availableDates;
        result.setCheckpointTradingDays(checkpointDays);
        int minimumDates = minimumForGate(availableDates >= 60 ? 60
                : availableDates >= 40 ? 40 : 20, gate);
        boolean allQualified = availableDates >= 20 && !forward.isEmpty();
        for (Map.Entry<Integer, List<Observation>> entry : forward.entrySet()) {
            FactorLayerValidationResultVO.FactorLayerItemVO metrics = metrics(
                    entry.getValue(), candidateCode, form, portfolioSpec, gate);
            FactorLayerValidationResultVO.TechnicalChallengerSegmentVO segment = segment(
                    "FROZEN_FORWARD_HORIZON", "T+" + entry.getKey(), "T+" + entry.getKey() + "日",
                    entry.getKey(), metrics, minimumDates, portfolioSpec, gate);
            result.getHorizonResults().add(segment);
            if (!Boolean.TRUE.equals(segment.getQualified())) allQualified = false;
        }
        result.setAllHorizonsQualified(allQualified);
        if (availableDates < 20) {
            result.setCheckpointStatus("WAITING_20_DAYS");
            result.setCheckpointStatusLabel("等待20日检查点");
            result.setConclusion("新增未见样本仍在积累");
        } else if (!allQualified) {
            result.setCheckpointStatus("FORWARD_WEAK");
            result.setCheckpointStatusLabel("前向证据偏弱");
            result.setConclusion("冻结配置未通过当前前向检查点");
        } else if (availableDates >= 60) {
            result.setCheckpointStatus("CHECKPOINT_60_REVIEW");
            result.setCheckpointStatusLabel("60日检查点待人工审核");
            result.setConclusion("冻结配置通过60日阶段指标，仍需人工审核");
        } else if (availableDates >= 40) {
            result.setCheckpointStatus("CHECKPOINT_40_POSITIVE");
            result.setCheckpointStatusLabel("40日阶段为正");
            result.setConclusion("冻结配置通过40日阶段指标，继续观察至60日");
        } else {
            result.setCheckpointStatus("CHECKPOINT_20_POSITIVE");
            result.setCheckpointStatusLabel("20日阶段为正");
            result.setConclusion("冻结配置通过20日阶段指标，继续观察至40日");
        }
        result.setNote("只使用基线结束日之后的新增长标签评价冻结公式、Top-N、行业上限和日期门禁；"
                + "结果不回写生产评分，不生成正式候选或交易指令。");
        return result;
    }

    FactorLayerValidationResultVO.TechnicalChallengerValidationVO evaluate(
            Map<Integer, List<Observation>> horizonSources, int primaryHoldingDays,
            FactorLayerValidationForm form, int labelEmbargoDays,
            boolean dataReady, String dataGateNote) {
        FactorLayerValidationResultVO.TechnicalChallengerValidationVO result =
                new FactorLayerValidationResultVO.TechnicalChallengerValidationVO();
        result.setMethodVersion(METHOD_VERSION);
        result.setCandidateCount(CANDIDATES.size());
        result.setPortfolioConfigurationCount(CANDIDATES.size() * PORTFOLIO_SPECS.size());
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
        result.setEvaluatedPortfolioConfigurationCount(candidateCoverage.evaluatedCount * PORTFOLIO_SPECS.size());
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
        result.setPartitionAudit(partitionAudit(partition, ranges, trainingDays,
                embargoDays, validationDays));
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
            CandidateSelection selection = select(training, form, minimumTrainingDates, false);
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
            window.setSelectedTopKCount(selection.portfolioSpec.topKCount);
            window.setSelectedTopKIndustryCap(selection.portfolioSpec.industryCap);
            copyConfidenceGate(selection.confidenceGate, window);
            window.setTrainingQualifiedCandidateCount(selection.fullyQualifiedCandidateCount);
            window.setSelectedTrainingQualifiedHorizonCount(selection.qualifiedHorizonCount);
            window.setSelectedTrainingQualified(selection.fullyQualified);
            window.setSelectedTrainingStabilitySliceCount(selection.stability.sliceCount);
            window.setSelectedTrainingQualifiedStabilitySliceCount(selection.stability.qualifiedSliceCount);
            window.setSelectedTrainingStabilityQualifiedHorizonCount(selection.stability.qualifiedHorizonCount);
            window.setSelectedTrainingStabilityTotalHorizonCount(selection.stability.totalHorizonCount);
            window.setSelectedTrainingStabilityQualified(selection.stability.qualified);
            window.getSelectedTrainingStabilitySlices().addAll(selection.stability.slices);
            window.getTrainingCandidateAudits().addAll(selection.candidateAudits);
            window.getConfidenceGateAudits().addAll(selection.confidenceGateAudits);
            for (Map.Entry<Integer, FactorLayerValidationResultVO.FactorLayerItemVO> entry
                    : selection.metricsByHorizon.entrySet()) {
                List<String> trainingFailures = new ArrayList<>();
                qualify(entry.getValue(), minimumForGate(minimumTrainingDates, selection.confidenceGate),
                        trainingFailures);
                for (String failure : trainingFailures) {
                    window.getFailureReasons().add("训练区T+" + entry.getKey() + "：" + failure);
                }
            }
            if (!selection.stability.qualified) {
                window.getFailureReasons().add("训练区3段稳定性仅"
                        + selection.stability.qualifiedSliceCount + "/" + selection.stability.sliceCount
                        + "段、" + selection.stability.qualifiedHorizonCount + "/"
                        + selection.stability.totalHorizonCount + "个子周期通过");
            }
            for (Map.Entry<Integer, List<Observation>> entry : validation.entrySet()) {
                FactorLayerValidationResultVO.FactorLayerItemVO metrics = metrics(
                        entry.getValue(), selected, form, selection.portfolioSpec, selection.confidenceGate);
                FactorLayerValidationResultVO.TechnicalChallengerSegmentVO segment = segment(
                        "WALK_FORWARD_HORIZON", "T+" + entry.getKey(), "T+" + entry.getKey() + "日",
                        entry.getKey(), metrics, Math.max(10, validationDays * 3 / 5), selection.portfolioSpec,
                        selection.confidenceGate);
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
        if (holdout != null && holdout.getSelectedCandidateCode() != null) {
            PortfolioSpec selectedPortfolio = new PortfolioSpec(
                    value(holdout.getSelectedTopKCount()), value(holdout.getSelectedTopKIndustryCap()));
            ConfidenceGate selectedGate = new ConfidenceGate(
                    holdout.getSelectedConfidenceGateCode(), holdout.getSelectedConfidenceGateName(),
                    value(holdout.getSelectedConfidenceRetainedDatePct()),
                    holdout.getSelectedConfidenceThreshold(), 0, 0,
                    value(holdout.getSelectedConfidenceRetainedDatePct()));
            Map<Integer, List<Observation>> holdoutSources = partition.holdoutDates.isEmpty()
                    ? Collections.emptyMap() : between(sources, partition.holdoutDates.get(0),
                    last(partition.holdoutDates));
            result.setFixedHoldoutComparison(compareChampionAndChallenger(
                    holdoutSources, primaryHoldingDays, holdout.getSelectedCandidateCode(),
                    selectedPortfolio, selectedGate, form));
        }
        result.setCompletedWindowCount(ranges.size());
        result.setQualifiedWindowCount(qualified);
        if (holdout != null) {
            result.setSelectedCandidateCode(holdout.getSelectedCandidateCode());
            result.setSelectedCandidateName(holdout.getSelectedCandidateName());
            result.setSelectedTopKCount(holdout.getSelectedTopKCount());
            result.setSelectedTopKIndustryCap(holdout.getSelectedTopKIndustryCap());
            result.setSelectedConfidenceGateCode(holdout.getSelectedConfidenceGateCode());
            result.setSelectedConfidenceGateName(holdout.getSelectedConfidenceGateName());
            result.setSelectedConfidenceThreshold(holdout.getSelectedConfidenceThreshold());
            result.setSelectedConfidenceRetainedDatePct(holdout.getSelectedConfidenceRetainedDatePct());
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

    private FactorLayerValidationResultVO.TechnicalChallengerPartitionAuditVO partitionAudit(
            Partition partition, List<Range> ranges, int trainingDays, int embargoDays, int validationDays) {
        FactorLayerValidationResultVO.TechnicalChallengerPartitionAuditVO result =
                new FactorLayerValidationResultVO.TechnicalChallengerPartitionAuditVO();
        result.setProtocolVersion("TECHNICAL_CHALLENGER_PARTITION_V1");
        result.setDevelopmentTradingDays(partition.developmentDates.size());
        result.setRollingWindowCount(ranges.size());
        result.setTrainingTradingDays(trainingDays);
        result.setEmbargoTradingDays(embargoDays);
        result.setValidationTradingDays(validationDays);
        result.setFinalEmbargoTradingDays(partition.embargoDates.size());
        result.setFixedHoldoutTradingDays(partition.holdoutDates.size());
        if (!partition.developmentDates.isEmpty()) {
            result.setDevelopmentStartDate(partition.developmentDates.get(0));
            result.setDevelopmentEndDate(last(partition.developmentDates));
        }
        if (!partition.embargoDates.isEmpty()) {
            result.setFinalEmbargoStartDate(partition.embargoDates.get(0));
            result.setFinalEmbargoEndDate(last(partition.embargoDates));
        }
        if (!partition.holdoutDates.isEmpty()) {
            result.setFixedHoldoutStartDate(partition.holdoutDates.get(0));
            result.setFixedHoldoutEndDate(last(partition.holdoutDates));
        }
        boolean bound = !partition.developmentDates.isEmpty()
                && partition.embargoDates.size() >= embargoDays
                && partition.holdoutDates.size() >= FIXED_HOLDOUT_DAYS;
        result.setStatus(bound ? "BOUND" : "INSUFFICIENT_DATA");
        result.setHoldoutExcludedFromSelection(bound);
        result.setNote(bound
                ? "挑战者只在开发区选公式、Top-N、行业上限和置信门禁；逐窗样本外与最终126日留出区均不参与选型。"
                : "当前日期不足以同时绑定开发区、标签隔离带和126日固定留出区，禁止进入前向观察。");
        return result;
    }

    private FactorLayerValidationResultVO.ChampionChallengerComparisonVO compareChampionAndChallenger(
            Map<Integer, List<Observation>> sources, int primaryHoldingDays, String candidate,
            PortfolioSpec portfolioSpec, ConfidenceGate gate, FactorLayerValidationForm form) {
        FactorLayerValidationResultVO.ChampionChallengerComparisonVO result =
                new FactorLayerValidationResultVO.ChampionChallengerComparisonVO();
        result.setChampionName("生产六因子综合分");
        result.setChallengerName(QuantTechnicalChallengerSignalEngine.name(candidate));
        result.setTopKCount(portfolioSpec.topKCount);
        List<Observation> source = sources == null ? Collections.emptyList() : sources.get(primaryHoldingDays);
        if ((source == null || source.isEmpty()) && sources != null) {
            source = sources.values().stream().filter(item -> item != null && !item.isEmpty())
                    .findFirst().orElse(Collections.emptyList());
        }
        if (source == null || source.stream().noneMatch(item -> item != null && item.championScore != null)) {
            result.setComparableDateCount(0);
            result.setStatus("NO_CHAMPION_SCORE");
            result.setNote("旧批次未保存同日生产综合分，无法伪造冠军/挑战者排名对照；请重新运行当前协议验证。");
            return result;
        }
        Map<LocalDate, List<Observation>> byDate = filterByConfidence(source, candidate, portfolioSpec, gate)
                .stream().filter(item -> item.championScore != null && candidateScore(item, candidate) != null)
                .collect(Collectors.groupingBy(item -> item.scoreDate, TreeMap::new, Collectors.toList()));
        List<Double> overlaps = new ArrayList<>();
        List<Double> correlations = new ArrayList<>();
        List<Double> industryDistances = new ArrayList<>();
        List<Double> championIndustryCounts = new ArrayList<>();
        List<Double> challengerIndustryCounts = new ArrayList<>();
        for (List<Observation> day : byDate.values()) {
            if (day.size() < MIN_DAILY_SAMPLE) continue;
            List<Observation> championTop = pickDiversified(day, portfolioSpec, null);
            List<Observation> challengerTop = pickDiversified(day, portfolioSpec, candidate);
            if (championTop.isEmpty() || challengerTop.isEmpty()) continue;
            Set<Long> championIds = championTop.stream().map(item -> item.securityId)
                    .collect(Collectors.toSet());
            long overlap = challengerTop.stream().filter(item -> championIds.contains(item.securityId)).count();
            overlaps.add(overlap * 100D / Math.max(championTop.size(), challengerTop.size()));
            Double correlation = rankCorrelation(day, candidate);
            if (correlation != null) correlations.add(correlation);
            industryDistances.add(industryDistance(championTop, challengerTop));
            championIndustryCounts.add((double) uniqueIndustryCount(championTop));
            challengerIndustryCounts.add((double) uniqueIndustryCount(challengerTop));
        }
        result.setComparableDateCount(overlaps.size());
        if (overlaps.isEmpty()) {
            result.setStatus("INSUFFICIENT_DATA");
            result.setNote("固定留出区没有足够的同日同池排名，暂不形成冠军/挑战者对照结论。");
            return result;
        }
        result.setAverageTopKOverlapPct(decimal(average(overlaps), 2));
        result.setAverageRankCorrelation(decimal(average(correlations), 4));
        result.setAverageIndustryDistributionDistancePct(decimal(average(industryDistances), 2));
        result.setAverageChampionIndustryCount(decimal(average(championIndustryCounts), 2));
        result.setAverageChallengerIndustryCount(decimal(average(challengerIndustryCounts), 2));
        if (sources != null) {
            BigDecimal cost = form == null || form.getRoundTripCostRate() == null
                    ? BigDecimal.ZERO : form.getRoundTripCostRate();
            int layerCount = form == null || form.getLayerCount() == null ? 5 : form.getLayerCount();
            for (Map.Entry<Integer, List<Observation>> entry : new TreeMap<>(sources).entrySet()) {
                result.getHorizonResults().add(compareHorizon(entry.getKey(), entry.getValue(), candidate,
                        portfolioSpec, gate, layerCount, cost));
            }
        }
        result.setStatus("AVAILABLE");
        result.setNote("只比较固定留出区同日同股票池、同一冻结门禁和组合约束；多周期净收益已扣往返成本，"
                + "回撤按持有周期非重叠路径计算。对照结果只作研究证据，不触发自动启用。");
        return result;
    }

    private FactorLayerValidationResultVO.ChampionChallengerHorizonComparisonVO compareHorizon(
            int holdingDays, List<Observation> source, String candidate, PortfolioSpec portfolioSpec,
            ConfidenceGate gate, int layerCount, BigDecimal cost) {
        FactorLayerValidationResultVO.ChampionChallengerHorizonComparisonVO result =
                new FactorLayerValidationResultVO.ChampionChallengerHorizonComparisonVO();
        result.setHoldingDays(holdingDays);
        List<Observation> comparable = filterByConfidence(source, candidate, portfolioSpec, gate).stream()
                .filter(item -> item != null && item.championScore != null
                        && candidateScore(item, candidate) != null && item.relativeReturn != null)
                .collect(Collectors.toList());
        PortfolioComparisonMetrics champion = comparisonMetrics(
                comparable, null, portfolioSpec, layerCount, cost, holdingDays);
        PortfolioComparisonMetrics challenger = comparisonMetrics(
                comparable, candidate, portfolioSpec, layerCount, cost, holdingDays);
        int comparableDates = Math.min(champion.validDateCount, challenger.validDateCount);
        result.setComparableDateCount(comparableDates);
        if (comparableDates == 0) {
            result.setStatus("INSUFFICIENT_DATA");
            return result;
        }
        result.setChampionNetTopKReturnPct(champion.netTopKReturnPct);
        result.setChallengerNetTopKReturnPct(challenger.netTopKReturnPct);
        result.setNetTopKReturnDifferencePct(champion.netTopKReturnPct == null
                || challenger.netTopKReturnPct == null ? null
                : challenger.netTopKReturnPct.subtract(champion.netTopKReturnPct)
                .setScale(2, java.math.RoundingMode.HALF_UP));
        result.setChampionTurnoverPct(champion.turnoverPct);
        result.setChallengerTurnoverPct(challenger.turnoverPct);
        result.setChampionMaxDrawdownPct(champion.maxDrawdownPct);
        result.setChallengerMaxDrawdownPct(challenger.maxDrawdownPct);
        result.setChampionIndustryConcentrationPct(champion.industryConcentrationPct);
        result.setChallengerIndustryConcentrationPct(challenger.industryConcentrationPct);
        result.setStatus("AVAILABLE");
        return result;
    }

    private PortfolioComparisonMetrics comparisonMetrics(
            List<Observation> source, String candidate, PortfolioSpec portfolioSpec,
            int layerCount, BigDecimal cost, int holdingDays) {
        List<QuantCrossSectionValidationEngine.Point> points = source.stream()
                .map(item -> new QuantCrossSectionValidationEngine.Point(
                        item.scoreDate, item.securityId, item.industryName,
                        item.industryDiversificationEnabled,
                        candidate == null ? item.championScore : candidateScore(item, candidate),
                        item.rawReturn, item.relativeReturn, item.industryExcessReturn,
                        item.benchmarkExcessReturn))
                .collect(Collectors.toList());
        FactorLayerValidationResultVO.FactorLayerItemVO evaluated = crossSectionEngine.evaluate(
                candidate == null ? "CHAMPION" : candidate,
                candidate == null ? "生产六因子综合分" : QuantTechnicalChallengerSignalEngine.name(candidate),
                points, layerCount, MIN_DAILY_SAMPLE, cost,
                portfolioSpec.topKCount, portfolioSpec.industryCap);
        Map<LocalDate, List<Observation>> byDate = source.stream()
                .collect(Collectors.groupingBy(item -> item.scoreDate, TreeMap::new, Collectors.toList()));
        List<BigDecimal> orderedReturns = new ArrayList<>();
        BigDecimal concentrationTotal = BigDecimal.ZERO;
        int concentrationDays = 0;
        for (List<Observation> day : byDate.values()) {
            if (day.size() < MIN_DAILY_SAMPLE) continue;
            List<Observation> top = pickDiversified(day, portfolioSpec, candidate);
            BigDecimal dailyReturn = averageRelativeReturn(top);
            if (dailyReturn != null) orderedReturns.add(dailyReturn);
            concentrationTotal = concentrationTotal.add(maxIndustryShare(top));
            concentrationDays++;
        }
        PortfolioComparisonMetrics result = new PortfolioComparisonMetrics();
        result.validDateCount = evaluated.getTopKValidDateCount() == null
                ? 0 : evaluated.getTopKValidDateCount();
        result.netTopKReturnPct = evaluated.getTopKNetReturnPct();
        result.turnoverPct = evaluated.getTopKTurnoverPct();
        result.maxDrawdownPct = nonOverlappingMaxDrawdown(orderedReturns, holdingDays, cost);
        result.industryConcentrationPct = concentrationDays == 0 ? null
                : concentrationTotal.divide(BigDecimal.valueOf(concentrationDays), 2,
                java.math.RoundingMode.HALF_UP);
        return result;
    }

    private BigDecimal averageRelativeReturn(List<Observation> source) {
        BigDecimal total = BigDecimal.ZERO;
        int count = 0;
        for (Observation item : source) {
            if (item.relativeReturn == null) continue;
            total = total.add(item.relativeReturn);
            count++;
        }
        return count == 0 ? null : total.divide(BigDecimal.valueOf(count), 10,
                java.math.RoundingMode.HALF_UP);
    }

    private BigDecimal maxIndustryShare(List<Observation> source) {
        if (source == null || source.isEmpty()) return BigDecimal.ZERO.setScale(2);
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Observation item : source) {
            String industry = item.industryName == null || item.industryName.trim().isEmpty()
                    ? "行业待补齐" : item.industryName;
            counts.put(industry, counts.getOrDefault(industry, 0) + 1);
        }
        int maximum = counts.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        return BigDecimal.valueOf(maximum * 100D / source.size())
                .setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private BigDecimal nonOverlappingMaxDrawdown(List<BigDecimal> orderedReturns, int holdingDays,
                                                  BigDecimal roundTripCostRate) {
        if (orderedReturns == null || orderedReturns.isEmpty()) return BigDecimal.ZERO.setScale(2);
        int step = Math.max(1, holdingDays);
        BigDecimal worst = BigDecimal.ZERO;
        BigDecimal cost = roundTripCostRate == null ? BigDecimal.ZERO : roundTripCostRate;
        for (int offset = 0; offset < Math.min(step, orderedReturns.size()); offset++) {
            BigDecimal equity = BigDecimal.ONE;
            BigDecimal peak = BigDecimal.ONE;
            for (int index = offset; index < orderedReturns.size(); index += step) {
                equity = equity.multiply(BigDecimal.ONE.add(orderedReturns.get(index).subtract(cost)));
                if (equity.compareTo(peak) > 0) peak = equity;
                if (peak.signum() <= 0) continue;
                BigDecimal drawdown = equity.divide(peak, 10, java.math.RoundingMode.HALF_UP)
                        .subtract(BigDecimal.ONE).multiply(BigDecimal.valueOf(100));
                if (drawdown.compareTo(worst) < 0) worst = drawdown;
            }
        }
        return worst.setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private List<Observation> pickDiversified(List<Observation> source, PortfolioSpec spec, String candidate) {
        List<Observation> sorted = source.stream()
                .filter(item -> candidate == null ? item.championScore != null : candidateScore(item, candidate) != null)
                .sorted(Comparator.comparingInt((Observation item) -> candidate == null
                        ? item.championScore : candidateScore(item, candidate)).reversed()
                        .thenComparing(item -> item.securityId == null ? Long.MAX_VALUE : item.securityId))
                .collect(Collectors.toList());
        int limit = Math.min(spec.topKCount, sorted.size());
        List<Observation> selected = new ArrayList<>();
        Set<Long> selectedIds = new HashSet<>();
        Map<String, Integer> industries = new LinkedHashMap<>();
        for (Observation item : sorted) {
            if (selected.size() >= limit) break;
            String industry = item.industryName == null ? "行业待补齐" : item.industryName;
            if (item.industryDiversificationEnabled
                    && industries.getOrDefault(industry, 0) >= spec.industryCap) continue;
            selected.add(item);
            selectedIds.add(item.securityId);
            if (item.industryDiversificationEnabled) {
                industries.put(industry, industries.getOrDefault(industry, 0) + 1);
            }
        }
        for (Observation item : sorted) {
            if (selected.size() >= limit) break;
            if (selectedIds.add(item.securityId)) selected.add(item);
        }
        return selected;
    }

    private Double rankCorrelation(List<Observation> source, String candidate) {
        if (source.size() < 3) return null;
        double[] championRanks = tiedRanks(source, null);
        double[] challengerRanks = tiedRanks(source, candidate);
        double championMean = Arrays.stream(championRanks).average().orElse(Double.NaN);
        double challengerMean = Arrays.stream(challengerRanks).average().orElse(Double.NaN);
        double covariance = 0D;
        double championVariance = 0D;
        double challengerVariance = 0D;
        for (int index = 0; index < source.size(); index++) {
            double championDelta = championRanks[index] - championMean;
            double challengerDelta = challengerRanks[index] - challengerMean;
            covariance += championDelta * challengerDelta;
            championVariance += championDelta * championDelta;
            challengerVariance += challengerDelta * challengerDelta;
        }
        double denominator = Math.sqrt(championVariance * challengerVariance);
        return denominator == 0D ? null : covariance / denominator;
    }

    private double[] tiedRanks(List<Observation> source, String candidate) {
        List<Integer> indexes = new ArrayList<>();
        for (int index = 0; index < source.size(); index++) indexes.add(index);
        indexes.sort(Comparator.comparingInt(index -> candidate == null
                ? source.get(index).championScore : candidateScore(source.get(index), candidate)));
        double[] ranks = new double[source.size()];
        int cursor = 0;
        while (cursor < indexes.size()) {
            int end = cursor + 1;
            int score = candidate == null ? source.get(indexes.get(cursor)).championScore
                    : candidateScore(source.get(indexes.get(cursor)), candidate);
            while (end < indexes.size()) {
                int next = candidate == null ? source.get(indexes.get(end)).championScore
                        : candidateScore(source.get(indexes.get(end)), candidate);
                if (next != score) break;
                end++;
            }
            double rank = (cursor + end - 1) / 2D;
            for (int index = cursor; index < end; index++) ranks[indexes.get(index)] = rank;
            cursor = end;
        }
        return ranks;
    }

    private double industryDistance(List<Observation> champion, List<Observation> challenger) {
        Map<String, Long> championCounts = champion.stream().collect(Collectors.groupingBy(
                item -> item.industryName == null ? "行业待补齐" : item.industryName,
                LinkedHashMap::new, Collectors.counting()));
        Map<String, Long> challengerCounts = challenger.stream().collect(Collectors.groupingBy(
                item -> item.industryName == null ? "行业待补齐" : item.industryName,
                LinkedHashMap::new, Collectors.counting()));
        Set<String> industries = new HashSet<>(championCounts.keySet());
        industries.addAll(challengerCounts.keySet());
        double distance = 0D;
        for (String industry : industries) {
            double championWeight = championCounts.getOrDefault(industry, 0L) * 1D / champion.size();
            double challengerWeight = challengerCounts.getOrDefault(industry, 0L) * 1D / challenger.size();
            distance += Math.abs(championWeight - challengerWeight);
        }
        return distance * 50D;
    }

    private int uniqueIndustryCount(List<Observation> source) {
        return (int) source.stream().map(item -> item.industryName == null ? "行业待补齐" : item.industryName)
                .distinct().count();
    }

    private BigDecimal decimal(double value, int scale) {
        return Double.isNaN(value) || Double.isInfinite(value) ? null
                : BigDecimal.valueOf(value).setScale(scale, java.math.RoundingMode.HALF_UP);
    }

    private double average(List<Double> values) {
        return values == null || values.isEmpty() ? Double.NaN
                : values.stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN);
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
        CandidateSelection selection = select(development, form, 60, true);
        String selected = selection.code;
        result.setSelectedCandidateCode(selected);
        result.setSelectedCandidateName(QuantTechnicalChallengerSignalEngine.name(selected));
        result.setSelectedTopKCount(selection.portfolioSpec.topKCount);
        result.setSelectedTopKIndustryCap(selection.portfolioSpec.industryCap);
        copyConfidenceGate(selection.confidenceGate, result);
        result.setDevelopmentQualifiedCandidateCount(selection.fullyQualifiedCandidateCount);
        result.setSelectedDevelopmentQualifiedHorizonCount(selection.qualifiedHorizonCount);
        result.setSelectedDevelopmentQualified(selection.fullyQualified);
        result.setSelectedDevelopmentStabilitySliceCount(selection.stability.sliceCount);
        result.setSelectedDevelopmentQualifiedStabilitySliceCount(selection.stability.qualifiedSliceCount);
        result.setSelectedDevelopmentStabilityQualifiedHorizonCount(selection.stability.qualifiedHorizonCount);
        result.setSelectedDevelopmentStabilityTotalHorizonCount(selection.stability.totalHorizonCount);
        result.setSelectedDevelopmentStabilityQualified(selection.stability.qualified);
        result.getDevelopmentCandidateAudits().addAll(selection.candidateAudits);
        result.getConfidenceGateAudits().addAll(selection.confidenceGateAudits);
        boolean allHorizons = selection.fullyQualified;
        for (Map.Entry<Integer, FactorLayerValidationResultVO.FactorLayerItemVO> entry
                : selection.metricsByHorizon.entrySet()) {
            List<String> developmentFailures = new ArrayList<>();
            qualify(entry.getValue(), minimumForGate(60, selection.confidenceGate), developmentFailures);
            for (String failure : developmentFailures) {
                result.getFailureReasons().add("开发区T+" + entry.getKey() + "：" + failure);
            }
            if (!developmentFailures.isEmpty()) allHorizons = false;
        }
        if (!selection.stability.qualified) {
            result.getFailureReasons().add("开发区3段稳定性仅"
                    + selection.stability.qualifiedSliceCount + "/" + selection.stability.sliceCount
                    + "段、" + selection.stability.qualifiedHorizonCount + "/"
                    + selection.stability.totalHorizonCount + "个子周期通过");
        }
        for (Map.Entry<Integer, List<Observation>> entry : sources.entrySet()) {
            List<Observation> values = between(entry.getValue(), partition.holdoutDates.get(0),
                    last(partition.holdoutDates));
            FactorLayerValidationResultVO.FactorLayerItemVO metrics = metrics(
                    values, selected, form, selection.portfolioSpec, selection.confidenceGate);
            FactorLayerValidationResultVO.TechnicalChallengerSegmentVO segment = segment(
                    "HORIZON", "T+" + entry.getKey(), "T+" + entry.getKey() + "日", entry.getKey(), metrics,
                    Math.max(60, FIXED_HOLDOUT_DAYS * 3 / 5), selection.portfolioSpec,
                    selection.confidenceGate);
            result.getHorizonResults().add(segment);
            if (!Boolean.TRUE.equals(segment.getQualified())) allHorizons = false;
        }
        List<Observation> holdoutPrimary = between(primary, partition.holdoutDates.get(0),
                last(partition.holdoutDates));
        for (String regime : Arrays.asList("BULL", "SIDEWAYS", "BEAR")) {
            List<Observation> regimeValues = holdoutPrimary.stream()
                    .filter(item -> regime.equals(item.marketRegime)).collect(Collectors.toList());
            FactorLayerValidationResultVO.FactorLayerItemVO metrics = metrics(
                    regimeValues, selected, form, selection.portfolioSpec, selection.confidenceGate);
            result.getMarketRegimeResults().add(segment("MARKET_REGIME", regime, regimeName(regime),
                    primaryHoldingDays, metrics, 20, selection.portfolioSpec, selection.confidenceGate));
        }
        result.setQualified(allHorizons && !result.getHorizonResults().isEmpty());
        result.setStatus(Boolean.TRUE.equals(result.getQualified()) ? "PASSED" : "FAILED");
        if (!Boolean.TRUE.equals(result.getQualified())) {
            result.getFailureReasons().add("固定留出5/10/20日中至少一个周期未同时满足净高低差、Top-N净收益、RankIC和换手门槛");
        }
        return result;
    }

    private FactorLayerValidationResultVO.TechnicalChallengerSegmentVO segment(
            String type, String code, String name, Integer holdingDays,
            FactorLayerValidationResultVO.FactorLayerItemVO metrics, int minimumDates,
            PortfolioSpec portfolioSpec, ConfidenceGate confidenceGate) {
        FactorLayerValidationResultVO.TechnicalChallengerSegmentVO result =
                new FactorLayerValidationResultVO.TechnicalChallengerSegmentVO();
        result.setDimensionType(type);
        result.setDimensionCode(code);
        result.setDimensionName(name);
        result.setHoldingDays(holdingDays);
        result.setTopKCount(portfolioSpec.topKCount);
        result.setTopKIndustryCap(portfolioSpec.industryCap);
        result.setValidDateCount(metrics == null ? 0 : metrics.getValidDateCount());
        result.setNetSpreadPct(metrics == null ? null : metrics.getNetSpreadPct());
        result.setNetTopKReturnPct(metrics == null ? null : metrics.getTopKNetReturnPct());
        result.setRankIc(metrics == null ? null : metrics.getRankIcMean());
        result.setTurnoverPct(metrics == null ? null : metrics.getTopKTurnoverPct());
        qualify(metrics, minimumForGate(minimumDates, confidenceGate), result.getFailureReasons());
        result.setQualified(result.getFailureReasons().isEmpty());
        return result;
    }

    private CandidateSelection select(Map<Integer, List<Observation>> training, FactorLayerValidationForm form,
                                      int minimumDates, boolean includeHorizonAudit) {
        CandidateSelection best = null;
        int fullyQualifiedCandidateCount = 0;
        List<FactorLayerValidationResultVO.TechnicalChallengerCandidateAuditVO> candidateAudits = new ArrayList<>();
        for (String code : CANDIDATES) {
            for (PortfolioSpec portfolioSpec : PORTFOLIO_SPECS) {
                Map<Integer, FactorLayerValidationResultVO.FactorLayerItemVO> candidateMetrics = new TreeMap<>();
                BigDecimal robustObjective = null;
                int qualifiedHorizonCount = 0;
                for (Map.Entry<Integer, List<Observation>> entry : training.entrySet()) {
                    FactorLayerValidationResultVO.FactorLayerItemVO horizonMetrics = metrics(
                            entry.getValue(), code, form, portfolioSpec);
                    candidateMetrics.put(entry.getKey(), horizonMetrics);
                    List<String> failures = new ArrayList<>();
                    qualify(horizonMetrics, minimumDates, failures);
                    if (failures.isEmpty()) qualifiedHorizonCount++;
                    BigDecimal horizonObjective = objective(horizonMetrics);
                    robustObjective = robustObjective == null || horizonObjective.compareTo(robustObjective) < 0
                            ? horizonObjective : robustObjective;
                }
                boolean fullRangeQualified = !training.isEmpty() && qualifiedHorizonCount == training.size();
                ConfidenceGate allDatesGate = ConfidenceGate.allDates();
                TrainingStability stability = trainingStability(
                        training, code, form, portfolioSpec, allDatesGate);
                boolean fullyQualified = fullRangeQualified && stability.qualified;
                if (fullyQualified) fullyQualifiedCandidateCount++;
                FactorLayerValidationResultVO.TechnicalChallengerCandidateAuditVO audit =
                        new FactorLayerValidationResultVO.TechnicalChallengerCandidateAuditVO();
                audit.setCandidateCode(code);
                audit.setCandidateName(QuantTechnicalChallengerSignalEngine.name(code));
                audit.setTopKCount(portfolioSpec.topKCount);
                audit.setTopKIndustryCap(portfolioSpec.industryCap);
                audit.setQualifiedHorizonCount(qualifiedHorizonCount);
                audit.setFullRangeQualified(fullRangeQualified);
                audit.setStabilitySliceCount(stability.sliceCount);
                audit.setQualifiedStabilitySliceCount(stability.qualifiedSliceCount);
                audit.setStabilityQualifiedHorizonCount(stability.qualifiedHorizonCount);
                audit.setStabilityTotalHorizonCount(stability.totalHorizonCount);
                audit.setStabilityQualified(stability.qualified);
                audit.setStabilityRobustObjective(stability.robustObjective);
                audit.setFullyQualified(fullyQualified);
                audit.setRobustObjective(robustObjective == null ? null
                        : robustObjective.setScale(4, java.math.RoundingMode.HALF_UP));
                if (includeHorizonAudit) {
                    for (Map.Entry<Integer, FactorLayerValidationResultVO.FactorLayerItemVO> entry
                            : candidateMetrics.entrySet()) {
                        audit.getHorizonResults().add(segment(
                                "TRAINING_HORIZON", "T+" + entry.getKey(), "T+" + entry.getKey() + "日",
                                entry.getKey(), entry.getValue(), minimumDates, portfolioSpec, allDatesGate));
                    }
                    audit.getStabilitySlices().addAll(stability.slices);
                }
                candidateAudits.add(audit);
                CandidateSelection candidate = new CandidateSelection(code, portfolioSpec, allDatesGate,
                        candidateMetrics,
                        robustObjective == null ? new BigDecimal("-999999") : robustObjective,
                        qualifiedHorizonCount, fullyQualified, 0, Collections.emptyList(),
                        Collections.emptyList(), stability);
                if (best == null || better(candidate, best)) best = candidate;
            }
        }
        if (best == null) {
            return new CandidateSelection(CANDIDATES.get(0), PORTFOLIO_SPECS.get(0),
                    ConfidenceGate.allDates(), Collections.emptyMap(), new BigDecimal("-999999"),
                    0, false, 0, candidateAudits, Collections.emptyList(), TrainingStability.empty());
        }
        ConfidenceGateSelection gated = selectConfidenceGate(
                training, best.code, best.portfolioSpec, form, minimumDates, includeHorizonAudit);
        return new CandidateSelection(best.code, best.portfolioSpec, gated.gate, gated.metricsByHorizon,
                gated.objective, gated.qualifiedHorizonCount, gated.fullyQualified,
                fullyQualifiedCandidateCount, candidateAudits, gated.audits, gated.stability);
    }

    private ConfidenceGateSelection selectConfidenceGate(
            Map<Integer, List<Observation>> training, String candidate, PortfolioSpec portfolioSpec,
            FactorLayerValidationForm form, int minimumDates, boolean includeDetails) {
        List<Observation> primary = training.values().stream()
                .filter(values -> values != null && !values.isEmpty())
                .max(java.util.Comparator.comparingInt(List::size)).orElse(Collections.emptyList());
        List<DailyConfidence> confidenceValues = dailyConfidences(primary, candidate, portfolioSpec);
        ConfidenceGateSelection best = null;
        List<FactorLayerValidationResultVO.TechnicalChallengerConfidenceGateAuditVO> audits = new ArrayList<>();
        for (ConfidenceGateTemplate template : CONFIDENCE_GATE_TEMPLATES) {
            ConfidenceGate gate = buildConfidenceGate(template, confidenceValues);
            Map<Integer, FactorLayerValidationResultVO.FactorLayerItemVO> metricsByHorizon = new TreeMap<>();
            BigDecimal robustObjective = null;
            int qualifiedHorizons = 0;
            int requiredDates = minimumForGate(minimumDates, gate);
            for (Map.Entry<Integer, List<Observation>> entry : training.entrySet()) {
                FactorLayerValidationResultVO.FactorLayerItemVO metrics = metrics(
                        entry.getValue(), candidate, form, portfolioSpec, gate);
                metricsByHorizon.put(entry.getKey(), metrics);
                List<String> failures = new ArrayList<>();
                qualify(metrics, requiredDates, failures);
                if (failures.isEmpty()) qualifiedHorizons++;
                BigDecimal horizonObjective = objective(metrics);
                robustObjective = robustObjective == null || horizonObjective.compareTo(robustObjective) < 0
                        ? horizonObjective : robustObjective;
            }
            boolean fullRangeQualified = !training.isEmpty() && qualifiedHorizons == training.size();
            TrainingStability stability = trainingStability(
                    training, candidate, form, portfolioSpec, gate);
            boolean fullyQualified = fullRangeQualified && stability.qualified;
            BigDecimal safeObjective = robustObjective == null ? new BigDecimal("-999999") : robustObjective;
            FactorLayerValidationResultVO.TechnicalChallengerConfidenceGateAuditVO audit =
                    new FactorLayerValidationResultVO.TechnicalChallengerConfidenceGateAuditVO();
            audit.setGateCode(gate.code);
            audit.setGateName(gate.name);
            audit.setTargetRetainedDatePct(gate.targetRetainedDatePct);
            audit.setConfidenceThreshold(gate.threshold);
            audit.setAvailableDateCount(gate.availableDateCount);
            audit.setRetainedDateCount(gate.retainedDateCount);
            audit.setRetainedDatePct(gate.retainedDatePct);
            audit.setQualifiedHorizonCount(qualifiedHorizons);
            audit.setFullRangeQualified(fullRangeQualified);
            audit.setQualifiedStabilitySliceCount(stability.qualifiedSliceCount);
            audit.setStabilityQualifiedHorizonCount(stability.qualifiedHorizonCount);
            audit.setStabilityTotalHorizonCount(stability.totalHorizonCount);
            audit.setStabilityQualified(stability.qualified);
            audit.setStabilityRobustObjective(stability.robustObjective);
            audit.setRobustObjective(safeObjective.setScale(4, java.math.RoundingMode.HALF_UP));
            audit.setFullyQualified(fullyQualified);
            if (includeDetails) {
                for (Map.Entry<Integer, FactorLayerValidationResultVO.FactorLayerItemVO> entry
                        : metricsByHorizon.entrySet()) {
                    audit.getHorizonResults().add(segment(
                            "CONFIDENCE_GATE_HORIZON", "T+" + entry.getKey(), "T+" + entry.getKey() + "日",
                            entry.getKey(), entry.getValue(), minimumDates, portfolioSpec, gate));
                }
                audit.getStabilitySlices().addAll(stability.slices);
            }
            audits.add(audit);
            ConfidenceGateSelection current = new ConfidenceGateSelection(
                    gate, metricsByHorizon, safeObjective, qualifiedHorizons, fullyQualified,
                    stability, Collections.emptyList());
            if (best == null || betterGate(current, best)) best = current;
        }
        if (best == null) {
            return new ConfidenceGateSelection(ConfidenceGate.allDates(), Collections.emptyMap(),
                    new BigDecimal("-999999"), 0, false, TrainingStability.empty(), audits);
        }
        return new ConfidenceGateSelection(best.gate, best.metricsByHorizon, best.objective,
                best.qualifiedHorizonCount, best.fullyQualified, best.stability, audits);
    }

    private boolean betterGate(ConfidenceGateSelection candidate, ConfidenceGateSelection current) {
        if (candidate.fullyQualified != current.fullyQualified) return candidate.fullyQualified;
        if (candidate.stability.qualifiedHorizonCount != current.stability.qualifiedHorizonCount) {
            return candidate.stability.qualifiedHorizonCount > current.stability.qualifiedHorizonCount;
        }
        if (candidate.qualifiedHorizonCount != current.qualifiedHorizonCount) {
            return candidate.qualifiedHorizonCount > current.qualifiedHorizonCount;
        }
        int stabilityComparison = candidate.stability.robustObjective
                .compareTo(current.stability.robustObjective);
        if (stabilityComparison != 0) return stabilityComparison > 0;
        int objectiveComparison = candidate.objective.compareTo(current.objective);
        if (objectiveComparison != 0) return objectiveComparison > 0;
        return candidate.gate.targetRetainedDatePct.compareTo(current.gate.targetRetainedDatePct) > 0;
    }

    private boolean better(CandidateSelection candidate, CandidateSelection current) {
        if (candidate.fullyQualified != current.fullyQualified) return candidate.fullyQualified;
        if (candidate.stability.qualifiedHorizonCount != current.stability.qualifiedHorizonCount) {
            return candidate.stability.qualifiedHorizonCount > current.stability.qualifiedHorizonCount;
        }
        if (candidate.qualifiedHorizonCount != current.qualifiedHorizonCount) {
            return candidate.qualifiedHorizonCount > current.qualifiedHorizonCount;
        }
        int stabilityObjectiveComparison = candidate.stability.robustObjective
                .compareTo(current.stability.robustObjective);
        if (stabilityObjectiveComparison != 0) return stabilityObjectiveComparison > 0;
        int objectiveComparison = candidate.objective.compareTo(current.objective);
        if (objectiveComparison != 0) return objectiveComparison > 0;
        return candidate.portfolioSpec.topKCount < current.portfolioSpec.topKCount;
    }

    private TrainingStability trainingStability(Map<Integer, List<Observation>> training, String candidate,
                                                FactorLayerValidationForm form, PortfolioSpec portfolioSpec,
                                                ConfidenceGate confidenceGate) {
        List<Observation> primary = training.values().stream()
                .filter(values -> values != null && !values.isEmpty()).findFirst().orElse(Collections.emptyList());
        List<LocalDate> trainingDates = dates(primary);
        if (trainingDates.size() < TRAINING_STABILITY_SLICES * 20 || training.isEmpty()) {
            return TrainingStability.empty();
        }
        int qualifiedSlices = 0;
        int qualifiedHorizons = 0;
        BigDecimal robustObjective = null;
        List<FactorLayerValidationResultVO.TechnicalChallengerStabilitySliceVO> slices = new ArrayList<>();
        for (int slice = 0; slice < TRAINING_STABILITY_SLICES; slice++) {
            int startIndex = slice * trainingDates.size() / TRAINING_STABILITY_SLICES;
            int endExclusive = (slice + 1) * trainingDates.size() / TRAINING_STABILITY_SLICES;
            LocalDate start = trainingDates.get(startIndex);
            LocalDate end = trainingDates.get(endExclusive - 1);
            int minimumDates = Math.max(20, (endExclusive - startIndex) * 3 / 5);
            boolean sliceQualified = true;
            int sliceQualifiedHorizons = 0;
            BigDecimal sliceRobustObjective = null;
            FactorLayerValidationResultVO.TechnicalChallengerStabilitySliceVO sliceResult =
                    new FactorLayerValidationResultVO.TechnicalChallengerStabilitySliceVO();
            sliceResult.setSequenceNo(slice + 1);
            sliceResult.setStartDate(start);
            sliceResult.setEndDate(end);
            for (Map.Entry<Integer, List<Observation>> entry : training.entrySet()) {
                FactorLayerValidationResultVO.FactorLayerItemVO sliceMetrics =
                        metrics(between(entry.getValue(), start, end), candidate, form,
                                portfolioSpec, confidenceGate);
                FactorLayerValidationResultVO.TechnicalChallengerSegmentVO sliceHorizon = segment(
                        "TRAINING_STABILITY_HORIZON", "S" + (slice + 1) + "_T+" + entry.getKey(),
                        "第" + (slice + 1) + "段 T+" + entry.getKey() + "日", entry.getKey(),
                        sliceMetrics, minimumDates, portfolioSpec, confidenceGate);
                sliceResult.getHorizonResults().add(sliceHorizon);
                if (Boolean.TRUE.equals(sliceHorizon.getQualified())) {
                    qualifiedHorizons++;
                    sliceQualifiedHorizons++;
                } else {
                    sliceQualified = false;
                }
                BigDecimal sliceObjective = objective(sliceMetrics);
                robustObjective = robustObjective == null || sliceObjective.compareTo(robustObjective) < 0
                        ? sliceObjective : robustObjective;
                sliceRobustObjective = sliceRobustObjective == null
                        || sliceObjective.compareTo(sliceRobustObjective) < 0
                        ? sliceObjective : sliceRobustObjective;
            }
            if (sliceQualified) qualifiedSlices++;
            sliceResult.setQualifiedHorizonCount(sliceQualifiedHorizons);
            sliceResult.setTotalHorizonCount(training.size());
            sliceResult.setQualified(sliceQualified);
            sliceResult.setRobustObjective(sliceRobustObjective == null ? new BigDecimal("-999999")
                    : sliceRobustObjective.setScale(4, java.math.RoundingMode.HALF_UP));
            slices.add(sliceResult);
        }
        int totalHorizons = TRAINING_STABILITY_SLICES * training.size();
        boolean qualified = qualifiedSlices == TRAINING_STABILITY_SLICES
                && qualifiedHorizons == totalHorizons;
        return new TrainingStability(TRAINING_STABILITY_SLICES, qualifiedSlices,
                qualifiedHorizons, totalHorizons, qualified,
                robustObjective == null ? new BigDecimal("-999999")
                        : robustObjective.setScale(4, java.math.RoundingMode.HALF_UP), slices);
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
            List<Observation> source, String candidate, FactorLayerValidationForm form,
            PortfolioSpec portfolioSpec) {
        return metrics(source, candidate, form, portfolioSpec, ConfidenceGate.allDates());
    }

    private FactorLayerValidationResultVO.FactorLayerItemVO metrics(
            List<Observation> source, String candidate, FactorLayerValidationForm form,
            PortfolioSpec portfolioSpec, ConfidenceGate confidenceGate) {
        List<QuantCrossSectionValidationEngine.Point> points = new ArrayList<>();
        List<Observation> gated = filterByConfidence(source, candidate, portfolioSpec, confidenceGate);
        if (gated != null) {
            for (Observation item : gated) {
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
                points, layers, MIN_DAILY_SAMPLE, cost, portfolioSpec.topKCount, portfolioSpec.industryCap);
    }

    private List<Observation> filterByConfidence(List<Observation> source, String candidate,
                                                 PortfolioSpec portfolioSpec, ConfidenceGate gate) {
        if (source == null || source.isEmpty()) return Collections.emptyList();
        if (gate == null || gate.threshold == null) return source;
        TreeSet<LocalDate> retainedDates = dailyConfidences(source, candidate, portfolioSpec).stream()
                .filter(item -> item.value.compareTo(gate.threshold) >= 0)
                .map(item -> item.date).collect(Collectors.toCollection(TreeSet::new));
        if (retainedDates.isEmpty()) return Collections.emptyList();
        return source.stream().filter(item -> retainedDates.contains(item.scoreDate)).collect(Collectors.toList());
    }

    private List<DailyConfidence> dailyConfidences(List<Observation> source, String candidate,
                                                   PortfolioSpec portfolioSpec) {
        if (source == null || source.isEmpty()) return Collections.emptyList();
        Map<LocalDate, List<Integer>> scoresByDate = new TreeMap<>();
        for (Observation item : source) {
            if (item == null || item.scoreDate == null) continue;
            Integer score = candidateScore(item, candidate);
            if (score == null) continue;
            scoresByDate.computeIfAbsent(item.scoreDate, ignored -> new ArrayList<>()).add(score);
        }
        List<DailyConfidence> result = new ArrayList<>();
        for (Map.Entry<LocalDate, List<Integer>> entry : scoresByDate.entrySet()) {
            List<Integer> scores = entry.getValue();
            if (scores.size() < MIN_DAILY_SAMPLE) continue;
            Collections.sort(scores);
            int topCount = Math.min(portfolioSpec.topKCount, scores.size());
            double topMean = scores.subList(scores.size() - topCount, scores.size()).stream()
                    .mapToInt(Integer::intValue).average().orElse(0D);
            double median;
            int middle = scores.size() / 2;
            if (scores.size() % 2 == 0) {
                median = (scores.get(middle - 1) + scores.get(middle)) / 2D;
            } else {
                median = scores.get(middle);
            }
            result.add(new DailyConfidence(entry.getKey(), BigDecimal.valueOf(topMean - median)
                    .setScale(4, java.math.RoundingMode.HALF_UP)));
        }
        return result;
    }

    private ConfidenceGate buildConfidenceGate(ConfidenceGateTemplate template,
                                                List<DailyConfidence> confidenceValues) {
        int available = confidenceValues == null ? 0 : confidenceValues.size();
        if (available == 0) {
            BigDecimal threshold = template.targetRetainedDatePct.compareTo(new BigDecimal("100")) >= 0
                    ? null : new BigDecimal("999999");
            return new ConfidenceGate(template.code, template.name, template.targetRetainedDatePct,
                    threshold, 0, 0, BigDecimal.ZERO.setScale(2));
        }
        BigDecimal threshold = null;
        if (template.targetRetainedDatePct.compareTo(new BigDecimal("100")) < 0) {
            List<BigDecimal> sorted = confidenceValues.stream().map(item -> item.value)
                    .sorted().collect(Collectors.toList());
            BigDecimal excludedPct = new BigDecimal("100").subtract(template.targetRetainedDatePct);
            int thresholdIndex = excludedPct.multiply(BigDecimal.valueOf(available))
                    .divide(new BigDecimal("100"), 0, java.math.RoundingMode.FLOOR).intValue();
            threshold = sorted.get(Math.max(0, Math.min(sorted.size() - 1, thresholdIndex)));
        }
        final BigDecimal frozenThreshold = threshold;
        int retained = frozenThreshold == null ? available : (int) confidenceValues.stream()
                .filter(item -> item.value.compareTo(frozenThreshold) >= 0).count();
        BigDecimal retainedPct = BigDecimal.valueOf(retained).multiply(new BigDecimal("100"))
                .divide(BigDecimal.valueOf(available), 2, java.math.RoundingMode.HALF_UP);
        return new ConfidenceGate(template.code, template.name, template.targetRetainedDatePct,
                threshold, available, retained, retainedPct);
    }

    private int minimumForGate(int minimumDates, ConfidenceGate gate) {
        if (gate == null) return minimumDates;
        int scaled = BigDecimal.valueOf(minimumDates).multiply(gate.targetRetainedDatePct)
                .divide(new BigDecimal("100"), 0, java.math.RoundingMode.CEILING).intValue();
        return Math.max(Math.min(minimumDates, 20), scaled);
    }

    /**
     * Applies the causal market-state blend only to the research candidate. The
     * stored score remains the same-day quality consensus, so coverage auditing
     * and persistence never depend on a future label.
     */
    private Integer candidateScore(Observation item, String candidate) {
        if (item == null || item.challengerScores == null) return null;
        return candidateScore(item.challengerScores, item.marketRegime, candidate);
    }

    Integer candidateScore(Map<String, Integer> challengerScores, String marketRegime, String candidate) {
        if (challengerScores == null) return null;
        Integer score = challengerScores.get(candidate);
        if (score == null) return null;
        if (!QuantTechnicalChallengerSignalEngine.MARKET_REGIME_ADAPTIVE_QUALITY_20.equals(candidate)) {
            return score;
        }
        Integer trend = challengerScores.get(QuantTechnicalChallengerSignalEngine.TREND_DISTANCE);
        if (trend == null) return score;
        return marketRegimeAdaptiveScore(score, trend, marketRegime);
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

    private void copyConfidenceGate(ConfidenceGate gate,
                                    FactorLayerValidationResultVO.TechnicalChallengerWindowVO target) {
        target.setSelectedConfidenceGateCode(gate.code);
        target.setSelectedConfidenceGateName(gate.name);
        target.setSelectedConfidenceThreshold(gate.threshold);
        target.setSelectedConfidenceRetainedDatePct(gate.retainedDatePct);
    }

    private void copyConfidenceGate(ConfidenceGate gate,
                                    FactorLayerValidationResultVO.TechnicalChallengerHoldoutVO target) {
        target.setSelectedConfidenceGateCode(gate.code);
        target.setSelectedConfidenceGateName(gate.name);
        target.setSelectedConfidenceThreshold(gate.threshold);
        target.setSelectedConfidenceRetainedDatePct(gate.retainedDatePct);
    }

    private void qualify(FactorLayerValidationResultVO.FactorLayerItemVO metrics, int minimumDates,
                         List<String> failures) {
        if (metrics == null || value(metrics.getValidDateCount()) < minimumDates) {
            failures.add("有效横截面日期不足" + minimumDates + "日");
            return;
        }
        if (value(metrics.getNetSpreadPct()).signum() <= 0) failures.add("扣费后净高低差未转正");
        int topKCount = value(metrics.getTopKCount()) <= 0 ? 10 : value(metrics.getTopKCount());
        if (value(metrics.getTopKNetReturnPct()).signum() <= 0) {
            failures.add("Top-" + topKCount + "扣费后相对收益未转正");
        }
        if (value(metrics.getRankIcMean()).signum() <= 0) failures.add("RankIC未转正");
        if (value(metrics.getTopKTurnoverPct()).compareTo(new BigDecimal("85")) > 0) {
            failures.add("Top-" + topKCount + "换手率超过85%");
        }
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
        private final PortfolioSpec portfolioSpec;
        private final ConfidenceGate confidenceGate;
        private final Map<Integer, FactorLayerValidationResultVO.FactorLayerItemVO> metricsByHorizon;
        private final BigDecimal objective;
        private final int qualifiedHorizonCount;
        private final boolean fullyQualified;
        private final int fullyQualifiedCandidateCount;
        private final List<FactorLayerValidationResultVO.TechnicalChallengerCandidateAuditVO> candidateAudits;
        private final List<FactorLayerValidationResultVO.TechnicalChallengerConfidenceGateAuditVO> confidenceGateAudits;
        private final TrainingStability stability;

        private CandidateSelection(String code, PortfolioSpec portfolioSpec, ConfidenceGate confidenceGate,
                                   Map<Integer, FactorLayerValidationResultVO.FactorLayerItemVO> metricsByHorizon,
                                   BigDecimal objective, int qualifiedHorizonCount,
                                   boolean fullyQualified, int fullyQualifiedCandidateCount,
                                   List<FactorLayerValidationResultVO.TechnicalChallengerCandidateAuditVO> candidateAudits,
                                   List<FactorLayerValidationResultVO.TechnicalChallengerConfidenceGateAuditVO> confidenceGateAudits,
                                   TrainingStability stability) {
            this.code = code;
            this.portfolioSpec = portfolioSpec;
            this.confidenceGate = confidenceGate;
            this.metricsByHorizon = metricsByHorizon;
            this.objective = objective;
            this.qualifiedHorizonCount = qualifiedHorizonCount;
            this.fullyQualified = fullyQualified;
            this.fullyQualifiedCandidateCount = fullyQualifiedCandidateCount;
            this.candidateAudits = candidateAudits;
            this.confidenceGateAudits = confidenceGateAudits;
            this.stability = stability;
        }
    }

    private static final class ConfidenceGateSelection {
        private final ConfidenceGate gate;
        private final Map<Integer, FactorLayerValidationResultVO.FactorLayerItemVO> metricsByHorizon;
        private final BigDecimal objective;
        private final int qualifiedHorizonCount;
        private final boolean fullyQualified;
        private final TrainingStability stability;
        private final List<FactorLayerValidationResultVO.TechnicalChallengerConfidenceGateAuditVO> audits;

        private ConfidenceGateSelection(
                ConfidenceGate gate,
                Map<Integer, FactorLayerValidationResultVO.FactorLayerItemVO> metricsByHorizon,
                BigDecimal objective, int qualifiedHorizonCount, boolean fullyQualified,
                TrainingStability stability,
                List<FactorLayerValidationResultVO.TechnicalChallengerConfidenceGateAuditVO> audits) {
            this.gate = gate;
            this.metricsByHorizon = metricsByHorizon;
            this.objective = objective;
            this.qualifiedHorizonCount = qualifiedHorizonCount;
            this.fullyQualified = fullyQualified;
            this.stability = stability;
            this.audits = audits;
        }
    }

    private static final class PortfolioSpec {
        private final int topKCount;
        private final int industryCap;

        private PortfolioSpec(int topKCount, int industryCap) {
            this.topKCount = topKCount;
            this.industryCap = industryCap;
        }
    }

    private static final class ConfidenceGateTemplate {
        private final String code;
        private final String name;
        private final BigDecimal targetRetainedDatePct;

        private ConfidenceGateTemplate(String code, String name, BigDecimal targetRetainedDatePct) {
            this.code = code;
            this.name = name;
            this.targetRetainedDatePct = targetRetainedDatePct;
        }
    }

    private static final class ConfidenceGate {
        private final String code;
        private final String name;
        private final BigDecimal targetRetainedDatePct;
        private final BigDecimal threshold;
        private final int availableDateCount;
        private final int retainedDateCount;
        private final BigDecimal retainedDatePct;

        private ConfidenceGate(String code, String name, BigDecimal targetRetainedDatePct,
                               BigDecimal threshold, int availableDateCount, int retainedDateCount,
                               BigDecimal retainedDatePct) {
            this.code = code;
            this.name = name;
            this.targetRetainedDatePct = targetRetainedDatePct;
            this.threshold = threshold;
            this.availableDateCount = availableDateCount;
            this.retainedDateCount = retainedDateCount;
            this.retainedDatePct = retainedDatePct;
        }

        private static ConfidenceGate allDates() {
            return new ConfidenceGate("ALL_DATES", "全部日期", new BigDecimal("100"),
                    null, 0, 0, new BigDecimal("100.00"));
        }
    }

    private static final class DailyConfidence {
        private final LocalDate date;
        private final BigDecimal value;

        private DailyConfidence(LocalDate date, BigDecimal value) {
            this.date = date;
            this.value = value;
        }
    }

    private static final class PortfolioComparisonMetrics {
        private int validDateCount;
        private BigDecimal netTopKReturnPct;
        private BigDecimal turnoverPct;
        private BigDecimal maxDrawdownPct;
        private BigDecimal industryConcentrationPct;
    }

    private static final class TrainingStability {
        private final int sliceCount;
        private final int qualifiedSliceCount;
        private final int qualifiedHorizonCount;
        private final int totalHorizonCount;
        private final boolean qualified;
        private final BigDecimal robustObjective;
        private final List<FactorLayerValidationResultVO.TechnicalChallengerStabilitySliceVO> slices;

        private TrainingStability(int sliceCount, int qualifiedSliceCount, int qualifiedHorizonCount,
                                  int totalHorizonCount, boolean qualified, BigDecimal robustObjective,
                                  List<FactorLayerValidationResultVO.TechnicalChallengerStabilitySliceVO> slices) {
            this.sliceCount = sliceCount;
            this.qualifiedSliceCount = qualifiedSliceCount;
            this.qualifiedHorizonCount = qualifiedHorizonCount;
            this.totalHorizonCount = totalHorizonCount;
            this.qualified = qualified;
            this.robustObjective = robustObjective;
            this.slices = slices == null ? Collections.emptyList() : slices;
        }

        private static TrainingStability empty() {
            return new TrainingStability(TRAINING_STABILITY_SLICES, 0, 0, 0,
                    false, new BigDecimal("-999999"), Collections.emptyList());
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
        final Integer championScore;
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
            this(scoreDate, securityId, industryName, industryDiversificationEnabled, null,
                    challengerScores, marketRegime, rawReturn, relativeReturn,
                    industryExcessReturn, benchmarkExcessReturn);
        }

        Observation(LocalDate scoreDate, Long securityId, String industryName,
                    boolean industryDiversificationEnabled, Integer championScore,
                    Map<String, Integer> challengerScores,
                    String marketRegime, BigDecimal rawReturn, BigDecimal relativeReturn,
                    BigDecimal industryExcessReturn, BigDecimal benchmarkExcessReturn) {
            this.scoreDate = scoreDate;
            this.securityId = securityId;
            this.industryName = industryName;
            this.industryDiversificationEnabled = industryDiversificationEnabled;
            this.championScore = championScore;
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
