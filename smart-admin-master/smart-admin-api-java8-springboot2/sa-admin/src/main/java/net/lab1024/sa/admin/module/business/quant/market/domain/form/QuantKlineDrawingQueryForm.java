package net.lab1024.sa.admin.module.business.quant.market.domain.form;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;

/** 查询K线画线快照。 */
@Data
public class QuantKlineDrawingQueryForm {

    @NotNull(message = "标的ID不能为空")
    private Long securityId;

    @NotBlank(message = "图表模式不能为空")
    @Pattern(regexp = "^(history|minute)$", message = "图表模式仅支持history或minute")
    private String chartMode;

    @NotBlank(message = "周期不能为空")
    @Size(max = 20, message = "周期长度不能超过20")
    private String period;

    @Size(max = 20, message = "复权方式长度不能超过20")
    private String adjustType;
}