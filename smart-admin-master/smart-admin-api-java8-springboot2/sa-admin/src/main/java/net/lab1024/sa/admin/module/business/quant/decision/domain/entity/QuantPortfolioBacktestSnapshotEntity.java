package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
@TableName("t_quant_portfolio_backtest_snapshot")
public class QuantPortfolioBacktestSnapshotEntity {
    @TableId(type = IdType.AUTO)
    private Long snapshotId;
    private Long runId;
    private LocalDate tradeDate;
    private BigDecimal cash;
    private BigDecimal marketValue;
    private BigDecimal totalEquity;
    private BigDecimal positionPct;
    private Integer positionCount;
    private BigDecimal benchmarkEquity;
}
