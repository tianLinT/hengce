package net.lab1024.sa.admin.module.business.quant.validation.domain.form;

import lombok.Data;

import javax.validation.constraints.DecimalMin;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class LiveTradeSaveForm {
    @NotNull(message = "验证账户不能为空")
    private Long validationAccountId;
    private Long paperFillId;
    @Size(max = 100, message = "成交编号最多100个字符")
    private String externalTradeId;
    @NotBlank(message = "证券代码不能为空")
    @Size(max = 30, message = "证券代码最多30个字符")
    private String symbol;
    @NotNull(message = "成交时间不能为空")
    private LocalDateTime tradeTime;
    @NotBlank(message = "买卖方向不能为空")
    @Pattern(regexp = "BUY|SELL", message = "买卖方向只能为BUY或SELL")
    private String side;
    @NotNull(message = "成交数量不能为空")
    @DecimalMin(value = "0.0001", message = "成交数量必须大于0")
    private BigDecimal quantity;
    @NotNull(message = "成交价格不能为空")
    @DecimalMin(value = "0.000001", message = "成交价格必须大于0")
    private BigDecimal price;
    @DecimalMin(value = "0", message = "佣金不能为负数")
    private BigDecimal commission = BigDecimal.ZERO;
    @DecimalMin(value = "0", message = "印花税不能为负数")
    private BigDecimal stampDuty = BigDecimal.ZERO;
    @DecimalMin(value = "0", message = "过户费不能为负数")
    private BigDecimal transferFee = BigDecimal.ZERO;
    @DecimalMin(value = "0", message = "其他费用不能为负数")
    private BigDecimal otherFee = BigDecimal.ZERO;
    @Size(max = 500, message = "备注最多500个字符")
    private String remark;
}
