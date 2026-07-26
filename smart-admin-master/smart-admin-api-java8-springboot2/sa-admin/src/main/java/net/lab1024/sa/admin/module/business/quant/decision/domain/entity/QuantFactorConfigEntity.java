package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("t_quant_factor_config")
public class QuantFactorConfigEntity {
    @TableId
    private Integer configId;
    private Integer trendWeight;
    private Integer momentumWeight;
    private Integer volumeWeight;
    private Integer riskWeight;
    private Integer stabilityWeight;
    private Integer fundamentalWeight;
    private Integer buyScore;
    private Integer holdScore;
    private Integer sellScore;
    private Integer reducePositionPct;
    private java.math.BigDecimal atrStopMultiplier;
    private java.math.BigDecimal atrTakeProfitMultiplier;
    private Integer maxHoldingDays;
    private Integer cooldownDays;
}
