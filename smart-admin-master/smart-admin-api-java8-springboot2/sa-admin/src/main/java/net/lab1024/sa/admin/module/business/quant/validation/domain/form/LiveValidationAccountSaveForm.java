package net.lab1024.sa.admin.module.business.quant.validation.domain.form;

import lombok.Data;

import javax.validation.constraints.DecimalMin;
import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;
import java.math.BigDecimal;

@Data
public class LiveValidationAccountSaveForm {
    @NotNull(message = "模拟账户不能为空")
    private Long paperAccountId;
    @NotBlank(message = "验证账户名称不能为空")
    @Size(max = 50, message = "验证账户名称最多50个字符")
    private String accountName;
    @Size(max = 50, message = "券商账户别名最多50个字符")
    private String brokerAlias;
    @NotNull(message = "计划验证资金不能为空")
    @DecimalMin(value = "1", message = "计划验证资金必须大于0")
    private BigDecimal initialCapital;
    @NotNull(message = "资金阶段不能为空")
    @Min(value = 1, message = "资金阶段不能低于1%")
    @Max(value = 50, message = "当前阶段资金比例不能高于50%")
    private Integer capitalStagePct;
    @NotBlank(message = "账户状态不能为空")
    @Pattern(regexp = "PREPARING|RUNNING|PAUSED|COMPLETED", message = "账户状态不正确")
    private String accountStatus;
    @Size(max = 500, message = "说明最多500个字符")
    private String note;
    @NotBlank(message = "操作原因不能为空")
    @Size(max = 500, message = "操作原因最多500个字符")
    private String operationReason;
}
