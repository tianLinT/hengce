package net.lab1024.sa.admin.module.business.quant.notification.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 当前用户某类PushPlus提醒是否启用。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class QuantPushNotificationPreferenceVO {
    private String eventType;
    private String label;
    private String description;
    private String severity;
    private Boolean enabledFlag;
}