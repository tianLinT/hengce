package net.lab1024.sa.admin.module.business.quant.market.domain.form;

import lombok.Data;
import lombok.EqualsAndHashCode;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;

/** 保存K线画线快照。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class QuantKlineDrawingSaveForm extends QuantKlineDrawingQueryForm {

    @NotNull(message = "画线数量不能为空")
    @Min(value = 0, message = "画线数量不能小于0")
    @Max(value = 200, message = "单个图表最多保存200个画线标注")
    private Integer drawingCount;

    private Boolean lockedFlag;

    private Boolean hiddenFlag;

    @NotBlank(message = "画线快照不能为空")
    private String payloadJson;
}