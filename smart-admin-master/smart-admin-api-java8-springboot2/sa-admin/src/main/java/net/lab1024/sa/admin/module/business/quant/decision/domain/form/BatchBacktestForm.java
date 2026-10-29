package net.lab1024.sa.admin.module.business.quant.decision.domain.form;

import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.decision.domain.QuantTradingCostDefaults;

import javax.validation.constraints.DecimalMax;
import javax.validation.constraints.DecimalMin;
import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Data
public class BatchBacktestForm {
    private Long strategyVersionId;

    @Pattern(regexp = "^(STOCK|ETF|ALL)$", message = "标的类型只能是股票、ETF或全部")
    private String securityType = "ALL";

    /** 当前东方财富行业板块代码；为空表示全部行业。 */
    @Size(max = 5, message = "单次最多选择5个行业")
    private List<String> industrySectorCodes = new ArrayList<>();
    private LocalDate startDate;
    private LocalDate endDate;

    @Pattern(regexp = "^(forward|forward_additive|none)$", message = "回测复权方式不正确")
    private String adjustType = "forward";

    @DecimalMin(value = "1000", message = "初始资金不能小于1000")
    private BigDecimal initialCapital = new BigDecimal("100000");
    @DecimalMin("1") @DecimalMax("100")
    private BigDecimal maxTotalPositionPct = new BigDecimal("70");
    @DecimalMin("1") @DecimalMax("100")
    private BigDecimal maxSinglePositionPct = new BigDecimal("10");
    @DecimalMin("0.01") @DecimalMax("20")
    private BigDecimal riskBudgetPct = new BigDecimal("1");
    @DecimalMin("0") @DecimalMax("0.02")
    private BigDecimal commissionRate = QuantTradingCostDefaults.COMMISSION_RATE;
    @DecimalMin("0") @DecimalMax("100")
    private BigDecimal minimumCommission = QuantTradingCostDefaults.MINIMUM_COMMISSION;
    @DecimalMin("0") @DecimalMax("0.02")
    private BigDecimal stampDutyRate = QuantTradingCostDefaults.STAMP_DUTY_RATE;
    @DecimalMin("0") @DecimalMax("0.02")
    private BigDecimal transferFeeRate = QuantTradingCostDefaults.TRANSFER_FEE_RATE;
    @DecimalMin("0") @DecimalMax("0.02")
    private BigDecimal slippageRate = QuantTradingCostDefaults.SLIPPAGE_RATE;
    @DecimalMin("0.01") @DecimalMax("100")
    private BigDecimal maxParticipationPct = new BigDecimal("5");

    @Min(value = 1, message = "回测数量不能小于1")
    @Max(value = 200, message = "单次最多回测200只标的")
    private Integer limit = 100;
}
