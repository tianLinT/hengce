package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalDate;

/** 标准财务指标覆盖补齐任务状态。 */
@Data
public class QuantFinancialCoverageBackfillStatusVO {
    private boolean running;
    /** true表示重新抓取全部在市股票的历史报告期，而非只补当前覆盖缺口。 */
    private boolean historicalMode;
    /** true表示仅补齐targetReportDate报告期，使用全市场批量接口而非逐股扫描。 */
    private boolean reportPeriodMode;
    private LocalDate targetReportDate;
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
    /** 上游返回的财务表为空。 */
    private int emptyDataCount;
    /** 有财务表，但标准化后不足两项有效指标。 */
    private int insufficientMetricCount;
    /** 财务数据已返回，但未成功保存到标准化表。 */
    private int storageFailureCount;
    /** 请求本地财务服务失败。 */
    private int requestFailureCount;
    /** 已处理队列占比，便于前端判断任务是否接近收敛。 */
    private BigDecimal progressPct;
    /** 距离目标覆盖率仍需成功补齐的标的数量。 */
    private int remainingCount;
    /** 根据当前处理速度估算的剩余秒数；任务未运行或样本不足时为空。 */
    private Long estimatedRemainingSeconds;
    /** NOT_STARTED/RUNNING/TARGET_REACHED/DATABASE_UNAVAILABLE/COMPLETED_WITH_FAILURES/STOPPED/NO_DATA。 */
    private String phase;
    private boolean targetReached;
    private String currentSymbol;
    private String currentSecurityName;
    private String message;
    private String lastError;
    private LocalDateTime startTime;
    private LocalDateTime finishTime;
}
