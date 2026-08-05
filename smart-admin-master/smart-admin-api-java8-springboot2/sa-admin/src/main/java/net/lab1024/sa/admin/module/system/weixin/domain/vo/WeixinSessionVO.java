package net.lab1024.sa.admin.module.system.weixin.domain.vo;

import lombok.Data;
import net.lab1024.sa.admin.module.system.login.domain.LoginResultVO;

/** 微信会话结果：已绑定时返回登录结果，未绑定时返回短期绑定票据。 */
@Data
public class WeixinSessionVO {
    private Boolean loginFlag;
    private Boolean bindRequiredFlag;
    private String bindTicket;
    private LoginResultVO loginResult;
}

