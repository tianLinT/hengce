package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("t_quant_strategy_version")
public class QuantStrategyVersionEntity {
    @TableId(type = IdType.AUTO) private Long versionId;
    private String versionName;
    private String remark;
    private Boolean activeFlag;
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
    private BigDecimal atrStopMultiplier;
    private BigDecimal atrTakeProfitMultiplier;
    private Integer maxHoldingDays;
    private Integer cooldownDays;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
