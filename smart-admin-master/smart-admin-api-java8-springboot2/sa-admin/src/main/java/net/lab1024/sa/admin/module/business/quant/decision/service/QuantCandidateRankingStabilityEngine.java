package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantCandidateRankSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantCandidateGroupStabilityVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantCandidateHorizonEvidenceVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantCandidateHorizonScoreVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantCandidateVO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** 5/10/20 日证据集成、排名连续性和换手惩罚的纯计算引擎。 */
@Service
public class QuantCandidateRankingStabilityEngine {

    static final String METHOD_VERSION = "MULTI_HORIZON_STABILITY_V3";
    private static final List<Integer> HORIZONS = Arrays.asList(5, 10, 20);
    private static final Map<Integer, BigDecimal> HORIZON_WEIGHTS = new HashMap<>();
    private static final List<String> FACTOR_CODES = Arrays.asList(
            "TREND", "MOMENTUM", "VOLUME", "RISK", "STABILITY", "FUNDAMENTAL");

    static {
        HORIZON_WEIGHTS.put(5, new BigDecimal("0.40"));
        HORIZON_WEIGHTS.put(10, new BigDecimal("0.35"));
        HORIZON_WEIGHTS.put(20, new BigDecimal("0.25"));
    }

    public Result rank(List<QuantCandidateVO> candidates,
                       QuantFactorConfigEntity config,
                       FactorLayerValidationResultVO validation,
                       Map<Long, List<QuantCandidateRankSnapshotEntity>> histories,
                       boolean fullMarketComparable) {
        if (candidates == null || candidates.isEmpty()) {
            return new Result(Collections.emptyList(), groupStabilities(validation), false);
        }
        List<HorizonContext> horizons = buildHorizons(validation);
        boolean multiHorizonAvailable = horizons.size() >= 2;
        Map<Long, List<QuantCandidateRankSnapshotEntity>> safeHistories =
                histories == null ? Collections.emptyMap() : histories;

        for (QuantCandidateVO candidate : candidates) {
            BigDecimal raw = decimal(candidate.getRecommendationScore());
            candidate.setRawRecommendationScore(raw);
            List<QuantCandidateHorizonScoreVO> scores = scoreHorizons(candidate, config, horizons);
            candidate.setHorizonScores(scores);
            BigDecimal integrated = integrate(scores);
            candidate.setMultiHorizonScore(integrated);
            BigDecimal blended = integrated == null ? raw
                    : raw.multiply(new BigDecimal("0.65")).add(integrated.multiply(new BigDecimal("0.35")));
            candidate.setStabilityAdjustedScore(scale(clamp(blended)));
        }
        sortByStableScore(candidates);
        for (int i = 0; i < candidates.size(); i++) {
            applyHistory(candidates.get(i), i + 1, safeHistories.get(candidates.get(i).getSecurityId()),
                    horizons, fullMarketComparable, multiHorizonAvailable);
        }
        sortByStableScore(candidates);
        for (int i = 0; i < candidates.size(); i++) {
            QuantCandidateVO candidate = candidates.get(i);
            candidate.setStabilityRank(i + 1);
            candidate.setRecommendationScore(candidate.getStabilityAdjustedScore());
            appendRankingExplanation(candidate);
        }
        return new Result(horizons.stream().map(item -> item.summary).collect(Collectors.toList()),
                groupStabilities(validation), multiHorizonAvailable);
    }

    private List<HorizonContext> buildHorizons(FactorLayerValidationResultVO validation) {
        if (validation == null || validation.getHorizonResults() == null) return Collections.emptyList();
        List<HorizonContext> result = new ArrayList<>();
        for (Integer holdingDays : HORIZONS) {
            FactorLayerValidationResultVO.HorizonValidationVO source = validation.getHorizonResults().stream()
                    .filter(item -> holdingDays.equals(item.getHoldingDays())).findFirst().orElse(null);
            if (source == null || value(source.getValidDateCount()) < 20) continue;
            Map<String, FactorQuality> qualities = new LinkedHashMap<>();
            if (source.getFactors() != null) {
                for (FactorLayerValidationResultVO.FactorLayerItemVO factor : source.getFactors()) {
                    String code = normalize(factor.getFactorCode());
                    if (!FACTOR_CODES.contains(code) || factor.getRankIcMean() == null) continue;
                    qualities.put(code, new FactorQuality(code, quality(factor), factor));
                }
            }
            if (qualities.size() < 3) continue;
            FactorLayerValidationResultVO.FactorLayerItemVO total = source.getFactors().stream()
                    .filter(item -> "TOTAL".equalsIgnoreCase(item.getFactorCode())).findFirst().orElse(null);
            QuantCandidateHorizonEvidenceVO summary = new QuantCandidateHorizonEvidenceVO();
            summary.setHoldingDays(holdingDays);
            summary.setEvidenceStartDate(validation.getStartDate());
            summary.setEvidenceEndDate(validation.getEndDate());
            summary.setDataCutoffDate(validation.getEndDate());
            summary.setValidDateCount(source.getValidDateCount());
            summary.setTopKCount(source.getTopKCount());
            summary.setTopKGrossReturnPct(source.getTopKGrossReturnPct());
            summary.setTopKNetReturnPct(source.getTopKNetReturnPct());
            summary.setTopKTurnoverPct(source.getTopKTurnoverPct());
            summary.setRankIcMean(total == null ? null : total.getRankIcMean());
            summary.setIcir(total == null ? null : total.getIcir());
            boolean weak = source.getTopKNetReturnPct() != null
                    && source.getTopKNetReturnPct().compareTo(BigDecimal.ZERO) <= 0;
            summary.setEvidenceStatus(weak ? "WEAK" : "AVAILABLE");
            summary.setConclusion(weak ? "Top-10扣费后相对收益不为正，本周期仅作降权证据" : source.getConclusion());
            result.add(new HorizonContext(holdingDays, qualities, summary));
        }
        return result;
    }

    private List<QuantCandidateHorizonScoreVO> scoreHorizons(QuantCandidateVO candidate,
                                                             QuantFactorConfigEntity config,
                                                             List<HorizonContext> horizons) {
        List<QuantCandidateHorizonScoreVO> result = new ArrayList<>();
        for (HorizonContext horizon : horizons) {
            BigDecimal weighted = BigDecimal.ZERO;
            BigDecimal totalWeight = BigDecimal.ZERO;
            for (FactorQuality quality : horizon.qualities.values()) {
                int actualMaxScore = factorMaxScore(candidate, config, quality.code);
                if (actualMaxScore <= 0) continue;
                BigDecimal normalizedScore = normalizedFactorScore(candidate, config, quality.code);
                BigDecimal effectiveWeight = BigDecimal.valueOf(actualMaxScore).multiply(quality.quality);
                weighted = weighted.add(normalizedScore.multiply(effectiveWeight));
                totalWeight = totalWeight.add(effectiveWeight);
            }
            if (totalWeight.signum() == 0) continue;
            QuantCandidateHorizonScoreVO score = new QuantCandidateHorizonScoreVO();
            score.setHoldingDays(horizon.holdingDays);
            score.setScore(scale(clamp(weighted.divide(totalWeight, 8, RoundingMode.HALF_UP))));
            score.setEvidenceCoveragePct(BigDecimal.valueOf(horizon.qualities.size() * 100.0 / FACTOR_CODES.size())
                    .setScale(2, RoundingMode.HALF_UP));
            score.setEvidenceStatus(horizon.summary.getEvidenceStatus());
            result.add(score);
        }
        return result;
    }

    BigDecimal normalizedFactorScore(QuantCandidateVO candidate, QuantFactorConfigEntity config, String code) {
        int maximum = factorMaxScore(candidate, config, code);
        if (maximum <= 0) return BigDecimal.ZERO;
        return BigDecimal.valueOf(factorScore(candidate, code)).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(maximum), 8, RoundingMode.HALF_UP)
                .max(BigDecimal.ZERO).min(BigDecimal.valueOf(100));
    }

    private BigDecimal integrate(List<QuantCandidateHorizonScoreVO> scores) {
        if (scores == null || scores.size() < 2) return null;
        BigDecimal total = BigDecimal.ZERO;
        BigDecimal weights = BigDecimal.ZERO;
        for (QuantCandidateHorizonScoreVO score : scores) {
            BigDecimal weight = HORIZON_WEIGHTS.getOrDefault(score.getHoldingDays(), BigDecimal.ZERO);
            if ("WEAK".equals(score.getEvidenceStatus())) weight = weight.multiply(new BigDecimal("0.50"));
            total = total.add(decimal(score.getScore()).multiply(weight));
            weights = weights.add(weight);
        }
        return weights.signum() == 0 ? null : scale(total.divide(weights, 8, RoundingMode.HALF_UP));
    }

    private void applyHistory(QuantCandidateVO candidate,
                              int preliminaryRank,
                              List<QuantCandidateRankSnapshotEntity> history,
                              List<HorizonContext> horizons,
                              boolean fullMarketComparable,
                              boolean multiHorizonAvailable) {
        List<QuantCandidateRankSnapshotEntity> rows = history == null ? Collections.emptyList() : history;
        QuantCandidateRankSnapshotEntity previous = rows.isEmpty() ? null : rows.get(0);
        int observationDays = distinctDates(rows) + 1;
        candidate.setObservationDays(observationDays);
        candidate.setPreviousRank(previous == null ? null : previous.getRankNo());
        candidate.setRankChange(previous == null || previous.getRankNo() == null
                ? null : previous.getRankNo() - preliminaryRank);

        BigDecimal penalty = observationDays <= 1 ? new BigDecimal("3.00")
                : observationDays == 2 ? BigDecimal.ONE : BigDecimal.ZERO;
        int absoluteRankChange = candidate.getRankChange() == null ? 0 : Math.abs(candidate.getRankChange());
        if (absoluteRankChange > 10) {
            penalty = penalty.add(BigDecimal.valueOf(Math.min(3D, absoluteRankChange / 10D)));
        }
        if (previous != null && previous.getStableRecommendationScore() != null
                && candidate.getStabilityAdjustedScore() != null
                && candidate.getStabilityAdjustedScore().subtract(previous.getStableRecommendationScore()).abs()
                .compareTo(new BigDecimal("12")) > 0) {
            penalty = penalty.add(new BigDecimal("1.50"));
        }
        if (previous != null && Boolean.TRUE.equals(previous.getSelectedFlag())) {
            penalty = penalty.subtract(BigDecimal.ONE).max(BigDecimal.ZERO);
        }
        candidate.setTurnoverPenalty(scale(penalty));
        candidate.setStabilityAdjustedScore(scale(clamp(
                decimal(candidate.getStabilityAdjustedScore()).subtract(penalty))));

        int weakHorizonCount = (int) horizons.stream()
                .filter(item -> "WEAK".equals(item.summary.getEvidenceStatus())).count();
        BigDecimal agreement = horizonAgreement(candidate.getHorizonScores());
        BigDecimal evidenceCoverage = BigDecimal.valueOf(
                Math.min(100D, candidate.getHorizonScores().size() * 100D / HORIZONS.size()));
        BigDecimal historyScore = BigDecimal.valueOf(Math.min(100D, observationDays * 20D));
        BigDecimal marketScore = fullMarketComparable ? BigDecimal.valueOf(100) : BigDecimal.valueOf(60);
        BigDecimal confidence = evidenceCoverage.multiply(new BigDecimal("0.35"))
                .add(agreement.multiply(new BigDecimal("0.25")))
                .add(historyScore.multiply(new BigDecimal("0.25")))
                .add(marketScore.multiply(new BigDecimal("0.15")));
        if (weakHorizonCount >= 2) confidence = confidence.min(new BigDecimal("60"));
        if (!multiHorizonAvailable) confidence = confidence.min(new BigDecimal("45"));
        candidate.setRecommendationConfidence(scale(confidence));
        candidate.setConfidenceLevel(confidence.compareTo(new BigDecimal("75")) >= 0 ? "HIGH"
                : confidence.compareTo(new BigDecimal("55")) >= 0 ? "MEDIUM" : "LOW");

        List<String> invalid = candidate.getInvalidationReasons();
        if (!multiHorizonAvailable) invalid.add("当前策略版本缺少至少两个有效预测周期");
        if (observationDays < 2) invalid.add("连续观察不足2个交易日");
        if (weakHorizonCount >= 2) invalid.add("多数周期Top-10扣费后表现偏弱");
        BigDecimal range = horizonRange(candidate.getHorizonScores());
        if (range.compareTo(new BigDecimal("15")) > 0) invalid.add("5/10/20日候选分歧超过15分");
        if (absoluteRankChange > 10) invalid.add("单日稳定排名跳变超过10名");
        if (!fullMarketComparable) invalid.add("市场数据覆盖不足，排名仅在本地样本有效");
        if (!"AVAILABLE".equals(candidate.getCrossSectionStatus())) invalid.add("横截面排序处于降级状态");

        if (!multiHorizonAvailable) candidate.setStabilityStatus("EVIDENCE_MISSING");
        else if (observationDays < 2) candidate.setStabilityStatus("OBSERVING");
        else if (weakHorizonCount >= 2) candidate.setStabilityStatus("NEGATIVE_EVIDENCE");
        else if (range.compareTo(new BigDecimal("15")) > 0) candidate.setStabilityStatus("HORIZON_DIVERGED");
        else if (absoluteRankChange > 10) candidate.setStabilityStatus("RANK_JUMP");
        else candidate.setStabilityStatus("STABLE");
    }

    private List<QuantCandidateGroupStabilityVO> groupStabilities(FactorLayerValidationResultVO validation) {
        if (validation == null || validation.getGroupStabilities() == null) return Collections.emptyList();
        BigDecimal doubleCostPct = decimal(validation.getRoundTripCostRate())
                .multiply(BigDecimal.valueOf(200));
        return validation.getGroupStabilities().stream()
                .filter(item -> item != null && item.getObservationCount() != null)
                .sorted(Comparator.comparing(FactorLayerValidationResultVO.GroupStabilityVO::getObservationCount,
                        Comparator.reverseOrder()))
                .limit(18)
                .map(item -> {
                    QuantCandidateGroupStabilityVO vo = new QuantCandidateGroupStabilityVO();
                    vo.setDimensionType(item.getDimensionType());
                    vo.setDimensionName(item.getDimensionName());
                    vo.setGroupName(item.getGroupName());
                    vo.setObservationCount(item.getObservationCount());
                    BigDecimal net = item.getSpreadPct() == null ? null
                            : item.getSpreadPct().subtract(doubleCostPct).setScale(2, RoundingMode.HALF_UP);
                    vo.setNetSpreadPct(net);
                    vo.setStabilityStatus(value(item.getObservationCount()) < 30 ? "INSUFFICIENT"
                            : net != null && net.compareTo(BigDecimal.ZERO) > 0 ? "POSITIVE" : "WEAK");
                    return vo;
                }).collect(Collectors.toList());
    }

    private void appendRankingExplanation(QuantCandidateVO candidate) {
        StringBuilder note = new StringBuilder(candidate.getRankingNote() == null ? "" : candidate.getRankingNote());
        if (note.length() > 0) note.append("；");
        note.append("稳定分=").append(candidate.getRawRecommendationScore()).append("横截面")
                .append(candidate.getMultiHorizonScore() == null ? "" : "+多周期" + candidate.getMultiHorizonScore())
                .append("-换手惩罚").append(candidate.getTurnoverPenalty())
                .append("，置信度").append(candidate.getRecommendationConfidence()).append("%");
        candidate.setRankingNote(note.toString());
        if (!candidate.getInvalidationReasons().isEmpty()) {
            candidate.getRisks().add(0, String.join("；", candidate.getInvalidationReasons()));
        }
    }

    private BigDecimal quality(FactorLayerValidationResultVO.FactorLayerItemVO factor) {
        BigDecimal rankIc = decimal(factor.getRankIcMean()).multiply(new BigDecimal("3.00"));
        BigDecimal icir = decimal(factor.getIcir()).multiply(new BigDecimal("0.10"));
        BigDecimal positive = decimal(factor.getPositiveIcRatePct()).subtract(new BigDecimal("50"))
                .divide(new BigDecimal("200"), 8, RoundingMode.HALF_UP);
        return new BigDecimal("0.50").add(rankIc).add(icir).add(positive)
                .max(new BigDecimal("0.15")).min(BigDecimal.ONE);
    }

    private BigDecimal horizonAgreement(List<QuantCandidateHorizonScoreVO> scores) {
        BigDecimal range = horizonRange(scores);
        if (scores == null || scores.size() < 2) return BigDecimal.ZERO;
        return BigDecimal.valueOf(100).subtract(range.multiply(BigDecimal.valueOf(4)))
                .max(BigDecimal.ZERO);
    }

    private BigDecimal horizonRange(List<QuantCandidateHorizonScoreVO> scores) {
        if (scores == null || scores.size() < 2) return BigDecimal.ZERO;
        BigDecimal min = scores.stream().map(QuantCandidateHorizonScoreVO::getScore)
                .filter(item -> item != null).min(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
        BigDecimal max = scores.stream().map(QuantCandidateHorizonScoreVO::getScore)
                .filter(item -> item != null).max(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
        return max.subtract(min).abs();
    }

    private int distinctDates(List<QuantCandidateRankSnapshotEntity> rows) {
        Set<LocalDate> dates = new LinkedHashSet<>();
        for (QuantCandidateRankSnapshotEntity row : rows) if (row.getQuoteDate() != null) dates.add(row.getQuoteDate());
        return dates.size();
    }

    private void sortByStableScore(List<QuantCandidateVO> candidates) {
        candidates.sort(Comparator.comparing(QuantCandidateVO::getStabilityAdjustedScore,
                        Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(QuantCandidateVO::getRawRecommendationScore,
                        Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(QuantCandidateVO::getSecurityId,
                        Comparator.nullsLast(Comparator.naturalOrder())));
    }

    private int factorScore(QuantCandidateVO candidate, String code) {
        if ("TREND".equals(code)) return value(candidate.getTrendScore());
        if ("MOMENTUM".equals(code)) return value(candidate.getMomentumScore());
        if ("VOLUME".equals(code)) return value(candidate.getVolumeScore());
        if ("RISK".equals(code)) return value(candidate.getRiskScore());
        if ("STABILITY".equals(code)) return value(candidate.getStabilityScore());
        return value(candidate.getFundamentalScore());
    }

    private int factorWeight(QuantFactorConfigEntity config, String code) {
        if (config == null) return 0;
        if ("TREND".equals(code)) return value(config.getTrendWeight());
        if ("MOMENTUM".equals(code)) return value(config.getMomentumWeight());
        if ("VOLUME".equals(code)) return value(config.getVolumeWeight());
        if ("RISK".equals(code)) return value(config.getRiskWeight());
        if ("STABILITY".equals(code)) return value(config.getStabilityWeight());
        return value(config.getFundamentalWeight());
    }

    private int factorMaxScore(QuantCandidateVO candidate, QuantFactorConfigEntity config, String code) {
        Integer actual = null;
        if ("TREND".equals(code)) actual = candidate.getTrendMaxScore();
        else if ("MOMENTUM".equals(code)) actual = candidate.getMomentumMaxScore();
        else if ("VOLUME".equals(code)) actual = candidate.getVolumeMaxScore();
        else if ("RISK".equals(code)) actual = candidate.getRiskMaxScore();
        else if ("STABILITY".equals(code)) actual = candidate.getStabilityMaxScore();
        else if ("FUNDAMENTAL".equals(code)) actual = candidate.getFundamentalMaxScore();
        return actual == null ? factorWeight(config, code) : Math.max(0, actual);
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase();
    }

    private BigDecimal clamp(BigDecimal value) {
        return decimal(value).max(BigDecimal.ZERO).min(BigDecimal.valueOf(100));
    }

    private BigDecimal scale(BigDecimal value) {
        return decimal(value).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal decimal(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private int value(Integer value) {
        return value == null ? 0 : value;
    }

    private static class FactorQuality {
        private final String code;
        private final BigDecimal quality;
        private final FactorLayerValidationResultVO.FactorLayerItemVO source;

        private FactorQuality(String code, BigDecimal quality,
                              FactorLayerValidationResultVO.FactorLayerItemVO source) {
            this.code = code;
            this.quality = quality;
            this.source = source;
        }
    }

    private static class HorizonContext {
        private final Integer holdingDays;
        private final Map<String, FactorQuality> qualities;
        private final QuantCandidateHorizonEvidenceVO summary;

        private HorizonContext(Integer holdingDays, Map<String, FactorQuality> qualities,
                               QuantCandidateHorizonEvidenceVO summary) {
            this.holdingDays = holdingDays;
            this.qualities = qualities;
            this.summary = summary;
        }
    }

    public static class Result {
        private final List<QuantCandidateHorizonEvidenceVO> horizonEvidences;
        private final List<QuantCandidateGroupStabilityVO> groupStabilities;
        private final boolean multiHorizonAvailable;

        Result(List<QuantCandidateHorizonEvidenceVO> horizonEvidences,
               List<QuantCandidateGroupStabilityVO> groupStabilities,
               boolean multiHorizonAvailable) {
            this.horizonEvidences = horizonEvidences;
            this.groupStabilities = groupStabilities;
            this.multiHorizonAvailable = multiHorizonAvailable;
        }

        public List<QuantCandidateHorizonEvidenceVO> getHorizonEvidences() {
            return horizonEvidences;
        }

        public List<QuantCandidateGroupStabilityVO> getGroupStabilities() {
            return groupStabilities;
        }

        public boolean isMultiHorizonAvailable() {
            return multiHorizonAvailable;
        }
    }
}
