package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 量化策略版本实体，将一组因子权重和交易参数保存为可追溯版本。
 */
@Data
@TableName("t_quant_strategy_version")
public class QuantStrategyVersionEntity {
    /**
     * 策略版本主键。
     */
    @TableId(type = IdType.AUTO)
    private Long versionId;
    /**
     * 策略版本名称。
     */
    private String versionName;
    /**
     * 备注说明。
     */
    private String remark;
    /**
     * 是否为当前启用的策略版本。
     */
    private Boolean activeFlag;
    /** 最近一次专业验证状态。 */
    private String validationStatus;
    /** 支撑当前验证结论的最近一次滚动验证运行ID。 */
    private Long validationRunId;
    /** 最近一次验证结论生成时间。 */
    private LocalDateTime validationTime;
    /** 最近一次验证结论及未通过原因。 */
    private String validationNote;
    /** 当前版本是否满足后端启用门槛，仅用于接口展示。 */
    @TableField(exist = false)
    private Boolean activationAllowed;
    /** 不允许启用时给前端展示的明确原因，仅用于接口展示。 */
    @TableField(exist = false)
    private String activationBlockReason;
    /** 后端汇总的启用证据摘要，仅用于接口展示。 */
    @TableField(exist = false)
    private String evidenceSummary;
    /** 后端汇总的风险标签，仅用于接口展示。 */
    @TableField(exist = false)
    private List<String> evidenceRiskTags = new ArrayList<>();
    /** 最近滚动验证运行ID，仅用于接口展示。 */
    @TableField(exist = false)
    private Long latestRollingRunId;
    /** 最近因子分层验证运行ID，仅用于接口展示。 */
    @TableField(exist = false)
    private Long latestFactorLayerRunId;
    /** 统一治理状态，仅用于接口展示。 */
    @TableField(exist = false)
    private String governanceStatus;
    /** 统一治理状态中文名称，仅用于接口展示。 */
    @TableField(exist = false)
    private String governanceStatusLabel;
    /** 当前治理状态的证据或阻断原因，仅用于接口展示。 */
    @TableField(exist = false)
    private String governanceReason;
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
    private BigDecimal atrStopMultiplier;
    /**
     * ATR止盈倍数。
     */
    private BigDecimal atrTakeProfitMultiplier;
    /**
     * 策略允许的最大持仓交易日数。
     */
    private Integer maxHoldingDays;
    /**
     * 同一标的卖出后再次买入的冷却交易日数。
     */
    private Integer cooldownDays;
    /**
     * 记录创建时间。
     */
    private LocalDateTime createTime;
    /**
     * 记录最后更新时间。
     */
    private LocalDateTime updateTime;
}




