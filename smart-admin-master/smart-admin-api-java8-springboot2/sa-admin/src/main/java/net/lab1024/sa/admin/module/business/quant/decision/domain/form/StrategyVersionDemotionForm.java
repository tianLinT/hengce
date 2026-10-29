package net.lab1024.sa.admin.module.business.quant.decision.domain.form;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;

@Data
public class StrategyVersionDemotionForm {

    @NotNull(message = "回退策略版本不能为空")
    private Long fallbackVersionId;

    @NotBlank(message = "降级原因不能为空")
    @Size(min = 10, max = 500, message = "降级原因需要10至500个字符")
    private String reason;
}
