package net.lab1024.sa.admin.module.business.quant.decision.domain.form;

import lombok.Data;
import lombok.EqualsAndHashCode;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Size;

@Data
@EqualsAndHashCode(callSuper = true)
public class StrategyVersionSaveForm extends QuantFactorConfigForm {
    @NotBlank @Size(max = 50) private String versionName;
    @NotBlank(message = "请填写本次参数调整原因")
    @Size(max = 255)
    private String remark;
}
