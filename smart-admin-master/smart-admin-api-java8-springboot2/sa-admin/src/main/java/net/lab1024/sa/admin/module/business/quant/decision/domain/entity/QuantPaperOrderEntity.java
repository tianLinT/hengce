package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 模拟委托实体，记录交易计划转化后的买卖请求及执行状态。
 */
@Data
@TableName("t_quant_paper_order")
public class QuantPaperOrderEntity {
    /**
     * 模拟委托主键或关联委托ID。
     */
    @TableId(type = IdType.AUTO)
    private Long orderId;
    /**
     * 模拟交易账户主键或关联账户ID。
     */
    private Long accountId;
    /**
     * 模拟交易计划主键或关联计划ID。
     */
    private Long planId;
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
     * 产生策略信号的交易日期。
     */
    private LocalDate signalDate;
    /**
     * 计划执行委托的交易日期。
     */
    private LocalDate orderDate;
    /**
     * 交易方向，例如BUY或SELL。
     */
    private String side;
    /**
     * 委托请求数量。
     */
    private BigDecimal requestedQuantity;
    /**
     * 累计成交数量。
     */
    private BigDecimal filledQuantity;
    /**
     * 委托状态。
     */
    private String orderStatus;
    /**
     * 委托未执行、失败或调整的原因。
     */
    private String reason;
    /**
     * 记录创建时间。
     */
    private LocalDateTime createTime;
}
