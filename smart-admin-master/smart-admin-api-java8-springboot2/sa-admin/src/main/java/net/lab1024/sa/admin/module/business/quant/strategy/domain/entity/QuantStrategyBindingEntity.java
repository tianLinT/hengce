package net.lab1024.sa.admin.module.business.quant.strategy.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_quant_strategy_binding")
/**
 * 策略应用范围绑定实体。
 *
 * <p>通过绑定类型和目标ID，将策略关联到自选分组或单只证券。</p>
 */
public class QuantStrategyBindingEntity {
    /** 绑定记录主键。 */
    @TableId(type = IdType.AUTO)
    private Long bindingId;
    /** 关联的策略主键。 */
    private Long strategyId;
    /** 绑定类型，例如GROUP或SECURITY。 */
    private String bindingType;
    /** 自选分组ID或证券ID，具体含义由bindingType决定。 */
    private Long targetId;
    /** 绑定创建时间。 */
    private LocalDateTime createTime;
}
