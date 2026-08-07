package net.lab1024.sa.admin.module.business.quant.market.domain.form;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Size;

/** 将已验证历史版本复制为新的生效版本。 */
@Data
public class QuantPatternStrategyRollbackForm {

    @NotBlank(message = "回滚原因不能为空")
    @Size(max = 500, message = "回滚原因不能超过500个字符")
    private String changeReason;
}