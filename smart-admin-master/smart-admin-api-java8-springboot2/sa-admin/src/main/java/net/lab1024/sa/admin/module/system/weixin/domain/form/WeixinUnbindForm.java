package net.lab1024.sa.admin.module.system.weixin.domain.form;

import lombok.Data;
import javax.validation.constraints.NotBlank;

/** 登录状态下解绑微信时再次验证账号密码。 */
@Data
public class WeixinUnbindForm {
    @NotBlank(message = "登录密码不能为空")
    private String password;
}
