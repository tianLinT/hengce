package net.lab1024.sa.admin.module.system.weixin.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 正式员工与微信小程序身份的绑定关系。 */
@Data
@TableName("t_employee_weixin_binding")
public class EmployeeWeixinBindingEntity {
    @TableId(type = IdType.AUTO)
    private Long bindingId;
    private Long employeeId;
    private String appId;
    private String openId;
    private String unionId;
    private String bindingStatus;
    private LocalDateTime bindTime;
    private LocalDateTime lastLoginTime;
    private String lastLoginIp;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}

