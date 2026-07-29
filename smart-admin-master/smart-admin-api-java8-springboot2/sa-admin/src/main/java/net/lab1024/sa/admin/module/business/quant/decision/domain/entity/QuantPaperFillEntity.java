package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 模拟成交实体，记录委托实际成交的数量、价格、费用和已实现盈亏。
 */
@Data
@TableName("t_quant_paper_fill")
public class QuantPaperFillEntity {
    /**
     * 模拟成交主键。
     */
    @TableId(type = IdType.AUTO)
    private Long fillId;
    /**
     * 模拟交易账户主键或关联账户ID。
     */
    private Long accountId;
    /**
     * 模拟委托主键或关联委托ID。
     */
    private Long orderId;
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
     * 成交或净值归属的交易日期。
     */
    private LocalDate tradeDate;
    /**
     * 交易方向，例如BUY或SELL。
     */
    private String side;
    /**
     * 本次成交数量。
     */
    private BigDecimal quantity;
    /**
     * 模拟成交价格。
     */
    private BigDecimal fillPrice;
    /**
     * 成交金额。
     */
    private BigDecimal amount;
    /**
     * 本次成交总费用。
     */
    private BigDecimal fee;
    /**
     * 本次成交或账户累计已实现盈亏。
     */
    private BigDecimal realizedProfit;
    /**
     * 记录创建时间。
     */
    private LocalDateTime createTime;
}
