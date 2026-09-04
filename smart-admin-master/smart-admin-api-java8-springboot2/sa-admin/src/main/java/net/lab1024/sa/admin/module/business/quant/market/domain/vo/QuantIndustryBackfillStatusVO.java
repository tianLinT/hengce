package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 历史行业快照后台回填状态。 */
@Data
public class QuantIndustryBackfillStatusVO {
    private boolean running;
    private boolean stopRequested;
    private LocalDate rangeStart;
    private LocalDate rangeEnd;
    private int stepMonths;
    private int totalSnapshots;
    private int processedSnapshots;
    private int successSnapshots;
    private int failedSnapshots;
    private int progressPct;
    private int writtenRows;
    private LocalDate currentSnapshotDate;
    private String lastError;
    private String message;
    private LocalDateTime startTime;
    private LocalDateTime finishTime;
}
