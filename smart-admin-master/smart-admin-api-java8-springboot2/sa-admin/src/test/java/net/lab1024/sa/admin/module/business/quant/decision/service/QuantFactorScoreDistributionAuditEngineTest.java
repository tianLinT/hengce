package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantFactorScoreDistributionAuditEngineTest {

    private final QuantFactorScoreDistributionAuditEngine engine =
            new QuantFactorScoreDistributionAuditEngine();

    @Test
    void shouldSeparateHealthyVarianceSaturationCoverageAndRangeRisks() {
        List<Map<String, Integer>> scores = new ArrayList<>();
        List<Map<String, Integer>> maxima = new ArrayList<>();
        for (int index = 0; index < 200; index++) {
            Map<String, Integer> row = new LinkedHashMap<>();
            Map<String, Integer> maximum = new LinkedHashMap<>();
            row.put("TREND", 10 + index % 81);
            row.put("MOMENTUM", 50);
            row.put("VOLUME", index % 2 == 0 ? 0 : 100);
            row.put("RISK", index == 0 ? 120 : 20 + index % 61);
            if (index < 120) row.put("STABILITY", 20 + index % 61);
            for (String code : row.keySet()) maximum.put(code, 100);
            scores.add(row);
            maxima.add(maximum);
        }

        List<FactorLayerValidationResultVO.FactorScoreDistributionAuditVO> result =
                engine.audit(scores, maxima);

        assertEquals("HEALTHY", find(result, "TREND").getStatus());
        assertEquals("LOW_VARIANCE", find(result, "MOMENTUM").getStatus());
        assertEquals("SATURATED", find(result, "VOLUME").getStatus());
        assertEquals("INVALID_RANGE", find(result, "RISK").getStatus());
        assertEquals("LOW_COVERAGE", find(result, "STABILITY").getStatus());
        assertEquals("INSUFFICIENT", find(result, "FUNDAMENTAL").getStatus());
        assertEquals(120, find(result, "STABILITY").getAvailableObservationCount());
        assertEquals(80, find(result, "STABILITY").getMissingObservationCount());
        assertEquals(1, find(result, "RISK").getInvalidRangeCount());
        assertTrue(find(result, "TREND").getP95ScorePct()
                .compareTo(find(result, "TREND").getP05ScorePct()) > 0);
    }

    @Test
    void invalidRangeMustNotBeHiddenBySmallSampleStatus() {
        Map<String, Integer> score = new LinkedHashMap<>();
        Map<String, Integer> maximum = new LinkedHashMap<>();
        score.put("TREND", -1);
        maximum.put("TREND", 100);

        FactorLayerValidationResultVO.FactorScoreDistributionAuditVO result = find(
                engine.audit(java.util.Collections.singletonList(score),
                        java.util.Collections.singletonList(maximum)), "TREND");

        assertEquals("INVALID_RANGE", result.getStatus());
        assertEquals(1, result.getInvalidRangeCount());
    }

    private FactorLayerValidationResultVO.FactorScoreDistributionAuditVO find(
            List<FactorLayerValidationResultVO.FactorScoreDistributionAuditVO> source, String code) {
        return source.stream().filter(item -> code.equals(item.getFactorCode()))
                .findFirst().orElseThrow(AssertionError::new);
    }
}
