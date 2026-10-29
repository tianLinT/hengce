package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** 本地挑战者模型训练任务状态。 */
@Data
public class QuantMlTrainingStatusVO {
    private boolean enabled;
    private boolean available;
    private String unavailableReason;
    private boolean running;
    private boolean success;
    /** IDLE / RUNNING / TIMEOUT / SUCCESS / FAILED / PAUSED。 */
    private String status;
    private Integer maxRunMinutes;
    private String mode;
    private LocalDate startDate;
    private LocalDate endDate;
    private LocalDateTime startTime;
    private LocalDateTime finishTime;
    private Integer exitCode;
    private String message;
    private String artifactType;
    private String artifactFileName;
    private boolean artifactDownloadable;
    private boolean artifactImportable;
    private String validationSummary;
    private List<String> logs = new ArrayList<>();
}
