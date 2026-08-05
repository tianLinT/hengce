package net.lab1024.sa.admin.module.business.quant.notification.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 持仓信号推送审计记录，不包含PushPlus Token。 */
@Data
@TableName("t_quant_push_notification")
public class QuantPushNotificationEntity {
    @TableId(type = IdType.AUTO)
    private Long notificationId;
    /** 本次发送使用的接收人绑定。 */
    private Long recipientBindingId;
    /** OWNER管理员本人，FRIEND为PushPlus好友。 */
    private String recipientType;
    /** 用于审计的脱敏接收人标识，不保存好友令牌明文。 */
    private String recipientMask;
    private Long employeeId;
    private Long positionId;
    private Long securityId;
    private Long decisionId;
    private String eventType;
    private String severity;
    private String dedupKey;
    private String signalAction;
    private String signalLabel;
    private BigDecimal currentPrice;
    private BigDecimal heldQuantity;
    private BigDecimal availableQuantity;
    private BigDecimal recommendedQuantity;
    private BigDecimal recommendedAmount;
    private String title;
    private String content;
    private String channelProfile;
    /** PENDING、SENT、FAILED或EXPIRED。 */
    private String status;
    private Integer attemptCount;
    private LocalDateTime nextRetryTime;
    private LocalDateTime validUntil;
    private String providerCode;
    private String providerMessage;
    private LocalDateTime sentTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
