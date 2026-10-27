package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Audit summary for the frozen champion's research-only daily portfolio. */
@Data
public class ResearchPortfolioObservationVO {
    private String protocolVersion;
    private Boolean researchOnly = true;
    private Boolean ordersCreated = false;
    private Integer portfolioDateCount;
    private Integer selectionCount;
    private LocalDate observationStartDate;
    private LocalDate observationEndDate;
    private BigDecimal averageTurnoverPct;
    private BigDecimal maximumIndustryConcentrationPct;
    private Integer pendingSelectionCount;
    private Integer partiallyMatureSelectionCount;
    private Integer fullyMatureSelectionCount;
    private List<HorizonSummaryVO> horizons = new ArrayList<>();
    private List<SelectionVO> latestSelections = new ArrayList<>();

    @Data
    public static class HorizonSummaryVO {
        private Integer holdingDays;
        private Integer matureDateCount;
        private Integer matureSelectionCount;
        private BigDecimal averageGrossReturnPct;
        private BigDecimal averageRelativeReturnPct;
    }

    @Data
    public static class SelectionVO {
        private LocalDate scoreDate;
        private Integer rankNo;
        private String symbol;
        private String securityName;
        private String industryName;
        private Integer candidateScore;
        private BigDecimal referenceClose;
        private String outcomeStatus;
        private BigDecimal forward5ReturnPct;
        private BigDecimal forward10ReturnPct;
        private BigDecimal forward20ReturnPct;
    }
}
