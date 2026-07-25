package net.lab1024.sa.admin.module.business.quant.decision.domain.form;

import lombok.Data;

import javax.validation.constraints.DecimalMax;
import javax.validation.constraints.DecimalMin;
import javax.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class BacktestForm {

    @NotNull(message = "标的不能为空")
    private Long securityId;
    private LocalDate startDate;
    private LocalDate endDate;

    @DecimalMin(value = "1000", message = "初始资金不能小于1000")
    private BigDecimal initialCapital = new BigDecimal("100000");

    @DecimalMin(value = "0", message = "佣金率不能小于0")
    @DecimalMax(value = "0.02", message = "佣金率不能大于2%")
    private BigDecimal commissionRate = new BigDecimal("0.00025");

    @DecimalMin(value = "0", message = "印花税率不能小于0")
    @DecimalMax(value = "0.02", message = "印花税率不能大于2%")
    private BigDecimal stampDutyRate = new BigDecimal("0.0005");

    @DecimalMin(value = "0", message = "滑点率不能小于0")
    @DecimalMax(value = "0.02", message = "滑点率不能大于2%")
    private BigDecimal slippageRate = new BigDecimal("0.001");
}
