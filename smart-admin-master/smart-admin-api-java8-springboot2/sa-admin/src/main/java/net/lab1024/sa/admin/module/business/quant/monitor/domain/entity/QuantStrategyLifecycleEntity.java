package net.lab1024.sa.admin.module.business.quant.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_quant_strategy_lifecycle")
public class QuantStrategyLifecycleEntity {
    @TableId(type = IdType.AUTO) private Long lifecycleId;
    private Long employeeId;
    private String strategyScope;
    private Long strategyRefId;
    private String strategyName;
    private String strategyState;
    private String stateReason;
    private Long changedBy;
    private LocalDateTime stateChangedTime;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
