package net.lab1024.sa.admin.module.system.weixin.domain.form;

import lombok.Data;
import javax.validation.constraints.NotBlank;

/** 小程序 wx.login 返回的一次性 code。 */
@Data
public class WeixinSessionForm {
    @NotBlank(message = "微信登录凭证不能为空")
    private String code;
}

