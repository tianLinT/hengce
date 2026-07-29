package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 当前量化因子配置实体，保存因子权重、决策阈值和退出参数。
 */
@Data
@TableName("t_quant_factor_config")
public class QuantFactorConfigEntity {
    /**
     * 当前生效配置主键。
     */
    @TableId
    private Integer configId;
    /**
     * 趋势因子权重。
     */
    private Integer trendWeight;
    /**
     * 动量因子权重。
     */
    private Integer momentumWeight;
    /**
     * 量价因子权重。
     */
    private Integer volumeWeight;
    /**
     * 波动风险因子权重。
     */
    private Integer riskWeight;
    /**
     * 走势稳定性因子权重。
     */
    private Integer stabilityWeight;
    /**
     * 基本面因子权重。
     */
    private Integer fundamentalWeight;
    /**
     * 触发买入或加仓建议的最低综合评分。
     */
    private Integer buyScore;
    /**
     * 触发继续持有建议的最低综合评分。
     */
    private Integer holdScore;
    /**
     * 低于该值时触发卖出建议的评分阈值。
     */
    private Integer sellScore;
    /**
     * 触发减仓时建议卖出的持仓比例，单位为百分比。
     */
    private Integer reducePositionPct;
    /**
     * ATR止损倍数。
     */
    private java.math.BigDecimal atrStopMultiplier;
    /**
     * ATR止盈倍数。
     */
    private java.math.BigDecimal atrTakeProfitMultiplier;
    /**
     * 策略允许的最大持仓交易日数。
     */
    private Integer maxHoldingDays;
    /**
     * 同一标的卖出后再次买入的冷却交易日数。
     */
    private Integer cooldownDays;
}
