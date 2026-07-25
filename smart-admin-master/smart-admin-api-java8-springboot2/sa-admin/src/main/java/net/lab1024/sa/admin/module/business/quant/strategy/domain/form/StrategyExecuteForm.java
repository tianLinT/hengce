package net.lab1024.sa.admin.module.business.quant.strategy.domain.form;

import lombok.Data;

import javax.validation.constraints.NotNull;

@Data
public class StrategyExecuteForm {
    @NotNull(message = "策略ID不能为空")
    private Long strategyId;
    private String signalStage = "INTRADAY";
}
