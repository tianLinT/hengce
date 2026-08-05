package net.lab1024.sa.admin.module.business.quant.notification.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 系统用户的一次性PushPlus好友二维码邀请。 */
@Data
@TableName("t_quant_pushplus_friend_invite")
public class QuantPushPlusFriendInviteEntity {
    @TableId(type = IdType.AUTO)
    private Long inviteId;
    private Long employeeId;
    /** 256位随机、不可猜测且只使用一次的回调关联码。 */
    private String inviteCode;
    private String qrCodeUrl;
    /** PENDING/BOUND/EXPIRED/CANCELLED/FAILED。 */
    private String inviteStatus;
    private LocalDateTime expireTime;
    private Integer scanCount;
    private Long pushplusFriendId;
    private String friendName;
    /** 仅保存脱敏值，好友令牌明文只存接收关系表。 */
    private String friendTokenMasked;
    /** 回调审计内容已移除好友令牌。 */
    private String callbackPayload;
    private Long boundBindingId;
    private String failureReason;
    private Long createdBy;
    private LocalDateTime boundTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
