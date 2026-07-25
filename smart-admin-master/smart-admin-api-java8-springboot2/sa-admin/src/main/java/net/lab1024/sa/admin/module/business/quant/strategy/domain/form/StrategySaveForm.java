package net.lab1024.sa.admin.module.business.quant.strategy.domain.form;

import lombok.Data;
import org.hibernate.validator.constraints.Length;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;

@Data
public class StrategySaveForm {
    private Long strategyId;
    @NotBlank(message = "策略名称不能为空")
    @Length(max = 100, message = "策略名称最多100个字符")
    private String strategyName;
    @NotNull(message = "自选分组不能为空")
    private Long groupId;
    @Min(value = 2, message = "短均线周期不能小于2")
    @Max(value = 250, message = "短均线周期不能大于250")
    private Integer shortPeriod = 26;
    @Min(value = 3, message = "长均线周期不能小于3")
    @Max(value = 500, message = "长均线周期不能大于500")
    private Integer longPeriod = 60;
    @NotBlank(message = "跌破短均线动作不能为空")
    private String belowShortAction = "REDUCE";
    @NotBlank(message = "跌破长均线动作不能为空")
    private String belowLongAction = "RISK";
    @NotBlank(message = "站上双均线动作不能为空")
    private String aboveBothAction = "TREND_UP";
    private Boolean enabledFlag = true;
    @Length(max = 500, message = "备注最多500个字符")
    private String remark;
}
