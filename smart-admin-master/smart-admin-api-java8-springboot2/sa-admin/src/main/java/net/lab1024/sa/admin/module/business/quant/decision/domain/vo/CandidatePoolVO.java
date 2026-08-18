package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class CandidatePoolVO {
    private String mode;
    private LocalDate quoteDate;
    private LocalDateTime realtimeQuoteTime;
    private LocalDateTime generatedTime;
    private Integer totalUniverseCount;
    private Integer localDataSecurityCount;
    private BigDecimal coveragePct;
    private Boolean fullMarketComparable;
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
    private Integer closeQualifiedCount;
    private Integer realtimeRequestedCount;
    private Integer realtimeAvailableCount;
    private Integer realtimeDelayedCount;
    private Boolean intradayAvailable;
    private Boolean fundFlowAvailable;
    private String scanScope;
    private String dataNote;
    /** 候选池本次扫描是否允许被解释为新增买入候选。 */
    private Boolean buyAllowed;
    /** 统一门禁关闭或账户风控阻断原因。 */
    private String buyBlockReason;
    private List<String> diagnostics = new ArrayList<>();
    private List<QuantCandidateVO> candidates = new ArrayList<>();
}
