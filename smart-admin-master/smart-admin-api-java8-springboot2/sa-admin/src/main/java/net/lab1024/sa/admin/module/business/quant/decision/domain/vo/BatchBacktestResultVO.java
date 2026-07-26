package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Data
public class BatchBacktestResultVO {
    private Integer testedCount;
    private Integer successCount;
    private Integer skippedCount;
    private Integer dataQualitySkippedCount;
    private String dataQualityNote;
    private Integer profitableCount;
    private Integer outperformCount;
    private BigDecimal outperformRatePct;
    private BigDecimal averageStrategyReturnPct;
    private BigDecimal averageBenchmarkReturnPct;
    private BigDecimal averageExcessReturnPct;
    private BigDecimal averageMaxDrawdownPct;
    private BigDecimal profitableRatePct;
    private BigDecimal medianStrategyReturnPct;
    private BigDecimal medianMaxDrawdownPct;
    private BigDecimal trimmedAverageStrategyReturnPct;
    private BigDecimal bestStrategyReturnPct;
    private BigDecimal worstStrategyReturnPct;
    private BigDecimal profitFactor;
    private BigDecimal averageHoldingDays;
    private Integer noTradeCount;
    private Boolean qualified;
    private List<String> qualificationNotes = new ArrayList<>();
    private List<StrategyAdjustmentSuggestionVO> adjustmentSuggestions = new ArrayList<>();
    private List<BatchBacktestItemVO> items = new ArrayList<>();
}
