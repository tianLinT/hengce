package net.lab1024.sa.admin.module.business.quant.notification.domain.form;

import lombok.Data;

import javax.validation.constraints.NotNull;

/** 启用或停用PushPlus接收人。 */
@Data
public class QuantPushPlusBindingToggleForm {
    @NotNull(message = "绑定ID不能为空")
    private Long bindingId;
    @NotNull(message = "启用状态不能为空")
    private Boolean enabledFlag;
}
