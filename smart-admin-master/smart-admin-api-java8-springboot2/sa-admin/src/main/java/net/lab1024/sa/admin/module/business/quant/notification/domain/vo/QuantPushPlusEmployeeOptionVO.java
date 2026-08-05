package net.lab1024.sa.admin.module.business.quant.notification.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Data;

/** 好友绑定页面使用的系统用户选项。 */
@Data
@AllArgsConstructor
public class QuantPushPlusEmployeeOptionVO {
    private Long employeeId;
    private String loginName;
    private String actualName;
    private Boolean administratorFlag;
    private boolean bound;
}
