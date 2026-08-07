package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 单个形态确认事件及其随后结果。 */
@Data
public class QuantPatternBacktestEventVO {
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
    /** TARGET_HIT、INVALIDATED、HORIZON、NO_NEXT_BAR。 */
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