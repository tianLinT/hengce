package net.lab1024.sa.admin.module.business.quant.decision.domain.form;

import lombok.Data;

import javax.validation.constraints.DecimalMin;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class PaperCashAdjustmentForm {
    @NotNull(message = "模拟账户不能为空") private Long accountId;
    @NotNull(message = "业务日期不能为空") private LocalDate tradeDate;
    @Pattern(regexp = "^(DIVIDEND|ADJUSTMENT)$", message = "资金业务类型不正确") private String businessType;
    @NotNull @DecimalMin(value = "0.01", message = "金额必须大于0") private BigDecimal amount;
    @NotBlank @Size(max = 500) private String note;
}
