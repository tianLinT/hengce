package net.lab1024.sa.admin.module.system.registration.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 注册申请。申请通过前不会进入正式员工与量化数据权限体系。 */
@Data
@TableName("t_user_registration")
public class UserRegistrationEntity {
    @TableId(type = IdType.AUTO)
    private Long registrationId;
    private String applicationNo;
    private String sourceType;
    private String loginName;
    private String loginPwd;
    private String actualName;
    private String phone;
    private String email;
    private String status;
    private Long employeeId;
    private String weixinAppId;
    private String weixinOpenId;
    private String weixinUnionId;
    private Long reviewUserId;
    private LocalDateTime reviewTime;
    private String reviewReason;
    private String createIp;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}

