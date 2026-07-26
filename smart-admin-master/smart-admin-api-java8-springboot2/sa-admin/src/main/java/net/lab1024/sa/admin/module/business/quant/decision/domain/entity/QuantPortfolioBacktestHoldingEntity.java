package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
@TableName("t_quant_portfolio_backtest_holding")
public class QuantPortfolioBacktestHoldingEntity {
    @TableId(type = IdType.AUTO)
    private Long holdingId;
    private Long runId;
    private LocalDate tradeDate;
    private Long securityId;
    private String symbol;
    private String securityName;
    private BigDecimal quantity;
    private BigDecimal averageCost;
    private BigDecimal closePrice;
    private BigDecimal marketValue;
    private BigDecimal unrealizedProfit;
    private BigDecimal positionPct;
}
