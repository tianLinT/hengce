package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 滚动回测参数敏感性实体，记录不同阈值场景下的稳定性表现。
 */
@Data
@TableName("t_quant_rolling_backtest_sensitivity")
public class QuantRollingBacktestSensitivityEntity {
    /**
     * 参数敏感性记录主键。
     */
    @TableId(type = IdType.AUTO)
    private Long sensitivityId;
    /**
     * 所属回测运行主键或当前运行主键。
     */
    private Long runId;
    /**
     * 参数扰动场景代码。
     */
    private String scenarioCode;
    /**
     * 参数扰动场景名称。
     */
    private String scenarioLabel;
    /**
     * 该敏感性场景使用的买入评分阈值。
     */
    private Integer buyScore;
    /**
     * 该场景所有验证窗口的平均收益率。
     */
    private BigDecimal averageReturnPct;
    /**
     * 所有验证窗口最大回撤的平均值。
     */
    private BigDecimal averageMaxDrawdownPct;
    /**
     * 该场景中取得正收益的窗口数量。
     */
    private Integer profitableWindowCount;
    /**
     * 达到验收标准的验证窗口数量。
     */
    private Integer qualifiedWindowCount;
    /**
     * 该场景是否表明策略对参数过度敏感。
     */
    private Boolean sensitiveFlag;
    /**
     * 敏感性判断说明。
     */
    private String note;
}
