package net.lab1024.sa.admin.module.business.quant.decision.domain.form;

import lombok.Data;

import javax.validation.constraints.DecimalMax;
import javax.validation.constraints.DecimalMin;
import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class BatchBacktestForm {
    private Long strategyVersionId;

    @Pattern(regexp = "^(STOCK|ETF|ALL)$", message = "标的类型只能是股票、ETF或全部")
    private String securityType = "ALL";
    private LocalDate startDate;
    private LocalDate endDate;

    @DecimalMin(value = "1000", message = "初始资金不能小于1000")
    private BigDecimal initialCapital = new BigDecimal("100000");
    @DecimalMin("1") @DecimalMax("100")
    private BigDecimal maxTotalPositionPct = new BigDecimal("70");
    @DecimalMin("1") @DecimalMax("100")
    private BigDecimal maxSinglePositionPct = new BigDecimal("10");
    @DecimalMin("0.01") @DecimalMax("20")
    private BigDecimal riskBudgetPct = new BigDecimal("1");
    @DecimalMin("0") @DecimalMax("0.02")
    private BigDecimal commissionRate = new BigDecimal("0.00025");
    @DecimalMin("0") @DecimalMax("100")
    private BigDecimal minimumCommission = new BigDecimal("5");
    @DecimalMin("0") @DecimalMax("0.02")
    private BigDecimal stampDutyRate = new BigDecimal("0.0005");
    @DecimalMin("0") @DecimalMax("0.02")
    private BigDecimal transferFeeRate = new BigDecimal("0.00001");
    @DecimalMin("0") @DecimalMax("0.02")
    private BigDecimal slippageRate = new BigDecimal("0.001");

    @Min(value = 1, message = "回测数量不能小于1")
    @Max(value = 200, message = "单次最多回测200只标的")
    private Integer limit = 100;
}
