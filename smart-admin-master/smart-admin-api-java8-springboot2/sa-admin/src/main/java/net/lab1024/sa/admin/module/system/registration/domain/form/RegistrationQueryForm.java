package net.lab1024.sa.admin.module.system.registration.domain.form;

import lombok.Data;
import lombok.EqualsAndHashCode;
import net.lab1024.sa.base.common.domain.PageParam;

/** 管理端注册申请分页筛选条件。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class RegistrationQueryForm extends PageParam {
    private String keywords;
    private String sourceType;
    private String status;
}

