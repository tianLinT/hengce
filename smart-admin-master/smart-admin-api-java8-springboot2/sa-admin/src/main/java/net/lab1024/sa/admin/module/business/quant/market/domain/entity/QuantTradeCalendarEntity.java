package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * A股市场交易日历实体，记录自然日是否为交易日及日历数据来源。
 */
@Data
@TableName("t_quant_trade_calendar")
public class QuantTradeCalendarEntity {
    /**
     * 交易日历记录主键。
     */
    @TableId(type = IdType.AUTO)
    private Long calendarId;
    /**
     * 市场代码，例如CN。
     */
    private String market;
    /**
     * 交易日期或待判断的自然日期。
     */
    private LocalDate tradeDate;
    /**
     * 是否为交易日。
     */
    private Boolean tradingDayFlag;
    /**
     * 数据来源标识。
     */
    private String source;
    /**
     * 记录创建时间。
     */
    private LocalDateTime createTime;
    /**
     * 记录最后更新时间。
     */
    private LocalDateTime updateTime;
}
