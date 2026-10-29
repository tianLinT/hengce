package net.lab1024.sa.admin.module.business.quant.decision.domain.form;

import lombok.Data;
import net.lab1024.sa.admin.module.business.quant.decision.domain.QuantTradingCostDefaults;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.Size;
import javax.validation.constraints.DecimalMax;
import javax.validation.constraints.DecimalMin;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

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
    /** 同时验证的未来交易日周期，holdingDays 会自动合并进该列表。 */
    @Size(min = 1, max = 4, message = "验证周期只能选择1至4项")
    private List<@Min(value = 1, message = "验证周期不能小于1")
            @Max(value = 60, message = "验证周期不能大于60") Integer> horizons = Arrays.asList(5, 10, 20);
    /** 宽基超额收益基准，默认沪深300。 */
    private String benchmarkCode = "000300.SH";
    /** 单组持仓买入到卖出的比例往返成本率，默认与组合回测的比例参数合计一致。 */
    @DecimalMin("0")
    @DecimalMax("0.05")
    private BigDecimal roundTripCostRate = QuantTradingCostDefaults.PROPORTIONAL_ROUND_TRIP_RATE;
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
    /** 是否执行严格 Walk-forward；默认启用。 */
    private Boolean walkForwardEnabled = true;
    /** 每个窗口用于选择参数的训练交易日数。 */
    @Min(126)
    @Max(1260)
    private Integer walkForwardTrainingDays = 504;
    /** 每个窗口的独立样本外交易日数。 */
    @Min(21)
    @Max(252)
    private Integer walkForwardValidationDays = 63;
    /** 相邻窗口向前滚动的交易日数。 */
    @Min(5)
    @Max(126)
    private Integer walkForwardStepDays = 21;
    /** 最多保留最近多少个完整窗口。 */
    @Min(1)
    @Max(24)
    private Integer walkForwardMaxWindows = 12;
    /** 因子权重细搜步长；先执行有界粗搜，再围绕训练窗粗搜最优解做守恒迁移。 */
    @Min(1)
    @Max(5)
    private Integer walkForwardWeightStep = 2;
}
