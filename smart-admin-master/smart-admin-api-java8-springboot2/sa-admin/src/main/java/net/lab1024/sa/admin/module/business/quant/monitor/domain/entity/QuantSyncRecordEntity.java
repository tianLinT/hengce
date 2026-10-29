package net.lab1024.sa.admin.module.business.quant.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 复用既有通用同步记录表，保存可独立监控的量化任务阶段。 */
@Data
@TableName("t_quant_sync_record")
public class QuantSyncRecordEntity {

    @TableId(type = IdType.AUTO)
    private Long syncRecordId;
    private String syncType;
    private String syncStatus;
    private Integer requestCount;
    private Integer successCount;
    private Integer failCount;
    private String message;
    private LocalDateTime startTime;
    private LocalDateTime finishTime;
    private LocalDateTime createTime;
}
