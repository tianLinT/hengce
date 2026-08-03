package net.lab1024.sa.admin.module.system.registration.domain.vo;

import lombok.Data;
import lombok.EqualsAndHashCode;
import net.lab1024.sa.admin.module.system.registration.domain.entity.UserRegistrationAuditEntity;
import java.util.List;

/** 注册申请详情及完整审核轨迹。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class RegistrationDetailVO extends RegistrationVO {
    private List<UserRegistrationAuditEntity> auditList;
}

