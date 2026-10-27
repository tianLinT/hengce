package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 概念板块成分同步的进度快照。 */
@Data
@TableName("t_quant_security_concept_sync_task")
public class QuantSecurityConceptSyncTaskEntity {
    @TableId(type = IdType.AUTO)
    private Long taskId;
    private String taskStatus;
    private LocalDate snapshotDate;
    private Integer totalConceptCount;
    private Integer processedConceptCount;
    private Integer successConceptCount;
    private Integer failedConceptCount;
    private Integer constituentCount;
    private String currentConcept;
    private String lastError;
    private String message;
    private LocalDateTime startTime;
    private LocalDateTime finishTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
