package net.lab1024.sa.admin.module.system.registration.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 注册提交、重新提交和管理员审核的不可变操作轨迹。 */
@Data
@TableName("t_user_registration_audit")
public class UserRegistrationAuditEntity {
    @TableId(type = IdType.AUTO)
    private Long auditId;
    private Long registrationId;
    private String operationType;
    private Long operatorUserId;
    private String beforeStatus;
    private String afterStatus;
    private String operationReason;
    private String operationIp;
    private LocalDateTime createTime;
}

