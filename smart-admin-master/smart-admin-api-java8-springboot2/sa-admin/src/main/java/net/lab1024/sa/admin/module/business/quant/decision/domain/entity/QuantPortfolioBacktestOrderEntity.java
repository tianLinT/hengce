package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
@TableName("t_quant_portfolio_backtest_order")
public class QuantPortfolioBacktestOrderEntity {
    @TableId(type = IdType.AUTO)
    private Long orderId;
    private Long runId;
    private LocalDate signalDate;
    private LocalDate tradeDate;
    private Long securityId;
    private String symbol;
    private String securityName;
    private String side;
    private String orderStatus;
    private BigDecimal requestedQuantity;
    private BigDecimal filledQuantity;
    private BigDecimal fillPrice;
    private BigDecimal amount;
    private BigDecimal fee;
    private Integer score;
    private String reason;
}
