package net.lab1024.sa.admin.module.business.quant.market.domain.form;

import lombok.Data;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Pattern;

/** K线形态研判请求。 */
@Data
public class QuantPatternAnalysisForm {

    /** 证券标的主键。 */
    @NotNull(message = "标的不能为空")
    private Long securityId;

    /** 复权方式，默认前复权。 */
    @Pattern(regexp = "^(forward|forward_additive|none)$", message = "复权方式不正确")
    private String adjustType = "forward";

    /** 分析周期，目前支持日、周、月。 */
    @Pattern(regexp = "^(day|week|month)$", message = "形态研判仅支持日线、周线和月线")
    private String period = "day";

    /** 查询的原始日K数量。 */
    @Min(value = 120, message = "至少需要120根日K")
    @Max(value = 1500, message = "最多分析1500根日K")
    private Integer count = 600;
}
