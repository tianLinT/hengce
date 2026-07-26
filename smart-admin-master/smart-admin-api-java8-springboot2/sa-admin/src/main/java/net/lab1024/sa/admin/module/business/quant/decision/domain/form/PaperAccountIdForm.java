package net.lab1024.sa.admin.module.business.quant.decision.domain.form;

import lombok.Data;

import javax.validation.constraints.NotNull;
import java.time.LocalDate;

@Data
public class PaperAccountIdForm {
    @NotNull(message = "模拟账户不能为空") private Long accountId;
    private LocalDate tradeDate;
}
