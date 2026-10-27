package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;

/**
 * 按交易日计算横截面分层和 RankIC，避免把不同市场环境的绝对分数混在一起排序。
 */
class QuantCrossSectionValidationEngine {

    private static final int MIN_WINSOR_SAMPLE = 50;
    private static final double WINSOR_TAIL_RATE = 0.01D;

    FactorLayerValidationResultVO.FactorLayerItemVO evaluate(String factorCode,
                                                              String factorName,
                                                              List<Point> source,
                                                              int layerCount,
                                                              int minimumDailySample) {
        return evaluate(factorCode, factorName, source, layerCount, minimumDailySample, BigDecimal.ZERO);
    }

    FactorLayerValidationResultVO.FactorLayerItemVO evaluate(String factorCode,
                                                              String factorName,
                                                              List<Point> source,
                                                              int layerCount,
                                                              int minimumDailySample,
                                                              BigDecimal roundTripCostRate) {
        return evaluate(factorCode, factorName, source, layerCount, minimumDailySample,
                roundTripCostRate, 10, 2);
    }

    FactorLayerValidationResultVO.FactorLayerItemVO evaluate(String factorCode,
                                                              String factorName,
                                                              List<Point> source,
                                                              int layerCount,
                                                              int minimumDailySample,
                                                              BigDecimal roundTripCostRate,
                                                              int topKCount,
                                                              int topKIndustryCap) {
        FactorLayerValidationResultVO.FactorLayerItemVO result = new FactorLayerValidationResultVO.FactorLayerItemVO();
        result.setFactorCode(factorCode);
        result.setFactorName(factorName);
        result.setReturnMetricName("未来相对收益");
        if (source == null || source.isEmpty()) {
            result.setObservationCount(0);
            result.setValidDateCount(0);
            result.setConclusion("无有效横截面样本");
            return result;
        }

        int safeLayerCount = Math.max(3, Math.min(10, layerCount));
        int safeMinimumSample = Math.max(safeLayerCount, minimumDailySample);
        int safeTopKCount = Math.max(1, Math.min(100, topKCount));
        int safeTopKIndustryCap = Math.max(1, Math.min(safeTopKCount, topKIndustryCap));
        Map<LocalDate, List<Point>> byDate = source.stream()
                .filter(item -> item != null && item.scoreDate != null && item.relativeReturn != null)
                .collect(Collectors.groupingBy(item -> item.scoreDate, TreeMap::new, Collectors.toList()));

        List<List<Double>> relativeDaily = buckets(safeLayerCount);
        List<List<Double>> rawDaily = buckets(safeLayerCount);
        List<List<Double>> industryDaily = buckets(safeLayerCount);
        List<List<Double>> benchmarkDaily = buckets(safeLayerCount);
        double[] scoreSums = new double[safeLayerCount];
        int[] sampleCounts = new int[safeLayerCount];
        List<Double> dailyRankIcs = new ArrayList<>();
        List<Double> dailyTopKReturns = new ArrayList<>();
        List<Double> dailyTopKTurnovers = new ArrayList<>();
        Set<Long> previousTopK = null;
        int monotonicPairs = 0;
        int comparablePairs = 0;
        int observationCount = 0;
        int validDateCount = 0;

        for (Map.Entry<LocalDate, List<Point>> dateEntry : byDate.entrySet()) {
            List<Point> datePoints = winsorizeReturns(dateEntry.getValue());
            if (datePoints.size() < safeMinimumSample) continue;
            List<Point> sorted = new ArrayList<>(datePoints);
            sorted.sort(Comparator.comparingInt((Point item) -> item.score).reversed()
                    .thenComparing(item -> item.securityId == null ? Long.MAX_VALUE : item.securityId));
            List<Point> topK = pickDiversifiedTopK(sorted, safeTopKCount, safeTopKIndustryCap);
            addMetric(dailyTopKReturns, average(topK, item -> item.relativeReturn));
            Set<Long> currentTopK = topK.stream().map(item -> item.securityId)
                    .filter(item -> item != null).collect(Collectors.toCollection(HashSet::new));
            if (previousTopK != null && !previousTopK.isEmpty() && !currentTopK.isEmpty()) {
                int overlap = 0;
                for (Long securityId : currentTopK) if (previousTopK.contains(securityId)) overlap++;
                int comparable = Math.min(previousTopK.size(), currentTopK.size());
                dailyTopKTurnovers.add(comparable == 0 ? 1D : 1D - overlap * 1D / comparable);
            }
            previousTopK = currentTopK;
            Double rankIc = spearman(datePoints);
            if (rankIc != null && !rankIc.isNaN() && !rankIc.isInfinite()) {
                dailyRankIcs.add(rankIc);
                FactorLayerValidationResultVO.DailyRankIcVO daily = new FactorLayerValidationResultVO.DailyRankIcVO();
                daily.setTradeDate(dateEntry.getKey());
                daily.setSampleCount(datePoints.size());
                daily.setRankIc(decimalOrNull(rankIc, 4));
                result.getDailyRankIcs().add(daily);
            }

            double[] dateLayerReturns = new double[safeLayerCount];
            Arrays.fill(dateLayerReturns, Double.NaN);
            for (int layer = 0; layer < safeLayerCount; layer++) {
                int from = (int) Math.floor((double) layer * sorted.size() / safeLayerCount);
                int to = (int) Math.floor((double) (layer + 1) * sorted.size() / safeLayerCount);
                if (to <= from) continue;
                List<Point> bucket = sorted.subList(from, to);
                double relative = average(bucket, item -> item.relativeReturn);
                if (!Double.isNaN(relative)) {
                    relativeDaily.get(layer).add(relative);
                    dateLayerReturns[layer] = relative;
                }
                addMetric(rawDaily.get(layer), average(bucket, item -> item.rawReturn));
                addMetric(industryDaily.get(layer), average(bucket, item -> item.industryExcessReturn));
                addMetric(benchmarkDaily.get(layer), average(bucket, item -> item.benchmarkExcessReturn));
                scoreSums[layer] += bucket.stream().mapToInt(item -> item.score).sum();
                sampleCounts[layer] += bucket.size();
                observationCount += bucket.size();
            }
            for (int layer = 0; layer < safeLayerCount - 1; layer++) {
                if (Double.isNaN(dateLayerReturns[layer]) || Double.isNaN(dateLayerReturns[layer + 1])) continue;
                comparablePairs++;
                if (dateLayerReturns[layer] >= dateLayerReturns[layer + 1]) monotonicPairs++;
            }
            validDateCount++;
        }

        result.setObservationCount(observationCount);
        result.setValidDateCount(validDateCount);
        for (int layer = 0; layer < safeLayerCount; layer++) {
            FactorLayerValidationResultVO.LayerBucketVO bucket = new FactorLayerValidationResultVO.LayerBucketVO();
            bucket.setLayerNo(layer + 1);
            bucket.setLayerName(layer == 0 ? "高分组" : layer == safeLayerCount - 1 ? "低分组" : "第" + (layer + 1) + "组");
            bucket.setSampleCount(sampleCounts[layer]);
            bucket.setAvgScore(sampleCounts[layer] == 0 ? null : decimal(scoreSums[layer] / sampleCounts[layer]));
            bucket.setAvgRelativeReturnPct(percent(average(relativeDaily.get(layer))));
            bucket.setAvgForwardReturnPct(percent(average(rawDaily.get(layer))));
            bucket.setAvgIndustryExcessReturnPct(percent(average(industryDaily.get(layer))));
            bucket.setAvgBenchmarkExcessReturnPct(percent(average(benchmarkDaily.get(layer))));
            result.getLayers().add(bucket);
        }

        if (!result.getLayers().isEmpty()) {
            FactorLayerValidationResultVO.LayerBucketVO top = result.getLayers().get(0);
            FactorLayerValidationResultVO.LayerBucketVO bottom = result.getLayers().get(result.getLayers().size() - 1);
            result.setTopLayerReturnPct(top.getAvgRelativeReturnPct());
            result.setBottomLayerReturnPct(bottom.getAvgRelativeReturnPct());
            if (top.getAvgRelativeReturnPct() != null && bottom.getAvgRelativeReturnPct() != null) {
                result.setSpreadPct(top.getAvgRelativeReturnPct().subtract(bottom.getAvgRelativeReturnPct())
                        .setScale(2, RoundingMode.HALF_UP));
            }
            BigDecimal safeCostRate = roundTripCostRate == null || roundTripCostRate.signum() < 0
                    ? BigDecimal.ZERO : roundTripCostRate;
            BigDecimal costPct = safeCostRate.multiply(BigDecimal.valueOf(100))
                    .setScale(2, RoundingMode.HALF_UP);
            result.setTransactionCostPct(costPct);
            if (top.getAvgRelativeReturnPct() != null) {
                result.setTopLayerNetReturnPct(top.getAvgRelativeReturnPct().subtract(costPct)
                        .setScale(2, RoundingMode.HALF_UP));
            }
            if (bottom.getAvgRelativeReturnPct() != null) {
                result.setBottomLayerCostAdjustedReturnPct(bottom.getAvgRelativeReturnPct().add(costPct)
                        .setScale(2, RoundingMode.HALF_UP));
            }
            if (result.getSpreadPct() != null) {
                result.setNetSpreadPct(result.getSpreadPct().subtract(costPct.multiply(BigDecimal.valueOf(2)))
                        .setScale(2, RoundingMode.HALF_UP));
            }
            BigDecimal topKGrossPct = percent(average(dailyTopKReturns));
            result.setTopKCount(safeTopKCount);
            result.setTopKValidDateCount(dailyTopKReturns.size());
            result.setTopKGrossReturnPct(topKGrossPct);
            result.setTopKTransactionCostPct(costPct);
            result.setTopKNetReturnPct(topKGrossPct == null ? null
                    : topKGrossPct.subtract(costPct).setScale(2, RoundingMode.HALF_UP));
            result.setTopKTurnoverPct(percent(average(dailyTopKTurnovers)));
        }

        double rankIcMean = average(dailyRankIcs);
        double rankIcStd = sampleStd(dailyRankIcs, rankIcMean);
        result.setRankIcMean(decimalOrNull(rankIcMean, 4));
        result.setRankIcStd(decimalOrNull(rankIcStd, 4));
        result.setIcir(rankIcStd > 0 && !Double.isNaN(rankIcMean)
                ? BigDecimal.valueOf(rankIcMean / rankIcStd).setScale(4, RoundingMode.HALF_UP) : null);
        result.setPositiveIcRatePct(dailyRankIcs.isEmpty() ? null
                : BigDecimal.valueOf(dailyRankIcs.stream().filter(value -> value > 0).count() * 100.0 / dailyRankIcs.size())
                .setScale(2, RoundingMode.HALF_UP));
        result.setMonotonicityPct(comparablePairs == 0 ? null
                : BigDecimal.valueOf(monotonicPairs * 100.0 / comparablePairs).setScale(2, RoundingMode.HALF_UP));
        for (int window : Arrays.asList(60, 120, 252)) {
            result.getRankIcWindows().add(buildRankIcWindow(dailyRankIcs, window));
        }
        result.setConclusion(conclusion(result));
        return result;
    }

    private List<Point> pickDiversifiedTopK(List<Point> sorted, int limit, int industryCap) {
        int safeLimit = Math.min(limit, sorted.size());
        List<Point> selected = new ArrayList<>();
        Set<Long> selectedIds = new HashSet<>();
        Map<String, Integer> industryCounts = new LinkedHashMap<>();
        for (Point point : sorted) {
            if (selected.size() >= safeLimit) break;
            if (point.industryDiversificationEnabled) {
                int count = industryCounts.getOrDefault(point.industryKey(), 0);
                if (count >= industryCap) continue;
                industryCounts.put(point.industryKey(), count + 1);
            }
            selected.add(point);
            if (point.securityId != null) selectedIds.add(point.securityId);
        }
        if (selected.size() < safeLimit) {
            for (Point point : sorted) {
                if (selected.size() >= safeLimit) break;
                if (point.securityId != null && selectedIds.contains(point.securityId)) continue;
                if (selected.contains(point)) continue;
                selected.add(point);
                if (point.securityId != null) selectedIds.add(point.securityId);
            }
        }
        return selected;
    }

    /** 按评分日横截面缩尾，避免单只错误复权或异常标签主导分层平均收益。 */
    private List<Point> winsorizeReturns(List<Point> source) {
        if (source == null || source.size() < MIN_WINSOR_SAMPLE) return source;
        MetricBounds raw = bounds(source.stream().map(item -> item.rawReturn).collect(Collectors.toList()));
        MetricBounds relative = bounds(source.stream().map(item -> item.relativeReturn).collect(Collectors.toList()));
        MetricBounds industry = bounds(source.stream().map(item -> item.industryExcessReturn).collect(Collectors.toList()));
        MetricBounds benchmark = bounds(source.stream().map(item -> item.benchmarkExcessReturn).collect(Collectors.toList()));
        return source.stream().map(item -> new Point(item.scoreDate, item.securityId, item.industryName,
                item.industryDiversificationEnabled, item.score,
                raw.clip(item.rawReturn), relative.clip(item.relativeReturn),
                industry.clip(item.industryExcessReturn), benchmark.clip(item.benchmarkExcessReturn)))
                .collect(Collectors.toList());
    }

    private MetricBounds bounds(List<BigDecimal> source) {
        List<BigDecimal> values = source.stream().filter(item -> item != null)
                .sorted().collect(Collectors.toList());
        if (values.size() < MIN_WINSOR_SAMPLE) return MetricBounds.none();
        int lowerIndex = Math.min(values.size() - 1, (int) Math.floor(values.size() * WINSOR_TAIL_RATE));
        int upperIndex = Math.max(0, (int) Math.ceil(values.size() * (1D - WINSOR_TAIL_RATE)) - 1);
        return new MetricBounds(values.get(lowerIndex), values.get(upperIndex));
    }

    private FactorLayerValidationResultVO.RankIcWindowVO buildRankIcWindow(List<Double> source, int windowDays) {
        int from = Math.max(0, source.size() - windowDays);
        List<Double> values = source.subList(from, source.size());
        double mean = average(values);
        double std = sampleStd(values, mean);
        FactorLayerValidationResultVO.RankIcWindowVO result = new FactorLayerValidationResultVO.RankIcWindowVO();
        result.setWindowDays(windowDays);
        result.setValidDateCount(values.size());
        result.setRankIcMean(decimalOrNull(mean, 4));
        result.setRankIcStd(decimalOrNull(std, 4));
        result.setIcir(std > 0 && !Double.isNaN(mean)
                ? BigDecimal.valueOf(mean / std).setScale(4, RoundingMode.HALF_UP) : null);
        result.setPositiveIcRatePct(values.isEmpty() ? null
                : BigDecimal.valueOf(values.stream().filter(value -> value > 0).count() * 100.0 / values.size())
                .setScale(2, RoundingMode.HALF_UP));
        return result;
    }

    private List<List<Double>> buckets(int count) {
        List<List<Double>> result = new ArrayList<>();
        for (int i = 0; i < count; i++) result.add(new ArrayList<>());
        return result;
    }

    private void addMetric(List<Double> target, double value) {
        if (!Double.isNaN(value) && !Double.isInfinite(value)) target.add(value);
    }

    private double average(List<Point> values, ReturnExtractor extractor) {
        double sum = 0;
        int count = 0;
        for (Point value : values) {
            BigDecimal metric = extractor.value(value);
            if (metric == null) continue;
            sum += metric.doubleValue();
            count++;
        }
        return count == 0 ? Double.NaN : sum / count;
    }

    private double average(List<Double> values) {
        if (values == null || values.isEmpty()) return Double.NaN;
        return values.stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN);
    }

    private double sampleStd(List<Double> values, double mean) {
        if (values == null || values.size() < 2 || Double.isNaN(mean)) return Double.NaN;
        double sum = 0;
        for (Double value : values) {
            double delta = value - mean;
            sum += delta * delta;
        }
        return Math.sqrt(sum / (values.size() - 1));
    }

    private Double spearman(List<Point> values) {
        if (values.size() < 3) return null;
        double[] scoreRanks = ranks(values, item -> item.score);
        double[] returnRanks = ranks(values, item -> item.relativeReturn.doubleValue());
        return pearson(scoreRanks, returnRanks);
    }

    private double[] ranks(List<Point> values, ToDoubleFunction<Point> extractor) {
        List<Integer> indexes = new ArrayList<>();
        for (int i = 0; i < values.size(); i++) indexes.add(i);
        indexes.sort(Comparator.comparingDouble(index -> extractor.applyAsDouble(values.get(index))));
        double[] ranks = new double[values.size()];
        int cursor = 0;
        while (cursor < indexes.size()) {
            int end = cursor + 1;
            double value = extractor.applyAsDouble(values.get(indexes.get(cursor)));
            while (end < indexes.size()
                    && Double.compare(value, extractor.applyAsDouble(values.get(indexes.get(end)))) == 0) end++;
            double averageRank = (cursor + 1 + end) / 2.0;
            for (int i = cursor; i < end; i++) ranks[indexes.get(i)] = averageRank;
            cursor = end;
        }
        return ranks;
    }

    private Double pearson(double[] left, double[] right) {
        int count = left.length;
        if (count != right.length || count < 3) return null;
        double leftMean = Arrays.stream(left).average().orElse(0);
        double rightMean = Arrays.stream(right).average().orElse(0);
        double numerator = 0;
        double leftSquare = 0;
        double rightSquare = 0;
        for (int i = 0; i < count; i++) {
            double leftDelta = left[i] - leftMean;
            double rightDelta = right[i] - rightMean;
            numerator += leftDelta * rightDelta;
            leftSquare += leftDelta * leftDelta;
            rightSquare += rightDelta * rightDelta;
        }
        double denominator = Math.sqrt(leftSquare * rightSquare);
        return denominator == 0 ? null : numerator / denominator;
    }

    private String conclusion(FactorLayerValidationResultVO.FactorLayerItemVO item) {
        if (item.getValidDateCount() == null || item.getValidDateCount() < 5
                || item.getObservationCount() == null || item.getObservationCount() < 100) {
            return "有效横截面日期或样本不足，仅观察";
        }
        BigDecimal effectiveSpread = item.getNetSpreadPct() == null ? item.getSpreadPct() : item.getNetSpreadPct();
        if (effectiveSpread == null) return "缺少高低分组相对收益差";
        boolean spreadPositive = effectiveSpread.compareTo(BigDecimal.ZERO) > 0;
        boolean icPositive = item.getRankIcMean() != null && item.getRankIcMean().compareTo(BigDecimal.ZERO) > 0;
        if (spreadPositive && icPositive) return "扣除双组往返成本后高分组仍领先且RankIC为正，具备基础横截面效果";
        if (spreadPositive) return "净高低差为正，但RankIC不稳定，继续观察";
        if (icPositive) return "RankIC为正但扣费后高低差未转正，分层结构不稳定";
        return "扣费后高分组未跑赢且RankIC不为正，不支持提高该因子权重";
    }

    private BigDecimal percent(double value) {
        return Double.isNaN(value) || Double.isInfinite(value) ? null
                : BigDecimal.valueOf(value * 100).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal decimal(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal decimalOrNull(double value, int scale) {
        return Double.isNaN(value) || Double.isInfinite(value) ? null
                : BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP);
    }

    interface ReturnExtractor {
        BigDecimal value(Point point);
    }

    private static final class MetricBounds {
        private final BigDecimal lower;
        private final BigDecimal upper;

        private MetricBounds(BigDecimal lower, BigDecimal upper) {
            this.lower = lower;
            this.upper = upper;
        }

        private static MetricBounds none() {
            return new MetricBounds(null, null);
        }

        private BigDecimal clip(BigDecimal value) {
            if (value == null || lower == null || upper == null) return value;
            return value.max(lower).min(upper);
        }
    }

    static final class Point {
        final LocalDate scoreDate;
        final Long securityId;
        final String industryName;
        final boolean industryDiversificationEnabled;
        final int score;
        final BigDecimal rawReturn;
        final BigDecimal relativeReturn;
        final BigDecimal industryExcessReturn;
        final BigDecimal benchmarkExcessReturn;

        Point(LocalDate scoreDate, Long securityId, int score, BigDecimal rawReturn,
              BigDecimal relativeReturn, BigDecimal industryExcessReturn,
              BigDecimal benchmarkExcessReturn) {
            this(scoreDate, securityId, null, false, score, rawReturn, relativeReturn,
                    industryExcessReturn, benchmarkExcessReturn);
        }

        Point(LocalDate scoreDate, Long securityId, String industryName,
              boolean industryDiversificationEnabled, int score, BigDecimal rawReturn,
              BigDecimal relativeReturn, BigDecimal industryExcessReturn,
              BigDecimal benchmarkExcessReturn) {
            this.scoreDate = scoreDate;
            this.securityId = securityId;
            this.industryName = industryName;
            this.industryDiversificationEnabled = industryDiversificationEnabled;
            this.score = score;
            this.rawReturn = rawReturn;
            this.relativeReturn = relativeReturn;
            this.industryExcessReturn = industryExcessReturn;
            this.benchmarkExcessReturn = benchmarkExcessReturn;
        }

        private String industryKey() {
            return industryName == null || industryName.trim().isEmpty() ? "行业待补齐" : industryName.trim();
        }
    }
}
