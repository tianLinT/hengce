package net.lab1024.sa.admin.module.business.quant.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_quant_alert_event")
public class QuantAlertEventEntity {
    @TableId(type = IdType.AUTO) private Long alertId;
    private Long employeeId;
    private String eventCode;
    private String alertType;
    private String severity;
    private String alertStatus;
    private String title;
    private String content;
    private Integer occurrenceCount;
    private LocalDateTime firstOccurrenceTime;
    private LocalDateTime lastOccurrenceTime;
    private LocalDateTime acknowledgedTime;
    private LocalDateTime resolvedTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
