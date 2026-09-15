package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 全量日K质量巡检的后台进度。 */
@Data
public class KlineQualityCheckStatusVO {
    private boolean running;
    private int totalCount;
    private int completedCount;
    private int completeCount;
    private int missingLatestCount;
    private int middleGapCount;
    private int insufficientHistoryCount;
    private int anomalyCount;
    private int noCalendarCount;
    private int failedCount;
    private BigDecimal progressPct;
    private String currentSecurity;
    private String message;
    private String lastError;
    private LocalDateTime startTime;
    private LocalDateTime finishTime;
}
