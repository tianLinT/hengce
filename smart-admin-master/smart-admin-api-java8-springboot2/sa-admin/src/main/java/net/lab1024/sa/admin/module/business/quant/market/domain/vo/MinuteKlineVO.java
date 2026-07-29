package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 单个分钟周期K线，成交量统一使用股、成交额统一使用元。 */
@Data
public class MinuteKlineVO {

    /** K线时间。 */
    private LocalDateTime time;
    /** 周期开盘价。 */
    private BigDecimal openPrice;
    /** 周期最高价。 */
    private BigDecimal highPrice;
    /** 周期最低价。 */
    private BigDecimal lowPrice;
    /** 周期收盘价或当前最新价。 */
    private BigDecimal closePrice;
    /** 周期成交量，单位为股。 */
    private Long volume;
    /** 周期成交额，单位为元。 */
    private BigDecimal amount;
}
