package net.lab1024.sa.admin.module.system.registration.domain.form;

import lombok.Data;
import javax.validation.constraints.NotBlank;

/** 使用申请编号和手机号查询审核状态，避免公开枚举申请信息。 */
@Data
public class RegisterStatusForm {
    @NotBlank(message = "申请编号不能为空")
    private String applicationNo;
    @NotBlank(message = "手机号不能为空")
    private String phone;
}

