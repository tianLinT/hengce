package net.lab1024.sa.admin.module.business.quant.notification.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 当前用户按交易日临时静默某个持仓标的的记录。 */
@Data
@TableName("t_quant_push_notification_silence")
public class QuantPushNotificationSilenceEntity {
    @TableId(type = IdType.AUTO)
    private Long silenceId;
    /** 静默规则所属系统用户。 */
    private Long employeeId;
    /** 当天不再推送的标的。 */
    private Long securityId;
    /** 静默生效日期，次日自动失效。 */
    private LocalDate silenceDate;
    /** 用户点击静默时所依据的通知。 */
    private Long sourceNotificationId;
    /** 标的名称快照，用于前端展示。 */
    private String securityName;
    /** 标的代码快照。 */
    private String symbol;
    private String reason;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
