package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorLayerValidationRunEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantFactorRecommendationResultVO;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantFactorRecommendationServiceTest {

    private final QuantFactorRecommendationService service = new QuantFactorRecommendationService();

    @Test
    void dynamicWeightEvidenceMustMatchActiveStrategyVersion() {
        QuantFactorLayerValidationRunEntity otherVersion = run(12L);

        assertNull(service.latestDynamicWeightEvidence(Arrays.asList(otherVersion), 13L));
        assertNotNull(service.latestDynamicWeightEvidence(Arrays.asList(otherVersion), 12L));
    }

    @Test
    void unversionedConfigCannotConsumeVersionedEvidence() {
        assertNull(service.latestDynamicWeightEvidence(Arrays.asList(run(12L)), null));
        assertNotNull(service.latestDynamicWeightEvidence(Arrays.asList(run(null)), null));
    }

    @Test
    void observationCandidateRequiresAllThreeValidationGates() {
        QuantFactorRecommendationResultVO result = new QuantFactorRecommendationResultVO();
        result.setRecommendationAvailable(true);
        result.setTrainingQualified(true);
        result.setFixedHoldoutQualified(true);
        result.setWalkForwardQualified(false);
        assertFalse(service.canGenerateObservationCandidates(result));

        result.setWalkForwardQualified(true);
        assertTrue(service.canGenerateObservationCandidates(result));

        result.setTrainingQualified(false);
        assertFalse(service.canGenerateObservationCandidates(result));

        result.setTrainingQualified(true);
        result.setFixedHoldoutQualified(false);
        assertFalse(service.canGenerateObservationCandidates(result));
    }

    @Test
    void recommendationCountUsesRuntimeCompatibleTypedJsonArrayParsing() {
        Integer count = ReflectionTestUtils.invokeMethod(
                service, "countRecommendations", "[{\"name\":\"稳健\"},{\"name\":\"进攻\"}]");

        assertEquals(Integer.valueOf(2), count);
    }

    private QuantFactorLayerValidationRunEntity run(Long strategyVersionId) {
        FactorLayerValidationResultVO result = new FactorLayerValidationResultVO();
        FactorLayerValidationResultVO.FactorLayerItemVO factor = new FactorLayerValidationResultVO.FactorLayerItemVO();
        factor.setFactorCode("TREND");
        factor.setRankIcWindows(new ArrayList<>());
        FactorLayerValidationResultVO.RankIcWindowVO window = new FactorLayerValidationResultVO.RankIcWindowVO();
        window.setWindowDays(60);
        window.setValidDateCount(60);
        factor.getRankIcWindows().add(window);
        result.getFactors().add(factor);

        QuantFactorLayerValidationRunEntity entity = new QuantFactorLayerValidationRunEntity();
        entity.setStrategyVersionId(strategyVersionId);
        entity.setResultJson(JSON.toJSONString(result));
        return entity;
    }
}
