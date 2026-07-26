package net.lab1024.sa.admin.module.business.quant.monitor.domain.form;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;

@Data
public class AlertAcknowledgeForm {
    @NotNull private Long alertId;
    @NotBlank private String note;
}
