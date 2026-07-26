package net.lab1024.sa.admin.module.business.quant.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_quant_monitor_audit")
public class QuantMonitorAuditEntity {
    @TableId(type = IdType.AUTO) private Long auditId;
    private Long employeeId;
    private String operationType;
    private String targetType;
    private Long targetId;
    private String beforeValue;
    private String afterValue;
    private String operationReason;
    private Long operatorId;
    private LocalDateTime createTime;
}
