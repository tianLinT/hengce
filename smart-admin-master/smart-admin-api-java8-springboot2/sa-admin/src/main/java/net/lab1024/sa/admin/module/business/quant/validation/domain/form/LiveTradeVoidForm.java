package net.lab1024.sa.admin.module.business.quant.validation.domain.form;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;

@Data
public class LiveTradeVoidForm {
    @NotNull(message = "真实成交不能为空")
    private Long liveTradeId;
    @NotBlank(message = "作废原因不能为空")
    @Size(max = 500, message = "作废原因最多500个字符")
    private String reason;
}
