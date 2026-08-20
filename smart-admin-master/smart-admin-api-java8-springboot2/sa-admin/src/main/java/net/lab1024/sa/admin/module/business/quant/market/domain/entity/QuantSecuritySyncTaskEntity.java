package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 标的主数据同步任务，记录一次 A股/ETF/可转债清单同步的总体结果。
 */
@Data
@TableName("t_quant_security_sync_task")
public class QuantSecuritySyncTaskEntity {

    @TableId(type = IdType.AUTO)
    private Long taskId;

    /** FULL/INCREMENTAL，当前主流程默认按增量差异落库。 */
    private String taskType;

    /** RUNNING/SUCCESS/PARTIAL_SUCCESS/FAILED。 */
    private String taskStatus;

    private Integer totalCount;
    private Integer completedCount;
    private Integer insertedCount;
    private Integer updatedCount;
    private Integer skippedCount;
    private Integer failedCount;

    /** 数据源摘要，例如 AKShare A股/ETF + 可转债。 */
    private String sourceSummary;

    /** 任务说明或失败摘要。 */
    private String message;

    private LocalDateTime startTime;
    private LocalDateTime finishTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
