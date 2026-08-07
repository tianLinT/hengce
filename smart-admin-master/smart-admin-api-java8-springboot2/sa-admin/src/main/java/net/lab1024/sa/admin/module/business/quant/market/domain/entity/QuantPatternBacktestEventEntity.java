package net.lab1024.sa.admin.module.business.quant.market.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 形态回测中首次出现、确认及结果事件。 */
@Data
@TableName("t_quant_pattern_backtest_event")
public class QuantPatternBacktestEventEntity {
    @TableId(type = IdType.AUTO)
    private Long eventId;
    private Long runId;
    private Integer sequenceNo;
    private String patternKey;
    private String patternType;
    private String patternName;
    private String direction;
    private String configVersion;
    private LocalDate firstSignalDate;
    private LocalDate confirmationDate;
    private LocalDate entryDate;
    private BigDecimal entryPrice;
    private LocalDate exitDate;
    private BigDecimal exitPrice;
    private LocalDate targetReachedDate;
    private LocalDate invalidationDate;
    private String outcome;
    private BigDecimal directionReturnPct;
    private Integer holdingBars;
    private Integer confidence;
    private BigDecimal confirmationPrice;
    private BigDecimal firstTargetPrice;
    private BigDecimal hardInvalidationPrice;
    private String marketRegime;
    private String higherPeriodStatus;
}