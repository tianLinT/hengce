package net.lab1024.sa.admin.module.business.quant.notification.domain.form;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Size;

/** 当前用户手工录入好友令牌的兜底表单。 */
@Data
public class QuantPushPlusSelfManualForm {
    @NotBlank(message = "好友名称不能为空")
    @Size(max = 50, message = "好友名称最多50个字符")
    private String friendName;
    @NotBlank(message = "好友令牌不能为空")
    @Size(max = 128, message = "好友令牌最多128个字符")
    private String friendToken;
}
