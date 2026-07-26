package net.lab1024.sa.admin.module.business.quant.decision.domain.form;

import lombok.Data;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Max;
import javax.validation.constraints.DecimalMax;
import javax.validation.constraints.DecimalMin;
import java.math.BigDecimal;

@Data
public class QuantFactorConfigForm {
    @NotNull @Min(0) private Integer trendWeight;
    @NotNull @Min(0) private Integer momentumWeight;
    @NotNull @Min(0) private Integer volumeWeight;
    @NotNull @Min(0) private Integer riskWeight;
    @NotNull @Min(0) private Integer stabilityWeight;
    @NotNull @Min(0) private Integer fundamentalWeight;
    @NotNull @Min(1) @Max(100) private Integer buyScore;
    @NotNull @Min(1) @Max(100) private Integer holdScore;
    @NotNull @Min(1) @Max(100) private Integer sellScore;
    @NotNull @Min(1) @Max(100) private Integer reducePositionPct;
    @NotNull @DecimalMin("0.1") @DecimalMax("10") private BigDecimal atrStopMultiplier;
    @NotNull @DecimalMin("0.1") @DecimalMax("20") private BigDecimal atrTakeProfitMultiplier;
    @NotNull @Min(1) @Max(500) private Integer maxHoldingDays;
    @NotNull @Min(0) @Max(60) private Integer cooldownDays;
}
