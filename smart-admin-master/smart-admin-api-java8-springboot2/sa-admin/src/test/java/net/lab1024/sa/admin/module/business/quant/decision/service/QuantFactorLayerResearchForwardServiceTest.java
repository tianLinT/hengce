package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantFactorLayerValidationRunDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorLayerValidationRunEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class QuantFactorLayerResearchForwardServiceTest {

    @Test
    void latestBaselineMustSkipMalformedAndOlderProtocols() {
        QuantFactorLayerValidationService service = new QuantFactorLayerValidationService();
        QuantFactorLayerValidationRunDao runDao = mock(QuantFactorLayerValidationRunDao.class);
        ReflectionTestUtils.setField(service, "validationRunDao", runDao);

        QuantFactorLayerValidationRunEntity malformed = run(33L, "not-json");
        QuantFactorLayerValidationRunEntity older = run(32L, resultJson("CROSS_SECTION_V30", true));
        QuantFactorLayerValidationRunEntity current = run(30L,
                resultJson(QuantFactorLayerValidationService.METHOD_VERSION, true));
        when(runDao.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(malformed, older, current));

        QuantFactorLayerValidationRunEntity selected = service.latestCurrentProtocolBaseline(7L);

        assertEquals(30L, selected.getRunId().longValue());
    }

    @Test
    void baselineWithoutTechnicalChampionMustNotBeSelected() {
        QuantFactorLayerValidationService service = new QuantFactorLayerValidationService();
        QuantFactorLayerValidationRunDao runDao = mock(QuantFactorLayerValidationRunDao.class);
        ReflectionTestUtils.setField(service, "validationRunDao", runDao);
        when(runDao.selectList(any(Wrapper.class))).thenReturn(Arrays.asList(
                run(31L, resultJson(QuantFactorLayerValidationService.METHOD_VERSION, false))));

        assertNull(service.latestCurrentProtocolBaseline(7L));
    }

    private QuantFactorLayerValidationRunEntity run(Long runId, String resultJson) {
        QuantFactorLayerValidationRunEntity result = new QuantFactorLayerValidationRunEntity();
        result.setRunId(runId);
        result.setResultJson(resultJson);
        return result;
    }

    private String resultJson(String methodVersion, boolean includeTechnicalChampion) {
        FactorLayerValidationResultVO result = new FactorLayerValidationResultVO();
        result.setMethodVersion(methodVersion);
        if (includeTechnicalChampion) {
            result.setTechnicalChallengerValidation(
                    new FactorLayerValidationResultVO.TechnicalChallengerValidationVO());
        }
        return JSON.toJSONString(result);
    }
}
