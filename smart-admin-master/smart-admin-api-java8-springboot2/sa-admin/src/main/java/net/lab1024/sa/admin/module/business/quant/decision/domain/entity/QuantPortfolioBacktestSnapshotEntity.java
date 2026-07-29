package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 组合回测每日快照实体，记录现金、持仓市值、权益和基准曲线。
 */
@Data
@TableName("t_quant_portfolio_backtest_snapshot")
public class QuantPortfolioBacktestSnapshotEntity {
    /**
     * 组合回测每日快照主键。
     */
    @TableId(type = IdType.AUTO)
    private Long snapshotId;
    /**
     * 所属回测运行主键或当前运行主键。
     */
    private Long runId;
    /**
     * 快照、委托或持仓所属交易日期。
     */
    private LocalDate tradeDate;
    /**
     * 当日收盘后的可用现金。
     */
    private BigDecimal cash;
    /**
     * 持仓证券总市值。
     */
    private BigDecimal marketValue;
    /**
     * 现金与持仓市值合计的总权益。
     */
    private BigDecimal totalEquity;
    /**
     * 持仓市值占总权益的比例。
     */
    private BigDecimal positionPct;
    /**
     * 当日持有的证券数量。
     */
    private Integer positionCount;
    /**
     * 以初始资金归一化后的基准权益。
     */
    private BigDecimal benchmarkEquity;
}
