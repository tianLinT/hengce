package net.lab1024.sa.admin.module.business.quant.decision.domain.form;

import lombok.Data;

import javax.validation.constraints.DecimalMin;
import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.Pattern;
import java.math.BigDecimal;

@Data
public class CandidateQueryForm {

    /** 标的类型：ALL、STOCK 或 ETF。 */
    @Pattern(regexp = "ALL|STOCK|ETF", message = "候选池标的类型不正确")
    private String securityType = "STOCK";
    /** 扫描模式：CLOSE使用最近已收盘日K，INTRADAY对收盘预选结果进行实时复评。 */
    @Pattern(regexp = "CLOSE|INTRADAY", message = "候选池扫描模式不正确")
    private String mode = "CLOSE";
    /** 最低技术评分，范围0-100；默认50用于先确认本地数据是否可扫描。 */
    @Min(value = 50, message = "最低评分不能低于50")
    @Max(value = 95, message = "最低评分不能高于95")
    private Integer minScore = 50;
    /** 返回候选数量上限。 */
    @Min(value = 5, message = "候选数量不能小于5")
    @Max(value = 100, message = "候选数量不能大于100")
    private Integer limit = 20;
    /** 20日日均成交额下限，单位为元；默认0避免初次扫描被流动性条件过滤为空。 */
    @DecimalMin(value = "0", message = "最低日均成交额不能小于0")
    private BigDecimal minAverageAmount = BigDecimal.ZERO;
}
