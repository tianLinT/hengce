package net.lab1024.sa.admin.module.business.quant.monitor.domain.form;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;

@Data
public class StrategyStateChangeForm {
    @NotBlank private String strategyScope;
    @NotNull private Long strategyRefId;
    @NotBlank private String strategyState;
    @NotBlank private String reason;
}
