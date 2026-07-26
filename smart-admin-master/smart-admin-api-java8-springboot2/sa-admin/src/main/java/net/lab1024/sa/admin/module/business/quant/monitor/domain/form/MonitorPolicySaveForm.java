package net.lab1024.sa.admin.module.business.quant.monitor.domain.form;

import lombok.Data;

import javax.validation.constraints.DecimalMax;
import javax.validation.constraints.DecimalMin;
import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import java.math.BigDecimal;

@Data
public class MonitorPolicySaveForm {
    @NotNull @Min(0) @Max(20) private Integer maxStaleTradingDays;
    @NotNull @DecimalMin("0") @DecimalMax("100") private BigDecimal minCompleteRatioPct;
    @NotNull @Min(1) @Max(20) private Integer taskFailureThreshold;
    @NotNull @DecimalMin("0.01") @DecimalMax("100") private BigDecimal maxDailyLossPct;
    @NotNull @DecimalMin("0.01") @DecimalMax("100") private BigDecimal maxDrawdownPct;
    @NotNull @Min(1) @Max(100) private Integer maxConsecutiveLosses;
    @NotNull private Boolean enabledFlag;
    @NotBlank private String operationReason;
}
