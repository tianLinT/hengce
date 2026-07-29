package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 日K批量同步任务实体，保存一次批量同步的总体进度和执行结果。
 */
@Data
@TableName("t_quant_kline_sync_task")
public class QuantKlineSyncTaskEntity {
    /**
     * 同步任务主键。
     */
    @TableId(type = IdType.AUTO)
    private Long taskId;
    /**
     * 任务类型，例如INCREMENTAL、FULL或RETRY_INCOMPLETE。
     */
    private String taskType;
    /**
     * 每个标的计划请求的K线数量。
     */
    private Integer targetCount;
    /**
     * 任务状态，例如RUNNING、SUCCESS、PARTIAL_SUCCESS或FAILED。
     */
    private String taskStatus;
    /**
     * 任务需要处理的标的总数。
     */
    private Integer totalCount;
    /**
     * 已完成处理的标的数量。
     */
    private Integer completedCount;
    /**
     * 同步成功的标的数量。
     */
    private Integer successCount;
    /**
     * 同步失败的标的数量。
     */
    private Integer failedCount;
    /**
     * 因无需更新或不满足条件而跳过的标的数量。
     */
    private Integer skippedCount;
    /**
     * 当前正在处理的证券代码或名称。
     */
    private String currentSecurity;
    /**
     * 任务进度或结果说明。
     */
    private String message;
    /**
     * 任务或明细开始时间。
     */
    private LocalDateTime startTime;
    /**
     * 任务或明细结束时间。
     */
    private LocalDateTime finishTime;
    /**
     * 记录创建时间。
     */
    private LocalDateTime createTime;
    /**
     * 记录最后更新时间。
     */
    private LocalDateTime updateTime;
}
