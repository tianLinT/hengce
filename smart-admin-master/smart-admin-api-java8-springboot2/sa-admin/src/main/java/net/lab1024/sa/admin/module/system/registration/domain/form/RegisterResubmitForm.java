package net.lab1024.sa.admin.module.system.registration.domain.form;

import lombok.Data;
import net.lab1024.sa.base.common.util.SmartVerificationUtil;
import org.hibernate.validator.constraints.Length;

import javax.validation.constraints.Email;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;

/** 被驳回后重新提交申请，申请编号和手机号共同验证原申请。 */
@Data
public class RegisterResubmitForm {
    @NotBlank(message = "申请编号不能为空") private String applicationNo;
    @NotBlank(message = "登录账号不能为空") @Length(min = 3, max = 30) private String loginName;
    @NotBlank(message = "密码不能为空") private String password;
    @NotBlank(message = "姓名不能为空") @Length(max = 30) private String actualName;
    @NotBlank(message = "手机号不能为空")
    @Pattern(regexp = SmartVerificationUtil.PHONE_REGEXP, message = "手机号格式不正确") private String phone;
    @Email(message = "邮箱格式不正确") @Length(max = 100) private String email;
    private String bindTicket;
}

