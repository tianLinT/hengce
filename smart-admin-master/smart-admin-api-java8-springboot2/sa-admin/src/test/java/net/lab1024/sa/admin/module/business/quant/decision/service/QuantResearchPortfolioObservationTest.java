package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantResearchPortfolioSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.ResearchPortfolioObservationVO;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class QuantResearchPortfolioObservationTest {

    @Test
    void summaryMustAuditTurnoverConcentrationAndMaturityWithoutCreatingOrders() {
        QuantFactorLayerValidationService service = new QuantFactorLayerValidationService();
        LocalDate first = LocalDate.of(2026, 9, 1);
        LocalDate second = LocalDate.of(2026, 9, 2);
        List<QuantResearchPortfolioSnapshotEntity> rows = Arrays.asList(
                row(first, 1L, "银行", 1, "0.10", "0.04", null, "PARTIAL"),
                row(first, 2L, "银行", 2, "0.20", "0.06", null, "PARTIAL"),
                row(second, 2L, "银行", 1, "0.30", "0.08", "0.12", "MATURE"),
                row(second, 3L, "医药", 2, null, null, null, "PENDING"));

        ResearchPortfolioObservationVO summary = ReflectionTestUtils.invokeMethod(
                service, "researchPortfolioSummary", "FROZEN_RESEARCH_PORTFOLIO_V1", rows);

        assertEquals(2, summary.getPortfolioDateCount());
        assertEquals(4, summary.getSelectionCount());
        assertEquals(new BigDecimal("50.00"), summary.getAverageTurnoverPct());
        assertEquals(new BigDecimal("100.00"), summary.getMaximumIndustryConcentrationPct());
        assertEquals(1, summary.getPendingSelectionCount());
        assertEquals(2, summary.getPartiallyMatureSelectionCount());
        assertEquals(1, summary.getFullyMatureSelectionCount());
        assertEquals(new BigDecimal("20.00"), summary.getHorizons().get(0).getAverageGrossReturnPct());
        assertEquals(new BigDecimal("6.00"), summary.getHorizons().get(0).getAverageRelativeReturnPct());
        assertEquals(2, summary.getLatestSelections().size());
        assertFalse(summary.getOrdersCreated());
    }

    private QuantResearchPortfolioSnapshotEntity row(LocalDate date, Long securityId, String industry,
                                                       int rank, String return5, String relative5,
                                                       String return20, String status) {
        QuantResearchPortfolioSnapshotEntity row = new QuantResearchPortfolioSnapshotEntity();
        row.setScoreDate(date);
        row.setSecurityId(securityId);
        row.setIndustryName(industry);
        row.setRankNo(rank);
        row.setSymbol(String.valueOf(securityId));
        row.setCandidateScore(80 - rank);
        row.setForward5ReturnPct(decimal(return5));
        row.setForward5RelativePct(decimal(relative5));
        row.setForward10ReturnPct(decimal(return5));
        row.setForward10RelativePct(decimal(relative5));
        row.setForward20ReturnPct(decimal(return20));
        row.setOutcomeStatus(status);
        return row;
    }

    private BigDecimal decimal(String value) {
        return value == null ? null : new BigDecimal(value);
    }
}
