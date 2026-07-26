package net.lab1024.sa.admin.module.business.quant.validation.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_quant_live_validation_audit")
public class QuantLiveValidationAuditEntity {
    @TableId(type = IdType.AUTO)
    private Long auditId;
    private Long employeeId;
    private Long validationAccountId;
    private String operationType;
    private String targetType;
    private Long targetId;
    private String operationSummary;
    private String reason;
    private LocalDateTime createTime;
}
