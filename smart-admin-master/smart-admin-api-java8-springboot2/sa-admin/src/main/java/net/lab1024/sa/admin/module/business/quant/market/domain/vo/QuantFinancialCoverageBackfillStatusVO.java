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
    /** 已处理队列占比，便于前端判断任务是否接近收敛。 */
    private BigDecimal progressPct;
    /** 当前队列中尚未处理的标的数量。 */
    private int remainingCount;
    /** 根据当前处理速度估算的剩余秒数；任务未运行或样本不足时为空。 */
    private Long estimatedRemainingSeconds;
    /** NOT_STARTED/RUNNING/TARGET_REACHED/COMPLETED_WITH_FAILURES/STOPPED/NO_DATA。 */
    private String phase;
    private boolean targetReached;
    private String currentSymbol;
    private String currentSecurityName;
    private String message;
    private String lastError;
    private LocalDateTime startTime;
    private LocalDateTime finishTime;
}
