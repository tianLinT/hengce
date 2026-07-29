package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 当天动态日K。
 *
 * <p>交易过程中持续覆盖更新，仅用于页面观察，不写入正式历史日K表。</p>
 */
@Data
public class IntradayDailyKVO {

    /** 行情所属交易日。 */
    private LocalDate tradeDate;
    /** 当日开盘价。 */
    private BigDecimal openPrice;
    /** 截至当前的最高价。 */
    private BigDecimal highPrice;
    /** 截至当前的最低价。 */
    private BigDecimal lowPrice;
    /** 当前最新价；收盘后为当日收盘价。 */
    private BigDecimal closePrice;
    /** 上一交易日收盘价。 */
    private BigDecimal prevClose;
    /** 截至当前成交量，单位为股。 */
    private Long volume;
    /** 截至当前成交额，单位为元。 */
    private BigDecimal amount;
    /** 当前K线是否已经收盘。 */
    private boolean closed;
}
