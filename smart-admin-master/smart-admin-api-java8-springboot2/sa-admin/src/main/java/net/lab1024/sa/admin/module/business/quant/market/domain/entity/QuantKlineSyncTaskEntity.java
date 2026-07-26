package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_quant_kline_sync_task")
public class QuantKlineSyncTaskEntity {
    @TableId(type = IdType.AUTO)
    private Long taskId;
    private String taskType;
    private Integer targetCount;
    private String taskStatus;
    private Integer totalCount;
    private Integer completedCount;
    private Integer successCount;
    private Integer failedCount;
    private Integer skippedCount;
    private String currentSecurity;
    private String message;
    private LocalDateTime startTime;
    private LocalDateTime finishTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
