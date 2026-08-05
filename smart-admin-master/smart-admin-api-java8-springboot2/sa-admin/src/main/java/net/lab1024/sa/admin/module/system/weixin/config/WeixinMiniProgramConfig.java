package net.lab1024.sa.admin.module.system.weixin.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** 微信小程序服务端配置。AppSecret 只允许存在于后端配置。 */
@Data
@Configuration
@ConfigurationProperties(prefix = "weixin-mini-program")
public class WeixinMiniProgramConfig {
    private boolean enabled;
    private String appId;
    private String appSecret;
    private String sessionUrl = "https://api.weixin.qq.com/sns/jscode2session";
    private int bindTicketSeconds = 300;
    private Long defaultDepartmentId = 9L;
    private Long defaultRoleId = 59L;
}

