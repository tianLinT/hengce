package net.lab1024.sa.admin.module.business.quant.decision.domain.form;

import lombok.Data;

import javax.validation.constraints.DecimalMax;
import javax.validation.constraints.DecimalMin;
import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.math.BigDecimal;

@Data
public class PaperAccountSaveForm {
    @NotBlank(message = "账户名称不能为空") @Size(max = 100, message = "账户名称不能超过100字")
    private String accountName;
    private Long strategyVersionId;
    @Pattern(regexp = "^(ALL|STOCK|ETF)$", message = "候选标的类型不正确") private String securityType = "ALL";
    @Min(value = 5, message = "候选数量不能小于5") @Max(value = 100, message = "候选数量不能大于100") private Integer candidateLimit = 20;
    @NotNull(message = "初始资金不能为空") @DecimalMin(value = "1000", message = "初始资金不能小于1000") private BigDecimal initialCash;
    @NotNull @DecimalMin("1") @DecimalMax("100") private BigDecimal maxTotalPositionPct = new BigDecimal("70");
    @NotNull @DecimalMin("1") @DecimalMax("100") private BigDecimal maxSinglePositionPct = new BigDecimal("10");
    @NotNull @DecimalMin("0.01") @DecimalMax("20") private BigDecimal riskBudgetPct = BigDecimal.ONE;
    @NotNull @Min(1) @Max(50) private Integer maxPositions = 10;
    @NotNull @DecimalMin("0") @DecimalMax("0.02") private BigDecimal commissionRate = new BigDecimal("0.00025");
    @NotNull @DecimalMin("0") @DecimalMax("100") private BigDecimal minimumCommission = new BigDecimal("5");
    @NotNull @DecimalMin("0") @DecimalMax("0.02") private BigDecimal stampDutyRate = new BigDecimal("0.0005");
    @NotNull @DecimalMin("0") @DecimalMax("0.02") private BigDecimal transferFeeRate = new BigDecimal("0.00001");
    @NotNull @DecimalMin("0") @DecimalMax("0.02") private BigDecimal slippageRate = new BigDecimal("0.001");
}
