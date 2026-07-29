package net.lab1024.sa.admin.module.business.quant.validation.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 实盘验证操作审计实体，记录成交导入、作废和账户调整等人工操作。
 */
@Data
@TableName("t_quant_live_validation_audit")
public class QuantLiveValidationAuditEntity {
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
     * 实盘验证账户主键或关联账户ID。
     */
    private Long validationAccountId;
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
     * 实盘验证操作内容摘要。
     */
    private String operationSummary;
    /**
     * 执行实盘验证操作的原因。
     */
    private String reason;
    /**
     * 记录创建时间。
     */
    private LocalDateTime createTime;
}
