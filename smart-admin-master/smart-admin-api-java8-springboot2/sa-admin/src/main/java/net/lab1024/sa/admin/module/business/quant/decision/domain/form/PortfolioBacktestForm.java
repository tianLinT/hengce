package net.lab1024.sa.admin.module.business.quant.decision.domain.form;

import lombok.Data;
import lombok.EqualsAndHashCode;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.Pattern;

@Data
@EqualsAndHashCode(callSuper = true)
public class PortfolioBacktestForm extends BatchBacktestForm {

    @Pattern(regexp = "^(MARKET|WATCHLIST)$", message = "股票池只能是市场范围或自选分组")
    private String poolType = "MARKET";
    private Long watchlistGroupId;

    @Min(value = 1, message = "最大持仓数不能小于1")
    @Max(value = 50, message = "最大持仓数不能大于50")
    private Integer maxPositions = 10;

    @Pattern(regexp = "^(000300.SH|000905.SH)$", message = "市场基准只能选择沪深300或中证500")
    private String benchmarkCode = "000300.SH";
}
