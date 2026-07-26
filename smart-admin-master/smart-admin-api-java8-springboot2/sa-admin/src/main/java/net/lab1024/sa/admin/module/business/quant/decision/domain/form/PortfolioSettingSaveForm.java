package net.lab1024.sa.admin.module.business.quant.decision.domain.form;

import lombok.Data;

import javax.validation.constraints.DecimalMax;
import javax.validation.constraints.DecimalMin;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Pattern;
import java.math.BigDecimal;

@Data
public class PortfolioSettingSaveForm {

    @NotNull(message = "账户总资金不能为空")
    @DecimalMin(value = "1", message = "账户总资金必须大于0")
    private BigDecimal totalCapital;

    @NotNull(message = "总仓位上限不能为空")
    @DecimalMin(value = "1", message = "总仓位上限不能小于1%")
    @DecimalMax(value = "100", message = "总仓位上限不能大于100%")
    private BigDecimal maxTotalPositionPct;

    @NotNull(message = "单只仓位上限不能为空")
    @DecimalMin(value = "1", message = "单只仓位上限不能小于1%")
    @DecimalMax(value = "100", message = "单只仓位上限不能大于100%")
    private BigDecimal maxSinglePositionPct;

    @NotNull(message = "单笔风险预算不能为空")
    @DecimalMin(value = "0.01", message = "单笔风险预算不能小于0.01%")
    @DecimalMax(value = "20", message = "单笔风险预算不能大于20%")
    private BigDecimal riskBudgetPct;

    @Pattern(regexp = "CONSERVATIVE|BALANCED|AGGRESSIVE", message = "风险偏好不正确")
    private String riskProfile = "BALANCED";
}
