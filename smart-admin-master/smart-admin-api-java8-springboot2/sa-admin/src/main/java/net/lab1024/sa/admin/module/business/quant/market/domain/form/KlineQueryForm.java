package net.lab1024.sa.admin.module.business.quant.market.domain.form;

import lombok.Data;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotNull;

@Data
public class KlineQueryForm {
    @NotNull(message = "标的ID不能为空")
    private Long securityId;
    @Min(value = 60, message = "至少查询60根K线")
    @Max(value = 10000, message = "最多查询10000根K线")
    private Integer count = 250;
    private String adjustType = "forward";
}
