package net.lab1024.sa.admin.module.business.quant.decision.domain.form;

import lombok.Data;

import javax.validation.constraints.DecimalMax;
import javax.validation.constraints.DecimalMin;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class BacktestForm {

    @NotNull(message = "标的不能为空")
    private Long securityId;
    private LocalDate startDate;
    private LocalDate endDate;

    @Pattern(regexp = "^(forward|forward_additive|none)$", message = "回测复权方式不正确")
    private String adjustType = "forward";

    @DecimalMin(value = "1000", message = "初始资金不能小于1000")
    private BigDecimal initialCapital = new BigDecimal("100000");

    @DecimalMin(value = "1", message = "总仓位上限不能小于1%")
    @DecimalMax(value = "100", message = "总仓位上限不能大于100%")
    private BigDecimal maxTotalPositionPct = new BigDecimal("70");

    @DecimalMin(value = "1", message = "单只仓位上限不能小于1%")
    @DecimalMax(value = "100", message = "单只仓位上限不能大于100%")
    private BigDecimal maxSinglePositionPct = new BigDecimal("10");

    @DecimalMin(value = "0.01", message = "单笔风险预算不能小于0.01%")
    @DecimalMax(value = "20", message = "单笔风险预算不能大于20%")
    private BigDecimal riskBudgetPct = new BigDecimal("1");

    @DecimalMin(value = "0", message = "佣金率不能小于0")
    @DecimalMax(value = "0.02", message = "佣金率不能大于2%")
    private BigDecimal commissionRate = new BigDecimal("0.00025");

    @DecimalMin(value = "0", message = "最低佣金不能小于0")
    @DecimalMax(value = "100", message = "最低佣金不能大于100元")
    private BigDecimal minimumCommission = new BigDecimal("5");

    @DecimalMin(value = "0", message = "印花税率不能小于0")
    @DecimalMax(value = "0.02", message = "印花税率不能大于2%")
    private BigDecimal stampDutyRate = new BigDecimal("0.0005");

    @DecimalMin(value = "0", message = "过户费率不能小于0")
    @DecimalMax(value = "0.02", message = "过户费率不能大于2%")
    private BigDecimal transferFeeRate = new BigDecimal("0.00001");

    @DecimalMin(value = "0", message = "滑点率不能小于0")
    @DecimalMax(value = "0.02", message = "滑点率不能大于2%")
    private BigDecimal slippageRate = new BigDecimal("0.001");

    @DecimalMin(value = "0.01", message = "最大成交参与率不能小于0.01%")
    @DecimalMax(value = "100", message = "最大成交参与率不能大于100%")
    private BigDecimal maxParticipationPct = new BigDecimal("5");
}
