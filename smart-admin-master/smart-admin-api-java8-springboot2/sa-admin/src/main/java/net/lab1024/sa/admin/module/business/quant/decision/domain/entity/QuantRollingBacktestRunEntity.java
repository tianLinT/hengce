package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 滚动样本外验证运行实体，汇总多个训练与验证窗口的稳定性结论。
 */
@Data
@TableName("t_quant_rolling_backtest_run")
public class QuantRollingBacktestRunEntity {
    /**
     * 所属回测运行主键或当前运行主键。
     */
    @TableId(type = IdType.AUTO)
    private Long runId;
    /**
     * 发起回测的用户ID。
     */
    private Long employeeId;
    /**
     * 回测使用的策略版本ID。
     */
    private Long strategyVersionId;
    /**
     * 回测使用的策略版本名称快照。
     */
    private String strategyVersionName;
    /**
     * 策略参数的不可变JSON快照。
     */
    private String strategyConfigJson;
    /**
     * 回测证券池说明。
     */
    private String poolDescription;
    /**
     * 参与回测的证券数量。
     */
    private Integer securityCount;
    /**
     * 业绩比较基准代码。
     */
    private String benchmarkCode;
    /**
     * 回测起始日期。
     */
    private LocalDate startDate;
    /**
     * 回测结束日期。
     */
    private LocalDate endDate;
    /**
     * 本次验证允许使用的数据截止日期。
     */
    private LocalDate dataCutoffDate;
    /**
     * 每个训练区间包含的月数。
     */
    private Integer trainingMonths;
    /**
     * 每个样本外验证区间包含的月数。
     */
    private Integer validationMonths;
    /**
     * 滚动到下一个窗口时前移的月数。
     */
    private Integer stepMonths;
    /**
     * 本次运行生成的验证窗口总数。
     */
    private Integer windowCount;
    /**
     * 达到验收标准的验证窗口数量。
     */
    private Integer qualifiedWindowCount;
    /**
     * 所有样本外验证窗口的平均收益率。
     */
    private BigDecimal averageValidationReturnPct;
    /**
     * 所有窗口的平均超额收益率。
     */
    private BigDecimal averageExcessReturnPct;
    /**
     * 所有验证窗口最大回撤的平均值。
     */
    private BigDecimal averageMaxDrawdownPct;
    /**
     * 参数轻微变化时结果是否存在明显敏感性风险。
     */
    private Boolean sensitivityRisk;
    /**
     * 滚动验证结论代码，例如UNSTABLE、NEED_MORE_DATA或READY_FOR_PAPER。
     */
    private String conclusion;
    /**
     * 滚动验证结论的显示名称。
     */
    private String conclusionLabel;
    /**
     * 滚动验证结果说明。
     */
    private String description;
    /**
     * 股票池幸存者偏差及其影响说明。
     */
    private String survivorBiasNote;
    /**
     * 回测股票池、资金、成本和策略参数JSON快照。
     */
    private String parametersJson;
    /**
     * 记录创建时间。
     */
    private LocalDateTime createTime;
}
