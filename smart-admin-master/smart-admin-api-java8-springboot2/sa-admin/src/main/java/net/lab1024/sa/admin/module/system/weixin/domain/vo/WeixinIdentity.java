package net.lab1024.sa.admin.module.system.weixin.domain.vo;

import lombok.Data;

/** Redis 中短期保存的微信身份，不向前端返回。 */
@Data
public class WeixinIdentity {
    private String appId;
    private String openId;
    private String unionId;
}

