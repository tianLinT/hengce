package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 组合回测委托实体，记录信号对应的模拟委托、成交和失败原因。
 */
@Data
@TableName("t_quant_portfolio_backtest_order")
public class QuantPortfolioBacktestOrderEntity {
    /**
     * 组合回测委托主键。
     */
    @TableId(type = IdType.AUTO)
    private Long orderId;
    /**
     * 所属回测运行主键或当前运行主键。
     */
    private Long runId;
    /**
     * 产生委托信号的交易日期。
     */
    private LocalDate signalDate;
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
     * 委托方向，例如BUY或SELL。
     */
    private String side;
    /**
     * 委托执行状态。
     */
    private String orderStatus;
    /**
     * 策略计划委托的数量。
     */
    private BigDecimal requestedQuantity;
    /**
     * 实际模拟成交数量。
     */
    private BigDecimal filledQuantity;
    /**
     * 模拟成交价格。
     */
    private BigDecimal fillPrice;
    /**
     * 模拟成交金额。
     */
    private BigDecimal amount;
    /**
     * 该笔委托产生的交易费用。
     */
    private BigDecimal fee;
    /**
     * 产生委托时的策略综合评分。
     */
    private Integer score;
    /**
     * 委托成交、失败或被风控拦截的原因。
     */
    private String reason;
}
