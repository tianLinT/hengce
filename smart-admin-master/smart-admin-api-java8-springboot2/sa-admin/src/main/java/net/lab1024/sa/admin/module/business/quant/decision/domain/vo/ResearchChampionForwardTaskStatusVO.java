package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class ResearchChampionForwardTaskStatusVO {
    private boolean running;
    /** IDLE / RUNNING / TIMEOUT / SUCCESS / FAILED / PAUSED。 */
    private String status;
    private String message;
    private LocalDateTime startTime;
    private LocalDateTime finishTime;
    private ResearchChampionForwardResultVO result;
}
