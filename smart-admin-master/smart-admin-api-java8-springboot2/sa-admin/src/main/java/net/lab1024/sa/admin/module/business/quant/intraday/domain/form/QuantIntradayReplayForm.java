package net.lab1024.sa.admin.module.business.quant.intraday.domain.form;

import lombok.Data;
import javax.validation.constraints.NotNull;
import java.time.LocalDate;

/** 单标的单交易日分钟顺序回放表单。 */
@Data
public class QuantIntradayReplayForm {
    @NotNull(message = "标的不能为空") private Long securityId;
    @NotNull(message = "回放日期不能为空") private LocalDate tradeDate;
}
