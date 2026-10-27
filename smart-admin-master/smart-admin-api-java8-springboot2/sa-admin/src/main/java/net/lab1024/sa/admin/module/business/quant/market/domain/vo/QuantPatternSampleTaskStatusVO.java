package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.time.LocalDateTime;

/** 行业均衡形态验证任务状态。 */
@Data
public class QuantPatternSampleTaskStatusVO {
    private Long taskId;
    private Boolean running;
    private Boolean paused;
    private Boolean canResume;
    private Boolean canRetry;
    private Integer totalCount;
    private Integer processedCount;
    private Integer successCount;
    private Integer failedCount;
    private Integer skippedCount;
    private String taskStatus;
    private String currentSymbol;
    private String message;
    private String lastError;
    private LocalDateTime startTime;
    private LocalDateTime finishTime;
    private LocalDateTime updateTime;
}
