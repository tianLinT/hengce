package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantCandidateVO;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class QuantScoringEvidenceNormalizerTest {

    @Test
    void candidateAndResearchRawScoresMustProduceSameNormalizedEvidence() {
        QuantCandidateVO candidate = new QuantCandidateVO();
        candidate.setTrendScore(12); candidate.setTrendMaxScore(20);
        candidate.setMomentumScore(8); candidate.setMomentumMaxScore(10);
        candidate.setVolumeScore(3); candidate.setVolumeMaxScore(10);
        candidate.setRiskScore(9); candidate.setRiskMaxScore(15);
        candidate.setStabilityScore(5); candidate.setStabilityMaxScore(10);
        candidate.setFundamentalScore(7); candidate.setFundamentalMaxScore(10);

        Map<String, Integer> raw = new LinkedHashMap<>();
        Map<String, Integer> maximums = new LinkedHashMap<>();
        raw.put("TREND", 18); maximums.put("TREND", 30);
        raw.put("MOMENTUM", 16); maximums.put("MOMENTUM", 20);
        raw.put("VOLUME", 9); maximums.put("VOLUME", 30);
        raw.put("RISK", 12); maximums.put("RISK", 20);
        raw.put("STABILITY", 10); maximums.put("STABILITY", 20);
        raw.put("FUNDAMENTAL", 70); maximums.put("FUNDAMENTAL", 100);

        assertEquals(QuantScoringEvidenceNormalizer.fromCandidate(candidate),
                QuantScoringEvidenceNormalizer.fromRawScores(raw, maximums));
    }
}
