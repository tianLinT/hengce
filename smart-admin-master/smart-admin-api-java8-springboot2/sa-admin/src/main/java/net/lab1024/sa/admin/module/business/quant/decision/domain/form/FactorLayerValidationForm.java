package net.lab1024.sa.admin.module.business.quant.decision.domain.form;

import lombok.Data;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import java.time.LocalDate;

/**
 * 因子分层收益验证表单。
 */
@Data
public class FactorLayerValidationForm {
    /** 标的类型：ALL / STOCK / ETF / CONVERTIBLE_BOND。 */
    private String securityType = "STOCK";
    /** 策略版本ID；为空时使用当前启用配置。 */
    private Long strategyVersionId;
    /** 评分开始日期。 */
    private LocalDate startDate;
    /** 评分结束日期。 */
    private LocalDate endDate;
    /** 复权口径，默认前复权。 */
    private String adjustType = "forward";
    /** 样本标的数量上限。 */
    @Min(20)
    @Max(1000)
    private Integer sampleLimit = 200;
    /** 未来持有交易日数。 */
    @Min(1)
    @Max(60)
    private Integer holdingDays = 5;
    /** 分层数量。 */
    @Min(3)
    @Max(10)
    private Integer layerCount = 5;
    /** 是否执行局部参数敏感性分析。 */
    private Boolean sensitivityEnabled = true;
    /** 持有天数扰动幅度，用于判断结论是否只在单一参数下成立。 */
    @Min(1)
    @Max(10)
    private Integer sensitivityStep = 2;
}
