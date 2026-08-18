package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 组合回测运行实体，保存一次股票池组合回测的参数和总体绩效。
 */
@Data
@TableName("t_quant_portfolio_backtest_run")
public class QuantPortfolioBacktestRunEntity {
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
     * 证券池类型，例如全市场或自选分组。
     */
    private String poolType;
    /**
     * 回测证券类型，例如STOCK、ETF或ALL。
     */
    private String securityType;
    /**
     * 自选股票池对应的分组ID。
     */
    private Long watchlistGroupId;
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
    /**
     * 回测价格复权口径：forward/forward_additive/none。
     */
    private String adjustType;
    /**
     * 回测区间触发的企业行为事件数。
     */
    private Integer corporateActionCount;
    /**
     * 企业行为带来的现金变化，例如现金分红和配股支出。
     */
    private BigDecimal corporateActionCashAmount;
    /**
     * 企业行为带来的股数变化，例如送股、转增和拆并股。
     */
    private BigDecimal corporateActionShareDelta;
    /**
     * 企业行为处理摘要。
     */
    private String corporateActionNote;
    private String benchmarkCode;
    /**
     * 基准数据的可用或降级状态。
     */
    private String benchmarkStatus;
    /**
     * 回测起始日期。
     */
    private LocalDate startDate;
    /**
     * 回测结束日期。
     */
    private LocalDate endDate;
    /**
     * 回测初始资金。
     */
    private BigDecimal initialCapital;
    /**
     * 回测结束时账户总权益。
     */
    private BigDecimal finalEquity;
    /**
     * 回测结束时可用现金。
     */
    private BigDecimal finalCash;
    /**
     * 回测区间总收益率，单位为百分比。
     */
    private BigDecimal totalReturnPct;
    /**
     * 折算后的年化收益率，单位为百分比。
     */
    private BigDecimal annualizedReturnPct;
    /**
     * 回测期间最大回撤，单位为百分比。
     */
    private BigDecimal maxDrawdownPct;
    /**
     * 按回测收益序列计算的夏普比率。
     */
    private BigDecimal sharpeRatio;
    /**
     * 仅使用下行波动衡量风险调整收益的 Sortino 比率。
     */
    private BigDecimal sortinoRatio;
    /**
     * 年化收益率与最大回撤的比值。
     */
    private BigDecimal calmarRatio;
    /**
     * 回测期间累计换手率，单位为百分比。
     */
    private BigDecimal turnoverRatePct;
    /**
     * 回测产生的佣金、税费和过户费总额。
     */
    private BigDecimal totalFee;
    /**
     * 总交易费用占累计成交额的比例，单位为百分比。
     */
    private BigDecimal feeRatioPct;
    /**
     * 已实现净盈利与已实现净亏损绝对值的比率。
     */
    private BigDecimal profitFactor;
    /**
     * 成功完成的交易或成交笔数。
     */
    private Integer tradeCount;
    /**
     * 因风控、涨跌停、停牌或资金不足等原因失败的委托数量。
     */
    private Integer failedOrderCount;
    /**
     * 回测期间实际出现的最大同时持仓数量。
     */
    private Integer maxObservedPositionCount;
    /**
     * 同期基准收益率，单位为百分比。
     */
    private BigDecimal benchmarkReturnPct;
    /**
     * 策略收益率减去基准收益率后的超额收益。
     */
    private BigDecimal excessReturnPct;
    /**
     * 基准数据来源或降级说明。
     */
    private String benchmarkNote;
    /**
     * 组合行业集中度检查结果。
     */
    private String industryConcentrationStatus;
    /**
     * 本次回测实际采用的信号、撮合、费用与交易限制说明。
     */
    private String executionAuditNote;
    /**
     * 回测股票池、资金、成本和策略参数JSON快照。
     */
    private String parametersJson;
    /**
     * 记录创建时间。
     */
    private LocalDateTime createTime;
}
