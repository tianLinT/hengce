package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantCandidateVO;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 候选池横截面排序：保留旧绝对分，同时形成市场、行业和行业中性分位。
 */
@Service
public class QuantCandidateCrossSectionService {

    private static final int MIN_CROSS_SECTION_SAMPLE = 10;
    private static final int MIN_INDUSTRY_SAMPLE = 3;

    public void rank(List<QuantCandidateVO> candidates, boolean fullMarketComparable) {
        if (candidates == null || candidates.isEmpty()) return;
        List<QuantCandidateVO> stable = candidates.stream()
                .sorted(Comparator.comparing(QuantCandidateVO::getSecurityId,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .collect(Collectors.toList());
        for (QuantCandidateVO item : stable) item.setAbsoluteScore(item.getTotalScore());

        if (stable.size() < MIN_CROSS_SECTION_SAMPLE) {
            for (QuantCandidateVO item : stable) {
                item.setRecommendationScore(decimal(item.getTotalScore()));
                item.setCrossSectionStatus("SMALL_SAMPLE");
                item.setRankingNote("有效候选少于" + MIN_CROSS_SECTION_SAMPLE + "只，正式排序回退旧绝对分");
            }
            sort(stable);
            replace(candidates, stable);
            return;
        }

        List<Double> rawScores = stable.stream().map(item -> number(item.getTotalScore())).collect(Collectors.toList());
        double lower = quantile(rawScores, 0.01);
        double upper = quantile(rawScores, 0.99);
        List<Double> winsorized = rawScores.stream().map(value -> Math.max(lower, Math.min(upper, value)))
                .collect(Collectors.toList());
        double marketMean = average(winsorized);
        double marketStd = std(winsorized, marketMean);
        Map<QuantCandidateVO, Double> marketZ = new LinkedHashMap<>();
        for (int i = 0; i < stable.size(); i++) {
            marketZ.put(stable.get(i), marketStd == 0 ? 0 : (winsorized.get(i) - marketMean) / marketStd);
        }

        Map<String, List<QuantCandidateVO>> industries = stable.stream()
                .collect(Collectors.groupingBy(this::industryKey, LinkedHashMap::new, Collectors.toList()));
        Map<QuantCandidateVO, Double> neutralValues = new LinkedHashMap<>();
        for (Map.Entry<String, List<QuantCandidateVO>> entry : industries.entrySet()) {
            List<QuantCandidateVO> peers = entry.getValue();
            double industryMean = peers.stream().mapToDouble(item -> marketZ.getOrDefault(item, 0D)).average().orElse(0);
            boolean industryAvailable = !isIndustryMissing(entry.getKey()) && peers.size() >= MIN_INDUSTRY_SAMPLE;
            for (QuantCandidateVO item : peers) {
                neutralValues.put(item, industryAvailable ? marketZ.getOrDefault(item, 0D) - industryMean
                        : marketZ.getOrDefault(item, 0D));
            }
        }

        List<Double> allNeutral = new ArrayList<>(neutralValues.values());
        for (QuantCandidateVO item : stable) {
            List<QuantCandidateVO> peers = industries.get(industryKey(item));
            BigDecimal marketPct = percentile(number(item.getTotalScore()), rawScores);
            BigDecimal neutralPct = percentile(neutralValues.getOrDefault(item, 0D), allNeutral);
            boolean industryAvailable = peers != null && peers.size() >= MIN_INDUSTRY_SAMPLE
                    && !isIndustryMissing(industryKey(item));
            BigDecimal industryPct = industryAvailable
                    ? percentile(number(item.getTotalScore()), peers.stream()
                    .map(peer -> number(peer.getTotalScore())).collect(Collectors.toList())) : null;
            item.setMarketPercentile(marketPct);
            item.setIndustryPercentile(industryPct);
            item.setIndustryNeutralPercentile(neutralPct);
            if (industryPct == null) {
                item.setRecommendationScore(marketPct.multiply(new BigDecimal("0.60"))
                        .add(neutralPct.multiply(new BigDecimal("0.40"))).setScale(2, RoundingMode.HALF_UP));
                item.setCrossSectionStatus(isIndustryMissing(industryKey(item)) ? "INDUSTRY_MISSING" : "TYPE_FALLBACK");
                item.setRankingNote(isIndustryMissing(industryKey(item))
                        ? "行业缺失，按市场分位和中性分位降级排序"
                        : "同行业有效样本不足，按市场分位和中性分位降级排序");
            } else {
                item.setRecommendationScore(industryPct.multiply(new BigDecimal("0.55"))
                        .add(neutralPct.multiply(new BigDecimal("0.30")))
                        .add(marketPct.multiply(new BigDecimal("0.15"))).setScale(2, RoundingMode.HALF_UP));
                item.setCrossSectionStatus(fullMarketComparable ? "AVAILABLE" : "LOCAL_SAMPLE");
                item.setRankingNote(fullMarketComparable
                        ? "推荐分=行业分位55%+行业中性分位30%+市场分位15%"
                        : "本地覆盖不足，推荐分仅在当前样本内有效");
            }
            item.getReasons().add(0, "横截面推荐分" + item.getRecommendationScore()
                    + "，市场分位" + item.getMarketPercentile()
                    + (item.getIndustryPercentile() == null ? "" : "，行业分位" + item.getIndustryPercentile()));
        }
        sort(stable);
        replace(candidates, stable);
    }

    private void sort(List<QuantCandidateVO> candidates) {
        candidates.sort(Comparator.comparing(QuantCandidateVO::getRecommendationScore,
                        Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(QuantCandidateVO::getTotalScore, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(QuantCandidateVO::getSecurityId, Comparator.nullsLast(Comparator.naturalOrder())));
    }

    private void replace(List<QuantCandidateVO> target, List<QuantCandidateVO> source) {
        target.clear();
        target.addAll(source);
    }

    private BigDecimal percentile(double value, List<Double> values) {
        if (values == null || values.isEmpty()) return null;
        long less = values.stream().filter(item -> item < value).count();
        long equal = values.stream().filter(item -> Double.compare(item, value) == 0).count();
        return BigDecimal.valueOf(less + equal * 0.5D).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(values.size()), 2, RoundingMode.HALF_UP);
    }

    private double quantile(List<Double> sortedSource, double probability) {
        List<Double> values = sortedSource.stream().sorted().collect(Collectors.toList());
        if (values.isEmpty()) return 0;
        double index = probability * (values.size() - 1);
        int lower = (int) Math.floor(index);
        int upper = (int) Math.ceil(index);
        if (lower == upper) return values.get(lower);
        return values.get(lower) + (values.get(upper) - values.get(lower)) * (index - lower);
    }

    private double average(List<Double> values) {
        return values.stream().mapToDouble(Double::doubleValue).average().orElse(0);
    }

    private double std(List<Double> values, double mean) {
        if (values.size() < 2) return 0;
        double square = values.stream().mapToDouble(value -> (value - mean) * (value - mean)).sum();
        return Math.sqrt(square / values.size());
    }

    private double number(Integer value) {
        return value == null ? 0 : value.doubleValue();
    }

    private BigDecimal decimal(Integer value) {
        return value == null ? null : BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }

    private String industryKey(QuantCandidateVO item) {
        if (item != null && "ETF".equalsIgnoreCase(item.getSecurityType())) return "ETF";
        return item == null ? "行业待补充" : StringUtils.defaultIfBlank(item.getIndustryName(), "行业待补充").trim();
    }

    private boolean isIndustryMissing(String industry) {
        return StringUtils.isBlank(industry) || "行业待补充".equals(industry) || "ETF".equals(industry);
    }
}
