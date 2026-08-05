package net.lab1024.sa.admin.module.business.quant.notification.domain.vo;

import lombok.Data;

import java.time.LocalDateTime;

/** 当前登录用户自己的PushPlus绑定状态，不含任何密钥明文。 */
@Data
public class QuantPushPlusSelfBindingVO {
    private boolean owner;
    private boolean openApiAvailable;
    private Long bindingId;
    private String recipientType;
    private String friendName;
    private String friendTokenMasked;
    private Boolean enabledFlag;
    private Boolean verifiedFlag;
    private String lastTestStatus;
    private String lastTestMessage;
    private LocalDateTime lastTestTime;
    private Long inviteId;
    private String inviteStatus;
    private String qrCodeUrl;
    private LocalDateTime inviteExpireTime;
    private String inviteFailureReason;
}
