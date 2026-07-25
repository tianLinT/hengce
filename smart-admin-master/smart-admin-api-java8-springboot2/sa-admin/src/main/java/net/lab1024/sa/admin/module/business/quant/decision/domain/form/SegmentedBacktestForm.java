package net.lab1024.sa.admin.module.business.quant.decision.domain.form;

import lombok.Data;
import lombok.EqualsAndHashCode;
import javax.validation.constraints.NotNull;
import java.time.LocalDate;

@Data
@EqualsAndHashCode(callSuper = true)
public class SegmentedBacktestForm extends BatchBacktestForm {
    @NotNull private LocalDate tuningStartDate;
    @NotNull private LocalDate tuningEndDate;
    @NotNull private LocalDate validationStartDate;
    @NotNull private LocalDate validationEndDate;
}
