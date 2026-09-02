package net.lab1024.sa.admin.module.business.quant.decision.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class QuantFactorLayerValidationServiceTest {

    private final QuantFactorLayerValidationService service = new QuantFactorLayerValidationService();

    @Test
    void shouldRouteFundamentalModelsToIndependentDiagnosticSegments() {
        assertEquals("FUNDAMENTAL_FINANCIAL",
                service.fundamentalSegmentCode(QuantFundamentalFactorScorer.MODEL_FINANCIAL));
        assertEquals("FUNDAMENTAL_ORDINARY",
                service.fundamentalSegmentCode(QuantFundamentalFactorScorer.MODEL_ORDINARY));
        assertNull(service.fundamentalSegmentCode(null));
        assertNull(service.fundamentalSegmentCode("UNKNOWN"));
    }
}
