package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 模拟账户每日净值实体，保存交易日结束时的资金、持仓市值和盈亏快照。
 */
@Data
@TableName("t_quant_paper_nav")
public class QuantPaperNavEntity {
    /**
     * 每日净值记录主键。
     */
    @TableId(type = IdType.AUTO)
    private Long navId;
    /**
     * 模拟交易账户主键或关联账户ID。
     */
    private Long accountId;
    /**
     * 成交或净值归属的交易日期。
     */
    private LocalDate tradeDate;
    /**
     * 当前可用现金。
     */
    private BigDecimal availableCash;
    /**
     * 已被委托冻结的现金。
     */
    private BigDecimal frozenCash;
    /**
     * 持仓证券总市值。
     */
    private BigDecimal marketValue;
    /**
     * 账户总权益，等于现金与持仓市值之和。
     */
    private BigDecimal totalEquity;
    /**
     * 本次成交或账户累计已实现盈亏。
     */
    private BigDecimal realizedProfit;
    /**
     * 按当日收盘价计算的未实现盈亏。
     */
    private BigDecimal unrealizedProfit;
    /**
     * 当日持有的证券数量。
     */
    private Integer positionCount;
    /**
     * 记录创建时间。
     */
    private LocalDateTime createTime;
}
