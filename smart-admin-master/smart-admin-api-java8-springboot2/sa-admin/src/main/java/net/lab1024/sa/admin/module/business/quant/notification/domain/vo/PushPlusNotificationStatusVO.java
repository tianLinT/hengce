package net.lab1024.sa.admin.module.business.quant.notification.domain.vo;

import lombok.Data;

/** PushPlus配置状态，仅返回布尔状态，不返回Token。 */
@Data
public class PushPlusNotificationStatusVO {
    private boolean enabled;
    private String mode;
    private boolean memberConfigured;
    private boolean freeConfigured;
    private boolean sameTokenFreeFallback;
    private boolean recipientBound;
    private String recipientType;
    private boolean recipientEnabled;
    private boolean recipientVerified;
    private int currentUserSentToday;
    private int duplicateWindowMinutes;
    private int maxPerUserPerDay;
}
