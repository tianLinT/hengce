package net.lab1024.sa.admin.module.system.weixin.domain.form;

import lombok.Data;
import javax.validation.constraints.NotBlank;

/** 首次绑定已有账号。password 为前端 SM4 加密文本。 */
@Data
public class WeixinBindPasswordForm {
    @NotBlank(message = "绑定票据不能为空")
    private String bindTicket;
    @NotBlank(message = "登录账号不能为空")
    private String loginName;
    @NotBlank(message = "登录密码不能为空")
    private String password;
}

