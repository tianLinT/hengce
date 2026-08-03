package net.lab1024.sa.admin.module.system.registration.domain.vo;

import lombok.Data;
import java.time.LocalDateTime;

/** 注册申请对外视图，刻意排除密码摘要和 OpenID。 */
@Data
public class RegistrationVO {
    private Long registrationId;
    private String applicationNo;
    private String sourceType;
    private String loginName;
    private String actualName;
    private String phone;
    private String email;
    private String status;
    private Long employeeId;
    private Boolean weixinBoundFlag;
    private Long reviewUserId;
    private LocalDateTime reviewTime;
    private String reviewReason;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}

