package net.lab1024.sa.admin.module.business.quant.notification.domain.vo;

import lombok.Data;

import java.time.LocalDateTime;

/** PushPlus接收人绑定展示对象，好友令牌只返回脱敏值。 */
@Data
public class QuantPushPlusBindingVO {
    private Long bindingId;
    private Long employeeId;
    private String loginName;
    private String actualName;
    private Boolean administratorFlag;
    private String recipientType;
    private String friendName;
    private boolean friendTokenConfigured;
    private String friendTokenMasked;
    private Boolean enabledFlag;
    private Boolean verifiedFlag;
    private String lastTestStatus;
    private String lastTestMessage;
    private LocalDateTime lastTestTime;
    private String remark;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
