package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;

@Data
@TableName("t_quant_rolling_backtest_sensitivity")
public class QuantRollingBacktestSensitivityEntity {
    @TableId(type = IdType.AUTO) private Long sensitivityId;
    private Long runId;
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
