package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("t_quant_daily_quote")
/**
 * 证券日K行情实体。
 *
 * <p>同一标的、交易日和复权类型构成一条行情记录，是候选池、个股决策和回测的基础数据。</p>
 */
public class QuantDailyQuoteEntity {
    /** 日K记录主键。 */
    @TableId(type = IdType.AUTO)
    private Long dailyQuoteId;
    /** 关联的证券标的主键。 */
    private Long securityId;
    /** 交易日期。 */
    private LocalDate tradeDate;
    /** 复权类型，例如none、forward、backward。 */
    private String adjustType;
    /** 开盘价。 */
    private BigDecimal openPrice;
    /** 最高价。 */
    private BigDecimal highPrice;
    /** 最低价。 */
    private BigDecimal lowPrice;
    /** 收盘价。 */
    private BigDecimal closePrice;
    /** 前收盘价，用于计算当日涨跌幅。 */
    private BigDecimal prevClose;
    /** 成交量，统一使用股，落库前会将上游的手转换为股。 */
    private Long volume;
    /** 成交额，单位沿用上游数据源口径。 */
    private BigDecimal amount;
    /** 上游数据时间戳，用于判断新旧和去重。 */
    private Long sourceTimestamp;
    /** 记录创建时间。 */
    private LocalDateTime createTime;
    /** 记录最后更新时间。 */
    private LocalDateTime updateTime;
}
