package net.lab1024.sa.admin.module.business.quant.decision.domain.form;

import lombok.Data;

import javax.validation.constraints.NotNull;

@Data
public class DecisionAnalyzeForm {

    @NotNull(message = "标的不能为空")
    private Long securityId;
    private Boolean forceRefresh = false;
}
