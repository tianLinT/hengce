package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.form.FactorLayerValidationForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantFactorExperimentContextFactoryTest {

    @Test
    void contextMustFreezeVersionDatesCostAndExperimentParameters() {
        FactorLayerValidationForm form = new FactorLayerValidationForm();
        form.setStrategyVersionId(17L);
        form.setStartDate(LocalDate.of(2022, 1, 1));
        form.setEndDate(LocalDate.of(2026, 10, 26));
        form.setRoundTripCostRate(new BigDecimal("0.0040"));
        FactorLayerValidationResultVO result = new FactorLayerValidationResultVO();
        result.setMethodVersion("CROSS_SECTION_TEST");
        result.setStrategyVersionId(17L);
        result.setStrategyVersionName("研究版本17");
        result.setFactorConfigFingerprint("fp-17");
        result.setWalkForwardValidation(new FactorLayerValidationResultVO.WalkForwardValidationVO());
        result.setTechnicalChallengerValidation(
                new FactorLayerValidationResultVO.TechnicalChallengerValidationVO());
        LocalDate cutoff = LocalDate.of(2026, 10, 26);
        LocalDate requestedEnd = LocalDate.of(2026, 10, 27);
        LocalDateTime started = LocalDateTime.of(2026, 10, 29, 14, 58, 30);
        LocalDateTime generated = LocalDateTime.of(2026, 10, 29, 15, 0);

        FactorLayerValidationResultVO.ExperimentContextVO context =
                QuantFactorExperimentContextFactory.build(form, result, form.getStartDate(), requestedEnd,
                        cutoff, started, generated);

        assertEquals(QuantFactorExperimentContextFactory.PROTOCOL_VERSION, context.getProtocolVersion());
        assertEquals("fp-17", context.getFactorConfigFingerprint());
        assertEquals(requestedEnd, context.getRequestedEndDate());
        assertEquals(form.getEndDate(), context.getEffectiveEndDate());
        assertEquals(cutoff, context.getDataCutoffDate());
        assertEquals(started, context.getExecutionStartedTime());
        assertEquals(generated, context.getExecutionCompletedTime());
        assertEquals(Long.valueOf(90000L), context.getExecutionDurationMillis());
        assertEquals(generated, context.getGeneratedTime());
        assertEquals(new BigDecimal("0.0040"), context.getParameterSnapshot().get("roundTripCostRate"));
        assertTrue(context.getExperimentTypes().contains("PARAMETER_SENSITIVITY"));
        assertTrue(context.getExperimentTypes().contains("WALK_FORWARD"));
        assertTrue(context.getExperimentTypes().contains("TECHNICAL_CHALLENGER"));
    }
}
