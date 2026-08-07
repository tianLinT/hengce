package net.lab1024.sa.admin.module.business.quant.market.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** 固定参数在一个滚动训练/样本外验证窗口中的统计。 */
@Data
public class QuantPatternBacktestWindowVO {
    private Integer sequenceNo;
    private LocalDate trainingStartDate;
    private LocalDate trainingEndDate;
    private LocalDate validationStartDate;
    private LocalDate validationEndDate;
    private Integer trainingSampleCount;
    private Integer validationSampleCount;
    private BigDecimal trainingHitRatePct;
    private BigDecimal validationHitRatePct;
    private BigDecimal validationAverageReturnPct;
    private BigDecimal validationMaxDrawdownPct;
    private BigDecimal validationFalseBreakoutRatePct;
    private Boolean qualified;
    private List<String> qualificationNotes = new ArrayList<>();
}