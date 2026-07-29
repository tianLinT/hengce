package net.lab1024.sa.admin.module.business.quant.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 量化监控审计实体，保存策略状态或监控配置变更前后的值。
 */
@Data
@TableName("t_quant_monitor_audit")
public class QuantMonitorAuditEntity {
    /**
     * 审计记录主键。
     */
    @TableId(type = IdType.AUTO)
    private Long auditId;
    /**
     * 记录所属用户ID。
     */
    private Long employeeId;
    /**
     * 审计操作类型。
     */
    private String operationType;
    /**
     * 被操作对象的类型。
     */
    private String targetType;
    /**
     * 被操作对象的主键。
     */
    private Long targetId;
    /**
     * 操作前的数据JSON或文本快照。
     */
    private String beforeValue;
    /**
     * 操作后的数据JSON或文本快照。
     */
    private String afterValue;
    /**
     * 执行本次操作的原因。
     */
    private String operationReason;
    /**
     * 实际执行操作的用户ID。
     */
    private Long operatorId;
    /**
     * 记录创建时间。
     */
    private LocalDateTime createTime;
}
