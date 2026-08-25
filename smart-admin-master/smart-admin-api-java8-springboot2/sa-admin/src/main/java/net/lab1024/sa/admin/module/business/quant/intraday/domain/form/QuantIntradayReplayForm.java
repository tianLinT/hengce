package net.lab1024.sa.admin.module.business.quant.intraday.domain.form;

import lombok.Data;
import javax.validation.constraints.NotNull;
import java.time.LocalDate;

/** 单标的单交易日分钟顺序回放表单。 */
@Data
public class QuantIntradayReplayForm {
    @NotNull(message = "标的不能为空") private Long securityId;
    @NotNull(message = "回放日期不能为空") private LocalDate tradeDate;
    /** 为空时使用当前启用版本；指定后可用于比较不同盘中策略参数版本。 */
    private Long configId;
}
