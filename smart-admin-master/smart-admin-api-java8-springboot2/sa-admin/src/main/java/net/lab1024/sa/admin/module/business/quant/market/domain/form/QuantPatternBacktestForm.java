package net.lab1024.sa.admin.module.business.quant.market.domain.form;

import lombok.Data;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Pattern;
import java.time.LocalDate;

/** K线形态按历史时点顺序回测请求。 */
@Data
public class QuantPatternBacktestForm {

    /** 证券标的主键。 */
    @NotNull(message = "标的不能为空")
    private Long securityId;

    /** 复权方式。 */
    @Pattern(regexp = "^(forward|forward_additive|none)$", message = "复权方式不正确")
    private String adjustType = "forward";

    /** day、week、month。 */
    @Pattern(regexp = "^(day|week|month)$", message = "形态回测仅支持日线、周线和月线")
    private String period = "day";

    @NotNull(message = "回测开始日期不能为空")
    private LocalDate startDate;

    @NotNull(message = "回测结束日期不能为空")
    private LocalDate endDate;

    /** 每个确认信号最多向后评价的K线根数。 */
    @Min(value = 5, message = "观察周期不能少于5根K线")
    @Max(value = 120, message = "观察周期不能超过120根K线")
    private Integer forwardBars = 20;

    /** 纳入统计的最低形态强度。 */
    @Min(value = 0, message = "最低形态强度不能小于0")
    @Max(value = 100, message = "最低形态强度不能超过100")
    private Integer minConfidence = 55;

    @Min(value = 20, message = "训练窗口不能少于20根K线")
    @Max(value = 1000, message = "训练窗口不能超过1000根K线")
    private Integer trainingBars = 60;

    @Min(value = 5, message = "验证窗口不能少于5根K线")
    @Max(value = 500, message = "验证窗口不能超过500根K线")
    private Integer validationBars = 20;

    @Min(value = 5, message = "滚动步长不能少于5根K线")
    @Max(value = 500, message = "滚动步长不能超过500根K线")
    private Integer stepBars = 20;

    @Min(value = 1, message = "滚动窗口至少为1个")
    @Max(value = 12, message = "滚动窗口不能超过12个")
    private Integer maxWindows = 6;
}