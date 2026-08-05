package net.lab1024.sa.admin.module.business.quant.notification.domain.form;

import lombok.Data;

import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;

/** 新增或修改PushPlus接收人绑定。接收类型由系统根据管理员用户ID自动确定。 */
@Data
public class QuantPushPlusBindingSaveForm {
    private Long bindingId;
    @NotNull(message = "请选择系统用户")
    private Long employeeId;
    /** 修改时留空表示保留原好友令牌。 */
    @Size(max = 128, message = "好友令牌长度不能超过128")
    private String friendToken;
    @Size(max = 50, message = "好友名称长度不能超过50")
    private String friendName;
    private Boolean enabledFlag;
    @Size(max = 500, message = "备注长度不能超过500")
    private String remark;
}
