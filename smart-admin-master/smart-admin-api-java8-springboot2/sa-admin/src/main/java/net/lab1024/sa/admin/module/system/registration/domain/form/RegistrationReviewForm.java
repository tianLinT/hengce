package net.lab1024.sa.admin.module.system.registration.domain.form;

import lombok.Data;
import org.hibernate.validator.constraints.Length;

import javax.validation.constraints.NotNull;

/** 管理员审核参数；部门和角色为空时采用 YAML 中的普通用户默认值。 */
@Data
public class RegistrationReviewForm {
    @NotNull(message = "申请ID不能为空")
    private Long registrationId;
    private Long departmentId;
    private Long roleId;
    @Length(max = 500, message = "审核说明最多500个字符")
    private String reason;
}

