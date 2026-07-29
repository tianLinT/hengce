package net.lab1024.sa.admin.module.business.quant.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 量化告警事件实体，对同类异常进行聚合并记录确认和解决状态。
 */
@Data
@TableName("t_quant_alert_event")
public class QuantAlertEventEntity {
    /**
     * 告警事件主键。
     */
    @TableId(type = IdType.AUTO)
    private Long alertId;
    /**
     * 记录所属用户ID。
     */
    private Long employeeId;
    /**
     * 用于同类告警聚合和去重的事件代码。
     */
    private String eventCode;
    /**
     * 告警类型。
     */
    private String alertType;
    /**
     * 告警严重级别。
     */
    private String severity;
    /**
     * 告警状态，例如OPEN、ACKNOWLEDGED或RESOLVED。
     */
    private String alertStatus;
    /**
     * 告警标题。
     */
    private String title;
    /**
     * 最近一次告警的详细内容。
     */
    private String content;
    /**
     * 同一告警累计发生次数。
     */
    private Integer occurrenceCount;
    /**
     * 该告警第一次发生的时间。
     */
    private LocalDateTime firstOccurrenceTime;
    /**
     * 该告警最近一次发生的时间。
     */
    private LocalDateTime lastOccurrenceTime;
    /**
     * 用户确认告警的时间。
     */
    private LocalDateTime acknowledgedTime;
    /**
     * 告警被标记为已解决的时间。
     */
    private LocalDateTime resolvedTime;
    /**
     * 记录创建时间。
     */
    private LocalDateTime createTime;
    /**
     * 记录最后更新时间。
     */
    private LocalDateTime updateTime;
}
