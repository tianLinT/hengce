package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class QuantMarketCapBackfillStatusVO {
    private boolean running;
    private boolean pauseRequested;
    private boolean paused;
    private boolean canResume;
    private boolean canRetry;
    private int requestedCount;
    private int totalCount;
    private int processedCount;
    private int successCount;
    private int failedCount;
    private int retryableFailureCount;
    private int skippedCount;
    private int writtenRows;
    private int progressPct;
    private String currentSymbol;
    private String message;
    private String lastError;
    private LocalDateTime startTime;
    private LocalDateTime finishTime;
    private List<String> recentFailures = new ArrayList<>();
    private List<String> recentSkips = new ArrayList<>();
    private QuantMarketCapCoverageVO coverage;
}
