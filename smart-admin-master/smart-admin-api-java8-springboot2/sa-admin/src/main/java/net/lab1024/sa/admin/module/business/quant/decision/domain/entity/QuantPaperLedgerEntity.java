package net.lab1024.sa.admin.module.business.quant.decision.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 模拟账户资金流水实体，记录每项业务引起的现金变化及冲正关系。
 */
@Data
@TableName("t_quant_paper_ledger")
public class QuantPaperLedgerEntity {
    /**
     * 资金流水主键。
     */
    @TableId(type = IdType.AUTO)
    private Long ledgerId;
    /**
     * 模拟交易账户主键或关联账户ID。
     */
    private Long accountId;
    /**
     * 成交或净值归属的交易日期。
     */
    private LocalDate tradeDate;
    /**
     * 资金业务类型，例如入金、买入、卖出或费用。
     */
    private String businessType;
    /**
     * 关联业务对象类型。
     */
    private String referenceType;
    /**
     * 关联业务对象ID。
     */
    private Long referenceId;
    /**
     * 本次业务引起的现金变动金额。
     */
    private BigDecimal cashChange;
    /**
     * 该笔流水处理后的现金余额。
     */
    private BigDecimal cashBalance;
    /**
     * 业务备注。
     */
    private String note;
    /**
     * 被本流水冲正的原资金流水ID。
     */
    private Long reversalOfLedgerId;
    /**
     * 记录创建时间。
     */
    private LocalDateTime createTime;
}
