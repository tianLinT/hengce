package net.lab1024.sa.admin.module.business.quant.decision.domain.form;

import lombok.Data;

import javax.validation.constraints.DecimalMin;
import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.Pattern;
import java.math.BigDecimal;

@Data
public class CandidateQueryForm {

    @Pattern(regexp = "ALL|STOCK|ETF", message = "候选池标的类型不正确")
    private String securityType = "STOCK";

    @Min(value = 50, message = "最低评分不能低于50")
    @Max(value = 95, message = "最低评分不能高于95")
    private Integer minScore = 70;

    @Min(value = 5, message = "候选数量不能小于5")
    @Max(value = 100, message = "候选数量不能大于100")
    private Integer limit = 20;

    @DecimalMin(value = "0", message = "最低日均成交额不能小于0")
    private BigDecimal minAverageAmount = new BigDecimal("50000000");
}
