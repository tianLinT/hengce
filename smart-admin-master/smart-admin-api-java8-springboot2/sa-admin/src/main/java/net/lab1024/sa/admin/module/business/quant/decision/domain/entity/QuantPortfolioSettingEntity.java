package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("t_quant_portfolio_setting")
/**
 * 用户量化账户与风险偏好配置。
 *
 * <p>仓位百分比字段均使用0到100的百分数口径，例如70表示最大总仓位70%。</p>
 */
public class QuantPortfolioSettingEntity {

    /** 配置主键。 */
    @TableId(type = IdType.AUTO)
    private Long settingId;
    /** 配置所属用户ID。 */
    private Long employeeId;
    /** 用于仓位计算的账户总资金。 */
    private BigDecimal totalCapital;
    /** 最大总仓位百分比。 */
    private BigDecimal maxTotalPositionPct;
    /** 单只标的最大仓位百分比。 */
    private BigDecimal maxSinglePositionPct;
    /** 每笔交易从入场价到止损价允许损失的账户资金百分比。 */
    private BigDecimal riskBudgetPct;
    /** 风险偏好：CONSERVATIVE、BALANCED或AGGRESSIVE。 */
    private String riskProfile;
    /** 记录创建时间。 */
    private LocalDateTime createTime;
    /** 记录最后更新时间。 */
    private LocalDateTime updateTime;
}
