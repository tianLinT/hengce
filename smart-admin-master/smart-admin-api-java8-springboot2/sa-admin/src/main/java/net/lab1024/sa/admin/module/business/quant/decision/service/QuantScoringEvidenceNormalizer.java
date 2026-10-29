package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantCandidateVO;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 统一正式候选与研究验证的六因子证据归一化口径。 */
public final class QuantScoringEvidenceNormalizer {

    private static final List<String> FACTOR_CODES = Arrays.asList(
            "TREND", "MOMENTUM", "VOLUME", "RISK", "STABILITY", "FUNDAMENTAL");

    private QuantScoringEvidenceNormalizer() {
    }

    public static Map<String, Integer> fromCandidate(QuantCandidateVO candidate) {
        Map<String, Integer> result = new LinkedHashMap<>();
        if (candidate == null) return result;
        put(result, "TREND", candidate.getTrendScore(), candidate.getTrendMaxScore());
        put(result, "MOMENTUM", candidate.getMomentumScore(), candidate.getMomentumMaxScore());
        put(result, "VOLUME", candidate.getVolumeScore(), candidate.getVolumeMaxScore());
        put(result, "RISK", candidate.getRiskScore(), candidate.getRiskMaxScore());
        put(result, "STABILITY", candidate.getStabilityScore(), candidate.getStabilityMaxScore());
        put(result, "FUNDAMENTAL", candidate.getFundamentalScore(), candidate.getFundamentalMaxScore());
        return result;
    }

    public static Map<String, Integer> fromRawScores(Map<String, Integer> scores,
                                                      Map<String, Integer> maximums) {
        Map<String, Integer> result = new LinkedHashMap<>();
        if (scores == null || maximums == null) return result;
        for (String code : FACTOR_CODES) put(result, code, scores.get(code), maximums.get(code));
        return result;
    }

    private static void put(Map<String, Integer> target, String code, Integer score, Integer maximum) {
        if (score == null || maximum == null || maximum <= 0) return;
        int value = (int) Math.round(score * 100D / maximum);
        target.put(code, Math.max(0, Math.min(100, value)));
    }
}
