package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class CandidatePoolVO {
    private LocalDate quoteDate;
    private LocalDateTime generatedTime;
    private Integer localDataSecurityCount;
    private Integer dataQualityExcludedCount;
    private Integer scannedCount;
    private Integer qualifiedCount;
    private Integer insufficientHistoryCount;
    private Integer staleQuoteCount;
    private Integer excludedNameCount;
    private Integer lowLiquidityCount;
    private Integer insufficientMetricCount;
    private Integer belowScoreCount;
    private Integer highestScore;
    private Boolean fundFlowAvailable;
    private String scanScope;
    private String dataNote;
    private List<String> diagnostics = new ArrayList<>();
    private List<QuantCandidateVO> candidates = new ArrayList<>();
}
