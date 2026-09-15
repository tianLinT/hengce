package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 历史ST状态后台回填进度。 */
@Data
public class QuantSecurityStatusBackfillStatusVO {
    private boolean running;
    private boolean pauseRequested;
    private boolean paused;
    private boolean canResume;
    private boolean canRetry;
    private LocalDate rangeStart;
    private LocalDate rangeEnd;
    private int totalCount;
    private int processedCount;
    private int successCount;
    private int failedCount;
    private int baostockSuccessCount;
    private int szseSuccessCount;
    private int sseSuccessCount;
    private int fallbackUnsupportedMarketCount;
    private int officialExitCount;
    private int skippedCoveredCount;
    private int writtenRows;
    private int progressPct;
    private int consecutiveInfrastructureFailures;
    private BigDecimal coveragePct = BigDecimal.ZERO;
    private String currentSymbol;
    private String lastError;
    private String message;
    private LocalDateTime startTime;
    private LocalDateTime finishTime;
}
