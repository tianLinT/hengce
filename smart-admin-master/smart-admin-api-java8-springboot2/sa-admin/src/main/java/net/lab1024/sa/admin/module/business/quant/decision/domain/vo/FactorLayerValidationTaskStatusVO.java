package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.time.LocalDateTime;

/** 横截面因子验证后台任务状态。 */
@Data
public class FactorLayerValidationTaskStatusVO {

    private boolean running;

    /** IDLE / RUNNING / TIMEOUT / SUCCESS / FAILED / PAUSED。 */
    private String status;

    private String message;

    private LocalDateTime startTime;

    private LocalDateTime finishTime;

    private FactorLayerValidationResultVO result;
}
