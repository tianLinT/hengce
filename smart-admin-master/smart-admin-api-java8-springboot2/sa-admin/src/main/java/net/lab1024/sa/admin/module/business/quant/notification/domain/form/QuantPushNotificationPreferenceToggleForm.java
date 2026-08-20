package net.lab1024.sa.admin.module.business.quant.notification.domain.form;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;

/** 当前用户开启或关闭某类PushPlus提醒。 */
@Data
public class QuantPushNotificationPreferenceToggleForm {
    @NotBlank(message = "提醒类型不能为空")
    private String eventType;
    @NotNull(message = "启用状态不能为空")
    private Boolean enabledFlag;
}