package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 证券企业行为事件，保存现金分红、送股、转增、配股、拆并股等会影响回测现金流和持仓股数的事件。
 */
@Data
@TableName("t_quant_corporate_action")
public class QuantCorporateActionEntity {

    @TableId(type = IdType.AUTO)
    private Long actionId;

    /** 证券主键。 */
    private Long securityId;

    /** 标准代码快照，便于人工排查。 */
    private String symbol;

    /** 证券名称快照。 */
    private String securityName;

    /** 除权除息日，回测按该日期对持仓做现金和股数调整。 */
    private LocalDate exDate;

    /** 登记日，可为空。 */
    private LocalDate recordDate;

    /** 到账/上市日，可为空。 */
    private LocalDate paymentDate;

    /** 事件类型：DIVIDEND/BONUS/TRANSFER/RIGHTS/SPLIT/MERGED/MIXED。 */
    private String actionType;

    /** 每股现金分红，单位：元/股；没有则为0。 */
    private BigDecimal cashDividendPerShare;

    /** 送股比例，例如10送2记为0.2。 */
    private BigDecimal bonusShareRatio;

    /** 转增比例，例如10转3记为0.3。 */
    private BigDecimal transferShareRatio;

    /** 配股比例，例如10配3记为0.3。 */
    private BigDecimal rightsIssueRatio;

    /** 配股价格。 */
    private BigDecimal rightsIssuePrice;

    /** 拆股/合股比例；拆股大于1，合股小于1。 */
    private BigDecimal splitRatio;

    /** 事件披露日，用于避免未来数据泄漏。 */
    private LocalDate disclosureDate;

    /** 数据来源：AKSHARE/MANUAL/TUSHARE 等。 */
    private String dataSource;

    /** 原始事件说明。 */
    private String rawText;

    /** 创建时间。 */
    private LocalDateTime createTime;

    /** 更新时间。 */
    private LocalDateTime updateTime;
}