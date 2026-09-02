package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class QuantFactorLayerValidationJsonTest {

    @Test
    void repeatedFactorReferencesMustProduceStrictJsonWithoutFastjsonRefs() throws Exception {
        FactorLayerValidationResultVO.FactorLayerItemVO total = new FactorLayerValidationResultVO.FactorLayerItemVO();
        total.setFactorCode("TOTAL");
        total.setConclusion("\u6301\u7eed\u63d0\u9ad8\u8be5\u56e0\u5b50\u6743\u91cd");
        List<FactorLayerValidationResultVO.FactorLayerItemVO> factors = new ArrayList<>();
        factors.add(total);

        FactorLayerValidationResultVO.HorizonValidationVO horizon = new FactorLayerValidationResultVO.HorizonValidationVO();
        horizon.setHoldingDays(5);
        horizon.setFactors(factors);

        FactorLayerValidationResultVO result = new FactorLayerValidationResultVO();
        result.setMethodVersion("CROSS_SECTION_V2");
        result.setFactors(factors);
        result.getHorizonResults().add(horizon);

        String json = new QuantFactorLayerValidationService().serializeResultJson(result);
        JsonNode root = new ObjectMapper().readTree(json);

        assertFalse(json.contains("\"$ref\""));
        assertEquals("TOTAL", root.path("factors").get(0).path("factorCode").asText());
        assertEquals("TOTAL", root.path("horizonResults").get(0).path("factors").get(0).path("factorCode").asText());
    }
}