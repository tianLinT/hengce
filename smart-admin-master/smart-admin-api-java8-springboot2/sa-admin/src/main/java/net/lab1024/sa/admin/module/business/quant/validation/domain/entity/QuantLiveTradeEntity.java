package net.lab1024.sa.admin.module.business.quant.validation.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 人工录入的真实成交实体，不连接券商下单，仅保存手工或文件导入的成交记录。
 */
@Data
@TableName("t_quant_live_trade")
public class QuantLiveTradeEntity {
    /**
     * 真实成交记录主键。
     */
    @TableId(type = IdType.AUTO)
    private Long liveTradeId;
    /**
     * 实盘验证账户主键或关联账户ID。
     */
    private Long validationAccountId;
    /**
     * 记录所属用户ID。
     */
    private Long employeeId;
    /**
     * 匹配的模拟成交ID，未匹配时为空。
     */
    private Long paperFillId;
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
     * 券商成交编号，用于防止重复导入。
     */
    private String externalTradeId;
    /**
     * 真实成交时间。
     */
    private LocalDateTime tradeTime;
    /**
     * 交易方向，例如BUY或SELL。
     */
    private String side;
    /**
     * 真实成交数量。
     */
    private BigDecimal quantity;
    /**
     * 真实成交价格。
     */
    private BigDecimal price;
    /**
     * 真实成交金额。
     */
    private BigDecimal amount;
    /**
     * 券商收取的佣金金额。
     */
    private BigDecimal commission;
    /**
     * 成交产生的印花税金额。
     */
    private BigDecimal stampDuty;
    /**
     * 成交产生的过户费金额。
     */
    private BigDecimal transferFee;
    /**
     * 其他交易费用。
     */
    private BigDecimal otherFee;
    /**
     * 该笔成交的全部费用合计。
     */
    private BigDecimal totalFee;
    /**
     * 记录来源，例如MANUAL或CSV。
     */
    private String sourceType;
    /**
     * 文件导入批次号。
     */
    private String importBatchNo;
    /**
     * 成交记录状态，例如ACTIVE或VOIDED。
     */
    private String tradeStatus;
    /**
     * 成交备注。
     */
    private String remark;
    /**
     * 成交记录作废原因。
     */
    private String voidReason;
    /**
     * 成交记录作废时间。
     */
    private LocalDateTime voidTime;
    /**
     * 记录创建时间。
     */
    private LocalDateTime createTime;
    /**
     * 记录最后更新时间。
     */
    private LocalDateTime updateTime;
}
