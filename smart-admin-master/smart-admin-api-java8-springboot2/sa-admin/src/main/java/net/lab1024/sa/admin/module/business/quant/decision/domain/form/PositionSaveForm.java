package net.lab1024.sa.admin.module.business.quant.decision.domain.form;

import lombok.Data;
import org.hibernate.validator.constraints.Length;

import javax.validation.constraints.DecimalMin;
import javax.validation.constraints.Digits;
import javax.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class PositionSaveForm {

    private Long positionId;

    @NotNull(message = "标的不能为空")
    private Long securityId;

    @NotNull(message = "持仓数量不能为空")
    @DecimalMin(value = "0.0001", message = "持仓数量必须大于0")
    @Digits(integer = 16, fraction = 4, message = "持仓数量格式不正确")
    private BigDecimal quantity;

    @DecimalMin(value = "0", message = "可用数量不能小于0")
    @Digits(integer = 16, fraction = 4, message = "可用数量格式不正确")
    private BigDecimal availableQuantity;

    @NotNull(message = "成本价不能为空")
    @DecimalMin(value = "0.000001", message = "成本价必须大于0")
    @Digits(integer = 12, fraction = 6, message = "成本价格式不正确")
    private BigDecimal costPrice;

    @DecimalMin(value = "0.01", message = "持仓金额必须大于0")
    @Digits(integer = 18, fraction = 2, message = "持仓金额格式不正确")
    private BigDecimal positionAmount;

    private LocalDate firstBuyDate;

    @Length(max = 255, message = "备注最多255个字符")
    private String remark;
}
