package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 单个分钟周期K线，成交量统一使用股、成交额统一使用元。 */
@Data
public class MinuteKlineVO {

    /** 兼容图表的K线时间，统一等于barEnd。 */
    private LocalDateTime time;
    /** K线统计区间开始时间（含）。 */
    private LocalDateTime barStart;
    /** K线统计区间结束时间，也是完成K可用时点。 */
    private LocalDateTime barEnd;
    /** 底层行情对应的市场事件时间。 */
    private LocalDateTime eventTime;
    /** 该根K线最早可用于决策的时间。 */
    private LocalDateTime availableTime;
    /** Java服务接收该数据的时间。 */
    private LocalDateTime ingestedAt;
    /** 完成K确认时间，未完成K为空。 */
    private LocalDateTime completedAt;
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
