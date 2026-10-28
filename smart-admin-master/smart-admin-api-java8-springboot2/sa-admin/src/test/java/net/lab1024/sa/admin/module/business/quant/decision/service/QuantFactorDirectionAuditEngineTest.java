package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuantFactorDirectionAuditEngineTest {

    private final QuantFactorDirectionAuditEngine engine = new QuantFactorDirectionAuditEngine();

    @Test
    void shouldSeparateConsistentMixedNegativeAndInsufficientFactors() {
        List<FactorLayerValidationResultVO.HorizonValidationVO> horizons = Arrays.asList(
                horizon(5,
                        factor("TREND", "0.05", "1.20", 60, "0.04"),
                        factor("MOMENTUM", "0.03", "0.80", 60, "0.02"),
                        factor("VOLUME", "-0.04", "-0.90", 60, "-0.03"),
                        factor("RISK", "0.02", "0.30", 20, "0.01")),
                horizon(10,
                        factor("TREND", "0.04", "0.90", 60, "0.03"),
                        factor("MOMENTUM", "-0.02", "0.50", 60, "-0.01"),
                        factor("VOLUME", "-0.03", "-0.60", 60, "-0.02"),
                        factor("RISK", "0.01", "0.20", 20, "0.01")),
                horizon(20,
                        factor("TREND", "0.03", "0.70", 60, "0.02"),
                        factor("MOMENTUM", "0.01", "0.40", 60, "0.01"),
                        factor("VOLUME", "-0.02", "-0.40", 60, "-0.01")));

        List<FactorLayerValidationResultVO.FactorDirectionAuditVO> result = engine.audit(horizons);

        assertEquals("CONSISTENT_POSITIVE", find(result, "TREND").getStatus());
        assertEquals("MIXED", find(result, "MOMENTUM").getStatus());
        assertEquals("NEGATIVE", find(result, "VOLUME").getStatus());
        assertEquals("INSUFFICIENT", find(result, "RISK").getStatus());
        assertEquals("INSUFFICIENT", find(result, "FUNDAMENTAL").getStatus());
        assertTrue(find(result, "TREND").getWeightIncreaseAllowed());
        assertFalse(find(result, "MOMENTUM").getWeightIncreaseAllowed());
        assertFalse(find(result, "VOLUME").getWeightIncreaseAllowed());
        assertFalse(find(result, "RISK").getWeightIncreaseAllowed());
        assertEquals("POSITIVE", find(result, "TREND").getDiagnosticStatus());
        assertEquals("CONSISTENT_POSITIVE", find(result, "TREND").getDirectionConsistency());
        assertEquals(new BigDecimal("0.0300"), find(result, "TREND").getRecentRankIcMean());
        assertEquals(new BigDecimal("0.0400"), find(result, "TREND").getLongTermRankIcMean());
        assertEquals("INEFFECTIVE", find(result, "MOMENTUM").getDiagnosticStatus());
        assertEquals("WEAK", find(result, "MOMENTUM").getDirectionConsistency());
        assertEquals("REVERSED", find(result, "VOLUME").getDiagnosticStatus());
        assertEquals("CONSISTENT_NEGATIVE", find(result, "VOLUME").getDirectionConsistency());
        assertEquals("INSUFFICIENT", find(result, "RISK").getDiagnosticStatus());
        assertEquals("CONSISTENT_ECONOMIC", find(result, "VOLUME").getReversalStatus());
        assertEquals(3, find(result, "VOLUME").getReversalQualifiedHorizonCount());
        assertEquals("NOT_ECONOMIC", find(result, "TREND").getReversalStatus());
        assertEquals("NOT_EVALUATED", find(result, "RISK").getReversalStatus());
    }

    private FactorLayerValidationResultVO.HorizonValidationVO horizon(
            int holdingDays, FactorLayerValidationResultVO.FactorLayerItemVO... factors) {
        FactorLayerValidationResultVO.HorizonValidationVO result = new FactorLayerValidationResultVO.HorizonValidationVO();
        result.setHoldingDays(holdingDays);
        result.setFactors(Arrays.asList(factors));
        return result;
    }

    private FactorLayerValidationResultVO.FactorLayerItemVO factor(
            String code, String rankIc, String spread, int validDates, String recentRankIc) {
        FactorLayerValidationResultVO.FactorLayerItemVO result = new FactorLayerValidationResultVO.FactorLayerItemVO();
        result.setFactorCode(code);
        result.setFactorName(code);
        result.setObservationCount(600);
        result.setValidDateCount(validDates);
        result.setRankIcMean(new BigDecimal(rankIc));
        result.setNetSpreadPct(new BigDecimal(spread));
        result.setSpreadPct(new BigDecimal(spread));
        result.setTransactionCostPct(BigDecimal.ZERO);
        FactorLayerValidationResultVO.RankIcWindowVO recentWindow = new FactorLayerValidationResultVO.RankIcWindowVO();
        recentWindow.setWindowDays(60);
        recentWindow.setValidDateCount(validDates);
        recentWindow.setRankIcMean(new BigDecimal(recentRankIc));
        FactorLayerValidationResultVO.RankIcWindowVO longTermWindow = new FactorLayerValidationResultVO.RankIcWindowVO();
        longTermWindow.setWindowDays(252);
        longTermWindow.setValidDateCount(180);
        longTermWindow.setRankIcMean(new BigDecimal(rankIc));
        result.setRankIcWindows(Arrays.asList(recentWindow, longTermWindow));
        return result;
    }

    private FactorLayerValidationResultVO.FactorDirectionAuditVO find(
            List<FactorLayerValidationResultVO.FactorDirectionAuditVO> source, String code) {
        return source.stream().filter(item -> code.equals(item.getFactorCode())).findFirst().orElseThrow(AssertionError::new);
    }
}
