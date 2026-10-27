package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 概念板块成分同步状态，不代表概念数据质量已经达标。 */
@Data
public class QuantConceptSyncStatusVO {
    private Long taskId;
    private String taskStatus;
    private LocalDate snapshotDate;
    private Integer totalConceptCount = 0;
    private Integer processedConceptCount = 0;
    private Integer successConceptCount = 0;
    private Integer failedConceptCount = 0;
    private Integer constituentCount = 0;
    private String currentConcept;
    private String lastError;
    private String message;
    private LocalDateTime startTime;
    private LocalDateTime finishTime;
    private Boolean running;
    private Boolean paused;
    private Boolean canResume;
    private Boolean canRetry;
}
