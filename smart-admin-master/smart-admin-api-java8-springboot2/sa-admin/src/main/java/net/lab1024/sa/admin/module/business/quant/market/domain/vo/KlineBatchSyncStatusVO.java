package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class KlineBatchSyncStatusVO {
    private Long taskId;
    private String taskType;
    private Boolean running;
    private Integer total;
    private Integer processed;
    private Integer success;
    private Integer failed;
    private Integer skipped;
    private Integer pending;
    private Long estimatedRemainingSeconds;
    private String currentSecurity;
    private String message;
    private LocalDateTime startTime;
    private LocalDateTime finishTime;
}
