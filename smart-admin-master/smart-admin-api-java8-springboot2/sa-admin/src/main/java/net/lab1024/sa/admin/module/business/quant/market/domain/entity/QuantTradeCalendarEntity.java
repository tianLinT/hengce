package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("t_quant_trade_calendar")
public class QuantTradeCalendarEntity {
    @TableId(type = IdType.AUTO)
    private Long calendarId;
    private String market;
    private LocalDate tradeDate;
    private Boolean tradingDayFlag;
    private String source;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
