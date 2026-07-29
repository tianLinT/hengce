package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 模拟持仓批次实体，按买入成交跟踪原始数量、剩余数量和单位成本。
 */
@Data
@TableName("t_quant_paper_lot")
public class QuantPaperLotEntity {
    /**
     * 持仓批次主键。
     */
    @TableId(type = IdType.AUTO)
    private Long lotId;
    /**
     * 模拟交易账户主键或关联账户ID。
     */
    private Long accountId;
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
     * 形成该批次的买入成交ID。
     */
    private Long buyFillId;
    /**
     * 该持仓批次的买入日期。
     */
    private LocalDate buyDate;
    /**
     * 该批次最初买入数量。
     */
    private BigDecimal originalQuantity;
    /**
     * 该批次当前剩余数量。
     */
    private BigDecimal remainingQuantity;
    /**
     * 包含买入费用后的单位持仓成本。
     */
    private BigDecimal unitCost;
    /**
     * 批次状态，例如OPEN或CLOSED。
     */
    private String lotStatus;
    /**
     * 记录最后更新时间。
     */
    private LocalDateTime updateTime;
}
