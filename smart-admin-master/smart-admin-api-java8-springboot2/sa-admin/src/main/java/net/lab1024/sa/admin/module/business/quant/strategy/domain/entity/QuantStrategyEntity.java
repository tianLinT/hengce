package net.lab1024.sa.admin.module.business.quant.strategy.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_quant_strategy")
/**
 * 用户自定义量化策略实体。
 *
 * <p>策略条件以结构化JSON保存在 {@code ruleJson}，执行时生成研究信号，不自动下单。</p>
 */
public class QuantStrategyEntity {
    /** 策略主键。 */
    @TableId(type = IdType.AUTO)
    private Long strategyId;
    /** 策略所属用户ID。 */
    private Long employeeId;
    /** 用户可见的策略名称。 */
    private String strategyName;
    /** 策略唯一编码。 */
    private String strategyCode;
    /** 策略类型。 */
    private String strategyType;
    /** 结构化策略规则JSON。 */
    private String ruleJson;
    /** 是否允许执行。 */
    private Boolean enabledFlag;
    /** 乐观锁或规则版本号。 */
    private Integer version;
    /** 策略说明或备注。 */
    private String remark;
    /** 软删除标记。 */
    private Boolean deletedFlag;
    /** 记录创建时间。 */
    private LocalDateTime createTime;
    /** 记录最后更新时间。 */
    private LocalDateTime updateTime;
}
