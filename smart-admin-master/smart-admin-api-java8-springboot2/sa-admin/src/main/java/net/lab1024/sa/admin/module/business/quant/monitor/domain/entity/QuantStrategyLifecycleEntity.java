package net.lab1024.sa.admin.module.business.quant.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 量化策略生命周期实体，记录策略启用、暂停或退役等当前状态。
 */
@Data
@TableName("t_quant_strategy_lifecycle")
public class QuantStrategyLifecycleEntity {
    /**
     * 策略生命周期记录主键。
     */
    @TableId(type = IdType.AUTO)
    private Long lifecycleId;
    /**
     * 记录所属用户ID。
     */
    private Long employeeId;
    /**
     * 策略作用域，例如FACTOR_VERSION或CUSTOM。
     */
    private String strategyScope;
    /**
     * 作用域内对应的策略或版本ID。
     */
    private Long strategyRefId;
    /**
     * 策略显示名称。
     */
    private String strategyName;
    /**
     * 策略当前生命周期状态。
     */
    private String strategyState;
    /**
     * 进入当前状态的原因。
     */
    private String stateReason;
    /**
     * 最后变更策略状态的用户ID。
     */
    private Long changedBy;
    /**
     * 策略状态最后变更时间。
     */
    private LocalDateTime stateChangedTime;
    /**
     * 记录创建时间。
     */
    private LocalDateTime createTime;
    /**
     * 记录最后更新时间。
     */
    private LocalDateTime updateTime;
}
