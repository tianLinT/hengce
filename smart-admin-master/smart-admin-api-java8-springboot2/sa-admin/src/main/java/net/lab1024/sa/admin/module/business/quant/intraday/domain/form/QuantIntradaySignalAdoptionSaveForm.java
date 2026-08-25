package net.lab1024.sa.admin.module.business.quant.intraday.domain.form;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 记录人工是否采纳盘中信号。 */
@Data
public class QuantIntradaySignalAdoptionSaveForm {
    @NotNull(message = "盘中决策ID不能为空")
    private Long decisionId;

    /** EXECUTED=已执行，WATCHED=观察未执行，IGNORED=忽略，CANCELLED=取消记录。 */
    @NotBlank(message = "采纳状态不能为空")
    private String adoptionStatus;

    private BigDecimal executionPrice;
    private BigDecimal executionQuantity;
    private BigDecimal executionAmount;
    private LocalDateTime executionTime;
    private String remark;
}
