package net.lab1024.sa.admin.module.business.quant.decision.domain.form;

import lombok.Data;
import lombok.EqualsAndHashCode;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;

@Data
@EqualsAndHashCode(callSuper = true)
public class RollingBacktestForm extends PortfolioBacktestForm {

    @Min(value = 3, message = "训练长度不能少于3个月")
    @Max(value = 60, message = "训练长度不能超过60个月")
    private Integer trainingMonths = 12;

    @Min(value = 1, message = "验证长度不能少于1个月")
    @Max(value = 24, message = "验证长度不能超过24个月")
    private Integer validationMonths = 3;

    @Min(value = 1, message = "滚动步长不能少于1个月")
    @Max(value = 24, message = "滚动步长不能超过24个月")
    private Integer stepMonths = 3;

    @Min(value = 3, message = "滚动窗口不能少于3个")
    @Max(value = 12, message = "滚动窗口不能超过12个")
    private Integer maxWindows = 6;

    @Min(value = 1, message = "敏感性扰动不能小于1分")
    @Max(value = 10, message = "敏感性扰动不能大于10分")
    private Integer sensitivityScoreStep = 2;
}
