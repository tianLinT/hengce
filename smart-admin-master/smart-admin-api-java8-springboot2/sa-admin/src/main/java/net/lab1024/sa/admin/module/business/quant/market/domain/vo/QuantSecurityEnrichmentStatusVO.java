package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.time.LocalDateTime;

/** 官方标的资料后台补全任务状态。 */
@Data
public class QuantSecurityEnrichmentStatusVO {
    private boolean running;
    private boolean paused;
    private boolean canResume;
    private boolean canRetry;
    private int totalCount;
    private int processedCount;
    private int successCount;
    private int failedCount;
    private int updatedCount;
    private int historyRowCount;
    private String currentSymbol;
    private String message;
    private String lastError;
    private LocalDateTime startTime;
    private LocalDateTime finishTime;
}
