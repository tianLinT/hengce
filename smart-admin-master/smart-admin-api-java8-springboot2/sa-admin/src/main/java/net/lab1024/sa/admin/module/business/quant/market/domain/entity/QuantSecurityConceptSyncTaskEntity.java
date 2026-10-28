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
    /** 已处理概念代码，逗号分隔；用于服务重启后恢复检查点。 */
    private String processedConceptCodes;
    /** 失败概念代码，逗号分隔；用于跨重启重试失败项。 */
    private String failedConceptCodes;
    /** 运行中固定为 CONCEPT_SYNC，唯一索引保证多实例只有一个执行者。 */
    private String activeSlot;
    private String currentConcept;
    private String lastError;
    private String message;
    private LocalDateTime startTime;
    private LocalDateTime finishTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
