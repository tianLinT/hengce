package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 组合回测持仓快照实体，按交易日保存单只证券的数量、成本和盈亏。
 */
@Data
@TableName("t_quant_portfolio_backtest_holding")
public class QuantPortfolioBacktestHoldingEntity {
    /**
     * 组合回测持仓快照主键。
     */
    @TableId(type = IdType.AUTO)
    private Long holdingId;
    /**
     * 所属回测运行主键或当前运行主键。
     */
    private Long runId;
    /**
     * 快照、委托或持仓所属交易日期。
     */
    private LocalDate tradeDate;
    /**
     * 证券主键。
     */
    private Long securityId;
    /**
     * 证券标准代码。
     */
    private String symbol;
    /**
     * 证券名称。
     */
    private String securityName;
    /**
     * 当日收盘持仓数量。
     */
    private BigDecimal quantity;
    /**
     * 当前持仓的移动平均成本。
     */
    private BigDecimal averageCost;
    /**
     * 当日用于估值的收盘价。
     */
    private BigDecimal closePrice;
    /**
     * 持仓证券总市值。
     */
    private BigDecimal marketValue;
    /**
     * 按收盘价计算的未实现盈亏。
     */
    private BigDecimal unrealizedProfit;
    /**
     * 持仓市值占总权益的比例。
     */
    private BigDecimal positionPct;
}
