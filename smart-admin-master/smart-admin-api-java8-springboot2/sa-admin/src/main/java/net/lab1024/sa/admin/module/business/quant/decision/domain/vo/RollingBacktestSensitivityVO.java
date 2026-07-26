package net.lab1024.sa.admin.module.business.quant.decision.domain.vo;

import lombok.Data;

import java.math.BigDecimal;

@Data
public class RollingBacktestSensitivityVO {
    private String scenarioCode;
    private String scenarioLabel;
    private Integer buyScore;
    private BigDecimal averageReturnPct;
    private BigDecimal averageMaxDrawdownPct;
    private Integer profitableWindowCount;
    private Integer qualifiedWindowCount;
    private Boolean sensitiveFlag;
    private String note;
}
