package net.lab1024.sa.admin.module.business.quant.market.domain.form;

import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.market.config.QuantPatternStrategyConfig;

import javax.validation.Valid;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;

/** 新建或修改形态参数草稿。 */
@Data
public class QuantPatternStrategyVersionSaveForm {

    /** 修改已有草稿时填写；为空表示新建草稿。 */
    private Long versionId;
    /** 从哪个历史版本复制而来。 */
    private Long baseVersionId;

    @NotBlank(message = "版本名称不能为空")
    @Size(max = 100, message = "版本名称不能超过100个字符")
    private String versionName;

    @NotBlank(message = "变更原因不能为空")
    @Size(max = 500, message = "变更原因不能超过500个字符")
    private String changeReason;

    @Valid
    @NotNull(message = "形态参数不能为空")
    private QuantPatternStrategyConfig parameters;
}