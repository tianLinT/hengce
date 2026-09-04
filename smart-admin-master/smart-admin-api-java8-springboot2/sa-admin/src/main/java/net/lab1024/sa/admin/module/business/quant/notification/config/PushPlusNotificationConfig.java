package net.lab1024.sa.admin.module.business.quant.notification.config;

import lombok.Data;
import org.apache.commons.lang3.StringUtils;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** PushPlus持仓提醒配置，Token仅在后端使用。 */
@Data
@Component
@ConfigurationProperties(prefix = "quant.notification.pushplus")
public class PushPlusNotificationConfig {

    private boolean enabled;
    private String endpoint = "https://www.pushplus.plus/send";
    /** AUTO优先会员；MEMBER仅会员；FREE按免费限流。 */
    private String mode = "AUTO";
    private String memberToken = "";
    private String freeToken = "";
    /** 管理员本人对应的系统用户ID；该用户不传to，消息直接发送给Token持有人。 */
    private Long ownerEmployeeId = 1L;
    private String channel = "wechat";
    private String template = "html";
    private boolean freeFallbackEnabled = true;
    private int duplicateWindowMinutes = 30;
    private int maxPerSecurityPerDay = 5;
    private int maxPerUserPerDay = 50;
    /** 每个用户单轮最多扫描的正式候选数，防止行情请求随候选池异常膨胀。 */
    private int maxCandidateScanPerUser = 40;
    private int memberDailyLimit = 2000;
    private int freeDailyLimit = 200;
    private int maxAttempts = 3;
    private int retryDelayMinutes = 10;
    private int connectTimeoutMillis = 3000;
    private int readTimeoutMillis = 8000;
    /** 开放接口仅用于生成一人一码的好友二维码，默认关闭。 */
    private boolean openApiEnabled;
    /** PushPlus开发设置中的密钥，仅保存在后端。 */
    private String secretKey = "";
    private String accessKeyEndpoint = "https://www.pushplus.plus/api/common/openApi/getAccessKey";
    private String friendQrCodeEndpoint = "https://www.pushplus.plus/api/open/friend/getQrCode";
    /** 可选的自有微信公众号appId；留空使用PushPlus默认公众号。 */
    private String friendQrCodeAppId = "";
    private int friendInviteSeconds = 1800;
    private int friendInviteScanCount = 1;
    private int accessKeyRefreshAheadSeconds = 300;
    /** 配置到PushPlus回调URL查询参数secret中，防止公开回调地址被伪造调用。 */
    private String callbackSecret = "";
    /** 服务器资源告警脚本上报密钥；仅允许运维脚本调用后端内部接口触发管理员通知。 */
    private String opsAlertSecret = "";

    public boolean isOwnerEmployee(Long employeeId) {
        return employeeId != null && employeeId.equals(ownerEmployeeId);
    }

    public String primaryProfile() {
        if ("FREE".equalsIgnoreCase(mode) || StringUtils.isBlank(memberToken)) return "FREE";
        return "MEMBER";
    }

    public String tokenFor(String profile) {
        if ("FREE".equalsIgnoreCase(profile) && StringUtils.isNotBlank(freeToken)) return freeToken.trim();
        return StringUtils.trimToEmpty(memberToken);
    }

    public boolean isProfileConfigured(String profile) {
        return StringUtils.isNotBlank(tokenFor(profile));
    }

    public boolean hasDistinctFreeToken() {
        return StringUtils.isNotBlank(freeToken) && StringUtils.isNotBlank(memberToken)
                && !StringUtils.equals(freeToken.trim(), memberToken.trim());
    }

    public String openApiToken() {
        return StringUtils.isNotBlank(memberToken) ? memberToken.trim() : StringUtils.trimToEmpty(freeToken);
    }

    public boolean isOpenApiConfigured() {
        return openApiEnabled && StringUtils.isNotBlank(openApiToken())
                && StringUtils.isNotBlank(secretKey) && StringUtils.isNotBlank(callbackSecret);
    }

    public boolean isOpsAlertConfigured() {
        return StringUtils.isNotBlank(opsAlertSecret);
    }
}
