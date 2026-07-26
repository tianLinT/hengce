package net.lab1024.sa.admin.module.business.quant.monitor.domain.form;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import java.time.LocalDate;

@Data
public class MonitorReportGenerateForm {
    @NotBlank private String reportType;
    private LocalDate periodEnd;
}
