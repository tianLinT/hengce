package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 标准财务指标覆盖补齐任务状态。 */
@Data
public class QuantFinancialCoverageBackfillStatusVO {
    private boolean running;
    private boolean stopRequested;
    private int listedStockCount;
    private int initialCoveredStockCount;
    private int coveredStockCount;
    private int targetCoveredStockCount;
    private BigDecimal coveragePct;
    private BigDecimal targetCoveragePct;
    private int totalCount;
    private int processedCount;
    private int successCount;
    private int failedCount;
    private int consecutiveFailureCount;
    private String currentSymbol;
    private String currentSecurityName;
    private String message;
    private String lastError;
    private LocalDateTime startTime;
    private LocalDateTime finishTime;
}
