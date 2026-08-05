package net.lab1024.sa.admin.module.business.quant.notification.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 系统用户与PushPlus管理员本人或好友令牌的接收关系。 */
@Data
@TableName("t_quant_pushplus_recipient_binding")
public class QuantPushPlusRecipientBindingEntity {
    @TableId(type = IdType.AUTO)
    private Long bindingId;
    /** 系统用户ID，一名用户只能有一个绑定。 */
    private Long employeeId;
    /** OWNER表示Token持有人，FRIEND表示PushPlus好友。 */
    private String recipientType;
    /** PushPlus好友令牌；OWNER类型必须为空。 */
    private String friendToken;
    private String friendName;
    private Boolean enabledFlag;
    /** 好友令牌是否已通过测试发送。 */
    private Boolean verifiedFlag;
    private String lastTestStatus;
    private String lastTestMessage;
    private LocalDateTime lastTestTime;
    private String remark;
    private Boolean deletedFlag;
    private Long createdBy;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
