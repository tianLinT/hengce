package net.lab1024.sa.admin.module.system.registration.domain.form;

import lombok.Data;
import net.lab1024.sa.base.common.util.SmartVerificationUtil;
import org.hibernate.validator.constraints.Length;

import javax.validation.constraints.Email;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;

/** 移动端或小程序提交的注册申请。password 为前端 SM4 加密文本。 */
@Data
public class RegisterApplyForm {
    @NotBlank(message = "登录账号不能为空")
    @Length(min = 3, max = 30, message = "登录账号需为3至30个字符")
    private String loginName;
    @NotBlank(message = "密码不能为空")
    private String password;
    @NotBlank(message = "姓名不能为空")
    @Length(max = 30, message = "姓名最多30个字符")
    private String actualName;
    @NotBlank(message = "手机号不能为空")
    @Pattern(regexp = SmartVerificationUtil.PHONE_REGEXP, message = "手机号格式不正确")
    private String phone;
    @Email(message = "邮箱格式不正确")
    @Length(max = 100, message = "邮箱最多100个字符")
    private String email;
    @NotBlank(message = "注册来源不能为空")
    private String sourceType;
    private String bindTicket;
}

