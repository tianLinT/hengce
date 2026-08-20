package net.lab1024.sa.admin.module.business.quant.notification.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 用户级PushPlus提醒类型偏好；默认不建记录表示启用。 */
@Data
@TableName("t_quant_push_notification_preference")
public class QuantPushNotificationPreferenceEntity {
    @TableId(type = IdType.AUTO)
    private Long preferenceId;
    private Long employeeId;
    private String eventType;
    private Boolean enabledFlag;
    private String remark;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}